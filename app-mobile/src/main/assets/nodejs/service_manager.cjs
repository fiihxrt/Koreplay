// Service manager: the single long-lived Node program started by NodeRuntime.
// One control HTTP server on 127.0.0.1; every spider package runs in its own
// Worker Thread, with diagnostics collected by the manager.
const http = require('http');
const fs = require('fs');
const path = require('path');
const { Worker } = require('worker_threads');

const services = new Map();
const operations = new Map();
// Keepalive: a spider worker that dies on its own (crash/killed, not an
// explicit stop) is restarted in place with backoff, at most 3 times, so a
// crash loop cannot eat battery. Explicit stops (user stop, switch rollback,
// resident eviction, app shutdown) all arrive via /stop or terminateWorker
// and set `stopping`, which suppresses the restart. The restart reuses the
// same env (GD_PORT_OFFSET), so the package rebinds its fixed port group and
// the engine's instance record stays valid. Delays/stable window are
// env-overridable only for bench tests; production uses the defaults.
const KEEPALIVE_DELAYS_MS = (process.env.GD_KEEPALIVE_DELAYS_MS || '5000,15000,45000')
  .split(',').map((value) => Number.parseInt(value, 10)).filter((value) => value > 0);
const KEEPALIVE_STABLE_MS = Number.parseInt(process.env.GD_KEEPALIVE_STABLE_MS || '60000', 10) || 60000;
const restartState = new Map(); // id -> { attempts, timer, stableTimer }
function keepaliveState(id) {
  let state = restartState.get(id);
  if (!state) {
    state = { attempts: 0, timer: null, stableTimer: null };
    restartState.set(id, state);
  }
  return state;
}
function cancelKeepalive(id, resetAttempts) {
  const state = restartState.get(id);
  if (!state) return;
  if (state.timer) clearTimeout(state.timer);
  if (state.stableTimer) clearTimeout(state.stableTimer);
  state.timer = null;
  state.stableTimer = null;
  if (resetAttempts) state.attempts = 0;
}
function serializeService(id, action) {
  const previous = operations.get(id) || Promise.resolve();
  const next = previous.catch(() => {}).then(action);
  operations.set(id, next);
  const cleanup = () => { if (operations.get(id) === next) operations.delete(id); };
  next.then(cleanup, cleanup);
  return next;
}
let controlPort = 0;
const managerDir = __dirname;
const workerEntryPath = path.join(managerDir, 'worker_entry.cjs');
const managerLogPath = path.join(managerDir, 'manager.log');

// stdout is not visible on Android; keep a small tail for the host diagnostics.
let managerLogBytes = 0;
try {
  if (fs.existsSync(managerLogPath)) managerLogBytes = fs.statSync(managerLogPath).size;
} catch (_) {}
function appendManagerLog(level, args) {
  if (managerLogBytes > 192 * 1024) {
    // Rotate instead of going silent forever: a capped log left the
    // switch-failure dialog showing days-old lines with no current error.
    try {
      const tail = fs.readFileSync(managerLogPath, 'utf8').split('\n').slice(-200).join('\n');
      fs.writeFileSync(managerLogPath, tail + '\n', 'utf8');
      managerLogBytes = Buffer.byteLength(tail);
    } catch (_) { managerLogBytes = 0; }
  }
  try {
    const text = args
      .map((value) => {
        if (value == null) return '';
        if (typeof value === 'string') return value;
        try { return JSON.stringify(value); } catch (_) { return String(value); }
      })
      .join(' ')
      .slice(0, 2000);
    const line = `${new Date().toISOString()} [${level}] ${text}\n`;
    fs.appendFileSync(managerLogPath, line, 'utf8');
    managerLogBytes += Buffer.byteLength(line);
  } catch (_) {}
}
['log', 'warn', 'error'].forEach((level) => {
  const original = console[level];
  console[level] = function patchedConsole(...args) {
    try { original.apply(console, args); } catch (_) {}
    appendManagerLog(level, args);
  };
});

function sendJson(res, status, payload) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(payload));
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on('data', (chunk) => chunks.push(chunk));
    req.on('end', () => {
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'));
      } catch (error) {
        reject(error);
      }
    });
    req.on('error', reject);
  });
}

function serviceStatus(id) {
  const service = services.get(id);
  if (!service) return null;
  return {
    id,
    port: service.port || 0,
    status: service.status,
    workingDir: service.workingDir,
    startedAt: service.startedAt || 0,
    lastError: service.lastError || '',
    restartAttempts: restartState.get(id)?.attempts || 0,
    paused: !!service.paused,
  };
}

function startWorker(id, scriptPath, workingDir, env, paused) {
  return new Promise((resolve, reject) => {
    const service = {
      worker: null,
      port: 0,
      status: 'starting',
      workingDir,
      scriptPath,
      env: env || {},
      startedAt: Date.now(),
      lastError: '',
      paused: !!paused,
    };
    services.set(id, service);
    let settled = false;
    const timeout = setTimeout(() => {
      if (settled) return;
      settled = true;
      service.status = 'timeout';
      service.lastError = 'worker did not report a port in 30s';
      resolve(service.port || 0);
    }, 30000);

    let worker;
    try {
      worker = new Worker(workerEntryPath, {
        workerData: { id, scriptPath, workingDir, env: env || {} },
      });
    } catch (error) {
      clearTimeout(timeout);
      service.status = 'error';
      service.lastError = error.message;
      reject(error);
      return;
    }
    service.worker = worker;

    worker.on('message', (message) => {
      if (!message || typeof message !== 'object') return;
      if (message.type === 'port' && typeof message.port === 'number') {
        service.port = message.port;
        service.status = 'running';
        service.lastError = '';
        console.log(`[ServiceManager] service ${id} listening on ${message.port}`);
        // A keepalive relaunch of an idle resident goes straight back to
        // paused background timers; only the current source runs full speed.
        if (service.paused) {
          try { worker.postMessage({ type: 'pause' }); } catch (_) {}
        }
        // A restart counts as successful only after staying up a while;
        // clearing on first port would let a crash-after-listen loop forever.
        const state = keepaliveState(id);
        if (state.stableTimer) clearTimeout(state.stableTimer);
        state.stableTimer = setTimeout(() => {
          state.stableTimer = null;
          if (services.get(id) === service && service.status === 'running') {
            state.attempts = 0;
          }
        }, KEEPALIVE_STABLE_MS);
        if (!settled) {
          settled = true;
          clearTimeout(timeout);
          resolve(message.port);
        }
      } else if (message.type === 'pause-state') {
        service.paused = !!message.paused;
        console.log(`[ServiceManager] ${id} ${message.paused ? 'paused' : 'resumed'} held=${message.held} tracked=${message.tracked}`);
      } else if (message.type === 'error') {
        service.lastError = String(message.message || 'worker error');
        console.error(`[Worker:${id}] ${service.lastError}`);
      } else if (message.type === 'log') {
        console.log(`[Worker:${id}] ${message.message}`);
      }
    });

    worker.on('error', (error) => {
      console.error(`[ServiceManager] worker ${id} error:`, error.message);
      service.status = 'error';
      service.lastError = error.message;
      if (!settled) {
        settled = true;
        clearTimeout(timeout);
        reject(error);
      }
    });

    worker.on('exit', (code) => {
      console.log(`[ServiceManager] worker ${id} exited with code ${code}`);
      service.exited = true;
      const wasRunning = service.status === 'running';
      service.status = code === 0 || service.stopping ? 'stopped' : 'error';
      if (code !== 0 && !service.stopping) service.lastError = `worker exited with code ${code}`;
      if (!settled) {
        settled = true;
        clearTimeout(timeout);
        reject(new Error(service.lastError || `worker ${id} exited with code ${code}`));
      }
      service.port = 0;
      // Keepalive: abnormal exit (not an explicit stop) restarts the same
      // instance with backoff. terminateWorker sets `stopping` before any
      // user stop / rollback / eviction / shutdown, so those never relaunch.
      const state = keepaliveState(id);
      if (state.stableTimer) {
        clearTimeout(state.stableTimer);
        state.stableTimer = null;
      }
      if (service.stopping) return;
      if (state.attempts >= KEEPALIVE_DELAYS_MS.length) {
        console.error(`[ServiceManager] keepalive ${id} giving up after ${state.attempts} restarts`);
        service.status = 'error';
        return;
      }
      const delay = KEEPALIVE_DELAYS_MS[state.attempts];
      state.attempts += 1;
      service.status = 'restarting';
      console.log(`[ServiceManager] keepalive ${id} restart ${state.attempts}/${KEEPALIVE_DELAYS_MS.length} in ${delay}ms (wasRunning=${wasRunning})`);
      state.timer = setTimeout(() => {
        state.timer = null;
        serializeService(id, async () => {
          // An explicit start/stop in the meantime replaces or deletes the
          // record; only relaunch the exact instance that died.
          if (services.get(id) !== service || service.stopping) return;
          console.log(`[ServiceManager] keepalive ${id} relaunching`);
          try {
            await startWorker(id, service.scriptPath, service.workingDir, service.env, service.paused);
          } catch (error) {
            console.error(`[ServiceManager] keepalive ${id} relaunch failed:`, error.message);
          }
        });
      }, delay);
    });
  });
}

function terminateWorker(id) {
  return new Promise((resolve) => {
    const service = services.get(id);
    if (!service || !service.worker || service.exited) {
      // Already exited (e.g. died on EADDRINUSE): no exit event will come
      // again, so do not burn the whole shutdown grace waiting for one.
      if (service) {
        service.worker = null;
        service.port = 0;
        if (service.status !== 'error') service.status = 'stopped';
      } else {
        services.delete(id);
      }
      resolve();
      return;
    }
    const worker = service.worker;
    service.stopping = true;
    service.status = 'shutdown';
    let resolved = false;
    const done = () => {
      if (resolved) return;
      resolved = true;
      service.worker = null;
      service.port = 0;
      resolve();
    };
    const timeout = setTimeout(() => {
      console.log(`[ServiceManager] terminating worker ${id}`);
      // terminate() resolves when the thread actually stops; cap the wait
      // so a wedged thread cannot block interface switching forever.
      const hardCap = setTimeout(() => {
        console.log(`[ServiceManager] worker ${id} terminate timed out, giving up waiting`);
        done();
      }, 2500);
      worker.terminate().then(
        () => { clearTimeout(hardCap); done(); },
        () => { clearTimeout(hardCap); done(); },
      );
    }, 3500);
    try {
      worker.postMessage({ type: 'shutdown' });
    } catch (_) {}
    worker.once('exit', () => {
      clearTimeout(timeout);
      done();
    });
  });
}

async function handleStart(req, res) {
  let body;
  try {
    body = await readBody(req);
  } catch (_) {
    return sendJson(res, 400, { success: false, error: 'Invalid JSON body' });
  }
  const { id, scriptPath, workingDir, env } = body || {};
  if (!id || !scriptPath || !workingDir) {
    return sendJson(res, 400, { success: false, error: 'Missing id/scriptPath/workingDir' });
  }
  // Explicit start supersedes any pending keepalive restart.
  cancelKeepalive(id, true);
  return serializeService(id, async () => {
  if (services.has(id)) {
    try {
      await terminateWorker(id);
    } catch (error) {
      console.error(`[ServiceManager] stop old worker failed:`, error.message);
    }
  }
  console.log(`[ServiceManager] start ${id} script=${scriptPath} dir=${workingDir}`);
  try {
    const port = await startWorker(id, scriptPath, workingDir, env || {});
    sendJson(res, 200, { success: true, id, port, status: services.get(id)?.status || 'unknown' });
  } catch (error) {
    console.error(`[ServiceManager] start ${id} failed:`, error.message);
    sendJson(res, 500, { success: false, error: error.message });
  }
  });
}

async function handleStop(req, res) {
  let body;
  try {
    body = await readBody(req);
  } catch (_) {
    return sendJson(res, 400, { success: false, error: 'Invalid JSON body' });
  }
  const { id } = body || {};
  if (!id) return sendJson(res, 400, { success: false, error: 'Missing id' });
  // Explicit stop (user stop / switch rollback / resident eviction):
  // cancel any pending keepalive restart so it never relaunches.
  cancelKeepalive(id, true);
  restartState.delete(id);
  return serializeService(id, async () => {
  if (!services.has(id)) return sendJson(res, 200, { success: true, id, status: 'not-running' });
  try {
    await terminateWorker(id);
    services.delete(id);
    sendJson(res, 200, { success: true, id });
  } catch (error) {
    sendJson(res, 500, { success: false, error: error.message });
  }
  });
}

// Idle resident pause/resume: only the current source runs background
// timers full speed; switched-away residents hold their timers (data stays
// in memory, switch-back resumes instantly without restart).
async function handlePause(req, res, paused) {
  let body;
  try {
    body = await readBody(req);
  } catch (_) {
    return sendJson(res, 400, { success: false, error: 'Invalid JSON body' });
  }
  const { id } = body || {};
  if (!id) return sendJson(res, 400, { success: false, error: 'Missing id' });
  const service = services.get(id);
  if (!service || !service.worker || service.exited) {
    return sendJson(res, 200, { success: true, id, status: 'not-running', paused });
  }
  service.paused = paused;
  try {
    service.worker.postMessage({ type: paused ? 'pause' : 'resume' });
  } catch (error) {
    return sendJson(res, 500, { success: false, error: error.message });
  }
  console.log(`[ServiceManager] ${paused ? 'pause' : 'resume'} idle resident ${id}`);
  sendJson(res, 200, { success: true, id, paused });
}

function handleList(req, res) {
  const list = [];
  for (const id of services.keys()) list.push(serviceStatus(id));
  sendJson(res, 200, { success: true, services: list });
}

function handleStatus(req, res, query) {
  const id = query.get('id') || '';
  const service = serviceStatus(id);
  if (!service) return sendJson(res, 404, { success: false, error: `service ${id} not found` });
  sendJson(res, 200, { success: true, service });
}

function handleLogs(req, res, query) {
  const id = query.get('id') || '';
  const service = services.get(id);
  const dir = service ? service.workingDir : query.get('dir') || '';
  if (!dir) return sendJson(res, 400, { success: false, error: 'Missing service dir' });
  try {
    const file = path.join(dir, 'service.log');
    const text = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '';
    const lines = text.trim().split('\n').filter(Boolean);
    sendJson(res, 200, { success: true, lines: lines.slice(-200) });
  } catch (error) {
    sendJson(res, 500, { success: false, error: error.message });
  }
}

function handleHealth(req, res) {
  sendJson(res, 200, {
    success: true,
    uptime: process.uptime(),
    nodeVersion: process.version,
    pid: process.pid,
    serviceCount: services.size,
  });
}

const controlServer = http.createServer(async (req, res) => {
  const parsed = new URL(req.url || '/', 'http://127.0.0.1');
  const method = req.method || 'GET';
  try {
    if (method === 'POST' && parsed.pathname === '/start') return await handleStart(req, res);
    if (method === 'POST' && parsed.pathname === '/stop') return await handleStop(req, res);
    if (method === 'POST' && parsed.pathname === '/pause') return await handlePause(req, res, true);
    if (method === 'POST' && parsed.pathname === '/resume') return await handlePause(req, res, false);
    if (method === 'GET' && parsed.pathname === '/list') return handleList(req, res);
    if (method === 'GET' && parsed.pathname === '/status') return handleStatus(req, res, parsed.searchParams);
    if (method === 'GET' && parsed.pathname === '/logs') return handleLogs(req, res, parsed.searchParams);
    if (method === 'GET' && parsed.pathname === '/health') return handleHealth(req, res);
    sendJson(res, 404, { error: 'Not Found' });
  } catch (error) {
    console.error('[ServiceManager] request failed:', error);
    sendJson(res, 500, { error: error.message });
  }
});

controlServer.listen(0, '127.0.0.1', () => {
  controlPort = controlServer.address().port;
  const portFile = path.join(managerDir, 'service_manager_port.txt');
  try {
    fs.writeFileSync(portFile, String(controlPort), 'utf8');
  } catch (error) {
    console.error('[ServiceManager] port file failed:', error.message);
  }
  console.log(`[ServiceManager] control port ${controlPort}`);
});

async function shutdown(reason) {
  console.log(`[ServiceManager] shutting down (${reason})`);
  for (const id of Array.from(restartState.keys())) cancelKeepalive(id, true);
  for (const id of Array.from(services.keys())) {
    try {
      await terminateWorker(id);
    } catch (_) {}
  }
  controlServer.close();
  try {
    fs.unlinkSync(path.join(managerDir, 'service_manager_port.txt'));
  } catch (_) {}
}

process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
process.on('uncaughtException', (error) => {
  console.error('[ServiceManager] uncaught:', error.message, error.stack);
});
process.on('unhandledRejection', (reason) => {
  console.error('[ServiceManager] unhandled rejection:', reason);
});
console.log(`[ServiceManager] node ${process.version} pid ${process.pid}`);

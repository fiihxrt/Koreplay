// Worker entry for one spider package. Runs inside worker_threads, reports the
// engine port to the service manager as soon as the server listens.
const { parentPort, workerData } = require('worker_threads');
const path = require('path');
const fs = require('fs');
const net = require('net');
const http = require('http');
const https = require('https');
const { pathToFileURL } = require('url');

const { id, scriptPath, workingDir, env } = workerData;

const portFilePath = path.join(workingDir, 'server_port.txt');
const portsFilePath = path.join(workingDir, 'server_ports.json');
const messageQueuePath = path.join(workingDir, 'message_queue.jsonl');
const startupErrorPath = path.join(workingDir, 'startup_error.log');
const serviceLogPath = path.join(workingDir, 'service.log');

function sendToParent(message) {
  try {
    parentPort.postMessage(message);
  } catch (_) {}
}

function log(message) {
  console.log(`[Worker:${id}] ${message}`);
  sendToParent({ type: 'log', message });
}

if (env && typeof env === 'object') {
  Object.keys(env).forEach((key) => {
    process.env[key] = env[key];
  });
}

// The engine stores its profile under NODE_PATH (or cwd); pin it explicitly so
// a stray host value can never send settings to another directory.
process.env.NODE_PATH = workingDir;

// --- default.db.json self-heal + atomic writes (Node 1.0.8) ---
// The package db (node-json-db FileAdapter) writes by open("w") truncate
// then writeFile: if the worker is terminated/killed mid-write (eviction,
// keepalive relaunch, app kill) the file is left truncated and every later
// start dies with "Can't Load Database" — restart cannot fix it.
// 1) Preflight before the package loads: validate the db JSON; a corrupt
//    file is renamed aside (kept, never deleted), restored from the last
//    good .bak when available, else rebuilt as {} so the worker starts.
//    Settings then re-sync from the shell profile / cloud backup login.
// 2) Atomic writes: fs.promises.open(<db>, "w") is redirected to a temp
//    file; close() renames it over the db and refreshes .bak. A kill at
//    any point leaves either the old or the new complete file.
(function healAndGuardDb() {
  const dbPath = path.join(workingDir, 'default.db.json');
  const bakPath = `${dbPath}.bak`;
  const validJson = (p) => {
    try {
      const raw = fs.readFileSync(p, 'utf8');
      if (!raw.trim()) return false;
      JSON.parse(raw);
      return true;
    } catch (_) { return false; }
  };
  try {
    if (fs.existsSync(dbPath) && !validJson(dbPath)) {
      const aside = `${dbPath}.corrupt-${Date.now()}`;
      fs.renameSync(dbPath, aside);
      log(`db corrupt, moved aside to ${path.basename(aside)}`);
      if (validJson(bakPath)) {
        fs.copyFileSync(bakPath, dbPath);
        log('db restored from last good backup');
      } else {
        fs.writeFileSync(dbPath, '{}', 'utf8');
        log('db rebuilt empty; settings re-sync from profile/cloud backup');
      }
    } else if (fs.existsSync(dbPath) && !validJson(bakPath)) {
      fs.copyFileSync(dbPath, bakPath);
    }
  } catch (error) {
    log(`db preflight failed: ${error.message}`);
  }
  try {
    const fsp = fs.promises;
    const origOpen = fsp.open.bind(fsp);
    let tmpSeq = 0;
    fsp.open = async (target, flags, mode) => {
      const resolved = typeof target === 'string' ? path.resolve(target) : '';
      const isDbWrite = resolved === path.resolve(dbPath)
        && typeof flags === 'string' && flags.startsWith('w');
      if (!isDbWrite) return origOpen(target, flags, mode);
      const tmpPath = `${dbPath}.tmp-${process.pid}-${++tmpSeq}`;
      const handle = await origOpen(tmpPath, 'w', mode);
      const origClose = handle.close.bind(handle);
      let closed = false;
      handle.close = async () => {
        if (closed) return;
        closed = true;
        await origClose();
        fs.renameSync(tmpPath, dbPath);
        try { fs.copyFileSync(dbPath, bakPath); } catch (_) {}
      };
      return handle;
    };
  } catch (error) {
    log(`db atomic-write guard failed: ${error.message}`);
  }
})();

// Idle resident pause: up to 4 cat sources stay resident, but only the
// current one should do background work (IPTV scraping, prefetch, periodic
// refresh timers competing for CPU/memory made the active source slow).
// worker_threads has no native suspend, so package timers are intercepted:
// on 'pause' every background timer is disarmed with its remaining time
// kept, on 'resume' it re-arms where it left off — data stays in memory and
// switching back is instant, no restart. Timers created while an inbound
// connection is being served (spider call, playback pump/proxy) are exempt,
// so switching away never stalls playback or an in-flight request.
// Internal worker_entry timers use the originals and are never paused.
const __origSetTimeout = global.setTimeout;
const __origSetInterval = global.setInterval;
const __origClearTimeout = global.clearTimeout;
const __origClearInterval = global.clearInterval;
const __origSetImmediate = global.setImmediate;
let __paused = false;
let __activeInbound = 0;
const __timers = new Map();
let __timerSeq = 0;

function __armTimer(rec, delay) {
  rec.due = Date.now() + delay;
  if (rec.kind === 'interval' && delay === rec.delay) {
    rec.handle = __origSetInterval(() => __fireTimer(rec), rec.delay);
  } else {
    rec.handle = __origSetTimeout(() => {
      rec.handle = null;
      __fireTimer(rec);
      if (rec.kind === 'interval' && __timers.has(rec.id) && !__paused) {
        __armTimer(rec, rec.delay);
      }
    }, delay);
  }
  if (rec.unrefed && rec.handle && typeof rec.handle.unref === 'function') rec.handle.unref();
}

function __fireTimer(rec) {
  if (!__timers.has(rec.id)) return;
  if (rec.kind === 'interval') {
    rec.due = Date.now() + rec.delay;
  } else {
    __timers.delete(rec.id);
  }
  rec.callback(...rec.args);
}

function __makeTimer(kind, callback, delay, args) {
  if (typeof callback !== 'function') {
    // String callbacks (eval form) are not used by packages; pass through.
    return kind === 'interval'
      ? __origSetInterval(callback, delay, ...args)
      : __origSetTimeout(callback, delay, ...args);
  }
  const rec = {
    id: ++__timerSeq,
    kind,
    callback,
    delay: Math.max(0, Number(delay) || 0),
    args,
    handle: null,
    due: 0,
    remaining: 0,
    unrefed: false,
    exempt: __activeInbound > 0,
  };
  rec.remaining = rec.delay;
  __timers.set(rec.id, rec);
  if (!__paused || rec.exempt) __armTimer(rec, rec.delay);
  const fake = {
    __koreplayTimerId: rec.id,
    ref() { rec.unrefed = false; if (rec.handle && rec.handle.ref) rec.handle.ref(); return fake; },
    unref() { rec.unrefed = true; if (rec.handle && rec.handle.unref) rec.handle.unref(); return fake; },
    hasRef() { return !rec.unrefed; },
    refresh() {
      rec.remaining = rec.delay;
      if (rec.handle) { __origClearTimeout(rec.handle); __origClearInterval(rec.handle); rec.handle = null; }
      if (!__paused || rec.exempt) __armTimer(rec, rec.delay);
      return fake;
    },
    [Symbol.toPrimitive]() { return rec.id; },
  };
  rec.fake = fake;
  return fake;
}

function __clearTimer(fake) {
  if (fake && typeof fake === 'object' && typeof fake.__koreplayTimerId === 'number') {
    const rec = __timers.get(fake.__koreplayTimerId);
    if (rec) {
      if (rec.handle) { __origClearTimeout(rec.handle); __origClearInterval(rec.handle); }
      __timers.delete(rec.id);
    }
    return;
  }
  __origClearTimeout(fake);
  __origClearInterval(fake);
}

global.setTimeout = (callback, delay, ...args) => __makeTimer('timeout', callback, delay, args);
global.setInterval = (callback, delay, ...args) => __makeTimer('interval', callback, delay, args);
global.clearTimeout = __clearTimer;
global.clearInterval = __clearTimer;
if (typeof __origSetImmediate === 'function') {
  global.setImmediate = (callback, ...args) => __makeTimer('timeout', callback, 0, args);
  global.clearImmediate = __clearTimer;
}

function __setPaused(paused) {
  if (__paused === paused) return;
  __paused = paused;
  globalThis.__koreplayPaused = paused;
  let held = 0;
  for (const rec of __timers.values()) {
    if (rec.exempt) continue;
    if (paused) {
      if (rec.handle) {
        rec.remaining = Math.max(0, rec.due - Date.now());
        __origClearTimeout(rec.handle);
        __origClearInterval(rec.handle);
        rec.handle = null;
        held++;
      }
    } else if (!rec.handle) {
      __armTimer(rec, rec.remaining);
      held++;
    }
  }
  log(paused
    ? `idle pause: held ${held} background timer(s), ${__timers.size} tracked`
    : `idle resume: re-armed ${held} background timer(s), ${__timers.size} tracked`);
  sendToParent({ type: 'pause-state', paused, held, tracked: __timers.size });
}

// Independent port group per resident cat source: GD_PORT_OFFSET shifts the
// package's fixed ports (main/config/music/iptv/...) so up to 4 packages run
// side by side without EADDRINUSE. Slot 0 keeps the original ports.
const portOffset = Number.parseInt(process.env.GD_PORT_OFFSET || '0', 10) || 0;
const FIXED_PORTS = new Set([36987, 14789, 9999, 1999, 18888, 1344, 8888, 9978, 57575]);
function shiftedPort(port) {
  return portOffset > 0 && FIXED_PORTS.has(port) ? port + portOffset : port;
}

// Per-service proxy (GD VPN mixed / custom). No-op when unset.
try { require('./service-proxy.cjs'); } catch (error) { log(`service proxy failed: ${error.message}`); }

try {
  process.chdir(workingDir);
  log(`cwd ${process.cwd()}`);
} catch (error) {
  process.cwd = () => workingDir;
  log(`cwd mapped ${workingDir}`);
}

// V8 compile cache cuts bundle parse time ~25-30% on restarts.
try {
  require('module').enableCompileCache(path.join(workingDir, '.compile_cache'));
} catch (_) {}

const dartMessagePort = Number.parseInt(process.env.T4_DART_MESSAGE_PORT || '0', 10);
if (Number.isInteger(dartMessagePort) && dartMessagePort > 0) {
  const readPort = () => dartMessagePort;
  try {
    Object.defineProperty(globalThis, 'catDartServerPort', {
      configurable: false,
      enumerable: false,
      get() {
        return readPort;
      },
      set() {},
    });
    log(`dart message port ${dartMessagePort}`);
  } catch (_) {
    try {
      globalThis.catDartServerPort = readPort;
    } catch (_) {}
  }
}

try {
  if (fs.existsSync(portFilePath)) fs.unlinkSync(portFilePath);
  if (fs.existsSync(portsFilePath)) fs.unlinkSync(portsFilePath);
  if (fs.existsSync(startupErrorPath)) fs.unlinkSync(startupErrorPath);
  // Replaying last run's messages would reopen stale pages / duplicate toasts.
  if (fs.existsSync(messageQueuePath)) fs.unlinkSync(messageQueuePath);
} catch (_) {}

function writeStartupError(error) {
  try {
    fs.writeFileSync(
      startupErrorPath,
      `${error && error.message ? error.message : String(error)}\n${(error && error.stack) || ''}`,
      'utf8',
    );
  } catch (_) {}
}

// Fallback channel for engines that only print "messageToDart {...}".
function appendQueueLine(line) {
  try {
    fs.appendFileSync(messageQueuePath, `${line}\n`, 'utf8');
  } catch (_) {}
}

// Keep service.log small; the management screen reads the tail.
let logBytes = 0;
try {
  if (fs.existsSync(serviceLogPath)) {
    logBytes = fs.statSync(serviceLogPath).size;
    if (logBytes > 256 * 1024) {
      const tail = fs.readFileSync(serviceLogPath, 'utf8').split('\n').slice(-300).join('\n');
      fs.writeFileSync(serviceLogPath, `${tail}\n`, 'utf8');
      logBytes = fs.statSync(serviceLogPath).size;
    }
  }
} catch (_) {}
function redact(text) {
  return String(text || '')
    .replace(/(["']?(?:cookie|token|password|authorization|refreshtoken|ut)["']?\s*[:=]\s*)["'][^"']*["']/gi, '$1"***"')
    .replace(/(Bearer\s+)[A-Za-z0-9._-]+/gi, '$1***');
}

function appendServiceLog(text) {
  if (logBytes > 256 * 1024) {
    try {
      const tail = fs.readFileSync(serviceLogPath, 'utf8').split('\n').slice(-200).join('\n');
      fs.writeFileSync(serviceLogPath, tail + '\n', 'utf8');
      logBytes = Buffer.byteLength(tail);
    } catch (_) { logBytes = 0; }
  }
  try {
    const line = `${new Date().toISOString()} ${redact(text)}\n`;
    fs.appendFileSync(serviceLogPath, line, 'utf8');
    logBytes += Buffer.byteLength(line);
  } catch (_) {}
}

(function interceptConsole() {
  ['log', 'warn', 'error'].forEach((level) => {
    const original = console[level];
    console[level] = function patchedConsole(...args) {
      try {
        original.apply(console, args);
      } catch (_) {}
      try {
        const message = args
          .map((value) => {
            if (value == null) return '';
            if (typeof value === 'string') return value;
            if (Buffer.isBuffer(value)) return `[binary ${value.length}]`;
            try {
              return JSON.stringify(value);
            } catch (_) {
              return String(value);
            }
          })
          .join(' ');
        appendServiceLog(message.substring(0, 2000));
        const match = message.match(/messageToDart\s+([\s\S]+)/);
        if (match) appendQueueLine(match[1].trim());
      } catch (_) {}
    };
  });
})();

let portReported = false;
let portFilePollTimer = null;
let fallbackListenTimer = null;
let listenErrorTimer = null;
let firstListenError = null;
let lastObservedListenPort = 0;
const observedPorts = new Set();
const ignoredPorts = new Set([57575, 57575 + portOffset]);

function recordObservedPort(port, source) {
  if (!Number.isInteger(port) || port <= 0) return;
  observedPorts.add(port);
  try {
    fs.writeFileSync(portsFilePath, JSON.stringify({ ports: Array.from(observedPorts).sort((a, b) => a - b) }), 'utf8');
  } catch (_) {}
  appendServiceLog(`observed port ${port} (${source})`);
}

function finalizePort(port, source) {
  if (!port || typeof port !== 'number' || port <= 0 || portReported) return;
  if (ignoredPorts.has(port)) {
    log(`skip auxiliary port ${port} (${source})`);
    return;
  }
  portReported = true;
  if (listenErrorTimer) {
    __origClearTimeout(listenErrorTimer);
    listenErrorTimer = null;
    if (firstListenError) {
      log(`auxiliary listen failure ignored, main service is up: ${firstListenError.message}`);
      firstListenError = null;
    }
  }
  if (fallbackListenTimer) {
    __origClearTimeout(fallbackListenTimer);
    fallbackListenTimer = null;
  }
  if (portFilePollTimer) {
    __origClearInterval(portFilePollTimer);
    portFilePollTimer = null;
  }
  recordObservedPort(port, source);
  log(`service listening on ${port} (${source})`);
  sendToParent({ type: 'port', port });
  try {
    fs.writeFileSync(portFilePath, String(port), 'utf8');
  } catch (_) {}
}

function tryReportPortFromFile(source) {
  if (portReported) return false;
  try {
    if (!fs.existsSync(portFilePath)) return false;
    const port = Number(fs.readFileSync(portFilePath, 'utf8').trim());
    if (Number.isInteger(port) && port > 0) {
      // The package writes its original fixed port; the listener actually
      // sits on the shifted port of this service's port group.
      finalizePort(shiftedPort(port), source);
      return true;
    }
  } catch (_) {}
  return false;
}

// net.Server covers http/https/ws. The engine's main server writes
// server_port.txt itself; auxiliary listeners only win if nothing else shows up.
const originalListen = net.Server.prototype.listen;
net.Server.prototype.listen = function patchedListen(...args) {
  if (portOffset > 0) {
    if (typeof args[0] === 'number') args[0] = shiftedPort(args[0]);
    else if (args[0] && typeof args[0] === 'object' && typeof args[0].port === 'number') {
      args[0] = { ...args[0], port: shiftedPort(args[0].port) };
    }
  }
  const result = originalListen.apply(this, args);
  // Timers created while serving an inbound connection (spider call,
  // playback pump/proxy) are exempt from idle pause.
  this.on('connection', (socket) => {
    __activeInbound++;
    let counted = true;
    const done = () => {
      if (!counted) return;
      counted = false;
      __activeInbound = Math.max(0, __activeInbound - 1);
    };
    socket.once('close', done);
    socket.once('error', done);
  });
  this.once('error', (error) => {
    if (portReported) return;
    // A package binds many fixed ports (main + music/iptv/singbox/...).
    // One auxiliary port still held by a leftover child process must not
    // kill the whole worker if the main server comes up; only fail when
    // no main port is reported within the grace window.
    log(`listen failed: ${error && error.message ? error.message : error}`);
    if (!firstListenError) firstListenError = error;
    if (listenErrorTimer) return;
    listenErrorTimer = __origSetTimeout(() => {
      listenErrorTimer = null;
      if (portReported) return;
      const failure = firstListenError || error;
      writeStartupError(failure);
      sendToParent({ type: 'error', message: failure && failure.message ? failure.message : String(failure) });
      process.exit(1);
    }, 5000);
  });
  this.on('listening', () => {
    if (this.__koreplayAuxiliary) return;
    const address = this.address();
    if (!address || typeof address.port !== 'number') return;
    lastObservedListenPort = address.port;
    recordObservedPort(address.port, 'listen');
    if (ignoredPorts.has(address.port)) {
      log(`skip auxiliary port ${address.port}`);
      return;
    }
    if (tryReportPortFromFile('listen-file')) return;
    if (fallbackListenTimer) __origClearTimeout(fallbackListenTimer);
    // Give the engine a moment to write the authoritative file; never buffer
    // startup longer than this.
    fallbackListenTimer = __origSetTimeout(() => {
      if (tryReportPortFromFile('listen-fallback')) return;
      // A listen already failed (likely the main port, held by a stale
      // worker) and no authoritative port file appeared: this listener
      // is probably auxiliary. Reporting it as the main port would strand
      // the engine probing the wrong service; let the listen-error grace
      // expire and exit so the engine recycles and retries.
      if (firstListenError) {
        log('listen fallback suppressed after listen failure, waiting for main port file');
        return;
      }
      finalizePort(lastObservedListenPort, 'listen-fallback');
    }, 1200);
  });
  return result;
};

// The package also dials its own fixed ports (config/music/auxiliary) over
// 127.0.0.1; send those to this service's shifted group, never to another
// resident package. External and non-fixed local ports are untouched.
if (portOffset > 0) {
  const originalConnect = net.Socket.prototype.connect;
  net.Socket.prototype.connect = function patchedConnect(...args) {
    const first = args[0];
    if (first && typeof first === 'object' && typeof first.port === 'number') {
      const host = String(first.host || first.hostname || '');
      if ((host === '127.0.0.1' || host === 'localhost' || host === '::1') && FIXED_PORTS.has(first.port)) {
        args[0] = { ...first, port: first.port + portOffset };
      }
    } else if (typeof first === 'number' && FIXED_PORTS.has(first)) {
      const host = typeof args[1] === 'string' ? args[1] : '';
      if (host === '127.0.0.1' || host === 'localhost' || host === '::1') args[0] = first + portOffset;
    }
    return originalConnect.apply(this, args);
  };
}

// 50ms is enough: the file is written synchronously at listening.
portFilePollTimer = __origSetInterval(() => tryReportPortFromFile('port-file'), 50);

parentPort.on('message', (message) => {
  if (message && message.type === 'pause') {
    __setPaused(true);
    return;
  }
  if (message && message.type === 'resume') {
    __setPaused(false);
    return;
  }
  if (message && message.type === 'shutdown') {
    log('shutdown requested');
    if (typeof globalThis.__koreplayShutdown === 'function') {
      globalThis.__koreplayShutdown('manager');
    } else {
      process.exit(0);
    }
  }
});

process.on('uncaughtException', (error) => {
  if (error && error.code === 'ERR_HTTP_HEADERS_SENT') return;
  log(`uncaught exception: ${error && error.message ? error.message : error}`);
  writeStartupError(error);
  sendToParent({ type: 'error', message: error && error.message ? error.message : String(error) });
  if (!portReported) process.exit(1);
});

process.on('unhandledRejection', (reason) => {
  const message = reason instanceof Error ? reason.message : String(reason);
  if (message.includes('WebAssembly')) return;
  log(`unhandled rejection: ${message}`);
  writeStartupError(reason);
  sendToParent({ type: 'error', message });
  if (!portReported) process.exit(1);
});

// Worker threads cannot register signal handlers on Android; shutdown comes
// through the parentPort message instead.
['on', 'once', 'addListener', 'prependListener', 'prependOnceListener'].forEach((methodName) => {
  const original = process[methodName];
  if (typeof original !== 'function') return;
  process[methodName] = function patchedProcessListener(event, ...args) {
    if (event === 'SIGINT' || event === 'SIGTERM') return process;
    return original.call(process, event, ...args);
  };
});

const resolvedScript = path.resolve(workingDir, scriptPath);
log(`loading ${resolvedScript}`);
if (!fs.existsSync(resolvedScript)) {
  const message = `script not found: ${resolvedScript}`;
  log(message);
  writeStartupError(new Error(message));
  sendToParent({ type: 'error', message });
  process.exit(1);
}

function loadScript() {
  const extension = path.extname(resolvedScript).toLowerCase();
  if (extension === '.mjs') {
    return import(pathToFileURL(resolvedScript).href).then(() => log('esm loaded'));
  }
  try {
    require(resolvedScript);
    log('cjs loaded');
    return Promise.resolve();
  } catch (error) {
    if (error.code === 'ERR_REQUIRE_ESM') {
      return import(pathToFileURL(resolvedScript).href).then(() => log('esm loaded'));
    }
    throw error;
  }
}

Promise.resolve().then(loadScript).catch((error) => {
  log(`failed to load script: ${error.message}`);
  writeStartupError(error);
  sendToParent({ type: 'error', message: error.message });
  process.exit(1);
});

'use strict';
// Per-service proxy for Node workers / project processes.
// Activated only when GD_SERVICE_PROXY is set (e.g. http://127.0.0.1:2080,
// the GD VPN mixed inbound, or a per-slot custom proxy). Localhost, private
// ranges and GD_PROXY_BYPASS domain suffixes (domestic pan drives) always go
// direct, so the cat-source local service and pan direct links never enter
// the proxy. PikPak is a foreign drive and is NOT bypassed.
const net = require('net');
const http = require('http');
const https = require('https');
const tls = require('tls');

const proxyRaw = (process.env.GD_SERVICE_PROXY || '').trim();
if (proxyRaw) {
  let proxy = null;
  try { proxy = new URL(proxyRaw.includes('://') ? proxyRaw : 'http://' + proxyRaw); } catch (_) {}
  if (proxy && (proxy.protocol === 'http:' || proxy.protocol === 'https:')) {
    const bypass = (process.env.GD_PROXY_BYPASS || '')
      .split(',').map((s) => s.trim().toLowerCase().replace(/^\*\./, '')).filter(Boolean);

    function isPrivateHost(host) {
      const h = String(host || '').toLowerCase().replace(/^\[|\]$/g, '');
      if (!h || h === 'localhost' || h.endsWith('.local') || h === '::1') return true;
      const m = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
      if (!m) return false;
      const a = Number(m[1]); const b = Number(m[2]);
      return a === 127 || a === 10 || a === 0 ||
        (a === 192 && b === 168) || (a === 172 && b >= 16 && b <= 31) ||
        (a === 169 && b === 254);
    }
    function shouldProxy(host) {
      const h = String(host || '').toLowerCase();
      if (isPrivateHost(h)) return false;
      return !bypass.some((suffix) => h === suffix || h.endsWith('.' + suffix));
    }

    const proxyHost = proxy.hostname;
    const proxyPort = Number(proxy.port || (proxy.protocol === 'https:' ? 443 : 80));
    const proxyAuth = proxy.username
      ? 'Basic ' + Buffer.from(decodeURIComponent(proxy.username) + ':' + decodeURIComponent(proxy.password || '')).toString('base64')
      : null;

    // CONNECT tunnel agent for https targets.
    class TunnelAgent extends https.Agent {
      createConnection(options, callback) {
        const targetHost = options.host || options.hostname;
        const targetPort = options.port || 443;
        const socket = net.connect(proxyPort, proxyHost, () => {
          const lines = [
            `CONNECT ${targetHost}:${targetPort} HTTP/1.1`,
            `Host: ${targetHost}:${targetPort}`,
          ];
          if (proxyAuth) lines.push(`Proxy-Authorization: ${proxyAuth}`);
          lines.push('', '');
          socket.write(lines.join('\r\n'));
        });
        let buffer = Buffer.alloc(0);
        const onData = (chunk) => {
          buffer = Buffer.concat([buffer, chunk]);
          const idx = buffer.indexOf('\r\n\r\n');
          if (idx < 0) return;
          socket.removeListener('data', onData);
          const head = buffer.slice(0, idx).toString('latin1');
          if (!/^HTTP\/1\.[01] 200/.test(head)) {
            socket.destroy();
            callback(new Error('proxy CONNECT failed: ' + head.split('\r\n')[0]));
            return;
          }
          const rest = buffer.slice(idx + 4);
          if (rest.length) socket.unshift(rest);
          const secure = tls.connect({
            socket,
            servername: net.isIP(targetHost) ? undefined : targetHost,
            rejectUnauthorized: options.rejectUnauthorized !== false,
          }, () => callback(null, secure));
          secure.on('error', callback);
        };
        socket.on('data', onData);
        socket.on('error', callback);
        return socket;
      }
    }
    const tunnelAgent = new TunnelAgent({ keepAlive: true });

    function normalizeArgs(args, isHttps) {
      // Returns {options, callback} or null to leave the call untouched.
      let options = {};
      let callback;
      const [first, second, third] = args;
      if (typeof first === 'string' || first instanceof URL) {
        const url = new URL(first.toString());
        options = {
          protocol: url.protocol,
          hostname: url.hostname,
          port: url.port ? Number(url.port) : (url.protocol === 'https:' ? 443 : 80),
          path: url.pathname + url.search,
          auth: url.username ? decodeURIComponent(url.username) + ':' + decodeURIComponent(url.password || '') : undefined,
        };
        if (second && typeof second === 'object') Object.assign(options, second);
        callback = typeof second === 'function' ? second : third;
        // Options may override host/port; keep explicit values.
        if (second && typeof second === 'object') {
          if (second.hostname || second.host) options.hostname = second.hostname || second.host;
          if (second.port) options.port = second.port;
          if (second.path) options.path = second.path;
        }
      } else if (first && typeof first === 'object') {
        options = { ...first };
        callback = typeof second === 'function' ? second : undefined;
      } else {
        return null;
      }
      const host = options.hostname || options.host;
      if (!host || !shouldProxy(host)) return null;
      if (options.agent && options.agent !== http.globalAgent && options.agent !== https.globalAgent) return null;
      options.hostname = host;
      options.port = options.port || (isHttps ? 443 : 80);
      return { options, callback };
    }

    const originalHttpRequest = http.request;
    http.request = function patchedHttpRequest(...args) {
      const normalized = normalizeArgs(args, false);
      if (!normalized) return originalHttpRequest.apply(this, args);
      const { options, callback } = normalized;
      const target = `http://${options.hostname}:${options.port}${options.path || '/'}`;
      const headers = { ...(options.headers || {}), Host: options.hostname + (options.port === 80 ? '' : ':' + options.port) };
      if (proxyAuth) headers['Proxy-Authorization'] = proxyAuth;
      return originalHttpRequest.call(this, {
        ...options, hostname: proxyHost, port: proxyPort, path: target, headers, agent: false,
      }, callback);
    };

    const originalHttpsRequest = https.request;
    https.request = function patchedHttpsRequest(...args) {
      const normalized = normalizeArgs(args, true);
      if (!normalized) return originalHttpsRequest.apply(this, args);
      const { options, callback } = normalized;
      return originalHttpsRequest.call(this, { ...options, agent: tunnelAgent }, callback);
    };
    http.get = function patchedHttpGet(...args) {
      const req = http.request(...args);
      req.end();
      return req;
    };
    https.get = function patchedHttpsGet(...args) {
      const req = https.request(...args);
      req.end();
      return req;
    };

    // global fetch (undici) ignores http/https patches and env proxies, so
    // route proxied hosts through the patched request stack and hand back a
    // real Response. Direct/bypass hosts keep the original fetch untouched.
    const originalFetch = globalThis.fetch;
    if (typeof originalFetch === 'function' && typeof Response === 'function') {
      globalThis.fetch = async function patchedFetch(input, init = {}) {
        const urlText = typeof input === 'string' ? input
          : input instanceof URL ? input.toString()
          : input && input.url;
        let url;
        try { url = new URL(urlText); } catch (_) { return originalFetch(input, init); }
        if ((url.protocol !== 'http:' && url.protocol !== 'https:') || !shouldProxy(url.hostname)) {
          return originalFetch(input, init);
        }
        const method = (init.method || (input && input.method) || 'GET').toUpperCase();
        const headers = {};
        const headerSource = init.headers || (input && input.headers);
        if (headerSource) {
          if (typeof headerSource.forEach === 'function') headerSource.forEach((v, k) => { headers[k] = v; });
          else if (Array.isArray(headerSource)) headerSource.forEach(([k, v]) => { headers[k] = v; });
          else Object.assign(headers, headerSource);
        }
        let body = init.body;
        if (body == null && input && typeof input !== 'string' && !(input instanceof URL) && method !== 'GET' && method !== 'HEAD') {
          try { body = Buffer.from(await input.clone().arrayBuffer()); } catch (_) {}
        }
        if (body != null && typeof body !== 'string' && !Buffer.isBuffer(body)) {
          if (body instanceof ArrayBuffer) body = Buffer.from(body);
          else if (ArrayBuffer.isView(body)) body = Buffer.from(body.buffer, body.byteOffset, body.byteLength);
          else if (typeof URLSearchParams !== 'undefined' && body instanceof URLSearchParams) body = body.toString();
          else return originalFetch(input, init);
        }
        const follow = init.redirect !== 'manual' && init.redirect !== 'error';
        let current = url;
        let currentMethod = method;
        let currentBody = body;
        for (let hop = 0; hop <= 5; hop++) {
          const response = await new Promise((resolve, reject) => {
            const requestFn = current.protocol === 'https:' ? https.request : http.request;
            const req = requestFn({
              hostname: current.hostname,
              port: current.port ? Number(current.port) : (current.protocol === 'https:' ? 443 : 80),
              path: current.pathname + current.search,
              method: currentMethod,
              headers,
            }, (res) => {
              const chunks = [];
              res.on('data', (chunk) => chunks.push(chunk));
              res.on('end', () => resolve({ res, buffer: Buffer.concat(chunks) }));
              res.on('error', reject);
            });
            req.on('error', reject);
            if (init.signal) {
              if (init.signal.aborted) { req.destroy(new Error('AbortError')); return; }
              init.signal.addEventListener('abort', () => req.destroy(new Error('AbortError')), { once: true });
            }
            if (currentBody != null && currentMethod !== 'GET' && currentMethod !== 'HEAD') req.write(currentBody);
            req.end();
          });
          const status = response.res.statusCode || 0;
          const location = response.res.headers.location;
          if (follow && [301, 302, 303, 307, 308].includes(status) && location && hop < 5) {
            current = new URL(location, current);
            if (status === 303 || ((status === 301 || status === 302) && currentMethod === 'POST')) {
              currentMethod = 'GET';
              currentBody = undefined;
            }
            continue;
          }
          const responseHeaders = new Headers();
          Object.entries(response.res.headers).forEach(([key, value]) => {
            if (Array.isArray(value)) value.forEach((v) => responseHeaders.append(key, v));
            else if (value != null) responseHeaders.set(key, value);
          });
          const nullBody = status === 204 || status === 205 || status === 304;
          return new Response(nullBody ? null : response.buffer, {
            status: status || 200,
            statusText: response.res.statusMessage || '',
            headers: responseHeaders,
          });
        }
        throw new Error('proxy fetch: too many redirects');
      };
    }
    try { console.log(`[service-proxy] ${proxy.protocol}//${proxyHost}:${proxyPort} bypass=${bypass.length}`); } catch (_) {}
  }
}
module.exports = {};

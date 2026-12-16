'use strict';

const tcp = require('net');
const http = require('http');
const https = require('https');
const tls = require('tls');
const { Readable } = require('stream');

let directBypassVpn = true;

let electronModule = null;
function getElectron() {
  if (electronModule !== null) return electronModule;
  if (process.versions && process.versions.electron) {
    try {
      electronModule = require('electron');
      return electronModule;
    } catch (_) {}
  }
  electronModule = false;
  return false;
}

/**
 * Uses Electron net.fetch so Chromium's session proxy rules (e.g. FlClash 127.0.0.1:7890)
 * and browser TLS fingerprint apply cleanly, with safe fallback to Node fetch.
 */
async function appFetch(url, options = {}) {
  const el = getElectron();
  const hasNetFetch = !!(el && el.net && typeof el.net.fetch === 'function' && el.app?.isReady?.());
  const isHitmo = /hitmotop\.com|hitmcdn\.com/i.test(String(url || ''));

  if (directBypassVpn && !isHitmo) {
    try {
      const resp = await globalThis.fetch(url, options);
      if (resp && resp.status !== 403) return resp;
      if (hasNetFetch && !options?.signal?.aborted) {
        try {
          const netResp = await el.net.fetch(url, options);
          if (netResp && netResp.status !== 403) return netResp;
        } catch (_) {}
      }
      return resp;
    } catch (err) {
      if (hasNetFetch && !options?.signal?.aborted) {
        return el.net.fetch(url, options);
      }
      throw err;
    }
  }
  if (hasNetFetch) {
    try {
      return await el.net.fetch(url, options);
    } catch (err) {
      if (!options?.signal?.aborted && directBypassVpn) {
        return globalThis.fetch(url, options);
      }
      throw err;
    }
  }
  return globalThis.fetch(url, options);
}

const _proxyHealthCache = new Map(); // proxyUrl -> { ok, ts }

function probeLocalProxy(host, port, timeoutMs = 1200) {
  return new Promise((resolve) => {
    const socket = tcp.createConnection({ host, port });
    let done = false;
    const finish = (ok) => {
      if (done) return;
      done = true;
      socket.destroy();
      resolve(ok);
    };
    socket.setTimeout(timeoutMs);
    socket.once('connect', () => {
      // Verify the local proxy actually forwards HTTP CONNECT rather than hanging dead
      socket.write('CONNECT www.youtube.com:443 HTTP/1.1\r\nHost: www.youtube.com:443\r\n\r\n');
    });
    socket.once('data', (chunk) => {
      const line = String(chunk || '').split('\r\n')[0];
      finish(/\b200\b/.test(line));
    });
    socket.once('timeout', () => finish(false));
    socket.once('error', () => finish(false));
  });
}

function formatProxyRule(rawUrl) {
  const clean = String(rawUrl || '').trim();
  if (!clean) return '';
  if (clean.startsWith('socks5://') || clean.startsWith('socks4://')) {
    return clean;
  }
  const stripped = clean.replace(/^https?:\/\//i, '').replace(/\/+$/, '');
  return `http=${stripped};https=${stripped}`;
}

async function detectAutoProxyUrl() {
  const envProxy = process.env.HTTPS_PROXY || process.env.https_proxy || process.env.HTTP_PROXY || process.env.http_proxy;
  if (envProxy) return envProxy.trim();

  // FlClash / Clash default mixed & HTTP/SOCKS ports
  const candidates = [7890, 7891, 10809, 10808, 20171];
  for (const port of candidates) {
    const proxyUrl = `http://127.0.0.1:${port}`;
    const cached = _proxyHealthCache.get(proxyUrl);
    if (cached && Date.now() - cached.ts < 45_000) {
      if (cached.ok) return proxyUrl;
      continue;
    }
    const ok = await probeLocalProxy('127.0.0.1', port);
    _proxyHealthCache.set(proxyUrl, { ok, ts: Date.now() });
    if (ok) return proxyUrl;
  }
  return null;
}

async function applyProxySettings(settings = {}) {
  const el = getElectron();
  const ses = el && el.session && el.session.defaultSession;
  const mode = settings.proxyMode || 'direct';

  if (mode === 'direct') {
    directBypassVpn = true;
    for (const k of ['HTTP_PROXY', 'HTTPS_PROXY', 'ALL_PROXY', 'http_proxy', 'https_proxy', 'all_proxy']) {
      delete process.env[k];
    }
    if (ses) await ses.setProxy({ mode: 'direct' });
    return { mode, active: false, url: null, label: 'Напрямую (в обход VPN / прокси)' };
  }
  directBypassVpn = false;

  if (mode === 'custom') {
    const url = (settings.proxyUrl || 'http://127.0.0.1:7890').trim();
    const rule = formatProxyRule(url);
    if (ses && rule) {
      await ses.setProxy({ proxyRules: rule, proxyBypassRules: '<local>' });
    }
    return { mode, active: !!rule, url, label: `Прокси (${url})` };
  }

  // Auto mode: prefer FlClash/env proxy if port is open, otherwise system proxy
  const detected = await detectAutoProxyUrl();
  if (detected) {
    const rule = formatProxyRule(detected);
    if (ses && rule) {
      await ses.setProxy({ proxyRules: rule, proxyBypassRules: '<local>' });
    }
    return { mode, active: true, url: detected, label: `FlClash / Прокси (${detected.replace(/^https?:\/\//, '')})` };
  }

  if (ses) await ses.setProxy({ mode: 'system' });
  return { mode, active: false, url: null, label: 'Системное / прямое' };
}

function fetchViaHttpProxy(targetUrl, proxyUrl, headers = {}) {
  return new Promise((resolve, reject) => {
    let target;
    let proxy;
    try {
      target = new URL(targetUrl);
      proxy = new URL(proxyUrl);
    } catch (e) {
      return reject(e);
    }
    const targetPort = Number(target.port) || (target.protocol === 'https:' ? 443 : 80);
    const proxyPort = Number(proxy.port) || 8080;
    const connectReq = http.request({
      host: proxy.hostname,
      port: proxyPort,
      method: 'CONNECT',
      path: `${target.hostname}:${targetPort}`
    });
    connectReq.setTimeout(10000, () => connectReq.destroy(new Error('Proxy connect timeout')));
    connectReq.on('error', reject);
    connectReq.on('connect', (res, socket) => {
      if (res.statusCode !== 200) {
        socket.destroy();
        return reject(new Error(`Proxy CONNECT ${res.statusCode}`));
      }
      const isHttps = target.protocol === 'https:';
      const transport = isHttps ? https : http;
      const req = transport.request({
        host: target.hostname,
        port: targetPort,
        path: `${target.pathname}${target.search}`,
        method: 'GET',
        headers,
        agent: false,
        createConnection: () => isHttps ? tls.connect({ socket, servername: target.hostname }) : socket
      }, (upRes) => {
        if (upRes.statusCode >= 300 && upRes.statusCode < 400 && upRes.headers.location) {
          upRes.resume();
          const nextUrl = new URL(upRes.headers.location, target).toString();
          return fetchViaHttpProxy(nextUrl, proxyUrl, headers).then(resolve, reject);
        }
        const hdrs = new Headers();
        for (const [k, v] of Object.entries(upRes.headers || {})) {
          if (v !== undefined) hdrs.set(k, Array.isArray(v) ? v.join(', ') : String(v));
        }
        resolve({
          ok: upRes.statusCode >= 200 && upRes.statusCode < 400,
          status: upRes.statusCode || 502,
          headers: hdrs,
          body: Readable.toWeb(upRes)
        });
      });
      req.setTimeout(25000, () => req.destroy(new Error('Upstream timeout')));
      req.on('error', reject);
      req.end();
    });
    connectReq.end();
  });
}

module.exports = { appFetch, applyProxySettings, detectAutoProxyUrl, fetchViaHttpProxy };

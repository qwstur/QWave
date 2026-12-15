'use strict';

const tcp = require('net');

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
 * apply uniformly to Yandex API, streaming, downloads, and playlist imports.
 */
function appFetch(url, options = {}) {
  if (directBypassVpn) {
    return globalThis.fetch(url, options);
  }
  const el = getElectron();
  if (el && el.net && typeof el.net.fetch === 'function' && el.app?.isReady?.()) {
    return el.net.fetch(url, options);
  }
  return globalThis.fetch(url, options);
}

function probeLocalProxy(host, port, timeoutMs = 180) {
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
    socket.once('connect', () => finish(true));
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
    if (await probeLocalProxy('127.0.0.1', port)) {
      return `http://127.0.0.1:${port}`;
    }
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

module.exports = { appFetch, applyProxySettings, detectAutoProxyUrl };

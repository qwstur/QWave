'use strict';

const http = require('http');
const net = require('net');
const dns = require('dns');

const dohCache = new Map();

async function resolveViaDoh(hostname) {
  if (net.isIP(hostname)) return hostname;
  const cached = dohCache.get(hostname);
  if (cached && Date.now() - cached.ts < 300_000) return cached.ip;

  const endpoints = [
    `https://1.1.1.1/dns-query?name=${encodeURIComponent(hostname)}&type=A`,
    `https://dns.google/resolve?name=${encodeURIComponent(hostname)}&type=A`
  ];
  for (const url of endpoints) {
    try {
      const ctrl = new AbortController();
      const timer = setTimeout(() => ctrl.abort(), 2200);
      const resp = await globalThis.fetch(url, {
        headers: { Accept: 'application/dns-json' },
        signal: ctrl.signal
      });
      clearTimeout(timer);
      if (!resp.ok) continue;
      const json = await resp.json();
      const ans = (json?.Answer || []).find(a => a.type === 1 && net.isIP(a.data));
      if (ans?.data) {
        dohCache.set(hostname, { ip: ans.data, ts: Date.now() });
        return ans.data;
      }
    } catch (_) {}
  }
  return new Promise((resolve) => {
    dns.lookup(hostname, { family: 4 }, (err, address) => resolve(err ? hostname : address));
  });
}

class YouTubeDpiBypassProxy {
  constructor() {
    this.server = null;
    this.port = 0;
  }

  async ensureStarted() {
    if (this.server && this.port > 0) return `http://127.0.0.1:${this.port}`;
    await new Promise((resolve, reject) => {
      const srv = http.createServer((_req, res) => {
        res.writeHead(405);
        res.end('CONNECT only');
      });
      srv.on('connect', async (req, clientSocket, head) => {
        const [rawHost, rawPort] = String(req.url || '').split(':');
        const port = Number(rawPort) || 443;
        if (!rawHost) {
          clientSocket.destroy();
          return;
        }
        try {
          const targetIp = await resolveViaDoh(rawHost);
          const remoteSocket = net.createConnection({ host: targetIp, port });
          remoteSocket.setNoDelay(true);
          clientSocket.setNoDelay(true);

          let splitDone = false;
          remoteSocket.once('connect', () => {
            clientSocket.write('HTTP/1.1 200 Connection Established\r\n\r\n');
            if (head && head.length) {
              remoteSocket.write(head);
            }
            clientSocket.on('data', (chunk) => {
              if (remoteSocket.destroyed) return;
              // Split initial TLS ClientHello record across tiny TCP segments to evade DPI SNI inspection
              if (!splitDone && chunk.length > 8 && chunk[0] === 0x16) {
                splitDone = true;
                remoteSocket.write(chunk.subarray(0, 1));
                setTimeout(() => {
                  if (!remoteSocket.destroyed) remoteSocket.write(chunk.subarray(1, 3));
                  setTimeout(() => {
                    if (!remoteSocket.destroyed) remoteSocket.write(chunk.subarray(3));
                  }, 4);
                }, 4);
              } else {
                remoteSocket.write(chunk);
              }
            });
            remoteSocket.pipe(clientSocket);
          });

          remoteSocket.on('error', () => clientSocket.destroy());
          clientSocket.on('error', () => remoteSocket.destroy());
          clientSocket.on('close', () => remoteSocket.destroy());
          remoteSocket.on('close', () => clientSocket.destroy());
        } catch (_) {
          clientSocket.destroy();
        }
      });
      srv.once('error', reject);
      srv.listen(0, '127.0.0.1', () => {
        this.server = srv;
        this.port = srv.address().port;
        resolve();
      });
    });
    return `http://127.0.0.1:${this.port}`;
  }

  stop() {
    if (this.server) {
      try { this.server.close(); } catch (_) {}
      this.server = null;
      this.port = 0;
    }
  }
}

const youtubeBypassProxy = new YouTubeDpiBypassProxy();
module.exports = { youtubeBypassProxy, resolveViaDoh };

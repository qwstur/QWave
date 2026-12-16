'use strict';

const net = require('net');
const path = require('path');
const crypto = require('crypto');

const OP_HANDSHAKE = 0;
const OP_FRAME = 1;
const OP_CLOSE = 2;
const OP_PING = 3;
const OP_PONG = 4;

const DEFAULT_CLIENT_ID = '463151177836658699';

function encodeFrame(opcode, payload) {
  const json = Buffer.from(JSON.stringify(payload), 'utf8');
  const buf = Buffer.alloc(8 + json.length);
  buf.writeInt32LE(opcode, 0);
  buf.writeInt32LE(json.length, 4);
  json.copy(buf, 8);
  return buf;
}

function getIpcSocketCandidates() {
  if (process.platform === 'win32') {
    return [0, 1, 2, 3].map(i => `\\\\?\\pipe\\discord-ipc-${i}`);
  }
  const dirs = [
    process.env.XDG_RUNTIME_DIR,
    process.env.TMPDIR,
    process.env.TMP,
    process.env.TEMP,
    '/run/user/1000',
    '/tmp'
  ].filter(Boolean);
  const paths = [];
  for (const dir of [...new Set(dirs)]) {
    for (let i = 0; i < 4; i++) {
      paths.push(path.join(dir, `discord-ipc-${i}`));
      paths.push(path.join(dir, 'app', 'com.discordapp.Discord', `discord-ipc-${i}`));
    }
  }
  return paths;
}

class DiscordRpcClient {
  constructor() {
    this.socket = null;
    this.ready = false;
    this.connecting = false;
    this.enabled = true;
    this.showTelegramButton = true;
    this.clientId = DEFAULT_CLIENT_ID;
    this.pendingState = null;
    this.recvBuf = Buffer.alloc(0);
    this.reconnectTimer = null;
  }

  setShowTelegramButton(show) {
    this.showTelegramButton = show !== false;
    if (this.enabled && this.ready && this.pendingState) {
      this.updatePlayback(this.pendingState);
    }
  }

  setEnabled(enabled) {
    this.enabled = !!enabled;
    if (!this.enabled) {
      this.clearActivity();
      this.destroy();
    } else if (this.pendingState) {
      this.updatePlayback(this.pendingState);
    }
  }

  connect() {
    if (!this.enabled || this.connecting || (this.socket && !this.socket.destroyed)) return;
    this.connecting = true;
    const candidates = getIpcSocketCandidates();
    let idx = 0;

    const tryNext = () => {
      if (idx >= candidates.length || !this.enabled) {
        this.connecting = false;
        this.scheduleReconnect();
        return;
      }
      const sockPath = candidates[idx++];
      const sock = net.createConnection(sockPath);
      let opened = false;

      sock.once('connect', () => {
        opened = true;
        this.connecting = false;
        this.socket = sock;
        this.recvBuf = Buffer.alloc(0);
        try {
          sock.write(encodeFrame(OP_HANDSHAKE, { v: 1, client_id: this.clientId }));
        } catch (_) {}
      });

      sock.on('data', (chunk) => this.handleData(chunk));
      sock.on('error', () => {
        sock.destroy();
        if (!opened) tryNext();
        else {
          this.ready = false;
          this.socket = null;
          this.scheduleReconnect();
        }
      });
      sock.on('close', () => {
        this.ready = false;
        if (this.socket === sock) this.socket = null;
        if (opened && this.enabled) this.scheduleReconnect();
      });
    };

    tryNext();
  }

  scheduleReconnect() {
    if (this.reconnectTimer || !this.enabled) return;
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (this.enabled && !this.socket) this.connect();
    }, 15000);
  }

  handleData(chunk) {
    this.recvBuf = Buffer.concat([this.recvBuf, chunk]);
    while (this.recvBuf.length >= 8) {
      const op = this.recvBuf.readInt32LE(0);
      const len = this.recvBuf.readInt32LE(4);
      if (len < 0 || len > 1024 * 1024) {
        this.destroy();
        return;
      }
      if (this.recvBuf.length < 8 + len) break;
      const bodyStr = this.recvBuf.slice(8, 8 + len).toString('utf8');
      this.recvBuf = this.recvBuf.slice(8 + len);
      if (op === OP_PING) {
        try { this.socket?.write(encodeFrame(OP_PONG, {})); } catch (_) {}
      } else if (op === OP_CLOSE) {
        this.destroy();
      } else if (op === OP_FRAME) {
        try {
          const msg = JSON.parse(bodyStr);
          if (msg?.evt === 'READY') {
            this.ready = true;
            if (this.pendingState) this.sendActivity(this.pendingState);
          }
        } catch (_) {}
      }
    }
  }

  updatePlayback(state) {
    this.pendingState = state || null;
    if (!this.enabled) return;
    if (!this.socket || this.socket.destroyed) {
      this.connect();
      return;
    }
    if (!this.ready) return;
    if (!state || !state.isPlaying || !state.title) {
      this.clearActivity();
      return;
    }
    this.sendActivity(state);
  }

  sendActivity(state) {
    if (!this.socket || !this.ready || this.socket.destroyed) return;
    const nowMs = Date.now();
    const posMs = Math.max(0, Number(state.positionMs) || 0);
    const durMs = Math.max(0, Number(state.durationMs) || 0);
    const timestamps = durMs > 0
      ? { start: Math.max(0, nowMs - posMs), end: nowMs + Math.max(1000, durMs - posMs) }
      : { start: nowMs };

    const title = String(state.title || '').trim();
    const artist = String(state.artist || '').trim();
    if (!title) {
      this.clearActivity();
      return;
    }

    const activity = {
      type: 2, // Listening
      name: 'QWave',
      details: (title.length < 2 ? `${title} ` : title).slice(0, 128),
      ...(artist ? { state: (artist.length < 2 ? `${artist} ` : artist).slice(0, 128) } : {}),
      timestamps,
      assets: {
        large_image: (state.coverUrl && /^https?:\/\//i.test(state.coverUrl)) ? state.coverUrl : 'qwsturs_logo'
      },
      ...(this.showTelegramButton !== false ? {
        buttons: [
          { label: 'ТГК · @qwstur', url: 'https://t.me/qwstur' }
        ]
      } : {}),
      instance: false
    };

    const payload = {
      cmd: 'SET_ACTIVITY',
      args: { pid: process.pid, activity },
      nonce: crypto.randomUUID()
    };
    try {
      this.socket.write(encodeFrame(OP_FRAME, payload));
    } catch (_) {}
  }

  clearActivity() {
    if (!this.socket || !this.ready || this.socket.destroyed) return;
    const payload = {
      cmd: 'SET_ACTIVITY',
      args: { pid: process.pid, activity: null },
      nonce: crypto.randomUUID()
    };
    try {
      this.socket.write(encodeFrame(OP_FRAME, payload));
    } catch (_) {}
  }

  destroy() {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    this.ready = false;
    this.connecting = false;
    if (this.socket) {
      try { this.socket.end(); } catch (_) {}
      try { this.socket.destroy(); } catch (_) {}
      this.socket = null;
    }
  }
}

module.exports = { DiscordRpcClient };

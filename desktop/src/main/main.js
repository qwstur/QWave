'use strict';

try { require('dns').setDefaultResultOrder('ipv4first'); } catch (_) {}

const {
  app,
  BrowserWindow,
  ipcMain,
  protocol,
  Tray,
  Menu,
  nativeImage,
  globalShortcut,
  Notification,
  dialog,
  shell,
  net,
  screen
} = require('electron');
const fs = require('fs');
const path = require('path');
const os = require('os');
const crypto = require('crypto');
const { Readable } = require('stream');
const { execFile } = require('child_process');

const { AppStore } = require('./store');
const { StreamingEngine, guessMimeFromPath, WEB_UA } = require('./streamingEngine');
const { LyricsEngine } = require('./lyricsEngine');
const { PlaylistImporter } = require('./playlistImporter');
const { scanLocalFolders } = require('./localScanner');
const { appFetch, applyProxySettings, fetchViaHttpProxy } = require('./netClient');
const { youtubeBypassProxy } = require('./youtubeBypass');
const { DiscordRpcClient } = require('./discordRpc');

const discordRpc = new DiscordRpcClient();

// Enable native Linux MPRIS2 / Windows SMTC / macOS Media Keys & locked hardware GPU compositing (60/120+ FPS)
app.setName('QWave');
if (process.platform === 'win32') {
  app.setAppUserModelId('dev.qwstur.qwave');
}
app.commandLine.appendSwitch('ignore-gpu-blocklist');
app.commandLine.appendSwitch('enable-gpu-rasterization');
app.commandLine.appendSwitch('enable-zero-copy');
app.commandLine.appendSwitch('enable-accelerated-2d-canvas');
app.commandLine.appendSwitch('enable-smooth-scrolling');
app.commandLine.appendSwitch(
  'enable-features',
  process.platform === 'linux'
    ? 'HardwareMediaKeyHandling,MediaSessionService,CanvasOopRasterization,VaapiVideoDecoder'
    : 'HardwareMediaKeyHandling,MediaSessionService,CanvasOopRasterization'
);

const gotSingleInstanceLock = app.requestSingleInstanceLock();
if (!gotSingleInstanceLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
    }
  });
}

// Register custom protocol BEFORE app is ready so Web Audio API (5-band EQ & Waveform) works with zero CORS restrictions!
protocol.registerSchemesAsPrivileged([
  {
    scheme: 'qwsturs-media',
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      corsEnabled: true,
      stream: true
    }
  }
]);

const store = new AppStore();
const streaming = new StreamingEngine(store);
const lyricsEngine = new LyricsEngine(store);
const importer = new PlaylistImporter(streaming, store);

let mainWindow = null;
let tray = null;
let isQuitting = false;
let currentTrayState = { isPlaying: false, title: 'Ничего не играет', artist: 'QWave' };
let activeSearchId = 0;
const activeDownloads = new Set();
let playlistDownloadState = { active: false, cancelled: false, playlistId: null };
let networkStatus = { mode: 'auto', active: false, url: null, label: 'Системное / прямое' };

function getAssetPath(...parts) {
  return path.join(__dirname, '..', '..', 'assets', ...parts);
}

function sendToRenderer(channel, payload) {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send(channel, payload);
  }
}

// -----------------------------------------------------------------------------
// Custom qwsturs-media:// Protocol (0ms local file Range streaming + Online Proxy)
// -----------------------------------------------------------------------------
function normalizeHighResCoverUrl(rawUrl) {
  let s = String(rawUrl || '').trim();
  if (!/^https?:\/\//i.test(s)) return s;
  try {
    const u = new URL(s);
    if (u.hostname.includes('piped') && u.searchParams.get('host')) {
      u.hostname = u.searchParams.get('host');
      u.searchParams.delete('host');
      s = u.toString();
    }
  } catch (_) {}
  if (/googleusercontent\.com|ggpht\.com/i.test(s)) {
    s = s
      .replace(/=w\d+-h\d+[^?&#]*/gi, '=w1000-h1000-l95-rj')
      .replace(/=s\d+[^?&#]*/gi, '=s1000-rj');
  } else if (/yandex\.|yandex\.net/i.test(s)) {
    s = s.replace(/\/(?:50x50|100x100|150x150|200x200|300x300|400x400|600x600|%%)(?=$|[?/#])/g, '/1000x1000');
  } else if (/sndcdn\.com/i.test(s)) {
    s = s.replace(/-(?:small|badge|t67x67|t120x120|t200x200|t300x300|large)(?=\.)/gi, '-t500x500');
  }
  return s;
}

async function fetchOrLoadCoverBuffer(targetUrl) {
  if (!targetUrl || !/^https?:\/\//i.test(targetUrl)) return null;
  const normalizedUrl = normalizeHighResCoverUrl(targetUrl);
  const coversDir = path.join(app.getPath('userData'), 'covers');
  if (!fs.existsSync(coversDir)) fs.mkdirSync(coversDir, { recursive: true });
  const hash = crypto.createHash('sha1').update(normalizedUrl).digest('hex');
  const imgPath = path.join(coversDir, `${hash}.bin`);
  const mimePath = path.join(coversDir, `${hash}.mime`);

  if (fs.existsSync(imgPath)) {
    const buf = fs.readFileSync(imgPath);
    if (buf.length > 512) {
      const mime = fs.existsSync(mimePath) ? fs.readFileSync(mimePath, 'utf8').trim() : 'image/jpeg';
      return { buf, mime: mime || 'image/jpeg' };
    }
  }

  let fetchUrl = normalizedUrl;
  const candidates = [];
  if (/i\.ytimg\.com\/vi\/([^/]+)\/(hqdefault|mqdefault|default)\.jpg/i.test(fetchUrl)) {
    candidates.push(fetchUrl.replace(/\/(hqdefault|mqdefault|default)\.jpg/i, '/maxresdefault.jpg'));
    candidates.push(fetchUrl.replace(/\/(hqdefault|mqdefault|default)\.jpg/i, '/sddefault.jpg'));
  }
  candidates.push(fetchUrl);
  if (fetchUrl !== targetUrl) candidates.push(targetUrl);

  const coverHeaders = { 'User-Agent': WEB_UA };
  if (/hitmcdn|hitmotop/i.test(fetchUrl)) {
    coverHeaders.Referer = 'https://rus.hitmotop.com/';
  }

  const fetchWithCap = async (urlToFetch) => {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 4000);
    try {
      return await appFetch(urlToFetch, {
        headers: coverHeaders,
        redirect: 'follow',
        signal: ctrl.signal
      });
    } catch (_) {
      return null;
    } finally {
      clearTimeout(t);
    }
  };

  let upstream = null;
  for (const cand of candidates) {
    const resp = await fetchWithCap(cand);
    const ctype = (resp?.headers?.get('content-type') || '').toLowerCase();
    if (resp && resp.ok && ctype.startsWith('image/')) {
      upstream = resp;
      break;
    }
  }
  if (!upstream || !upstream.ok) return null;
  const mime = (upstream.headers.get('content-type') || 'image/jpeg').split(';')[0].trim();
  if (!mime.startsWith('image/')) return null;
  const buf = Buffer.from(await upstream.arrayBuffer());
  if (buf.length > 64) {
    try {
      fs.writeFileSync(imgPath, buf);
      fs.writeFileSync(mimePath, mime);
    } catch (_) {}
  }
  return { buf, mime };
}

function extractDominantHexFromBuffer(buf) {
  if (!buf || !buf.length) return null;
  try {
    const img = nativeImage.createFromBuffer(buf);
    if (img.isEmpty()) return null;
    const resized = img.resize({ width: 16, height: 16 });
    const bmp = resized.toBitmap();
    let best = null;
    let bestScore = -1;
    let sumR = 0, sumG = 0, sumB = 0, count = 0;
    for (let i = 0; i + 3 < bmp.length; i += 4) {
      const b = bmp[i];
      const g = bmp[i + 1];
      const r = bmp[i + 2];
      const a = bmp[i + 3];
      if (a < 40) continue;
      sumR += r; sumG += g; sumB += b; count++;
      const max = Math.max(r, g, b);
      const min = Math.min(r, g, b);
      const lum = (max + min) / 510;
      const sat = max === 0 ? 0 : (max - min) / max;
      const score = sat * (1 - Math.abs(lum - 0.56));
      if (score > bestScore && max > 42 && sat > 0.12) {
        bestScore = score;
        const relLum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255;
        const targetLum = 0.50;
        const mix = relLum < targetLum ? Math.min(0.72, (targetLum - relLum) / Math.max(0.05, 1 - relLum)) : 0;
        const lr = Math.min(248, Math.round(r + (255 - r) * mix));
        const lg = Math.min(248, Math.round(g + (255 - g) * mix));
        const lb = Math.min(248, Math.round(b + (255 - b) * mix));
        best = `#${[lr, lg, lb].map(n => n.toString(16).padStart(2, '0')).join('')}`;
      }
    }
    if (!best && count > 0) {
      const ar = Math.min(235, Math.max(165, Math.round(sumR / count + 90)));
      const ag = Math.min(238, Math.max(170, Math.round(sumG / count + 92)));
      const ab = Math.min(245, Math.max(180, Math.round(sumB / count + 98)));
      best = `#${[ar, ag, ab].map(n => n.toString(16).padStart(2, '0')).join('')}`;
    }
    return best;
  } catch (_) {
    return null;
  }
}

function registerMediaProtocol() {
  protocol.handle('qwsturs-media', async (request) => {
    try {
      const parsed = new URL(request.url);
      if (parsed.hostname === 'local') {
        const filePath = parsed.searchParams.get('path');
        if (!filePath || !fs.existsSync(filePath)) {
          return new Response('File not found', { status: 404 });
        }
        const stat = fs.statSync(filePath);
        const total = stat.size;
        const mime = guessMimeFromPath(filePath);
        const rangeHeader = request.headers.get('range');

        if (rangeHeader) {
          const m = rangeHeader.match(/bytes=(\d+)-(\d*)/);
          const start = m ? parseInt(m[1], 10) : 0;
          const end = m && m[2] ? Math.min(parseInt(m[2], 10), total - 1) : total - 1;
          const chunkSize = Math.max(0, end - start + 1);
          const nodeStream = fs.createReadStream(filePath, { start, end });
          return new Response(Readable.toWeb(nodeStream), {
            status: 206,
            headers: {
              'Content-Type': mime,
              'Content-Length': String(chunkSize),
              'Content-Range': `bytes ${start}-${end}/${total}`,
              'Accept-Ranges': 'bytes',
              'Access-Control-Allow-Origin': '*'
            }
          });
        }

        const nodeStream = fs.createReadStream(filePath);
        return new Response(Readable.toWeb(nodeStream), {
          status: 200,
          headers: {
            'Content-Type': mime,
            'Content-Length': String(total),
            'Accept-Ranges': 'bytes',
            'Access-Control-Allow-Origin': '*'
          }
        });
      }

      if (parsed.hostname === 'cache') {
        const key = parsed.searchParams.get('key');
        const sess = streaming.getActiveCacheSession(key);
        if (!sess) {
          return new Response('Cache session expired', { status: 404 });
        }
        const total = sess.expectedLen > 0 ? sess.expectedLen : (sess.isFinished ? sess.bytesWritten : 0);
        const rangeHeader = request.headers.get('range');
        let start = 0;
        let end = total > 0 ? total - 1 : -1;
        let isPartial = false;
        if (rangeHeader) {
          const m = rangeHeader.match(/bytes=(\d+)-(\d*)/);
          if (m) {
            start = parseInt(m[1], 10) || 0;
            if (m[2]) end = total > 0 ? Math.min(parseInt(m[2], 10), total - 1) : parseInt(m[2], 10);
            isPartial = true;
          }
        }
        let cursor = start;
        let closed = false;
        const bodyStream = new ReadableStream({
          async pull(controller) {
            let idleSince = Date.now();
            while (!closed) {
              if (sess.error && !sess.outPath) {
                closed = true;
                controller.error(new Error(sess.error));
                return;
              }
              const availEnd = sess.bytesWritten;
              const targetFile = (sess.outPath && fs.existsSync(sess.outPath))
                ? sess.outPath
                : (fs.existsSync(sess.partPath) ? sess.partPath : sess.outPath);
              const maxEnd = end >= 0 ? Math.min(availEnd - 1, end) : availEnd - 1;
              if (maxEnd >= cursor && targetFile && fs.existsSync(targetFile)) {
                const toRead = Math.min(64 * 1024, maxEnd - cursor + 1);
                let fd = null;
                try {
                  fd = fs.openSync(targetFile, 'r');
                  const buf = Buffer.allocUnsafe(toRead);
                  const bytesRead = fs.readSync(fd, buf, 0, toRead, cursor);
                  if (bytesRead > 0) {
                    cursor += bytesRead;
                    idleSince = Date.now();
                    controller.enqueue(buf.subarray(0, bytesRead));
                    if (end >= 0 && cursor > end) {
                      closed = true;
                      controller.close();
                    }
                    return;
                  }
                } catch (_) {
                  // File may be mid-rename to sess.outPath; retry next tick
                } finally {
                  if (fd !== null) try { fs.closeSync(fd); } catch (_) {}
                }
              }
              if (sess.isFinished && cursor >= sess.bytesWritten) {
                closed = true;
                controller.close();
                return;
              }
              if (Date.now() - idleSince > 45_000) {
                closed = true;
                controller.error(new Error('Cache stream read timeout'));
                return;
              }
              await new Promise(r => setTimeout(r, 25));
            }
          },
          cancel() {
            closed = true;
          }
        });
        const hdrs = {
          'Content-Type': sess.mimeType || 'audio/mpeg',
          'Accept-Ranges': 'bytes',
          'Access-Control-Allow-Origin': '*'
        };
        if (isPartial && total > 0 && end >= start) {
          hdrs['Content-Length'] = String(end - start + 1);
          hdrs['Content-Range'] = `bytes ${start}-${end}/${total}`;
          return new Response(bodyStream, { status: 206, headers: hdrs });
        }
        if (total > 0) hdrs['Content-Length'] = String(total);
        return new Response(bodyStream, { status: 200, headers: hdrs });
      }

      if (parsed.hostname === 'proxy') {
        const trackId = parsed.searchParams.get('id');
        const entry = streaming.getCachedStream(trackId);
        if (!entry || !entry.audioUrl) {
          return new Response('Stream expired', { status: 404 });
        }
        const upstreamHeaders = {
          'User-Agent': WEB_UA,
          ...(entry.headers || {})
        };
        const rangeHeader = request.headers.get('range');
        if (rangeHeader) upstreamHeaders.Range = rangeHeader;

        let upstream = null;
        if (entry.usedProxyUrl) {
          try {
            upstream = await fetchViaHttpProxy(entry.audioUrl, entry.usedProxyUrl, upstreamHeaders);
          } catch (_) {
            upstream = null;
          }
        }
        if (!upstream || (!upstream.ok && upstream.status >= 400)) {
          try {
            upstream = await globalThis.fetch(entry.audioUrl, {
              headers: upstreamHeaders,
              redirect: 'follow'
            });
          } catch (_) {
            upstream = null;
          }
        }
        if (!upstream || (!upstream.ok && upstream.status >= 400)) {
          try {
            upstream = await net.fetch(entry.audioUrl, {
              headers: upstreamHeaders,
              redirect: 'follow',
              bypassCustomProtocolHandlers: true
            });
          } catch (_) {
            upstream = null;
          }
        }
        if (!upstream || (!upstream.ok && upstream.status >= 400)) {
          try {
            const bpUrl = await youtubeBypassProxy.ensureStarted();
            if (bpUrl) upstream = await fetchViaHttpProxy(entry.audioUrl, bpUrl, upstreamHeaders);
          } catch (_) {}
        }

        if (!upstream || (!upstream.ok && upstream.status >= 400)) {
          console.warn(`[proxy] 502 for track=${trackId} source=${entry.source} status=${upstream?.status || 'net-err'}`);
          streaming.resolvedCache.delete(trackId);
          return new Response('Upstream audio unavailable', { status: 502 });
        }
        const upstreamType = (upstream.headers.get('content-type') || '').toLowerCase();
        if (upstreamType.includes('text/html') || upstreamType.includes('application/json')) {
          streaming.resolvedCache.delete(trackId);
          return new Response('Invalid audio content-type', { status: 502 });
        }

        const respHeaders = new Headers();
        respHeaders.set('Content-Type', upstream.headers.get('content-type') || entry.mimeType || 'audio/mpeg');
        respHeaders.set('Accept-Ranges', upstream.headers.get('accept-ranges') || 'bytes');
        respHeaders.set('Access-Control-Allow-Origin', '*');
        if (upstream.headers.get('content-length')) {
          respHeaders.set('Content-Length', upstream.headers.get('content-length'));
        }
        if (upstream.headers.get('content-range')) {
          respHeaders.set('Content-Range', upstream.headers.get('content-range'));
        }
        return new Response(upstream.body, {
          status: upstream.status,
          headers: respHeaders
        });
      }

      if (parsed.hostname === 'cover') {
        const targetUrl = parsed.searchParams.get('url');
        const fetched = await fetchOrLoadCoverBuffer(targetUrl);
        if (!fetched) return new Response('Cover fetch failed', { status: 404 });
        return new Response(fetched.buf, {
          status: 200,
          headers: {
            'Content-Type': fetched.mime,
            'Cache-Control': 'public, max-age=604800',
            'Access-Control-Allow-Origin': '*'
          }
        });
      }

      return new Response('Bad request', { status: 400 });
    } catch (err) {
      return new Response(err.message || 'Media error', { status: 500 });
    }
  });
}

// -----------------------------------------------------------------------------
// Main Window, Linux Tray, Global Shortcuts & XDG Autostart
// -----------------------------------------------------------------------------
function getClampedWindowBounds(saved) {
  const workArea = screen.getPrimaryDisplay()?.workArea || { x: 0, y: 0, width: 1600, height: 1000 };
  const minW = 460;
  const minH = 500;
  const maxW = Math.max(minW, workArea.width);
  const maxH = Math.max(minH, workArea.height);
  const w = Math.max(minW, Math.min(maxW, Math.round(Number(saved?.width) || 1280)));
  const h = Math.max(minH, Math.min(maxH, Math.round(Number(saved?.height) || 820)));
  const out = { width: w, height: h };
  if (Number.isFinite(Number(saved?.x)) && Number.isFinite(Number(saved?.y))) {
    const x = Math.max(workArea.x, Math.min(workArea.x + workArea.width - 120, Math.round(Number(saved.x))));
    const y = Math.max(workArea.y, Math.min(workArea.y + workArea.height - 80, Math.round(Number(saved.y))));
    out.x = x;
    out.y = y;
  }
  return out;
}

function createMainWindow() {
  const startMinimized = process.argv.includes('--minimized');
  const savedBounds = store.getSettings().windowBounds;
  const initialBounds = getClampedWindowBounds(savedBounds);
  mainWindow = new BrowserWindow({
    ...initialBounds,
    minWidth: 460,
    minHeight: 500,
    frame: false,
    backgroundColor: '#0A0D13',
    icon: getAssetPath('icon.png'),
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false
    }
  });

  mainWindow.loadFile(path.join(__dirname, '..', 'renderer', 'index.html'));

  mainWindow.once('ready-to-show', () => {
    if (!startMinimized) {
      mainWindow.show();
    }
  });

  let saveBoundsTimer = null;
  const scheduleBoundsSave = () => {
    if (saveBoundsTimer) clearTimeout(saveBoundsTimer);
    saveBoundsTimer = setTimeout(() => {
      saveBoundsTimer = null;
      if (!mainWindow || mainWindow.isDestroyed() || mainWindow.isMaximized() || mainWindow.isMinimized()) return;
      store.updateSettings({ windowBounds: mainWindow.getBounds() });
    }, 320);
  };
  mainWindow.on('resize', scheduleBoundsSave);
  mainWindow.on('move', scheduleBoundsSave);

  mainWindow.on('close', (event) => {
    const settings = store.getSettings();
    if (!isQuitting && settings.minimizeToTray && tray) {
      event.preventDefault();
      mainWindow.hide();
    }
  });
}

function createApplicationMenu() {
  if (process.platform !== 'darwin') return;
  const template = [
    {
      label: 'QWave',
      submenu: [
        { role: 'about', label: 'О программе QWave' },
        { type: 'separator' },
        { role: 'hide', label: 'Скрыть QWave' },
        { role: 'hideOthers', label: 'Скрыть остальные' },
        { role: 'unhide', label: 'Показать все' },
        { type: 'separator' },
        { role: 'quit', label: 'Выйти из QWave' }
      ]
    },
    {
      label: 'Правка',
      submenu: [
        { role: 'undo', label: 'Отменить' },
        { role: 'redo', label: 'Повторить' },
        { type: 'separator' },
        { role: 'cut', label: 'Вырезать' },
        { role: 'copy', label: 'Копировать' },
        { role: 'paste', label: 'Вставить' },
        { role: 'selectAll', label: 'Выбрать всё' }
      ]
    },
    {
      label: 'Окно',
      submenu: [
        { role: 'minimize', label: 'Свернуть' },
        { role: 'zoom', label: 'Увеличить' },
        { type: 'separator' },
        { role: 'front', label: 'Все окна на передний план' }
      ]
    }
  ];
  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}

function createSystemTray() {
  try {
    let icon = nativeImage.createFromPath(getAssetPath('tray.png'));
    if (process.platform === 'darwin') {
      icon = icon.resize({ width: 18, height: 18 });
    }
    tray = new Tray(icon);
    tray.setToolTip('QWave');
    tray.on('click', () => {
      if (!mainWindow) return;
      if (mainWindow.isVisible()) {
        mainWindow.hide();
      } else {
        mainWindow.show();
        mainWindow.focus();
      }
    });
    rebuildTrayMenu();
  } catch (err) {
    console.warn('[tray] unavailable:', err.message);
  }
}

function rebuildTrayMenu() {
  if (!tray) return;
  const settings = store.getSettings();
  const trackLabel = currentTrayState.title
    ? `${currentTrayState.title} — ${currentTrayState.artist}`
    : 'QWave';
  tray.setToolTip(trackLabel);

  const menu = Menu.buildFromTemplate([
    { label: trackLabel.slice(0, 48), enabled: false },
    { type: 'separator' },
    {
      label: currentTrayState.isPlaying ? 'Пауза' : 'Воспроизвести',
      click: () => sendToRenderer('media:control', { action: 'toggle' })
    },
    {
      label: 'Следующий трек',
      click: () => sendToRenderer('media:control', { action: 'next' })
    },
    {
      label: 'Предыдущий трек',
      click: () => sendToRenderer('media:control', { action: 'prev' })
    },
    { type: 'separator' },
    {
      label: 'Эко-режим (экономия ОЗУ/батареи)',
      type: 'checkbox',
      checked: !!settings.ecoModeEnabled,
      click: (item) => {
        const updated = store.updateSettings({ ecoModeEnabled: item.checked });
        sendToRenderer('settings:synced', updated);
        rebuildTrayMenu();
      }
    },
    {
      label: mainWindow && mainWindow.isVisible() ? 'Свернуть в трей' : 'Открыть QWave',
      click: () => {
        if (!mainWindow) return;
        if (mainWindow.isVisible()) mainWindow.hide();
        else { mainWindow.show(); mainWindow.focus(); }
      }
    },
    { type: 'separator' },
    {
      label: 'Выйти полностью',
      click: () => {
        isQuitting = true;
        store.saveNow();
        store.saveLyricsNow();
        app.quit();
      }
    }
  ]);
  tray.setContextMenu(menu);
}

function registerGlobalMediaShortcuts() {
  const bindings = [
    ['MediaPlayPause', 'toggle'],
    ['MediaNextTrack', 'next'],
    ['MediaPreviousTrack', 'prev'],
    ['MediaStop', 'pause']
  ];
  for (const [accel, action] of bindings) {
    try {
      globalShortcut.register(accel, () => {
        sendToRenderer('media:control', { action });
      });
    } catch (_) {
      // Desktop environment already handles via MPRIS2
    }
  }
}

function configureLinuxAutostart(enabled, minimized = false) {
  if (process.platform === 'darwin' || process.platform === 'win32') {
    try {
      app.setLoginItemSettings({
        openAtLogin: !!enabled,
        openAsHidden: !!minimized,
        args: process.platform === 'win32' && minimized ? ['--minimized'] : []
      });
      return true;
    } catch (err) {
      console.error(`[autostart:${process.platform}]`, err.message);
      return false;
    }
  }
  const autostartDir = path.join(process.env.XDG_CONFIG_HOME || path.join(os.homedir(), '.config'), 'autostart');
  const desktopFile = path.join(autostartDir, 'qwsturs-music.desktop');
  try {
    if (enabled) {
      fs.mkdirSync(autostartDir, { recursive: true });
      const quoteArg = (val) => `"${String(val).replace(/(["\\$`])/g, '\\$1')}"`;
      const minFlag = minimized ? ' --minimized' : '';
      let execCmd;
      let workDir = null;
      let iconVal = 'qwave';

      if (fs.existsSync('/opt/QWave/qwave')) {
        execCmd = `/opt/QWave/qwave${minFlag}`;
        workDir = '/opt/QWave';
      } else if (fs.existsSync('/usr/bin/qwave')) {
        execCmd = `/usr/bin/qwave${minFlag}`;
      } else if (process.env.APPIMAGE && fs.existsSync(process.env.APPIMAGE)) {
        execCmd = `${quoteArg(process.env.APPIMAGE)}${minFlag}`;
      } else if (app.isPackaged) {
        execCmd = `${quoteArg(process.execPath)}${minFlag}`;
        workDir = path.dirname(process.execPath);
      } else {
        const appPath = app.getAppPath();
        execCmd = `${quoteArg(process.execPath)} ${quoteArg(appPath)}${minFlag}`;
        workDir = appPath;
        const devIcon = getAssetPath('icon.png');
        if (fs.existsSync(devIcon)) iconVal = devIcon;
      }

      const content = [
        '[Desktop Entry]',
        'Type=Application',
        'Name=QWave',
        'Comment=Десктопный музыкальный клиент QWave',
        `Exec=${execCmd}`,
        ...(workDir ? [`Path=${workDir}`] : []),
        `Icon=${iconVal}`,
        'Terminal=false',
        'Categories=AudioVideo;Audio;Player;',
        'X-GNOME-Autostart-enabled=true',
        ''
      ].join('\n');
      fs.writeFileSync(desktopFile, content, 'utf8');
    } else if (fs.existsSync(desktopFile)) {
      fs.unlinkSync(desktopFile);
    }
    return true;
  } catch (err) {
    console.error('[autostart]', err.message);
    return false;
  }
}

// -----------------------------------------------------------------------------
// Offline Track Downloader (+ Automatic Offline Lyrics Saving!)
// -----------------------------------------------------------------------------
async function downloadTrackOffline(track) {
  if (!track || !track.id) throw new Error('Некорректный трек');
  const existing = store.findLocalFileForTrack(track);
  if (existing) {
    // Still ensure lyrics are saved offline
    lyricsEngine.getLyricsForTrack(track).catch(() => {});
    return store.annotateTrackWithOfflineState(track);
  }
  if (activeDownloads.has(track.id)) {
    throw new Error('Трек уже скачивается');
  }
  activeDownloads.add(track.id);
  sendToRenderer('download:progress', { trackId: track.id, progress: 0.05, isDownloading: true });

  try {
    const cachedLyrics = store.getLyrics(track.id);
    const needsSyncedLyrics = !cachedLyrics || !Array.isArray(cachedLyrics.syncedLines) || cachedLyrics.syncedLines.length === 0;
    const lyricsPromise = needsSyncedLyrics
      ? lyricsEngine.getLyricsForTrack(track, !!cachedLyrics).catch(() => null)
      : Promise.resolve(cachedLyrics);

    const resolved = await streaming.resolveStreamForTrack(track, { waitForComplete: true });
    if (resolved.isLocal && resolved.localFilePath && fs.existsSync(resolved.localFilePath)) {
      if (!resolved.isTempCache) {
        await Promise.race([lyricsPromise, new Promise(r => setTimeout(r, 5500))]);
        return store.annotateTrackWithOfflineState(track);
      }
      const ext = path.extname(resolved.localFilePath).replace('.', '') || 'mp3';
      const safeId = track.id.replace(/[^a-zA-Z0-9_-]/g, '_');
      const outPath = path.join(store.getTracksDir(), `${safeId}.${ext}`);
      fs.copyFileSync(resolved.localFilePath, outPath);
      const sizeBytes = fs.statSync(outPath).size;
      const saved = store.upsertTrack({
        ...track,
        localFilePath: outPath,
        fileSizeBytes: sizeBytes,
        downloadedAt: Date.now()
      });
      await Promise.race([lyricsPromise, new Promise(r => setTimeout(r, 5500))]);
      sendToRenderer('download:progress', { trackId: track.id, progress: 1, isDownloading: false, done: true, batch: playlistDownloadState.active, localFilePath: outPath });
      if (!playlistDownloadState.active) {
        sendToRenderer('library:changed', { reason: 'download', track: saved });
      }
      return saved;
    }

    const fetchAudioResp = async () => {
      const hdrs = { 'User-Agent': WEB_UA, ...(resolved.headers || {}) };
      if (resolved.usedProxyUrl) {
        try {
          return await fetchViaHttpProxy(resolved.audioUrl, resolved.usedProxyUrl, hdrs);
        } catch (_) {}
      }
      try {
        return await appFetch(resolved.audioUrl, {
          headers: hdrs,
          redirect: 'follow'
        });
      } catch (e) {
        // Retry once via Node globalThis.fetch on transient SSL / TUN socket termination
        return globalThis.fetch(resolved.audioUrl, {
          headers: hdrs,
          redirect: 'follow'
        });
      }
    };
    const resp = await fetchAudioResp();
    if (!resp.ok || !resp.body) {
      throw new Error(`Сервер вернул код ${resp.status}`);
    }

    const contentType = resp.headers.get('content-type') || resolved.mimeType || 'audio/mpeg';
    const ext = contentType.includes('mp4') || contentType.includes('aac') ? 'm4a'
      : contentType.includes('ogg') ? 'ogg'
      : contentType.includes('flac') ? 'flac'
      : 'mp3';
    const safeId = track.id.replace(/[^a-zA-Z0-9_-]/g, '_');
    const outPath = path.join(store.getTracksDir(), `${safeId}.${ext}`);
    const tmpPath = `${outPath}.part`;

    const total = Number(resp.headers.get('content-length')) || 0;
    const reader = resp.body.getReader();
    const writer = fs.createWriteStream(tmpPath);
    let received = 0;
    let lastEmit = 0;
    const emitThrottleMs = playlistDownloadState.active ? 500 : 220;

    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      writer.write(Buffer.from(value));
      received += value.length;
      const now = Date.now();
      if (now - lastEmit > emitThrottleMs) {
        lastEmit = now;
        const pct = total > 0 ? Math.min(0.97, received / total) : 0.5;
        sendToRenderer('download:progress', { trackId: track.id, progress: pct, isDownloading: true });
      }
    }

    await new Promise((res, rej) => {
      writer.end(() => res());
      writer.on('error', rej);
    });

    if (received < 12_000) {
      try { fs.unlinkSync(tmpPath); } catch (_) {}
      throw new Error('Скачанный файл слишком мал или повреждён');
    }

    fs.renameSync(tmpPath, outPath);
    const saved = store.upsertTrack({
      ...track,
      localFilePath: outPath,
      fileSizeBytes: received,
      downloadedAt: Date.now()
    });

    sendToRenderer('download:progress', { trackId: track.id, progress: 1, isDownloading: false, done: true, batch: playlistDownloadState.active, localFilePath: outPath });
    if (!playlistDownloadState.active) {
      sendToRenderer('library:changed', { reason: 'download', track: saved });
    }

    // Cache synced lyrics cleanly without blocking batch downloads
    if (!playlistDownloadState.active) {
      await Promise.race([lyricsPromise, new Promise(r => setTimeout(r, 3500))]);
    }
    return saved;
  } catch (err) {
    sendToRenderer('download:progress', { trackId: track.id, progress: 0, isDownloading: false, error: err.message });
    throw err;
  } finally {
    activeDownloads.delete(track.id);
  }
}

function getEffectiveExportFolder() {
  const configured = String(store.getSettings()?.exportFolder || '').trim();
  if (configured) return configured;
  let musicDir = '';
  try { musicDir = app.getPath('music'); } catch (_) {}
  if (!musicDir) musicDir = path.join(os.homedir(), 'Music');
  return path.join(musicDir, 'QWave');
}

function sanitizeExportName(raw, fallback = 'Track') {
  const cleaned = String(raw || '')
    .replace(/[\\/:*?"<>|\u0000-\u001F]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  return (cleaned || fallback).slice(0, 120);
}

async function resolveCoverBytesForExport(coverUrl) {
  const raw = String(coverUrl || '').trim();
  if (!raw) return null;
  if (raw.startsWith('qwsturs-media://local')) {
    try {
      const localCover = new URL(raw).searchParams.get('path');
      if (localCover && fs.existsSync(localCover)) {
        const ext = path.extname(localCover).toLowerCase();
        const mime = ext === '.png' ? 'image/png' : ext === '.webp' ? 'image/webp' : 'image/jpeg';
        return { buf: fs.readFileSync(localCover), mime };
      }
    } catch (_) {}
  }
  return fetchOrLoadCoverBuffer(raw);
}

async function exportTrackToFolder(track) {
  if (!track || !track.id) throw new Error('Некорректный трек');
  const exportDir = getEffectiveExportFolder();
  fs.mkdirSync(exportDir, { recursive: true });

  const baseName = `${sanitizeExportName(track.artist, 'Unknown')} - ${sanitizeExportName(track.title, 'Track')}`;
  const outMp3 = path.join(exportDir, `${baseName}.mp3`);

  // 1. Ensure local source audio file is ready
  let srcPath = store.findLocalFileForTrack(track);
  let tempSrcPath = null;
  if (!srcPath) {
    const resolved = await streaming.resolveStreamForTrack(track, { waitForComplete: true });
    if (resolved?.isLocal && resolved.localFilePath && fs.existsSync(resolved.localFilePath)) {
      srcPath = resolved.localFilePath;
    } else if (resolved?.audioUrl?.startsWith('http')) {
      const hdrs = { 'User-Agent': WEB_UA, ...(resolved.headers || {}) };
      const resp = resolved.usedProxyUrl
        ? await fetchViaHttpProxy(resolved.audioUrl, resolved.usedProxyUrl, hdrs)
        : await appFetch(resolved.audioUrl, { headers: hdrs, redirect: 'follow' });
      if (!resp || !resp.ok) throw new Error(`Сервер вернул код ${resp?.status || 'net'}`);
      const ctype = String(resp.headers.get('content-type') || resolved.mimeType || '').toLowerCase();
      const ext = ctype.includes('mp4') || ctype.includes('aac') ? 'm4a' : ctype.includes('webm') ? 'webm' : 'mp3';
      tempSrcPath = path.join(exportDir, `.tmp_${Date.now()}.${ext}`);
      fs.writeFileSync(tempSrcPath, Buffer.from(await resp.arrayBuffer()));
      srcPath = tempSrcPath;
    }
  }
  if (!srcPath || !fs.existsSync(srcPath)) {
    throw new Error('Не удалось получить аудиофайл для сохранения');
  }

  // 2. Fetch and write cover image into exportDir
  let coverPath = null;
  try {
    const cover = await resolveCoverBytesForExport(track.coverUrl);
    if (cover?.buf && cover.buf.length > 64) {
      const coverExt = cover.mime === 'image/png' ? 'png' : cover.mime === 'image/webp' ? 'webp' : 'jpg';
      coverPath = path.join(exportDir, `${baseName}.${coverExt}`);
      fs.writeFileSync(coverPath, cover.buf);
    }
  } catch (_) {}

  // 3. Convert/remux to .mp3 with ID3v2 tags + embedded cover art via ffmpeg (or copy fallback)
  const srcExt = path.extname(srcPath).toLowerCase();
  const ffArgs = ['-y', '-i', srcPath];
  if (coverPath && fs.existsSync(coverPath)) {
    ffArgs.push('-i', coverPath, '-map', '0:a', '-map', '1:v', '-disposition:v', 'attached_pic');
  } else {
    ffArgs.push('-map', '0:a');
  }
  if (srcExt === '.mp3') {
    ffArgs.push('-c:a', 'copy');
  } else {
    ffArgs.push('-c:a', 'libmp3lame', '-b:a', '320k');
  }
  if (coverPath && fs.existsSync(coverPath)) {
    ffArgs.push('-c:v', 'mjpeg');
  }
  ffArgs.push(
    '-id3v2_version', '3',
    '-metadata', `title=${String(track.title || '')}`,
    '-metadata', `artist=${String(track.artist || '')}`,
    '-metadata', `album=${String(track.album || 'QWave')}`,
    outMp3
  );

  const ffmpegOk = await new Promise((resolve) => {
    const basePath = process.env.PATH || '/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin';
    const macExtras = process.platform === 'darwin' ? ':/opt/homebrew/bin:/usr/local/bin' : '';
    execFile('ffmpeg', ffArgs, { timeout: 60_000, env: { ...process.env, PATH: `${basePath}${macExtras}` } }, (err) => {
      resolve(!err && fs.existsSync(outMp3) && fs.statSync(outMp3).size > 8192);
    });
  });

  let finalAudioPath = outMp3;
  if (!ffmpegOk) {
    finalAudioPath = srcExt === '.mp3' ? outMp3 : path.join(exportDir, `${baseName}${srcExt || '.mp3'}`);
    fs.copyFileSync(srcPath, finalAudioPath);
  }

  if (tempSrcPath) {
    try { fs.unlinkSync(tempSrcPath); } catch (_) {}
  }

  return {
    folder: exportDir,
    audioPath: finalAudioPath,
    mp3Name: path.basename(finalAudioPath),
    coverPath,
    coverName: coverPath ? path.basename(coverPath) : null
  };
}

// -----------------------------------------------------------------------------
// IPC Handlers
// -----------------------------------------------------------------------------
function registerIpcHandlers() {
  ipcMain.handle('window:minimize', () => mainWindow && mainWindow.minimize());
  ipcMain.handle('window:maximize', () => {
    if (!mainWindow) return;
    if (mainWindow.isMaximized()) mainWindow.unmaximize();
    else mainWindow.maximize();
  });
  ipcMain.handle('window:close', () => mainWindow && mainWindow.close());
  ipcMain.handle('window:getSize', () => {
    if (!mainWindow || mainWindow.isDestroyed()) return { width: 1280, height: 820, maximized: false };
    const [width, height] = mainWindow.getSize();
    return { width, height, maximized: mainWindow.isMaximized() };
  });
  ipcMain.handle('window:setSize', (_e, { width, height } = {}) => {
    if (!mainWindow || mainWindow.isDestroyed()) return null;
    if (mainWindow.isMaximized()) mainWindow.unmaximize();
    const clamped = getClampedWindowBounds({ width, height });
    mainWindow.setSize(clamped.width, clamped.height);
    const bounds = mainWindow.getBounds();
    store.updateSettings({ windowBounds: bounds });
    return { width: bounds.width, height: bounds.height, maximized: false };
  });

  ipcMain.handle('app:bootstrap', () => {
    streaming.getSoundCloudClientId().catch(() => {});
    return {
      session: store.getSession(),
      settings: store.getSettings(),
      defaultExportFolder: getEffectiveExportFolder(),
      playlists: store.getPlaylists(),
      likedTracks: store.getLikedTracks(),
      recentTracks: store.getRecentTracks(),
      downloadedTracks: store.getDownloadedTracks(),
      localTracks: store.getLocalLibraryTracks(),
      storageStats: store.getStorageStats()
    };
  });

  ipcMain.handle('settings:update', async (_e, patch) => {
    const updated = store.updateSettings(patch || {});
    if (patch && (patch.preferUncensored !== undefined || patch.useYandexRotor !== undefined)) {
      streaming.resolvedCache.clear();
      streaming.preResolvedUrls.clear();
    }
    if (patch && (patch.proxyMode !== undefined || patch.proxyUrl !== undefined)) {
      networkStatus = await applyProxySettings(updated);
    }
    if (patch && patch.discordRpcEnabled !== undefined) {
      discordRpc.setEnabled(updated.discordRpcEnabled !== false);
    }
    if (patch && patch.discordRpcShowTelegram !== undefined) {
      discordRpc.setShowTelegramButton(updated.discordRpcShowTelegram !== false);
    }
    rebuildTrayMenu();
    return updated;
  });

  ipcMain.handle('network:status', async () => {
    networkStatus = await applyProxySettings(store.getSettings());
    return networkStatus;
  });

  ipcMain.handle('network:test', async () => {
    networkStatus = await applyProxySettings(store.getSettings());
    const check = async (url, headers = {}) => {
      try {
        const r = await appFetch(url, { headers, signal: AbortSignal.timeout(5000) });
        return r.ok;
      } catch (_) {
        return false;
      }
    };
    const [yandexOk, ytOk] = await Promise.all([
      check('https://api.music.yandex.net/landing3/chart', { 'X-Yandex-Music-Client': 'YandexMusicAndroid/24023621' }),
      check('https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=dQw4w9WgXcQ&format=json')
    ]);
    return { status: networkStatus, yandexOk, ytOk };
  });

  ipcMain.handle('linux:setAutostart', (_e, { enabled, minimized }) => {
    const ok = configureLinuxAutostart(!!enabled, !!minimized);
    const updated = store.updateSettings({
      autostartEnabled: ok ? !!enabled : false,
      autostartMinimized: !!minimized
    });
    return { ok, settings: updated };
  });

  // Yandex Auth Window (auto-captures OAuth access_token)
  ipcMain.handle('auth:openYandex', async () => {
    return new Promise((resolve) => {
      const authWin = new BrowserWindow({
        width: 520,
        height: 680,
        parent: mainWindow,
        modal: true,
        backgroundColor: '#0A0D13',
        title: 'Вход в Яндекс Музыку',
        webPreferences: { nodeIntegration: false, contextIsolation: true }
      });

      let settled = false;
      const checkUrl = async (urlStr) => {
        if (settled || !urlStr) return;
        const m = urlStr.match(/access_token=([^&]+)/);
        if (m && m[1]) {
          settled = true;
          const token = decodeURIComponent(m[1]);
          authWin.close();
          try {
            const info = await streaming.fetchYandexAccount(token);
            const session = store.setSession({
              isYandexConnected: true,
              isGuestMode: false,
              yandexToken: token,
              yandexUid: info.uid,
              displayName: info.displayName,
              login: info.login
            });
            resolve({ ok: true, session });
          } catch (err) {
            resolve({ ok: false, error: err.message });
          }
        }
      };

      authWin.webContents.on('will-redirect', (_ev, urlStr) => checkUrl(urlStr));
      authWin.webContents.on('did-navigate', (_ev, urlStr) => checkUrl(urlStr));
      authWin.webContents.on('did-navigate-in-page', (_ev, urlStr) => checkUrl(urlStr));
      authWin.on('closed', () => {
        if (!settled) resolve({ ok: false, cancelled: true });
      });

      authWin.loadURL(streaming.getYandexOAuthUrl());
    });
  });

  ipcMain.handle('auth:submitYandexToken', async (_e, rawToken) => {
    const token = String(rawToken || '').trim().replace(/^OAuth\s+/i, '');
    if (!token) throw new Error('Введите OAuth-токен Яндекса');
    const info = await streaming.fetchYandexAccount(token);
    return store.setSession({
      isYandexConnected: true,
      isGuestMode: false,
      yandexToken: token,
      yandexUid: info.uid,
      displayName: info.displayName,
      login: info.login
    });
  });

  ipcMain.handle('auth:continueGuest', () => {
    return store.setSession({ isGuestMode: true });
  });

  ipcMain.handle('auth:disconnectYandex', () => {
    return store.setSession({
      isYandexConnected: false,
      isGuestMode: true,
      yandexToken: null,
      yandexUid: null,
      displayName: null,
      login: null
    });
  });

  ipcMain.handle('yandex:sync', async () => {
    const res = await streaming.syncYandexLibrary((prog) => {
      sendToRenderer('yandex:syncProgress', prog);
    });
    sendToRenderer('library:changed', { reason: 'yandex_sync' });
    return res;
  });

  ipcMain.handle('music:chart', () => streaming.fetchYandexChart());

  ipcMain.handle('search:local', (_e, query) => store.searchLocal(query));

  ipcMain.handle('search:onlineProgressive', async (_e, { query, searchId }) => {
    activeSearchId = searchId;
    await streaming.searchProgressive(query, (update) => {
      if (activeSearchId === searchId) {
        sendToRenderer('search:progress', { searchId, ...update });
      }
    });
    return true;
  });

  ipcMain.handle('search:snapshot', async (_e, query) => {
    let latest = [];
    await Promise.race([
      streaming.searchProgressive(query, (update) => {
        if (Array.isArray(update?.tracks)) latest = update.tracks;
      }),
      new Promise((resolve) => setTimeout(resolve, 3200))
    ]);
    return latest.slice(0, 32);
  });

  ipcMain.handle('stream:resolve', (_e, track, opts) => streaming.resolveStreamForTrack(track, opts));
  ipcMain.handle('wave:createSession', (_e, opts) => streaming.createRotorSession(opts));
  ipcMain.handle('wave:sessionTracks', (_e, opts) => streaming.fetchRotorSessionTracks(opts));
  ipcMain.handle('wave:smartTracks', (_e, opts) => streaming.fetchSmartWaveTracks(opts));
  ipcMain.handle('wave:sendFeedback', (_e, opts) => streaming.sendRotorFeedback(opts));
  ipcMain.handle('stream:findUncensored', async (_e, track) => {
    const resolved = await streaming.resolveUncensoredForTrack(track);
    // Safely replace offline cached file if track was downloaded earlier (avoid overwriting MP3 with .m3u8!)
    if (track?.id && track?.localFilePath && fs.existsSync(track.localFilePath)) {
      try {
        if (resolved?.isLocal && resolved.localFilePath && fs.existsSync(resolved.localFilePath)) {
          const newExt = path.extname(resolved.localFilePath).toLowerCase() || '.mp3';
          const oldExt = path.extname(track.localFilePath).toLowerCase();
          const targetPath = oldExt === newExt
            ? track.localFilePath
            : track.localFilePath.slice(0, track.localFilePath.length - oldExt.length) + newExt;
          fs.copyFileSync(resolved.localFilePath, targetPath);
          if (targetPath !== track.localFilePath) {
            try { fs.unlinkSync(track.localFilePath); } catch (_) {}
            store.upsertTrack({ ...track, localFilePath: targetPath, isDownloaded: true, downloadedAt: Date.now() });
          }
        } else if (resolved?.audioUrl?.startsWith('http') && !resolved.isHls) {
          appFetch(resolved.audioUrl, { headers: { 'User-Agent': WEB_UA, ...(resolved.headers || {}) } })
            .then(async (resp) => {
              if (!resp.ok) return;
              const ctype = String(resp.headers.get('content-type') || '').toLowerCase();
              if (ctype.includes('mpegurl') || ctype.includes('text/html')) return;
              const buf = Buffer.from(await resp.arrayBuffer());
              if (buf.length > 32768) {
                fs.writeFileSync(track.localFilePath, buf);
              }
            })
            .catch(() => {});
        }
      } catch (_) {}
    }
    return resolved;
  });
  ipcMain.handle('stream:invalidate', (_e, trackId) => streaming.invalidateStream(trackId));

  ipcMain.handle('stream:prefetch', async (_e, tracks) => {
    const settings = store.getSettings();
    const targets = (tracks || []).filter(t => t && t.id).slice(0, 3);
    if (!targets.length) return true;

    let resolveFirstReady;
    const firstReadyPromise = new Promise((res) => { resolveFirstReady = res; });
    const firstGuardTimer = setTimeout(() => resolveFirstReady(), 650);

    await Promise.allSettled(
      targets.map(async (t, idx) => {
        lyricsEngine.getLyricsForTrack(t).catch(() => {});
        if (store.findLocalFileForTrack(t) || settings.offlineModeOnly) {
          if (idx === 0) resolveFirstReady();
          return;
        }
        if (idx === 0) {
          try {
            // Download next track completely in background so skip/auto-advance plays 0ms local file
            await streaming.resolveStreamForTrack(t, {
              resolveOnly: !!settings.ecoModeEnabled,
              waitForComplete: true
            }).catch(() => {});
          } finally {
            clearTimeout(firstGuardTimer);
            resolveFirstReady();
          }
        } else {
          await streaming.resolveStreamForTrack(t, { resolveOnly: true }).catch(() => {});
          if (!settings.ecoModeEnabled) {
            await firstReadyPromise;
            await streaming.resolveStreamForTrack(t, { waitForComplete: true }).catch(() => {});
          }
        }
      })
    );
    clearTimeout(firstGuardTimer);
    return true;
  });

  ipcMain.handle('track:markPlayed', (_e, track) => {
    store.markPlayed(track);
    return true;
  });

  ipcMain.handle('wave:getFeedback', () => {
    return store.getWaveFeedback();
  });

  ipcMain.handle('wave:recordFeedback', (_e, { track, type, listenedMs }) => {
    return store.recordWaveFeedback(track, type, listenedMs);
  });

  ipcMain.handle('lyrics:get', (_e, { track, forceRefresh }) => {
    return lyricsEngine.getLyricsForTrack(track, forceRefresh);
  });

  ipcMain.handle('lyrics:shazam', (_e, snippet) => {
    return lyricsEngine.searchByLyricsSnippet(snippet);
  });

  ipcMain.handle('stream:videoCanvas', (_e, track) => {
    return streaming.resolveVideoCanvas(track);
  });

  ipcMain.handle('artist:profile', (_e, artistName) => {
    return streaming.loadArtistProfile(artistName);
  });

  ipcMain.handle('cover:dominantColor', async (_e, targetUrl) => {
    try {
      if (!targetUrl) return null;
      if (fs.existsSync(targetUrl)) {
        return extractDominantHexFromBuffer(fs.readFileSync(targetUrl));
      }
      const fetched = await fetchOrLoadCoverBuffer(targetUrl);
      return fetched ? extractDominantHexFromBuffer(fetched.buf) : null;
    } catch (_) {
      return null;
    }
  });

  ipcMain.handle('track:toggleLike', async (_e, track) => {
    const result = store.toggleLike(track);
    streaming.pushLikeToYandex(result.track, result.isLiked).catch(() => {});
    const settings = store.getSettings();
    const shouldAutoDl = result.isLiked &&
      !result.track.localFilePath &&
      (settings.autoDownloadOnLike === 'WIFI_ONLY' || settings.autoDownloadOnLike === 'ALWAYS');
    if (shouldAutoDl) {
      // Background auto-download + offline lyrics
      downloadTrackOffline(result.track).catch(() => {});
    }
    return result;
  });

  ipcMain.handle('download:track', (_e, track) => downloadTrackOffline(track));
  ipcMain.handle('export:track', (_e, track) => exportTrackToFolder(track));
  ipcMain.handle('export:pickFolder', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'Выберите папку для скачивания MP3 и обложек',
      defaultPath: getEffectiveExportFolder(),
      properties: ['openDirectory', 'createDirectory']
    });
    if (res.canceled || !res.filePaths[0]) return null;
    const folder = res.filePaths[0];
    store.updateSettings({ exportFolder: folder });
    return folder;
  });
  ipcMain.handle('export:openFolder', async () => {
    const dir = getEffectiveExportFolder();
    fs.mkdirSync(dir, { recursive: true });
    await shell.openPath(dir);
    return dir;
  });

  ipcMain.handle('download:cancelPlaylist', () => {
    if (playlistDownloadState.active) {
      playlistDownloadState.cancelled = true;
    }
    return true;
  });

  ipcMain.handle('download:playlist', async (_e, { playlistId, tracks }) => {
    if (playlistDownloadState.active) {
      throw new Error('Уже идёт скачивание плейлиста');
    }
    const list = Array.isArray(tracks) ? tracks : [];
    const total = list.length;
    if (!total) return { downloaded: 0, skipped: 0, failed: 0, total: 0 };

    playlistDownloadState = { active: true, cancelled: false, playlistId };
    let completed = 0;
    let downloaded = 0;
    let skipped = 0;
    let failed = 0;
    let cursor = 0;

    const emit = (currentTitle = '') => {
      sendToRenderer('download:playlistProgress', {
        playlistId,
        completed,
        total,
        currentTitle,
        active: true,
        cancelled: playlistDownloadState.cancelled
      });
    };

    emit('');

    const worker = async () => {
      while (!playlistDownloadState.cancelled) {
        const idx = cursor++;
        if (idx >= list.length) break;
        const track = list[idx];
        if (store.findLocalFileForTrack(track)) {
          skipped++;
        } else {
          emit(track?.title || '');
          try {
            await downloadTrackOffline(track);
            downloaded++;
          } catch (_) {
            failed++;
          }
          // Yield CPU/network briefly between downloads so active playback and UI stay fluid
          await new Promise(r => setTimeout(r, 140));
        }
        completed++;
        if (!store.findLocalFileForTrack(track) || completed % 10 === 0 || completed === total) {
          emit(track?.title || '');
        }
      }
    };

    let wasCancelled = false;
    try {
      await worker();
    } finally {
      wasCancelled = playlistDownloadState.cancelled;
      playlistDownloadState = { active: false, cancelled: false, playlistId: null };
      sendToRenderer('download:playlistProgress', {
        playlistId,
        completed,
        total,
        currentTitle: '',
        active: false,
        cancelled: wasCancelled
      });
      sendToRenderer('library:changed', { reason: 'playlist_download', playlistId });
    }

    return { downloaded, skipped, failed, total, cancelled: wasCancelled };
  });

  ipcMain.handle('download:remove', (_e, trackId) => {
    store.removeDownloadedTrack(trackId);
    sendToRenderer('library:changed', { reason: 'download_removed' });
    return store.getStorageStats();
  });

  ipcMain.handle('cache:clearLyrics', () => {
    store.clearLyricsCache();
    return store.getStorageStats();
  });

  ipcMain.handle('cache:clearAll', () => {
    store.clearAllDownloads();
    sendToRenderer('library:changed', { reason: 'cache_cleared' });
    return store.getStorageStats();
  });

  ipcMain.handle('cache:stats', () => store.getStorageStats());

  // Playlists
  ipcMain.handle('playlist:create', (_e, payload) => {
    const pl = store.createPlaylist(payload || {});
    sendToRenderer('library:changed', { reason: 'playlist_created' });
    return pl;
  });

  ipcMain.handle('playlist:delete', (_e, playlistId) => {
    store.deletePlaylist(playlistId);
    sendToRenderer('library:changed', { reason: 'playlist_deleted' });
    return true;
  });

  ipcMain.handle('playlist:tracks', (_e, playlistId) => store.getPlaylistTracks(playlistId));

  ipcMain.handle('playlist:addOrdered', (_e, { playlistId, tracks }) => {
    const res = store.addTracksToPlaylistOrdered(playlistId, tracks || []);
    const pl = store.getPlaylists().find(p => p.id === playlistId);
    if (pl?.isYandex) {
      streaming.pushPlaylistTracksToYandex(pl, tracks || [], true).catch(() => {});
    }
    sendToRenderer('library:changed', { reason: 'playlist_updated' });
    return res;
  });

  ipcMain.handle('playlist:removeTracks', (_e, { playlistId, trackIds }) => {
    const prevTracks = store.getPlaylistTracks(playlistId);
    const removedTracks = prevTracks.filter(t => (trackIds || []).includes(t.id));
    store.removeTracksFromPlaylist(playlistId, trackIds || []);
    const pl = store.getPlaylists().find(p => p.id === playlistId);
    if (pl?.isYandex && removedTracks.length) {
      streaming.pushPlaylistTracksToYandex(pl, removedTracks, false).catch(() => {});
    }
    sendToRenderer('library:changed', { reason: 'playlist_updated' });
    return true;
  });

  ipcMain.handle('playlist:exportFile', async (_e, playlistId) => {
    const isLiked = playlistId === '__LIKED__';
    const pl = isLiked
      ? { id: '__LIKED__', title: 'Мне нравится', description: 'Любимые треки' }
      : store.getPlaylists().find(p => p.id === playlistId);
    const tracks = isLiked ? store.getLikedTracks() : store.getPlaylistTracks(playlistId);
    const safeName = String(pl?.title || 'playlist').replace(/[^\w\u0400-\u04FF-]+/g, '_');
    const res = await dialog.showSaveDialog(mainWindow, {
      title: 'Сохранить плейлист в файл',
      defaultPath: `${safeName}.qwsturs.json`,
      filters: [{ name: 'qwsturs playlist', extensions: ['json'] }]
    });
    if (res.canceled || !res.filePath) return { canceled: true };
    const payload = {
      format: 'qwsturs-playlist-v1',
      title: pl?.title || 'Плейлист',
      description: pl?.description || '',
      exportedAt: new Date().toISOString(),
      tracks: tracks.map(t => ({
        id: t.id, yandexId: t.yandexId || null, title: t.title, artist: t.artist,
        album: t.album || '', durationMs: t.durationMs || 0, coverUrl: t.coverUrl || null
      }))
    };
    fs.writeFileSync(res.filePath, JSON.stringify(payload, null, 2), 'utf8');
    return { canceled: false, filePath: res.filePath, count: tracks.length };
  });

  ipcMain.handle('import:file', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'Импорт плейлиста из файла',
      properties: ['openFile'],
      filters: [{ name: 'qwsturs / JSON', extensions: ['json'] }]
    });
    if (res.canceled || !res.filePaths[0]) return { canceled: true };
    const raw = JSON.parse(fs.readFileSync(res.filePaths[0], 'utf8'));
    const tracks = Array.isArray(raw?.tracks) ? raw.tracks : [];
    if (!tracks.length) throw new Error('В файле не найдено треков');
    const playlist = store.createPlaylist({
      title: raw.title || 'Импортированный плейлист',
      description: raw.description || 'Импорт из файла',
      tracks,
      sourceService: 'FILE'
    });
    sendToRenderer('library:changed', { reason: 'playlist_imported' });
    return { canceled: false, playlist, tracks };
  });

  ipcMain.handle('playlist:clone', (_e, playlistId) => {
    const pl = store.clonePlaylistOrdered(playlistId);
    sendToRenderer('library:changed', { reason: 'playlist_cloned' });
    return pl;
  });

  ipcMain.handle('playlist:updateAppearance', (_e, { playlistId, patch }) => {
    const pl = store.updatePlaylistAppearance(playlistId, patch || {});
    sendToRenderer('library:changed', { reason: 'playlist_styled' });
    return pl;
  });

  ipcMain.handle('dialog:pickImage', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'Выберите обложку плейлиста',
      properties: ['openFile'],
      filters: [{ name: 'Изображения', extensions: ['png', 'jpg', 'jpeg', 'webp'] }]
    });
    if (res.canceled || !res.filePaths[0]) return null;
    const src = res.filePaths[0];
    const ext = path.extname(src) || '.jpg';
    const dst = path.join(store.getCoversDir(), `pl_cover_${Date.now()}${ext}`);
    fs.copyFileSync(src, dst);
    return `qwsturs-media://local?path=${encodeURIComponent(dst)}`;
  });

  ipcMain.handle('import:url', async (_e, url) => {
    const res = await importer.importFromUrl(url);
    sendToRenderer('library:changed', { reason: 'external_import' });
    return res;
  });

  // Local Music Folders (MP3, FLAC, OGG, WAV, M4A, OPUS)
  ipcMain.handle('local:addFolder', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'Выберите папку с локальной музыкой',
      properties: ['openDirectory']
    });
    if (res.canceled || !res.filePaths[0]) return null;
    const folder = res.filePaths[0];
    const settings = store.getSettings();
    const nextFolders = [...new Set([...(settings.localMusicFolders || []), folder])];
    store.updateSettings({ localMusicFolders: nextFolders });
    const tracks = await scanLocalFolders(nextFolders, store, (p) => {
      sendToRenderer('local:scanProgress', p);
    });
    sendToRenderer('library:changed', { reason: 'local_scan' });
    return { folders: nextFolders, tracks };
  });

  ipcMain.handle('local:removeFolder', async (_e, folderPath) => {
    const settings = store.getSettings();
    const nextFolders = (settings.localMusicFolders || []).filter(f => f !== folderPath);
    store.updateSettings({ localMusicFolders: nextFolders });
    const tracks = await scanLocalFolders(nextFolders, store, (p) => {
      sendToRenderer('local:scanProgress', p);
    });
    sendToRenderer('library:changed', { reason: 'local_scan' });
    return { folders: nextFolders, tracks };
  });

  ipcMain.handle('local:rescan', async () => {
    const folders = store.getSettings().localMusicFolders || [];
    const tracks = await scanLocalFolders(folders, store, (p) => {
      sendToRenderer('local:scanProgress', p);
    });
    sendToRenderer('library:changed', { reason: 'local_scan' });
    return { folders, tracks };
  });

  // Linux Desktop Notifications & Tray
  ipcMain.handle('linux:notifyTrack', (_e, track) => {
    const settings = store.getSettings();
    if (!settings.desktopNotifications || !track) return false;
    if (mainWindow && mainWindow.isVisible() && mainWindow.isFocused()) return false;
    try {
      if (Notification.isSupported()) {
        const n = new Notification({
          title: track.title || 'QWave',
          body: `${track.artist || 'Исполнитель'}${track.album ? ` · ${track.album}` : ''}`,
          icon: getAssetPath('icon.png'),
          silent: true
        });
        n.on('click', () => {
          if (mainWindow) { mainWindow.show(); mainWindow.focus(); }
        });
        n.show();
      }
    } catch (_) {}
    return true;
  });

  ipcMain.handle('linux:updateTrayState', (_e, state) => {
    currentTrayState = { ...currentTrayState, ...(state || {}) };
    rebuildTrayMenu();
    discordRpc.updatePlayback(currentTrayState);
    return true;
  });

  ipcMain.handle('app:openExternal', (_e, url) => {
    if (typeof url === 'string' && /^https?:\/\//i.test(url)) {
      return shell.openExternal(url);
    }
    return false;
  });
}

// -----------------------------------------------------------------------------
// App Lifecycle
// -----------------------------------------------------------------------------
app.whenReady().then(async () => {
  const initialSettings = store.getSettings();
  discordRpc.setEnabled(initialSettings.discordRpcEnabled !== false);
  discordRpc.setShowTelegramButton(initialSettings.discordRpcShowTelegram !== false);
  discordRpc.connect();
  networkStatus = await applyProxySettings(initialSettings);
  registerMediaProtocol();
  registerIpcHandlers();
  createApplicationMenu();
  createMainWindow();
  createSystemTray();
  registerGlobalMediaShortcuts();
  if (initialSettings.autostartEnabled) {
    configureLinuxAutostart(true, !!initialSettings.autostartMinimized);
  }

  // Quietly pre-warm SoundCloud client_id in background so interactive Search never stalls on JS scraping
  setTimeout(() => {
    streaming.getSoundCloudClientId().catch(() => {});
  }, 400);

  // Auto-rescan configured local folders quietly in the background after startup
  const configuredFolders = store.getSettings().localMusicFolders || [];
  if (configuredFolders.length > 0) {
    setTimeout(() => {
      scanLocalFolders(configuredFolders, store, (p) => {
        sendToRenderer('local:scanProgress', p);
      }).then(() => sendToRenderer('library:changed', { reason: 'local_scan' })).catch(() => {});
    }, 1800);
  }
  // Auto-sync Yandex Music every 5 minutes when connected
  setInterval(() => {
    if (store.getYandexToken()) {
      streaming.syncYandexLibrary(() => {})
        .then(() => sendToRenderer('library:changed', { reason: 'auto_sync_5m' }))
        .catch(() => {});
    }
  }, 5 * 60 * 1000);
});

app.on('before-quit', () => {
  isQuitting = true;
});

app.on('activate', () => {
  if (!mainWindow) {
    createMainWindow();
  } else {
    mainWindow.show();
    mainWindow.focus();
  }
});

app.on('will-quit', () => {
  discordRpc.clearActivity();
  discordRpc.destroy();
  globalShortcut.unregisterAll();
  store.saveNow();
  store.saveLyricsNow();
});

app.on('window-all-closed', () => {
  if (isQuitting || !tray) {
    app.quit();
  }
});

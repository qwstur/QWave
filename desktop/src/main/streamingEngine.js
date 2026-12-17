'use strict';

const dns = require('dns');
try { dns.setDefaultResultOrder('ipv4first'); } catch (_) {}

const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { execFile } = require('child_process');
const { appFetch, detectAutoProxyUrl, fetchViaHttpProxy } = require('./netClient');
const { youtubeBypassProxy } = require('./youtubeBypass');
const { YtInnerTubeClient } = require('./ytInnerTube');

const STREAM_CACHE_MAX_BYTES = 500 * 1024 * 1024;
const STREAM_CACHE_TRIM_TARGET_BYTES = 400 * 1024 * 1024;
const MAX_CACHEABLE_TRACK_BYTES = 25 * 1024 * 1024;
const MIN_LONG_TRACK_BYTES = 650 * 1024;

const YANDEX_BASE = 'https://api.music.yandex.net';
const YANDEX_CLIENT_HEADER = 'YandexMusicAndroid/24023621';
const YANDEX_SIGN_SALT = 'XGRlBW9FXlekgbPrRHuSiA';
const YANDEX_OAUTH_URL = 'https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d';

const WEB_UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';

const HITMO_HOSTS = ['https://eu.hitmotop.com', 'https://rus.hitmotop.com'];
const SAAVN_HOSTS = ['https://saavn.sumit.co', 'https://jiosaavn-api-privatecvc2.vercel.app'];
const PIPED_INSTANCES = [
  'https://pipedapi.kavin.rocks',
  'https://pipedapi.leptons.xyz',
  'https://pipedapi.adminforge.de',
  'https://api.piped.yt',
  'https://pipedapi.ducks.party'
];
const INVIDIOUS_INSTANCES = [
  'https://inv.nadeko.net',
  'https://invidious.nerdvpn.de',
  'https://invidious.tiekoetter.com'
];
const AUDIUS_HOST = 'https://discoveryprovider.audius.co';

const QUALITY_BITRATE = {
  HIGH: 320,
  BALANCED: 192,
  DATA_SAVER: 64
};

class StreamingEngine {
  constructor(store) {
    this.store = store;
    this.preResolvedUrls = new Map(); // trackId -> { audioUrl, source, mimeType, headers, ts }
    this.resolvedCache = new Map();   // trackId -> { audioUrl, source, mimeType, headers, ts }
    this.sourceCooldownUntil = new Map(); // sourceKey -> epochMs (short cooldown on repeated failures)
    this.sourceFailCounts = new Map();    // sourceKey -> consecutive failure count
    this.inFlightResolves = new Map(); // trackId -> Promise
    this.inFlightDownloads = new Map(); // trackId|exclude -> { earlyPromise, finishPromise }
    this.activeCacheSessions = new Map(); // sessionKey -> session
    this.searchCache = new Map(); // lowercaseQuery -> { ts, tracks }
    this.innerTube = new YtInnerTubeClient((u, o, ms) => this.fetchWithTimeout(u, o, ms), scoreCandidate);
    this.scClientId = null;
    this.scClientIdTs = 0;
    this.scClientIdNegUntil = 0;
    this.inFlightScClientId = null;
    this._scCacheFile = null;
    try {
      const cacheDir = this.store.getStreamCacheDir?.();
      if (cacheDir) {
        this._scCacheFile = path.join(path.dirname(cacheDir), 'sc_client_id.json');
        if (fs.existsSync(this._scCacheFile)) {
          const saved = JSON.parse(fs.readFileSync(this._scCacheFile, 'utf8'));
          if (saved?.id && Date.now() - Number(saved.ts || 0) < 12 * 3600_000) {
            this.scClientId = saved.id;
            this.scClientIdTs = Number(saved.ts);
          }
        }
      }
    } catch (_) {}
    if (!this.scClientId) {
      // Seed with last-known public client_id for instant first-launch playback while refreshing asynchronously
      this.scClientId = '7TU25ksePHAUljYcNwlDpH2HcSuW6ILQ';
      this.scClientIdTs = Date.now() - 10 * 3600_000;
      setTimeout(() => { this.getSoundCloudClientId(true).catch(() => {}); }, 250);
    }
  }

  getYandexOAuthUrl() {
    return YANDEX_OAUTH_URL;
  }

  isSourceCoolingDown(sourceKey) {
    const until = this.sourceCooldownUntil.get(sourceKey) || 0;
    return Date.now() < until;
  }

  markSourceFailed(sourceKey) {
    if (!sourceKey) return;
    const count = (this.sourceFailCounts.get(sourceKey) || 0) + 1;
    this.sourceFailCounts.set(sourceKey, count);
    if (count >= 3) {
      this.sourceCooldownUntil.set(sourceKey, Date.now() + 20_000);
      this.sourceFailCounts.set(sourceKey, 0);
    }
  }

  markSourceHealthy(sourceKey) {
    if (!sourceKey) return;
    this.sourceFailCounts.delete(sourceKey);
    this.sourceCooldownUntil.delete(sourceKey);
  }

  putPreResolved(trackId, streamObj) {
    if (this.preResolvedUrls.size > 200) {
      const firstKey = this.preResolvedUrls.keys().next().value;
      this.preResolvedUrls.delete(firstKey);
    }
    this.preResolvedUrls.set(trackId, { ...streamObj, ts: Date.now() });
  }

  getCachedStream(trackId) {
    const cached = this.resolvedCache.get(trackId);
    if (cached && Date.now() - cached.ts < 25 * 60_000) return cached;
    const pre = this.preResolvedUrls.get(trackId);
    if (pre && Date.now() - pre.ts < 30 * 60_000) return pre;
    return null;
  }

  _trackHash(trackId) {
    return crypto.createHash('sha256').update(String(trackId || '')).digest('hex').slice(0, 24);
  }

  _deleteCachedStreamFiles(trackId, includePartFiles = true) {
    const dir = this.store.getStreamCacheDir?.();
    if (!dir || !fs.existsSync(dir)) return;
    const prefix = `${this._trackHash(trackId)}__`;
    try {
      for (const name of fs.readdirSync(dir)) {
        if (name.startsWith(prefix)) {
          if (!includePartFiles && name.endsWith('.part')) continue;
          try { fs.unlinkSync(path.join(dir, name)); } catch (_) {}
        }
      }
    } catch (_) {}
  }

  _findCompleteCachedFile(track) {
    const dir = this.store.getStreamCacheDir?.();
    if (!dir || !fs.existsSync(dir)) return null;
    const prefix = `${this._trackHash(track.id)}__`;
    const minBytes = Number(track.durationMs || 0) >= 75_000 ? MIN_LONG_TRACK_BYTES : 16_384;
    let matches = [];
    try {
      matches = fs.readdirSync(dir).filter(n => n.startsWith(prefix) && !n.endsWith('.part'));
    } catch (_) {
      return null;
    }
    for (const name of matches) {
      const fullPath = path.join(dir, name);
      try {
        const st = fs.statSync(fullPath);
        if (!st.isFile() || st.size < minBytes) {
          try { fs.unlinkSync(fullPath); } catch (_) {}
          continue;
        }
        try {
          const now = new Date();
          fs.utimesSync(fullPath, now, now);
        } catch (_) {}
        const base = name.slice(0, name.lastIndexOf('.'));
        const source = base.includes('__') ? base.slice(base.indexOf('__') + 2) : 'ONLINE';
        const sourceLabels = {
          YANDEX_DIRECT: 'Яндекс Музыка',
          HITMO: 'Hitmo MP3',
          SAAVN: 'JioSaavn',
          INNERTUBE: 'YouTube Music',
          YTDLP: 'YouTube',
          SOUNDCLOUD: 'SoundCloud',
          INVIDIOUS: 'Invidious',
          PIPED: 'Piped'
        };
        return {
          isLocal: true,
          isTempCache: true,
          localFilePath: fullPath,
          audioUrl: `qwsturs-media://local?path=${encodeURIComponent(fullPath)}`,
          source,
          sourceLabel: sourceLabels[source] || source || 'Кэш',
          mimeType: guessMimeFromPath(fullPath),
          youtubeVideoId: track.youtubeVideoId || null
        };
      } catch (_) {}
    }
    return null;
  }

  _pruneStreamCacheIfNeeded() {
    const dir = this.store.getStreamCacheDir?.();
    if (!dir || !fs.existsSync(dir)) return;
    try {
      const nowMs = Date.now();
      const entries = [];
      let totalBytes = 0;
      for (const name of fs.readdirSync(dir)) {
        const full = path.join(dir, name);
        let st;
        try { st = fs.statSync(full); } catch (_) { continue; }
        if (!st.isFile()) continue;
        if (name.endsWith('.part')) {
          if (nowMs - st.mtimeMs > 5 * 60_000) {
            try { fs.unlinkSync(full); } catch (_) {}
          }
          continue;
        }
        totalBytes += st.size;
        entries.push({ full, size: st.size, mtimeMs: st.mtimeMs });
      }
      if (totalBytes <= STREAM_CACHE_MAX_BYTES) return;
      entries.sort((a, b) => a.mtimeMs - b.mtimeMs);
      for (const item of entries) {
        if (totalBytes <= STREAM_CACHE_TRIM_TARGET_BYTES) break;
        try {
          fs.unlinkSync(item.full);
          totalBytes -= item.size;
        } catch (_) {}
      }
    } catch (_) {}
  }

  async _fetchAudioStreamResponse(candidate, extraHeaders = {}, signal = undefined) {
    const hdrs = { 'User-Agent': WEB_UA, ...(candidate.headers || {}), ...(extraHeaders || {}) };
    // Only abort on initial connect/headers hang; do NOT abort active body streaming mid-download
    const fetchHeadersOnly = async (fn, ms) => {
      const connectCtrl = new AbortController();
      const onExtAbort = () => connectCtrl.abort();
      if (signal) {
        if (signal.aborted) throw new Error('Aborted');
        signal.addEventListener('abort', onExtAbort, { once: true });
      }
      const timer = setTimeout(() => connectCtrl.abort(), ms);
      try {
        return await fn(connectCtrl.signal);
      } finally {
        clearTimeout(timer);
        if (signal) signal.removeEventListener('abort', onExtAbort);
      }
    };
    if (candidate.usedProxyUrl) {
      try {
        const pResp = await fetchViaHttpProxy(candidate.audioUrl, candidate.usedProxyUrl, hdrs);
        if (pResp && (pResp.ok || pResp.status === 206) && pResp.body) return pResp;
      } catch (_) {}
    }
    let resp = null;
    try {
      resp = await fetchHeadersOnly(
        (sig) => appFetch(candidate.audioUrl, { headers: hdrs, redirect: 'follow', signal: sig }),
        14_000
      );
    } catch (_) {
      resp = null;
    }
    if (!resp || (!resp.ok && resp.status >= 400)) {
      try {
        resp = await fetchHeadersOnly(
          (sig) => globalThis.fetch(candidate.audioUrl, { headers: hdrs, redirect: 'follow', signal: sig }),
          12_000
        );
      } catch (_) {
        resp = null;
      }
    }
    if ((!resp || (!resp.ok && resp.status >= 400)) && (candidate.source === 'INNERTUBE' || candidate.source === 'YTDLP')) {
      try {
        const bpUrl = await youtubeBypassProxy.ensureStarted();
        if (bpUrl) {
          resp = await fetchViaHttpProxy(candidate.audioUrl, bpUrl, hdrs);
        }
      } catch (_) {}
    }
    return resp;
  }

  getActiveCacheSession(key) {
    return this.activeCacheSessions.get(key) || null;
  }

  async _downloadCandidateToStreamCache(track, candidate, { waitForComplete = true } = {}) {
    const { earlyPromise, finishPromise } = await this._downloadCandidateToStreamCacheDual(track, candidate);
    if (waitForComplete) return finishPromise;
    return earlyPromise.then((res) => {
      finishPromise.catch(() => {});
      return res;
    });
  }

  async _downloadHlsCandidateToStreamCacheDual(track, candidate) {
    let settleEarly;
    const earlyPromise = new Promise((resolve) => { settleEarly = resolve; });
    const dir = this.store.getStreamCacheDir?.();
    if (!dir) {
      const fail = { failed: true, reason: 'Missing stream cache directory' };
      return { earlyPromise: Promise.resolve(fail), finishPromise: Promise.resolve(fail) };
    }
    fs.mkdirSync(dir, { recursive: true });

    const finishPromise = (async () => {
      let partPath = null;
      let writer = null;
      let session = null;
      try {
        const hdrs = { 'User-Agent': WEB_UA, ...(candidate.headers || {}) };
        const plResp = await this.fetchWithTimeout(candidate.audioUrl, { headers: hdrs, redirect: 'follow' }, 5000);
        if (!plResp || !plResp.ok) {
          const fail = { failed: true, reason: `HLS playlist HTTP ${plResp?.status || 'network'}` };
          settleEarly(fail);
          return fail;
        }
        const m3u = await plResp.text();
        if (!m3u.includes('#EXTM3U')) {
          const fail = { failed: true, reason: 'Invalid HLS playlist' };
          settleEarly(fail);
          return fail;
        }
        if (/#EXT-X-KEY:[^\n]*METHOD=(?!NONE)/i.test(m3u)) {
          const fail = { failed: true, reason: 'Encrypted HLS unsupported' };
          settleEarly(fail);
          return fail;
        }
        const baseUrl = candidate.audioUrl;
        const urls = [];
        const mapMatch = m3u.match(/#EXT-X-MAP:[^\n]*URI="([^"]+)"/i);
        if (mapMatch && mapMatch[1]) {
          urls.push(new URL(mapMatch[1], baseUrl).toString());
        }
        for (const rawLine of m3u.split(/\r?\n/)) {
          const line = rawLine.trim();
          if (!line || line.startsWith('#')) continue;
          urls.push(new URL(line, baseUrl).toString());
        }
        if (!urls.length) {
          const fail = { failed: true, reason: 'Empty HLS playlist' };
          settleEarly(fail);
          return fail;
        }

        const isMp4 = String(candidate.mimeType || '').toLowerCase().includes('mp4') || /\.m4s|\.mp4/i.test(urls[0]);
        const ext = isMp4 ? 'm4a' : 'mp3';
        const hash = this._trackHash(track.id);
        const sourceTag = String(candidate.source || 'SOUNDCLOUD').replace(/[^a-zA-Z0-9_]/g, '_');
        const sessionKey = `${hash}_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
        partPath = path.join(dir, `${hash}__${sourceTag}_${Date.now()}.part`);
        const outPath = path.join(dir, `${hash}__${sourceTag}.${ext}`);
        const mimeType = guessMimeFromPath(outPath);

        session = {
          key: sessionKey,
          partPath,
          outPath: null,
          mimeType,
          bytesWritten: 0,
          expectedLen: 0,
          isFinished: false,
          error: null,
          createdAt: Date.now()
        };
        this.activeCacheSessions.set(sessionKey, session);

        writer = fs.createWriteStream(partPath);
        let received = 0;
        let earlySettled = false;
        const START_READY_BYTES = 64 * 1024;
        const minBytes = Number(track.durationMs || 0) >= 75_000 ? MIN_LONG_TRACK_BYTES : 16_384;

        for (let i = 0; i < urls.length; i += 12) {
          const batch = urls.slice(i, i + 12);
          const buffers = await Promise.all(
            batch.map(async (segUrl) => {
              const segResp = await this.fetchWithTimeout(segUrl, { headers: hdrs, redirect: 'follow' }, 7000);
              if (!segResp || !segResp.ok) throw new Error(`HLS segment HTTP ${segResp?.status || 'net'}`);
              return Buffer.from(await segResp.arrayBuffer());
            })
          );
          for (const buf of buffers) {
            received += buf.length;
            if (received > MAX_CACHEABLE_TRACK_BYTES) {
              throw Object.assign(new Error('TooLarge'), { isTooLarge: true });
            }
            if (!writer.write(buf)) {
              await new Promise(res => writer.once('drain', res));
            }
            session.bytesWritten = received;
            if (!earlySettled && received >= START_READY_BYTES) {
              earlySettled = true;
              settleEarly({
                cached: {
                  isLocal: true,
                  isTempCache: true,
                  localFilePath: outPath,
                  audioUrl: `qwsturs-media://cache?key=${encodeURIComponent(sessionKey)}`,
                  source: candidate.source,
                  sourceLabel: candidate.sourceLabel,
                  mimeType
                }
              });
            }
          }
        }

        await new Promise((res, rej) => {
          writer.end(() => res());
          writer.on('error', rej);
        });

        if (received < minBytes) {
          try { fs.unlinkSync(partPath); } catch (_) {}
          session.error = `Incomplete HLS (${received} bytes)`;
          session.isFinished = true;
          const fail = { failed: true, reason: session.error };
          if (!earlySettled) settleEarly(fail);
          return fail;
        }

        this._deleteCachedStreamFiles(track.id, false);
        fs.renameSync(partPath, outPath);
        session.outPath = outPath;
        session.bytesWritten = received;
        session.isFinished = true;
        this._pruneStreamCacheIfNeeded();

        const finalResult = {
          cached: {
            isLocal: true,
            isTempCache: true,
            localFilePath: outPath,
            audioUrl: `qwsturs-media://local?path=${encodeURIComponent(outPath)}`,
            source: candidate.source,
            sourceLabel: candidate.sourceLabel,
            mimeType
          }
        };
        if (!earlySettled) settleEarly(finalResult);
        return finalResult;
      } catch (err) {
        try { writer?.destroy?.(); } catch (_) {}
        try { if (partPath && fs.existsSync(partPath)) fs.unlinkSync(partPath); } catch (_) {}
        if (session) {
          session.error = err.message || 'HLS download failed';
          session.isFinished = true;
        }
        const resObj = err?.isTooLarge ? { tooLarge: true } : { failed: true, reason: err.message || 'HLS failed' };
        settleEarly(resObj);
        return resObj;
      }
    })();

    return { earlyPromise, finishPromise };
  }

  async _downloadCandidateToStreamCacheDual(track, candidate) {
    if (candidate?.isHls) {
      return this._downloadHlsCandidateToStreamCacheDual(track, candidate);
    }
    let settleEarly;
    const earlyPromise = new Promise((resolve) => { settleEarly = resolve; });
    const dir = this.store.getStreamCacheDir?.();
    if (!dir) {
      const fail = { failed: true, reason: 'Missing stream cache directory' };
      return { earlyPromise: Promise.resolve(fail), finishPromise: Promise.resolve(fail) };
    }
    fs.mkdirSync(dir, { recursive: true });

    const finishPromise = (async () => {
      const preferRangeChunked = candidate.source === 'YTDLP' || candidate.source === 'INNERTUBE' || candidate.source === 'PIPED' || candidate.source === 'INVIDIOUS';
      let firstResp = await this._fetchAudioStreamResponse(
        candidate,
        preferRangeChunked ? { Range: 'bytes=0-1048575' } : {}
      );
      if (preferRangeChunked && (!firstResp || (!firstResp.ok && firstResp.status !== 206))) {
        try { firstResp?.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
        firstResp = await this._fetchAudioStreamResponse(candidate);
      }
      if (!firstResp || (!firstResp.ok && firstResp.status !== 206) || !firstResp.body) {
        const fail = { failed: true, reason: `HTTP ${firstResp?.status || 'network'}` };
        settleEarly(fail);
        return fail;
      }
      const contentType = (firstResp.headers.get('content-type') || candidate.mimeType || '').toLowerCase();
      if (contentType.includes('text/html') || contentType.includes('mpegurl')) {
        try { firstResp.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
        const fail = { failed: true, reason: `Unsupported content type: ${contentType}` };
        settleEarly(fail);
        return fail;
      }
      const cr0 = firstResp.headers.get('content-range') || '';
      const totalFromCr0 = cr0.includes('/') ? Number(cr0.split('/').pop()) : 0;
      let expectedLen = totalFromCr0 > 0 ? totalFromCr0 : (Number(firstResp.headers.get('content-length')) || 0);
      if (expectedLen > MAX_CACHEABLE_TRACK_BYTES) {
        try { firstResp.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
        const large = { tooLarge: true };
        settleEarly(large);
        return large;
      }
      const minBytes = Number(track.durationMs || 0) >= 75_000 ? MIN_LONG_TRACK_BYTES : 16_384;
      if (expectedLen > 0 && expectedLen < minBytes) {
        try { firstResp.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
        const fail = { failed: true, reason: `Incomplete or 30s preview (${expectedLen} bytes)` };
        settleEarly(fail);
        return fail;
      }

      const urlLower = String(candidate.audioUrl || '').toLowerCase();
      const effectiveType = `${contentType} ${String(candidate.mimeType || '').toLowerCase()} ${decodeURIComponent(urlLower)}`;
      const ext = effectiveType.includes('webm') ? 'webm'
        : effectiveType.includes('mp4') || effectiveType.includes('aac') || urlLower.includes('.m4a') ? 'm4a'
        : effectiveType.includes('ogg') ? 'ogg'
        : effectiveType.includes('flac') ? 'flac'
        : 'mp3';
      const hash = this._trackHash(track.id);
      const sourceTag = String(candidate.source || 'ONLINE').replace(/[^a-zA-Z0-9_]/g, '_');
      const sessionKey = `${hash}_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
      const partPath = path.join(dir, `${hash}__${sourceTag}_${Date.now()}.part`);
      const outPath = path.join(dir, `${hash}__${sourceTag}.${ext}`);
      const mimeType = guessMimeFromPath(outPath);

      const session = {
        key: sessionKey,
        partPath,
        outPath: null,
        mimeType,
        bytesWritten: 0,
        expectedLen,
        isFinished: false,
        error: null,
        createdAt: Date.now()
      };
      this.activeCacheSessions.set(sessionKey, session);

      const START_READY_BYTES = 64 * 1024;
      let earlySettled = false;
      let writer = fs.createWriteStream(partPath);
      let received = 0;

      const pumpStream = async (resp) => {
        const reader = resp.body.getReader();
        while (true) {
          let readTimer = null;
          const { done, value } = await Promise.race([
            reader.read(),
            new Promise((_, rej) => {
              readTimer = setTimeout(() => rej(new Error('Chunk read stall')), 12_000);
            })
          ]).finally(() => {
            if (readTimer) clearTimeout(readTimer);
          });
          if (done) break;
          received += value.length;
          if (received > MAX_CACHEABLE_TRACK_BYTES) {
            try { await reader.cancel(); } catch (_) {}
            throw Object.assign(new Error('TooLarge'), { isTooLarge: true });
          }
          if (!writer.write(Buffer.from(value))) {
            await new Promise(res => writer.once('drain', res));
          }
          session.bytesWritten = received;
          if (!earlySettled && received >= START_READY_BYTES) {
            earlySettled = true;
            settleEarly({
              cached: {
                isLocal: true,
                isTempCache: true,
                localFilePath: outPath,
                audioUrl: `qwsturs-media://cache?key=${encodeURIComponent(sessionKey)}`,
                source: candidate.source,
                sourceLabel: candidate.sourceLabel,
                mimeType,
                youtubeVideoId: candidate.youtubeVideoId || track.youtubeVideoId || null
              }
            });
          }
        }
      };

      try {
        try {
          await pumpStream(firstResp);
        } catch (firstErr) {
          if (firstErr?.isTooLarge) throw firstErr;
          if (received <= 0) throw firstErr;
        }

        // Automatically resume via HTTP Range if YouTube/CDN drops or throttles mid-track (e.g. ~1MB/60s cut)
        for (let seg = 0; seg < 8 && expectedLen > 0 && received < expectedLen; seg++) {
          const rangeEnd = Math.min(expectedLen - 1, received + 2 * 1024 * 1024 - 1);
          const segAbort = new AbortController();
          const segResp = await this._fetchAudioStreamResponse(
            candidate,
            { Range: `bytes=${received}-${rangeEnd}` },
            segAbort.signal
          );
          if (!segResp || segResp.status !== 206 || !segResp.body) {
            try { segResp?.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
            break;
          }
          const beforeSeg = received;
          try {
            await pumpStream(segResp);
          } catch (segErr) {
            try { segAbort.abort(); } catch (_) {}
            if (segErr?.isTooLarge) throw segErr;
            if (received <= beforeSeg) break;
          }
        }

        await new Promise((res, rej) => {
          writer.end(() => res());
          writer.on('error', rej);
        });
      } catch (err) {
        try { writer?.destroy?.(); } catch (_) {}
        try { if (fs.existsSync(partPath)) fs.unlinkSync(partPath); } catch (_) {}
        if (err?.isTooLarge) {
          session.error = 'TooLarge';
          session.isFinished = true;
          if (!earlySettled) {
            earlySettled = true;
            settleEarly({ tooLarge: true });
          }
          return { tooLarge: true };
        }
        session.error = err.message || 'Download aborted';
        session.isFinished = true;
        if (!earlySettled) {
          earlySettled = true;
          settleEarly({ failed: true, reason: session.error });
        }
        return { failed: true, reason: session.error };
      }

      if (expectedLen > 0 && received < expectedLen) {
        try { fs.unlinkSync(partPath); } catch (_) {}
        session.error = `Truncated download (${received}/${expectedLen})`;
        session.isFinished = true;
        if (!earlySettled) {
          earlySettled = true;
          settleEarly({ failed: true, reason: session.error });
        }
        return { failed: true, reason: session.error };
      }
      if (received < minBytes) {
        try { fs.unlinkSync(partPath); } catch (_) {}
        session.error = `Incomplete or 30s preview (${received} bytes)`;
        session.isFinished = true;
        if (!earlySettled) {
          earlySettled = true;
          settleEarly({ failed: true, reason: session.error });
        }
        return { failed: true, reason: session.error };
      }

      // Reject HTML/JSON error responses saved with an audio extension
      try {
        const fd = fs.openSync(partPath, 'r');
        const headBuf = Buffer.alloc(64);
        const n = fs.readSync(fd, headBuf, 0, 64, 0);
        fs.closeSync(fd);
        const headStr = headBuf.subarray(0, n).toString('utf8').trimStart().toLowerCase();
        if (headStr.startsWith('<!doctype') || headStr.startsWith('<html') || headStr.startsWith('{"error')) {
          try { fs.unlinkSync(partPath); } catch (_) {}
          session.error = 'Non-audio response payload';
          session.isFinished = true;
          if (!earlySettled) {
            earlySettled = true;
            settleEarly({ failed: true, reason: session.error });
          }
          return { failed: true, reason: session.error };
        }
      } catch (_) {}

      this._deleteCachedStreamFiles(track.id, false);
      fs.renameSync(partPath, outPath);
      session.outPath = outPath;
      session.bytesWritten = received;
      session.isFinished = true;
      this._pruneStreamCacheIfNeeded();

      const cutoff = Date.now() - 20 * 60_000;
      for (const [k, s] of this.activeCacheSessions) {
        if (s.isFinished && s.createdAt < cutoff) this.activeCacheSessions.delete(k);
      }

      const finalResult = {
        cached: {
          isLocal: true,
          isTempCache: true,
          localFilePath: outPath,
          audioUrl: `qwsturs-media://local?path=${encodeURIComponent(outPath)}`,
          source: candidate.source,
          sourceLabel: candidate.sourceLabel,
          mimeType,
          youtubeVideoId: candidate.youtubeVideoId || track.youtubeVideoId || null
        }
      };
      if (!earlySettled) {
        earlySettled = true;
        settleEarly(finalResult);
      }
      return finalResult;
    })();

    return { earlyPromise, finishPromise };
  }

  invalidateStream(trackId) {
    this.resolvedCache.delete(trackId);
    this.preResolvedUrls.delete(trackId);
    this._deleteCachedStreamFiles(trackId);
  }

  async fetchWithTimeout(url, options = {}, timeoutMs = 4500) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const resp = await appFetch(url, {
        ...options,
        signal: controller.signal,
        headers: {
          'User-Agent': WEB_UA,
          ...(options.headers || {})
        }
      });
      return resp;
    } finally {
      clearTimeout(timer);
    }
  }

  // ---------------------------------------------------------------------------
  // Yandex Music API
  // ---------------------------------------------------------------------------
  async fetchYandexAccount(token) {
    const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/account/status`, {
      headers: {
        Authorization: `OAuth ${token}`,
        'Accept-Language': 'ru',
        'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER
      }
    }, 6000);
    if (!resp.ok) throw new Error(`Яндекс вернул ошибку ${resp.status}`);
    const data = await resp.json();
    const account = data?.result?.account;
    if (!account || !account.uid) throw new Error('Токен недействителен или устарел');
    return {
      uid: String(account.uid),
      login: account.login || null,
      displayName: account.displayName || account.fullName || account.login || 'Пользователь Яндекса',
      hasPlus: !!data?.result?.plus?.hasPlus
    };
  }

  async syncYandexLibrary(onProgress = () => {}) {
    const token = this.store.getYandexToken();
    const session = this.store.getSession();
    if (!token || !session.yandexUid) {
      throw new Error('Аккаунт Яндекса не подключён');
    }
    const uid = session.yandexUid;
    onProgress({ progress: 0.1, message: 'Загружаем «Мне нравится»…' });

    // 1. Liked tracks (strict order!)
    const likesResp = await this.fetchWithTimeout(`${YANDEX_BASE}/users/${uid}/likes/tracks`, {
      headers: { Authorization: `OAuth ${token}`, 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER }
    }, 8000);
    const likedRawIds = [];
    if (likesResp.ok) {
      const json = await likesResp.json();
      const arr = json?.result?.library?.tracks || [];
      for (const item of arr) {
        if (item.id) likedRawIds.push(item.albumId ? `${item.id}:${item.albumId}` : String(item.id));
      }
    }

    onProgress({ progress: 0.35, message: `Загружаем метаданные (${likedRawIds.length} треков)…` });
    const likedTracks = await this.fetchYandexTracksByIds(token, likedRawIds.slice(0, 300), true);
    const likedIdSet = new Set(likedTracks.map(t => t.yandexId));

    // Preserve Yandex like order in store
    if (likedTracks.length > 0) {
      this.store.upsertTracks(likedTracks);
      const existingNonYandex = this.store.db.likedIds.filter(id => !id.startsWith('ym_'));
      this.store.db.likedIds = [...likedTracks.map(t => t.id), ...existingNonYandex];
      this.store.saveNow();
    }

    onProgress({ progress: 0.55, message: 'Загружаем плейлисты Яндекса…' });
    const plListResp = await this.fetchWithTimeout(`${YANDEX_BASE}/users/${uid}/playlists/list`, {
      headers: { Authorization: `OAuth ${token}`, 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER }
    }, 8000);

    let syncedPlaylists = 0;
    if (plListResp.ok) {
      const plJson = await plListResp.json();
      const list = plJson?.result || [];
      for (let i = 0; i < list.length; i++) {
        const obj = list[i];
        const kind = obj.kind;
        if (kind == null) continue;
        const ownerUid = String(obj?.owner?.uid || uid);
        onProgress({
          progress: 0.55 + (0.4 * (i + 1)) / Math.max(1, list.length),
          message: `Плейлист «${obj.title || kind}»…`
        });
        const tracks = await this.fetchYandexPlaylistTracks(token, ownerUid, kind, likedIdSet);
        this.store.createPlaylist({
          id: `yandex_${ownerUid}_${kind}`,
          title: obj.title || `Плейлист #${kind}`,
          description: obj.description || '',
          tracks,
          coverUrl: formatYandexCover(obj?.cover?.uri || obj.ogImage),
          isYandex: true,
          yandexKind: kind,
          yandexOwnerUid: ownerUid,
          sourceService: 'YANDEX'
        });
        syncedPlaylists++;
      }
    }

    onProgress({ progress: 1.0, message: `Готово: ${likedTracks.length} лайков, ${syncedPlaylists} плейлистов` });
    return { likedCount: likedTracks.length, playlistsCount: syncedPlaylists };
  }

  async pushLikeToYandex(track, isLiked) {
    const token = this.store.getYandexToken();
    const uid = this.store.getSession()?.yandexUid;
    if (!token || !uid || !track?.yandexId) return false;
    const action = isLiked ? 'add-multiple' : 'remove';
    const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/users/${uid}/likes/tracks/${action}`, {
      method: 'POST',
      headers: {
        Authorization: `OAuth ${token}`,
        'Content-Type': 'application/x-www-form-urlencoded',
        'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER
      },
      body: `track-ids=${encodeURIComponent(track.yandexId)}`
    }, 6000);
    return resp.ok;
  }

  async pushPlaylistTracksToYandex(playlist, tracks, isAdd = true) {
    const token = this.store.getYandexToken();
    const uid = this.store.getSession()?.yandexUid;
    if (!token || !uid || !playlist?.isYandex || playlist.yandexKind == null) return false;
    const yandexTracks = (tracks || []).filter(t => !!t?.yandexId);
    if (!yandexTracks.length) return false;
    const owner = playlist.yandexOwnerUid || uid;
    const kind = playlist.yandexKind;
    const infoResp = await this.fetchWithTimeout(`${YANDEX_BASE}/users/${owner}/playlists/${kind}`, {
      headers: { Authorization: `OAuth ${token}`, 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER }
    }, 6000);
    if (!infoResp.ok) return false;
    const infoJson = await infoResp.json();
    const revision = Number(infoJson?.result?.revision) || 1;
    const diff = isAdd
      ? [{ op: 'insert', at: 0, tracks: yandexTracks.map(t => ({ id: String(t.yandexId) })) }]
      : [{ op: 'delete', from: 0, to: Math.max(1, yandexTracks.length), tracks: yandexTracks.map(t => ({ id: String(t.yandexId) })) }];
    const body = `diff=${encodeURIComponent(JSON.stringify(diff))}&revision=${revision}`;
    const postResp = await this.fetchWithTimeout(`${YANDEX_BASE}/users/${owner}/playlists/${kind}/change-relative`, {
      method: 'POST',
      headers: {
        Authorization: `OAuth ${token}`,
        'Content-Type': 'application/x-www-form-urlencoded',
        'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER
      },
      body
    }, 6000);
    return postResp.ok;
  }

  async fetchYandexTracksByIds(token, rawIds, markLiked = false) {
    if (!rawIds.length) return [];
    const byId = new Map();
    for (let i = 0; i < rawIds.length; i += 80) {
      const chunk = rawIds.slice(i, i + 80);
      const body = new URLSearchParams({ 'track-ids': chunk.join(','), 'with-positions': 'false' });
      try {
        const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/tracks`, {
          method: 'POST',
          headers: {
            Authorization: `OAuth ${token}`,
            'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER,
            'Content-Type': 'application/x-www-form-urlencoded'
          },
          body: body.toString()
        }, 8000);
        if (resp.ok) {
          const json = await resp.json();
          for (const obj of json?.result || []) {
            const parsed = parseYandexTrack(obj, markLiked);
            if (parsed && parsed.yandexId) byId.set(parsed.yandexId, parsed);
          }
        }
      } catch (_) {}
    }
    const seen = new Set();
    const ordered = [];
    for (const entry of rawIds) {
      const clean = String(entry).split(':')[0];
      if (!seen.has(clean) && byId.has(clean)) {
        seen.add(clean);
        ordered.push(byId.get(clean));
      }
    }
    return ordered;
  }

  async fetchYandexPlaylistTracks(token, ownerUid, kind, likedIdSet = new Set()) {
    try {
      const headers = { 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER, 'Accept-Language': 'ru' };
      if (token) headers.Authorization = `OAuth ${token}`;
      const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/users/${ownerUid}/playlists/${kind}`, { headers }, 8000);
      if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return [];
      }
      const json = await resp.json();
      const tracksArr = json?.result?.tracks || [];
      const out = [];
      for (const wrapper of tracksArr) {
        const obj = wrapper?.track || wrapper;
        const parsed = parseYandexTrack(obj, likedIdSet.has(String(obj?.id || '')));
        if (parsed) out.push(parsed);
      }
      return out;
    } catch (_) {
      return [];
    }
  }

  async fetchYandexChart() {
    const token = this.store.getYandexToken();
    try {
      const headers = { 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER, 'Accept-Language': 'ru' };
      if (token) headers.Authorization = `OAuth ${token}`;
      const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/landing3/chart`, { headers }, 4500);
      if (resp.ok) {
        const json = await resp.json();
        const tracksArr = json?.result?.chart?.tracks || [];
        const parsed = tracksArr
          .slice(0, 24)
          .map(w => parseYandexTrack(w?.track || w, false))
          .filter(Boolean)
          .map(t => this.store.annotateTrackWithOfflineState(t));
        if (parsed.length) return parsed;
      }
    } catch (_) {}

    // Resilient fallback when Yandex returns 451 (foreign VPN) or cold-start guest timeout
    const out = [];
    const seen = new Set();
    try {
      const dzResp = await this.fetchWithTimeout('https://api.deezer.com/chart/0/tracks?limit=24', {}, 4000);
      if (dzResp.ok) {
        const dz = await dzResp.json();
        for (const item of (dz?.data || [])) {
          if (!item?.title || !item?.artist?.name) continue;
          const k = `${item.artist.name.toLowerCase()}|${item.title.toLowerCase()}`;
          if (seen.has(k)) continue;
          seen.add(k);
          out.push(this.store.annotateTrackWithOfflineState({
            id: `dz_${item.id}`,
            title: item.title,
            artist: item.artist.name,
            album: item.album?.title || 'Чарт',
            durationMs: Math.round((Number(item.duration) || 0) * 1000),
            coverUrl: item.album?.cover_xl || item.album?.cover_big || item.album?.cover_medium || null,
            source: 'CHART'
          }));
        }
      }
    } catch (_) {}
    if (out.length < 10) {
      try {
        const hm = await this.fetchHitmoCandidates('хиты 2025', 16);
        for (const c of hm) {
          const k = `${(c.artist || '').toLowerCase()}|${(c.title || '').toLowerCase()}`;
          if (seen.has(k)) continue;
          seen.add(k);
          out.push(this.store.annotateTrackWithOfflineState({
            id: `hm_${c.id}`,
            title: c.title,
            artist: c.artist,
            album: 'Чарт Hitmo',
            durationMs: c.durationMs,
            coverUrl: c.coverUrl,
            mp3Url: c.mp3Url,
            source: 'HITMO'
          }));
        }
      } catch (_) {}
    }
    return out.slice(0, 24);
  }

  async searchYandex(query, limit = 15) {
    const token = this.store.getYandexToken();
    try {
      const headers = { 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER, 'Accept-Language': 'ru' };
      if (token) headers.Authorization = `OAuth ${token}`;
      const url = `${YANDEX_BASE}/search?text=${encodeURIComponent(query)}&type=track&page=0&nococrrect=false`;
      const resp = await this.fetchWithTimeout(url, { headers }, 3800);
      if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return [];
      }
      const json = await resp.json();
      const results = json?.result?.tracks?.results || [];
      return results.slice(0, limit).map(t => parseYandexTrack(t, false)).filter(Boolean);
    } catch (_) {
      return [];
    }
  }

  async resolveYandexDirect(yandexTrackId, quality = 'HIGH', trackDurationMs = 0) {
    const token = this.store.getYandexToken();
    if (!token || !yandexTrackId) return null;
    try {
      const infoResp = await this.fetchWithTimeout(`${YANDEX_BASE}/tracks/${yandexTrackId}/download-info`, {
        headers: { Authorization: `OAuth ${token}`, 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER }
      }, 2400);
      if (!infoResp.ok) return null;
      const json = await infoResp.json();
      const items = json?.result || [];
      const targetBitrate = QUALITY_BITRATE[quality] || 320;
      let bestUrl = null;
      let bestDelta = Infinity;
      for (const item of items) {
        if (item.preview) continue;
        if (!item.downloadInfoUrl || !item.downloadInfoUrl.startsWith('https://')) continue;
        const delta = Math.abs((item.bitrateInKbps || 192) - targetBitrate);
        if (delta < bestDelta) {
          bestDelta = delta;
          bestUrl = item.downloadInfoUrl;
        }
      }
      if (!bestUrl) return null;

      const xmlResp = await this.fetchWithTimeout(bestUrl, {
        headers: { Authorization: `OAuth ${token}` }
      }, 2400);
      if (!xmlResp.ok) return null;
      const xml = await xmlResp.text();
      const host = extractXmlTag(xml, 'host');
      const filePath = extractXmlTag(xml, 'path');
      const ts = extractXmlTag(xml, 'ts');
      const s = extractXmlTag(xml, 's');
      if (!host || !filePath || !ts || !s) return null;

      const cleanPath = filePath.replace(/^\/+/, '');
      const sign = crypto.createHash('md5').update(YANDEX_SIGN_SALT + cleanPath + s).digest('hex');
      const audioUrl = `https://${host}/get-mp3/${sign}/${ts}${filePath}`;

      // Guard against 30-second Yandex preview clips returned without Plus
      if (trackDurationMs === 0 || trackDurationMs >= 50_000) {
        try {
          const headResp = await this.fetchWithTimeout(audioUrl, {
            method: 'HEAD',
            headers: { Authorization: `OAuth ${token}` }
          }, 2200);
          const len = Number(headResp.headers.get('content-length') || 0);
          if (len > 0) {
            if (len < 950_000 || (trackDurationMs >= 65_000 && len < Math.floor((trackDurationMs / 1000) * 7_500))) {
              return null;
            }
          }
        } catch (_) {}
      }

      return {
        audioUrl,
        source: 'YANDEX_DIRECT',
        sourceLabel: 'Яндекс Музыка',
        mimeType: 'audio/mpeg',
        headers: { Authorization: `OAuth ${token}` }
      };
    } catch (_) {
      return null;
    }
  }

  // ---------------------------------------------------------------------------
  // Hitmo MP3 Catalog (Direct 320kbps MP3s)
  // ---------------------------------------------------------------------------
  async fetchHitmoCandidates(query, limit = 12) {
    const encoded = encodeURIComponent(query);
    return raceFirstNonEmpty(HITMO_HOSTS, async (host) => {
      try {
        const resp = await this.fetchWithTimeout(`${host}/search?q=${encoded}`, {
          headers: { Referer: `${host}/`, 'Accept-Language': 'ru-RU,ru;q=0.9,en;q=0.7' }
        }, 3500);
        if (!resp.ok) return [];
        const html = await resp.text();
        return parseHitmoHtml(html, host, limit);
      } catch (_) {
        return [];
      }
    });
  }

  async searchHitmo(query, limit = 12) {
    const cands = await this.fetchHitmoCandidates(query, limit);
    return cands.map(c => {
      const id = `hm_${c.id}`;
      let referer = 'https://rus.hitmotop.com/';
      try { referer = `${new URL(c.mp3Url).origin}/`; } catch (_) {}
      this.putPreResolved(id, {
        audioUrl: c.mp3Url,
        source: 'HITMO',
        sourceLabel: 'Hitmo · MP3',
        mimeType: 'audio/mpeg',
        headers: { Referer: referer }
      });
      return {
        id,
        title: c.title,
        artist: c.artist,
        album: 'Hitmo',
        durationMs: c.durationMs,
        coverUrl: c.coverUrl,
        mp3Url: c.mp3Url,
        source: 'HITMO'
      };
    });
  }

  async resolveHitmo(artist, title, durationMs, preferUncensored = true) {
    const cleanT = cleanTitle(title);
    const cleanA = cleanArtist(artist);
    let cands = await this.fetchHitmoCandidates(`${cleanA} ${cleanT}`.trim(), 10);
    if (!cands.length && cleanT.length >= 3 && cleanA) {
      cands = await this.fetchHitmoCandidates(cleanT, 10);
    }
    if (!cands.length) return null;
    const ranked = cands
      .map(c => ({ c, score: scoreCandidate(c.title, c.artist, c.durationMs, title, cleanT, cleanA, durationMs, preferUncensored) }))
      .sort((a, b) => b.score - a.score);
    const best = ranked.find(r => r.score >= 38)?.c;
    if (!best) return null;
    let referer = 'https://rus.hitmotop.com/';
    try { referer = `${new URL(best.mp3Url).origin}/`; } catch (_) {}
    return {
      audioUrl: best.mp3Url,
      source: 'HITMO',
      sourceLabel: 'Hitmo · MP3',
      mimeType: 'audio/mpeg',
      headers: { Referer: referer }
    };
  }

  // ---------------------------------------------------------------------------
  // JioSaavn Public JSON API
  // ---------------------------------------------------------------------------
  async fetchSaavnCandidates(query, limit = 8) {
    const encoded = encodeURIComponent(query);
    return raceFirstNonEmpty(SAAVN_HOSTS, async (host) => {
      try {
        const resp = await this.fetchWithTimeout(`${host}/api/search/songs?query=${encoded}&limit=${limit}`, {}, 3800);
        if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return [];
      }
        const json = await resp.json();
        const items = json?.data?.results || json?.results || [];
        const out = [];
        for (const item of items) {
          const urls = item.downloadUrl || [];
          let bestUrl = null;
          let bestQ = 0;
          for (const u of urls) {
            const link = u.url || u.link;
            const q = parseInt(String(u.quality || '0'), 10) || 0;
            if (link && link.startsWith('http') && q >= bestQ) {
              bestQ = q;
              bestUrl = link;
            }
          }
          if (!bestUrl) continue;
          const imgs = item.image || [];
          const cover = imgs.length ? (imgs[imgs.length - 1].url || imgs[imgs.length - 1].link) : null;
          const artistsArr = item?.artists?.primary || [];
          const artist = artistsArr.map(a => a.name).filter(Boolean).join(', ') || item.primaryArtists || 'Unknown';
          out.push({
            id: String(item.id || Math.random().toString(36).slice(2)),
            title: decodeHtmlEntities(item.name || item.title || ''),
            artist: decodeHtmlEntities(artist),
            album: decodeHtmlEntities(item?.album?.name || ''),
            durationMs: (Number(item.duration) || 0) * 1000,
            coverUrl: cover,
            audioUrl: bestUrl
          });
        }
        return out;
      } catch (_) {
        return [];
      }
    });
  }

  async searchSaavn(query, limit = 8) {
    const cands = await this.fetchSaavnCandidates(query, limit);
    return cands.map(c => {
      const id = `sv_${c.id}`;
      this.putPreResolved(id, {
        audioUrl: c.audioUrl,
        source: 'SAAVN',
        sourceLabel: 'Saavn · AAC',
        mimeType: 'audio/mp4'
      });
      return {
        id,
        title: c.title,
        artist: c.artist,
        album: c.album,
        durationMs: c.durationMs,
        coverUrl: c.coverUrl,
        source: 'SAAVN'
      };
    });
  }

  async resolveSaavn(artist, title, durationMs) {
    const cleanT = cleanTitle(title);
    const cleanA = cleanArtist(artist);
    const cands = await this.fetchSaavnCandidates(`${cleanA} ${cleanT}`.trim(), 8);
    if (!cands.length) return null;
    const ranked = cands
      .map(c => ({ c, score: scoreCandidate(c.title, c.artist, c.durationMs, title, cleanT, cleanA, durationMs) }))
      .sort((a, b) => b.score - a.score);
    const best = ranked.find(r => r.score >= 42)?.c;
    if (!best) return null;
    return {
      audioUrl: best.audioUrl,
      source: 'SAAVN',
      sourceLabel: 'Saavn · AAC',
      mimeType: 'audio/mp4'
    };
  }

  // ---------------------------------------------------------------------------
  // SoundCloud Public API v2
  // ---------------------------------------------------------------------------
  async getSoundCloudClientId(forceRefresh = false) {
    if (!forceRefresh && this.scClientId && Date.now() - this.scClientIdTs < 6 * 3600_000) {
      return this.scClientId;
    }
    if (Date.now() < (this.scClientIdNegUntil || 0)) return null;
    if (this.inFlightScClientId) return this.inFlightScClientId;

    this.inFlightScClientId = (async () => {
      try {
        const home = await this.fetchWithTimeout('https://soundcloud.com', {}, 8000);
        if (!home.ok) {
          this.scClientIdNegUntil = Date.now() + 60_000;
          return null;
        }
        const html = await home.text();
        const scriptUrls = [...html.matchAll(/src="(https:\/\/a-v2\.sndcdn\.com\/assets\/[^"]+\.js)"/g)]
          .map(m => m[1])
          .slice(-5)
          .reverse();
        if (!scriptUrls.length) {
          this.scClientIdNegUntil = Date.now() + 60_000;
          return null;
        }
        const found = await raceFirstTruthy(scriptUrls, async (scriptUrl) => {
          try {
            const jsResp = await this.fetchWithTimeout(scriptUrl, {}, 25_000);
            if (!jsResp.ok) return null;
            const js = await jsResp.text();
            const m = js.match(/client_id\s*:\s*"([a-zA-Z0-9_-]{20,40})"/);
            return m && m[1] ? m[1] : null;
          } catch (_) {
            return null;
          }
        });
        if (found) {
          this.scClientId = found;
          this.scClientIdTs = Date.now();
          this.scClientIdNegUntil = 0;
          try {
            if (this._scCacheFile) {
              fs.mkdirSync(path.dirname(this._scCacheFile), { recursive: true });
              fs.writeFileSync(this._scCacheFile, JSON.stringify({ id: found, ts: this.scClientIdTs }));
            }
          } catch (_) {}
          return this.scClientId;
        }
      } catch (_) {}
      this.scClientIdNegUntil = Date.now() + 60_000;
      return null;
    })();

    try {
      return await this.inFlightScClientId;
    } finally {
      this.inFlightScClientId = null;
    }
  }

  _pickSoundCloudTranscoding(transcodings) {
    const valid = (transcodings || []).filter(t => {
      if (!t || !t.url || t.snipped || String(t.url).includes('/preview/')) return false;
      const proto = String(t?.format?.protocol || '').toLowerCase();
      if (proto === 'progressive') return true;
      if (proto === 'hls') {
        const mime = String(t?.format?.mime_type || '').toLowerCase();
        // Support clear fMP4 AAC (aac_160k / aac_96k) and MP3 HLS; skip DRM-encrypted HLS
        return mime.includes('mp4') || mime.includes('mpeg');
      }
      return false;
    });
    if (!valid.length) return null;
    const progressive = valid.find(t => t?.format?.protocol === 'progressive');
    if (progressive) return progressive;
    const hlsMp4 = valid.find(t => t?.format?.protocol === 'hls' && String(t?.format?.mime_type || '').toLowerCase().includes('mp4'));
    return hlsMp4 || valid[0];
  }

  async searchSoundCloud(query, limit = 10) {
    try {
      const cid = await this.getSoundCloudClientId();
      if (!cid) return [];
      const resp = await this.fetchWithTimeout(
        `https://api-v2.soundcloud.com/search/tracks?q=${encodeURIComponent(query)}&client_id=${cid}&limit=${limit}`,
        {},
        2100
      );
      if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return [];
      }
      const json = await resp.json();
      return (json?.collection || [])
        .filter(item => {
          const policy = String(item?.policy || 'ALLOW').toUpperCase();
          if (policy === 'SNIP' || policy === 'BLOCK') return false;
          if (Number(item?.duration || 0) < 45_000) return false;
          return !!this._pickSoundCloudTranscoding(item?.media?.transcodings);
        })
        .map(item => ({
          id: `sc_${item.id}`,
          title: item.title || 'SoundCloud Track',
          artist: item?.user?.username || 'SoundCloud',
          album: 'SoundCloud',
          durationMs: Number(item.duration) || 0,
          coverUrl: item.artwork_url ? item.artwork_url.replace('-large', '-t500x500') : item?.user?.avatar_url || null,
          source: 'SOUNDCLOUD',
          _scTranscodings: item?.media?.transcodings || null
        }));
    } catch (_) {
      return [];
    }
  }

  async resolveSoundCloud(artist, title, durationMs, preferUncensored = true) {
    try {
      const cid = await this.getSoundCloudClientId();
      if (!cid) return null;
      const cleanT = cleanTitle(title);
      const cleanA = cleanArtist(artist);
      const resp = await this.fetchWithTimeout(
        `https://api-v2.soundcloud.com/search/tracks?q=${encodeURIComponent(`${cleanA} ${cleanT}`.trim())}&client_id=${cid}&limit=8`,
        {},
        3800
      );
      if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return null;
      }
      const json = await resp.json();
      const items = json?.collection || [];
      const ranked = items
        .map(item => ({
          item,
          score: scoreCandidate(item.title || '', item?.user?.username || '', Number(item.duration) || 0, title, cleanT, cleanA, durationMs, preferUncensored)
        }))
        .sort((a, b) => b.score - a.score);

      for (const { item, score } of ranked) {
        if (score < 38) break;
        const policy = String(item?.policy || 'ALLOW').toUpperCase();
        if (policy === 'SNIP' || policy === 'BLOCK') continue;
        if (Number(item?.duration || 0) > 0 && Number(item.duration) < 45_000) continue;
        const picked = this._pickSoundCloudTranscoding(item?.media?.transcodings);
        if (!picked || !picked.url) continue;
        const streamResp = await this.fetchWithTimeout(`${picked.url}?client_id=${cid}`, {}, 3500);
        if (!streamResp.ok) continue;
        const streamJson = await streamResp.json();
        if (streamJson?.url) {
          const isHls = picked?.format?.protocol === 'hls';
          const mimeRaw = String(picked?.format?.mime_type || '').toLowerCase();
          return {
            audioUrl: streamJson.url,
            isHls,
            source: 'SOUNDCLOUD',
            sourceLabel: 'SoundCloud',
            mimeType: mimeRaw.includes('mp4') ? 'audio/mp4' : 'audio/mpeg'
          };
        }
      }
    } catch (_) {}
    return null;
  }

  // ---------------------------------------------------------------------------
  // Piped & Invidious (YouTube Music Relay)
  // ---------------------------------------------------------------------------
  async searchPiped(query, limit = 10) {
    const encoded = encodeURIComponent(query);
    return raceFirstNonEmpty(PIPED_INSTANCES, async (host) => {
      try {
        const resp = await this.fetchWithTimeout(`${host}/search?q=${encoded}&filter=music_songs`, {}, 3600);
        if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return [];
      }
        const json = await resp.json();
        const items = json?.items || [];
        return items
          .filter(it => it.url && it.title)
          .slice(0, limit)
          .map(it => {
            const vid = String(it.url).replace(/.*v=/, '').split('&')[0];
            return {
              id: `yt_${vid}`,
              youtubeVideoId: vid,
              title: it.title,
              artist: (it.uploaderName || 'YouTube Music').replace(/\s*-\s*Topic$/i, ''),
              album: 'YouTube Music',
              durationMs: (Number(it.duration) || 0) * 1000,
              coverUrl: it.thumbnail || `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`,
              source: 'YOUTUBE'
            };
          });
      } catch (_) {
        return [];
      }
    });
  }

  async resolvePipedVideo(videoId) {
    if (!videoId) return null;
    return raceFirstTruthy(PIPED_INSTANCES, async (host) => {
      try {
        const resp = await this.fetchWithTimeout(`${host}/streams/${videoId}`, {}, 3800);
        if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return null;
      }
        const json = await resp.json();
        const streams = (json?.audioStreams || []).filter(s => s.url && s.url.startsWith('http'));
        if (!streams.length) return null;
        streams.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
        const pick = streams.find(s => (s.mimeType || '').includes('mp4')) || streams[0];
        return {
          audioUrl: pick.url,
          source: 'PIPED',
          sourceLabel: 'YouTube Music',
          mimeType: pick.mimeType || 'audio/mp4',
          youtubeVideoId: videoId
        };
      } catch (_) {
        return null;
      }
    });
  }

  async resolveInvidious(artist, title, videoId = null) {
    try {
      let vid = videoId;
      if (!vid) {
        const q = encodeURIComponent(`${cleanArtist(artist)} ${cleanTitle(title)} audio`.trim());
        vid = await raceFirstTruthy(INVIDIOUS_INSTANCES, async (host) => {
          try {
            const resp = await this.fetchWithTimeout(`${host}/api/v1/search?q=${q}&type=video`, {}, 3500);
            if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return null;
      }
            const arr = await resp.json();
            return arr?.[0]?.videoId || null;
          } catch (_) { return null; }
        });
      }
      if (!vid) return null;
      return raceFirstTruthy(INVIDIOUS_INSTANCES, async (host) => {
        try {
          const resp = await this.fetchWithTimeout(`${host}/api/v1/videos/${vid}`, {}, 3800);
          if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return null;
      }
          const json = await resp.json();
          const fmts = (json?.adaptiveFormats || []).filter(f => (f.type || '').startsWith('audio/') && f.url);
          if (!fmts.length) return null;
          fmts.sort((a, b) => Number(b.bitrate || 0) - Number(a.bitrate || 0));
          const pick = fmts.find(f => (f.type || '').includes('mp4')) || fmts[0];
          return {
            audioUrl: pick.url,
            source: 'INVIDIOUS',
            sourceLabel: 'Invidious · YT',
            mimeType: (pick.type || 'audio/mp4').split(';')[0],
            youtubeVideoId: vid
          };
        } catch (_) { return null; }
      });
    } catch (_) {
      return null;
    }
  }

  _findVerifiedYtVideoId(artist, title, durationMs, proxyUrl, timeoutMs, signal) {
    const cleanT = cleanTitle(title);
    const cleanA = cleanArtist(artist);
    if (!cleanT) return Promise.resolve(null);
    const queryArtist = String(artist || cleanA || '')
      .replace(/[,&]+/g, ' ')
      .replace(/\b(?:feat\.?|ft\.?)\b/gi, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    const query = `ytsearch6:${[queryArtist || cleanA, cleanT].filter(Boolean).join(' ')}`;
    const args = [
      '-4',
      '--flat-playlist',
      '--no-warnings',
      '--print', 'id',
      '--print', 'duration',
      '--print', 'channel',
      '--print', 'title'
    ];
    if (proxyUrl) args.push('--proxy', proxyUrl);
    else args.push('--proxy', '');
    args.push(query);

    const basePath = process.env.PATH || '/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin';
    const macExtras = process.platform === 'darwin' ? ':/opt/homebrew/bin:/usr/local/bin' : '';
    const spawnEnv = {
      ...process.env,
      PATH: `${basePath}${macExtras}`
    };
    const execOpts = signal ? { timeout: timeoutMs, signal, env: spawnEnv } : { timeout: timeoutMs, env: spawnEnv };
    return new Promise((resolve) => {
      execFile('yt-dlp', args, execOpts, (err, stdout) => {
        if (err || !stdout) return resolve(null);
        const lines = stdout.split(/\r?\n/).map(s => s.trim()).filter((_, i, a) => i < a.length - 1 || a[i] !== '');
        let bestId = null;
        let bestScore = 0;
        for (let i = 0; i + 3 < lines.length; i += 4) {
          const vid = lines[i];
          const durSec = Number(lines[i + 1]) || 0;
          const ch = lines[i + 2] || '';
          const vTitle = lines[i + 3] || '';
          if (!vid || (durSec > 0 && durSec < 45 && (!durationMs || durationMs >= 55_000))) continue;
          let sc = scoreCandidate(vTitle, ch, durSec * 1000, title, cleanT, queryArtist || cleanA, durationMs);
          if (/topic/i.test(ch)) sc += 8;
          if (sc > bestScore) {
            bestScore = sc;
            bestId = vid;
          }
        }
        resolve(bestScore >= 40 ? bestId : null);
      });
    });
  }

  _runYtDlpOnce(target, proxyUrl, durationMs, youtubeVideoId, timeoutMs, signal, extraExtractorArgs = null) {
    const args = [
      '-4',
      '--no-playlist',
      '--no-warnings',
      '--js-runtimes', 'node'
    ];
    if (extraExtractorArgs) {
      args.push('--extractor-args', extraExtractorArgs);
    } else {
      args.push('--remote-components', 'ejs:github');
    }
    args.push(
      '-f', 'bestaudio[ext=m4a][protocol^=http]/bestaudio[ext=webm][protocol^=http]/bestaudio[protocol^=http]/bestaudio',
      '--print', '%(id)s\t%(ext)s\t%(duration)s\t%(http_headers)j\t%(url)s'
    );
    if (proxyUrl) args.push('--proxy', proxyUrl);
    else args.push('--proxy', '');
    args.push(target);

    const basePath = process.env.PATH || '/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin';
    const macExtras = process.platform === 'darwin' ? ':/opt/homebrew/bin:/usr/local/bin' : '';
    const spawnEnv = {
      ...process.env,
      PATH: `${basePath}${macExtras}`
    };
    const execOpts = signal ? { timeout: timeoutMs, signal, env: spawnEnv } : { timeout: timeoutMs, env: spawnEnv };
    return new Promise((resolve) => {
      execFile('yt-dlp', args, execOpts, (err, stdout) => {
        if (err || !stdout) return resolve(null);
        const line = stdout.trim().split(/\r?\n/).find(l => l.includes('http'));
        if (!line) return resolve(null);
        const parts = line.split('\t');
        const vid = (parts[0] && !parts[0].startsWith('http')) ? parts[0].trim() : youtubeVideoId;
        const ext = (parts[1] && !parts[1].startsWith('http')) ? parts[1].trim() : 'm4a';
        const ytDurSec = Number(parts[2]) || 0;
        let parsedHeaders = null;
        if (parts[3] && parts[3].startsWith('{')) {
          try { parsedHeaders = JSON.parse(parts[3]); } catch (_) {}
        }
        const audioUrl = parts.find(p => p.startsWith('https://') || p.startsWith('http://'));
        if (!audioUrl || audioUrl.includes('.m3u8')) return resolve(null);
        // Reject <45s YouTube shorts/teasers unless track is known to be short
        if (ytDurSec > 0 && ytDurSec < 45 && (!durationMs || durationMs >= 55_000)) {
          return resolve(null);
        }
        resolve({
          audioUrl,
          source: 'YTDLP',
          sourceLabel: 'YouTube Music',
          mimeType: ext === 'webm' ? 'audio/webm' : 'audio/mp4',
          ...(parsedHeaders ? { headers: parsedHeaders } : {}),
          youtubeVideoId: vid || undefined,
          usedProxyUrl: proxyUrl || null
        });
      });
    });
  }

  async resolveYtDlp(artist, title, durationMs, youtubeVideoId = null, signal = null) {
    const cleanT = cleanTitle(title);
    const cleanA = cleanArtist(artist);
    if (!youtubeVideoId && !cleanT) return null;

    const settings = this.store.getSettings();
    let proxyUrl = null;
    const isDirect = (settings.proxyMode || 'direct') === 'direct';
    if (!isDirect) {
      if (settings.proxyMode === 'custom' && settings.proxyUrl) {
        proxyUrl = settings.proxyUrl.trim();
      } else if (settings.proxyMode === 'auto') {
        proxyUrl = await detectAutoProxyUrl();
      }
    }
    if (signal?.aborted) return null;

    let chosenVid = youtubeVideoId || null;
    if (!chosenVid) {
      chosenVid = await this.innerTube.findBestVideoId(artist, title, cleanA, cleanT, durationMs).catch(() => null);
      if (!chosenVid && !signal?.aborted) {
        chosenVid = await this._findVerifiedYtVideoId(artist, title, durationMs, proxyUrl, 5500, signal);
      }
      if (!chosenVid && isDirect && settings.youtubeBypassEnabled !== false && !signal?.aborted) {
        try {
          const bpUrl = await youtubeBypassProxy.ensureStarted();
          if (bpUrl && !signal?.aborted) {
            chosenVid = await this._findVerifiedYtVideoId(artist, title, durationMs, bpUrl, 5500, signal);
          }
        } catch (_) {}
      }
      if (!chosenVid && isDirect && !signal?.aborted) {
        const fp = await detectAutoProxyUrl();
        if (fp && !signal?.aborted) {
          chosenVid = await this._findVerifiedYtVideoId(artist, title, durationMs, fp, 5000, signal);
        }
      }
      if (!chosenVid || signal?.aborted) return null;
    }

    const target = `https://www.youtube.com/watch?v=${chosenVid}`;

    // Try fast visionos client first (~10s, bypasses tv EJS stall and passes 1MB PoToken check), then full default
    let res = await this._runYtDlpOnce(target, proxyUrl, durationMs, chosenVid, 16_000, signal, 'youtube:player_client=visionos');
    if (!res && !signal?.aborted) {
      res = await this._runYtDlpOnce(target, proxyUrl, durationMs, chosenVid, 22_000, signal);
    }
    if (!res && isDirect && settings.youtubeBypassEnabled !== false && !signal?.aborted) {
      try {
        const bypassUrl = await youtubeBypassProxy.ensureStarted();
        if (bypassUrl && !signal?.aborted) {
          res = await this._runYtDlpOnce(target, bypassUrl, durationMs, chosenVid, 16_000, signal, 'youtube:player_client=visionos');
          if (res) res.usedProxyUrl = bypassUrl;
        }
      } catch (_) {}
    }
    if (!res && isDirect && !signal?.aborted) {
      const fallbackProxy = await detectAutoProxyUrl();
      if (fallbackProxy && !signal?.aborted) {
        res = await this._runYtDlpOnce(target, fallbackProxy, durationMs, chosenVid, 15_000, signal, 'youtube:player_client=visionos');
      }
    }
    return res;
  }

  // ---------------------------------------------------------------------------
  // Audius Open Catalog
  // ---------------------------------------------------------------------------
  async searchAudius(query, limit = 6) {
    try {
      const resp = await this.fetchWithTimeout(
        `${AUDIUS_HOST}/v1/tracks/search?query=${encodeURIComponent(query)}&app_name=qwsturs_music`,
        {},
        3500
      );
      if (!resp.ok) {
        if (resp.status === 401 || resp.status === 403) {
          this.scClientId = null;
          this.scClientIdTs = 0;
        }
        return [];
      }
      const json = await resp.json();
      return (json?.data || []).slice(0, limit).map(t => {
        const id = `au_${t.id}`;
        const streamUrl = `${AUDIUS_HOST}/v1/tracks/${t.id}/stream?app_name=qwsturs_music`;
        this.putPreResolved(id, {
          audioUrl: streamUrl,
          source: 'AUDIUS',
          sourceLabel: 'Audius',
          mimeType: 'audio/mpeg'
        });
        return {
          id,
          title: t.title || 'Audius Track',
          artist: t?.user?.name || 'Audius Artist',
          album: 'Audius',
          durationMs: (Number(t.duration) || 0) * 1000,
          coverUrl: t?.artwork?.['480x480'] || t?.artwork?.['150x150'] || null,
          source: 'AUDIUS'
        };
      });
    } catch (_) {
      return [];
    }
  }

  // ---------------------------------------------------------------------------
  // Progressive Multi-Source Search (emits results live as each service responds!)
  // ---------------------------------------------------------------------------
  async searchProgressive(query, onUpdate) {
    const trimmed = (query || '').trim();
    if (!trimmed) {
      onUpdate({ tracks: [], isStillSearching: false, error: null });
      return;
    }

    const cacheKey = trimmed.toLowerCase();
    const cached = this.searchCache.get(cacheKey);
    if (cached && Date.now() - cached.ts < 120_000 && cached.tracks.length > 0) {
      const annotated = cached.tracks.map(t => this.store.annotateTrackWithOfflineState(t));
      onUpdate({ tracks: annotated, isStillSearching: false, error: null });
      return;
    }

    const withSearchTimeout = (promise, ms) => new Promise((resolve) => {
      let settled = false;
      const timer = setTimeout(() => {
        if (!settled) {
          settled = true;
          resolve([]);
        }
      }, ms);
      Promise.resolve(promise)
        .then(res => {
          if (!settled) {
            settled = true;
            clearTimeout(timer);
            resolve(Array.isArray(res) ? res : []);
          }
        })
        .catch(() => {
          if (!settled) {
            settled = true;
            clearTimeout(timer);
            resolve([]);
          }
        });
    });

    const bucket = new Map(); // dedupeKey -> Track
    const mergeAndEmit = (tracks, isStillSearching) => {
      for (const raw of tracks) {
        const annotated = this.store.annotateTrackWithOfflineState(raw);
        const key = `${(annotated.artist || '').toLowerCase().trim()}|${(annotated.title || '').toLowerCase().trim()}`;
        if (!bucket.has(key)) {
          bucket.set(key, annotated);
        } else if (!bucket.get(key).localFilePath && annotated.localFilePath) {
          bucket.set(key, annotated);
        }
      }
      onUpdate({ tracks: Array.from(bucket.values()), isStillSearching, error: null });
    };

    const tasks = [
      withSearchTimeout(this.searchYandex(trimmed, 14), 1850),
      withSearchTimeout(this.searchHitmo(trimmed, 12), 1850),
      withSearchTimeout(this.innerTube.searchMusicTracks(trimmed, 15), 1850),
      withSearchTimeout(this.searchSaavn(trimmed, 8), 1500),
      withSearchTimeout(this.searchSoundCloud(trimmed, 10), 1500),
      withSearchTimeout(this.searchAudius(trimmed, 6), 1500),
      new Promise(resolve => setTimeout(resolve, 320)).then(() =>
        bucket.size >= 3 ? [] : withSearchTimeout(this.searchPiped(trimmed, 10), 1350)
      )
    ];

    let remaining = tasks.length;
    await Promise.all(
      tasks.map(p =>
        p.then(res => {
          remaining--;
          if (Array.isArray(res) && res.length > 0) {
            mergeAndEmit(res, remaining > 0);
          } else if (remaining === 0) {
            const finalTracks = Array.from(bucket.values());
            if (finalTracks.length > 0) {
              if (this.searchCache.size > 40) {
                const firstKey = this.searchCache.keys().next().value;
                this.searchCache.delete(firstKey);
              }
              this.searchCache.set(cacheKey, { ts: Date.now(), tracks: finalTracks });
            }
            onUpdate({ tracks: finalTracks, isStillSearching: false, error: null });
          }
        }).catch(() => {
          remaining--;
          if (remaining === 0) {
            onUpdate({ tracks: Array.from(bucket.values()), isStillSearching: false, error: null });
          }
        })
      )
    );
  }

  async verifyStreamPlayable(res, durationMs = 0) {
    if (!res || !res.audioUrl || !res.audioUrl.startsWith('http')) return false;
    if (res.isHls) {
      try {
        const resp = await this.fetchWithTimeout(res.audioUrl, { headers: { 'User-Agent': WEB_UA, ...(res.headers || {}) }, redirect: 'follow' }, 3800);
        if (!resp || !resp.ok) return false;
        const text = await resp.text();
        if (!text.includes('#EXTM3U')) return false;
        if (/#EXT-X-KEY:[^\n]*METHOD=(?!NONE)/i.test(text)) return false;
        return text.split(/\r?\n/).some(l => {
          const s = l.trim();
          return s && !s.startsWith('#');
        });
      } catch (_) {
        return false;
      }
    }
    // Skip probe for yt-dlp TVHTML5/WEB URLs, but verify mobile/VISIONOS fallback clients against 1MB PoToken cliff
    if (res.source === 'YTDLP' && !/[?&]c=(?:VISIONOS|IOS|ANDROID)\b/i.test(res.audioUrl)) return true;
    try {
      const headers = {
        'User-Agent': WEB_UA,
        ...(res.headers || {})
      };
      if (!String(res.mimeType || '').includes('mpegURL')) {
        headers.Range = 'bytes=0-1023';
      }
      const resp = await this.fetchWithTimeout(res.audioUrl, { headers, redirect: 'follow' }, 7500);
      if (!resp.ok && resp.status !== 206) return false;
      const ctype = String(resp.headers.get('content-type') || '').toLowerCase();
      if (ctype.includes('text/html') || ctype.includes('application/json')) return false;
      const cr = resp.headers.get('content-range') || '';
      const totalFromCr = cr.includes('/') ? Number(cr.split('/').pop()) : 0;
      const cl = Number(resp.headers.get('content-length') || 0);
      const totalBytes = totalFromCr > 0 ? totalFromCr : (resp.status === 200 ? cl : 0);
      if (totalBytes > 0 && totalBytes < 20_000) return false;
      if (totalBytes > 0 && Number(durationMs) >= 130_000 && totalBytes < 850_000) return false;
      if (totalBytes > 0 && Number(durationMs) >= 65_000 && totalBytes < 250_000) return false;
      try { resp.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
      // YouTube PoToken-blocked IOS/ANDROID URLs serve byte 0..1048575 (and even 1048576+1KB), then 403 deeper into the stream
      if (totalBytes > 1_100_000 && /googlevideo\.com/i.test(res.audioUrl)) {
        const probeStart = Math.max(0, totalBytes - 1024);
        const probeEnd = totalBytes - 1;
        const probeTailHeaders = {
          'User-Agent': WEB_UA,
          ...(res.headers || {}),
          Range: `bytes=${probeStart}-${probeEnd}`
        };
        const respTail = await this.fetchWithTimeout(res.audioUrl, { headers: probeTailHeaders, redirect: 'follow' }, 5000);
        try { respTail.body?.cancel?.()?.catch?.(() => {}); } catch (_) {}
        if (!respTail.ok && respTail.status !== 206) return false;
      }
      return true;
    } catch (_) {
      return false;
    }
  }

  // ---------------------------------------------------------------------------
  // All-Parallel Stream Resolver (0ms Offline Fast-Path + Pre-resolved + Race)
  // ---------------------------------------------------------------------------
  async resolveStreamForTrack(track, opts = {}) {
    const excludeSources = new Set(Array.isArray(opts?.excludeSources) ? opts.excludeSources : []);
    const resolveOnly = !!opts?.resolveOnly;
    const forceRefresh = !!opts?.forceRefresh;

    // 1. 0ms Local / Downloaded file fast-path (no network call ever!)
    if (!excludeSources.has('LOCAL_CACHE') && !excludeSources.has('LOCAL_LIBRARY')) {
      const localPath = this.store.findLocalFileForTrack(track);
      if (localPath) {
        return {
          isLocal: true,
          isTempCache: false,
          localFilePath: localPath,
          audioUrl: `qwsturs-media://local?path=${encodeURIComponent(localPath)}`,
          source: track.isLocalLibrary ? 'LOCAL_LIBRARY' : 'LOCAL_CACHE',
          sourceLabel: track.isLocalLibrary ? 'Локальная папка' : 'Офлайн-кэш',
          mimeType: guessMimeFromPath(localPath)
        };
      }
    }

    // 2. 0ms Complete cached track fast-path in stream_tracks_cache
    if (!forceRefresh) {
      const cachedFile = this._findCompleteCachedFile(track);
      if (cachedFile && !excludeSources.has(cachedFile.source)) {
        return cachedFile;
      }
    } else {
      this.invalidateStream(track.id);
    }

    // Respect Offline-Only mode
    const settings = this.store.getSettings();
    if (settings.offlineModeOnly) {
      throw new Error('Включён режим «Только офлайн». Скачайте трек или отключите офлайн-режим.');
    }

    const resolveCandidateOnly = async (excl) => {
      const cached = !forceRefresh ? this.getCachedStream(track.id) : null;
      if (cached && cached.audioUrl && !excl.has(cached.source)) {
        return cached;
      }
      const key = `${track.id}|${[...excl].sort().join(',')}`;
      if (this.inFlightResolves.has(key)) {
        return this.inFlightResolves.get(key);
      }
      const work = this._resolveStreamRace(track, excl, settings);
      this.inFlightResolves.set(key, work);
      try {
        return await work;
      } finally {
        this.inFlightResolves.delete(key);
      }
    };

    const toProxyStream = (candidate) => ({
      ...candidate,
      isLocal: false,
      proxyUrl: `qwsturs-media://proxy?id=${encodeURIComponent(track.id)}`
    });

    if (resolveOnly) {
      const candidate = await resolveCandidateOnly(excludeSources);
      return candidate?.isLocal ? candidate : toProxyStream(candidate);
    }

    const waitForComplete = opts?.waitForComplete !== false;

    const dlKey = `${track.id}|${[...excludeSources].sort().join(',')}`;
    if (!forceRefresh && this.inFlightDownloads.has(dlKey)) {
      const existing = this.inFlightDownloads.get(dlKey);
      return waitForComplete ? existing.finishPromise : existing.earlyPromise;
    }

    let resolveEarly;
    let rejectEarly;
    const earlyPromise = new Promise((res, rej) => {
      resolveEarly = res;
      rejectEarly = rej;
    });
    let earlySettled = false;

    const finishPromise = (async () => {
      const workingExclude = new Set(excludeSources);
      let lastError = null;
      for (let attempt = 0; attempt < 3; attempt++) {
        let candidate;
        try {
          candidate = await resolveCandidateOnly(workingExclude);
        } catch (err) {
          lastError = err;
          break;
        }
        if (candidate?.isLocal) {
          if (!earlySettled) {
            earlySettled = true;
            resolveEarly(candidate);
          }
          return candidate;
        }
        if (!candidate?.audioUrl) break;

        if (Number(track.durationMs || 0) > 600_000) {
          const proxied = toProxyStream(candidate);
          if (!earlySettled) {
            earlySettled = true;
            resolveEarly(proxied);
          }
          return proxied;
        }

        const { earlyPromise: chunkEarly, finishPromise: chunkFinish } = await this._downloadCandidateToStreamCacheDual(track, candidate);
        const dlRes = await chunkEarly;
        if (dlRes.cached) {
          this.markSourceHealthy(candidate.source);
          if (!earlySettled && !waitForComplete) {
            earlySettled = true;
            resolveEarly(dlRes.cached);
          }
          const finalRes = await chunkFinish;
          if (finalRes.cached) {
            if (!earlySettled) {
              earlySettled = true;
              resolveEarly(finalRes.cached);
            }
            return finalRes.cached;
          }
          this.markSourceFailed(candidate.source);
          this.resolvedCache.delete(track.id);
          this.preResolvedUrls.delete(track.id);
          if (candidate.source) workingExclude.add(candidate.source);
          lastError = new Error(finalRes.reason || 'Ошибка дозагрузки трека');
          continue;
        }
        if (dlRes.tooLarge) {
          const proxied = toProxyStream(candidate);
          if (!earlySettled) {
            earlySettled = true;
            resolveEarly(proxied);
          }
          return proxied;
        }
        this.markSourceFailed(candidate.source);
        this.resolvedCache.delete(track.id);
        this.preResolvedUrls.delete(track.id);
        if (candidate.source) workingExclude.add(candidate.source);
        lastError = new Error(dlRes.reason || 'Ошибка загрузки трека');
      }
      const err = lastError || new Error('Не удалось загрузить рабочий аудиопоток для этого трека');
      if (!earlySettled) {
        earlySettled = true;
        rejectEarly(err);
      }
      throw err;
    })();

    // Prevent unhandled rejection when caller awaits only earlyPromise or vice versa
    finishPromise.catch(() => {});
    earlyPromise.catch(() => {});

    this.inFlightDownloads.set(dlKey, { earlyPromise, finishPromise });
    finishPromise.finally(() => {
      if (this.inFlightDownloads.get(dlKey)?.finishPromise === finishPromise) {
        this.inFlightDownloads.delete(dlKey);
      }
    }).catch(() => {});

    return waitForComplete ? finishPromise : earlyPromise;
  }

  async _resolveStreamRace(track, excludeSources, settings) {
    // 3. All-Parallel Race across Yandex Direct, Hitmo, Saavn, SoundCloud, Piped, Invidious
    const racers = [];
    const quality = settings.audioQuality || 'HIGH';

    const raceStartedAt = Date.now();
    const preferUncensored = settings.preferUncensored !== false;
    let scGate = Promise.resolve();
    let scSettled = false;
    if (!excludeSources.has('SOUNDCLOUD') && !this.isSourceCoolingDown('SOUNDCLOUD')) {
      const scRun = this.resolveSoundCloud(track.artist, track.title, track.durationMs, preferUncensored)
        .then(async res => {
          if (!res) return null;
          const ok = await this.verifyStreamPlayable(res, track.durationMs);
          if (!ok) {
            this.markSourceFailed('SOUNDCLOUD');
            return null;
          }
          return res;
        })
        .catch(() => null)
        .finally(() => { scSettled = true; });
      if (preferUncensored) {
        // Launch all sources in parallel immediately; only briefly prefer SoundCloud result at finish
        scGate = (winnerSource) => {
          if (scSettled || winnerSource === 'SOUNDCLOUD' || winnerSource === 'YTDLP') return Promise.resolve();
          const remainingBudget = Math.max(0, 850 - (Date.now() - raceStartedAt));
          if (remainingBudget <= 0) return Promise.resolve();
          return Promise.race([
            scRun.then(() => {}),
            new Promise(r => setTimeout(r, remainingBudget))
          ]);
        };
      }
      racers.push({
        key: 'SOUNDCLOUD',
        _preVerified: true,
        run: () => scRun
      });
    }

    const waitPreferUncensored = async (res, sourceKey) => {
      if (res && preferUncensored && typeof scGate === 'function') {
        await scGate(sourceKey);
      }
      return res;
    };

    if (!excludeSources.has('YANDEX_DIRECT') && this.store.getYandexToken() && !this.isSourceCoolingDown('YANDEX_DIRECT')) {
      const runYandex = async () => {
        if (track.yandexId) {
          return this.resolveYandexDirect(track.yandexId, quality, track.durationMs);
        }
        const cleanT = cleanTitle(track.title);
        const cleanA = cleanArtist(track.artist);
        const q = `${cleanA} ${cleanT}`.trim();
        if (!q) return null;
        const hits = await this.searchYandex(q, 5).catch(() => []);
        const best = hits
          .map(h => ({ h, score: scoreCandidate(h.title, h.artist, h.durationMs, track.title, cleanT, cleanA, track.durationMs, preferUncensored) }))
          .sort((a, b) => b.score - a.score)
          .find(r => r.score >= 52)?.h;
        if (!best?.yandexId) return null;
        return this.resolveYandexDirect(best.yandexId, quality, best.durationMs || track.durationMs);
      };
      racers.push({
        key: 'YANDEX_DIRECT',
        run: () => waitPreferUncensored(runYandex(), 'YANDEX_DIRECT')
      });
    }
    if (!excludeSources.has('HITMO') && !this.isSourceCoolingDown('HITMO')) {
      racers.push({
        key: 'HITMO',
        run: () => waitPreferUncensored(this.resolveHitmo(track.artist, track.title, track.durationMs, preferUncensored), 'HITMO')
      });
    }
    const nativeYtId = (track.source === 'YTDLP' || track.source === 'INNERTUBE' || track.source === 'PIPED' || String(track.id || '').startsWith('yt_'))
      ? track.youtubeVideoId
      : null;
    if (!excludeSources.has('INNERTUBE') && !this.isSourceCoolingDown('INNERTUBE')) {
      racers.push({
        key: 'INNERTUBE',
        run: async () => {
          const cleanT = cleanTitle(track.title);
          const cleanA = cleanArtist(track.artist);
          const vid = nativeYtId || await this.innerTube.findBestVideoId(track.artist, track.title, cleanA, cleanT, track.durationMs);
          if (!vid) return null;
          const res = await this.innerTube.resolvePlayerStream(vid, track.durationMs);
          return waitPreferUncensored(res, 'INNERTUBE');
        }
      });
    }
    if (!excludeSources.has('SAAVN') && !this.isSourceCoolingDown('SAAVN')) {
      racers.push({
        key: 'SAAVN',
        run: () => this.resolveSaavn(track.artist, track.title, track.durationMs)
      });
    }
    if (!excludeSources.has('PIPED') && track.youtubeVideoId && !this.isSourceCoolingDown('PIPED')) {
      racers.push({
        key: 'PIPED',
        run: () => this.resolvePipedVideo(track.youtubeVideoId)
      });
    }
    if (!excludeSources.has('INVIDIOUS') && !this.isSourceCoolingDown('INVIDIOUS')) {
      racers.push({
        key: 'INVIDIOUS',
        run: () => this.resolveInvidious(track.artist, track.title, track.youtubeVideoId)
      });
    }

    // If every source happened to be on cooldown, clear cooldowns and retry core non-excluded sources
    if (racers.length === 0) {
      this.sourceCooldownUntil.clear();
      this.sourceFailCounts.clear();
      if (!excludeSources.has('HITMO')) racers.push({ key: 'HITMO', run: () => this.resolveHitmo(track.artist, track.title, track.durationMs, preferUncensored) });
      if (!excludeSources.has('INNERTUBE')) {
        racers.push({
          key: 'INNERTUBE',
          run: async () => {
            const cleanT = cleanTitle(track.title);
            const cleanA = cleanArtist(track.artist);
            const vid = nativeYtId || await this.innerTube.findBestVideoId(track.artist, track.title, cleanA, cleanT, track.durationMs);
            if (!vid) return null;
            return this.innerTube.resolvePlayerStream(vid, track.durationMs);
          }
        });
      }
      if (!excludeSources.has('SAAVN')) racers.push({ key: 'SAAVN', run: () => this.resolveSaavn(track.artist, track.title, track.durationMs) });
      if (!excludeSources.has('SOUNDCLOUD')) racers.push({ key: 'SOUNDCLOUD', run: () => this.resolveSoundCloud(track.artist, track.title, track.durationMs, preferUncensored) });
      if (!excludeSources.has('INVIDIOUS')) racers.push({ key: 'INVIDIOUS', run: () => this.resolveInvidious(track.artist, track.title, track.youtubeVideoId) });
    }

    // Launch yt-dlp right away in parallel (no scGate blocking) so YouTube fallback isn't delayed when needed
    const ytAbort = new AbortController();
    if (!excludeSources.has('YTDLP')) {
      racers.push({
        key: 'YTDLP',
        run: () => this.resolveYtDlp(track.artist, track.title, track.durationMs, nativeYtId, ytAbort.signal).catch(() => null)
      });
    }

    let winner;
    try {
      winner = await raceFirstTruthyWithTimeout(
        racers.map(r =>
          r.run()
            .then(async res => {
              if (res && res.audioUrl) {
                if (!res.isHls && (String(res.mimeType || '').includes('mpegURL') || res.audioUrl.includes('.m3u8'))) {
                  return null;
                }
                if (!r._preVerified && (r.key === 'HITMO' || r.key === 'AUDIUS' || r.key === 'INNERTUBE' || r.key === 'PIPED' || r.key === 'INVIDIOUS' || r.key === 'YTDLP')) {
                  const ok = await this.verifyStreamPlayable(res, track.durationMs);
                  if (!ok) {
                    this.markSourceFailed(r.key);
                    return null;
                  }
                }
                this.markSourceHealthy(r.key);
                return res;
              }
              return null;
            })
            .catch(() => {
              this.markSourceFailed(r.key);
              return null;
            })
        ),
        28000
      );
    } finally {
      ytAbort.abort();
    }

    if (!winner) {
      console.warn(`[stream:resolve] No stream for "${track.artist} - ${track.title}" (exclude=${[...excludeSources].join(',') || 'none'})`);
      throw new Error('Не удалось найти рабочий аудиопоток для этого трека');
    }

    const entry = { ...winner, ts: Date.now() };
    this.resolvedCache.set(track.id, entry);
    return {
      ...entry,
      isLocal: false,
      proxyUrl: `qwsturs-media://proxy?id=${encodeURIComponent(track.id)}`
    };
  }

  async resolveUncensoredForTrack(track) {
    if (!track || !track.title) throw new Error('Трек не выбран');
    this.invalidateStream(track.id);
    const ytAbort = new AbortController();
    const scTask = this.resolveSoundCloud(track.artist, track.title, track.durationMs).catch(() => null);
    const ytTask = this.resolveYtDlp(track.artist, track.title, track.durationMs, null, ytAbort.signal).catch(() => null);
    const invTask = this.resolveInvidious(track.artist, track.title, null).catch(() => null);

    let winner;
    try {
      winner = await raceFirstTruthyWithTimeout([scTask, ytTask, invTask], 10500);
    } finally {
      ytAbort.abort();
    }
    if (!winner || !winner.audioUrl) {
      throw new Error('Не удалось найти версию без цензуры на SoundCloud / YouTube');
    }
    const entry = { ...winner, ts: Date.now() };
    this.resolvedCache.set(track.id, entry);
    const dlRes = await this._downloadCandidateToStreamCache(track, entry);
    if (dlRes.cached) return dlRes.cached;
    if (dlRes.tooLarge) {
      return {
        ...entry,
        isLocal: false,
        proxyUrl: `qwsturs-media://proxy?id=${encodeURIComponent(track.id)}`
      };
    }
    throw new Error(dlRes.reason || 'Не удалось скачать версию без цензуры');
  }

  async resolveVideoCanvas(track) {
    if (!track || !track.title) return null;
    const cleanT = cleanTitle(track.title);
    const cleanA = cleanArtist(track.artist);
    const settings = this.store.getSettings();
    let proxyUrl = null;
    const isDirect = (settings.proxyMode || 'direct') === 'direct';
    if (!isDirect) {
      if (settings.proxyMode === 'custom' && settings.proxyUrl) {
        proxyUrl = settings.proxyUrl.trim();
      } else if (settings.proxyMode === 'auto') {
        proxyUrl = await detectAutoProxyUrl();
      }
    } else if (settings.youtubeBypassEnabled !== false) {
      proxyUrl = await youtubeBypassProxy.ensureStarted().catch(() => null);
      if (!proxyUrl) proxyUrl = await detectAutoProxyUrl();
    } else {
      proxyUrl = await detectAutoProxyUrl();
    }

    const targets = [];
    if (track.youtubeVideoId) {
      targets.push(`https://www.youtube.com/watch?v=${track.youtubeVideoId}`);
    }
    if (cleanT) {
      targets.push(`ytsearch1:${[cleanA, cleanT].filter(Boolean).join(' ')} official video`);
    }

    for (const target of targets) {
      const url = await new Promise((resolve) => {
        const args = [
          '--no-playlist',
          '--no-warnings',
          '-f', 'best[height<=480][ext=mp4]/18/worst[ext=mp4]',
          '-g'
        ];
        if (proxyUrl) args.push('--proxy', proxyUrl);
        else args.push('--proxy', '');
        args.push(target);
        execFile('yt-dlp', args, { timeout: 9500 }, (err, stdout) => {
          if (err || !stdout) return resolve(null);
          const first = stdout.trim().split(/\r?\n/).find(l => l.startsWith('http'));
          resolve(first || null);
        });
      });
      if (url) return { videoUrl: url };
    }
    return null;
  }

  async loadArtistProfile(artistName) {
    const clean = cleanArtist(artistName) || String(artistName || '').trim();
    if (!clean) throw new Error('Не указан исполнитель');
    const localTracks = this.store.searchLocalTracks ? this.store.searchLocalTracks(clean) : [];
    const onlineChunks = await Promise.all([
      this.searchYandex(clean, 24).catch(() => []),
      this.searchHitmo(clean, 14).catch(() => []),
      this.searchSaavn(clean, 10).catch(() => []),
      this.searchSoundCloud(clean, 10).catch(() => [])
    ]);
    const targetNorm = clean.toLowerCase();
    const seen = new Set();
    const merged = [...localTracks, ...onlineChunks.flat()].filter(t => {
      if (!t?.title) return false;
      const key = `${String(t.artist || '').toLowerCase().trim()}|${String(t.title || '').toLowerCase().trim()}`;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    }).sort((a, b) => {
      const aMatch = String(a.artist || '').toLowerCase().includes(targetNorm) ? 1 : 0;
      const bMatch = String(b.artist || '').toLowerCase().includes(targetNorm) ? 1 : 0;
      return bMatch - aMatch;
    });

    if (!merged.length) throw new Error(`Треки исполнителя «${clean}» не найдены`);

    const albumMap = new Map();
    for (const t of merged) {
      const alb = String(t.album || '').trim();
      if (!alb || /^(single|youtube music|audius|soundcloud|hitmo)$/i.test(alb)) continue;
      if (!albumMap.has(alb)) albumMap.set(alb, { title: alb, artist: clean, coverUrl: t.coverUrl || null, tracks: [] });
      const entry = albumMap.get(alb);
      if (!entry.coverUrl && t.coverUrl) entry.coverUrl = t.coverUrl;
      entry.tracks.push(t);
    }
    const albums = Array.from(albumMap.values()).sort((a, b) => b.tracks.length - a.tracks.length).slice(0, 10);

    const relatedSet = new Set();
    for (const t of merged) {
      for (const part of String(t.artist || '').split(/,|&|feat\.?|ft\.?/i)) {
        const p = part.trim();
        if (p.length >= 2 && p.toLowerCase() !== targetNorm && !/неизвестный/i.test(p)) {
          relatedSet.add(p);
        }
      }
    }

    return {
      name: clean,
      avatarUrl: merged.find(t => !!t.coverUrl)?.coverUrl || null,
      topTracks: merged.slice(0, 30),
      albums,
      relatedArtists: Array.from(relatedSet).slice(0, 8)
    };
  }

  // ---------------------------------------------------------------------------
  // Official Yandex Music Rotor v2 Session ("Моя волна" 5.130.1 API)
  // ---------------------------------------------------------------------------
  async createRotorSession({ seeds = ['user:onyourwave'], mood = 'default', novelty = 'balanced', language = 'all' } = {}) {
    const token = this.store.getYandexToken();
    if (!token) return null;
    try {
      const diversityMap = { familiar: 'favorite', balanced: 'default', discovery: 'discover' };
      const moodMap = { energetic: 'active', calm: 'calm', sad: 'sad', work: 'focus', default: 'all' };
      const finalSeeds = [...new Set(seeds.filter(Boolean))];
      if (!finalSeeds.length) finalSeeds.push('user:onyourwave');
      if (diversityMap[novelty] && diversityMap[novelty] !== 'default') {
        finalSeeds.push(`diversity:${diversityMap[novelty]}`);
      }
      if (moodMap[mood] && moodMap[mood] !== 'all') {
        finalSeeds.push(`mood:${moodMap[mood]}`);
      }
      if (language === 'ru') finalSeeds.push('language:russian');
      else if (language === 'intl') finalSeeds.push('language:not-russian');

      const headers = {
        Authorization: `OAuth ${token}`,
        'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER,
        'Content-Type': 'application/json',
        'Accept-Language': 'ru'
      };

      const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/rotor/session/new`, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          seeds: finalSeeds,
          includeTracksInResponse: true,
          allowExplicit: true,
          includeWaveModel: true
        })
      }, 4500);

      let radioSessionId = null;
      let batchId = null;
      let tracks = [];

      if (resp.ok) {
        const json = await resp.json();
        const res = json?.result || {};
        radioSessionId = res.radioSessionId || null;
        batchId = res.batchId || null;
        tracks = (res.sequence || [])
          .map(item => parseYandexTrack(item?.track, !!item?.liked))
          .filter(Boolean);

        if (!tracks.length && radioSessionId) {
          const next = await this.fetchRotorSessionTracks({ radioSessionId, queueTrackIds: [] });
          if (next?.tracks?.length) {
            tracks = next.tracks;
            batchId = next.batchId || batchId;
          }
        }
      }

      // Fallback to classic station endpoint if Rotor v2 returned empty
      if (!tracks.length) {
        const stResp = await this.fetchWithTimeout(`${YANDEX_BASE}/rotor/station/user:onyourwave/tracks?settings2=true`, {
          headers: { Authorization: `OAuth ${token}`, 'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER, 'Accept-Language': 'ru' }
        }, 4200);
        if (stResp.ok) {
          const stJson = await stResp.json();
          const stRes = stJson?.result || {};
          batchId = stRes.batchId || batchId;
          tracks = (stRes.sequence || [])
            .map(item => parseYandexTrack(item?.track, !!item?.liked))
            .filter(Boolean);
        }
      }

      if (!tracks.length) {
        return { radioSessionId: null, batchId: null, tracks: [] };
      }
      return {
        radioSessionId,
        batchId,
        tracks: tracks.map(t => this.store.annotateTrackWithOfflineState(t))
      };
    } catch (_) {
      return null;
    }
  }

  async fetchSmartWaveTracks({ seedTracks = [], mood = 'default', novelty = 'balanced', language = 'all', limit = 36 } = {}) {
    const candidates = Array.isArray(seedTracks) ? seedTracks.filter(t => t && t.title) : [];
    if (!candidates.length) return [];

    // Pick diverse artists across seeds (language-matching first if ru/intl filter active)
    const cyrRe = /[а-яё]/i;
    let pool = candidates;
    if (language === 'ru') {
      const ruPool = candidates.filter(t => cyrRe.test(`${t.title} ${t.artist}`));
      if (ruPool.length >= 3) pool = ruPool;
    } else if (language === 'intl') {
      const intlPool = candidates.filter(t => !cyrRe.test(`${t.title} ${t.artist}`));
      if (intlPool.length >= 3) pool = intlPool;
    }

    const shuffled = [...pool].sort(() => Math.random() - 0.5);
    const chosenSeeds = [];
    const usedArtists = new Set();
    // Prefer seeds with known youtubeVideoId first, or resolve missing ones
    const ordered = [
      ...shuffled.filter(t => !!t.youtubeVideoId),
      ...shuffled.filter(t => !t.youtubeVideoId)
    ];
    for (const s of ordered) {
      const primary = cleanArtist(s.artist).toLowerCase();
      if (primary && usedArtists.has(primary)) continue;
      if (primary) usedArtists.add(primary);
      chosenSeeds.push(s);
      if (chosenSeeds.length >= 4) break;
    }
    if (!chosenSeeds.length) chosenSeeds.push(...shuffled.slice(0, 3));

    const videoIds = (
      await Promise.all(
        chosenSeeds.map(async (t) => {
          if (t.youtubeVideoId) return t.youtubeVideoId;
          const cleanT = cleanTitle(t.title);
          const cleanA = cleanArtist(t.artist);
          return this.innerTube.findBestVideoId(t.artist, t.title, cleanA, cleanT, t.durationMs).catch(() => null);
        })
      )
    ).filter(Boolean);

    const uniqueVids = [...new Set(videoIds)].slice(0, 4);
    if (!uniqueVids.length) return [];

    const lists = await Promise.all(
      uniqueVids.map(vid => this.innerTube.getRadioTracks(vid, 20).catch(() => []))
    );

    // Round-robin interleave across all seed radio lists so artists don't clump
    const interleaved = [];
    const seenIds = new Set();
    const maxLen = Math.max(0, ...lists.map(l => l.length));
    for (let i = 0; i < maxLen && interleaved.length < limit * 2; i++) {
      for (const list of lists) {
        const item = list[i];
        if (!item || !item.id || seenIds.has(item.id)) continue;
        seenIds.add(item.id);
        interleaved.push(this.store.annotateTrackWithOfflineState(item));
      }
    }
    return interleaved.slice(0, limit);
  }

  async fetchRotorSessionTracks({ radioSessionId, queueTrackIds = [] } = {}) {
    const token = this.store.getYandexToken();
    if (!token || !radioSessionId) return { radioSessionId, batchId: null, tracks: [] };
    try {
      const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/rotor/session/${encodeURIComponent(radioSessionId)}/tracks`, {
        method: 'POST',
        headers: {
          Authorization: `OAuth ${token}`,
          'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER,
          'Content-Type': 'application/json',
          'Accept-Language': 'ru'
        },
        body: JSON.stringify({
          queue: (queueTrackIds || []).map(id => String(id).replace(/^ym_/, '').split(':')[0]).filter(Boolean).slice(-12)
        })
      }, 4200);
      if (!resp.ok) return { radioSessionId, batchId: null, tracks: [] };
      const json = await resp.json();
      const res = json?.result || {};
      const tracks = (res.sequence || [])
        .map(item => parseYandexTrack(item?.track, !!item?.liked))
        .filter(Boolean)
        .map(t => this.store.annotateTrackWithOfflineState(t));
      return { radioSessionId, batchId: res.batchId || null, tracks };
    } catch (_) {
      return { radioSessionId, batchId: null, tracks: [] };
    }
  }

  async sendRotorFeedback({ radioSessionId, eventType, trackId, totalPlayedSeconds = 0, batchId = null } = {}) {
    const token = this.store.getYandexToken();
    if (!token || !radioSessionId || !eventType) return false;
    try {
      const cleanTid = trackId ? String(trackId).replace(/^ym_/, '').split(':')[0] : undefined;
      const event = {
        type: eventType,
        timestamp: new Date().toISOString()
      };
      if (cleanTid) event.trackId = cleanTid;
      if (eventType === 'skip' || eventType === 'trackFinished') {
        event.totalPlayedSeconds = Number(totalPlayedSeconds) || 0;
      }
      const resp = await this.fetchWithTimeout(`${YANDEX_BASE}/rotor/session/${encodeURIComponent(radioSessionId)}/feedback/`, {
        method: 'POST',
        headers: {
          Authorization: `OAuth ${token}`,
          'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({
          event,
          ...(batchId ? { batchId } : {}),
          from: 'qwsturs-music-desktop'
        })
      }, 3000);
      return resp.ok;
    } catch (_) {
      return false;
    }
  }
}

// -----------------------------------------------------------------------------
// Helpers
// -----------------------------------------------------------------------------
function parseYandexTrack(obj, isLiked) {
  if (!obj || !obj.id || !obj.title) return null;
  const rawId = String(obj.id);
  const version = obj.version ? String(obj.version).trim() : '';
  const fullTitle = version && !obj.title.toLowerCase().includes(version.toLowerCase())
    ? `${obj.title} (${version})`
    : obj.title;
  const artist = (obj.artists || []).map(a => a.name).filter(Boolean).join(', ') || 'Неизвестный исполнитель';
  const firstAlbum = (obj.albums || [])[0];
  const coverUri = obj.coverUri || firstAlbum?.coverUri || obj.ogImage || null;
  return {
    id: `ym_${rawId}`,
    yandexId: rawId,
    title: fullTitle,
    artist,
    album: firstAlbum?.title || '',
    durationMs: Number(obj.durationMs) || 0,
    coverUrl: formatYandexCover(coverUri),
    isLiked: !!isLiked,
    source: 'YANDEX'
  };
}

function formatYandexCover(uri) {
  if (!uri) return null;
  const norm = uri.startsWith('http') ? uri.replace(/^http:\/\//, 'https://') : `https://${uri.replace(/^\/+/, '')}`;
  return norm.replace('%%', '1000x1000');
}

function extractXmlTag(xml, tag) {
  const m = xml.match(new RegExp(`<${tag}>([^<]+)</${tag}>`));
  return m ? m[1].trim() : null;
}

function parseHitmoHtml(html, baseHost, limit) {
  const results = [];
  const seen = new Set();
  const re = /data-musmeta=(?:'([^']+)'|"([^"]+)")/gi;
  let m;
  while ((m = re.exec(html)) !== null && results.length < limit) {
    const raw = (m[1] || m[2] || '')
      .replace(/&quot;/g, '"')
      .replace(/&#039;/g, "'")
      .replace(/&amp;/g, '&')
      .trim();
    let obj;
    try { obj = JSON.parse(raw); } catch (_) { continue; }
    let u = (obj.url || '').trim();
    if (!u) continue;
    if (u.startsWith('//')) u = `https:${u}`;
    else if (u.startsWith('/')) u = `${baseHost}${u}`;
    else if (u.startsWith('http://')) u = u.replace(/^http:\/\//, 'https://');
    if (!u.startsWith('https://') || seen.has(u)) continue;
    // Skip Hitmo 30-second snippet URLs (/get/cuts/) so only full tracks resolve
    if (u.includes('/get/cuts/')) continue;
    seen.add(u);

    const title = decodeHtmlEntities(obj.title || '');
    if (!title) continue;
    const artist = decodeHtmlEntities(obj.artist || '') || 'Unknown';
    const id = String(obj.id || crypto.createHash('md5').update(u).digest('hex').slice(0, 10));
    let img = (obj.img || '').trim();
    if (img.startsWith('//')) img = `https:${img}`;
    else if (img.startsWith('/')) img = `${baseHost}${img}`;
    else if (!img.startsWith('https://')) img = null;

    let durationMs = (Number(obj.duration) || 0) * 1000;
    if (!durationMs) {
      const snippet = html.slice(m.index, Math.min(html.length, m.index + 1200));
      const dm = snippet.match(/track__fulltime[^>]*>\s*(\d{1,2}:\d{2})\s*</i);
      if (dm) {
        const [min, sec] = dm[1].split(':').map(Number);
        durationMs = (min * 60 + sec) * 1000;
      }
    }
    results.push({ id, title, artist, mp3Url: u, coverUrl: img, durationMs });
  }
  return results;
}

function cleanTitle(str) {
  return (str || '')
    .replace(/\((?:official|audio|video|lyric|lyrics|hd|hq|remaster[^)]*|feat\.?[^)]*|ft\.?[^)]*)\)/gi, '')
    .replace(/\[[^\]]*\]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanArtist(str) {
  return (str || '').split(/,|&|feat\.?|ft\.?/i)[0].trim();
}

function transliterateRu(str) {
  const map = {
    а:'a', б:'b', в:'v', г:'g', д:'d', е:'e', ё:'yo', ж:'zh', з:'z', и:'i', й:'y',
    к:'k', л:'l', м:'m', н:'n', о:'o', п:'p', р:'r', с:'s', т:'t', у:'u', ф:'f',
    х:'kh', ц:'ts', ч:'ch', ш:'sh', щ:'shch', ъ:'', ы:'y', ь:'', э:'e', ю:'yu', я:'ya'
  };
  return (str || '').toLowerCase().split('').map(c => map[c] ?? c).join('');
}

function scoreCandidate(candTitle, candArtist, candDurMs, rawTargetTitle, cleanT, cleanA, targetDurMs, preferUncensored = true) {
  const norm = (s) => (s || '').toLowerCase().replace(/[ё]/g, 'е');
  const normFlex = (s) => norm(s).replace(/[э]/g, 'е').replace(/([а-яa-z])а([а-яa-z]*)$/g, '$1$2');
  const cT = norm(candTitle);
  const cA = norm(candArtist);
  const tT = norm(cleanT || rawTargetTitle);
  const tA = norm(cleanA);
  let score = 0;

  if (cT === tT) score += 50;
  else if (cT.includes(tT) || tT.includes(cT)) score += 32;

  const isKnownArtist = tA && !/неизвестный\s+исполнитель|unknown/i.test(tA);
  if (isKnownArtist) {
    const stripPunct = (s) => norm(s).replace(/[^\p{L}\p{N}\s]+/gu, ' ').replace(/\s+/g, ' ').trim();
    const sTA = stripPunct(tA);
    const sCA = stripPunct(cA);
    const sCT = stripPunct(cT);
    const trTA = transliterateRu(sTA);
    const trCA = transliterateRu(`${sCA} ${sCT}`);
    const artistTokens = trTA.split(/\s+/).filter(x => x.length >= 2);
    const artistMatched =
      (sTA && (sCA.includes(sTA) || sTA.includes(sCA) || sCT.includes(sTA))) ||
      (trTA && trCA.includes(trTA)) ||
      (artistTokens.length > 0 && artistTokens.some(tok => trCA.includes(tok)));
    if (artistMatched) score += 30;
    else return 0;
  }

  const titleTokens = tT.split(/[\s\-_,./()[\]&+]+/).filter(x => x.length >= 2);
  if (titleTokens.length) {
    const cTFlex = normFlex(candTitle);
    const matched = titleTokens.filter(tok => {
      if (cT.includes(tok) || cTFlex.includes(normFlex(tok))) return true;
      if (tok.length >= 6) {
        const prefix = tok.slice(0, Math.max(5, tok.length - 3));
        if (cT.includes(prefix)) return true;
      }
      return false;
    }).length;
    score += Math.round((matched * 35) / titleTokens.length);
    if (matched === 0) score -= 45;
  }

  if (targetDurMs > 15_000 && candDurMs > 15_000) {
    const diffSec = Math.abs(targetDurMs - candDurMs) / 1000;
    if (diffSec <= 6) score += 20;
    else if (diffSec > 45) score -= 25;
  }
  const rawT = norm(rawTargetTitle);
  const altMixRe = /\b(?:remix|rework|slowed|reverb|sped\s*up|nightcore|cover|mashup|blend|instrumental|minus|karaoke|8d|bootleg)\b|ремикс|замедл|минус|караоке/i;
  if (altMixRe.test(cT) && !altMixRe.test(rawT)) {
    score -= 45;
  }
  if (preferUncensored !== false) {
    if (/\b(?:clean|censored|radio\s*edit)\b|без\s+мата|цензур/i.test(cT)) score -= 40;
    if (/\b(?:explicit|uncensored)\b|без\s+цензуры|оригинал/i.test(cT)) score += 18;
  } else {
    if (/\b(?:clean|censored|radio\s*edit)\b|без\s+мата|цензур/i.test(cT)) score += 12;
  }
  return score;
}

function decodeHtmlEntities(input) {
  return String(input || '')
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .replace(/&#039;|&#39;|&#x27;|&apos;/g, "'")
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .trim();
}

function guessMimeFromPath(filePath) {
  const lower = (filePath || '').toLowerCase();
  if (lower.endsWith('.flac')) return 'audio/flac';
  if (lower.endsWith('.ogg') || lower.endsWith('.opus')) return 'audio/ogg';
  if (lower.endsWith('.wav')) return 'audio/wav';
  if (lower.endsWith('.m4a') || lower.endsWith('.mp4') || lower.endsWith('.aac')) return 'audio/mp4';
  if (lower.endsWith('.webm')) return 'audio/webm';
  return 'audio/mpeg';
}

function raceFirstNonEmpty(items, fn) {
  return new Promise(resolve => {
    let pending = items.length;
    if (!pending) return resolve([]);
    let done = false;
    for (const item of items) {
      Promise.resolve(fn(item))
        .then(res => {
          if (!done && Array.isArray(res) && res.length > 0) {
            done = true;
            resolve(res);
          } else {
            pending--;
            if (!done && pending === 0) resolve([]);
          }
        })
        .catch(() => {
          pending--;
          if (!done && pending === 0) resolve([]);
        });
    }
  });
}

function raceFirstTruthy(items, fn) {
  return new Promise(resolve => {
    let pending = items.length;
    if (!pending) return resolve(null);
    let done = false;
    for (const item of items) {
      Promise.resolve(fn(item))
        .then(res => {
          if (!done && res) {
            done = true;
            resolve(res);
          } else {
            pending--;
            if (!done && pending === 0) resolve(null);
          }
        })
        .catch(() => {
          pending--;
          if (!done && pending === 0) resolve(null);
        });
    }
  });
}

function raceFirstTruthyWithTimeout(promises, timeoutMs) {
  return new Promise(resolve => {
    let pending = promises.length;
    if (!pending) return resolve(null);
    let done = false;
    const timer = setTimeout(() => {
      if (!done) {
        done = true;
        resolve(null);
      }
    }, timeoutMs);

    for (const p of promises) {
      p.then(res => {
        if (!done && res) {
          done = true;
          clearTimeout(timer);
          resolve(res);
        } else {
          pending--;
          if (!done && pending === 0) {
            done = true;
            clearTimeout(timer);
            resolve(null);
          }
        }
      }).catch(() => {
        pending--;
        if (!done && pending === 0) {
          done = true;
          clearTimeout(timer);
          resolve(null);
        }
      });
    }
  });
}

module.exports = { StreamingEngine, guessMimeFromPath, parseYandexTrack, formatYandexCover, WEB_UA };

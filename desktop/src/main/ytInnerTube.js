'use strict';

const WEB_UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';

const INNERTUBE_PROFILES = [
  {
    name: 'ANDROID_VR',
    version: '1.61.48',
    clientId: '28',
    ua: 'com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip',
    clientFields: {
      deviceMake: 'Oculus',
      deviceModel: 'Quest 3',
      osName: 'Android',
      osVersion: '12L'
    }
  },
  {
    name: 'IOS',
    version: '20.10.4',
    clientId: '5',
    ua: 'com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)',
    clientFields: {
      deviceMake: 'Apple',
      deviceModel: 'iPhone16,2',
      osName: 'iPhone',
      osVersion: '18.3.2.22D82'
    }
  },
  {
    name: 'ANDROID',
    version: '20.10.38',
    clientId: '3',
    ua: 'com.google.android.youtube/20.10.38 (Linux; U; Android 14; ru_RU) gzip',
    clientFields: {
      deviceMake: 'Google',
      deviceModel: 'Pixel 8',
      osName: 'Android',
      osVersion: '14'
    }
  }
];

function extractRunsText(node) {
  if (!node) return '';
  if (typeof node.simpleText === 'string') return node.simpleText.trim();
  if (Array.isArray(node.runs)) {
    return node.runs.map(r => r?.text || '').join('').trim();
  }
  return '';
}

function parseDurationTextMs(text) {
  const m = String(text || '').trim().match(/^(?:(\d+):)?(\d{1,2}):(\d{2})$/);
  if (!m) return 0;
  const h = Number(m[1] || 0);
  const min = Number(m[2] || 0);
  const sec = Number(m[3] || 0);
  return ((h * 3600) + (min * 60) + sec) * 1000;
}

function collectMusicItems(node, out, limit) {
  if (!node || out.length >= limit) return;
  if (Array.isArray(node)) {
    for (const item of node) {
      if (out.length >= limit) break;
      collectMusicItems(item, out, limit);
    }
    return;
  }
  if (typeof node !== 'object') return;
  if (node.musicResponsiveListItemRenderer) {
    const r = node.musicResponsiveListItemRenderer;
    const vid = r?.playlistItemData?.videoId
      || r?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint?.videoId;
    const cols = r?.flexColumns || [];
    const title = extractRunsText(cols[0]?.musicResponsiveListItemFlexColumnRenderer?.text);
    if (vid && title) {
      const subRuns = cols[1]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
      const parts = subRuns.map(x => String(x?.text || '').trim()).filter(t => t && t !== '•' && t !== '·' && !/^(?:Трек|Song|Видео|Video)$/i.test(t));
      const durPart = [...parts].reverse().find(p => /^(?:\d+:)?\d{1,2}:\d{2}$/.test(p));
      const artist = parts.filter(p => p !== durPart)[0] || '';
      out.push({
        videoId: vid,
        title,
        artist,
        durationMs: parseDurationTextMs(durPart)
      });
    }
    if (out.length >= limit) return;
  }
  for (const val of Object.values(node)) {
    if (out.length >= limit) break;
    if (val && typeof val === 'object') collectMusicItems(val, out, limit);
  }
}

function collectVideoItems(node, out, limit) {
  if (!node || out.length >= limit) return;
  if (Array.isArray(node)) {
    for (const item of node) {
      if (out.length >= limit) break;
      collectVideoItems(item, out, limit);
    }
    return;
  }
  if (typeof node !== 'object') return;
  if (node.videoRenderer) {
    const vr = node.videoRenderer;
    const vid = vr?.videoId;
    const title = extractRunsText(vr?.title);
    if (vid && title) {
      const artist = extractRunsText(vr?.ownerText) || extractRunsText(vr?.longBylineText) || '';
      const durText = extractRunsText(vr?.lengthText);
      out.push({
        videoId: vid,
        title,
        artist,
        durationMs: parseDurationTextMs(durText)
      });
    }
    if (out.length >= limit) return;
  }
  for (const val of Object.values(node)) {
    if (out.length >= limit) break;
    if (val && typeof val === 'object') collectVideoItems(val, out, limit);
  }
}

class YtInnerTubeClient {
  constructor(fetchWithTimeoutFn, scoreCandidateFn) {
    this.fetchWithTimeout = fetchWithTimeoutFn;
    this.scoreCandidate = scoreCandidateFn;
    this.verifiedIdCache = new Map(); // normKey -> { videoId, ts }
    this.inFlightVideoSearch = new Map();
  }

  getCachedVideoId(key) {
    const hit = this.verifiedIdCache.get(key);
    if (hit && Date.now() - hit.ts < 6 * 3600_000) return hit.videoId;
    return null;
  }

  setCachedVideoId(key, videoId) {
    if (!key || !videoId) return;
    if (this.verifiedIdCache.size > 400) {
      const first = this.verifiedIdCache.keys().next().value;
      this.verifiedIdCache.delete(first);
    }
    this.verifiedIdCache.set(key, { videoId, ts: Date.now() });
  }

  async searchMusicTracks(query, limit = 15) {
    const cleanQ = String(query || '').trim();
    if (!cleanQ) return [];
    const musicTask = (async () => {
      try {
        const resp = await this.fetchWithTimeout('https://music.youtube.com/youtubei/v1/search?prettyPrint=false', {
          method: 'POST',
          headers: {
            'User-Agent': WEB_UA,
            Origin: 'https://music.youtube.com',
            Referer: 'https://music.youtube.com/',
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({
            query: cleanQ,
            params: 'EgWKAQIIAWoMEAMQBBAJEAoQBRAV',
            context: { client: { clientName: 'WEB_REMIX', clientVersion: '1.20250310.01.00', hl: 'ru', gl: 'RU' } }
          })
        }, 1850);
        if (!resp.ok) return [];
        const j = await resp.json();
        const raw = [];
        collectMusicItems(j, raw, limit);
        return raw.map(it => ({
          id: `yt_${it.videoId}`,
          youtubeVideoId: it.videoId,
          title: it.title,
          artist: it.artist || 'YouTube Music',
          album: 'YouTube Music',
          durationMs: it.durationMs || 0,
          coverUrl: `https://i.ytimg.com/vi/${it.videoId}/hqdefault.jpg`,
          source: 'INNERTUBE'
        }));
      } catch (_) {
        return [];
      }
    })();

    const webTask = (async () => {
      try {
        const resp = await this.fetchWithTimeout('https://www.youtube.com/youtubei/v1/search?prettyPrint=false', {
          method: 'POST',
          headers: { 'User-Agent': WEB_UA, 'Content-Type': 'application/json' },
          body: JSON.stringify({
            query: cleanQ,
            context: { client: { clientName: 'WEB', clientVersion: '2.20250310.01.00', hl: 'ru', gl: 'RU' } }
          })
        }, 1850);
        if (!resp.ok) return [];
        const j = await resp.json();
        const raw = [];
        collectVideoItems(j, raw, limit);
        return raw.map(it => ({
          id: `yt_${it.videoId}`,
          youtubeVideoId: it.videoId,
          title: it.title,
          artist: it.artist || 'YouTube',
          album: 'YouTube',
          durationMs: it.durationMs || 0,
          coverUrl: `https://i.ytimg.com/vi/${it.videoId}/hqdefault.jpg`,
          source: 'INNERTUBE'
        }));
      } catch (_) {
        return [];
      }
    })();

    const mRes = await musicTask;
    if (mRes.length > 0) return mRes;
    return await webTask;
  }

  async findBestVideoId(artist, title, cleanA, cleanT, durationMs) {
    const queryArtist = String(artist || cleanA || '')
      .replace(/[,&]+/g, ' ')
      .replace(/\b(?:feat\.?|ft\.?)\b/gi, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    const effArtist = queryArtist || cleanA;
    const cacheKey = `${effArtist.toLowerCase()}|${cleanT.toLowerCase()}|${Math.round((Number(durationMs) || 0) / 5000)}`;
    const cached = this.getCachedVideoId(cacheKey);
    if (cached) return cached;
    if (this.inFlightVideoSearch.has(cacheKey)) {
      return this.inFlightVideoSearch.get(cacheKey);
    }

    const query = [effArtist, cleanT].filter(Boolean).join(' ').trim();
    if (!query) return null;

    const searchWork = (async () => {
      const musicSearch = this.fetchWithTimeout('https://music.youtube.com/youtubei/v1/search?prettyPrint=false', {
        method: 'POST',
        headers: {
          'User-Agent': WEB_UA,
          Origin: 'https://music.youtube.com',
          Referer: 'https://music.youtube.com/',
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({
          query,
          params: 'EgWKAQIIAWoMEAMQBBAJEAoQBRAV',
          context: { client: { clientName: 'WEB_REMIX', clientVersion: '1.20250310.01.00', hl: 'ru', gl: 'RU' } }
        })
      }, 2400)
        .then(r => (r.ok ? r.json() : null))
        .then(j => {
          const list = [];
          if (j) collectMusicItems(j, list, 8);
          return list;
        })
        .catch(() => []);

      const webSearch = this.fetchWithTimeout('https://www.youtube.com/youtubei/v1/search?prettyPrint=false', {
        method: 'POST',
        headers: { 'User-Agent': WEB_UA, 'Content-Type': 'application/json' },
        body: JSON.stringify({
          query,
          context: { client: { clientName: 'WEB', clientVersion: '2.20250310.01.00', hl: 'ru', gl: 'RU' } }
        })
      }, 2400)
        .then(r => (r.ok ? r.json() : null))
        .then(j => {
          const list = [];
          if (j) collectVideoItems(j, list, 8);
          return list;
        })
        .catch(() => []);

      const [mHits, wHits] = await Promise.all([musicSearch, webSearch]);
      const all = [...mHits, ...wHits];
      let bestVid = null;
      let bestScore = 0;
      for (const c of all) {
        if (c.durationMs > 0 && c.durationMs < 45_000 && (!durationMs || durationMs >= 55_000)) continue;
        const sc = this.scoreCandidate(c.title, c.artist, c.durationMs, title, cleanT, effArtist, durationMs);
        if (sc > bestScore) {
          bestScore = sc;
          bestVid = c.videoId;
        }
      }
      if (bestScore >= 40 && bestVid) {
        this.setCachedVideoId(cacheKey, bestVid);
        return bestVid;
      }
      return null;
    })();

    this.inFlightVideoSearch.set(cacheKey, searchWork);
    try {
      return await searchWork;
    } finally {
      this.inFlightVideoSearch.delete(cacheKey);
    }
  }

  async resolvePlayerStream(videoId, durationMs = 0) {
    if (!videoId) return null;
    const fetchProfile = async (p) => {
      try {
        const resp = await this.fetchWithTimeout('https://www.youtube.com/youtubei/v1/player?prettyPrint=false', {
          method: 'POST',
          headers: {
            'User-Agent': p.ua,
            'X-YouTube-Client-Name': p.clientId,
            'X-YouTube-Client-Version': p.version,
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({
            videoId,
            contentCheckOk: true,
            racyCheckOk: true,
            context: { client: { clientName: p.name, clientVersion: p.version, hl: 'ru', gl: 'RU', ...p.clientFields } }
          })
        }, 2400);
        if (!resp.ok) return null;
        const json = await resp.json();
        if (json?.playabilityStatus?.status !== 'OK') return null;
        const durSec = Number(json?.videoDetails?.lengthSeconds || 0);
        if (durSec > 0 && durSec < 45 && (!durationMs || durationMs >= 55_000)) return null;
        const formats = json?.streamingData?.adaptiveFormats || [];
        const candidates = formats
          .filter(f => f?.url && String(f.mimeType || '').startsWith('audio/') && !String(f.url).includes('.m3u8'))
          .sort((a, b) => {
            const aM4a = String(a.mimeType || '').includes('mp4a') ? 1 : 0;
            const bM4a = String(b.mimeType || '').includes('mp4a') ? 1 : 0;
            if (aM4a !== bM4a) return bM4a - aM4a;
            return (Number(b.bitrate) || 0) - (Number(a.bitrate) || 0);
          });
        const best = candidates[0];
        if (!best?.url) return null;
        return {
          audioUrl: best.url,
          source: 'INNERTUBE',
          sourceLabel: 'YouTube Music',
          mimeType: String(best.mimeType || 'audio/mp4').split(';')[0],
          headers: { 'User-Agent': p.ua },
          youtubeVideoId: videoId
        };
      } catch (_) {
        return null;
      }
    };

    // Prioritize ANDROID_VR (no PoToken required) before fallback mobile profiles
    const vrRes = await fetchProfile(INNERTUBE_PROFILES[0]);
    if (vrRes?.audioUrl) return vrRes;

    const tasks = INNERTUBE_PROFILES.slice(1).map(fetchProfile);
    if (!tasks.length) return null;

    return new Promise((resolve) => {
      let rem = tasks.length;
      let settled = false;
      for (const pr of tasks) {
        pr.then((res) => {
          rem--;
          if (settled) return;
          if (res?.audioUrl) {
            settled = true;
            resolve(res);
          } else if (rem === 0) {
            resolve(null);
          }
        }).catch(() => {
          rem--;
          if (!settled && rem === 0) resolve(null);
        });
      }
    });
  }

  async getRadioTracks(videoId, limit = 24) {
    if (!videoId) return [];
    try {
      const resp = await this.fetchWithTimeout('https://music.youtube.com/youtubei/v1/next?prettyPrint=false', {
        method: 'POST',
        headers: {
          'User-Agent': WEB_UA,
          Origin: 'https://music.youtube.com',
          Referer: 'https://music.youtube.com/',
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({
          videoId,
          playlistId: `RDAMVM${videoId}`,
          isAudioOnly: true,
          context: { client: { clientName: 'WEB_REMIX', clientVersion: '1.20250310.01.00', hl: 'ru', gl: 'RU' } }
        })
      }, 3200);
      if (!resp.ok) return [];
      const json = await resp.json();
      const out = [];
      const seen = new Set();
      const walk = (node) => {
        if (!node || typeof node !== 'object' || out.length >= limit) return;
        if (node.playlistPanelVideoRenderer) {
          const p = node.playlistPanelVideoRenderer;
          const vid = p.videoId;
          const title = extractRunsText(p.title);
          if (vid && title && !seen.has(vid)) {
            seen.add(vid);
            const runs = p.longBylineText?.runs || p.shortBylineText?.runs || [];
            const parts = runs.map(r => String(r?.text || '').trim()).filter(t => t && t !== '•' && t !== '·');
            const durFromRun = [...parts].reverse().find(x => /^(?:\d+:)?\d{1,2}:\d{2}$/.test(x));
            const lengthText = extractRunsText(p.lengthText) || durFromRun || '';
            const artist = parts.filter(x => x !== durFromRun && !/^\d{4}$/.test(x) && !/^(?:views|просмотр)/i.test(x))[0] || 'YouTube Music';
            out.push({
              id: `yt_${vid}`,
              youtubeVideoId: vid,
              title,
              artist,
              album: 'Моя волна',
              durationMs: parseDurationTextMs(lengthText),
              coverUrl: `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`,
              source: 'INNERTUBE'
            });
          }
          return;
        }
        if (Array.isArray(node)) {
          for (const item of node) {
            if (out.length >= limit) break;
            walk(item);
          }
        } else {
          for (const val of Object.values(node)) {
            if (out.length >= limit) break;
            if (val && typeof val === 'object') walk(val);
          }
        }
      };
      walk(json);
      return out;
    } catch (_) {
      return [];
    }
  }
}

module.exports = { YtInnerTubeClient };

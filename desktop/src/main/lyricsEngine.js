'use strict';

const crypto = require('crypto');
const { execFile } = require('child_process');
const { appFetch } = require('./netClient');

const LRCLIB_BASE = 'https://lrclib.net';
const LRCLIB_UA = 'qwsturs-music-linux/1.0 (https://qwsturs.music)';
const WEB_UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';
const YANDEX_LYRICS_HMAC_KEY = 'p93jhgh689SBReK6ghtw62';

const CYRILLIC_MAP = {
  а:'a', б:'b', в:'v', г:'g', д:'d', е:'e', ё:'yo', ж:'zh', з:'z', и:'i', й:'y',
  к:'k', л:'l', м:'m', н:'n', о:'o', п:'p', р:'r', с:'s', т:'t', у:'u', ф:'f',
  х:'kh', ц:'ts', ч:'ch', ш:'sh', щ:'shch', ъ:'', ы:'y', ь:'', э:'e', ю:'yu', я:'ya'
};

class LyricsEngine {
  constructor(store) {
    this.store = store;
  }

  async fetchWithTimeout(url, options = {}, timeoutMs = 4000) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      return await appFetch(url, {
        ...options,
        signal: controller.signal,
        headers: { 'User-Agent': WEB_UA, ...(options.headers || {}) }
      });
    } finally {
      clearTimeout(timer);
    }
  }

  async getLyricsForTrack(track, forceRefresh = false) {
    if (!track || !track.id) return null;
    if (!forceRefresh) {
      const cached = this.store.getLyrics(track.id);
      if (cached && !isStaleOrInvalidLyricsCache(cached) && (cached.syncedLines?.length || cached.plainLyrics || cached.isInstrumental)) {
        return cached;
      }
    }
    const existingCached = this.store.getLyrics(track.id);

    const cleanTitle = cleanLyricsTitle(track.title);
    const cleanArtist = cleanLyricsArtist(track.artist);
    const durationSec = Math.round((track.durationMs || 0) / 1000);
    if (!cleanTitle) return null;

    const yandexToken = this.store.getYandexToken();
    const providers = [
      () => this.fetchLrclibFastRace(cleanArtist, cleanTitle, track.album || '', durationSec),
      () => this.fetchNetEaseLyrics(cleanArtist, cleanTitle, durationSec),
      () => this.fetchKugouLyrics(cleanArtist, cleanTitle, durationSec),
      () => this.fetchGeniusLyrics(cleanArtist, cleanTitle),
      () => this.fetchLyricsOvh(cleanArtist, cleanTitle)
    ];

    if (yandexToken && track.yandexId) {
      providers.unshift(
        () => this.fetchYandexSyncedV2(yandexToken, track.yandexId),
        () => this.fetchYandexSupplement(yandexToken, track.yandexId)
      );
    } else if (yandexToken && cleanTitle) {
      providers.unshift(async () => {
        try {
          const sr = await this.fetchWithTimeout(
            `https://api.music.yandex.net/search?text=${encodeURIComponent(`${cleanArtist} ${cleanTitle}`.trim())}&type=track&page=0`,
            {
              headers: {
                Authorization: `OAuth ${yandexToken}`,
                'Accept-Language': 'ru',
                'X-Yandex-Music-Client': 'YandexMusicAndroid/24023621'
              }
            },
            2200
          );
          if (!sr.ok) return null;
          const sj = await sr.json();
          const cands = (sj?.result?.tracks?.results || []).slice(0, 6);
          let bestCand = null;
          let bestCandScore = 0;
          for (const cand of cands) {
            if (!cand?.id) continue;
            const cArtist = (cand.artists || []).map(a => a.name).join(', ');
            let sc = computeLyricsMatchScore(cArtist, cand.title || '', cleanArtist, cleanTitle);
            if (sc < 40) continue;
            const cSec = Math.round((Number(cand.durationMs) || 0) / 1000);
            if (durationSec > 0 && cSec > 0) {
              const diff = Math.abs(cSec - durationSec);
              if (diff <= 6) sc += 25;
              else if (diff > 20) sc -= 30;
            }
            if (sc > bestCandScore) {
              bestCandScore = sc;
              bestCand = cand;
            }
          }
          if (!bestCand?.id || bestCandScore < 40) return null;
          return (await this.fetchYandexSyncedV2(yandexToken, bestCand.id)) || (await this.fetchYandexSupplement(yandexToken, bestCand.id));
        } catch (_) {
          return null;
        }
      });
    }

    const winner = await raceBestLyrics(providers, 8600, 4200);
    if (!winner) return existingCached && !isStaleOrInvalidLyricsCache(existingCached) ? existingCached : null;

    let syncedLines = winner.syncedLyrics ? parseLrc(winner.syncedLyrics) : [];
    let source = winner.source || 'LRCLIB';
    if (!syncedLines.length && existingCached?.syncedLines?.length) {
      syncedLines = existingCached.syncedLines;
      source = existingCached.source || source;
    }
    const plainLyrics = (winner.plainLyrics || '').trim() || (syncedLines.length ? syncedLines.map(l => l.text).join('\n') : null);
    if (!syncedLines.length && !plainLyrics && !winner.instrumental) return null;

    const payload = {
      trackId: track.id,
      syncedLines,
      plainLyrics,
      isInstrumental: !!winner.instrumental,
      source,
      cleanV2: true
    };
    this.store.saveLyrics(track.id, payload);
    return payload;
  }

  async searchByLyricsSnippet(snippet) {
    const clean = String(snippet || '').trim();
    if (clean.length < 3) return [];
    const results = [];
    const seen = new Set();

    const pushHit = (hit) => {
      if (!hit || !hit.title || !hit.artist) return;
      const key = `${hit.artist.toLowerCase().trim()}|${hit.title.toLowerCase().trim()}`;
      if (seen.has(key)) return;
      seen.add(key);
      results.push(hit);
    };

    const geniusTask = (async () => {
      try {
        const resp = await this.fetchWithTimeout(
          `https://genius.com/api/search/multi?q=${encodeURIComponent(clean)}`,
          {},
          3600
        );
        if (!resp.ok) return;
        const json = await resp.json();
        const sections = json?.response?.sections || [];
        for (const sec of sections) {
          if (sec.type !== 'lyric' && sec.type !== 'song' && sec.type !== 'top_hit') continue;
          for (const item of (sec.hits || []).slice(0, 6)) {
            const res = item?.result;
            if (!res?.title) continue;
            const artist = res?.primary_artist?.name || res?.artist_names || '';
            if (!artist) continue;
            const hl = item?.highlights?.[0]?.value || clean;
            pushHit({
              title: res.title,
              artist,
              album: res.album?.name || 'Genius',
              durationMs: 0,
              coverUrl: res.song_art_image_thumbnail_url || res.header_image_thumbnail_url || null,
              matchedLine: hl,
              source: 'Genius'
            });
          }
        }
      } catch (_) {}
    })();

    const lrclibTask = (async () => {
      try {
        const url = new URL(`${LRCLIB_BASE}/api/search`);
        url.searchParams.set('q', clean);
        const resp = await this.fetchWithTimeout(url.toString(), { headers: { 'User-Agent': LRCLIB_UA } }, 3600);
        if (!resp.ok) return;
        const arr = await resp.json();
        if (!Array.isArray(arr)) return;
        const normNeedle = clean.toLowerCase();
        for (const item of arr.slice(0, 8)) {
          if (!item?.trackName || !item?.artistName) continue;
          const body = String(item.plainLyrics || item.syncedLyrics || '');
          const matchedLine = body.split(/\r?\n/).find(ln => ln.toLowerCase().includes(normNeedle))?.replace(/\[[^\]]+\]/g, '').trim() || clean;
          pushHit({
            title: item.trackName,
            artist: item.artistName,
            album: item.albumName || 'LRCLIB',
            durationMs: Math.round((Number(item.duration) || 0) * 1000),
            coverUrl: null,
            matchedLine,
            source: 'LRCLIB'
          });
        }
      } catch (_) {}
    })();

    const deezerTask = (async () => {
      try {
        const resp = await this.fetchWithTimeout(
          `https://api.deezer.com/search?q=${encodeURIComponent(clean)}&limit=8`,
          {},
          3500
        );
        if (!resp.ok) return;
        const json = await resp.json();
        for (const item of (json?.data || []).slice(0, 6)) {
          if (!item?.title || !item?.artist?.name) continue;
          pushHit({
            title: item.title,
            artist: item.artist.name,
            album: item.album?.title || 'Deezer',
            durationMs: Math.round((Number(item.duration) || 0) * 1000),
            coverUrl: item.album?.cover_xl || item.album?.cover_big || item.album?.cover_medium || null,
            matchedLine: clean,
            source: 'Deezer'
          });
        }
      } catch (_) {}
    })();

    const neteaseTask = (async () => {
      try {
        const resp = await this.fetchWithTimeout(
          `https://music.163.com/api/search/get?s=${encodeURIComponent(clean)}&type=1006&limit=6&offset=0`,
          { headers: { Referer: 'https://music.163.com/' } },
          3500
        );
        if (!resp.ok) return;
        const json = await resp.json();
        for (const s of (json?.result?.songs || []).slice(0, 5)) {
          const artist = (s.artists || []).map(a => a.name).filter(Boolean).join(', ');
          if (!s?.name || !artist) continue;
          const lyricSnippet = Array.isArray(s.lyrics?.txt)
            ? s.lyrics.txt.find(ln => ln.toLowerCase().includes(clean.toLowerCase())) || clean
            : clean;
          pushHit({
            title: s.name,
            artist,
            album: s.album?.name || 'NetEase',
            durationMs: Number(s.duration) || 0,
            coverUrl: s.album?.picUrl || null,
            matchedLine: lyricSnippet,
            source: 'NetEase'
          });
        }
      } catch (_) {}
    })();

    const youtubeTask = new Promise((resolve) => {
      execFile(
        'yt-dlp',
        ['-4', '--flat-playlist', '--no-warnings', '--print', 'id', '--print', 'channel', '--print', 'title', `ytsearch5:${clean}`],
        {
          timeout: 5000,
          env: {
            ...process.env,
            PATH: `${process.env.PATH || '/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin'}${process.platform === 'darwin' ? ':/opt/homebrew/bin:/usr/local/bin' : ''}`
          }
        },
        (err, stdout) => {
          if (!err && stdout) {
            const lines = stdout.split(/\r?\n/).map(s => s.trim()).filter((_, i, a) => i < a.length - 1 || a[i] !== '');
            for (let i = 0; i + 2 < lines.length; i += 3) {
              const vid = lines[i];
              const ch = lines[i + 1] || 'YouTube';
              const rawT = lines[i + 2] || '';
              if (!vid || !rawT) continue;
              const cleaned = rawT.replace(/\s*\|.*$/, '').trim();
              const sep = cleaned.match(/\s+[–—-]\s+/);
              const artist = sep ? cleaned.slice(0, sep.index).trim() : ch;
              const title = sep ? cleaned.slice(sep.index + sep[0].length).replace(/\s*\([^)]*clip[^)]*\)/gi, '').trim() : cleaned;
              pushHit({
                title: title || cleaned,
                artist: artist || ch,
                album: 'YouTube',
                youtubeVideoId: vid,
                durationMs: 0,
                coverUrl: `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`,
                matchedLine: clean,
                source: 'YouTube'
              });
            }
          }
          resolve();
        }
      );
    });

    await Promise.all([deezerTask, neteaseTask, youtubeTask, geniusTask, lrclibTask]);
    return results.slice(0, 12);
  }

  async fetchLrclibFastRace(artist, title, album, durationSec) {
    const tasks = [
      () => this.fetchLrclibExact(artist, title, album, durationSec),
      () => this.fetchLrclibSearch(artist, title, durationSec, true),
      () => this.fetchLrclibSearch(artist, title, durationSec, false)
    ];
    if (durationSec > 0 || album) {
      tasks.push(() => this.fetchLrclibExact(artist, title, '', 0));
    }
    if (/[а-яё]/i.test(title) || /[а-яё]/i.test(artist)) {
      tasks.push(() => this.fetchLrclibSearch(transliterate(artist), transliterate(title), durationSec, false));
    }
    return raceBestLyrics(tasks, 5800, 3000);
  }

  async fetchLrclibExact(artist, title, album, durationSec) {
    try {
      const url = new URL(`${LRCLIB_BASE}/api/get`);
      url.searchParams.set('artist_name', artist);
      url.searchParams.set('track_name', title);
      if (album && album.toLowerCase() !== 'single' && album.toLowerCase() !== title.toLowerCase()) {
        url.searchParams.set('album_name', album);
      }
      if (durationSec >= 20 && durationSec <= 1200) {
        url.searchParams.set('duration', String(durationSec));
      }
      const resp = await this.fetchWithTimeout(url.toString(), { headers: { 'User-Agent': LRCLIB_UA } }, 3500);
      if (!resp.ok) return null;
      const obj = await resp.json();
      return parseLrclibObj(obj);
    } catch (_) {
      return null;
    }
  }

  async fetchLrclibSearch(artist, title, durationSec, structured) {
    try {
      const url = new URL(`${LRCLIB_BASE}/api/search`);
      if (structured && artist) {
        url.searchParams.set('track_name', title);
        url.searchParams.set('artist_name', artist);
      } else {
        url.searchParams.set('q', `${artist} ${title}`.trim());
      }
      const resp = await this.fetchWithTimeout(url.toString(), { headers: { 'User-Agent': LRCLIB_UA } }, 3500);
      if (!resp.ok) return null;
      const arr = await resp.json();
      if (!Array.isArray(arr)) return null;
      let best = null;
      let bestScore = 0;
      for (const obj of arr) {
        const payload = parseLrclibObj(obj);
        if (!payload) continue;
        let score = computeLyricsMatchScore(obj.artistName || '', obj.trackName || '', artist, title);
        if (score < 34) continue;
        if (payload.syncedLyrics && parseLrc(payload.syncedLyrics).length) score += 70;
        else if (payload.plainLyrics) score += 20;
        if (durationSec > 0 && payload.durationSec > 0) {
          const diff = Math.abs(payload.durationSec - durationSec);
          if (diff <= 6) score += 25;
          else if (diff > 45) score -= 25;
        }
        if (score > bestScore) {
          bestScore = score;
          best = payload;
        }
      }
      return best;
    } catch (_) {
      return null;
    }
  }

  async fetchYandexSyncedV2(token, yandexTrackId) {
    try {
      const cleanId = String(yandexTrackId).split(':')[0];
      const ts = Math.floor(Date.now() / 1000);
      const sign = crypto
        .createHmac('sha256', YANDEX_LYRICS_HMAC_KEY)
        .update(`${cleanId}${ts}`)
        .digest('base64');

      const url = new URL(`https://api.music.yandex.net/tracks/${cleanId}/lyrics`);
      url.searchParams.set('format', 'LRC');
      url.searchParams.set('timeStamp', String(ts));
      url.searchParams.set('sign', sign);

      const metaResp = await this.fetchWithTimeout(url.toString(), {
        headers: {
          Authorization: `OAuth ${token}`,
          'Accept-Language': 'ru',
          'X-Yandex-Music-Client': 'YandexMusicAndroid/24023621'
        }
      }, 3500);
      if (!metaResp.ok) return null;
      const meta = await metaResp.json();
      const dlUrl = meta?.result?.downloadUrl;
      if (!dlUrl || !dlUrl.startsWith('http')) return null;

      const lrcResp = await this.fetchWithTimeout(dlUrl, {}, 3500);
      if (!lrcResp.ok) return null;
      const raw = (await lrcResp.text()).trim();
      if (raw.length < 16 || isYandexPaywallText(raw)) return null;
      const lines = parseLrc(raw);
      return lines.length >= 3
        ? { syncedLyrics: raw, plainLyrics: lines.map(l => l.text).join('\n'), instrumental: false, source: 'Яндекс Музыка' }
        : { syncedLyrics: null, plainLyrics: raw, instrumental: false, source: 'Яндекс Музыка' };
    } catch (_) {
      return null;
    }
  }

  async fetchYandexSupplement(token, yandexTrackId) {
    try {
      const cleanId = String(yandexTrackId).split(':')[0];
      const resp = await this.fetchWithTimeout(`https://api.music.yandex.net/tracks/${cleanId}/supplement`, {
        headers: {
          Authorization: `OAuth ${token}`,
          'Accept-Language': 'ru',
          'X-Yandex-Music-Client': 'YandexMusicAndroid/24023621'
        }
      }, 3500);
      if (!resp.ok) return null;
      const json = await resp.json();
      const fullLyrics = json?.result?.lyrics?.fullLyrics;
      if (!fullLyrics || fullLyrics.trim().length < 16 || isYandexPaywallText(fullLyrics)) return null;
      return { syncedLyrics: null, plainLyrics: fullLyrics.trim(), instrumental: false, source: 'Яндекс Музыка' };
    } catch (_) {
      return null;
    }
  }

  async fetchNetEaseLyrics(artist, title, durationSec) {
    try {
      const q = encodeURIComponent(`${artist} ${title}`.trim());
      const searchResp = await this.fetchWithTimeout(
        `https://music.163.com/api/search/get?s=${q}&type=1&limit=6&offset=0`,
        { headers: { Referer: 'https://music.163.com/' } },
        3500
      );
      if (!searchResp.ok) return null;
      const json = await searchResp.json();
      const songs = json?.result?.songs || [];
      let bestId = null;
      let bestScore = 0;
      for (const s of songs) {
        const candArtist = (s.artists || []).map(a => a.name).join(', ');
        let score = computeLyricsMatchScore(candArtist, s.name || '', artist, title);
        if (score < 40) continue;
        const candSec = Math.round((s.duration || 0) / 1000);
        if (durationSec > 0 && candSec > 0 && Math.abs(candSec - durationSec) <= 6) score += 25;
        if (score > bestScore) {
          bestScore = score;
          bestId = s.id;
        }
      }
      if (!bestId) return null;

      const lrcResp = await this.fetchWithTimeout(
        `https://music.163.com/api/song/lyric?id=${bestId}&lv=-1&tv=-1`,
        { headers: { Referer: 'https://music.163.com/' } },
        3500
      );
      if (!lrcResp.ok) return null;
      const lrcJson = await lrcResp.json();
      const raw = lrcJson?.lrc?.lyric;
      if (!raw || raw === 'null') return null;
      const parsed = parseLrc(raw);
      if (parsed.length >= 4) {
        return { syncedLyrics: raw, plainLyrics: parsed.map(l => l.text).join('\n'), instrumental: false, source: 'NetEase' };
      }
      return null;
    } catch (_) {
      return null;
    }
  }

  async fetchKugouLyrics(artist, title, durationSec) {
    if (!title) return null;
    try {
      const keyword = artist ? `${artist} - ${title}` : title;
      const url = new URL('https://lyrics.kugou.com/search');
      url.searchParams.set('ver', '1');
      url.searchParams.set('man', 'yes');
      url.searchParams.set('client', 'pc');
      url.searchParams.set('keyword', keyword);
      if (durationSec >= 20 && durationSec <= 1200) {
        url.searchParams.set('duration', String(durationSec * 1000));
      }
      const searchResp = await this.fetchWithTimeout(url.toString(), {}, 3800);
      if (!searchResp.ok) return null;
      const searchJson = await searchResp.json();
      const candidates = searchJson?.candidates || [];
      let best = null;
      let bestScore = 0;
      for (const c of candidates) {
        if (!c?.id || !c?.accesskey) continue;
        let score = computeLyricsMatchScore(c.singer || '', c.song || '', artist, title);
        if (score < 40) continue;
        const candSec = Math.round((Number(c.duration) || 0) / 1000);
        if (durationSec > 0 && candSec > 0) {
          const diff = Math.abs(candSec - durationSec);
          if (diff <= 6) score += 25;
          else if (diff > 45) score -= 25;
        }
        if (score > bestScore) {
          bestScore = score;
          best = c;
        }
      }
      if (!best) return null;

      const dlUrl = `https://lyrics.kugou.com/download?ver=1&client=pc&id=${encodeURIComponent(best.id)}&accesskey=${encodeURIComponent(best.accesskey)}&fmt=lrc&charset=utf8`;
      const dlResp = await this.fetchWithTimeout(dlUrl, {}, 3800);
      if (!dlResp.ok) return null;
      const dlJson = await dlResp.json();
      if (!dlJson?.content) return null;
      const rawLrc = Buffer.from(dlJson.content, 'base64').toString('utf8').trim();
      if (rawLrc.includes('纯音乐') && parseLrc(rawLrc).length <= 2) return null;
      const parsed = parseLrc(rawLrc);
      if (parsed.length >= 4) {
        return { syncedLyrics: rawLrc, plainLyrics: parsed.map(l => l.text).join('\n'), instrumental: false, source: 'Kugou' };
      }
      return null;
    } catch (_) {
      return null;
    }
  }

  async fetchGeniusLyrics(artist, title) {
    try {
      const q = encodeURIComponent(`${artist} ${title}`.trim());
      const resp = await this.fetchWithTimeout(
        `https://genius.com/api/search/song?per_page=6&q=${q}`,
        { headers: { Referer: 'https://genius.com/', Accept: 'application/json, text/plain, */*' } },
        3800
      );
      if (!resp.ok) return null;
      const json = await resp.json();
      const hits = json?.response?.sections?.[0]?.hits || [];
      let bestUrl = null;
      let bestScore = 0;
      for (const h of hits) {
        const res = h?.result;
        if (!res || !res.url) continue;
        const score = computeLyricsMatchScore(res.artist_names || '', res.title || '', artist, title);
        if (score >= 45 && score > bestScore) {
          bestScore = score;
          bestUrl = res.url;
        }
      }
      if (!bestUrl) return null;

      const pageResp = await this.fetchWithTimeout(
        bestUrl,
        { headers: { Referer: 'https://genius.com/', Accept: 'text/html,application/xhtml+xml' } },
        4000
      );
      if (!pageResp.ok) return null;
      const html = await pageResp.text();
      const plain = extractGeniusLyricsContainers(html);
      if (!plain || plain.length < 24) return null;
      return { syncedLyrics: null, plainLyrics: plain, instrumental: false, source: 'Genius' };
    } catch (_) {
      return null;
    }
  }

  async fetchLyricsOvh(artist, title) {
    if (!artist || !title) return null;
    try {
      const resp = await this.fetchWithTimeout(
        `https://api.lyrics.ovh/v1/${encodeURIComponent(artist)}/${encodeURIComponent(title)}`,
        {},
        3200
      );
      if (!resp.ok) return null;
      const json = await resp.json();
      const plain = (json?.lyrics || '').trim();
      if (plain.length < 24) return null;
      return { syncedLyrics: null, plainLyrics: plain, instrumental: false, source: 'Lyrics.ovh' };
    } catch (_) {
      return null;
    }
  }
}

function parseLrclibObj(obj) {
  if (!obj) return null;
  const synced = typeof obj.syncedLyrics === 'string' && obj.syncedLyrics.trim() ? obj.syncedLyrics.trim() : null;
  const plain = typeof obj.plainLyrics === 'string' && obj.plainLyrics.trim() ? obj.plainLyrics.trim() : null;
  const instrumental = !!obj.instrumental;
  if (!synced && !plain && !instrumental) return null;
  return {
    syncedLyrics: synced,
    plainLyrics: plain,
    instrumental,
    durationSec: Number(obj.duration) || 0,
    source: 'LRCLIB'
  };
}

function parseLrc(raw) {
  if (!raw) return [];
  const out = [];
  const lines = raw.split(/\r?\n/);
  const offsetMatch = raw.match(/\[offset:\s*([+-]?\d+)\s*\]/i);
  const offsetMs = offsetMatch ? parseInt(offsetMatch[1], 10) || 0 : 0;
  const tagRe = /\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
  const wordRe = /<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>\s*([^<]+)/g;
  const toMs = (m, s, f) => {
    const min = parseInt(m, 10);
    const sec = parseInt(s, 10);
    let ms = 0;
    if (f) ms = f.length === 1 ? parseInt(f, 10) * 100 : f.length === 2 ? parseInt(f, 10) * 10 : parseInt(f, 10);
    return Math.max(0, (min * 60 + sec) * 1000 + ms - offsetMs);
  };
  for (const line of lines) {
    const stamps = [...line.matchAll(tagRe)];
    if (!stamps.length) continue;
    const rawBody = line.replace(tagRe, '').trim();
    if (!rawBody) continue;
    const words = [];
    let wm;
    wordRe.lastIndex = 0;
    while ((wm = wordRe.exec(rawBody)) !== null) {
      const wText = wm[4].trim();
      if (wText) words.push({ timeMs: toMs(wm[1], wm[2], wm[3]), text: wText });
    }
    const text = rawBody.replace(/<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>/g, '').replace(/\s+/g, ' ').trim();
    if (!text) continue;
    for (const st of stamps) {
      out.push({ timeMs: toMs(st[1], st[2], st[3]), text, words });
    }
  }
  out.sort((a, b) => a.timeMs - b.timeMs);
  return out;
}

function raceBestLyrics(providerFns, totalTimeoutMs, plainGraceMs = 3200) {
  return new Promise(resolve => {
    let remaining = providerFns.length;
    if (!remaining) return resolve(null);
    let done = false;
    let bestPlain = null;
    let plainGraceTimer = null;

    const finish = (val) => {
      if (done) return;
      done = true;
      clearTimeout(maxTimer);
      if (plainGraceTimer) clearTimeout(plainGraceTimer);
      resolve(val);
    };

    const maxTimer = setTimeout(() => finish(bestPlain), totalTimeoutMs);

    for (const fn of providerFns) {
      Promise.resolve()
        .then(() => fn())
        .then(res => {
          remaining--;
          if (done) return;
          if (res) {
            if (res.syncedLyrics && parseLrc(res.syncedLyrics).length > 0) {
              finish(res);
              return;
            }
            if (!bestPlain || (res.plainLyrics?.length || 0) > (bestPlain.plainLyrics?.length || 0)) {
              bestPlain = res;
              if (!plainGraceTimer && remaining > 0) {
                plainGraceTimer = setTimeout(() => finish(bestPlain), plainGraceMs);
              }
            }
          }
          if (remaining === 0) finish(bestPlain);
        })
        .catch(() => {
          remaining--;
          if (!done && remaining === 0) finish(bestPlain);
        });
    }
  });
}

function cleanLyricsTitle(title) {
  return (title || '')
    .replace(/\((?:official|audio|video|lyric|lyrics|remaster[^)]*|feat\.?[^)]*|ft\.?[^)]*|prod\.?[^)]*)\)/gi, '')
    .replace(/\[[^\]]*\]/g, '')
    .replace(/\s+(?:feat\.?|ft\.?)\s+.*$/i, '')
    .replace(/\s+-\s+(?:remaster|single|radio edit).*$/i, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanLyricsArtist(artist) {
  return (artist || '').split(/,|&|feat\.?|ft\.?/i)[0].trim();
}

function transliterate(str) {
  return (str || '').toLowerCase().split('').map(ch => CYRILLIC_MAP[ch] ?? ch).join('');
}

function normalizeMatchStr(str) {
  return (str || '')
    .toLowerCase()
    .replace(/\([^)]*\)|\[[^\]]*\]/g, ' ')
    .replace(/[^\p{L}\p{N}\s]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function tokensOverlap(a, b) {
  if (!a || !b) return false;
  if (a.includes(b) || b.includes(a)) return true;
  const aToks = a.split(' ').filter(t => t.length >= 2);
  const bToks = new Set(b.split(' ').filter(t => t.length >= 2));
  return aToks.some(t => bToks.has(t));
}

function computeLyricsMatchScore(candArtist, candTitle, targetArtist, targetTitle) {
  const cT = (candTitle || '').toLowerCase();
  const cA = (candArtist || '').toLowerCase();
  const tT = (targetTitle || '').toLowerCase();
  const tA = (targetArtist || '').toLowerCase();

  const ncT = normalizeMatchStr(candTitle);
  const ntT = normalizeMatchStr(targetTitle);
  let titleScore = 0;
  if (cT === tT || (ncT && ntT && ncT === ntT)) titleScore = 55;
  else if ((tT && cT.includes(tT)) || (ncT && ntT && (ncT.includes(ntT) || ntT.includes(ncT)))) titleScore = 36;
  if (!titleScore) return 0;

  const isKnownArtist = tA && !/неизвестный\s+исполнитель|unknown/i.test(tA);
  if (!isKnownArtist) return titleScore;

  const ncA = normalizeMatchStr(candArtist);
  const ntA = normalizeMatchStr(targetArtist);
  const artistMatched =
    cA.includes(tA) ||
    tA.includes(cA) ||
    tokensOverlap(ncA, ntA) ||
    tokensOverlap(transliterate(ncA), transliterate(ntA));

  // Reject wrong-artist matches when a concrete artist was provided
  if (!artistMatched) return 0;
  return titleScore + 35;
}

function findMatchingDivClose(html, contentStart) {
  const tagRe = /<\/?div\b[^>]*>/gi;
  tagRe.lastIndex = contentStart;
  let depth = 1;
  let m;
  while ((m = tagRe.exec(html)) !== null) {
    if (m[0][1] === '/') {
      depth--;
      if (depth === 0) return m.index;
    } else {
      depth++;
    }
  }
  return -1;
}

function stripExcludedDivs(fragment) {
  let out = fragment;
  const exclRe = /<div[^>]*data-exclude-from-selection="true"[^>]*>/i;
  let match;
  while ((match = exclRe.exec(out)) !== null) {
    const start = match.index;
    const afterOpen = start + match[0].length;
    const closeIdx = findMatchingDivClose(out, afterOpen);
    if (closeIdx === -1) break;
    out = out.slice(0, start) + out.slice(closeIdx + 6);
  }
  return out;
}

function decodeBasicEntities(str) {
  return str
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .replace(/&#x27;|&#39;|&apos;/g, "'")
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&nbsp;/g, ' ')
    .replace(/&#(\d+);/g, (_, n) => String.fromCharCode(Number(n)))
    .replace(/&#x([0-9a-f]+);/gi, (_, h) => String.fromCharCode(parseInt(h, 16)));
}

function extractGeniusLyricsContainers(html) {
  if (!html) return null;
  const openRe = /<div[^>]*data-lyrics-container="true"[^>]*>/gi;
  const chunks = [];
  let m;
  while ((m = openRe.exec(html)) !== null) {
    const afterOpen = m.index + m[0].length;
    const closeIdx = findMatchingDivClose(html, afterOpen);
    if (closeIdx === -1) continue;
    const inner = stripExcludedDivs(html.slice(afterOpen, closeIdx));
    const text = decodeBasicEntities(
      inner
        .replace(/<br\s*\/?>/gi, '\n')
        .replace(/<\/(?:p|div|li|h\d)>/gi, '\n')
        .replace(/<[^>]+>/g, '')
    )
      .replace(/\n{3,}/g, '\n\n')
      .trim();
    if (text) chunks.push(text);
    openRe.lastIndex = closeIdx + 6;
  }
  const joined = chunks
    .join('\n\n')
    .replace(/^\s*\d+\s+Contributors?[^\n]*Lyrics\s*/i, '')
    .trim();
  return joined || null;
}

function isYandexPaywallText(text) {
  return /подключите\s+подписку|подписку\s+(?:на\s+)?плюс|чтобы\s+видеть\s+текст/i.test(String(text || ''));
}

function isStaleOrInvalidLyricsCache(cached) {
  if (!cached) return true;
  if (isYandexPaywallText(cached.plainLyrics)) return true;
  if (/^\s*\d+\s+Contributors?/i.test(String(cached.plainLyrics || ''))) return true;
  if (cached.source === 'Genius' && !cached.cleanV2) return true;
  return false;
}

module.exports = {
  LyricsEngine,
  parseLrc,
  isYandexPaywallText,
  computeLyricsMatchScore,
  extractGeniusLyricsContainers,
  raceBestLyrics
};

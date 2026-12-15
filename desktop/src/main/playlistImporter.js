'use strict';

const { WEB_UA, parseYandexTrack, formatYandexCover } = require('./streamingEngine');
const { appFetch } = require('./netClient');

const YANDEX_BASE = 'https://api.music.yandex.net';
const YANDEX_CLIENT_HEADER = 'YandexMusicAndroid/24023621';

class PlaylistImporter {
  constructor(streamingEngine, store) {
    this.streaming = streamingEngine;
    this.store = store;
  }

  async fetchTextWithStatus(url, extraHeaders = {}, timeoutMs = 14_000) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const resp = await appFetch(url, {
        redirect: 'follow',
        signal: controller.signal,
        headers: {
          'User-Agent': WEB_UA,
          'Accept-Language': 'ru-RU,ru;q=0.9,en-US;q=0.8',
          ...extraHeaders
        }
      });
      const text = await resp.text().catch(() => '');
      return { ok: resp.ok, status: resp.status, text };
    } catch (_) {
      return { ok: false, status: 0, text: '' };
    } finally {
      clearTimeout(timer);
    }
  }

  async fetchText(url, extraHeaders = {}, timeoutMs = 14_000) {
    const res = await this.fetchTextWithStatus(url, extraHeaders, timeoutMs);
    return res.ok ? res.text : null;
  }

  async resolveRedirect(url) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 10_000);
    try {
      const resp = await appFetch(url, {
        method: 'GET',
        redirect: 'follow',
        signal: controller.signal,
        headers: { 'User-Agent': WEB_UA }
      });
      return resp.url || url;
    } catch (_) {
      return url;
    } finally {
      clearTimeout(timer);
    }
  }

  async importFromUrl(rawUrl) {
    let url = (rawUrl || '').trim();
    if (!url) throw new Error('Вставьте ссылку на плейлист, альбом или трек');
    if (!/^https?:\/\//i.test(url)) url = `https://${url}`;

    // Resolve known shorteners before routing
    if (/\/\/(spotify\.link|spoti\.fi|on\.soundcloud\.com|ya\.cc|clck\.ru|youtu\.be)\//i.test(url)) {
      url = await this.resolveRedirect(url);
    }

    const lower = url.toLowerCase();

    if (lower.includes('spotify.com')) {
      return this.importSpotify(url);
    }
    if (lower.includes('soundcloud.com')) {
      return this.importSoundCloud(url);
    }
    if (lower.includes('deezer.com')) {
      return this.importDeezer(url);
    }
    if (lower.includes('youtube.com') || lower.includes('youtu.be')) {
      return this.importYouTube(url);
    }
    if (lower.includes('music.yandex.')) {
      return this.importYandexPublic(url);
    }
    throw new Error('Поддерживаются ссылки Spotify, SoundCloud, YouTube Music, Deezer и Яндекс Музыки');
  }

  async importSpotify(url) {
    const m = url.match(/open\.spotify\.com\/(?:intl-[a-z]{2}\/)?(playlist|album|track)\/([A-Za-z0-9]+)/i);
    if (!m) throw new Error('Некорректная ссылка Spotify (нужен плейлист, альбом или трек)');
    const [, type, id] = m;

    const embedHtml = await this.fetchText(`https://open.spotify.com/embed/${type}/${id}`);
    let entity = null;

    if (embedHtml) {
      const nd = embedHtml.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/);
      if (nd) {
        try {
          const json = JSON.parse(nd[1]);
          entity = json?.props?.pageProps?.state?.data?.entity || null;
        } catch (_) {}
      }
      if (!entity) {
        const initState = embedHtml.match(/<script id="initial-state"[^>]*>([\s\S]*?)<\/script>/);
        if (initState) {
          try {
            const decoded = Buffer.from(initState[1].trim(), 'base64').toString('utf8');
            const json = JSON.parse(decoded);
            entity = json?.data?.entity || json?.props?.pageProps?.state?.data?.entity || null;
          } catch (_) {}
        }
      }
    }

    if (!entity) {
      // Fallback: parse public open.spotify.com page
      const pageHtml = await this.fetchText(`https://open.spotify.com/${type}/${id}`);
      if (pageHtml) {
        const titleM = pageHtml.match(/<meta property="og:title" content="([^"]+)"/i);
        const imgM = pageHtml.match(/<meta property="og:image" content="([^"]+)"/i);
        const descM = pageHtml.match(/<meta property="og:description" content="([^"]+)"/i);
        if (type === 'track' && titleM) {
          const trackTitle = decodeHtml(titleM[1]);
          const artistGuess = descM ? decodeHtml(descM[1]).split('·')[0].trim() : 'Spotify';
          entity = {
            name: trackTitle,
            subtitle: artistGuess,
            coverArt: imgM ? { sources: [{ url: imgM[1] }] } : undefined
          };
        }
      }
    }

    if (!entity) throw new Error('Spotify не вернул треки (проверьте, что плейлист публичный)');

    const title = entity.name || entity.title || 'Плейлист Spotify';
    const subtitle = entity.subtitle || 'Spotify';
    const imgs = entity?.visualIdentity?.image || entity?.coverArt?.sources || [];
    const coverUrl = imgs.length ? imgs[imgs.length - 1].url : null;

    const tracks = [];
    if (Array.isArray(entity.trackList) && entity.trackList.length) {
      entity.trackList.forEach((item, idx) => {
        if (!item.title) return;
        const cleanId = String(item.uri || `${id}_${idx}`).split(':').pop();
        tracks.push({
          id: `sp_${cleanId}`,
          title: item.title,
          artist: item.subtitle || subtitle,
          album: type === 'album' ? title : '',
          durationMs: Number(item.duration) || 0,
          coverUrl,
          source: 'SPOTIFY'
        });
      });
    } else if (type === 'track') {
      tracks.push({
        id: `sp_${id}`,
        title: entity.name || title,
        artist: (entity.artists || []).map(a => a.name).join(', ') || subtitle,
        album: '',
        durationMs: Number(entity.duration) || 0,
        coverUrl,
        source: 'SPOTIFY'
      });
    }

    if (!tracks.length) throw new Error('В плейлисте Spotify не найдено треков');

    const playlist = this.store.createPlaylist({
      title,
      description: `Spotify · ${tracks.length} треков`,
      tracks,
      coverUrl,
      customAccentHex: '#1DB954',
      sourceService: 'SPOTIFY'
    });
    return { serviceName: 'Spotify', playlist, tracks };
  }

  async importSoundCloud(url) {
    const cid = await this.streaming.getSoundCloudClientId();
    if (!cid) throw new Error('Не удалось подключиться к SoundCloud API');
    const cleanUrl = url.split('?')[0].replace(/\/+$/, '');
    const txt = await this.fetchText(`https://api-v2.soundcloud.com/resolve?url=${encodeURIComponent(cleanUrl)}&client_id=${cid}`);
    if (!txt) throw new Error('Не удалось открыть ссылку SoundCloud');
    const root = JSON.parse(txt);

    let title = root.title || root.username || 'SoundCloud';
    const coverUrl = root.artwork_url ? root.artwork_url.replace('-large', '-t500x500') : root.avatar_url || null;
    const tracks = [];

    if (root.kind === 'playlist') {
      const rawTracks = root.tracks || [];
      const missingIds = rawTracks.filter(t => !t.title && t.id).map(t => t.id);
      const hydrated = new Map();
      for (let i = 0; i < missingIds.length; i += 40) {
        const chunk = missingIds.slice(i, i + 40).join(',');
        const hTxt = await this.fetchText(`https://api-v2.soundcloud.com/tracks?ids=${chunk}&client_id=${cid}`);
        if (hTxt) {
          for (const t of JSON.parse(hTxt)) hydrated.set(t.id, t);
        }
      }
      for (const raw of rawTracks) {
        const t = raw.title ? raw : hydrated.get(raw.id);
        if (!t || !t.title) continue;
        tracks.push({
          id: `sc_${t.id}`,
          title: t.title,
          artist: t?.user?.username || 'SoundCloud',
          album: title,
          durationMs: Number(t.duration) || 0,
          coverUrl: t.artwork_url ? t.artwork_url.replace('-large', '-t500x500') : coverUrl,
          source: 'SOUNDCLOUD'
        });
      }
    } else if (root.kind === 'track') {
      tracks.push({
        id: `sc_${root.id}`,
        title: root.title,
        artist: root?.user?.username || 'SoundCloud',
        album: 'SoundCloud',
        durationMs: Number(root.duration) || 0,
        coverUrl,
        source: 'SOUNDCLOUD'
      });
    } else if (root.kind === 'user' && root.id) {
      const isLikes = cleanUrl.endsWith('/likes');
      const ep = isLikes
        ? `https://api-v2.soundcloud.com/users/${root.id}/likes?client_id=${cid}&limit=100`
        : `https://api-v2.soundcloud.com/users/${root.id}/tracks?client_id=${cid}&limit=100`;
      const lTxt = await this.fetchText(ep);
      const coll = lTxt ? (JSON.parse(lTxt)?.collection || []) : [];
      for (const entry of coll) {
        const t = entry.track || entry;
        if (t && t.title) {
          tracks.push({
            id: `sc_${t.id}`,
            title: t.title,
            artist: t?.user?.username || title,
            album: 'SoundCloud',
            durationMs: Number(t.duration) || 0,
            coverUrl: t.artwork_url ? t.artwork_url.replace('-large', '-t500x500') : coverUrl,
            source: 'SOUNDCLOUD'
          });
        }
      }
      title = isLikes ? `Лайки ${title}` : `Треки ${title}`;
    }

    if (!tracks.length) throw new Error('В этой ссылке SoundCloud не найдено треков');
    const playlist = this.store.createPlaylist({
      title,
      description: `SoundCloud · ${tracks.length} треков`,
      tracks,
      coverUrl,
      customAccentHex: '#FF5500',
      sourceService: 'SOUNDCLOUD'
    });
    return { serviceName: 'SoundCloud', playlist, tracks };
  }

  async importDeezer(url) {
    const m = url.match(/deezer\.com\/(?:[a-z]{2}\/)?(playlist|album|track)\/(\d+)/i);
    if (!m) throw new Error('Укажите ссылку на плейлист, альбом или трек Deezer');
    const [, type, id] = m;
    const txt = await this.fetchText(`https://api.deezer.com/${type}/${id}`);
    if (!txt) throw new Error('Deezer API не ответил');
    const json = JSON.parse(txt);
    if (json.error) throw new Error(json.error.message || 'Ошибка Deezer');

    const title = json.title || 'Плейлист Deezer';
    const coverUrl = json.picture_xl || json.cover_xl || json?.album?.cover_xl || null;
    const rawList = type === 'track' ? [json] : [...(json?.tracks?.data || [])];

    // Paginate remaining playlist tracks (up to 200)
    let nextUrl = type === 'playlist' ? json?.tracks?.next : null;
    while (nextUrl && rawList.length < 200) {
      const nTxt = await this.fetchText(nextUrl);
      if (!nTxt) break;
      try {
        const nJson = JSON.parse(nTxt);
        if (Array.isArray(nJson.data) && nJson.data.length) {
          rawList.push(...nJson.data);
        }
        nextUrl = nJson.next || null;
      } catch (_) {
        break;
      }
    }

    const tracks = rawList.slice(0, 200).map(t => ({
      id: `dz_${t.id}`,
      title: t.title,
      artist: t?.artist?.name || 'Deezer',
      album: t?.album?.title || (type === 'album' ? title : ''),
      durationMs: (Number(t.duration) || 0) * 1000,
      coverUrl: t?.album?.cover_xl || t?.album?.cover_medium || coverUrl,
      source: 'DEEZER'
    }));
    if (!tracks.length) throw new Error('Плейлист Deezer пуст');

    const playlist = this.store.createPlaylist({
      title,
      description: `Deezer · ${tracks.length} треков`,
      tracks,
      coverUrl,
      customAccentHex: '#A238FF',
      sourceService: 'DEEZER'
    });
    return { serviceName: 'Deezer', playlist, tracks };
  }

  async importYouTube(url) {
    const listMatch = url.match(/[?&]list=([A-Za-z0-9_-]+)/);
    if (listMatch) {
      const listId = listMatch[1];
      let result = await this.fetchYouTubePlaylistDirect(listId);
      if (!result || !result.tracks.length) {
        result = await this.fetchYouTubePlaylistPiped(listId);
      }
      if (!result || !result.tracks.length) {
        throw new Error('Не удалось загрузить плейлист YouTube (проверьте, что он публичный)');
      }
      const playlist = this.store.createPlaylist({
        title: result.title,
        description: `YouTube Music · ${result.tracks.length} треков`,
        tracks: result.tracks,
        coverUrl: result.coverUrl,
        customAccentHex: '#FF0033',
        sourceService: 'YOUTUBE'
      });
      return { serviceName: 'YouTube Music', playlist, tracks: result.tracks };
    }

    // Single YouTube / YouTube Music track URL
    const vidMatch = url.match(/(?:[?&]v=|youtu\.be\/|shorts\/)([A-Za-z0-9_-]{11})/);
    if (!vidMatch) throw new Error('Укажите ссылку на плейлист (?list=...) или видео YouTube');
    const vid = vidMatch[1];
    const oembedTxt = await this.fetchText(`https://www.youtube.com/oembed?url=${encodeURIComponent(`https://www.youtube.com/watch?v=${vid}`)}&format=json`);
    if (!oembedTxt) throw new Error('Не удалось получить информацию о треке YouTube');
    const meta = JSON.parse(oembedTxt);
    const track = {
      id: `yt_${vid}`,
      youtubeVideoId: vid,
      title: meta.title || 'YouTube Track',
      artist: (meta.author_name || 'YouTube').replace(/\s*-\s*Topic$/i, ''),
      album: 'YouTube Music',
      durationMs: 0,
      coverUrl: meta.thumbnail_url || `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`,
      source: 'YOUTUBE'
    };
    const playlist = this.store.createPlaylist({
      title: track.title,
      description: 'YouTube Music · 1 трек',
      tracks: [track],
      coverUrl: track.coverUrl,
      customAccentHex: '#FF0033',
      sourceService: 'YOUTUBE'
    });
    return { serviceName: 'YouTube Music', playlist, tracks: [track] };
  }

  async fetchYouTubePlaylistDirect(listId) {
    const html = await this.fetchText(`https://www.youtube.com/playlist?list=${encodeURIComponent(listId)}&hl=en`, {
      Cookie: 'CONSENT=YES+cb.20210328-17-p0.en+FX+678'
    });
    if (!html) return null;
    const data = extractAssignedJson(html, 'ytInitialData');
    if (!data) return null;

    const title = data?.metadata?.playlistMetadataRenderer?.title
      || data?.header?.playlistHeaderRenderer?.title?.simpleText
      || 'Плейлист YouTube Music';

    const tabs = data?.contents?.twoColumnBrowseResultsRenderer?.tabs || [];
    const tabContent = tabs[0]?.tabRenderer?.content?.sectionListRenderer?.contents?.[0]?.itemSectionRenderer?.contents?.[0]?.playlistVideoListRenderer?.contents || [];

    const tracks = [];
    for (const item of tabContent) {
      const v = item.playlistVideoRenderer;
      if (!v || !v.videoId) continue;
      const vid = v.videoId;
      const vTitle = v.title?.runs?.map(r => r.text).join('') || v.title?.simpleText || 'YouTube Track';
      const vArtist = (v.shortBylineText?.runs?.map(r => r.text).join('') || 'YouTube').replace(/\s*-\s*Topic$/i, '');
      const durSec = Number(v.lengthSeconds) || 0;
      const thumbs = v.thumbnail?.thumbnails || [];
      const thumb = thumbs.length ? thumbs[thumbs.length - 1].url : `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`;
      tracks.push({
        id: `yt_${vid}`,
        youtubeVideoId: vid,
        title: vTitle,
        artist: vArtist,
        album: title,
        durationMs: durSec * 1000,
        coverUrl: thumb,
        source: 'YOUTUBE'
      });
    }
    return { title, coverUrl: tracks[0]?.coverUrl || null, tracks };
  }

  async fetchYouTubePlaylistPiped(listId) {
    const hosts = ['https://pipedapi.kavin.rocks', 'https://pipedapi.leptons.xyz', 'https://pipedapi.adminforge.de', 'https://api.piped.yt'];
    for (const h of hosts) {
      const txt = await this.fetchText(`${h}/playlists/${listId}`, {}, 7000);
      if (!txt) continue;
      try {
        const j = JSON.parse(txt);
        if (j?.relatedStreams?.length) {
          const title = j.name || 'Плейлист YouTube Music';
          const tracks = j.relatedStreams.map(s => {
            const vid = String(s.url || '').replace(/.*v=/, '').split('&')[0];
            return {
              id: `yt_${vid}`,
              youtubeVideoId: vid,
              title: s.title || 'YouTube Track',
              artist: (s.uploaderName || 'YouTube').replace(/\s*-\s*Topic$/i, ''),
              album: title,
              durationMs: (Number(s.duration) || 0) * 1000,
              coverUrl: s.thumbnail || `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`,
              source: 'YOUTUBE'
            };
          });
          return { title, coverUrl: j.thumbnailUrl || tracks[0]?.coverUrl || null, tracks };
        }
      } catch (_) {}
    }
    return null;
  }

  async hydrateYandexTracks(rawList, headers) {
    if (!Array.isArray(rawList) || !rawList.length) return [];
    const direct = [];
    const missingIds = [];
    for (const w of rawList) {
      const t = w?.track || w;
      if (t && t.title) {
        const parsed = parseYandexTrack(t, false);
        if (parsed) direct.push(parsed);
      } else {
        const tid = t?.id || w?.id;
        if (tid) missingIds.push(w?.albumId ? `${tid}:${w.albumId}` : String(tid));
      }
    }
    if (!missingIds.length) return direct;
    const hydrated = [...direct];
    for (let i = 0; i < missingIds.length; i += 100) {
      const chunk = missingIds.slice(i, i + 100);
      try {
        const resp = await appFetch(`${YANDEX_BASE}/tracks`, {
          method: 'POST',
          headers: {
            ...headers,
            'User-Agent': YANDEX_CLIENT_HEADER,
            'Content-Type': 'application/x-www-form-urlencoded'
          },
          body: new URLSearchParams({ 'track-ids': chunk.join(','), 'with-positions': 'false' }).toString()
        });
        if (resp.ok) {
          const data = await resp.json();
          for (const raw of (data?.result || [])) {
            const p = parseYandexTrack(raw, false);
            if (p) hydrated.push(p);
          }
        }
      } catch (_) {}
    }
    return hydrated;
  }

  async importYandexPublic(url) {
    const token = this.store.getYandexToken();
    const headers = {
      'User-Agent': YANDEX_CLIENT_HEADER,
      'X-Yandex-Music-Client': YANDEX_CLIENT_HEADER,
      'Accept-Language': 'ru'
    };
    if (token) headers.Authorization = `OAuth ${token}`;

    // 1) Modern UUID playlist format: music.yandex.ru/playlists/<uuid>
    const uuidMatch = url.match(/music\.yandex\.[^/]+\/playlists\/([A-Za-z0-9._-]+)/i);
    let sawGeoBlock = false;
    if (uuidMatch) {
      const uuid = uuidMatch[1];
      let res = null;
      for (const apiUrl of [
        `${YANDEX_BASE}/playlist/${encodeURIComponent(uuid)}?rich-tracks=true`,
        `${YANDEX_BASE}/playlist/${encodeURIComponent(uuid)}`
      ]) {
        const resp = await this.fetchTextWithStatus(apiUrl, headers);
        if (resp.status === 451) sawGeoBlock = true;
        if (resp.ok && resp.text) {
          try { res = JSON.parse(resp.text)?.result || null; } catch (_) {}
          if (res && Array.isArray(res.tracks) && res.tracks.length) break;
        }
      }
      if (!res || !Array.isArray(res.tracks) || !res.tracks.length) {
        const webTxt = await this.fetchText(`https://music.yandex.ru/handlers/playlist.jsx?uuid=${encodeURIComponent(uuid)}`, {
          Referer: url
        });
        if (webTxt) {
          try { res = JSON.parse(webTxt)?.playlist || null; } catch (_) {}
        }
      }
      if (res && Array.isArray(res.tracks) && res.tracks.length) {
        const tracks = await this.hydrateYandexTracks(res.tracks, headers);
        if (tracks.length) {
          const coverUrl = formatYandexCover(res.cover?.uri || res.ogImage) || tracks[0]?.coverUrl || null;
          const playlist = this.store.createPlaylist({
            title: res.title || 'Плейлист Яндекс Музыки',
            description: `Яндекс Музыка · ${tracks.length} треков`,
            tracks,
            coverUrl,
            customAccentHex: '#FFCC00',
            sourceService: 'YANDEX'
          });
          return { serviceName: 'Яндекс Музыка', playlist, tracks };
        }
      }
      if (sawGeoBlock) {
        throw new Error('Яндекс Музыка заблокировала запрос с IP вашего VPN (HTTP 451). Выключите VPN или добавьте api.music.yandex.net в DIRECT и повторите.');
      }
      throw new Error('Не удалось загрузить плейлист Яндекс Музыки (возможно, он приватный)');
    }

    // 2) Classic user/kind playlist format: music.yandex.ru/users/<owner>/playlists/<kind>
    const userPlMatch = url.match(/users\/([^/?#]+)\/playlists\/(\d+)/i);
    if (userPlMatch) {
      let [, owner, kind] = userPlMatch;
      try { owner = decodeURIComponent(owner); } catch (_) {}
      let res = null;
      for (const apiUrl of [
        `${YANDEX_BASE}/users/${encodeURIComponent(owner)}/playlists/${kind}?rich-tracks=true`,
        `${YANDEX_BASE}/users/${encodeURIComponent(owner)}/playlists/${kind}`
      ]) {
        const resp = await this.fetchTextWithStatus(apiUrl, headers);
        if (resp.status === 451) sawGeoBlock = true;
        if (resp.ok && resp.text) {
          try { res = JSON.parse(resp.text)?.result || null; } catch (_) {}
          if (res && Array.isArray(res.tracks) && res.tracks.length) break;
        }
      }
      if (!res || !Array.isArray(res.tracks) || !res.tracks.length) {
        const webTxt = await this.fetchText(`https://music.yandex.ru/handlers/playlist.jsx?owner=${encodeURIComponent(owner)}&kinds=${kind}`, {
          Referer: url
        });
        if (webTxt) {
          try { res = JSON.parse(webTxt)?.playlist || null; } catch (_) {}
        }
      }
      const tracks = await this.hydrateYandexTracks(res?.tracks || [], headers);
      if (!tracks.length) {
        if (sawGeoBlock) {
          throw new Error('Яндекс Музыка заблокировала запрос с IP вашего VPN (HTTP 451). Выключите VPN или добавьте api.music.yandex.net в DIRECT и повторите.');
        }
        throw new Error('Не удалось загрузить плейлист Яндекс Музыки (возможно, он приватный)');
      }
      const coverUrl = formatYandexCover(res?.cover?.uri || res?.ogImage) || tracks[0]?.coverUrl || null;
      const playlist = this.store.createPlaylist({
        title: res?.title || `Яндекс Плейлист #${kind}`,
        description: `Яндекс Музыка · ${tracks.length} треков`,
        tracks,
        coverUrl,
        customAccentHex: '#FFCC00',
        sourceService: 'YANDEX'
      });
      return { serviceName: 'Яндекс Музыка', playlist, tracks };
    }

    // 3) Single track URL: /album/<id>/track/<tid> or /track/<tid>
    const trackMatch = url.match(/\/track\/(\d+)/i);
    if (trackMatch) {
      const tid = trackMatch[1];
      const tTxt = await this.fetchText(`${YANDEX_BASE}/tracks/${tid}`, headers);
      if (tTxt) {
        const j = JSON.parse(tTxt);
        const obj = Array.isArray(j?.result) ? j.result[0] : j?.result;
        const parsed = parseYandexTrack(obj, false);
        if (parsed) {
          const playlist = this.store.createPlaylist({
            title: parsed.title,
            description: 'Яндекс Музыка · 1 трек',
            tracks: [parsed],
            coverUrl: parsed.coverUrl,
            customAccentHex: '#FFCC00',
            sourceService: 'YANDEX'
          });
          return { serviceName: 'Яндекс Музыка', playlist, tracks: [parsed] };
        }
      }
    }

    // 4) Album URL: /album/<id>
    const albumMatch = url.match(/\/album\/(\d+)/i);
    if (albumMatch) {
      const aid = albumMatch[1];
      const aTxt = await this.fetchText(`${YANDEX_BASE}/albums/${aid}/with-tracks`, headers);
      if (aTxt) {
        const res = JSON.parse(aTxt)?.result;
        const tracks = [];
        for (const vol of res?.volumes || []) {
          for (const raw of vol) {
            const p = parseYandexTrack(raw, false);
            if (p) tracks.push(p);
          }
        }
        if (tracks.length) {
          const coverUrl = formatYandexCover(res?.coverUri || res?.ogImage) || tracks[0]?.coverUrl || null;
          const playlist = this.store.createPlaylist({
            title: res?.title || `Альбом #${aid}`,
            description: `Яндекс Музыка · ${tracks.length} треков`,
            tracks,
            coverUrl,
            customAccentHex: '#FFCC00',
            sourceService: 'YANDEX'
          });
          return { serviceName: 'Яндекс Музыка', playlist, tracks };
        }
      }
    }

    throw new Error('Укажите ссылку на плейлист, альбом или трек Яндекс Музыки');
  }
}

function extractAssignedJson(html, varName) {
  const marker = `${varName} = `;
  const idx = html.indexOf(marker);
  if (idx < 0) return null;
  const start = html.indexOf('{', idx + marker.length);
  if (start < 0) return null;
  let depth = 0;
  let inStr = false;
  let esc = false;
  for (let i = start; i < html.length; i++) {
    const ch = html[i];
    if (esc) { esc = false; continue; }
    if (ch === '\\') { esc = true; continue; }
    if (ch === '"') { inStr = !inStr; continue; }
    if (inStr) continue;
    if (ch === '{') depth++;
    else if (ch === '}') {
      depth--;
      if (depth === 0) {
        try { return JSON.parse(html.slice(start, i + 1)); } catch (_) { return null; }
      }
    }
  }
  return null;
}

function decodeHtml(str) {
  return String(str || '')
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&#039;/g, "'")
    .trim();
}

module.exports = { PlaylistImporter };

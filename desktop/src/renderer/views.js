'use strict';

import {
  THEME_PRESETS,
  SURFACE_STYLES,
  FONT_CHOICES,
  UI_SCALE_OPTIONS,
  LIST_DENSITY_OPTIONS,
  CORNER_STYLE_OPTIONS,
  ANIMATION_STYLE_OPTIONS,
  PLAYLIST_COVER_PRESETS,
  HOME_MIXES,
  WAVE_MOODS,
  WAVE_NOVELTY_OPTIONS,
  WAVE_LANG_OPTIONS,
  QUICK_SEARCH_CHIPS,
  AUTO_DL_MODES,
  CROSSFADE_OPTIONS,
  WINDOW_SIZE_PRESETS,
  PLAYER_CUSTOM_ITEMS,
  formatTime,
  formatBytes,
  esc,
  coverSrc
} from './constants.js';
import { EQ_BANDS, EQ_PRESETS } from './audioEngine.js';
import { icons, renderCoverIcon } from './icons.js';

const PLACEHOLDER = '../../assets/placeholder.jpg';

function renderPlayingBars() {
  return `<span class="eq-mini-bars" aria-hidden="true"><span></span><span></span><span></span></span>`;
}

export function renderPlaylistCover(pl, isLiked = false, iconSize = 32) {
  if (isLiked) {
    return `<span class="playlist-cover-inner playlist-cover-liked">${icons.heart(true, iconSize)}</span>`;
  }
  if (pl?.customCoverPreset?.bgId) {
    const preset = PLAYLIST_COVER_PRESETS.find(p => p.id === pl.customCoverPreset.bgId) || PLAYLIST_COVER_PRESETS[0];
    return `
      <span class="playlist-cover-inner playlist-cover-preset" style="background:${preset.bg};color:${preset.fg};">
        ${renderCoverIcon(pl.customCoverPreset.iconKey || 'music', iconSize)}
      </span>`;
  }
  if (pl?.customCoverLocal && pl?.coverUrl) {
    return `<img src="${esc(coverSrc(pl.coverUrl, PLACEHOLDER))}" alt="" class="content-image" loading="lazy" onerror="this.src='${PLACEHOLDER}'" />`;
  }
  const previews = Array.isArray(pl?.previewCovers) ? pl.previewCovers.filter(Boolean) : [];
  if (previews.length >= 2) {
    const tiles = [previews[0], previews[1], previews[2] || previews[1], previews[3] || previews[0]];
    return `
      <span class="cover-collage" aria-hidden="true">
        ${tiles.map(src => `<img src="${esc(coverSrc(src, PLACEHOLDER))}" alt="" loading="lazy" onerror="this.src='${PLACEHOLDER}'" />`).join('')}
      </span>`;
  }
  if (pl?.coverUrl) {
    return `<img src="${esc(coverSrc(pl.coverUrl, PLACEHOLDER))}" alt="" class="content-image" loading="lazy" onerror="this.src='${PLACEHOLDER}'" />`;
  }
  return `<span class="playlist-cover-inner">${icons.musicNote(iconSize)}</span>`;
}

export function renderTrackList(tracks, ctx) {
  const { currentTrackId, isPlaying, downloads, selectionMode, selectedIds, listKey } = ctx;
  if (!tracks || !tracks.length) {
    return `<div class="empty-state-card">Список пока пуст</div>`;
  }
  return `<div class="track-list" data-list-key="${esc(listKey)}">` + tracks.map((t, idx) => {
    const active = currentTrackId === t.id;
    const isSel = selectedIds && selectedIds.has(t.id);
    const dl = downloads[t.id];
    const isOffline = !!t.localFilePath;
    const cover = coverSrc(t.coverUrl, PLACEHOLDER);

    const badge = isOffline
      ? `<span class="offline-dot">${t.isLocalLibrary ? 'Диск' : 'Офлайн'}</span>`
      : dl && dl.isDownloading
        ? `<span class="loading-pill"><span class="spinner" aria-hidden="true"></span>${Math.round((dl.progress || 0) * 100)}%</span>`
        : '';

    const idxHtml = selectionMode
      ? icons.checkSquare(isSel, 16)
      : active && isPlaying
        ? renderPlayingBars()
        : active
          ? icons.play(14)
          : `<span class="track-num">${idx + 1}</span>`;

    const actionVerb = selectionMode ? (isSel ? 'Снять выбор' : 'Выбрать') : 'Воспроизвести';

    return `
      <div class="track-row ${active ? 'playing' : ''} ${isSel ? 'selected' : ''}" data-track-id="${esc(t.id)}">
        <button
          type="button"
          class="track-play-btn"
          data-track-idx="${idx}"
          data-track-id="${esc(t.id)}"
          data-list-key="${esc(listKey)}"
          aria-label="${actionVerb}: ${esc(t.title)} — ${esc(t.artist)}"
          ${selectionMode ? `aria-pressed="${isSel ? 'true' : 'false'}"` : ''}
        >
          <span class="track-idx">${idxHtml}</span>
          <img class="track-cover content-image" src="${esc(cover)}" alt="" loading="lazy" onerror="this.src='${PLACEHOLDER}'" />
          <span class="track-main">
            <span class="track-title">${esc(t.title)}</span>
            <span class="track-artist artist-link" data-open-artist="${esc(t.artist)}" title="Открыть артиста">${esc(t.artist)}</span>
          </span>
          <span class="track-album">${esc(t.album || t.source || '')}</span>
          <span class="track-badges">${badge}</span>
          <span class="mono-time track-dur">${t.durationMs ? formatTime(t.durationMs) : '—'}</span>
        </button>
        <div class="track-actions">
          <button
            type="button"
            class="row-icon-btn ${t.isLiked ? 'liked' : ''}"
            data-action="like"
            data-track-id="${esc(t.id)}"
            data-list-key="${esc(listKey)}"
            aria-label="Мне нравится: ${esc(t.title)}"
            aria-pressed="${t.isLiked ? 'true' : 'false'}"
            title="Мне нравится"
          >${icons.heart(!!t.isLiked, 16)}</button>
          ${!t.isLocalLibrary ? `
            <button
              type="button"
              class="row-icon-btn ${isOffline ? 'is-offline' : ''}"
              data-action="download"
              data-track-id="${esc(t.id)}"
              data-list-key="${esc(listKey)}"
              aria-label="${isOffline ? 'Уже в офлайне' : `Скачать в офлайн: ${esc(t.title)}`}"
              title="${isOffline ? 'Уже в офлайне' : 'Скачать в офлайн'}"
            >${isOffline ? icons.check(15) : icons.download(15)}</button>
          ` : ''}
          <button
            type="button"
            class="row-icon-btn"
            data-action="export-mp3"
            data-track-id="${esc(t.id)}"
            data-list-key="${esc(listKey)}"
            aria-label="Скачать MP3 и обложку: ${esc(t.title)}"
            title="Скачать MP3 + обложку в папку"
          >${icons.exportMp3(15)}</button>
          <button
            type="button"
            class="row-icon-btn"
            data-action="add-to-pl"
            data-track-id="${esc(t.id)}"
            data-list-key="${esc(listKey)}"
            aria-label="Добавить в плейлист: ${esc(t.title)}"
            title="Добавить в плейлист"
          >${icons.plus(15)}</button>
        </div>
      </div>`;
  }).join('') + `</div>`;
}

export function renderHomeView(state, ctx) {
  const wave = state.settings.waveConfig || { mood: 'default', novelty: 'balanced', language: 'all', sourcePlaylistId: null };
  const sourcePl = wave.sourcePlaylistId === '__LIKED__'
    ? { id: '__LIKED__', title: 'Мне нравится' }
    : state.playlists.find(p => p.id === wave.sourcePlaylistId);

  const wavePlaylists = [
    ...(state.likedTracks.length ? [{ id: '__LIKED__', title: 'Мне нравится', trackCount: state.likedTracks.length, isLiked: true }] : []),
    ...state.playlists.filter(p => p.trackCount > 0).slice(0, 5)
  ];

  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Главная</h1>
        <p class="page-subtitle">Волна, подборки и чарт</p>
      </div>
      <div class="header-actions">
        <button type="button" class="btn btn-sm btn-icon-lead" data-ui="refresh-chart">
          ${icons.refresh(15)}
          <span>Обновить чарт</span>
        </button>
      </div>
    </div>

    <section class="wave-hero ${state.isWaveMode && state.isPlaying ? 'is-live' : ''}" aria-label="Моя волна">
      <div class="wave-hero-aura" aria-hidden="true"></div>
      <div class="wave-hero-top">
        <div class="wave-hero-copy">
          <div class="wave-title-row">
            <span class="wave-orb" aria-hidden="true"><span></span><span></span><span></span><span></span></span>
            <div class="wave-title">Моя волна</div>
            <span class="wave-source-badge">${sourcePl ? `По плейлисту «${esc(sourcePl.title)}»` : 'По всей медиатеке'}</span>
          </div>
          <p class="wave-desc">Живой поток, который подстраивается под характер, язык и соотношение знакомых треков и открытий.</p>
        </div>
        <button type="button" class="btn btn-primary btn-wave-play btn-icon-lead" data-ui="play-wave" ${state.isBuildingWave ? 'disabled' : ''}>
          ${state.isBuildingWave ? `<span class="spinner" style="border-color:#090C11;border-top-color:transparent;" aria-hidden="true"></span>` : icons.play(17)}
          <span>${state.isBuildingWave ? 'Собираем…' : 'Запустить'}</span>
        </button>
      </div>

      <div class="wave-controls-grid">
        <div class="wave-control-group">
          <span class="wave-group-label">Характер</span>
          <div class="chip-row" role="group" aria-label="Характер волны">
            ${WAVE_MOODS.map(m => `
              <button
                type="button"
                class="chip ${wave.mood === m.id ? 'active' : ''}"
                data-ui="wave-mood"
                data-mood="${m.id}"
                aria-pressed="${wave.mood === m.id ? 'true' : 'false'}"
              >${esc(m.label)}</button>
            `).join('')}
          </div>
        </div>

        <div class="wave-control-split">
          <div class="wave-control-group">
            <span class="wave-group-label">Знакомость</span>
            <div class="chip-row" role="group" aria-label="Новизна">
              ${WAVE_NOVELTY_OPTIONS.map(n => `
                <button
                  type="button"
                  class="chip ${wave.novelty === n.id ? 'active' : ''}"
                  data-ui="wave-novelty"
                  data-val="${n.id}"
                  aria-pressed="${wave.novelty === n.id ? 'true' : 'false'}"
                >${esc(n.label)}</button>
              `).join('')}
            </div>
          </div>

          <div class="wave-control-group">
            <span class="wave-group-label">Язык и фильтр</span>
            <div class="chip-row" role="group" aria-label="Язык треков">
              ${WAVE_LANG_OPTIONS.map(l => `
                <button
                  type="button"
                  class="chip ${wave.language === l.id ? 'active' : ''}"
                  data-ui="wave-lang"
                  data-val="${l.id}"
                  aria-pressed="${wave.language === l.id ? 'true' : 'false'}"
                >${esc(l.label)}</button>
              `).join('')}
              <button
                type="button"
                class="chip ${wave.excludeLiked ? 'active' : ''}"
                data-ui="wave-exclude-liked"
                aria-pressed="${wave.excludeLiked ? 'true' : 'false'}"
              >Не включать лайкнутые</button>
            </div>
          </div>

          <div class="wave-control-group wave-source-group">
            <span class="wave-group-label">Основа волны</span>
            <div class="chip-row" role="group" aria-label="Основа волны">
              <button type="button" class="chip ${!wave.sourcePlaylistId ? 'active' : ''}" data-ui="wave-source" data-val="" aria-pressed="${!wave.sourcePlaylistId ? 'true' : 'false'}">Вся медиатека</button>
              <button type="button" class="chip ${wave.sourcePlaylistId === '__LIKED__' ? 'active' : ''}" data-ui="wave-source" data-val="__LIKED__" aria-pressed="${wave.sourcePlaylistId === '__LIKED__' ? 'true' : 'false'}">Мне нравится (${state.likedTracks.length})</button>
              ${state.playlists.slice(0, 8).map(p => `
                <button type="button" class="chip ${wave.sourcePlaylistId === p.id ? 'active' : ''}" data-ui="wave-source" data-val="${esc(p.id)}" aria-pressed="${wave.sourcePlaylistId === p.id ? 'true' : 'false'}">${esc(p.title)} (${p.trackCount})</button>
              `).join('')}
            </div>
          </div>
        </div>
      </div>
    </section>

    ${wavePlaylists.length ? `
      <div class="section-heading"><h2>Волна по вашим плейлистам</h2></div>
      <div class="wave-pl-strip">
        ${wavePlaylists.map(p => `
          <button
            type="button"
            class="wave-pl-card ${wave.sourcePlaylistId === p.id ? 'active' : ''}"
            data-ui="play-playlist-wave"
            data-pl-id="${esc(p.id)}"
          >
            <span class="wave-pl-thumb">${renderPlaylistCover(p, !!p.isLiked, 20)}</span>
            <span class="wave-pl-info">
              <span class="wave-pl-title">${esc(p.title)}</span>
              <span class="wave-pl-sub">Волна · ${p.trackCount} треков</span>
            </span>
            <span class="wave-pl-go" aria-hidden="true">${icons.waves(16)}</span>
          </button>
        `).join('')}
      </div>
    ` : ''}

    <div class="section-heading"><h2>Подборки</h2></div>
    <div class="mix-grid">
      ${HOME_MIXES.map(m => `
        <button type="button" class="mix-card" style="--mix-color:${m.color}" data-ui="play-mix" data-query="${esc(m.query)}" data-title="${esc(m.title)}">
          <span class="mix-card-head">
            <span class="mix-card-dot" aria-hidden="true"></span>
            <span class="mix-card-play" aria-hidden="true">${icons.play(14)}</span>
          </span>
          <span class="mix-card-title">${esc(m.title)}</span>
          <span class="mix-card-sub">${esc(m.sub)}</span>
        </button>
      `).join('')}
    </div>

    ${state.recentTracks.length ? `
      <div class="section-heading"><h2>Недавно слушали</h2></div>
      ${renderTrackList(state.recentTracks.slice(0, 8), { ...ctx, listKey: 'recent' })}
    ` : ''}

    <div class="section-heading">
      <h2>Чарт</h2>
      ${state.isLoadingChart ? `<span class="loading-pill"><span class="spinner" aria-hidden="true"></span>Загружаем…</span>` : ''}
    </div>
    ${renderTrackList(state.chartTracks, { ...ctx, listKey: 'chart' })}
  `;
}

export function renderSearchResultsHtml(state, ctx) {
  const s = state.search;
  const shazam = !!s.lyricsShazamMode;
  if (!s.query.trim()) {
    return `
      <div class="section-heading"><h2>${shazam ? 'Примеры фраз из песен' : 'Часто ищут'}</h2></div>
      <div class="chip-row">
        ${(shazam ? ['пятница тринадцатое', 'привет милый что с твоим голосом', 'I wanna be yours', 'снег кружится'] : QUICK_SEARCH_CHIPS).map(c => `<button type="button" class="chip" data-ui="quick-chip" data-q="${esc(c)}">${esc(c)}</button>`).join('')}
      </div>
    `;
  }
  if (shazam) {
    return `
      <div class="section-heading">
        <h2>Совпадения по тексту</h2>
        ${s.isSearchingLyrics ? `<span class="loading-pill"><span class="spinner" aria-hidden="true"></span>Распознаём…</span>` : ''}
      </div>
      ${s.isSearchingLyrics && !(s.lyricsHits || []).length
        ? `<div class="empty-state-card">Ищем песню по строчке…</div>`
        : !(s.lyricsHits || []).length
          ? `<div class="empty-state-card">По этой фразе совпадений не найдено. Попробуйте другую строчку.</div>`
          : `
            <div class="shazam-hits-grid">
              ${(s.lyricsHits || []).map((h, i) => `
                <div class="shazam-hit-card" data-shazam-idx="${i}">
                  <div class="shazam-quote">«${esc(h.matchedLine || s.query)}»</div>
                  <div class="shazam-meta">
                    <img src="${esc(coverSrc(h.coverUrl, PLACEHOLDER))}" alt="" class="shazam-cover content-image" onerror="this.src='${PLACEHOLDER}'" />
                    <div style="min-width:0;flex:1;">
                      <div class="track-title">${esc(h.title)}</div>
                      <div class="track-artist artist-link" data-open-artist="${esc(h.artist)}">${esc(h.artist)}</div>
                    </div>
                    <span class="source-badge">${esc(h.source || 'Shazam')}</span>
                    <button type="button" class="btn btn-primary btn-sm" data-ui="play-shazam" data-idx="${i}">${icons.play(13)}<span>Слушать</span></button>
                  </div>
                </div>
              `).join('')}
            </div>
          `}
    `;
  }
  return `
    ${s.localResults.length ? `
      <div class="section-heading"><h2>На диске и в офлайне (${s.localResults.length})</h2></div>
      ${renderTrackList(s.localResults, { ...ctx, listKey: 'search_local' })}
    ` : ''}

    <div class="section-heading">
      <h2>Онлайн · Яндекс · Hitmo · YouTube · SoundCloud · Saavn · Audius</h2>
      ${(s.isSearchingOnline || s.isLoadingMore) ? `<span class="loading-pill"><span class="spinner" aria-hidden="true"></span>${s.onlineResults.length ? 'Догружаем…' : 'Ищем…'}</span>` : ''}
    </div>
    ${s.isSearchingOnline && !s.onlineResults.length
      ? `<div class="empty-state-card">Ищем по источникам…</div>`
      : renderTrackList(s.onlineResults, { ...ctx, listKey: 'search_online' })}
  `;
}

export function renderSearchView(state, ctx) {
  const s = state.search;
  const shazam = !!s.lyricsShazamMode;
  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Поиск</h1>
        <p class="page-subtitle">${shazam ? 'Шазам по тексту или примерной фразе (Deezer + NetEase + YouTube + LRCLIB)' : 'Локальные файлы на диске и 6 онлайн-источников'}</p>
      </div>
      <div class="chip-row" style="margin:0;">
        <button type="button" class="chip ${!shazam ? 'active' : ''}" data-ui="set-search-mode" data-mode="tracks">Треки</button>
        <button type="button" class="chip ${shazam ? 'active' : ''}" data-ui="set-search-mode" data-mode="lyrics">По тексту (Шазам)</button>
      </div>
    </div>

    <div class="search-input-wrap">
      <label for="search-page-input" class="visually-hidden">Поиск трека, исполнителя или фразы из текста</label>
      ${icons.search(18)}
      <input id="search-page-input" class="search-input" type="search" placeholder="${shazam ? 'Введите строчку или примерный текст песни…' : 'Исполнитель, трек или альбом…'}" value="${esc(s.query)}" autocomplete="off" />
      <button type="button" id="btn-clear-search-page" class="icon-btn-sm ${s.query ? '' : 'hidden'}" data-ui="clear-search" aria-label="Очистить поиск">${icons.close(14)}</button>
    </div>

    <div id="search-results-region">
      ${renderSearchResultsHtml(state, ctx)}
    </div>
  `;
}

export function renderArtistView(state, ctx) {
  const ap = state.artistProfile || {};
  if (ap.loading) {
    return `
      <div class="page-header">
        <button type="button" class="btn btn-ghost btn-sm" data-ui="close-artist">← Назад</button>
        <h1 class="page-title">${esc(ap.name || 'Артист')}</h1>
      </div>
      <div class="empty-state-card"><span class="spinner" aria-hidden="true"></span> Загружаем профиль артиста…</div>
    `;
  }
  if (ap.error || !ap.data) {
    return `
      <div class="page-header">
        <button type="button" class="btn btn-ghost btn-sm" data-ui="close-artist">← Назад</button>
        <h1 class="page-title">${esc(ap.name || 'Артист')}</h1>
      </div>
      <div class="empty-state-card">${esc(ap.error || 'Не удалось загрузить данные артиста')}</div>
    `;
  }
  const p = ap.data;
  return `
    <div class="artist-hero">
      <button type="button" class="btn btn-ghost btn-sm" data-ui="close-artist" style="margin-bottom:14px;">← Назад</button>
      <div class="artist-hero-row">
        <img src="${esc(coverSrc(p.avatarUrl, PLACEHOLDER))}" alt="" class="artist-hero-avatar content-image" onerror="this.src='${PLACEHOLDER}'" />
        <div>
          <span class="source-badge">Исполнитель</span>
          <h1 class="page-title" style="margin-top:6px;">${esc(p.name)}</h1>
          <p class="page-subtitle">${p.topTracks.length} треков · ${p.albums.length} альбомов</p>
          <div class="chip-row" style="margin-top:12px;">
            <button type="button" class="btn btn-primary" data-ui="artist-play-all">${icons.play(15)}<span>Слушать</span></button>
            <button type="button" class="btn btn-ghost" data-ui="artist-shuffle">Микс</button>
            <button type="button" class="btn btn-ghost" data-ui="artist-wave">${icons.waves(15)}<span>Волна</span></button>
          </div>
        </div>
      </div>
    </div>

    ${p.albums.length ? `
      <div class="section-heading"><h2>Альбомы и релизы</h2></div>
      <div class="h-scroll-row">
        ${p.albums.map((alb, i) => `
          <button type="button" class="mix-card artist-album-card" data-ui="play-artist-album" data-idx="${i}">
            <img src="${esc(coverSrc(alb.coverUrl, PLACEHOLDER))}" alt="" class="mix-cover content-image" onerror="this.src='${PLACEHOLDER}'" />
            <div class="mix-title">${esc(alb.title)}</div>
            <div class="mix-sub">${alb.tracks.length} треков</div>
          </button>
        `).join('')}
      </div>
    ` : ''}

    ${p.relatedArtists.length ? `
      <div class="section-heading"><h2>Совместные и похожие</h2></div>
      <div class="chip-row">
        ${p.relatedArtists.map(ra => `<button type="button" class="chip" data-open-artist="${esc(ra)}">${esc(ra)}</button>`).join('')}
      </div>
    ` : ''}

    <div class="section-heading"><h2>Популярные треки</h2></div>
    ${renderTrackList(p.topTracks, { ...ctx, listKey: 'artist_top' })}
  `;
}

export function renderLibraryView(state, ctx) {
  if (state.selectedPlaylistId) {
    const isLiked = state.selectedPlaylistId === '__LIKED__';
    const pl = isLiked
      ? { id: '__LIKED__', title: 'Мне нравится', description: 'Любимые треки' }
      : state.playlists.find(p => p.id === state.selectedPlaylistId);
    const tracks = isLiked ? state.likedTracks : state.selectedPlaylistTracks;

    const offlineCount = tracks.filter(t => !!t.localFilePath).length;
    const allOffline = tracks.length > 0 && offlineCount === tracks.length;
    const plDl = state.playlistDownload;
    const isDownloadingThis = plDl && plDl.active && plDl.playlistId === state.selectedPlaylistId;

    return `
      <div class="back-row">
        <button type="button" class="btn btn-sm btn-icon-lead" data-ui="close-playlist">
          ${icons.arrowLeft(15)}
          <span>К коллекции</span>
        </button>
      </div>
      <div class="glass-card pl-detail-hero">
        <div class="pl-hero-cover">
          ${renderPlaylistCover(pl, isLiked, 40)}
        </div>
        <div class="pl-hero-meta">
          <h1 class="page-title">${esc(pl?.title || 'Плейлист')}</h1>
          <p class="page-subtitle">${pl?.description ? `${esc(pl.description)} · ` : ''}${tracks.length} треков${offlineCount ? ` · в офлайне ${offlineCount}` : ''}</p>
          <div class="pl-hero-actions">
            <button type="button" class="btn btn-primary btn-sm btn-icon-lead" data-ui="play-current-playlist">
              ${icons.play(15)}
              <span>Слушать</span>
            </button>
            <button type="button" class="btn btn-sm btn-icon-lead" data-ui="play-playlist-wave" data-pl-id="${esc(state.selectedPlaylistId)}">
              ${icons.waves(15)}
              <span>Моя волна</span>
            </button>
            ${isDownloadingThis ? `
              <button type="button" class="btn btn-sm btn-danger btn-icon-lead" data-ui="cancel-playlist-download">
                <span class="spinner" aria-hidden="true"></span>
                <span>Скачано ${plDl.completed}/${plDl.total} · Стоп</span>
              </button>
            ` : `
              <button type="button" class="btn btn-sm btn-icon-lead" data-ui="download-playlist" data-pl-id="${esc(state.selectedPlaylistId)}" ${(!tracks.length || allOffline) ? 'disabled' : ''}>
                ${allOffline ? icons.check(15) : icons.download(15)}
                <span>${allOffline ? 'Всё в офлайне' : 'Скачать всё'}</span>
              </button>
            `}
            <button type="button" class="btn btn-sm btn-icon-lead" data-ui="toggle-select-mode" aria-pressed="${state.selectionMode ? 'true' : 'false'}">
              ${state.selectionMode ? icons.close(15) : icons.checkSquare(false, 15)}
              <span>${state.selectionMode ? 'Готово' : 'Выбрать'}</span>
            </button>
            <button type="button" class="btn btn-sm btn-icon-lead" data-ui="share-playlist" data-pl-id="${esc(state.selectedPlaylistId)}">
              ${icons.importLink(15)}
              <span>Поделиться</span>
            </button>
            ${!isLiked && pl ? `
              <button type="button" class="btn btn-sm btn-icon-lead" data-ui="clone-playlist" data-pl-id="${esc(pl.id)}">
                ${icons.copy(15)}
                <span>Копировать</span>
              </button>
              <button type="button" class="btn btn-sm btn-icon-lead" data-ui="customize-playlist" data-pl-id="${esc(pl.id)}">
                ${icons.edit(15)}
                <span>Оформление</span>
              </button>
              <button type="button" class="btn btn-sm btn-danger btn-icon-lead" data-ui="delete-playlist" data-pl-id="${esc(pl.id)}">
                ${icons.trash(15)}
                <span>Удалить</span>
              </button>
            ` : ''}
          </div>
        </div>
      </div>

      ${state.selectionMode ? `
        <div class="selection-bar">
          <div><strong>Выбрано: ${state.selectedIds.size}</strong> · порядок 1 → 2 → 3 сохранится</div>
          <div class="header-actions">
            <button type="button" class="btn btn-sm" data-ui="select-all-pl">Выбрать все</button>
            <button type="button" class="btn btn-primary btn-sm" data-ui="transfer-selected">В плейлист</button>
            ${!isLiked && pl ? `<button type="button" class="btn btn-sm btn-danger" data-ui="remove-selected">Убрать</button>` : ''}
          </div>
        </div>
      ` : ''}

      ${renderTrackList(tracks, { ...ctx, listKey: 'playlist_detail', selectionMode: state.selectionMode, selectedIds: state.selectedIds })}
    `;
  }

  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Коллекция</h1>
        <p class="page-subtitle">Плейлисты Яндекс Музыки, импорт и ваши подборки · ПКМ для быстрых действий</p>
      </div>
      <div class="header-actions">
        ${state.session.isYandexConnected
          ? `<button type="button" class="btn btn-sm btn-icon-lead" data-ui="sync-yandex">${icons.refresh(15)}<span>${state.syncStatus ? esc(state.syncStatus) : 'Синхронизировать'}</span></button>`
          : `<button type="button" class="btn btn-sm" data-ui="open-yandex-modal">Подключить Яндекс</button>`}
        <button type="button" class="btn btn-primary btn-sm btn-icon-lead" data-ui="new-playlist">
          ${icons.plus(15)}
          <span>Плейлист</span>
        </button>
      </div>
    </div>

    <div class="playlist-grid">
      <button type="button" class="playlist-card" data-ui="open-playlist" data-pl-id="__LIKED__" data-context-pl="__LIKED__">
        <span class="playlist-cover-box">
          ${renderPlaylistCover(null, true, 34)}
        </span>
        <span class="track-title">Мне нравится</span>
        <span class="track-artist">${state.likedTracks.length} треков</span>
      </button>
      ${state.playlists.map(p => `
        <button type="button" class="playlist-card" data-ui="open-playlist" data-pl-id="${esc(p.id)}" data-context-pl="${esc(p.id)}">
          <span class="playlist-cover-box" style="${p.customAccentHex ? `--pl-accent:${esc(p.customAccentHex)};` : ''}">
            ${renderPlaylistCover(p, false, 32)}
          </span>
          <span class="track-title">${esc(p.title)}</span>
          <span class="track-artist">${p.trackCount} треков${p.offlineCount === p.trackCount && p.trackCount > 0 ? ' · Офлайн' : ''} · ${esc(p.sourceService || 'LOCAL')}</span>
        </button>
      `).join('')}
    </div>
  `;
}

export function renderOfflineAndLocalView(state, ctx) {
  const stats = state.storageStats || {};
  const folders = state.settings.localMusicFolders || [];
  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Диск и офлайн</h1>
        <p class="page-subtitle">Локальные файлы MP3, FLAC, OGG, WAV, M4A, OPUS и кэш без интернета</p>
      </div>
      <div class="header-actions">
        <button type="button" class="btn btn-primary btn-sm btn-icon-lead" data-ui="add-local-folder">
          ${icons.folderPlus(15)}
          <span>Добавить папку</span>
        </button>
        <button type="button" class="btn btn-sm btn-icon-lead" data-ui="rescan-folders">
          ${icons.refresh(15)}
          <span>Пересканировать</span>
        </button>
      </div>
    </div>

    <div class="glass-card section-card">
      <div class="setting-row">
        <div>
          <label for="setting-offline-only" class="setting-label">Только офлайн</label>
          <div class="setting-desc">Отключает онлайн-потоки и играет только файлы с диска и кэш</div>
        </div>
        <label class="switch">
          <input id="setting-offline-only" type="checkbox" data-setting="offlineModeOnly" ${state.settings.offlineModeOnly ? 'checked' : ''} />
          <span class="switch-track"></span>
        </label>
      </div>
      <div class="setting-row">
        <div>
          <div class="setting-label">Хранилище</div>
          <div class="setting-desc">Скачано: ${stats.downloadedCount || 0} (${formatBytes(stats.audioBytes)}) · На диске: ${stats.localLibraryCount || 0} · Текстов: ${stats.lyricsCount || 0}</div>
        </div>
        <div class="header-actions">
          <button type="button" class="btn btn-sm" data-ui="clear-lyrics-cache">Очистить тексты</button>
          <button type="button" class="btn btn-sm btn-danger" data-ui="clear-all-downloads">Очистить загрузки</button>
        </div>
      </div>
      <div class="setting-row">
        <div style="width:100%;">
          <div class="setting-label">Папки с музыкой ${state.localScanText ? `<span class="loading-pill" style="margin-left:8px;">${esc(state.localScanText)}</span>` : ''}</div>
          ${folders.length ? `
            <div class="folder-list">
              ${folders.map(f => `
                <div class="folder-row">
                  <span class="mono-time folder-path">${esc(f)}</span>
                  <button type="button" class="btn btn-sm btn-danger" data-ui="remove-local-folder" data-folder="${esc(f)}">Убрать</button>
                </div>
              `).join('')}
            </div>
          ` : `<div class="setting-desc" style="margin-top:6px;">Папки не добавлены. Выберите каталог вроде ~/Music.</div>`}
        </div>
      </div>
    </div>

    <div class="section-heading"><h2>Скачанные (${state.downloadedTracks.length})</h2></div>
    ${renderTrackList(state.downloadedTracks, { ...ctx, listKey: 'downloaded' })}

    <div class="section-heading"><h2>На диске (${state.localTracks.length})</h2></div>
    ${renderTrackList(state.localTracks, { ...ctx, listKey: 'local_disk' })}
  `;
}

export function renderEqualizerView(state) {
  const eq = state.settings.equalizer || { enabled: false, preset: 'FLAT', bandGainsDb: [0, 0, 0, 0, 0], bassBoostStrength: 0 };
  const bassPct = Math.round((eq.bassBoostStrength || 0) * 100);
  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Эквалайзер</h1>
        <p class="page-subtitle">5-полосный фильтр Web Audio и усиление низких частот</p>
      </div>
      <button type="button" class="btn btn-sm" data-ui="eq-reset">Сбросить</button>
    </div>

    <div class="glass-card eq-card">
      <div class="setting-row">
        <div>
          <label for="eq-enabled-toggle" class="setting-label">Включить эквалайзер</label>
          <div class="setting-desc">Применяется к онлайн-потокам и локальным файлам</div>
        </div>
        <label class="switch">
          <input type="checkbox" id="eq-enabled-toggle" ${eq.enabled ? 'checked' : ''} />
          <span class="switch-track"></span>
        </label>
      </div>

      <div class="eq-presets-block">
        <div class="setting-label" style="margin-bottom:10px;">Пресеты</div>
        <div class="chip-row">
          ${Object.entries(EQ_PRESETS).map(([key, p]) => `
            <button
              type="button"
              class="chip ${eq.preset === key ? 'active' : ''}"
              data-ui="eq-preset"
              data-preset="${key}"
              aria-pressed="${eq.preset === key ? 'true' : 'false'}"
            >${esc(p.label)}</button>
          `).join('')}
        </div>
      </div>

      <div class="eq-sliders-grid">
        ${EQ_BANDS.map((band, i) => {
          const val = Number(eq.bandGainsDb?.[i] || 0);
          return `
            <div class="eq-band-col">
              <span class="eq-db-val" id="eq-val-${i}">${val > 0 ? '+' : ''}${val.toFixed(1)} дБ</span>
              <input
                type="range"
                id="eq-band-${i}"
                class="eq-slider-vertical"
                min="-12"
                max="12"
                step="0.5"
                value="${val}"
                data-eq-band="${i}"
                aria-label="Полоса ${band.label}"
              />
              <label for="eq-band-${i}" class="eq-freq-label">${band.label}</label>
            </div>`;
        }).join('')}
      </div>

      <div class="setting-row">
        <div style="flex:1;">
          <label for="eq-bass-slider" class="setting-label">Усиление баса · 95 Гц</label>
          <div class="setting-desc" id="eq-bass-label">Уровень: ${bassPct}%</div>
        </div>
        <input
          id="eq-bass-slider"
          class="range-slider eq-bass-range"
          type="range"
          min="0"
          max="100"
          value="${bassPct}"
          style="--slider-progress:${bassPct}%;"
        />
      </div>
    </div>
  `;
}

export function renderImportView(state) {
  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Импорт</h1>
        <p class="page-subtitle">Spotify, SoundCloud, YouTube Music, Deezer и Яндекс Музыка с сохранением порядка</p>
      </div>
    </div>

    <div class="glass-card import-card">
      <label for="import-url-input" class="setting-label" style="display:block;margin-bottom:6px;">Публичная ссылка</label>
      <div class="setting-desc" style="margin-bottom:14px;">Вставьте ссылку на плейлист, альбом или трек — порядок треков 1 → 2 → 3 сохранится.</div>
      <div class="import-row">
        <input id="import-url-input" class="text-input" type="url" placeholder="https://open.spotify.com/playlist/… или music.yandex.ru/playlists/…" value="${esc(state.importUrl || '')}" />
        <button type="button" class="btn btn-primary" data-ui="run-import" ${state.isImporting ? 'disabled' : ''}>${state.isImporting ? 'Импорт…' : 'Импортировать'}</button>
      </div>
      ${state.importMessage ? `<p class="import-msg">${esc(state.importMessage)}</p>` : ''}
    </div>

    <div class="glass-card import-card">
      <div class="setting-row">
        <div>
          <div class="setting-label">Импорт из файла (.qwsturs.json)</div>
          <div class="setting-desc">Загрузите сохранённый плейлист из файла — все треки сразу добавятся в Коллекцию</div>
        </div>
        <button type="button" class="btn btn-sm" data-ui="import-file">Выбрать файл</button>
      </div>
    </div>

    <div class="glass-card import-card">
      <div class="setting-row">
        <div>
          <div class="setting-label">Яндекс Музыка</div>
          <div class="setting-desc">${state.session.isYandexConnected ? `Подключён: ${esc(state.session.displayName || state.session.login || 'Аккаунт')}` : 'Синхронизация лайков, плейлистов и текстов LRC'}</div>
        </div>
        <div class="header-actions">
          ${state.session.isYandexConnected
            ? `<button type="button" class="btn btn-sm" data-ui="sync-yandex">Синхронизировать</button><button type="button" class="btn btn-sm btn-danger" data-ui="disconnect-yandex">Выйти</button>`
            : `<button type="button" class="btn btn-primary btn-sm" data-ui="open-yandex-modal">Войти</button>`}
        </div>
      </div>
    </div>
  `;
}

export function renderSettingsView(state) {
  const s = state.settings;
  const curScale = Number(s.uiScale || 1.0);
  const hiddenSet = new Set(Array.isArray(s.hiddenPlayerElements) ? s.hiddenPlayerElements : []);
  const winW = Number(state.windowSize?.width || s.windowBounds?.width || 1280);
  const winH = Number(state.windowSize?.height || s.windowBounds?.height || 820);
  return `
    <div class="page-header">
      <div>
        <h1 class="page-title">Настройки</h1>
        <p class="page-subtitle">Масштаб, размер окна, кастомизация плеера, звук и система</p>
      </div>
    </div>

    <div class="settings-grid">
      <div class="glass-card">
        <div class="setting-label">Масштаб и размер окна</div>
        <div class="setting-row" style="margin-top:8px;">
          <div>
            <div class="setting-label">Размер окна (расширение)</div>
            <div class="setting-desc">Можно тянуть за любой край окна или задать точный размер</div>
          </div>
          <div style="display:flex;flex-direction:column;align-items:flex-end;gap:8px;">
            <div class="chip-row">
              ${WINDOW_SIZE_PRESETS.map(p => `
                <button
                  type="button"
                  class="chip ${Math.abs(winW - p.width) <= 24 && Math.abs(winH - p.height) <= 24 ? 'active' : ''}"
                  data-ui="set-window-preset"
                  data-w="${p.width}"
                  data-h="${p.height}"
                >${esc(p.label)}</button>
              `).join('')}
            </div>
            <div class="header-actions" style="align-items:center;">
              <input id="win-width-input" type="number" min="460" max="3840" class="text-input win-dim-input" value="${winW}" aria-label="Ширина окна" />
              <span style="opacity:0.6;">×</span>
              <input id="win-height-input" type="number" min="500" max="2160" class="text-input win-dim-input" value="${winH}" aria-label="Высота окна" />
              <button type="button" class="btn btn-sm" data-ui="apply-window-size">Применить</button>
            </div>
          </div>
        </div>
        <div class="setting-row">
          <div>
            <div class="setting-label">Масштаб интерфейса</div>
            <div class="setting-desc">Размер всех элементов и шрифтов (Ctrl + / - / 0)</div>
          </div>
          <div class="chip-row">
            ${UI_SCALE_OPTIONS.map(opt => `
              <button
                type="button"
                class="chip ${Math.abs(curScale - opt.val) < 0.02 ? 'active' : ''}"
                data-ui="set-ui-scale"
                data-val="${opt.val}"
                aria-pressed="${Math.abs(curScale - opt.val) < 0.02 ? 'true' : 'false'}"
              >${opt.label}</button>
            `).join('')}
          </div>
        </div>

        <div class="setting-row">
          <div>
            <div class="setting-label">Плотность списка треков</div>
            <div class="setting-desc">Высота строк и отступы между композициями</div>
          </div>
          <div class="chip-row">
            ${LIST_DENSITY_OPTIONS.map(opt => `
              <button
                type="button"
                class="chip ${(s.listDensity || 'normal') === opt.id ? 'active' : ''}"
                data-ui="set-density"
                data-val="${opt.id}"
                aria-pressed="${(s.listDensity || 'normal') === opt.id ? 'true' : 'false'}"
              >${esc(opt.label)}</button>
            `).join('')}
          </div>
        </div>

        <div class="setting-row">
          <div>
            <div class="setting-label">Скругление углов</div>
            <div class="setting-desc">Геометрия карточек, кнопок и обложек</div>
          </div>
          <div class="chip-row">
            ${CORNER_STYLE_OPTIONS.map(opt => `
              <button
                type="button"
                class="chip ${(s.cornerStyle || 'rounded') === opt.id ? 'active' : ''}"
                data-ui="set-corners"
                data-val="${opt.id}"
                aria-pressed="${(s.cornerStyle || 'rounded') === opt.id ? 'true' : 'false'}"
              >${esc(opt.label)}</button>
            `).join('')}
          </div>
        </div>

        <div class="setting-row">
          <div>
            <div class="setting-label">Стиль анимаций</div>
            <div class="setting-desc">Физика переходов, меню и полноэкранного плеера</div>
          </div>
          <div class="chip-row">
            ${ANIMATION_STYLE_OPTIONS.map(opt => `
              <button
                type="button"
                class="chip ${(s.animationStyle || 'LIQUID_SPRING') === opt.id ? 'active' : ''}"
                data-ui="set-animation-style"
                data-val="${opt.id}"
                aria-pressed="${(s.animationStyle || 'LIQUID_SPRING') === opt.id ? 'true' : 'false'}"
              >${esc(opt.label)}</button>
            `).join('')}
          </div>
        </div>
      </div>

      <div class="glass-card">
        <div class="setting-row" style="border-top:none;padding-top:0;">
          <div>
            <div class="setting-label">Кнопки полноэкранного плеера</div>
            <div class="setting-desc">Отключайте лишние элементы или настройте их прямо в плеере через кнопку «Кастомизация»</div>
          </div>
          <div class="header-actions">
            ${hiddenSet.size ? `<button type="button" class="btn btn-sm" data-ui="reset-player-custom">Показать все</button>` : ''}
            <button type="button" class="btn btn-primary btn-sm" data-ui="open-fs-customizer">Открыть редактор</button>
          </div>
        </div>
        <div class="chip-row" style="margin-top:8px;">
          ${PLAYER_CUSTOM_ITEMS.map(item => {
            const visible = !hiddenSet.has(item.id);
            return `
              <button
                type="button"
                class="chip ${visible ? 'active' : ''}"
                data-ui="toggle-player-item"
                data-item-id="${esc(item.id)}"
                aria-pressed="${visible ? 'true' : 'false'}"
              >${esc(item.label)}</button>
            `;
          }).join('')}
        </div>
      </div>

      <div class="glass-card">
        <div class="setting-label">Цветовая тема</div>
        <div class="theme-swatches">
          ${THEME_PRESETS.map(t => `
            <button
              type="button"
              class="theme-swatch ${s.themePreset === t.id && !s.customAccentHex ? 'active' : ''}"
              data-ui="set-theme"
              data-val="${t.id}"
              aria-pressed="${s.themePreset === t.id && !s.customAccentHex ? 'true' : 'false'}"
            >
              <span class="swatch-dot" style="background:${t.accent}" aria-hidden="true"></span>
              <span class="swatch-label">${esc(t.label)}</span>
            </button>
          `).join('')}
        </div>

        <div class="setting-row" style="margin-top:12px;">
          <div>
            <label for="setting-dynamic-accent" class="setting-label">Цвет под обложку трека</label>
            <div class="setting-desc">Подстраивает акцент и свечение фона под текущий трек</div>
          </div>
          <label class="switch">
            <input id="setting-dynamic-accent" type="checkbox" data-setting="dynamicCoverAccent" ${s.dynamicCoverAccent !== false ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>

        <div class="setting-row">
          <div>
            <label for="setting-cover-everywhere" class="setting-label">Цвет обложки везде</label>
            <div class="setting-desc">Окрашивает фон интерфейса и мини-плеер оттенками текущей обложки</div>
          </div>
          <label class="switch">
            <input id="setting-cover-everywhere" type="checkbox" data-setting="coverColorEverywhere" ${s.coverColorEverywhere ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>

        <div class="setting-row">
          <div>
            <label for="custom-accent-picker" class="setting-label">Свой акцент</label>
            <div class="setting-desc">Произвольный цвет элементов (перекрывает автоцвет)</div>
          </div>
          <div class="header-actions" style="align-items:center;">
            <input id="custom-accent-picker" type="color" class="accent-color-input" value="${esc(s.customAccentHex || '#7CC4FA')}" />
            ${s.customAccentHex ? `<button type="button" class="btn btn-sm" data-ui="reset-accent">Сброс</button>` : ''}
          </div>
        </div>

        <div class="setting-row">
          <div>
            <div class="setting-label">Поверхности</div>
            <div class="setting-desc">Стекло, графит или чистый AMOLED</div>
          </div>
          <div class="chip-row">
            ${SURFACE_STYLES.map(sf => `
              <button
                type="button"
                class="chip ${s.surfaceStyle === sf.id ? 'active' : ''}"
                data-ui="set-surface"
                data-val="${sf.id}"
                aria-pressed="${s.surfaceStyle === sf.id ? 'true' : 'false'}"
              >${esc(sf.label)}</button>
            `).join('')}
          </div>
        </div>

        <div class="setting-row">
          <div>
            <div class="setting-label">Шрифт</div>
          </div>
          <div class="chip-row">
            ${FONT_CHOICES.map(fc => `
              <button
                type="button"
                class="chip ${s.fontChoice === fc.id ? 'active' : ''}"
                data-ui="set-font"
                data-val="${fc.id}"
                aria-pressed="${s.fontChoice === fc.id ? 'true' : 'false'}"
              >${esc(fc.label)}</button>
            `).join('')}
          </div>
        </div>
      </div>

      <div class="glass-card">
        <div class="setting-row">
          <div>
            <label for="setting-uncensored" class="setting-label">Музыка без цензуры (18+)</label>
            <div class="setting-desc">Искать оригиналы без запикивания (приоритет SoundCloud 18+, резерв YouTube / Hitmo) вместо цензурированных версий. Для уже скачанного трека нажмите «18+ для текущего».</div>
          </div>
          <div class="header-actions" style="align-items:center;">
            <button type="button" class="btn btn-sm" data-ui="replace-current-uncensored" title="Заменить текущий трек на оригинал 18+">18+ для текущего</button>
            <label class="switch">
              <input id="setting-uncensored" type="checkbox" data-setting="preferUncensored" ${s.preferUncensored !== false ? 'checked' : ''} />
              <span class="switch-track"></span>
            </label>
          </div>
        </div>
        <div class="setting-row">
          <div>
            <label for="setting-use-yandex-rotor" class="setting-label">Яндекс Ротор и аудиопоток Яндекса</label>
            <div class="setting-desc">Использовать серверный поток Яндекс Музыки в Моей волне и для проигрывания треков. Когда выключено, песни НЕ играют из Яндекса (приоритет SoundCloud 18+).</div>
          </div>
          <label class="switch">
            <input id="setting-use-yandex-rotor" type="checkbox" data-setting="useYandexRotor" ${s.useYandexRotor ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <label for="setting-yt-bypass" class="setting-label">Обход YouTube без VPN (DoH + TLS-фрагментация)</label>
            <div class="setting-desc">Встроенный локальный прокси с DoH 1.1.1.1 и дроблением TLS ClientHello для YouTube-треков без VPN</div>
          </div>
          <label class="switch">
            <input id="setting-yt-bypass" type="checkbox" data-setting="youtubeBypassEnabled" ${s.youtubeBypassEnabled !== false ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <label for="setting-eco-mode" class="setting-label">Эко-режим</label>
            <div class="setting-desc">Отключает размытие и фоновое свечение, ограничивает предзагрузку одним треком</div>
          </div>
          <label class="switch">
            <input id="setting-eco-mode" type="checkbox" data-setting="ecoModeEnabled" ${s.ecoModeEnabled ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <div class="setting-label">Кроссфейд</div>
            <div class="setting-desc">Плавное наложение при переключении треков</div>
          </div>
          <div class="chip-row">
            ${CROSSFADE_OPTIONS.map(sec => `
              <button
                type="button"
                class="chip ${Number(s.crossfadeSec) === sec ? 'active' : ''}"
                data-ui="set-crossfade"
                data-val="${sec}"
                aria-pressed="${Number(s.crossfadeSec) === sec ? 'true' : 'false'}"
              >${sec === 0 ? 'Выключен' : `${sec} сек`}</button>
            `).join('')}
          </div>
        </div>
      </div>

      <div class="glass-card">
        <div class="setting-label">Автоскачивание при лайке</div>
        <div class="setting-desc" style="margin-bottom:10px;">Сохраняет аудиофайл и текст песни в офлайн.</div>
        <div class="chip-row">
          ${AUTO_DL_MODES.map(m => `
            <button
              type="button"
              class="chip ${s.autoDownloadOnLike === m.id ? 'active' : ''}"
              data-ui="set-auto-dl"
              data-val="${m.id}"
              aria-pressed="${s.autoDownloadOnLike === m.id ? 'true' : 'false'}"
            >${esc(m.label)}</button>
          `).join('')}
        </div>
        <div class="setting-row" style="margin-top:14px;">
          <div style="min-width:0;">
            <div class="setting-label">Папка для скачивания треков (MP3 + обложка)</div>
            <div class="setting-desc" style="word-break:break-all;">${esc(s.exportFolder || state.defaultExportFolder || '~/Music/QWave')}</div>
          </div>
          <div class="header-actions" style="flex-shrink:0;">
            <button type="button" class="btn btn-sm" data-ui="pick-export-folder">Выбрать папку</button>
            <button type="button" class="btn btn-sm" data-ui="open-export-folder">Открыть</button>
            ${s.exportFolder ? '<button type="button" class="btn btn-sm" data-ui="reset-export-folder">Сбросить</button>' : ''}
          </div>
        </div>
      </div>

      <div class="glass-card">
        <div class="setting-label" style="margin-bottom:6px;">Сеть и VPN (FlClash)</div>
        <div class="setting-row">
          <div>
            <div class="setting-label">Режим прокси</div>
            <div class="setting-desc">Автоматически находит локальный порт FlClash (127.0.0.1:7890) для Яндекса и зарубежных сервисов</div>
          </div>
          <div class="chip-row">
            <button type="button" class="chip ${(s.proxyMode || 'direct') === 'direct' ? 'active' : ''}" data-ui="set-proxy-mode" data-val="direct" aria-pressed="${(s.proxyMode || 'direct') === 'direct' ? 'true' : 'false'}">Напрямую (в обход VPN)</button>
            <button type="button" class="chip ${s.proxyMode === 'auto' ? 'active' : ''}" data-ui="set-proxy-mode" data-val="auto" aria-pressed="${s.proxyMode === 'auto' ? 'true' : 'false'}">Авто (FlClash)</button>
            <button type="button" class="chip ${s.proxyMode === 'custom' ? 'active' : ''}" data-ui="set-proxy-mode" data-val="custom" aria-pressed="${s.proxyMode === 'custom' ? 'true' : 'false'}">Свой прокси</button>
          </div>
        </div>
        <div class="setting-row">
          <div>
            <label for="proxy-url-input" class="setting-label">Адрес прокси</label>
            <div class="setting-desc">${state.networkStatus?.label ? `Сейчас: ${esc(state.networkStatus.label)}` : 'Например, http://127.0.0.1:7890'}</div>
          </div>
          <div class="header-actions" style="align-items:center;">
            <input id="proxy-url-input" class="text-input" style="width:210px;padding:7px 10px;" value="${esc(s.proxyUrl || 'http://127.0.0.1:7890')}" placeholder="http://127.0.0.1:7890" />
            <button type="button" class="btn btn-sm" data-ui="save-proxy-url">ОК</button>
            <button type="button" class="btn btn-sm" data-ui="test-network">Проверить</button>
          </div>
        </div>
      </div>

      <div class="glass-card">
        <div class="setting-label" style="margin-bottom:6px;">Система и трей</div>
        <div class="setting-row">
          <div>
            <label for="setting-discord-rpc" class="setting-label">Интеграция с Discord (Rich Presence)</label>
            <div class="setting-desc">Показывать текущий трек, обложку и таймер прослушивания в статусе Discord</div>
          </div>
          <label class="switch">
            <input id="setting-discord-rpc" type="checkbox" data-setting="discordRpcEnabled" ${s.discordRpcEnabled !== false ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <label for="setting-discord-tg-btn" class="setting-label">Показывать Telegram автора в Discord</label>
            <div class="setting-desc">Добавляет кнопку «ТГК · @qwstur» в ваш статус прослушивания Discord</div>
          </div>
          <label class="switch">
            <input id="setting-discord-tg-btn" type="checkbox" data-setting="discordRpcShowTelegram" ${s.discordRpcShowTelegram !== false ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <div class="setting-label">Телеграм-канал автора</div>
            <div class="setting-desc">Обновления, релизы и новости — t.me/qwstur</div>
          </div>
          <button type="button" class="btn btn-primary btn-sm" data-ui="open-tg-channel">Открыть ТГК</button>
        </div>
        ${s.secretSettingsUnlocked ? `
          <div class="setting-row">
            <div>
              <label for="setting-airfryer-mode" class="setting-label">Аэрогрильные треки 🔥</label>
              <div class="setting-desc">Добавляет бодрый аэрогрильный вайб и ремиксы в Мою волну</div>
            </div>
            <label class="switch">
              <input id="setting-airfryer-mode" type="checkbox" data-setting="airfryerModeEnabled" ${s.airfryerModeEnabled ? 'checked' : ''} />
              <span class="switch-track"></span>
            </label>
          </div>
          <div class="setting-row">
            <div>
              <label for="setting-block-madkid" class="setting-label">Отключить Madkid / m1kid (Моткид)</label>
              <div class="setting-desc">Полностью убирает все треки Madkid / m1kid и любые фиты с ним из волны и миксов</div>
            </div>
            <label class="switch">
              <input id="setting-block-madkid" type="checkbox" data-setting="blockMadkidEnabled" ${s.blockMadkidEnabled ? 'checked' : ''} />
              <span class="switch-track"></span>
            </label>
          </div>
          <div class="setting-row">
            <div>
              <label for="setting-block-phonk" class="setting-label">Отключить фонки</label>
              <div class="setting-desc">Исключает фонк, дрифт-ремиксы и мемфис-треки из Моей волны</div>
            </div>
            <label class="switch">
              <input id="setting-block-phonk" type="checkbox" data-setting="blockPhonkEnabled" ${s.blockPhonkEnabled ? 'checked' : ''} />
              <span class="switch-track"></span>
            </label>
          </div>
        ` : ''}
        <div class="setting-row">
          <div>
            <label for="setting-notifications" class="setting-label">Уведомления о смене трека</label>
            <div class="setting-desc">Показывать системное уведомление, когда окно свёрнуто</div>
          </div>
          <label class="switch">
            <input id="setting-notifications" type="checkbox" data-setting="desktopNotifications" ${s.desktopNotifications ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <label for="setting-minimize-tray" class="setting-label">Сворачивать в трей при закрытии</label>
            <div class="setting-desc">Воспроизведение продолжается в фоне с поддержкой медиа-клавиш (MPRIS2)</div>
          </div>
          <label class="switch">
            <input id="setting-minimize-tray" type="checkbox" data-setting="minimizeToTray" ${s.minimizeToTray ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <label for="toggle-autostart" class="setting-label">Автозапуск</label>
            <div class="setting-desc">Запускать QWave автоматически при входе в систему</div>
          </div>
          <label class="switch">
            <input type="checkbox" id="toggle-autostart" ${s.autostartEnabled ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <label for="toggle-autostart-min" class="setting-label">Запускать свёрнутым в трей</label>
            <div class="setting-desc">Для тихого старта вместе с системой</div>
          </div>
          <label class="switch">
            <input type="checkbox" id="toggle-autostart-min" ${s.autostartMinimized ? 'checked' : ''} />
            <span class="switch-track"></span>
          </label>
        </div>
      </div>
    </div>
  `;
}

function renderKaraokeLineTokens(line, nextTimeMs, currentTimeMs) {
  if (Array.isArray(line.words) && line.words.length) {
    let curIdx = -1;
    for (let i = 0; i < line.words.length; i++) {
      if (currentTimeMs >= line.words[i].timeMs) curIdx = i;
      else break;
    }
    return line.words.map((w, idx) => {
      const cls = idx < curIdx ? 'kw-done' : idx === curIdx ? 'kw-now' : 'kw-next';
      return `<span class="${cls}">${esc(w.text)}</span>`;
    }).join(' ');
  }
  const tokens = String(line.text || '').split(/\s+/).filter(Boolean);
  if (!tokens.length) return esc(line.text || '');
  const span = Math.max(600, (nextTimeMs || (line.timeMs + 3500)) - line.timeMs);
  const progress = Math.max(0, Math.min(1, (currentTimeMs - line.timeMs) / span));
  const activeWordIdx = Math.min(tokens.length - 1, Math.floor(progress * tokens.length));
  return tokens.map((tok, idx) => {
    const cls = idx < activeWordIdx ? 'kw-done' : idx === activeWordIdx ? 'kw-now' : 'kw-next';
    return `<span class="${cls}">${esc(tok)}</span>`;
  }).join(' ');
}

export function renderLyricsHtml(lyricsState, currentTimeMs, durationMs = 0, isKaraokeMode = false) {
  if (lyricsState.loading) {
    return `<div class="lyrics-loading"><span class="spinner" aria-hidden="true"></span>Ищем текст…</div>`;
  }
  const data = lyricsState.data;
  if (!data) {
    return `<div class="lyrics-empty">Текст для этого трека не найден.<br/><button type="button" class="btn btn-sm btn-icon-lead" style="margin-top:12px;" data-ui="refresh-lyrics">${icons.refresh(14)}<span>Повторить поиск</span></button></div>`;
  }
  if (data.isInstrumental) {
    return `<div class="lyrics-empty">Инструментальная композиция</div>`;
  }
  if (Array.isArray(data.syncedLines) && data.syncedLines.length) {
    let activeIdx = -1;
    for (let i = 0; i < data.syncedLines.length; i++) {
      if (currentTimeMs >= data.syncedLines[i].timeMs - 450) activeIdx = i;
      else break;
    }
    return `<div class="lyrics-stage">${data.syncedLines.map((line, i) => {
      const cls = ['lrc-line'];
      if (i === activeIdx) cls.push('active');
      else if (activeIdx >= 0 && i < activeIdx) cls.push('past');
      if (activeIdx >= 0 && Math.abs(i - activeIdx) === 1) cls.push('near');
      const nextTimeMs = data.syncedLines[i + 1]?.timeMs || (durationMs > line.timeMs ? durationMs : line.timeMs + 3500);
      const innerText = isKaraokeMode && i === activeIdx
        ? renderKaraokeLineTokens(line, nextTimeMs, currentTimeMs)
        : esc(line.text);
      return `<button type="button" class="${cls.join(' ')}" data-lrc-idx="${i}" data-lrc-ms="${line.timeMs}"><span class="lrc-time mono-time">${formatTime(line.timeMs)}</span><span class="lrc-text">${innerText}</span></button>`;
    }).join('')}</div><div class="lyrics-source-note">${isKaraokeMode ? 'Режим караоке · ' : ''}Источник: ${esc(data.source || 'LRCLIB')} · Нажмите на строку для перемотки</div>`;
  }
  const plainLines = String(data.plainLyrics || '').split(/\r?\n/);
  const singableIndices = plainLines
    .map((ln, idx) => ({ ln: ln.trim(), idx }))
    .filter(({ ln }) => ln && !/^\[.*\]$/.test(ln))
    .map(({ idx }) => idx);
  const totalSingable = singableIndices.length;
  const estMap = new Map();
  if (durationMs > 0 && totalSingable > 0) {
    const startMs = durationMs * 0.02;
    const spanMs = Math.max(1000, durationMs * 0.88);
    singableIndices.forEach((rawIdx, order) => {
      const frac = totalSingable === 1 ? 0 : order / (totalSingable - 1);
      estMap.set(rawIdx, Math.round(startMs + spanMs * frac));
    });
  }
  let activePlainIdx = -1;
  if (durationMs > 0 && estMap.size > 0) {
    for (const [rawIdx, estMs] of estMap.entries()) {
      if (currentTimeMs >= estMs - 450) activePlainIdx = rawIdx;
      else break;
    }
  }
  const renderedPlain = plainLines.map((ln, idx) => {
    const t = ln.trim();
    if (!t) return `<div class="plain-lyric-gap" aria-hidden="true"></div>`;
    const estMs = estMap.get(idx);
    if (estMs != null) {
      const cls = ['lrc-line', 'plain-lyric-clickable'];
      if (idx === activePlainIdx) cls.push('active');
      else if (activePlainIdx >= 0 && idx < activePlainIdx) cls.push('past');
      return `<button type="button" class="${cls.join(' ')}" data-lrc-idx="${idx}" data-lrc-ms="${estMs}"><span class="lrc-text">${esc(t)}</span></button>`;
    }
    return `<div class="plain-lyric-header">${esc(t)}</div>`;
  }).join('');
  return `
    <div class="lyrics-stage lyrics-plain-wrap">${renderedPlain}</div>
    <div class="lyrics-plain-meta">
      <span class="lyrics-source-note" style="margin-top:0;">${durationMs > 0 ? 'Нажмите на строку для перехода' : 'Без таймкодов'} · ${esc(data.source || 'Genius')}</span>
      <button type="button" class="btn btn-sm btn-icon-lead" data-ui="refresh-lyrics">${icons.refresh(13)}<span>Точные таймкоды</span></button>
    </div>
  `;
}

export function renderQueueHtml(queue, currentIndex) {
  if (!queue.length) {
    return `<div class="lyrics-empty">Очередь пуста</div>`;
  }
  return queue.map((t, i) => `
    <button type="button" class="queue-row ${i === currentIndex ? 'active' : ''}" data-ui="jump-queue" data-qidx="${i}">
      <span class="mono-time queue-idx">${i === currentIndex ? icons.play(13) : i + 1}</span>
      <img src="${esc(coverSrc(t.coverUrl, PLACEHOLDER))}" alt="" class="queue-cover content-image" onerror="this.src='${PLACEHOLDER}'" />
      <span class="queue-meta">
        <span class="track-title">${esc(t.title)}</span>
        <span class="track-artist">${esc(t.artist)}</span>
      </span>
    </button>
  `).join('');
}

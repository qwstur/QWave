'use strict';

import { DesktopAudioEngine, EQ_PRESETS } from './audioEngine.js';
import {
  PLAYLIST_COVER_PRESETS,
  PLAYLIST_COVER_ICONS,
  WAVE_MOODS,
  UI_SCALE_OPTIONS,
  PLAYER_CUSTOM_ITEMS,
  formatTime,
  esc,
  coverSrc,
  splitArtists
} from './constants.js';
import { icons, renderCoverIcon } from './icons.js';
import { generateWaveTracks, isBlockedMadkidTrack, isBlockedPhonkTrack } from './waveEngine.js';
import {
  renderHomeView,
  renderSearchView,
  renderSearchResultsHtml,
  renderArtistView,
  renderLibraryView,
  renderOfflineAndLocalView,
  renderEqualizerView,
  renderImportView,
  renderSettingsView,
  renderLyricsHtml,
  renderQueueHtml
} from './views.js';

const PLACEHOLDER = '../../assets/placeholder.jpg';
const SPEED_STEPS = [1.0, 1.25, 1.5, 0.85];

const state = {
  view: 'home',
  session: { isYandexConnected: false, isGuestMode: false },
  settings: {},
  playlists: [],
  likedTracks: [],
  recentTracks: [],
  downloadedTracks: [],
  localTracks: [],
  chartTracks: [],
  isLoadingChart: false,
  storageStats: {},
  networkStatus: null,
  selectedPlaylistId: null,
  selectedPlaylistTracks: [],
  selectionMode: false,
  selectedIds: new Set(),
  search: { query: '', localResults: [], onlineResults: [], isSearchingOnline: false, isLoadingMore: false, seq: 0, lyricsShazamMode: false, lyricsHits: [], isSearchingLyrics: false },
  artistProfile: { loading: false, name: '', data: null, error: null, prevView: 'home' },
  downloads: {},
  playlistDownload: null,
  syncStatus: '',
  localScanText: '',
  importUrl: '',
  isImporting: false,
  importMessage: '',
  isBuildingWave: false,
  isExtendingWave: false,
  isWaveMode: false,

  // Playback
  queue: [],
  currentIndex: -1,
  isPlaying: false,
  isResolving: false,
  playAttemptId: 0,
  playbackWatchdogTimer: null,
  lastProgressMs: 0,
  consecutiveStallSkips: 0,
  shuffle: false,
  repeat: 'OFF', // OFF | ALL | ONE
  currentTimeMs: 0,
  durationMs: 0,
  sourceLabel: '',
  fullscreenOpen: false,
  fullscreenCustomizing: false,
  windowSize: null,
  drawerOpen: false,
  drawerTab: 'lyrics',
  karaokeMode: false,
  lastKaraokeUpdateMs: 0,
  videoCanvasUrl: null,
  showAutoClip: false,
  autoClipTimer: null,
  lyrics: { trackId: null, loading: false, data: null },
  lastActiveLrcIdx: -1,
  coverAccentHex: null
};

const listsRegistry = new Map();
let searchDebounceTimer = null;
let seekingActive = false;
let waveformSeeds = Array.from({ length: 64 }, (_, i) => 0.25 + 0.65 * Math.abs(Math.sin(i * 0.42 + 1.1) * Math.cos(i * 0.17)));
let waveAnimFrame = null;
const coverColorCache = new Map();

// -----------------------------------------------------------------------------
// Range Slider Progress & Dominant Cover Color Extraction
// -----------------------------------------------------------------------------
function syncSliderProgress(sliderEl, valueText = null) {
  if (!sliderEl) return;
  const min = Number(sliderEl.min || 0);
  const max = Number(sliderEl.max || 100);
  const val = Number(sliderEl.value || 0);
  const pct = max > min ? Math.max(0, Math.min(100, ((val - min) / (max - min)) * 100)) : 0;
  sliderEl.style.setProperty('--attr-min', String(min));
  sliderEl.style.setProperty('--attr-max', String(max));
  sliderEl.style.setProperty('--control-value', String(val));
  sliderEl.style.setProperty('--slider-progress', `${pct}%`);
  if (valueText !== null) {
    sliderEl.setAttribute('aria-valuetext', valueText);
  }
}

async function extractDominantColor(url) {
  if (!url || url === PLACEHOLDER) return null;
  if (coverColorCache.has(url)) return coverColorCache.get(url);
  try {
    const hex = await window.qwsturs.getCoverDominantColor(url);
    if (hex) {
      coverColorCache.set(url, hex);
      return hex;
    }
  } catch (_) {}
  return null;
}

// -----------------------------------------------------------------------------
// Dual-Deck Audio Engine
// -----------------------------------------------------------------------------
const audio = new DesktopAudioEngine({
  onTimeUpdate: (curMs, durMs) => {
    if (state.isResolving) return;
    const prevDur = state.durationMs;
    state.currentTimeMs = curMs;
    if (durMs > 0) state.durationMs = durMs;
    if (durMs > 0 && Math.abs(durMs - prevDur) > 2500) {
      if (state.lyrics.data && (!state.lyrics.data.syncedLines || !state.lyrics.data.syncedLines.length)) {
        state.lastActiveLrcIdx = -1;
        renderLyricsViews();
      }
      if (state.isPlaying) syncTrayState();
    } else if (prevDur <= 0 && durMs > 0 && state.isPlaying) {
      syncTrayState();
    }
    if (Math.abs(curMs - state.lastProgressMs) > 25) {
      state.lastProgressMs = curMs;
      if (curMs >= 500) state.consecutiveStallSkips = 0;
      if (audio.isPlaying) armPlaybackWatchdog(state.playAttemptId);
    }
    updateProgressUi();
    syncActiveLyricLine();
    if (state.karaokeMode && Math.abs(curMs - state.lastKaraokeUpdateMs) >= 65) {
      state.lastKaraokeUpdateMs = curMs;
      updateKaraokeWordStates();
    }
  },
  onCrossfadeAdvance: () => {
    clearPlaybackWatchdog();
    if (state.repeat === 'ONE') return;
    playNextTrack(true, { isAutoCrossfade: true });
  },
  onEnded: () => {
    clearPlaybackWatchdog();
    if (state.repeat === 'ONE') {
      audio.seekToMs(0);
      audio.resume();
    } else {
      playNextTrack(false);
    }
  },
  onPlayStateChange: (playing) => {
    state.isPlaying = playing;
    document.body.classList.toggle('is-playing', playing);
    syncVideoCanvasElement();
    scheduleVideoCanvasAutoShow();
    if (playing) {
      armPlaybackWatchdog(state.playAttemptId);
    } else if (state.sourceLabel !== 'Ошибка') {
      clearPlaybackWatchdog();
    }
    updatePlayButtons();
    updatePlayingRowIndicators();
    syncTrayState();
  },
  onNext: () => playNextTrack(true),
  onPrev: () => playPrevTrack(),
  onError: (msg) => {
    const cur = getCurrentTrack();
    const src = state.lastResolvedSource;
    const resumeAtMs = state.currentTimeMs > 2500 ? state.currentTimeMs : 0;
    if (cur && src === 'YTDLP' && !state.sameSourceRefreshUsed) {
      state.sameSourceRefreshUsed = true;
      state.lastResolvedSource = null;
      window.qwsturs.invalidateStream(cur.id).catch(() => {});
      loadAndPlayCurrent(false, true, false, resumeAtMs);
      return;
    }
    if (cur && src && (!state.failedSourcesForCurrent || (!state.failedSourcesForCurrent.has(src) && state.failedSourcesForCurrent.size < 2))) {
      if (!state.failedSourcesForCurrent) state.failedSourcesForCurrent = new Set();
      state.failedSourcesForCurrent.add(src);
      state.lastResolvedSource = null;
      window.qwsturs.invalidateStream(cur.id).catch(() => {});
      loadAndPlayCurrent(false, true, false, resumeAtMs);
      return;
    }
    state.sourceLabel = 'Ошибка';
    updatePlayerChrome();
    showToast(msg);
    armPlaybackWatchdog(state.playAttemptId);
  }
});

// -----------------------------------------------------------------------------
// Bootstrap & IPC Events
// -----------------------------------------------------------------------------
async function init() {
  const data = await window.qwsturs.bootstrap();
  state.session = data.session;
  state.settings = data.settings;
  state.playlists = data.playlists || [];
  state.likedTracks = data.likedTracks || [];
  state.recentTracks = data.recentTracks || [];
  state.downloadedTracks = data.downloadedTracks || [];
  state.localTracks = data.localTracks || [];
  state.storageStats = data.storageStats || {};
  state.defaultExportFolder = data.defaultExportFolder || '';
  window.qwsturs.getNetworkStatus().then(st => { state.networkStatus = st; }).catch(() => {});
  if (window.qwsturs.windowGetSize) {
    window.qwsturs.windowGetSize().then(sz => {
      if (sz) state.windowSize = sz;
    }).catch(() => {});
  }
  window.addEventListener('resize', () => {
    state.windowSize = { width: window.innerWidth, height: window.innerHeight };
    const wIn = document.getElementById('win-width-input');
    const hIn = document.getElementById('win-height-input');
    if (wIn && document.activeElement !== wIn) wIn.value = String(window.innerWidth);
    if (hIn && document.activeElement !== hIn) hIn.value = String(window.innerHeight);
  });

  applySettingsToDom();
  audio.setVolume(state.settings.volume ?? 0.85);
  audio.setCrossfadeSec(state.settings.crossfadeSec ?? 4);
  audio.setPlaybackRate(state.settings.playbackRate ?? 1.0);
  audio.applyEqualizer(state.settings.equalizer);

  const volSlider = document.getElementById('bar-volume');
  const fsVolSlider = document.getElementById('fs-volume');
  const volPct = Math.round((state.settings.volume ?? 0.85) * 100);
  volSlider.value = String(volPct);
  syncSliderProgress(volSlider, `${volPct}%`);
  if (fsVolSlider) {
    fsVolSlider.value = String(volPct);
    syncSliderProgress(fsVolSlider, `${volPct}%`);
  }
  syncSliderProgress(document.getElementById('bar-seek'), '0:00');
  syncSliderProgress(document.getElementById('fs-seek'), '0:00');

  setupDialogLightDismissFallback();
  bindStaticControls();
  bindIpcListeners();
  bindKeyboardShortcuts();

  renderSidebar();
  renderCurrentView();
  loadHomeChart();

  if (!state.session.isYandexConnected && !state.session.isGuestMode) {
    openWelcomeAuthModal();
  }
}

function applyAccentColorToRoot() {
  const s = state.settings;
  const activeAccent = (s.dynamicCoverAccent !== false && state.coverAccentHex)
    ? state.coverAccentHex
    : (s.customAccentHex || null);
  if (activeAccent) {
    document.body.style.setProperty('--accent', activeAccent);
    document.body.style.setProperty('--accent-soft', `${activeAccent}2e`);
  } else {
    document.body.style.removeProperty('--accent');
    document.body.style.removeProperty('--accent-soft');
  }
  document.body.classList.toggle('cover-everywhere', !!s.coverColorEverywhere && !!activeAccent);
}

function applySettingsToDom() {
  const s = state.settings;
  document.body.classList.add('theme-switching');

  document.body.dataset.theme = s.themePreset || 'LIQUID_GLASS';
  document.body.dataset.surface = s.surfaceStyle || 'LIQUID_GLASS';
  document.body.dataset.font = s.fontChoice || 'PLUS_JAKARTA';
  document.body.dataset.density = s.listDensity || 'normal';
  document.body.dataset.corners = s.cornerStyle || 'rounded';
  document.body.dataset.motion = s.animationStyle || 'LIQUID_SPRING';
  document.body.classList.toggle('eco-mode', !!s.ecoModeEnabled);

  if (window.qwsturs.setZoomFactor) {
    window.qwsturs.setZoomFactor(Number(s.uiScale || 1.0));
  }

  applyAccentColorToRoot();

  void document.body.offsetHeight;
  requestAnimationFrame(() => document.body.classList.remove('theme-switching'));

  document.getElementById('btn-offline-pill').classList.toggle('hidden', !s.offlineModeOnly);
  document.getElementById('btn-eco-pill').classList.toggle('hidden', !s.ecoModeEnabled);

  const fsEl = document.getElementById('fullscreen-player');
  const activeStyle = s.playerStyle || 'IMMERSIVE_WAVEFORM';
  fsEl.dataset.playerStyle = activeStyle;
  document.querySelectorAll('.fs-style-chip').forEach(btn => {
    const isAct = btn.dataset.style === activeStyle;
    btn.classList.toggle('active', isAct);
    btn.setAttribute('aria-selected', isAct ? 'true' : 'false');
  });

  const hiddenIds = new Set(Array.isArray(s.hiddenPlayerElements) ? s.hiddenPlayerElements : []);
  fsEl.querySelectorAll('[data-custom-id]').forEach(el => {
    const id = el.dataset.customId;
    el.classList.toggle('fs-custom-hidden', hiddenIds.has(id));
  });
  const switcher = fsEl.querySelector('.fs-style-switcher');
  if (switcher) {
    const chips = [...switcher.querySelectorAll('.fs-style-chip')];
    const allHidden = chips.length > 0 && chips.every(c => c.classList.contains('fs-custom-hidden'));
    switcher.classList.toggle('fs-custom-hidden', allHidden);
  }
  const bottomTools = fsEl.querySelector('.fs-bottom-tools');
  if (bottomTools) {
    const tools = [...bottomTools.querySelectorAll('[data-custom-id]')];
    const allHidden = tools.length > 0 && tools.every(t => t.classList.contains('fs-custom-hidden'));
    bottomTools.classList.toggle('fs-custom-hidden', allHidden);
  }
  if (state.fullscreenCustomizing) {
    renderFullscreenCustomizerTray();
  }
}

async function refreshBootstrapData() {
  const data = await window.qwsturs.bootstrap();
  state.session = data.session;
  state.playlists = data.playlists || [];
  state.likedTracks = data.likedTracks || [];
  state.recentTracks = data.recentTracks || [];
  state.downloadedTracks = data.downloadedTracks || [];
  state.localTracks = data.localTracks || [];
  state.storageStats = data.storageStats || {};
  state.defaultExportFolder = data.defaultExportFolder || '';
  window.qwsturs.getNetworkStatus().then(st => { state.networkStatus = st; }).catch(() => {});
  if (window.qwsturs.windowGetSize) {
    window.qwsturs.windowGetSize().then(sz => {
      if (sz) state.windowSize = sz;
    }).catch(() => {});
  }
  window.addEventListener('resize', () => {
    state.windowSize = { width: window.innerWidth, height: window.innerHeight };
    const wIn = document.getElementById('win-width-input');
    const hIn = document.getElementById('win-height-input');
    if (wIn && document.activeElement !== wIn) wIn.value = String(window.innerWidth);
    if (hIn && document.activeElement !== hIn) hIn.value = String(window.innerHeight);
  });
  if (state.selectedPlaylistId && state.selectedPlaylistId !== '__LIKED__') {
    state.selectedPlaylistTracks = await window.qwsturs.getPlaylistTracks(state.selectedPlaylistId);
  }
  renderSidebar();
  renderCurrentView(false);
}

async function loadHomeChart() {
  state.isLoadingChart = true;
  if (state.view === 'home') renderCurrentView(false);
  try {
    state.chartTracks = await window.qwsturs.getChart();
  } catch (_) {}
  state.isLoadingChart = false;
  if (state.view === 'home') renderCurrentView(false);
}

// -----------------------------------------------------------------------------
// Smart "My Wave" & Playlist Wave
// -----------------------------------------------------------------------------
async function resolveSeedTracksForWave(sourcePlaylistId) {
  if (sourcePlaylistId === '__LIKED__') return state.likedTracks;
  if (sourcePlaylistId) {
    if (state.selectedPlaylistId === sourcePlaylistId && state.selectedPlaylistTracks.length) {
      return state.selectedPlaylistTracks;
    }
    return await window.qwsturs.getPlaylistTracks(sourcePlaylistId);
  }
  return [...state.likedTracks, ...state.recentTracks.slice(0, 15)];
}

async function startMyWave(overridePlaylistId = undefined) {
  if (state.isBuildingWave) return;
  const waveCfg = { ...(state.settings.waveConfig || {}) };
  if (overridePlaylistId !== undefined) {
    waveCfg.sourcePlaylistId = overridePlaylistId;
    state.settings = await window.qwsturs.updateSettings({ waveConfig: waveCfg });
  }

  state.isBuildingWave = true;
  if (state.view === 'home') renderCurrentView(false);

  const sourcePl = waveCfg.sourcePlaylistId === '__LIKED__'
    ? { title: 'Мне нравится' }
    : state.playlists.find(p => p.id === waveCfg.sourcePlaylistId);
  const moodObj = WAVE_MOODS.find(m => m.id === waveCfg.mood) || WAVE_MOODS[0];

  try {
    let seedTracks = await resolveSeedTracksForWave(waveCfg.sourcePlaylistId);
    if (!seedTracks.length && !state.chartTracks.length && !state.settings.offlineModeOnly) {
      await loadHomeChart().catch(() => {});
    }
    if (!seedTracks.length && state.chartTracks.length) {
      seedTracks = state.chartTracks;
    }
    const fallbackTracks = [...state.likedTracks, ...state.chartTracks, ...state.localTracks];
    const waveFeedback = await window.qwsturs.getWaveFeedback().catch(() => ({}));

    let rotorPromise = null;
    if (!state.settings.offlineModeOnly && state.session?.isYandexConnected) {
      const seeds = [];
      if (sourcePl && sourcePl.yandexKind && sourcePl.yandexOwnerUid) {
        seeds.push(`playlist:${sourcePl.yandexOwnerUid}_${sourcePl.yandexKind}`);
      } else {
        seeds.push('user:onyourwave');
      }
      rotorPromise = window.qwsturs.createWaveSession({
        seeds,
        mood: waveCfg.mood || 'default',
        novelty: waveCfg.novelty || 'balanced',
        language: waveCfg.language || 'all'
      }).then((sess) => {
        const hasTracks = Array.isArray(sess?.tracks) && sess.tracks.length > 0;
        state.rotorSessionId = hasTracks ? (sess?.radioSessionId || null) : null;
        state.rotorBatchId = hasTracks ? (sess?.batchId || null) : null;
        return sess;
      }).catch(() => null);
    } else {
      state.rotorSessionId = null;
      state.rotorBatchId = null;
    }

    const safeWaveSeeds = (seedTracks.length ? seedTracks : fallbackTracks).filter(t =>
      !(state.settings.blockMadkidEnabled && isBlockedMadkidTrack(t)) &&
      !(state.settings.blockPhonkEnabled && isBlockedPhonkTrack(t))
    );
    const smartRadioPromise = !state.settings.offlineModeOnly
      ? window.qwsturs.fetchSmartWaveTracks({
          seedTracks: safeWaveSeeds.length ? safeWaveSeeds : (seedTracks.length ? seedTracks : fallbackTracks),
          mood: waveCfg.mood || 'default',
          novelty: waveCfg.novelty || 'balanced',
          language: waveCfg.language || 'all',
          limit: 36
        }).catch(() => [])
      : null;

    if (!state.previousWaveIds) state.previousWaveIds = [];
    if (state.isWaveMode && state.queue.length) {
      for (const qt of state.queue.slice(0, 25)) {
        if (qt?.id && !state.previousWaveIds.includes(qt.id)) state.previousWaveIds.push(qt.id);
      }
      if (state.previousWaveIds.length > 80) state.previousWaveIds = state.previousWaveIds.slice(-80);
    }

    const combinedExcludeIds = new Set([
      ...state.recentTracks.slice(0, 25).map(t => t.id),
      ...state.previousWaveIds
    ]);
    const recentArtists = state.recentTracks.slice(0, 4).map(t => t?.artist).filter(Boolean);

    let startedEarly = false;
    const onInitialReady = (initialWave) => {
      if (startedEarly || !initialWave || !initialWave.length) return;
      startedEarly = true;
      state.isWaveMode = true;
      state.isBuildingWave = false;
      if (state.view === 'home') renderCurrentView(false);
      if (state.rotorSessionId) {
        window.qwsturs.sendWaveFeedback({
          radioSessionId: state.rotorSessionId,
          eventType: 'radioStarted',
          batchId: state.rotorBatchId
        }).catch(() => {});
      }
      showToast(sourcePl ? `Волна по «${sourcePl.title}»` : `Моя волна · ${moodObj.label}`);
      playQueue(initialWave, 0, true, true).catch(() => {});
    };

    const trailingOrFull = await generateWaveTracks({
      seedTracks,
      fallbackTracks,
      likedTracks: state.likedTracks,
      rotorPromise,
      smartRadioPromise,
      recentArtists,
      waveFeedback,
      waveConfig: {
        ...waveCfg,
        blockMadkid: !!state.settings.blockMadkidEnabled,
        blockPhonk: !!state.settings.blockPhonkEnabled,
        airfryerMode: !!state.settings.airfryerModeEnabled
      },
      excludeIds: combinedExcludeIds,
      fetchOnlineFn: (q) => window.qwsturs.searchOnlineSnapshot(q),
      offlineOnly: !!state.settings.offlineModeOnly,
      targetSize: 22,
      onInitialReady
    });

    if (!startedEarly) {
      if (!trailingOrFull.length) {
        showToast('Не удалось собрать волну — добавьте треки или включите сеть');
        return;
      }
      state.isWaveMode = true;
      if (state.rotorSessionId) {
        window.qwsturs.sendWaveFeedback({
          radioSessionId: state.rotorSessionId,
          eventType: 'radioStarted',
          batchId: state.rotorBatchId
        }).catch(() => {});
      }
      showToast(sourcePl ? `Волна по «${sourcePl.title}»` : `Моя волна · ${moodObj.label}`);
      await playQueue(trailingOrFull, 0, true, true);
    } else if (trailingOrFull.length && state.isWaveMode) {
      const existingIds = new Set(state.queue.map(t => t.id));
      const extras = trailingOrFull.filter(t => t?.id && !existingIds.has(t.id));
      if (extras.length) {
        state.queue = [...state.queue, ...extras];
        renderDrawerContent();
        const upcoming = [];
        for (let step = 1; step <= 3; step++) {
          const idx = state.currentIndex + step;
          if (idx < state.queue.length) upcoming.push(state.queue[idx]);
        }
        if (upcoming.length) {
          window.qwsturs.prefetchQueue(upcoming).catch(() => {});
        }
      }
    }
  } finally {
    state.isBuildingWave = false;
    if (state.view === 'home') renderCurrentView(false);
  }
}

async function maybeExtendWaveQueue() {
  if (!state.isWaveMode || state.isExtendingWave) return;
  const remaining = state.queue.length - 1 - state.currentIndex;
  if (remaining > 3) return;

  state.isExtendingWave = true;
  try {
    const waveCfg = state.settings.waveConfig || {};
    const seedTracks = await resolveSeedTracksForWave(waveCfg.sourcePlaylistId);
    const excludeIds = new Set(state.queue.map(t => t.id));
    const waveFeedback = await window.qwsturs.getWaveFeedback().catch(() => ({}));
    let rotorMore = [];
    if (!state.settings.offlineModeOnly && state.rotorSessionId) {
      const nextBatch = await window.qwsturs.fetchWaveSessionTracks({
        radioSessionId: state.rotorSessionId,
        queueTrackIds: state.queue.map(t => t.yandexId || t.id)
      }).catch(() => null);
      if (nextBatch?.tracks?.length) {
        rotorMore = nextBatch.tracks;
        if (nextBatch.batchId) state.rotorBatchId = nextBatch.batchId;
      }
    }
    let smartRadioMore = [];
    if (!state.settings.offlineModeOnly && !rotorMore.length) {
      const radioSeeds = [...state.queue.slice(-4), ...seedTracks].filter(t =>
        !(state.settings.blockMadkidEnabled && isBlockedMadkidTrack(t)) &&
        !(state.settings.blockPhonkEnabled && isBlockedPhonkTrack(t))
      );
      smartRadioMore = await window.qwsturs.fetchSmartWaveTracks({
        seedTracks: radioSeeds.length ? radioSeeds : [...state.queue.slice(-4), ...seedTracks],
        mood: waveCfg.mood || 'default',
        novelty: waveCfg.novelty || 'balanced',
        language: waveCfg.language || 'all',
        limit: 24
      }).catch(() => []);
    }
    const recentArtists = state.queue.slice(-6).map(t => t?.artist).filter(Boolean);
    const more = await generateWaveTracks({
      seedTracks,
      fallbackTracks: [...state.likedTracks, ...state.chartTracks, ...state.localTracks],
      likedTracks: state.likedTracks,
      rotorTracks: rotorMore,
      smartRadioTracks: smartRadioMore,
      recentArtists,
      waveFeedback,
      waveConfig: {
        ...waveCfg,
        blockMadkid: !!state.settings.blockMadkidEnabled,
        blockPhonk: !!state.settings.blockPhonkEnabled,
        airfryerMode: !!state.settings.airfryerModeEnabled
      },
      excludeIds,
      fetchOnlineFn: (q) => window.qwsturs.searchOnlineSnapshot(q),
      offlineOnly: !!state.settings.offlineModeOnly,
      targetSize: 12
    });
    if (more.length && state.isWaveMode) {
      state.queue = [...state.queue, ...more];
      renderDrawerContent();
    }
  } catch (_) {}
  state.isExtendingWave = false;
}

// -----------------------------------------------------------------------------
// Playback Core (0ms Offline Fast-Path + Crossfade + Prefetch + Lyrics)
// -----------------------------------------------------------------------------
function getCurrentTrack() {
  return state.queue[state.currentIndex] || null;
}

function clearPlaybackWatchdog() {
  if (state.playbackWatchdogTimer) {
    clearTimeout(state.playbackWatchdogTimer);
    state.playbackWatchdogTimer = null;
  }
}

function hasNextQueueTrack() {
  if (state.queue.length <= 1) return false;
  return state.currentIndex + 1 < state.queue.length || state.repeat === 'ALL' || state.shuffle;
}

function armPlaybackWatchdog(attemptId) {
  clearPlaybackWatchdog();
  if (!attemptId || attemptId !== state.playAttemptId) return;
  if (!hasNextQueueTrack()) return;

  const isErrorState = state.sourceLabel === 'Ошибка';
  const waitMs = isErrorState ? 2000 : (state.isResolving ? 21000 : 9500);
  state.playbackWatchdogTimer = setTimeout(() => {
    state.playbackWatchdogTimer = null;
    if (attemptId !== state.playAttemptId) return;
    if (state.sourceLabel !== 'Ошибка' && !audio.isPlaying && !state.isResolving) return;

    const maxSkips = Math.min(state.queue.length, 6);
    if (state.consecutiveStallSkips >= maxSkips) {
      showToast('Не удалось воспроизвести несколько треков подряд');
      return;
    }
    state.consecutiveStallSkips++;
    showToast('Трек не играет — включаю следующий');
    playNextTrack(false, { fromWatchdog: true });
  }, waitMs);
}

async function playQueue(tracks, startIndex = 0, useCrossfade = true, keepWaveMode = false) {
  if (!tracks || !tracks.length) return;
  state.consecutiveStallSkips = 0;
  state.isWaveMode = keepWaveMode;
  state.queue = tracks.map(t => ({ ...t }));
  state.currentIndex = Math.max(0, Math.min(tracks.length - 1, startIndex));
  await loadAndPlayCurrent(useCrossfade);
}

async function loadAndPlayCurrent(useCrossfade = true, isRetry = false, isAutoCrossfade = false, resumeAtMs = 0) {
  const track = getCurrentTrack();
  if (!track) return;

  if (!isRetry) {
    state.failedSourcesForCurrent = new Set();
    state.sameSourceRefreshUsed = false;
    state.lastResolvedSource = null;
  }

  clearPlaybackWatchdog();
  seekingActive = false;
  const attemptId = ++state.playAttemptId;
  state.lastProgressMs = 0;

  let seed = 1;
  for (const ch of String(track.id)) seed = (seed * 31 + ch.charCodeAt(0)) % 9973;
  waveformSeeds = Array.from({ length: 64 }, (_, i) => {
    const v = Math.abs(Math.sin((i + seed) * 0.43) * Math.cos((i + seed * 0.3) * 0.19));
    return 0.22 + 0.72 * v;
  });

  if (!isAutoCrossfade) {
    audio.stopAll();
    state.isPlaying = false;
  }

  state.currentTimeMs = 0;
  state.durationMs = track.durationMs || 0;
  state.isResolving = !track.localFilePath;
  state.sourceLabel = track.localFilePath ? (track.isLocalLibrary ? 'Диск' : 'Офлайн') : 'Подключение…';
  state.lastActiveLrcIdx = -1;
  for (const id of ['fs-lyrics-scroll', 'drawer-body']) {
    const el = document.getElementById(id);
    if (el) el.scrollTop = 0;
  }
  armPlaybackWatchdog(attemptId);

  // Animate cover/meta transition cleanly
  const fsCol = document.querySelector('.fs-main-col');
  if (fsCol && state.fullscreenOpen) {
    fsCol.classList.remove('track-swap-pulse');
    void fsCol.offsetWidth;
    fsCol.classList.add('track-swap-pulse');
  }

  updatePlayerChrome();
  updatePlayingRowIndicators();
  renderDrawerContent();

  // Dynamic cover accent extraction
  if (state.settings.dynamicCoverAccent !== false) {
    extractDominantColor(track.coverUrl).then(hex => {
      if (getCurrentTrack()?.id !== track.id) return;
      state.coverAccentHex = hex;
      applyAccentColorToRoot();
    });
  }

  loadLyricsForTrack(track, false);
  maybeExtendWaveQueue();

  state.videoCanvasUrl = null;
  state.showAutoClip = false;
  syncVideoCanvasElement();
  if (!state.settings.ecoModeEnabled && state.settings.videoCanvasMode !== 'OFF' && !state.settings.offlineModeOnly) {
    window.qwsturs.resolveVideoCanvas(track).then(res => {
      if (getCurrentTrack()?.id !== track.id) return;
      if (res?.videoUrl) {
        state.videoCanvasUrl = res.videoUrl;
        syncVideoCanvasElement();
        scheduleVideoCanvasAutoShow();
      }
    }).catch(() => {});
  }

  try {
    const excludeSources = state.failedSourcesForCurrent ? [...state.failedSourcesForCurrent] : [];
    const resolved = await window.qwsturs.resolveStream(track, { excludeSources, waitForComplete: false });
    if (getCurrentTrack()?.id !== track.id || attemptId !== state.playAttemptId) return;

    const isNativeYtTrack = track.source === 'INNERTUBE' || track.source === 'PIPED' || track.source === 'YTDLP' || String(track.id || '').startsWith('yt_');
    if (resolved.youtubeVideoId && isNativeYtTrack && !track.youtubeVideoId) {
      track.youtubeVideoId = resolved.youtubeVideoId;
    }
    if (!track.coverUrl && resolved.youtubeVideoId && isNativeYtTrack) {
      track.coverUrl = `https://i.ytimg.com/vi/${resolved.youtubeVideoId}/hqdefault.jpg`;
    }
    state.lastResolvedSource = resolved.source || null;
    const playUrl = resolved.isLocal ? resolved.audioUrl : resolved.proxyUrl;
    state.isResolving = false;
    state.sourceLabel = resolved.sourceLabel || 'Онлайн';
    updatePlayerChrome();

    // Immediately kick off multithreaded next-3-track preload in parallel with starting audio
    const upcomingNow = [];
    for (let step = 1; step <= 3; step++) {
      const idx = state.currentIndex + step;
      if (idx < state.queue.length) upcomingNow.push(state.queue[idx]);
    }
    if (upcomingNow.length) {
      window.qwsturs.prefetchQueue(upcomingNow).catch(() => {});
    }

    armPlaybackWatchdog(attemptId);
    await audio.playUrl(playUrl, track, { useCrossfade: isAutoCrossfade && useCrossfade, startTimeMs: resumeAtMs });
    if (attemptId !== state.playAttemptId) {
      audio.stopAll();
      return;
    }
    state.currentTimeMs = resumeAtMs > 0 ? resumeAtMs : 0;
    state.lastActiveLrcIdx = -1;
    for (const id of ['fs-lyrics-scroll', 'drawer-body']) {
      const el = document.getElementById(id);
      if (el) el.scrollTop = 0;
    }
    syncActiveLyricLine();

    if (state.isWaveMode && state.rotorSessionId && track.yandexId) {
      window.qwsturs.sendWaveFeedback({
        radioSessionId: state.rotorSessionId,
        eventType: 'trackStarted',
        trackId: track.yandexId,
        batchId: state.rotorBatchId
      }).catch(() => {});
    }

    window.qwsturs.markPlayed(track).catch(() => {});
    window.qwsturs.notifyTrackChanged(track).catch(() => {});
    syncTrayState();
  } catch (err) {
    if (attemptId !== state.playAttemptId) return;
    const src = state.lastResolvedSource;
    if (src && (!state.failedSourcesForCurrent || (!state.failedSourcesForCurrent.has(src) && state.failedSourcesForCurrent.size < 2))) {
      if (!state.failedSourcesForCurrent) state.failedSourcesForCurrent = new Set();
      state.failedSourcesForCurrent.add(src);
      state.lastResolvedSource = null;
      window.qwsturs.invalidateStream(track.id).catch(() => {});
      return loadAndPlayCurrent(false, true);
    }
    state.lastResolvedSource = null;
    state.isResolving = false;
    state.sourceLabel = 'Ошибка';
    updatePlayerChrome();
    const rawMsg = String(err?.message || '');
    const friendlyMsg = /no supported source|NotSupportedError/i.test(rawMsg)
      ? 'Не удалось загрузить аудиопоток — попробуйте другой трек'
      : (rawMsg || 'Не удалось воспроизвести трек');
    showToast(friendlyMsg);
    if (state.isWaveMode && state.queue.length > 1) {
      setTimeout(() => {
        if (attemptId === state.playAttemptId) playNextTrack(true, { fromWatchdog: true });
      }, 350);
    } else {
      armPlaybackWatchdog(attemptId);
    }
  }
}

function playNextTrack(useCrossfade = true, { fromWatchdog = false, isAutoCrossfade = false } = {}) {
  if (!state.queue.length) return;
  const departing = getCurrentTrack();
  if (state.isWaveMode && departing && !fromWatchdog) {
    if (state.currentTimeMs >= 500 && state.currentTimeMs <= 22_000) {
      window.qwsturs.recordWaveFeedback(departing, 'skip', state.currentTimeMs).catch(() => {});
      if (state.rotorSessionId && departing.yandexId) {
        window.qwsturs.sendWaveFeedback({
          radioSessionId: state.rotorSessionId,
          eventType: 'skip',
          trackId: departing.yandexId,
          totalPlayedSeconds: state.currentTimeMs / 1000,
          batchId: state.rotorBatchId
        }).catch(() => {});
      }
    } else if (state.durationMs > 0 && state.currentTimeMs >= state.durationMs * 0.7) {
      window.qwsturs.recordWaveFeedback(departing, 'complete', state.currentTimeMs).catch(() => {});
      if (state.rotorSessionId && departing.yandexId) {
        window.qwsturs.sendWaveFeedback({
          radioSessionId: state.rotorSessionId,
          eventType: 'trackFinished',
          trackId: departing.yandexId,
          totalPlayedSeconds: state.currentTimeMs / 1000,
          batchId: state.rotorBatchId
        }).catch(() => {});
      }
    }
  }
  if (!fromWatchdog) state.consecutiveStallSkips = 0;
  if (state.shuffle && state.queue.length > 1) {
    let nextIdx = state.currentIndex;
    while (nextIdx === state.currentIndex) {
      nextIdx = Math.floor(Math.random() * state.queue.length);
    }
    state.currentIndex = nextIdx;
    loadAndPlayCurrent(useCrossfade, false, isAutoCrossfade);
    return;
  }
  if (state.currentIndex + 1 < state.queue.length) {
    state.currentIndex++;
    loadAndPlayCurrent(useCrossfade, false, isAutoCrossfade);
  } else if (state.repeat === 'ALL') {
    state.currentIndex = 0;
    loadAndPlayCurrent(useCrossfade, false, isAutoCrossfade);
  }
}

function playPrevTrack() {
  if (!state.queue.length) return;
  state.consecutiveStallSkips = 0;
  if (state.currentTimeMs > 3500) {
    audio.seekToMs(0);
    return;
  }
  if (state.currentIndex > 0) {
    state.currentIndex--;
    loadAndPlayCurrent(true);
  } else if (state.repeat === 'ALL') {
    state.currentIndex = state.queue.length - 1;
    loadAndPlayCurrent(true);
  }
}

async function loadLyricsForTrack(track, forceRefresh = false) {
  if (!track) return;
  state.lyrics = { trackId: track.id, loading: true, data: null };
  state.lastActiveLrcIdx = -1;
  renderLyricsViews();
  try {
    const data = await window.qwsturs.getLyrics(track, forceRefresh);
    if (state.lyrics.trackId === track.id) {
      state.lyrics = { trackId: track.id, loading: false, data };
      renderLyricsViews();
    }
  } catch (_) {
    if (state.lyrics.trackId === track.id) {
      state.lyrics = { trackId: track.id, loading: false, data: null };
      renderLyricsViews();
    }
  }
}

function renderLyricsViews() {
  const html = renderLyricsHtml(state.lyrics, state.currentTimeMs, state.durationMs, state.karaokeMode);
  const fsScroll = document.getElementById('fs-lyrics-scroll');
  if (fsScroll) fsScroll.innerHTML = html;
  if (state.drawerOpen && state.drawerTab === 'lyrics') {
    document.getElementById('drawer-body').innerHTML = html;
  }
  updateAutoClipFloatingLyric();
}

function updateAutoClipFloatingLyric() {
  const pill = document.getElementById('fs-autoclip-lyric');
  if (!pill) return;
  const lyricsCol = document.getElementById('fs-lyrics-col');
  const lyricsOpen = lyricsCol && !lyricsCol.classList.contains('is-collapsed');
  const show = state.fullscreenOpen && !!state.videoCanvasUrl && state.showAutoClip && !lyricsOpen;
  pill.classList.toggle('hidden', !show);
  if (!show) return;
  const lines = state.lyrics.data?.syncedLines || [];
  let text = '';
  for (let i = 0; i < lines.length; i++) {
    if (state.currentTimeMs >= lines[i].timeMs - 150) text = lines[i].text;
    else break;
  }
  pill.textContent = text ? `♪ ${text}` : 'Клип · нажмите для текста';
}

function scheduleVideoCanvasAutoShow() {
  if (state.autoClipTimer) {
    clearTimeout(state.autoClipTimer);
    state.autoClipTimer = null;
  }
  const lyricsCol = document.getElementById('fs-lyrics-col');
  const lyricsOpen = lyricsCol && !lyricsCol.classList.contains('is-collapsed');
  if (!state.fullscreenOpen || !state.videoCanvasUrl || !state.isPlaying || lyricsOpen || state.settings.ecoModeEnabled) {
    syncVideoCanvasElement();
    return;
  }
  if (state.showAutoClip) {
    syncVideoCanvasElement();
    return;
  }
  state.autoClipTimer = setTimeout(() => {
    state.autoClipTimer = null;
    if (state.fullscreenOpen && state.videoCanvasUrl && state.isPlaying) {
      state.showAutoClip = true;
      syncVideoCanvasElement();
      updateAutoClipFloatingLyric();
    }
  }, 5000);
}

function syncVideoCanvasElement() {
  const vid = document.getElementById('fs-video-canvas');
  const fsEl = document.getElementById('fullscreen-player');
  if (!vid || !fsEl) return;
  if (!vid.dataset.readyBound) {
    vid.dataset.readyBound = '1';
    for (const ev of ['loadeddata', 'canplay', 'playing', 'emptied', 'error']) {
      vid.addEventListener(ev, () => syncVideoCanvasElement());
    }
  }
  const lyricsCol = document.getElementById('fs-lyrics-col');
  const lyricsOpen = lyricsCol && !lyricsCol.classList.contains('is-collapsed');
  const enabled = state.fullscreenOpen && !state.settings.ecoModeEnabled && state.settings.videoCanvasMode !== 'OFF'
    && !!state.videoCanvasUrl && (lyricsOpen || state.showAutoClip);
  const frameReady = enabled && vid.readyState >= 2 && vid.videoWidth > 0;
  fsEl.classList.toggle('has-video-canvas', frameReady);
  if (!enabled) {
    if (!vid.paused) vid.pause();
    return;
  }
  if (vid.dataset.src !== state.videoCanvasUrl) {
    vid.dataset.src = state.videoCanvasUrl;
    vid.src = state.videoCanvasUrl;
    vid.load();
  }
  if (state.isPlaying) vid.play().catch(() => {});
  else vid.pause();
}

function syncActiveLyricLine() {
  const lines = state.lyrics.data?.syncedLines;
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches || document.body.dataset.motion === 'MINIMAL';
  if (lines && lines.length) {
    let activeIdx = -1;
    for (let i = 0; i < lines.length; i++) {
      if (state.currentTimeMs >= lines[i].timeMs - 450) activeIdx = i;
      else break;
    }
    if (activeIdx === state.lastActiveLrcIdx) return;
    state.lastActiveLrcIdx = activeIdx;

    for (const containerId of ['fs-lyrics-scroll', 'drawer-body']) {
      const el = document.getElementById(containerId);
      if (!el) continue;
      if (activeIdx < 0) el.scrollTop = 0;
      el.querySelectorAll('.lrc-line').forEach(node => {
        const idx = Number(node.dataset.lrcIdx);
        const isAct = idx === activeIdx;
        const isPast = activeIdx >= 0 && idx < activeIdx;
        const isNear = activeIdx >= 0 && Math.abs(idx - activeIdx) === 1;
        node.classList.toggle('active', isAct);
        node.classList.toggle('past', isPast);
        node.classList.toggle('near', isNear);
        if (!isAct) {
          const txtEl = node.querySelector('.lrc-text');
          if (txtEl && txtEl.dataset.karaokeBuilt === '1') {
            delete txtEl.dataset.karaokeBuilt;
            txtEl.textContent = lines[idx]?.text || txtEl.textContent;
          }
        }
        if (isAct && (containerId === 'fs-lyrics-scroll' ? state.fullscreenOpen : state.drawerOpen)) {
          node.scrollIntoView({
            behavior: (state.settings.ecoModeEnabled || reducedMotion) ? 'auto' : 'smooth',
            block: 'center'
          });
        }
      });
    }
    if (state.karaokeMode) updateKaraokeWordStates();
    updateAutoClipFloatingLyric();
    return;
  }

  // Plain-lyrics estimated sync fallback
  const fsEl = document.getElementById('fs-lyrics-scroll');
  const plainNodes = fsEl ? Array.from(fsEl.querySelectorAll('.plain-lyric-clickable[data-lrc-ms]')) : [];
  if (!plainNodes.length) return;
  let activePlainIdx = -1;
  for (let i = 0; i < plainNodes.length; i++) {
    if (state.currentTimeMs >= Number(plainNodes[i].dataset.lrcMs) - 450) activePlainIdx = i;
    else break;
  }
  if (activePlainIdx === state.lastActiveLrcIdx) return;
  state.lastActiveLrcIdx = activePlainIdx;
  for (const containerId of ['fs-lyrics-scroll', 'drawer-body']) {
    const el = document.getElementById(containerId);
    if (!el) continue;
    const nodes = Array.from(el.querySelectorAll('.plain-lyric-clickable[data-lrc-ms]'));
    nodes.forEach((node, idx) => {
      const isAct = idx === activePlainIdx;
      node.classList.toggle('active', isAct);
      node.classList.toggle('past', activePlainIdx >= 0 && idx < activePlainIdx);
      if (isAct && (containerId === 'fs-lyrics-scroll' ? state.fullscreenOpen : state.drawerOpen)) {
        node.scrollIntoView({
          behavior: (state.settings.ecoModeEnabled || reducedMotion) ? 'auto' : 'smooth',
          block: 'center'
        });
      }
    });
  }
}

function updateKaraokeWordStates() {
  if (!state.karaokeMode) return;
  const lines = state.lyrics.data?.syncedLines;
  if (!lines || !lines.length) return;
  let activeIdx = state.lastActiveLrcIdx;
  if (activeIdx < 0 || activeIdx >= lines.length) {
    for (let i = 0; i < lines.length; i++) {
      if (state.currentTimeMs >= lines[i].timeMs - 150) activeIdx = i;
      else break;
    }
  }
  if (activeIdx < 0 || activeIdx >= lines.length) return;
  const line = lines[activeIdx];
  const nextTimeMs = lines[activeIdx + 1]?.timeMs || (state.durationMs > line.timeMs ? state.durationMs : line.timeMs + 3500);

  let activeWordIdx = 0;
  let wordTexts = null;
  if (Array.isArray(line.words) && line.words.length) {
    wordTexts = line.words.map(w => w.text);
    activeWordIdx = 0;
    for (let i = 0; i < line.words.length; i++) {
      if (state.currentTimeMs >= line.words[i].timeMs) activeWordIdx = i;
      else break;
    }
  } else {
    wordTexts = String(line.text || '').split(/\s+/).filter(Boolean);
    if (!wordTexts.length) return;
    const span = Math.max(600, nextTimeMs - line.timeMs);
    const progress = Math.max(0, Math.min(1, (state.currentTimeMs - line.timeMs) / span));
    activeWordIdx = Math.min(wordTexts.length - 1, Math.floor(progress * wordTexts.length));
  }

  for (const containerId of ['fs-lyrics-scroll', 'drawer-body']) {
    const container = document.getElementById(containerId);
    if (!container) continue;
    const txtEl = container.querySelector(`.lrc-line[data-lrc-idx="${activeIdx}"] .lrc-text`);
    if (!txtEl) continue;
    if (txtEl.dataset.karaokeBuilt !== '1') {
      txtEl.dataset.karaokeBuilt = '1';
      txtEl.innerHTML = wordTexts.map((w, wi) => `<span class="kw-word" data-wi="${wi}">${esc(w)}</span>`).join(' ');
    }
    const spans = txtEl.children;
    for (let i = 0; i < spans.length; i++) {
      const sp = spans[i];
      const nextCls = i < activeWordIdx ? 'kw-word kw-done' : i === activeWordIdx ? 'kw-word kw-now' : 'kw-word kw-next';
      if (sp.className !== nextCls) sp.className = nextCls;
    }
  }
}

// -----------------------------------------------------------------------------
// HiDPI Interactive Waveform + Bass-Reactive Artwork Energy
// -----------------------------------------------------------------------------
let wfCachedWidth = 520;
let wfCachedHeight = 64;
let wfResizeObserver = null;
let lastWfDrawSignature = '';

function ensureWaveformObserver(canvas) {
  if (!canvas || wfResizeObserver || typeof ResizeObserver === 'undefined') return;
  wfResizeObserver = new ResizeObserver((entries) => {
    for (const entry of entries) {
      const cr = entry.contentRect;
      if (cr.width > 0) wfCachedWidth = cr.width;
      if (cr.height > 0) wfCachedHeight = cr.height;
    }
    lastWfDrawSignature = '';
  });
  wfResizeObserver.observe(canvas);
}

function drawWaveform(force = false) {
  const canvas = document.getElementById('fs-waveform');
  if (!canvas || !state.fullscreenOpen) return;
  ensureWaveformObserver(canvas);

  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const wCss = wfCachedWidth || canvas.clientWidth || 520;
  const hCss = wfCachedHeight || canvas.clientHeight || 64;
  const targetW = Math.max(320, Math.round(wCss * dpr));
  const targetH = Math.max(48, Math.round(hCss * dpr));
  if (canvas.width !== targetW || canvas.height !== targetH) {
    canvas.width = targetW;
    canvas.height = targetH;
    lastWfDrawSignature = '';
  }

  const progress = state.durationMs > 0 ? Math.max(0, Math.min(1, state.currentTimeMs / state.durationMs)) : 0;
  const isLive = state.isPlaying && !state.settings.ecoModeEnabled && state.settings.animationStyle !== 'MINIMAL';
  const sig = `${Math.round(progress * 1000)}|${targetW}x${targetH}|${isLive ? 1 : 0}`;
  if (!force && !isLive && sig === lastWfDrawSignature) {
    return;
  }
  lastWfDrawSignature = sig;

  const ctx = canvas.getContext('2d');
  const w = canvas.width;
  const h = canvas.height;
  ctx.clearRect(0, 0, w, h);

  const count = waveformSeeds.length;
  const gap = 3.5 * dpr;
  const barW = Math.max(2.5 * dpr, (w - gap * (count - 1)) / count);
  const spectrum = state.settings.ecoModeEnabled ? null : audio.getSpectrumBars(count);

  // Animate ONLY the cover img GPU transform directly (never mutate CSS vars on #fullscreen-player!)
  const coverImg = document.getElementById('fs-cover-img');
  if (coverImg) {
    const isImmersive = state.settings.playerStyle === 'IMMERSIVE_WAVEFORM';
    if (spectrum && isLive && isImmersive) {
      const bassEnergy = ((spectrum[1] || 0) + (spectrum[2] || 0) + (spectrum[3] || 0)) / 3;
      coverImg.style.transform = `scale(${(1 + bassEnergy * 0.04).toFixed(4)}) translateZ(0)`;
    } else if (coverImg.style.transform) {
      coverImg.style.transform = '';
    }
  }

  for (let i = 0; i < count; i++) {
    const baseAmp = waveformSeeds[i];
    const liveBoost = spectrum ? spectrum[i] * 0.35 : 0;
    const amp = Math.min(1, baseAmp * 0.8 + liveBoost);
    const barH = Math.max(5 * dpr, amp * (h - 6 * dpr));
    const x = i * (barW + gap);
    const y = (h - barH) / 2;
    const ratio = i / count;

    ctx.fillStyle = ratio <= progress ? 'rgba(244, 246, 250, 0.96)' : 'rgba(255, 255, 255, 0.24)';
    ctx.beginPath();
    ctx.roundRect(x, y, barW, barH, barW / 2);
    ctx.fill();
  }
}

function startWaveformLoop() {
  if (waveAnimFrame) cancelAnimationFrame(waveAnimFrame);
  lastWfDrawSignature = '';
  const tick = () => {
    if (!state.fullscreenOpen) {
      const coverImg = document.getElementById('fs-cover-img');
      if (coverImg && coverImg.style.transform) coverImg.style.transform = '';
      waveAnimFrame = null;
      return;
    }
    drawWaveform();
    waveAnimFrame = requestAnimationFrame(tick);
  };
  waveAnimFrame = requestAnimationFrame(tick);
}

// -----------------------------------------------------------------------------
// Renderers & UI Sync
// -----------------------------------------------------------------------------
function renderSidebar() {
  document.querySelectorAll('.nav-item').forEach(btn => {
    const view = btn.dataset.view;
    const isActive = view === state.view && !state.selectedPlaylistId;
    btn.classList.toggle('active', isActive);
    if (isActive) btn.setAttribute('aria-current', 'page');
    else btn.removeAttribute('aria-current');

    if (view === 'home' || view === 'library') {
      const oldSvg = btn.querySelector('svg');
      if (oldSvg) {
        oldSvg.outerHTML = view === 'home' ? icons.home(isActive, 18) : icons.library(isActive, 18);
      }
    }
  });

  const plEl = document.getElementById('sidebar-playlists');
  plEl.innerHTML = `
    <button type="button" class="sidebar-pl-btn ${state.selectedPlaylistId === '__LIKED__' ? 'active' : ''}" data-ui="open-playlist" data-pl-id="__LIKED__" data-context-pl="__LIKED__" ${state.selectedPlaylistId === '__LIKED__' ? 'aria-current="page"' : ''}>
      <span class="sidebar-pl-dot" style="background:var(--danger);" aria-hidden="true"></span>
      <span class="sidebar-pl-name">Мне нравится</span>
      <span class="sidebar-pl-count">${state.likedTracks.length}</span>
    </button>
  ` + state.playlists.map(p => {
    const isAct = state.selectedPlaylistId === p.id;
    return `
      <button type="button" class="sidebar-pl-btn ${isAct ? 'active' : ''}" data-ui="open-playlist" data-pl-id="${esc(p.id)}" data-context-pl="${esc(p.id)}" ${isAct ? 'aria-current="page"' : ''}>
        <span class="sidebar-pl-dot" style="background:${esc(p.customAccentHex || 'var(--accent)')};" aria-hidden="true"></span>
        <span class="sidebar-pl-name">${esc(p.title)}</span>
        <span class="sidebar-pl-count">${p.trackCount}</span>
      </button>`;
  }).join('');

  const accEl = document.getElementById('sidebar-account-card');
  if (state.session.isYandexConnected) {
    accEl.innerHTML = `
      <div class="acc-meta">
        <div class="acc-name">${esc(state.session.displayName || 'Яндекс Музыка')}</div>
        <div class="acc-status is-ok"><span class="acc-dot" aria-hidden="true"></span>Подключён</div>
      </div>
      <button type="button" class="icon-btn-sm" data-ui="sync-yandex" aria-label="Синхронизировать Яндекс" title="Синхронизировать">${icons.refresh(14)}</button>
    `;
  } else {
    accEl.innerHTML = `
      <div class="acc-meta">
        <div class="acc-name">Гость</div>
        <div class="acc-status">Локальный режим</div>
      </div>
      <button type="button" class="btn btn-sm" data-ui="open-yandex-modal">Войти</button>
    `;
  }
}

function renderCurrentView(animateEntrance = false) {
  listsRegistry.set('chart', state.chartTracks);
  listsRegistry.set('recent', state.recentTracks);
  listsRegistry.set('search_local', state.search.localResults);
  listsRegistry.set('search_online', state.search.onlineResults);
  listsRegistry.set('downloaded', state.downloadedTracks);
  listsRegistry.set('local_disk', state.localTracks);
  listsRegistry.set('playlist_detail', state.selectedPlaylistId === '__LIKED__' ? state.likedTracks : state.selectedPlaylistTracks);
  if (state.artistProfile?.data?.topTracks) {
    listsRegistry.set('artist_top', state.artistProfile.data.topTracks);
  }

  const ctx = {
    currentTrackId: getCurrentTrack()?.id || null,
    isPlaying: state.isPlaying,
    downloads: state.downloads,
    selectionMode: state.selectionMode,
    selectedIds: state.selectedIds
  };

  const main = document.getElementById('main-content');
  let html = '';
  switch (state.view) {
    case 'home':      html = renderHomeView(state, ctx); break;
    case 'search':    html = renderSearchView(state, ctx); break;
    case 'artist':    html = renderArtistView(state, ctx); break;
    case 'library':   html = renderLibraryView(state, ctx); break;
    case 'offline':   html = renderOfflineAndLocalView(state, ctx); break;
    case 'equalizer': html = renderEqualizerView(state); break;
    case 'import':    html = renderImportView(state); break;
    case 'settings':  html = renderSettingsView(state); break;
  }

  main.innerHTML = animateEntrance ? `<div class="view-stage">${html}</div>` : html;

  if (state.view === 'search') {
    const inp = document.getElementById('search-page-input');
    if (inp) {
      inp.addEventListener('input', (e) => onSearchInput(e.target.value));
    }
  }
}

function updatePlayingRowIndicators() {
  if (state.selectionMode) return;
  const curId = getCurrentTrack()?.id || null;
  document.querySelectorAll('.track-row').forEach(row => {
    const playBtn = row.querySelector('.track-play-btn');
    if (!playBtn) return;
    const isActive = playBtn.dataset.trackId === curId;
    row.classList.toggle('playing', isActive);
    const idxEl = playBtn.querySelector('.track-idx');
    if (!idxEl) return;
    if (isActive && state.isPlaying) {
      idxEl.innerHTML = `<span class="eq-mini-bars" aria-hidden="true"><span></span><span></span><span></span></span>`;
    } else if (isActive) {
      idxEl.innerHTML = icons.play(14);
    } else {
      const idx = Number(playBtn.dataset.trackIdx || 0);
      idxEl.innerHTML = `<span class="track-num">${idx + 1}</span>`;
    }
  });
}

function updatePlayerChrome() {
  const track = getCurrentTrack();
  document.body.classList.toggle('has-track', !!track);
  const trackId = track?.id || null;
  const trackChanged = trackId !== state._lastChromeTrackId;
  state._lastChromeTrackId = trackId;

  const fallbackYtCover = track?.youtubeVideoId
    ? coverSrc(`https://i.ytimg.com/vi/${track.youtubeVideoId}/hqdefault.jpg`, PLACEHOLDER)
    : null;
  const cover = coverSrc(track?.coverUrl, fallbackYtCover || PLACEHOLDER);

  const barCover = document.getElementById('bar-cover');
  const fsCover = document.getElementById('fs-cover');
  const bgArt = document.getElementById('fs-bg-art');

  const applyCoverSrc = (imgEl, nextSrc) => {
    const seq = (Number(imgEl.dataset.coverSeq || 0) + 1);
    imgEl.dataset.coverSeq = String(seq);
    imgEl.onerror = () => {
      if (Number(imgEl.dataset.coverSeq) !== seq) return;
      if (fallbackYtCover && imgEl.getAttribute('src') !== fallbackYtCover) {
        imgEl.src = fallbackYtCover;
      } else if (imgEl.getAttribute('src') !== PLACEHOLDER) {
        imgEl.src = PLACEHOLDER;
      }
    };
    if (trackChanged && nextSrc !== PLACEHOLDER && imgEl.getAttribute('src') !== nextSrc) {
      // Clear previous track bitmap immediately so slow covers never freeze on the old track's art
      imgEl.src = PLACEHOLDER;
      requestAnimationFrame(() => {
        if (Number(imgEl.dataset.coverSeq) !== seq) return;
        imgEl.src = nextSrc;
      });
    } else if (imgEl.getAttribute('src') !== nextSrc) {
      imgEl.src = nextSrc;
    }
    if (trackChanged) {
      imgEl.classList.remove('cover-pop');
      void imgEl.offsetWidth;
      imgEl.classList.add('cover-pop');
    }
  };

  applyCoverSrc(barCover, cover);
  applyCoverSrc(fsCover, cover);
  bgArt.style.backgroundImage = `url("${cover}")`;

  document.getElementById('bar-title').textContent = track ? track.title : 'Ничего не играет';
  document.getElementById('bar-artist').textContent = track ? track.artist : 'Выберите трек из списка';

  const badge = document.getElementById('bar-source-badge');
  if (state.sourceLabel) {
    badge.textContent = state.sourceLabel;
    badge.classList.remove('hidden');
  } else {
    badge.classList.add('hidden');
  }

  const isLiked = !!track?.isLiked;
  const barLikeBtn = document.getElementById('btn-bar-like');
  const fsLikeBtn = document.getElementById('fs-like');
  barLikeBtn.classList.toggle('liked', isLiked);
  fsLikeBtn.classList.toggle('liked', isLiked);
  barLikeBtn.setAttribute('aria-pressed', isLiked ? 'true' : 'false');
  fsLikeBtn.setAttribute('aria-pressed', isLiked ? 'true' : 'false');
  barLikeBtn.innerHTML = icons.heart(isLiked, 18);
  fsLikeBtn.innerHTML = icons.heart(isLiked, 22);

  document.getElementById('fs-title').textContent = track ? track.title : '—';
  document.getElementById('fs-artist').textContent = track ? track.artist : '—';
  document.getElementById('fs-source-pill').textContent = state.sourceLabel || '';
  document.getElementById('fs-speed').textContent = `${audio.playbackRate}x`;

  updatePlayButtons();
  updateProgressUi();
}

function updatePlayButtons() {
  const barBtn = document.getElementById('btn-play');
  const fsBtn = document.getElementById('fs-play');
  const label = state.isPlaying ? 'Пауза' : 'Воспроизвести';

  barBtn.setAttribute('aria-label', label);
  fsBtn.setAttribute('aria-label', label);
  barBtn.innerHTML = state.isPlaying ? icons.pause(20) : icons.play(20);
  fsBtn.innerHTML = state.isPlaying ? icons.pause(30) : icons.play(30);

  const shufBar = document.getElementById('btn-shuffle');
  const shufFs = document.getElementById('fs-shuffle');
  shufBar.classList.toggle('active', state.shuffle);
  shufFs.classList.toggle('active', state.shuffle);
  shufBar.setAttribute('aria-pressed', state.shuffle ? 'true' : 'false');
  shufFs.setAttribute('aria-pressed', state.shuffle ? 'true' : 'false');

  const repActive = state.repeat !== 'OFF';
  const repOne = state.repeat === 'ONE';
  const repBar = document.getElementById('btn-repeat');
  const repFs = document.getElementById('fs-repeat');
  repBar.classList.toggle('active', repActive);
  repFs.classList.toggle('active', repActive);
  repBar.setAttribute('aria-pressed', repActive ? 'true' : 'false');
  repFs.setAttribute('aria-pressed', repActive ? 'true' : 'false');
  repBar.innerHTML = icons.repeat(repOne, 17);
  repFs.innerHTML = icons.repeat(repOne, 21);
}

function updateProgressUi() {
  const curText = formatTime(state.currentTimeMs);
  const durText = formatTime(state.durationMs);
  document.getElementById('bar-time-cur').textContent = curText;
  document.getElementById('bar-time-dur').textContent = durText;
  document.getElementById('fs-time-cur').textContent = curText;
  document.getElementById('fs-time-dur').textContent = durText;

  if (!seekingActive) {
    const barSeek = document.getElementById('bar-seek');
    const fsSeek = document.getElementById('fs-seek');
    const val = state.durationMs > 0 ? Math.round((state.currentTimeMs / state.durationMs) * 1000) : 0;
    const clamped = String(Math.max(0, Math.min(1000, val)));
    barSeek.value = clamped;
    syncSliderProgress(barSeek, `${curText} из ${durText}`);
    if (fsSeek) {
      fsSeek.value = clamped;
      syncSliderProgress(fsSeek, `${curText} из ${durText}`);
    }
  }
}

function syncTrayState() {
  const t = getCurrentTrack();
  window.qwsturs.updateTrayPlaybackState({
    isPlaying: state.isPlaying,
    title: t ? t.title : 'qwsturs music',
    artist: t ? t.artist : 'Остановлено',
    album: t?.album || '',
    coverUrl: t?.coverUrl || '',
    durationMs: state.durationMs || 0,
    positionMs: state.currentTimeMs || 0
  }).catch(() => {});
}

function renderDrawerContent() {
  const drawer = document.getElementById('right-drawer');
  drawer.classList.toggle('is-collapsed', !state.drawerOpen);
  drawer.inert = !state.drawerOpen;

  document.querySelectorAll('.drawer-tab').forEach(t => {
    const isAct = t.dataset.drawer === state.drawerTab;
    t.classList.toggle('active', isAct);
    t.setAttribute('aria-selected', isAct ? 'true' : 'false');
  });

  const btnLyrics = document.getElementById('btn-bar-lyrics');
  const btnQueue = document.getElementById('btn-bar-queue');
  btnLyrics.classList.toggle('active', state.drawerOpen && state.drawerTab === 'lyrics');
  btnLyrics.setAttribute('aria-pressed', state.drawerOpen && state.drawerTab === 'lyrics' ? 'true' : 'false');
  btnQueue.classList.toggle('active', state.drawerOpen && state.drawerTab === 'queue');
  btnQueue.setAttribute('aria-pressed', state.drawerOpen && state.drawerTab === 'queue' ? 'true' : 'false');

  if (!state.drawerOpen) return;
  const body = document.getElementById('drawer-body');
  const tabChanged = state.lastDrawerTab !== state.drawerTab;
  state.lastDrawerTab = state.drawerTab;
  if (state.drawerTab === 'lyrics') {
    body.innerHTML = renderLyricsHtml(state.lyrics, state.currentTimeMs, state.durationMs);
  } else {
    body.innerHTML = renderQueueHtml(state.queue, state.currentIndex);
  }
  if (tabChanged) {
    body.classList.remove('drawer-fade');
    void body.offsetWidth;
    body.classList.add('drawer-fade');
  }
}

// -----------------------------------------------------------------------------
// Playlist Right-Click Context Menu
// -----------------------------------------------------------------------------
function closeContextMenu() {
  const menu = document.getElementById('context-menu');
  if (menu) {
    menu.classList.add('hidden');
    menu.innerHTML = '';
  }
}

function openPlaylistContextMenu(plId, clientX, clientY) {
  const isLiked = plId === '__LIKED__';
  const menu = document.getElementById('context-menu');
  const items = [
    { id: 'ctx-play', label: 'Слушать по порядку', icon: icons.play(15) },
    { id: 'ctx-wave', label: 'Моя волна по плейлисту', icon: icons.waves(15) },
    { id: 'ctx-dl', label: 'Скачать весь плейлист', icon: icons.download(15) },
    ...(!isLiked ? [
      { sep: true },
      { id: 'ctx-edit', label: 'Оформление и обложка', icon: icons.edit(15) },
      { id: 'ctx-clone', label: 'Копировать по порядку', icon: icons.copy(15) },
      { id: 'ctx-delete', label: 'Удалить плейлист', icon: icons.trash(15), danger: true }
    ] : [])
  ];

  menu.innerHTML = items.map(it => it.sep
    ? `<div class="ctx-sep" role="separator"></div>`
    : `<button type="button" class="ctx-item ${it.danger ? 'danger' : ''}" role="menuitem" data-ctx-action="${it.id}" data-pl-id="${esc(plId)}">${it.icon}<span>${it.label}</span></button>`
  ).join('');

  menu.classList.remove('hidden');
  const rect = menu.getBoundingClientRect();
  const x = Math.min(clientX, window.innerWidth - rect.width - 12);
  const y = Math.min(clientY, window.innerHeight - rect.height - 12);
  menu.style.left = `${Math.max(8, x)}px`;
  menu.style.top = `${Math.max(52, y)}px`;
  menu.querySelector('.ctx-item')?.focus();
}

async function handlePlaylistDownload(plId) {
  const tracks = plId === '__LIKED__' ? state.likedTracks : await window.qwsturs.getPlaylistTracks(plId);
  if (!tracks || !tracks.length) return showToast('Плейлист пуст');
  const pendingCount = tracks.filter(t => !t.localFilePath).length;
  if (!pendingCount) return showToast('Все треки уже сохранены в офлайне');
  showToast(`Скачиваем ${pendingCount} треков в офлайн…`);
  try {
    const res = await window.qwsturs.downloadPlaylist(plId, tracks);
    if (res.cancelled) {
      showToast(`Остановлено: скачано ${res.downloaded}`);
    } else {
      showToast(`Готово: скачано ${res.downloaded}${res.failed ? `, ошибок ${res.failed}` : ''}`);
    }
    await refreshBootstrapData();
  } catch (err) {
    showToast(err.message || 'Не удалось скачать плейлист');
  }
}

async function deletePlaylistWithConfirm(plId) {
  const pl = state.playlists.find(p => p.id === plId);
  if (!pl) return;
  openModal(`
    <h1 id="dialog-title" class="modal-title">Удалить «${esc(pl.title)}»?</h1>
    <p class="modal-desc">Плейлист исчезнет из коллекции. Скачанные файлы на диске останутся.</p>
    <div class="modal-actions">
      <form method="dialog"><button class="btn btn-sm" value="cancel" autofocus>Отмена</button></form>
      <button type="button" id="m-confirm-delete" class="btn btn-danger btn-sm">Удалить</button>
    </div>
  `);
  document.getElementById('m-confirm-delete').onclick = async () => {
    await window.qwsturs.deletePlaylist(plId);
    if (state.selectedPlaylistId === plId) state.selectedPlaylistId = null;
    closeModal();
    await refreshBootstrapData();
    showToast('Плейлист удалён');
  };
}

// -----------------------------------------------------------------------------
// Progressive Search
// -----------------------------------------------------------------------------
function onSearchInput(val, { fromGlobal = false } = {}) {
  state.search.query = val;
  const gInp = document.getElementById('global-search-input');
  const gClr = document.getElementById('global-search-clear');
  const pInp = document.getElementById('search-page-input');
  if (gInp && document.activeElement !== gInp && gInp.value !== val) gInp.value = val;
  if (pInp && document.activeElement !== pInp && pInp.value !== val) pInp.value = val;
  if (gClr) gClr.classList.toggle('hidden', !val);

  if (searchDebounceTimer) clearTimeout(searchDebounceTimer);
  if (!val.trim()) {
    state.search = { ...state.search, query: '', localResults: [], onlineResults: [], lyricsHits: [], isSearchingOnline: false, isSearchingLyrics: false, isLoadingMore: false, seq: state.search.seq + 1 };
    if (state.view === 'search') patchSearchResultsOnly();
    renderGlobalSearchPopover();
    return;
  }

  if (!fromGlobal && state.search.lyricsShazamMode) {
    searchDebounceTimer = setTimeout(async () => {
      const seq = ++state.search.seq;
      state.search.isSearchingLyrics = true;
      state.search.lyricsHits = [];
      if (state.view === 'search') patchSearchResultsOnly();
      try {
        const hits = await window.qwsturs.searchByLyrics(val);
        if (state.search.seq === seq) {
          state.search.lyricsHits = hits || [];
          state.search.isSearchingLyrics = false;
          if (state.view === 'search') patchSearchResultsOnly();
        }
      } catch (_) {
        if (state.search.seq === seq) {
          state.search.isSearchingLyrics = false;
          if (state.view === 'search') patchSearchResultsOnly();
        }
      }
    }, 300);
    return;
  }

  window.qwsturs.searchLocal(val).then(local => {
    state.search.localResults = local || [];
    if (state.view === 'search') patchSearchResultsOnly();
    renderGlobalSearchPopover();
  });

  searchDebounceTimer = setTimeout(() => {
    const seq = ++state.search.seq;
    state.search.isSearchingOnline = true;
    state.search.isLoadingMore = false;
    state.search.onlineResults = [];
    if (state.view === 'search') patchSearchResultsOnly();
    renderGlobalSearchPopover();
    window.qwsturs.searchOnlineProgressive(val, seq);
  }, 140);
}

function patchSearchResultsOnly() {
  listsRegistry.set('search_local', state.search.localResults);
  listsRegistry.set('search_online', state.search.onlineResults);
  const clrBtn = document.getElementById('btn-clear-search-page');
  if (clrBtn) clrBtn.classList.toggle('hidden', !state.search.query);

  const region = document.getElementById('search-results-region');
  if (region) {
    region.innerHTML = renderSearchResultsHtml(state, {
      currentTrackId: getCurrentTrack()?.id || null,
      isPlaying: state.isPlaying,
      downloads: state.downloads,
      selectionMode: state.selectionMode,
      selectedIds: state.selectedIds
    });
    return;
  }

  const focused = document.activeElement?.id === 'search-page-input';
  const cursor = focused ? document.activeElement.selectionStart : null;
  renderCurrentView(false);
  if (focused) {
    const inp = document.getElementById('search-page-input');
    if (inp) {
      inp.focus();
      if (cursor !== null) inp.setSelectionRange(cursor, cursor);
    }
  }
}

let globalSearchOpen = false;

function closeGlobalSearchPopover() {
  globalSearchOpen = false;
  document.getElementById('global-search-popover')?.classList.add('hidden');
}

function renderGlobalSearchPopover() {
  const pop = document.getElementById('global-search-popover');
  if (!pop) return;
  const q = (state.search.query || '').trim();
  if (!globalSearchOpen || !q) {
    pop.classList.add('hidden');
    return;
  }
  pop.classList.remove('hidden');

  const localHits = (state.search.localResults || []).slice(0, 12);
  const onlineHits = (state.search.onlineResults || []).slice(0, 14);
  const totalCount = (state.search.localResults?.length || 0) + (state.search.onlineResults?.length || 0);

  const renderSlideCard = (t, sourceListKey, idx) => `
    <div class="mini-slidebar-card" data-global-play="${sourceListKey}" data-idx="${idx}" title="${esc(t.title)} — ${esc(t.artist)}">
      <img class="mini-slidebar-cover" src="${esc(coverSrc(t.coverUrl, PLACEHOLDER))}" alt="" draggable="false" onerror="this.src='${PLACEHOLDER}'" />
      <div class="mini-slidebar-meta">
        <div class="mini-slidebar-title">${esc(t.title)}</div>
        <div class="mini-slidebar-sub artist-link" data-global-artist="${esc(t.artist)}">${esc(t.artist)}</div>
        <div class="mini-slidebar-badge">${esc(t.localFilePath ? 'Офлайн' : (t.album || t.source || 'Онлайн'))}</div>
      </div>
    </div>
  `;

  pop.innerHTML = `
    ${localHits.length ? `
      <div class="global-search-sec-title"><span>В коллекции и на диске (${state.search.localResults.length})</span></div>
      <div class="mini-slidebar-track">${localHits.map((t, i) => renderSlideCard(t, 'local', i)).join('')}</div>
    ` : ''}
    <div class="global-search-sec-title">
      <span>Онлайн ${state.search.onlineResults.length ? `(${state.search.onlineResults.length})` : ''}</span>
      ${(state.search.isSearchingOnline || state.search.isLoadingMore) ? `<span class="loading-pill"><span class="spinner" aria-hidden="true"></span>Ищем…</span>` : ''}
    </div>
    ${onlineHits.length
      ? `<div class="mini-slidebar-track">${onlineHits.map((t, i) => renderSlideCard(t, 'online', i)).join('')}</div>`
      : (!localHits.length && !state.search.isSearchingOnline
        ? `<div style="padding:10px 0;color:var(--text-muted);font-size:0.82rem;">Ничего не найдено. Нажмите «Открыть больше», чтобы поискать точнее или по тексту.</div>`
        : `<div style="padding:8px 0;color:var(--text-muted);font-size:0.8rem;">Ищем по источникам…</div>`)}
    <div class="global-search-footer">
      <button type="button" class="btn btn-ghost btn-sm" id="global-search-shazam">По тексту (Шазам)</button>
      <button type="button" class="btn btn-primary btn-sm" id="global-search-open-full">Открыть больше${totalCount ? ` (${totalCount})` : ''} →</button>
    </div>
  `;
}

// -----------------------------------------------------------------------------
// Event Delegation & Native <dialog> Modals
// -----------------------------------------------------------------------------
function setupDialogLightDismissFallback() {
  if ('closedBy' in HTMLDialogElement.prototype) return;
  const dialog = document.getElementById('app-dialog');
  if (!dialog) return;
  const outside = (e) => {
    const r = dialog.getBoundingClientRect();
    return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
  };
  let pressedOutside = false;
  dialog.addEventListener('pointerdown', (e) => {
    pressedOutside = outside(e);
  });
  dialog.addEventListener('pointerup', (e) => {
    if (pressedOutside && outside(e)) dialog.close();
  });
}

function setupIcePhysicsScrolling() {
  const physMap = new WeakMap();
  let activeDrag = null;
  let suppressClickUntil = 0;

  const getState = (el) => {
    let st = physMap.get(el);
    if (!st) {
      st = { vx: 0, vy: 0, raf: 0, lastTs: 0 };
      physMap.set(el, st);
    }
    return st;
  };

  const kickLoop = (el) => {
    const st = getState(el);
    if (st.raf) return;
    st.lastTs = performance.now();
    const step = (now) => {
      const dtMs = Math.min(48, Math.max(4, now - st.lastTs));
      st.lastTs = now;
      const frames = dtMs / 16.667;

      if (Math.abs(st.vx) > 0.12) {
        const maxX = Math.max(0, el.scrollWidth - el.clientWidth);
        const prev = el.scrollLeft;
        const next = Math.max(0, Math.min(maxX, prev + st.vx * frames));
        el.scrollLeft = next;
        if (next === 0 || next === maxX) st.vx *= 0.45;
        st.vx *= Math.pow(0.945, frames);
      } else {
        st.vx = 0;
      }

      if (Math.abs(st.vy) > 0.12) {
        const maxY = Math.max(0, el.scrollHeight - el.clientHeight);
        const prev = el.scrollTop;
        const next = Math.max(0, Math.min(maxY, prev + st.vy * frames));
        el.scrollTop = next;
        if (next === 0 || next === maxY) st.vy *= 0.45;
        st.vy *= Math.pow(0.925, frames);
      } else {
        st.vy = 0;
      }

      if (st.vx !== 0 || st.vy !== 0) {
        st.raf = requestAnimationFrame(step);
      } else {
        st.raf = 0;
      }
    };
    st.raf = requestAnimationFrame(step);
  };

  // Drag-and-flick on horizontal slidebars (.mini-slidebar-track, .h-scroll-row)
  document.addEventListener('pointerdown', (e) => {
    if (e.button !== 0) return;
    const hBox = e.target.closest('.mini-slidebar-track, .h-scroll-row');
    if (!hBox || hBox.scrollWidth <= hBox.clientWidth) return;
    const st = getState(hBox);
    st.vx = 0;
    hBox.classList.add('is-grabbing');
    activeDrag = {
      el: hBox,
      pointerId: e.pointerId,
      startX: e.clientX,
      lastX: e.clientX,
      lastT: performance.now(),
      vel: 0,
      moved: false
    };
  });

  window.addEventListener('pointermove', (e) => {
    if (!activeDrag || e.pointerId !== activeDrag.pointerId) return;
    const now = performance.now();
    const dx = e.clientX - activeDrag.lastX;
    const dt = Math.max(4, now - activeDrag.lastT);
    if (!activeDrag.moved && Math.abs(e.clientX - activeDrag.startX) > 5) {
      activeDrag.moved = true;
    }
    if (activeDrag.moved) {
      activeDrag.el.scrollLeft -= dx;
      const instV = (-dx / dt) * 16.667;
      activeDrag.vel = activeDrag.vel * 0.45 + instV * 0.55;
    }
    activeDrag.lastX = e.clientX;
    activeDrag.lastT = now;
  });

  const endDrag = (e) => {
    if (!activeDrag || (e && e.pointerId !== activeDrag.pointerId)) return;
    const d = activeDrag;
    activeDrag = null;
    d.el.classList.remove('is-grabbing');
    if (d.moved) {
      suppressClickUntil = Date.now() + 240;
      const ageMs = performance.now() - d.lastT;
      if (ageMs < 90 && Math.abs(d.vel) > 0.6) {
        const st = getState(d.el);
        st.vx = Math.max(-46, Math.min(46, d.vel * 1.15));
        kickLoop(d.el);
      }
    }
  };
  window.addEventListener('pointerup', endDrag);
  window.addEventListener('pointercancel', endDrag);

  // Suppress accidental track play when releasing a horizontal drag
  document.addEventListener('click', (e) => {
    if (Date.now() < suppressClickUntil) {
      e.stopPropagation();
      e.preventDefault();
    }
  }, true);

  // Smooth horizontal wheel gliding on slidebars (leave vertical scroll to Chromium's native 120Hz compositor thread!)
  document.addEventListener('wheel', (e) => {
    if (e.ctrlKey || e.metaKey) return;
    const eco = state.settings?.ecoModeEnabled || state.settings?.animationStyle === 'MINIMAL';
    const hBox = e.target.closest('.mini-slidebar-track, .h-scroll-row');
    if (hBox && hBox.scrollWidth > hBox.clientWidth) {
      const delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
      if (delta !== 0) {
        e.preventDefault();
        if (eco) {
          hBox.scrollLeft += delta;
        } else {
          const st = getState(hBox);
          st.vx = Math.max(-52, Math.min(52, st.vx + delta * 0.32));
          kickLoop(hBox);
        }
      }
    }
  }, { passive: false });
}

function bindStaticControls() {
  document.getElementById('win-min').onclick = () => window.qwsturs.windowMinimize();
  document.getElementById('win-max').onclick = () => window.qwsturs.windowMaximize();
  document.getElementById('win-close').onclick = () => window.qwsturs.windowClose();

  const gContainer = document.getElementById('global-search-container');
  const gInp = document.getElementById('global-search-input');
  const gClr = document.getElementById('global-search-clear');
  const gPop = document.getElementById('global-search-popover');
  if (gInp) {
    gInp.addEventListener('focus', () => {
      if (gInp.value.trim()) {
        globalSearchOpen = true;
        renderGlobalSearchPopover();
      }
    });
    gInp.addEventListener('input', (e) => {
      globalSearchOpen = !!e.target.value.trim();
      onSearchInput(e.target.value, { fromGlobal: true });
    });
    gInp.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') {
        e.preventDefault();
        closeGlobalSearchPopover();
        state.search.lyricsShazamMode = false;
        navigateTo('search');
        setTimeout(() => document.getElementById('search-page-input')?.focus(), 30);
      } else if (e.key === 'Escape') {
        closeGlobalSearchPopover();
        gInp.blur();
      }
    });
  }
  if (gClr) {
    gClr.onclick = () => {
      onSearchInput('', { fromGlobal: true });
      closeGlobalSearchPopover();
      gInp?.focus();
    };
  }
  if (gPop) {
    gPop.addEventListener('click', (e) => {
      const artistBtn = e.target.closest('[data-global-artist]');
      if (artistBtn) {
        e.stopPropagation();
        closeGlobalSearchPopover();
        openArtistPage(artistBtn.dataset.globalArtist);
        return;
      }
      const playCard = e.target.closest('[data-global-play]');
      if (playCard) {
        const idx = Number(playCard.dataset.idx);
        const list = playCard.dataset.globalPlay === 'local' ? state.search.localResults : state.search.onlineResults;
        if (list[idx]) {
          playQueue(list, idx);
        }
        return;
      }
      if (e.target.closest('#global-search-open-full')) {
        closeGlobalSearchPopover();
        state.search.lyricsShazamMode = false;
        navigateTo('search');
        return;
      }
      if (e.target.closest('#global-search-shazam')) {
        closeGlobalSearchPopover();
        state.search.lyricsShazamMode = true;
        navigateTo('search');
        onSearchInput(state.search.query || '');
      }
    });
  }
  document.addEventListener('pointerdown', (e) => {
    if (globalSearchOpen && gContainer && !gContainer.contains(e.target)) {
      closeGlobalSearchPopover();
    }
  });
  setupIcePhysicsScrolling();
  document.getElementById('btn-offline-pill').onclick = () => navigateTo('offline');
  document.getElementById('btn-eco-pill').onclick = () => navigateTo('settings');

  document.querySelectorAll('.nav-item').forEach(btn => {
    btn.onclick = () => navigateTo(btn.dataset.view);
  });
  document.getElementById('sidebar-new-playlist').onclick = () => openCreatePlaylistModal();

  document.getElementById('btn-play').onclick = () => audio.togglePlayPause();
  document.getElementById('btn-next').onclick = () => playNextTrack(true);
  document.getElementById('btn-prev').onclick = () => playPrevTrack();
  document.getElementById('btn-shuffle').onclick = () => { state.shuffle = !state.shuffle; updatePlayButtons(); };
  document.getElementById('btn-repeat').onclick = () => {
    state.repeat = state.repeat === 'OFF' ? 'ALL' : state.repeat === 'ALL' ? 'ONE' : 'OFF';
    updatePlayButtons();
    showToast(state.repeat === 'ONE' ? 'Повтор одного трека' : state.repeat === 'ALL' ? 'Повтор очереди' : 'Повтор выключен');
  };

  const barSeek = document.getElementById('bar-seek');
  barSeek.addEventListener('input', () => {
    seekingActive = true;
    const previewMs = state.durationMs > 0 ? (Number(barSeek.value) / 1000) * state.durationMs : 0;
    syncSliderProgress(barSeek, `${formatTime(previewMs)} из ${formatTime(state.durationMs)}`);
  });
  barSeek.addEventListener('change', () => {
    seekingActive = false;
    if (state.durationMs > 0) audio.seekToMs((Number(barSeek.value) / 1000) * state.durationMs);
  });

  const barVol = document.getElementById('bar-volume');
  const fsVol = document.getElementById('fs-volume');
  const applyVolInput = (pct) => {
    const v = pct / 100;
    barVol.value = String(pct);
    syncSliderProgress(barVol, `${pct}%`);
    if (fsVol) {
      fsVol.value = String(pct);
      syncSliderProgress(fsVol, `${pct}%`);
    }
    audio.setVolume(v);
    window.qwsturs.updateSettings({ volume: v });
  };
  barVol.addEventListener('input', () => applyVolInput(Number(barVol.value)));
  if (fsVol) {
    fsVol.addEventListener('input', () => applyVolInput(Number(fsVol.value)));
  }

  const fsSeek = document.getElementById('fs-seek');
  if (fsSeek) {
    fsSeek.addEventListener('input', () => {
      seekingActive = true;
      const previewMs = state.durationMs > 0 ? (Number(fsSeek.value) / 1000) * state.durationMs : 0;
      syncSliderProgress(fsSeek, `${formatTime(previewMs)} из ${formatTime(state.durationMs)}`);
    });
    fsSeek.addEventListener('change', () => {
      seekingActive = false;
      if (state.durationMs > 0) audio.seekToMs((Number(fsSeek.value) / 1000) * state.durationMs);
    });
  }

  document.getElementById('btn-bar-like').onclick = () => {
    const t = getCurrentTrack();
    if (t) handleToggleLike(t);
  };
  document.getElementById('btn-bar-download').onclick = () => {
    const t = getCurrentTrack();
    if (t) handleDownloadTrack(t);
  };
  document.getElementById('btn-bar-export')?.addEventListener('click', () => {
    const t = getCurrentTrack();
    if (t) handleExportTrack(t);
  });
  document.getElementById('btn-bar-lyrics').onclick = () => toggleDrawer('lyrics');
  document.getElementById('btn-bar-queue').onclick = () => toggleDrawer('queue');
  document.getElementById('btn-bar-expand').onclick = () => setFullscreen(true);
  document.getElementById('player-open-fullscreen').onclick = () => {
    if (getCurrentTrack()) setFullscreen(true);
  };

  document.getElementById('close-drawer').onclick = () => { state.drawerOpen = false; renderDrawerContent(); };
  document.querySelectorAll('.drawer-tab').forEach(btn => {
    btn.onclick = () => { state.drawerTab = btn.dataset.drawer; renderDrawerContent(); };
  });

  document.getElementById('fs-close').onclick = () => setFullscreen(false);
  document.getElementById('fs-play').onclick = () => audio.togglePlayPause();
  document.getElementById('fs-next').onclick = () => playNextTrack(true);
  document.getElementById('fs-prev').onclick = () => playPrevTrack();
  document.getElementById('fs-shuffle').onclick = () => { state.shuffle = !state.shuffle; updatePlayButtons(); };
  document.getElementById('fs-repeat').onclick = () => document.getElementById('btn-repeat').click();
  document.getElementById('fs-like').onclick = () => {
    const t = getCurrentTrack();
    if (t) handleToggleLike(t);
  };
  document.getElementById('fs-speed').onclick = async () => {
    const idx = SPEED_STEPS.indexOf(audio.playbackRate);
    const next = SPEED_STEPS[(idx + 1) % SPEED_STEPS.length];
    audio.setPlaybackRate(next);
    state.settings = await window.qwsturs.updateSettings({ playbackRate: next });
    document.getElementById('fs-speed').textContent = `${next}x`;
  };
  document.getElementById('fs-queue-btn').onclick = () => {
    setFullscreen(false);
    state.drawerOpen = true;
    state.drawerTab = 'queue';
    renderDrawerContent();
  };
  document.getElementById('fs-eq-btn').onclick = () => {
    setFullscreen(false);
    navigateTo('equalizer');
  };
  document.getElementById('fs-export-btn')?.addEventListener('click', () => {
    const t = getCurrentTrack();
    if (t) handleExportTrack(t);
  });
  document.getElementById('btn-tg-channel')?.addEventListener('click', () => {
    window.qwsturs.openExternal('https://t.me/qwstur');
  });
  document.getElementById('fs-lyrics-toggle').onclick = () => {
    const col = document.getElementById('fs-lyrics-col');
    const nowCollapsed = col.classList.toggle('is-collapsed');
    col.inert = nowCollapsed;
    const toggleBtn = document.getElementById('fs-lyrics-toggle');
    toggleBtn.classList.toggle('active', !nowCollapsed);
    toggleBtn.setAttribute('aria-pressed', !nowCollapsed ? 'true' : 'false');
    syncVideoCanvasElement();
    scheduleVideoCanvasAutoShow();
    updateAutoClipFloatingLyric();
  };
  document.getElementById('fs-karaoke-toggle').onclick = () => {
    state.karaokeMode = !state.karaokeMode;
    const btn = document.getElementById('fs-karaoke-toggle');
    btn.classList.toggle('active', state.karaokeMode);
    btn.setAttribute('aria-pressed', state.karaokeMode ? 'true' : 'false');
    if (state.karaokeMode) {
      updateKaraokeWordStates();
    } else {
      const lines = state.lyrics.data?.syncedLines || [];
      for (const containerId of ['fs-lyrics-scroll', 'drawer-body']) {
        const container = document.getElementById(containerId);
        if (!container) continue;
        container.querySelectorAll('.lrc-line .lrc-text[data-karaoke-built="1"]').forEach(txtEl => {
          const lineEl = txtEl.closest('.lrc-line');
          const idx = Number(lineEl?.dataset.lrcIdx);
          delete txtEl.dataset.karaokeBuilt;
          if (lines[idx]?.text) txtEl.textContent = lines[idx].text;
        });
      }
    }
  };
  document.getElementById('fs-artist').onclick = () => {
    const t = getCurrentTrack();
    if (t?.artist) openArtistOrPicker(t.artist, () => setFullscreen(false));
  };
  document.getElementById('fs-autoclip-lyric').onclick = () => {
    const col = document.getElementById('fs-lyrics-col');
    if (col && col.classList.contains('is-collapsed')) {
      document.getElementById('fs-lyrics-toggle').click();
    }
  };
  document.getElementById('fs-lyrics-refresh').onclick = () => {
    const t = getCurrentTrack();
    if (t) loadLyricsForTrack(t, true);
  };
  document.querySelectorAll('.fs-style-chip').forEach(btn => {
    btn.onclick = async () => {
      state.settings = await window.qwsturs.updateSettings({ playerStyle: btn.dataset.style });
      applySettingsToDom();
    };
  });

  bindFullscreenCustomizer();

  const wf = document.getElementById('fs-waveform');
  let wfScrubbing = false;
  const scrubWaveform = (clientX) => {
    if (!state.durationMs) return;
    const rect = wf.getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    audio.seekToMs(ratio * state.durationMs);
  };
  wf.addEventListener('pointerdown', (e) => {
    if (!state.durationMs) return;
    wfScrubbing = true;
    wf.setPointerCapture?.(e.pointerId);
    scrubWaveform(e.clientX);
  });
  wf.addEventListener('pointermove', (e) => {
    if (wfScrubbing) scrubWaveform(e.clientX);
  });
  wf.addEventListener('pointerup', () => { wfScrubbing = false; });
  wf.addEventListener('pointercancel', () => { wfScrubbing = false; });

  document.body.addEventListener('contextmenu', (e) => {
    const target = e.target.closest('[data-context-pl]');
    if (!target) {
      closeContextMenu();
      return;
    }
    e.preventDefault();
    openPlaylistContextMenu(target.dataset.contextPl, e.clientX, e.clientY);
  });

  document.body.addEventListener('click', handleGlobalClick);
  document.body.addEventListener('change', handleGlobalChange);
  document.body.addEventListener('input', handleGlobalInput);
}

async function handleGlobalClick(e) {
  const ctxItem = e.target.closest('[data-ctx-action]');
  if (ctxItem) {
    const plId = ctxItem.dataset.plId;
    const act = ctxItem.dataset.ctxAction;
    closeContextMenu();
    if (act === 'ctx-play') {
      const tracks = plId === '__LIKED__' ? state.likedTracks : await window.qwsturs.getPlaylistTracks(plId);
      playQueue(tracks, 0, true);
    } else if (act === 'ctx-wave') {
      await startMyWave(plId);
    } else if (act === 'ctx-dl') {
      await handlePlaylistDownload(plId);
    } else if (act === 'ctx-edit') {
      openCustomizePlaylistModal(plId);
    } else if (act === 'ctx-clone') {
      const created = await window.qwsturs.clonePlaylistOrdered(plId);
      await refreshBootstrapData();
      showToast(`Плейлист «${created.title}» скопирован`);
    } else if (act === 'ctx-delete') {
      deletePlaylistWithConfirm(plId);
    }
    return;
  }
  if (!e.target.closest('#context-menu')) {
    closeContextMenu();
  }

  const artistTrigger = e.target.closest('[data-open-artist]');
  if (artistTrigger) {
    e.stopPropagation();
    const name = artistTrigger.dataset.openArtist;
    if (name) openArtistOrPicker(name);
    return;
  }

  const lrcNode = e.target.closest('.lrc-line');
  if (lrcNode && lrcNode.dataset.lrcMs) {
    const targetMs = Number(lrcNode.dataset.lrcMs);
    audio.seekToMs(targetMs);
    state.currentTimeMs = targetMs;
    updateProgressUi();
    syncActiveLyricLine();
    if (!audio.isPlaying && getCurrentTrack()) {
      audio.togglePlayPause().catch(() => {});
    }
    return;
  }

  const rowBtn = e.target.closest('[data-action]');
  if (rowBtn) {
    e.stopPropagation();
    const list = listsRegistry.get(rowBtn.dataset.listKey) || [];
    const track = list.find(t => t.id === rowBtn.dataset.trackId);
    if (!track) return;
    if (rowBtn.dataset.action === 'like') handleToggleLike(track);
    else if (rowBtn.dataset.action === 'download') handleDownloadTrack(track);
    else if (rowBtn.dataset.action === 'export-mp3') handleExportTrack(track);
    else if (rowBtn.dataset.action === 'add-to-pl') openTransferModal([track]);
    return;
  }

  const trackPlayBtn = e.target.closest('.track-play-btn');
  if (trackPlayBtn) {
    const listKey = trackPlayBtn.dataset.listKey;
    const idx = Number(trackPlayBtn.dataset.trackIdx);
    const list = listsRegistry.get(listKey) || [];
    const track = list[idx];
    if (!track) return;
    if (state.selectionMode && listKey === 'playlist_detail') {
      if (state.selectedIds.has(track.id)) state.selectedIds.delete(track.id);
      else state.selectedIds.add(track.id);
      renderCurrentView(false);
      return;
    }
    playQueue(list, idx, true);
    return;
  }

  const ui = e.target.closest('[data-ui]');
  if (!ui) return;
  const action = ui.dataset.ui;

  if (action === 'refresh-chart') return loadHomeChart();
  if (action === 'wave-mood') {
    const waveConfig = { ...(state.settings.waveConfig || {}), mood: ui.dataset.mood };
    state.settings = await window.qwsturs.updateSettings({ waveConfig });
    renderCurrentView(false);
    if (state.isWaveMode && !state.isBuildingWave) startMyWave();
    return;
  }
  if (action === 'wave-novelty') {
    const waveConfig = { ...(state.settings.waveConfig || {}), novelty: ui.dataset.val };
    state.settings = await window.qwsturs.updateSettings({ waveConfig });
    renderCurrentView(false);
    if (state.isWaveMode && !state.isBuildingWave) startMyWave();
    return;
  }
  if (action === 'wave-lang') {
    const waveConfig = { ...(state.settings.waveConfig || {}), language: ui.dataset.val };
    state.settings = await window.qwsturs.updateSettings({ waveConfig });
    renderCurrentView(false);
    if (state.isWaveMode && !state.isBuildingWave) startMyWave();
    return;
  }
  if (action === 'wave-exclude-liked') {
    const cur = !!(state.settings.waveConfig && state.settings.waveConfig.excludeLiked);
    const waveConfig = { ...(state.settings.waveConfig || {}), excludeLiked: !cur };
    state.settings = await window.qwsturs.updateSettings({ waveConfig });
    renderCurrentView(false);
    if (state.isWaveMode && !state.isBuildingWave) startMyWave();
    return;
  }
  if (action === 'wave-source') {
    const waveConfig = { ...(state.settings.waveConfig || {}), sourcePlaylistId: ui.dataset.val || null };
    state.settings = await window.qwsturs.updateSettings({ waveConfig });
    renderCurrentView(false);
    return;
  }
  if (action === 'play-wave') return startMyWave();
  if (action === 'play-playlist-wave') return startMyWave(ui.dataset.plId);
  if (action === 'play-mix') return runQuickMix(ui.dataset.query, ui.dataset.title);
  if (action === 'quick-chip') {
    state.search.query = ui.dataset.q;
    renderCurrentView(false);
    onSearchInput(ui.dataset.q);
    return;
  }
  if (action === 'clear-search') {
    onSearchInput('');
    document.getElementById('search-page-input')?.focus();
    return;
  }
  if (action === 'open-playlist') {
    state.view = 'library';
    state.selectedPlaylistId = ui.dataset.plId;
    state.selectionMode = false;
    state.selectedIds.clear();
    if (state.selectedPlaylistId !== '__LIKED__') {
      state.selectedPlaylistTracks = await window.qwsturs.getPlaylistTracks(state.selectedPlaylistId);
    }
    renderSidebar();
    renderCurrentView(true);
    return;
  }
  if (action === 'close-playlist') {
    state.selectedPlaylistId = null;
    state.selectionMode = false;
    state.selectedIds.clear();
    renderSidebar();
    renderCurrentView(true);
    return;
  }
  if (action === 'play-current-playlist') {
    const tracks = state.selectedPlaylistId === '__LIKED__' ? state.likedTracks : state.selectedPlaylistTracks;
    playQueue(tracks, 0, true);
    return;
  }
  if (action === 'download-playlist') return handlePlaylistDownload(ui.dataset.plId);
  if (action === 'cancel-playlist-download') {
    await window.qwsturs.cancelPlaylistDownload();
    showToast('Останавливаем скачивание…');
    return;
  }
  if (action === 'toggle-select-mode') {
    state.selectionMode = !state.selectionMode;
    state.selectedIds.clear();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-search-mode') {
    state.search.lyricsShazamMode = ui.dataset.mode === 'lyrics';
    renderCurrentView(false);
    if (state.search.query.trim()) onSearchInput(state.search.query);
    return;
  }
  if (action === 'play-shazam') {
    const hit = (state.search.lyricsHits || [])[Number(ui.dataset.idx)];
    if (hit) {
      const q = `${hit.artist} ${hit.title}`.trim();
      showToast(`Ищем «${hit.title}»…`);
      const tracks = await window.qwsturs.searchOnlineSnapshot(q);
      if (tracks?.length) playQueue(tracks, 0, true);
      else showToast('Трек не найден для воспроизведения');
    }
    return;
  }
  if (action === 'close-artist') {
    navigateTo(state.artistProfile?.prevView || 'home');
    return;
  }
  if (action === 'artist-play-all') {
    const tracks = state.artistProfile?.data?.topTracks || [];
    if (tracks.length) playQueue(tracks, 0, true);
    return;
  }
  if (action === 'artist-shuffle') {
    const tracks = [...(state.artistProfile?.data?.topTracks || [])];
    if (tracks.length) {
      for (let i = tracks.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1));
        [tracks[i], tracks[j]] = [tracks[j], tracks[i]];
      }
      playQueue(tracks, 0, true);
    }
    return;
  }
  if (action === 'artist-wave') {
    const tracks = state.artistProfile?.data?.topTracks || [];
    if (tracks.length) {
      state.isWaveMode = true;
      playQueue(tracks, 0, true, true);
      showToast(`Волна · ${state.artistProfile?.data?.name || ''}`);
    }
    return;
  }
  if (action === 'play-artist-album') {
    const alb = (state.artistProfile?.data?.albums || [])[Number(ui.dataset.idx)];
    if (alb?.tracks?.length) playQueue(alb.tracks, 0, true);
    return;
  }
  if (action === 'select-all-pl') {
    const tracks = state.selectedPlaylistId === '__LIKED__' ? state.likedTracks : state.selectedPlaylistTracks;
    tracks.forEach(t => state.selectedIds.add(t.id));
    renderCurrentView(false);
    return;
  }
  if (action === 'transfer-selected') {
    const tracks = (state.selectedPlaylistId === '__LIKED__' ? state.likedTracks : state.selectedPlaylistTracks)
      .filter(t => state.selectedIds.has(t.id));
    if (!tracks.length) return showToast('Выберите хотя бы один трек');
    openTransferModal(tracks);
    return;
  }
  if (action === 'remove-selected') {
    if (!state.selectedPlaylistId || state.selectedPlaylistId === '__LIKED__') return;
    await window.qwsturs.removeTracksFromPlaylist(state.selectedPlaylistId, [...state.selectedIds]);
    state.selectedIds.clear();
    state.selectionMode = false;
    await refreshBootstrapData();
    showToast('Треки убраны из плейлиста');
    return;
  }
  if (action === 'clone-playlist') {
    const created = await window.qwsturs.clonePlaylistOrdered(ui.dataset.plId);
    state.selectedPlaylistId = created.id;
    await refreshBootstrapData();
    showToast(`Плейлист «${created.title}» скопирован`);
    return;
  }
  if (action === 'customize-playlist') return openCustomizePlaylistModal(ui.dataset.plId);
  if (action === 'share-playlist') return openSharePlaylistModal(ui.dataset.plId);
  if (action === 'import-file') {
    try {
      const res = await window.qwsturs.importPlaylistFile();
      if (!res?.canceled) {
        await refreshBootstrapData();
        showToast(`Импортирован плейлист «${res.playlist?.title || 'Файл'}» (${res.tracks?.length || 0} треков)`);
      }
    } catch (err) {
      showToast(err?.message || 'Ошибка импорта файла');
    }
    return;
  }
  if (action === 'delete-playlist') return deletePlaylistWithConfirm(ui.dataset.plId);
  if (action === 'new-playlist') return openCreatePlaylistModal();
  if (action === 'open-yandex-modal') return openWelcomeAuthModal();
  if (action === 'sync-yandex') {
    try {
      state.syncStatus = 'Синхронизация…';
      renderCurrentView(false);
      const r = await window.qwsturs.syncYandex();
      state.syncStatus = '';
      await refreshBootstrapData();
      showToast(`Синхронизировано: ${r.likedCount} лайков, ${r.playlistsCount} плейлистов`);
    } catch (err) {
      state.syncStatus = '';
      showToast(err.message || 'Ошибка синхронизации Яндекса');
      renderCurrentView(false);
    }
    return;
  }
  if (action === 'disconnect-yandex') {
    state.session = await window.qwsturs.disconnectYandex();
    renderSidebar();
    renderCurrentView(false);
    showToast('Аккаунт Яндекса отключён');
    return;
  }
  if (action === 'add-local-folder') {
    const res = await window.qwsturs.addLocalFolder();
    if (res) {
      state.settings.localMusicFolders = res.folders;
      state.localTracks = res.tracks;
      state.localScanText = '';
      await refreshBootstrapData();
      showToast(`Найдено треков на диске: ${res.tracks.length}`);
    }
    return;
  }
  if (action === 'remove-local-folder') {
    const res = await window.qwsturs.removeLocalFolder(ui.dataset.folder);
    state.settings.localMusicFolders = res.folders;
    state.localTracks = res.tracks;
    await refreshBootstrapData();
    return;
  }
  if (action === 'rescan-folders') {
    state.localScanText = 'Сканирование…';
    renderCurrentView(false);
    const res = await window.qwsturs.rescanLocalFolders();
    state.localTracks = res.tracks;
    state.localScanText = '';
    await refreshBootstrapData();
    showToast(`Локальных треков: ${res.tracks.length}`);
    return;
  }
  if (action === 'clear-lyrics-cache') {
    state.storageStats = await window.qwsturs.clearLyricsCache();
    renderCurrentView(false);
    showToast('Кэш текстов очищен');
    return;
  }
  if (action === 'clear-all-downloads') {
    state.storageStats = await window.qwsturs.clearAllDownloads();
    await refreshBootstrapData();
    showToast('Загрузки очищены');
    return;
  }
  if (action === 'pick-export-folder') {
    const folder = await window.qwsturs.pickExportFolder();
    if (folder) {
      state.settings.exportFolder = folder;
      renderCurrentView(false);
      showToast(`Папка выбрана: ${folder}`);
    }
    return;
  }
  if (action === 'open-export-folder') {
    await window.qwsturs.openExportFolder();
    return;
  }
  if (action === 'reset-export-folder') {
    state.settings = await window.qwsturs.updateSettings({ exportFolder: '' });
    renderCurrentView(false);
    showToast('Папка скачивания сброшена');
    return;
  }
  if (action === 'eq-preset') {
    const presetKey = ui.dataset.preset;
    const p = EQ_PRESETS[presetKey];
    if (!p) return;
    const nextEq = {
      enabled: true,
      preset: presetKey,
      bandGainsDb: [...p.gains],
      bassBoostStrength: p.bass
    };
    audio.applyEqualizer(nextEq);
    state.settings = await window.qwsturs.updateSettings({ equalizer: nextEq });
    renderCurrentView(false);
    return;
  }
  if (action === 'eq-reset') {
    const nextEq = { enabled: state.settings.equalizer?.enabled || false, preset: 'FLAT', bandGainsDb: [0, 0, 0, 0, 0], bassBoostStrength: 0 };
    audio.applyEqualizer(nextEq);
    state.settings = await window.qwsturs.updateSettings({ equalizer: nextEq });
    renderCurrentView(false);
    showToast('Эквалайзер сброшен в 0 дБ');
    return;
  }
  if (action === 'run-import') {
    const url = document.getElementById('import-url-input')?.value?.trim();
    if (!url) return showToast('Вставьте ссылку на плейлист');
    state.importUrl = url;
    state.isImporting = true;
    state.importMessage = 'Загружаем треки с сохранением порядка 1 → 2 → 3…';
    renderCurrentView(false);
    try {
      const res = await window.qwsturs.importExternalPlaylist(url);
      state.isImporting = false;
      state.importMessage = `${res.serviceName}: импортирован «${res.playlist.title}» (${res.tracks.length} треков)`;
      await refreshBootstrapData();
      showToast(state.importMessage);
    } catch (err) {
      state.isImporting = false;
      state.importMessage = err.message || 'Не удалось импортировать ссылку';
      renderCurrentView(false);
    }
    return;
  }
  if (action === 'set-ui-scale') {
    state.settings = await window.qwsturs.updateSettings({ uiScale: Number(ui.dataset.val) });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-density') {
    state.settings = await window.qwsturs.updateSettings({ listDensity: ui.dataset.val });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-corners') {
    state.settings = await window.qwsturs.updateSettings({ cornerStyle: ui.dataset.val });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-animation-style') {
    state.settings = await window.qwsturs.updateSettings({ animationStyle: ui.dataset.val });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-proxy-mode') {
    state.settings = await window.qwsturs.updateSettings({ proxyMode: ui.dataset.val });
    state.networkStatus = await window.qwsturs.getNetworkStatus();
    renderCurrentView(false);
    showToast(`Сеть: ${state.networkStatus?.label || ui.dataset.val}`);
    return;
  }
  if (action === 'save-proxy-url') {
    const val = document.getElementById('proxy-url-input')?.value?.trim() || 'http://127.0.0.1:7890';
    state.settings = await window.qwsturs.updateSettings({ proxyMode: 'custom', proxyUrl: val });
    state.networkStatus = await window.qwsturs.getNetworkStatus();
    renderCurrentView(false);
    showToast(`Прокси сохранён: ${val}`);
    return;
  }
  if (action === 'test-network') {
    showToast('Проверяем доступ к Яндекс Музыке и YouTube…');
    const res = await window.qwsturs.testNetworkConnection();
    state.networkStatus = res.status;
    renderCurrentView(false);
    showToast(`Яндекс: ${res.yandexOk ? 'ОК' : 'нет доступа'} · YouTube: ${res.ytOk ? 'ОК' : 'нет доступа'}`);
    return;
  }
  if (action === 'set-auto-dl') {
    state.settings = await window.qwsturs.updateSettings({ autoDownloadOnLike: ui.dataset.val });
    renderCurrentView(false);
    showToast('Сохранено');
    return;
  }
  if (action === 'replace-current-uncensored') {
    const t = getCurrentTrack();
    if (!t) return showToast('Сначала включите трек');
    showToast(`Ищем оригинал без цензуры для «${t.title}»…`);
    try {
      const resolved = await window.qwsturs.findUncensoredStream(t);
      if (getCurrentTrack()?.id !== t.id) return;
      const resumeMs = state.currentTimeMs;
      state.sourceLabel = `${resolved.sourceLabel || 'YouTube'} · 18+`;
      updatePlayerChrome();
      await audio.playUrl(resolved.proxyUrl, t, { useCrossfade: false });
      if (resumeMs > 1000) audio.seekToMs(resumeMs);
      showToast(`Включён оригинал (${resolved.sourceLabel || 'YouTube'})`);
    } catch (err) {
      showToast(err?.message || 'Не удалось найти оригинал без цензуры');
    }
    return;
  }
  if (action === 'set-crossfade') {
    const sec = Number(ui.dataset.val);
    audio.setCrossfadeSec(sec);
    state.settings = await window.qwsturs.updateSettings({ crossfadeSec: sec });
    renderCurrentView(false);
    showToast(sec === 0 ? 'Кроссфейд выключен' : `Кроссфейд: ${sec} сек`);
    return;
  }
  if (action === 'set-theme') {
    state.settings = await window.qwsturs.updateSettings({ themePreset: ui.dataset.val, customAccentHex: null });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'reset-accent') {
    state.settings = await window.qwsturs.updateSettings({ customAccentHex: null });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-surface') {
    state.settings = await window.qwsturs.updateSettings({ surfaceStyle: ui.dataset.val });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'set-font') {
    state.settings = await window.qwsturs.updateSettings({ fontChoice: ui.dataset.val });
    applySettingsToDom();
    renderCurrentView(false);
    return;
  }
  if (action === 'open-tg-channel') {
    if (state._tgLongPressTriggered) {
      state._tgLongPressTriggered = false;
      return;
    }
    window.qwsturs.openExternal('https://t.me/qwstur');
    return;
  }
  if (action === 'refresh-lyrics') {
    const t = getCurrentTrack();
    if (t) loadLyricsForTrack(t, true);
    return;
  }
  if (action === 'set-window-preset') {
    const w = Number(ui.dataset.w);
    const h = Number(ui.dataset.h);
    const res = await window.qwsturs.windowSetSize?.(w, h);
    if (res) state.windowSize = res;
    renderCurrentView(false);
    showToast(`Размер окна: ${w}×${h}`);
    return;
  }
  if (action === 'apply-window-size') {
    const w = Number(document.getElementById('win-width-input')?.value) || 1280;
    const h = Number(document.getElementById('win-height-input')?.value) || 820;
    const res = await window.qwsturs.windowSetSize?.(w, h);
    if (res) state.windowSize = res;
    renderCurrentView(false);
    showToast(`Размер окна: ${res?.width || w}×${res?.height || h}`);
    return;
  }
  if (action === 'toggle-player-item') {
    const id = ui.dataset.itemId;
    if (id) {
      const hidden = new Set(Array.isArray(state.settings.hiddenPlayerElements) ? state.settings.hiddenPlayerElements : []);
      await setPlayerElementHidden(id, !hidden.has(id));
      renderCurrentView(false);
    }
    return;
  }
  if (action === 'reset-player-custom') {
    state.settings = await window.qwsturs.updateSettings({ hiddenPlayerElements: [] });
    applySettingsToDom();
    renderCurrentView(false);
    showToast('Все кнопки плеера восстановлены');
    return;
  }
  if (action === 'open-fs-customizer') {
    setFullscreen(true);
    setFullscreenCustomizeMode(true);
    return;
  }
  if (action === 'jump-queue') {
    state.currentIndex = Number(ui.dataset.qidx);
    loadAndPlayCurrent(true);
    return;
  }
}

// 5-second hold on «Открыть ТГК» unlocks/toggles Secret Settings
(() => {
  let tgHoldTimer = null;
  const clearTgHold = () => {
    if (tgHoldTimer) {
      clearTimeout(tgHoldTimer);
      tgHoldTimer = null;
    }
  };
  document.addEventListener('pointerdown', (e) => {
    const btn = e.target?.closest?.('[data-ui="open-tg-channel"]');
    if (!btn) return;
    clearTgHold();
    tgHoldTimer = setTimeout(async () => {
      tgHoldTimer = null;
      state._tgLongPressTriggered = true;
      const nextUnlock = !state.settings.secretSettingsUnlocked;
      state.settings = await window.qwsturs.updateSettings({ secretSettingsUnlocked: nextUnlock });
      showToast(nextUnlock ? 'Секретные настройки открыты!' : 'Секретные настройки скрыты');
      renderCurrentView(false);
    }, 5000);
  });
  document.addEventListener('pointerup', clearTgHold);
  document.addEventListener('pointercancel', clearTgHold);
  document.addEventListener('pointerleave', clearTgHold, true);
})();

async function handleGlobalChange(e) {
  const el = e.target;
  if (el.id === 'wave-source-select') {
    const val = el.value || null;
    const waveConfig = { ...(state.settings.waveConfig || {}), sourcePlaylistId: val };
    state.settings = await window.qwsturs.updateSettings({ waveConfig });
    renderCurrentView(false);
    return;
  }
  if (el.dataset.setting) {
    const key = el.dataset.setting;
    const patch = { [key]: el.checked };
    if ((key === 'dynamicCoverAccent' || key === 'coverColorEverywhere') && el.checked) {
      patch.customAccentHex = null;
      if (key === 'coverColorEverywhere') patch.dynamicCoverAccent = true;
    }
    state.settings = await window.qwsturs.updateSettings(patch);
    if ((key === 'dynamicCoverAccent' || key === 'coverColorEverywhere') && el.checked) {
      const t = getCurrentTrack();
      if (t?.coverUrl) state.coverAccentHex = await extractDominantColor(t.coverUrl);
    }
    applySettingsToDom();
    if (key === 'dynamicCoverAccent' || key === 'coverColorEverywhere') {
      renderCurrentView(false);
    }
    if (key === 'ecoModeEnabled') {
      showToast(el.checked ? 'Эко-режим включён' : 'Эко-режим выключен');
    } else if (key === 'discordRpcShowTelegram') {
      showToast(el.checked ? 'Кнопка ТГК в Discord включена' : 'Кнопка ТГК в Discord скрыта');
    }
    if ((key === 'blockPhonkEnabled' || key === 'blockMadkidEnabled') && el.checked) {
      const blockFn = (t) =>
        (state.settings.blockPhonkEnabled && isBlockedPhonkTrack(t)) ||
        (state.settings.blockMadkidEnabled && isBlockedMadkidTrack(t));
      const cur = getCurrentTrack();
      if (state.queue.length) {
        const curIdx = state.currentIndex;
        const nextQueue = [];
        let nextIdx = 0;
        for (let i = 0; i < state.queue.length; i++) {
          if (!blockFn(state.queue[i])) {
            if (i < curIdx) nextIdx++;
            nextQueue.push(state.queue[i]);
          }
        }
        state.queue = nextQueue;
        state.currentIndex = Math.min(nextIdx, Math.max(0, nextQueue.length - 1));
        if (cur && blockFn(cur) && state.queue.length) {
          loadAndPlayCurrent(false);
        } else {
          renderDrawerContent();
        }
      }
      if (state.isWaveMode && state.queue.length < 4) maybeExtendWaveQueue();
    }
    return;
  }
  if (el.id === 'toggle-autostart' || el.id === 'toggle-autostart-min') {
    const enabled = document.getElementById('toggle-autostart')?.checked;
    const minimized = document.getElementById('toggle-autostart-min')?.checked;
    const res = await window.qwsturs.setAutostart(enabled, minimized);
    state.settings = res.settings;
    showToast(enabled ? 'Автозапуск включён' : 'Автозапуск выключен');
    return;
  }
  if (el.id === 'eq-enabled-toggle') {
    const nextEq = { ...(state.settings.equalizer || {}), enabled: el.checked };
    audio.applyEqualizer(nextEq);
    state.settings = await window.qwsturs.updateSettings({ equalizer: nextEq });
    return;
  }
  if (el.id === 'custom-accent-picker') {
    state.settings = await window.qwsturs.updateSettings({ customAccentHex: el.value });
    applySettingsToDom();
    renderCurrentView(false);
  }
}

function handleGlobalInput(e) {
  const el = e.target;
  if (el.dataset.eqBand !== undefined) {
    const idx = Number(el.dataset.eqBand);
    const val = Number(el.value);
    const label = document.getElementById(`eq-val-${idx}`);
    if (label) label.textContent = `${val > 0 ? '+' : ''}${val.toFixed(1)} дБ`;
    const gains = [...(state.settings.equalizer?.bandGainsDb || [0, 0, 0, 0, 0])];
    gains[idx] = val;
    const nextEq = { ...(state.settings.equalizer || {}), enabled: true, preset: 'CUSTOM', bandGainsDb: gains };
    state.settings.equalizer = nextEq;
    audio.applyEqualizer(nextEq);
    window.qwsturs.updateSettings({ equalizer: nextEq });
    return;
  }
  if (el.id === 'eq-bass-slider') {
    const strength = Number(el.value) / 100;
    syncSliderProgress(el, `${el.value}%`);
    const lbl = document.getElementById('eq-bass-label');
    if (lbl) lbl.textContent = `Уровень: ${el.value}%`;
    const nextEq = { ...(state.settings.equalizer || {}), enabled: true, bassBoostStrength: strength };
    state.settings.equalizer = nextEq;
    audio.applyEqualizer(nextEq);
    window.qwsturs.updateSettings({ equalizer: nextEq });
  }
}

async function handleToggleLike(track) {
  const res = await window.qwsturs.toggleLike(track);
  state.queue = state.queue.map(t => (t.id === track.id ? { ...t, isLiked: res.isLiked } : t));
  updatePlayerChrome();
  await refreshBootstrapData();
  showToast(res.isLiked ? `«${track.title}» добавлен в «Мне нравится»` : 'Убрано из «Мне нравится»');
}

async function handleDownloadTrack(track) {
  if (track.localFilePath) {
    showToast('Трек уже в офлайне');
    return;
  }
  showToast(`Скачиваем «${track.title}»…`);
  try {
    await window.qwsturs.downloadTrack(track);
    showToast(`«${track.title}» сохранён в офлайн`);
  } catch (err) {
    showToast(err.message || 'Не удалось скачать трек');
  }
}

async function handleExportTrack(track) {
  showToast(`Сохраняем MP3 и обложку «${track.title}»…`);
  try {
    const res = await window.qwsturs.exportTrack(track);
    const extra = res?.coverName ? ' + обложка' : '';
    showToast(`Сохранено: ${res?.mp3Name || track.title}${extra}`);
  } catch (err) {
    showToast(err.message || 'Не удалось сохранить MP3');
  }
}

function runQuickMix(query, title) {
  navigateTo('search');
  state.search.query = query;
  renderCurrentView(true);
  onSearchInput(query);
  showToast(`Подборка «${title}»`);
}

function navigateTo(view) {
  const changed = state.view !== view || !!state.selectedPlaylistId;
  state.view = view;
  if (view !== 'library') state.selectedPlaylistId = null;
  state.selectionMode = false;
  state.selectedIds.clear();
  renderSidebar();
  renderCurrentView(changed);
}

function toggleDrawer(tab) {
  if (state.drawerOpen && state.drawerTab === tab) {
    state.drawerOpen = false;
  } else {
    state.drawerOpen = true;
    state.drawerTab = tab;
  }
  renderDrawerContent();
}

function setFullscreen(open) {
  state.fullscreenOpen = open;
  if (!open && state.fullscreenCustomizing) {
    setFullscreenCustomizeMode(false);
  }
  document.body.classList.toggle('fs-open', open);
  const fsEl = document.getElementById('fullscreen-player');
  fsEl.classList.toggle('is-open', open);
  fsEl.inert = !open;
  if (open) {
    updatePlayerChrome();
    renderLyricsViews();
    startWaveformLoop();
  }
  syncVideoCanvasElement();
  scheduleVideoCanvasAutoShow();
  updateAutoClipFloatingLyric();
}

function getHiddenPlayerElementSet() {
  return new Set(Array.isArray(state.settings.hiddenPlayerElements) ? state.settings.hiddenPlayerElements : []);
}

async function setPlayerElementHidden(customId, hidden) {
  const set = getHiddenPlayerElementSet();
  if (hidden) set.add(customId);
  else set.delete(customId);
  state.settings = await window.qwsturs.updateSettings({ hiddenPlayerElements: [...set] });
  applySettingsToDom();
  if (state.view === 'settings') renderCurrentView(false);
}

function renderFullscreenCustomizerTray() {
  const listEl = document.getElementById('fs-customizer-tray-list');
  if (!listEl) return;
  const hiddenSet = getHiddenPlayerElementSet();
  const hiddenItems = PLAYER_CUSTOM_ITEMS.filter(item => hiddenSet.has(item.id));
  if (!hiddenItems.length) {
    listEl.innerHTML = `<div class="fs-tray-empty">Все кнопки на месте. Нажмите на любую подсвеченную кнопку в плеере, чтобы убрать её сюда.</div>`;
    return;
  }
  listEl.innerHTML = hiddenItems.map(item => `
    <button
      type="button"
      class="fs-tray-chip"
      data-tray-restore-id="${esc(item.id)}"
      data-tray-restore-label="${esc(item.label)}"
      title="Зажмите и перетащите на плеер, чтобы вернуть"
    >${esc(item.label)}</button>
  `).join('');
}

function setFullscreenCustomizeMode(enabled) {
  state.fullscreenCustomizing = !!enabled;
  const fsEl = document.getElementById('fullscreen-player');
  const banner = document.getElementById('fs-customize-banner');
  const tray = document.getElementById('fs-customizer-tray');
  const btn = document.getElementById('fs-customize-btn');
  if (!fsEl) return;

  fsEl.classList.toggle('is-customizing', state.fullscreenCustomizing);
  fsEl.classList.remove('is-restore-drop-ready');
  if (banner) {
    banner.classList.toggle('hidden', !state.fullscreenCustomizing);
    banner.setAttribute('aria-hidden', state.fullscreenCustomizing ? 'false' : 'true');
  }
  if (tray) {
    tray.classList.toggle('hidden', !state.fullscreenCustomizing);
    tray.classList.toggle('is-drop-target', false);
    tray.setAttribute('aria-hidden', state.fullscreenCustomizing ? 'false' : 'true');
  }
  if (btn) {
    btn.classList.toggle('active', state.fullscreenCustomizing);
    btn.setAttribute('aria-pressed', state.fullscreenCustomizing ? 'true' : 'false');
  }
  if (state.fullscreenCustomizing) {
    renderFullscreenCustomizerTray();
  }
}

function bindFullscreenCustomizer() {
  const fsEl = document.getElementById('fullscreen-player');
  const cornerBtn = document.getElementById('fs-customize-btn');
  const doneBtn = document.getElementById('fs-customize-done');
  const restoreAllBtn = document.getElementById('fs-customize-restore-all');
  const tray = document.getElementById('fs-customizer-tray');
  const trayList = document.getElementById('fs-customizer-tray-list');
  if (!fsEl || !cornerBtn || !tray || !trayList) return;

  cornerBtn.addEventListener('click', () => {
    setFullscreenCustomizeMode(!state.fullscreenCustomizing);
  });
  doneBtn?.addEventListener('click', () => setFullscreenCustomizeMode(false));
  restoreAllBtn?.addEventListener('click', async () => {
    state.settings = await window.qwsturs.updateSettings({ hiddenPlayerElements: [] });
    applySettingsToDom();
    showToast('Все кнопки восстановлены');
  });

  // Intercept player button clicks while customizing so they toggle removal instead of triggering playback
  fsEl.addEventListener('click', (e) => {
    if (!state.fullscreenCustomizing) return;
    if (e.target.closest('#fs-customize-btn, #fs-customize-banner, #fs-customizer-tray, #fs-close')) return;
    const customTarget = e.target.closest('[data-custom-id]');
    if (!customTarget) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    const customId = customTarget.dataset.customId;
    if (customId && !state._fsDragJustHandled) {
      const label = customTarget.dataset.customLabel || customId;
      setPlayerElementHidden(customId, true);
      showToast(`Убрано: ${label}`);
    }
    state._fsDragJustHandled = false;
  }, true);

  const startRopeDrag = ({ mode, customId, label, sourceEl, startX, startY }) => {
    let moved = false;
    let curX = startX;
    let curY = startY;
    let prevX = startX;
    let angle = 0;
    let angVel = 0;
    let rafId = 0;
    let ghost = null;

    const createGhost = () => {
      ghost = document.createElement('div');
      ghost.className = 'rope-drag-ghost';
      ghost.textContent = label;
      document.body.appendChild(ghost);
      sourceEl?.classList.add('is-dragging-source');
      stepPendulum();
    };

    const stepPendulum = () => {
      if (!ghost) return;
      const dx = curX - prevX;
      prevX = curX;
      const targetForce = Math.max(-24, Math.min(24, -dx * 0.45));
      const accel = (targetForce - angle) * 0.16 - angVel * 0.24;
      angVel += accel;
      angle = Math.max(-22, Math.min(22, angle + angVel));
      const tx = Math.round(curX - ghost.offsetWidth / 2);
      const ty = Math.round(curY + 8);
      ghost.style.transform = `translate3d(${tx}px, ${ty}px, 0) rotate(${angle.toFixed(2)}deg)`;
      rafId = requestAnimationFrame(stepPendulum);
    };

    const updateDropZoneVisuals = () => {
      const trayRect = tray.getBoundingClientRect();
      const insideTray = curX <= trayRect.right + 20 && curY >= trayRect.top - 24 && curY <= trayRect.bottom + 24;
      if (mode === 'restore') {
        fsEl.classList.toggle('is-restore-drop-ready', !insideTray);
      } else {
        tray.classList.toggle('is-drop-target', insideTray);
      }
    };

    const onMove = (ev) => {
      curX = ev.clientX;
      curY = ev.clientY;
      if (!moved && Math.hypot(curX - startX, curY - startY) >= 6) {
        moved = true;
        createGhost();
      }
      if (moved) updateDropZoneVisuals();
    };

    const onEnd = () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onEnd);
      window.removeEventListener('pointercancel', onEnd);
      if (rafId) cancelAnimationFrame(rafId);
      if (ghost) {
        ghost.remove();
        ghost = null;
      }
      sourceEl?.classList.remove('is-dragging-source');
      fsEl.classList.remove('is-restore-drop-ready');
      tray.classList.remove('is-drop-target');

      if (!moved) return;
      state._fsDragJustHandled = true;
      setTimeout(() => { state._fsDragJustHandled = false; }, 80);

      const trayRect = tray.getBoundingClientRect();
      const insideTray = curX <= trayRect.right + 20 && curY >= trayRect.top - 24 && curY <= trayRect.bottom + 24;
      if (mode === 'restore') {
        if (!insideTray) {
          setPlayerElementHidden(customId, false);
          showToast(`Возвращено: ${label}`);
        }
      } else if (mode === 'remove') {
        if (insideTray) {
          setPlayerElementHidden(customId, true);
          showToast(`Убрано: ${label}`);
        }
      }
    };

    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onEnd);
    window.addEventListener('pointercancel', onEnd);
  };

  trayList.addEventListener('pointerdown', (e) => {
    const chip = e.target.closest('[data-tray-restore-id]');
    if (!chip || e.button !== 0) return;
    e.preventDefault();
    startRopeDrag({
      mode: 'restore',
      customId: chip.dataset.trayRestoreId,
      label: chip.dataset.trayRestoreLabel || chip.dataset.trayRestoreId,
      sourceEl: chip,
      startX: e.clientX,
      startY: e.clientY
    });
  });

  fsEl.addEventListener('pointerdown', (e) => {
    if (!state.fullscreenCustomizing || e.button !== 0) return;
    if (e.target.closest('#fs-customize-btn, #fs-customize-banner, #fs-customizer-tray, #fs-close')) return;
    const customTarget = e.target.closest('[data-custom-id]');
    if (!customTarget) return;
    startRopeDrag({
      mode: 'remove',
      customId: customTarget.dataset.customId,
      label: customTarget.dataset.customLabel || customTarget.dataset.customId,
      sourceEl: customTarget,
      startX: e.clientX,
      startY: e.clientY
    });
  }, true);
}

function openArtistOrPicker(artistStr, beforeOpen = null) {
  const list = splitArtists(artistStr);
  if (!list.length) return;
  if (list.length === 1) {
    if (beforeOpen) beforeOpen();
    openArtistProfile(list[0]);
    return;
  }
  openModal(`
    <h1 id="dialog-title" class="modal-title">Выберите артиста</h1>
    <p class="modal-desc">У этого трека несколько исполнителей:</p>
    <div style="display:flex;flex-direction:column;gap:8px;">
      ${list.map((name, i) => `
        <button type="button" class="btn artist-pick-btn" data-pick-artist="${esc(name)}">
          <span>${esc(name)}</span>
          <span style="opacity:0.65;">→</span>
        </button>
      `).join('')}
    </div>
    <div class="modal-actions">
      <form method="dialog"><button class="btn btn-sm" value="cancel">Отмена</button></form>
    </div>
  `);
  document.querySelectorAll('[data-pick-artist]').forEach(btn => {
    btn.onclick = () => {
      closeModal();
      if (beforeOpen) beforeOpen();
      openArtistProfile(btn.dataset.pickArtist);
    };
  });
}

function openSharePlaylistModal(plId) {
  const isLiked = plId === '__LIKED__';
  const pl = isLiked
    ? { id: '__LIKED__', title: 'Мне нравится' }
    : state.playlists.find(p => p.id === plId);
  if (!pl) return;
  const uid = pl.yandexOwnerUid || state.session.yandexUid;
  const yandexUrl = (pl.isYandex && pl.yandexKind != null && uid)
    ? `https://music.yandex.ru/users/${encodeURIComponent(uid)}/playlists/${pl.yandexKind}`
    : (isLiked && state.session.yandexUid ? `https://music.yandex.ru/users/${encodeURIComponent(state.session.yandexUid)}/playlists/3` : null);

  openModal(`
    <h1 id="dialog-title" class="modal-title">Поделиться: ${esc(pl.title)}</h1>
    <p class="modal-desc">${yandexUrl ? 'Выберите способ отправки плейлиста:' : 'Вы не вошли в Яндекс — можете экспортировать файл или скопировать ссылки/список:'}</p>
    <div style="display:flex;flex-direction:column;gap:8px;">
      ${yandexUrl ? `
        <button type="button" id="m-share-link" class="btn btn-primary">Скопировать ссылку Яндекса</button>
      ` : `
        <button type="button" id="m-share-text" class="btn">Скопировать список треков (текст / Яндекс)</button>
      `}
      <button type="button" id="m-share-file" class="btn">Сохранить в файл (.qwsturs.json)</button>
    </div>
    <div class="modal-actions">
      <form method="dialog"><button class="btn btn-sm" value="cancel">Закрыть</button></form>
    </div>
  `);

  document.getElementById('m-share-link')?.addEventListener('click', async () => {
    await navigator.clipboard.writeText(yandexUrl).catch(() => {});
    closeModal();
    showToast('Ссылка на плейлист скопирована');
  });
  document.getElementById('m-share-text')?.addEventListener('click', async () => {
    const tracks = isLiked ? state.likedTracks : state.selectedPlaylistTracks;
    const txt = (tracks || []).map((t, i) => {
      const link = t.yandexId ? ` https://music.yandex.ru/track/${t.yandexId}` : '';
      return `${i + 1}. ${t.artist} — ${t.title}${link}`;
    }).join('\n');
    await navigator.clipboard.writeText(txt).catch(() => {});
    closeModal();
    showToast('Список треков скопирован в буфер');
  });
  document.getElementById('m-share-file').onclick = async () => {
    try {
      const res = await window.qwsturs.exportPlaylistFile(plId);
      closeModal();
      if (!res?.canceled) showToast(`Файл сохранён (${res.count} треков)`);
    } catch (err) {
      showToast(err?.message || 'Не удалось сохранить файл');
    }
  };
}

async function openArtistProfile(artistName) {
  const prev = state.view !== 'artist' ? state.view : (state.artistProfile?.prevView || 'home');
  state.artistProfile = { loading: true, name: artistName, data: null, error: null, prevView: prev };
  state.view = 'artist';
  renderSidebar();
  renderCurrentView(true);
  try {
    const data = await window.qwsturs.getArtistProfile(artistName);
    if (state.view === 'artist' && state.artistProfile.name === artistName) {
      state.artistProfile = { loading: false, name: artistName, data, error: null, prevView: prev };
      renderCurrentView(false);
    }
  } catch (err) {
    if (state.view === 'artist' && state.artistProfile.name === artistName) {
      state.artistProfile = { loading: false, name: artistName, data: null, error: err?.message || 'Ошибка загрузки', prevView: prev };
      renderCurrentView(false);
    }
  }
}

// -----------------------------------------------------------------------------
// Native <dialog> Modals
// -----------------------------------------------------------------------------
function openModal(html) {
  const dialog = document.getElementById('app-dialog');
  const box = document.getElementById('modal-box');
  box.innerHTML = html;
  if (!dialog.open) {
    dialog.showModal();
  }
}

function closeModal() {
  const dialog = document.getElementById('app-dialog');
  if (dialog.open) {
    dialog.close();
  }
}

function openWelcomeAuthModal() {
  openModal(`
    <h1 id="dialog-title" class="modal-title">Вход в QWave</h1>
    <p class="modal-desc">Подключите Яндекс Музыку для синхронизации лайков и плейлистов или продолжите в гостевом режиме.</p>
    <div style="display:flex;flex-direction:column;gap:10px;">
      <button type="button" id="m-yandex-oauth" class="btn btn-primary" autofocus>Войти через Яндекс Музыку</button>
      <div style="display:flex;gap:8px;">
        <label for="m-token-input" class="visually-hidden">OAuth-токен Яндекс Музыки</label>
        <input id="m-token-input" class="text-input" placeholder="Или вставьте OAuth-токен…" />
        <button type="button" id="m-token-submit" class="btn btn-sm">ОК</button>
      </div>
      <button type="button" id="m-guest-btn" class="btn">Продолжить как гость</button>
    </div>
  `);
  document.getElementById('m-yandex-oauth').onclick = async () => {
    const res = await window.qwsturs.openYandexAuth();
    if (res.ok) {
      state.session = res.session;
      closeModal();
      renderSidebar();
      showToast('Яндекс Музыка подключена. Синхронизация…');
      window.qwsturs.syncYandex().then(() => refreshBootstrapData()).catch(() => {});
    } else if (res.error) {
      showToast(res.error);
    }
  };
  document.getElementById('m-token-submit').onclick = async () => {
    const tok = document.getElementById('m-token-input').value.trim();
    if (!tok) return;
    try {
      state.session = await window.qwsturs.submitYandexToken(tok);
      closeModal();
      renderSidebar();
      showToast('Токен принят. Синхронизация…');
      window.qwsturs.syncYandex().then(() => refreshBootstrapData()).catch(() => {});
    } catch (err) {
      showToast(err.message || 'Неверный токен');
    }
  };
  document.getElementById('m-guest-btn').onclick = async () => {
    state.session = await window.qwsturs.continueGuest();
    closeModal();
    renderSidebar();
  };
}

function openCreatePlaylistModal(initialTracks = []) {
  openModal(`
    <h1 id="dialog-title" class="modal-title">Новый плейлист</h1>
    <p class="modal-desc">${initialTracks.length ? `Треков для добавления: ${initialTracks.length}` : 'Задайте название подборки.'}</p>
    <label for="m-pl-name" class="visually-hidden">Название плейлиста</label>
    <input id="m-pl-name" class="text-input" placeholder="Название плейлиста" autofocus />
    <div class="modal-actions">
      <form method="dialog"><button class="btn btn-sm" value="cancel">Отмена</button></form>
      <button type="button" id="m-create" class="btn btn-primary btn-sm">Создать</button>
    </div>
  `);
  document.getElementById('m-create').onclick = async () => {
    const title = document.getElementById('m-pl-name').value.trim() || 'Новый плейлист';
    await window.qwsturs.createPlaylist({ title, tracks: initialTracks });
    closeModal();
    await refreshBootstrapData();
    showToast(`Плейлист «${title}» создан`);
  };
}

function openTransferModal(tracks) {
  openModal(`
    <h1 id="dialog-title" class="modal-title">Добавить в плейлист (${tracks.length})</h1>
    <p class="modal-desc">Порядок треков 1 → 2 → 3 сохранится.</p>
    <div style="display:flex;flex-direction:column;gap:8px;max-height:240px;overflow-y:auto;overscroll-behavior:contain;">
      ${state.playlists.map(p => `
        <button type="button" class="btn" style="justify-content:space-between;" data-transfer-target="${esc(p.id)}">
          <span>${esc(p.title)}</span>
          <span class="mono-time">${p.trackCount}</span>
        </button>
      `).join('')}
      <button type="button" id="m-transfer-new" class="btn btn-primary">Создать новый плейлист</button>
    </div>
    <div class="modal-actions">
      <form method="dialog"><button class="btn btn-sm" value="cancel">Закрыть</button></form>
    </div>
  `);
  document.getElementById('m-transfer-new').onclick = () => openCreatePlaylistModal(tracks);
  document.querySelectorAll('[data-transfer-target]').forEach(btn => {
    btn.onclick = async () => {
      const res = await window.qwsturs.addTracksToPlaylistOrdered(btn.dataset.transferTarget, tracks);
      closeModal();
      state.selectionMode = false;
      state.selectedIds.clear();
      await refreshBootstrapData();
      showToast(`Добавлено треков: ${res.added}`);
    };
  });
}

function openCustomizePlaylistModal(playlistId) {
  const pl = state.playlists.find(p => p.id === playlistId);
  if (!pl) return;
  let pickedCover = pl.coverUrl || null;
  let coverMode = pl.customCoverPreset ? 'preset' : pl.customCoverLocal ? 'file' : 'auto';
  let selectedBgId = pl.customCoverPreset?.bgId || PLAYLIST_COVER_PRESETS[0].id;
  let selectedIconKey = pl.customCoverPreset?.iconKey || 'music';

  openModal(`
    <h1 id="dialog-title" class="modal-title">Оформление плейлиста</h1>
    <div style="display:flex;flex-direction:column;gap:12px;margin-top:12px;">
      <div>
        <label for="m-edit-title" class="setting-desc" style="display:block;margin-bottom:4px;">Название</label>
        <input id="m-edit-title" class="text-input" value="${esc(pl.title)}" placeholder="Название" autofocus />
      </div>
      <div>
        <label for="m-edit-desc" class="setting-desc" style="display:block;margin-bottom:4px;">Описание</label>
        <input id="m-edit-desc" class="text-input" value="${esc(pl.description || '')}" placeholder="Описание" />
      </div>
      <div style="display:flex;align-items:center;justify-content:space-between;">
        <label for="m-edit-color" style="font-size:13px;">Акцентный цвет</label>
        <input id="m-edit-color" type="color" class="accent-color-input" value="${esc(pl.customAccentHex || '#7CC4FA')}" />
      </div>

      <div>
        <div class="setting-desc" style="margin-bottom:6px;">Обложка</div>
        <div class="chip-row" style="margin-bottom:10px;">
          <button type="button" class="chip ${coverMode === 'auto' ? 'active' : ''}" data-cover-mode="auto">Коллаж (авто)</button>
          <button type="button" class="chip ${coverMode === 'preset' ? 'active' : ''}" data-cover-mode="preset">Пресет</button>
          <button type="button" class="chip ${coverMode === 'file' ? 'active' : ''}" data-cover-mode="file">Своё фото</button>
        </div>

        <div id="m-preset-panel" class="${coverMode === 'preset' ? '' : 'hidden'}">
          <div class="preset-bg-grid">
            ${PLAYLIST_COVER_PRESETS.map(p => `
              <button type="button" class="preset-bg-btn ${selectedBgId === p.id ? 'active' : ''}" data-preset-bg="${p.id}" style="background:${p.bg};color:${p.fg};" title="${esc(p.label)}">
                ${renderCoverIcon(selectedIconKey, 18)}
              </button>
            `).join('')}
          </div>
          <div class="chip-row" style="margin-top:8px;">
            ${PLAYLIST_COVER_ICONS.map(ic => `
              <button type="button" class="icon-pick-btn ${selectedIconKey === ic.id ? 'active' : ''}" data-preset-icon="${ic.id}" title="${esc(ic.label)}">
                ${renderCoverIcon(ic.id, 16)}
              </button>
            `).join('')}
          </div>
        </div>

        <div id="m-file-panel" class="${coverMode === 'file' ? '' : 'hidden'}">
          <button type="button" id="m-pick-cover" class="btn btn-sm btn-icon-lead">${icons.image(15)}<span>Выбрать файл с диска…</span></button>
        </div>
      </div>
    </div>
    <div class="modal-actions">
      <form method="dialog"><button class="btn btn-sm" value="cancel">Отмена</button></form>
      <button type="button" id="m-save-pl" class="btn btn-primary btn-sm">Сохранить</button>
    </div>
  `);

  const modalBox = document.getElementById('modal-box');
  const syncModeUi = () => {
    modalBox.querySelectorAll('[data-cover-mode]').forEach(b => b.classList.toggle('active', b.dataset.coverMode === coverMode));
    document.getElementById('m-preset-panel').classList.toggle('hidden', coverMode !== 'preset');
    document.getElementById('m-file-panel').classList.toggle('hidden', coverMode !== 'file');
    modalBox.querySelectorAll('[data-preset-bg]').forEach(b => {
      b.classList.toggle('active', b.dataset.presetBg === selectedBgId);
      b.innerHTML = renderCoverIcon(selectedIconKey, 18);
    });
    modalBox.querySelectorAll('[data-preset-icon]').forEach(b => b.classList.toggle('active', b.dataset.presetIcon === selectedIconKey));
  };

  modalBox.querySelectorAll('[data-cover-mode]').forEach(b => {
    b.onclick = () => { coverMode = b.dataset.coverMode; syncModeUi(); };
  });
  modalBox.querySelectorAll('[data-preset-bg]').forEach(b => {
    b.onclick = () => { selectedBgId = b.dataset.presetBg; syncModeUi(); };
  });
  modalBox.querySelectorAll('[data-preset-icon]').forEach(b => {
    b.onclick = () => { selectedIconKey = b.dataset.presetIcon; syncModeUi(); };
  });

  document.getElementById('m-pick-cover').onclick = async () => {
    const uri = await window.qwsturs.pickImageFile();
    if (uri) {
      pickedCover = uri;
      coverMode = 'file';
      syncModeUi();
      showToast('Обложка выбрана');
    }
  };

  document.getElementById('m-save-pl').onclick = async () => {
    const presetObj = coverMode === 'preset' ? { bgId: selectedBgId, iconKey: selectedIconKey } : null;
    await window.qwsturs.updatePlaylistAppearance(playlistId, {
      title: document.getElementById('m-edit-title').value,
      description: document.getElementById('m-edit-desc').value,
      customAccentHex: document.getElementById('m-edit-color').value,
      customCoverPreset: presetObj,
      coverUrl: coverMode === 'file' ? pickedCover : (coverMode === 'auto' ? null : pl.coverUrl),
      customCoverLocal: coverMode === 'file' && !!pickedCover
    });
    closeModal();
    await refreshBootstrapData();
    showToast('Оформление обновлено');
  };
}

// -----------------------------------------------------------------------------
// IPC Push Listeners & Desktop Keyboard Shortcuts
// -----------------------------------------------------------------------------
function bindIpcListeners() {
  window.qwsturs.onSearchProgress((u) => {
    if (u.searchId !== state.search.seq) return;
    state.search.onlineResults = u.tracks || [];
    state.search.isSearchingOnline = u.isStillSearching && !state.search.onlineResults.length;
    state.search.isLoadingMore = u.isStillSearching && state.search.onlineResults.length > 0;
    if (state.view === 'search') patchSearchResultsOnly();
    renderGlobalSearchPopover();
  });

  window.qwsturs.onSyncProgress((p) => {
    state.syncStatus = p.message || '';
    if (state.view === 'library') renderCurrentView(false);
  });

  let bootstrapDebounceTimer = null;
  function scheduleRefreshBootstrap(delayMs = 800) {
    if (bootstrapDebounceTimer) clearTimeout(bootstrapDebounceTimer);
    bootstrapDebounceTimer = setTimeout(() => {
      bootstrapDebounceTimer = null;
      refreshBootstrapData();
    }, delayMs);
  }

  function applyTrackOfflineInMemory(trackId, localFilePath) {
    const lists = [state.likedTracks, state.selectedPlaylistTracks, state.queue, state.recentTracks, state.chartTracks, state.search.onlineResults];
    for (const list of lists) {
      if (!Array.isArray(list)) continue;
      for (const item of list) {
        if (item && item.id === trackId) {
          item.localFilePath = localFilePath || item.localFilePath || 'cached';
        }
      }
    }
  }

  function patchTrackDownloadInDom(d) {
    if (!d || !d.trackId || typeof CSS === 'undefined' || !CSS.escape) return;
    const rows = document.querySelectorAll(`.track-row[data-track-id="${CSS.escape(d.trackId)}"]`);
    rows.forEach((row) => {
      const badgesEl = row.querySelector('.track-badges');
      const dlBtn = row.querySelector('[data-action="download"]');
      if (d.done) {
        if (badgesEl) badgesEl.innerHTML = '<span class="offline-badge">Офлайн</span>';
        if (dlBtn) {
          dlBtn.classList.add('is-offline');
          dlBtn.setAttribute('aria-label', 'Уже в офлайне');
          dlBtn.setAttribute('title', 'Уже в офлайне');
          dlBtn.innerHTML = icons.check(15);
        }
      } else if (d.isDownloading) {
        if (badgesEl) {
          const pct = Math.round((d.progress || 0) * 100);
          badgesEl.innerHTML = `<span class="loading-pill"><span class="spinner" aria-hidden="true"></span>${pct}%</span>`;
        }
      } else {
        if (badgesEl) badgesEl.innerHTML = '';
      }
    });
  }

  window.qwsturs.onDownloadProgress((d) => {
    state.downloads[d.trackId] = d;
    if (d.done) {
      applyTrackOfflineInMemory(d.trackId, d.localFilePath);
      patchTrackDownloadInDom(d);
      if (!d.batch && !state.playlistDownload?.active) {
        scheduleRefreshBootstrap(700);
      }
    } else {
      patchTrackDownloadInDom(d);
    }
  });

  window.qwsturs.onPlaylistDownloadProgress((p) => {
    const wasActive = !!(state.playlistDownload && state.playlistDownload.active);
    state.playlistDownload = p.active ? p : null;
    if (state.view === 'library') {
      if (wasActive !== !!p.active) {
        renderCurrentView(false);
      } else if (p.active) {
        const stopBtnSpan = document.querySelector('[data-ui="cancel-playlist-download"] span:last-child');
        if (stopBtnSpan) {
          stopBtnSpan.textContent = `Скачано ${p.completed}/${p.total} · Стоп`;
        }
      }
    }
  });

  window.qwsturs.onLocalScanProgress((p) => {
    state.localScanText = `Сканирование: ${p.scanned}/${p.total}`;
    if (state.view === 'offline') renderCurrentView(false);
  });

  window.qwsturs.onMediaControl(({ action }) => {
    if (action === 'toggle') audio.togglePlayPause();
    else if (action === 'next') playNextTrack(true);
    else if (action === 'prev') playPrevTrack();
    else if (action === 'pause') audio.pause();
  });

  window.qwsturs.onSettingsSynced((updated) => {
    state.settings = updated;
    applySettingsToDom();
    if (state.view === 'settings') renderCurrentView(false);
  });

  window.qwsturs.onLibraryChanged(() => {
    scheduleRefreshBootstrap(500);
  });
}

async function stepUiScale(delta) {
  const scales = UI_SCALE_OPTIONS.map(o => o.val);
  const cur = Number(state.settings.uiScale || 1.0);
  let idx = scales.findIndex(v => Math.abs(v - cur) < 0.02);
  if (idx < 0) idx = 2;
  const nextIdx = delta === 0 ? 2 : Math.max(0, Math.min(scales.length - 1, idx + delta));
  const nextScale = scales[nextIdx];
  state.settings = await window.qwsturs.updateSettings({ uiScale: nextScale });
  applySettingsToDom();
  if (state.view === 'settings') renderCurrentView(false);
  showToast(`Масштаб: ${Math.round(nextScale * 100)}%`);
}

function bindKeyboardShortcuts() {
  window.addEventListener('keydown', (e) => {
    const tag = document.activeElement?.tagName;
    const isTyping = tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';

    if (e.key === 'Escape') {
      const ctxMenu = document.getElementById('context-menu');
      if (ctxMenu && !ctxMenu.classList.contains('hidden')) {
        closeContextMenu();
        return;
      }
      if (state.fullscreenOpen) {
        setFullscreen(false);
        return;
      }
    }
    const modKey = e.ctrlKey || e.metaKey;
    if (modKey && (e.key === '=' || e.key === '+')) {
      e.preventDefault();
      stepUiScale(1);
      return;
    }
    if (modKey && e.key === '-') {
      e.preventDefault();
      stepUiScale(-1);
      return;
    }
    if (modKey && e.key === '0') {
      e.preventDefault();
      stepUiScale(0);
      return;
    }
    if (modKey && e.key.toLowerCase() === 'f') {
      e.preventDefault();
      if (state.view === 'search') {
        const sp = document.getElementById('search-page-input');
        if (sp) { sp.focus(); sp.select(); return; }
      }
      const gp = document.getElementById('global-search-input');
      if (gp) {
        gp.focus();
        gp.select();
        if (gp.value.trim()) {
          globalSearchOpen = true;
          renderGlobalSearchPopover();
        }
      }
      return;
    }
    if (modKey && e.key.toLowerCase() === 'l') {
      e.preventDefault();
      toggleDrawer('lyrics');
      return;
    }
    if (modKey && e.key.toLowerCase() === 'e') {
      e.preventDefault();
      navigateTo('equalizer');
      return;
    }
    if (modKey && e.key === 'ArrowRight') {
      e.preventDefault();
      playNextTrack(true);
      return;
    }
    if (modKey && e.key === 'ArrowLeft') {
      e.preventDefault();
      playPrevTrack();
      return;
    }
    if (!isTyping && e.code === 'Space' && !e.target.closest('button, a, input, textarea, select, [role="tab"], [role="menuitem"], dialog')) {
      e.preventDefault();
      audio.togglePlayPause();
    }
  });
}

function showToast(msg) {
  const cont = document.getElementById('toast-container');
  while (cont.children.length >= 3) {
    cont.firstElementChild.remove();
  }
  const el = document.createElement('div');
  el.className = 'toast';
  el.textContent = msg;
  cont.appendChild(el);
  setTimeout(() => {
    el.classList.add('leaving');
    setTimeout(() => el.remove(), 160);
  }, 3200);
}

init();

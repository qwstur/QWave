'use strict';

const fs = require('fs');
const path = require('path');
const os = require('os');

const IS_MAC = process.platform === 'darwin';
const IS_WIN = process.platform === 'win32';
const XDG_CONFIG = process.env.XDG_CONFIG_HOME || path.join(os.homedir(), '.config');
const XDG_DATA = process.env.XDG_DATA_HOME || path.join(os.homedir(), '.local', 'share');

const CONFIG_DIR = IS_MAC
  ? path.join(os.homedir(), 'Library', 'Application Support', 'QWave')
  : IS_WIN
    ? path.join(process.env.APPDATA || path.join(os.homedir(), 'AppData', 'Roaming'), 'QWave')
    : path.join(XDG_CONFIG, 'qwsturs-music');
const DATA_DIR = IS_MAC
  ? path.join(os.homedir(), 'Library', 'Application Support', 'QWave', 'data')
  : IS_WIN
    ? path.join(process.env.LOCALAPPDATA || path.join(os.homedir(), 'AppData', 'Local'), 'QWave')
    : path.join(XDG_DATA, 'qwsturs-music');
const TRACKS_DIR = path.join(DATA_DIR, 'tracks');
const COVERS_DIR = path.join(DATA_DIR, 'covers');
const STREAM_CACHE_DIR = path.join(DATA_DIR, 'stream_tracks_cache');
const DB_FILE = path.join(CONFIG_DIR, 'library.json');
const LYRICS_FILE = path.join(CONFIG_DIR, 'lyrics-cache.json');

const DEFAULT_SETTINGS = {
  themePreset: 'LIQUID_GLASS',
  surfaceStyle: 'LIQUID_GLASS',
  playerStyle: 'IMMERSIVE_WAVEFORM',
  animationStyle: 'LIQUID_SPRING',
  customAccentHex: null,
  fontChoice: 'PLUS_JAKARTA',
  uiScale: 1.0,
  listDensity: 'normal', // compact | normal | spacious
  cornerStyle: 'rounded', // sharp | rounded | soft
  dynamicCoverAccent: true,
  coverColorEverywhere: false,
  waveConfig: {
    mood: 'default',
    novelty: 'balanced', // familiar | balanced | discovery
    language: 'all',     // all | ru | intl
    sourcePlaylistId: null,
    excludeLiked: false
  },
  audioQuality: 'HIGH',
  preferUncensored: true,
  useYandexRotor: false,
  youtubeBypassEnabled: true,
  proxyMode: 'direct', // direct | auto | custom
  proxyUrl: 'http://127.0.0.1:7890',
  crossfadeSec: 4,
  ecoModeEnabled: false,
  offlineModeOnly: false,
  autoDownloadOnLike: 'OFF', // OFF | WIFI_ONLY | ALWAYS
  desktopNotifications: false,
  discordRpcEnabled: true,
  discordRpcShowTelegram: true,
  minimizeToTray: true,
  autostartEnabled: false,
  autostartMinimized: false,
  windowBounds: null,
  hiddenPlayerElements: [],
  secretSettingsUnlocked: false,
  airfryerModeEnabled: false,
  blockMadkidEnabled: false,
  blockPhonkEnabled: false,
  volume: 0.85,
  playbackRate: 1.0,
  equalizer: {
    enabled: false,
    preset: 'FLAT',
    bandGainsDb: [0, 0, 0, 0, 0],
    bassBoostStrength: 0
  },
  localMusicFolders: [],
  exportFolder: ''
};

const DEFAULT_SESSION = {
  isYandexConnected: false,
  isGuestMode: false,
  yandexToken: null,
  yandexUid: null,
  displayName: null,
  login: null
};

class AppStore {
  constructor() {
    this.ensureDirs();
    this.db = this.loadJson(DB_FILE, {
      session: { ...DEFAULT_SESSION },
      settings: { ...DEFAULT_SETTINGS },
      tracks: {},       // trackId -> Track
      likedIds: [],     // ordered array (newest first)
      recentIds: [],    // ordered array (most recent first)
      playlists: [],    // Array<Playlist> with ordered trackIds
      localTrackIds: [], // indexed from user local folders
      waveFeedback: {}  // normKey -> { skipCount, lastSkipAt, nextEligibleAt, completedCount }
    });
    this.lyricsCache = this.loadJson(LYRICS_FILE, {});
    // Merge defaults for forward compatibility
    this.db.settings = {
      ...DEFAULT_SETTINGS,
      ...(this.db.settings || {}),
      equalizer: {
        ...DEFAULT_SETTINGS.equalizer,
        ...((this.db.settings && this.db.settings.equalizer) || {})
      },
      waveConfig: {
        ...DEFAULT_SETTINGS.waveConfig,
        ...((this.db.settings && this.db.settings.waveConfig) || {})
      }
    };
    this.db.session = { ...DEFAULT_SESSION, ...(this.db.session || {}) };
    if (!this.db.tracks) this.db.tracks = {};
    if (!Array.isArray(this.db.likedIds)) this.db.likedIds = [];
    if (!Array.isArray(this.db.recentIds)) this.db.recentIds = [];
    if (!Array.isArray(this.db.playlists)) this.db.playlists = [];
    if (!Array.isArray(this.db.localTrackIds)) this.db.localTrackIds = [];
    if (!this.db.waveFeedback || typeof this.db.waveFeedback !== 'object') this.db.waveFeedback = {};
    this._saveTimer = null;
    this._lyricsTimer = null;
  }

  ensureDirs() {
    for (const dir of [CONFIG_DIR, DATA_DIR, TRACKS_DIR, COVERS_DIR, STREAM_CACHE_DIR]) {
      fs.mkdirSync(dir, { recursive: true });
    }
  }

  loadJson(filePath, fallback) {
    try {
      if (fs.existsSync(filePath)) {
        const raw = fs.readFileSync(filePath, 'utf8');
        return JSON.parse(raw);
      }
    } catch (_) {
      // Corrupt file fallback
    }
    return JSON.parse(JSON.stringify(fallback));
  }

  scheduleSave() {
    if (this._saveTimer) clearTimeout(this._saveTimer);
    this._saveTimer = setTimeout(() => this.saveNow(), 180);
  }

  saveNow() {
    if (this._saveTimer) {
      clearTimeout(this._saveTimer);
      this._saveTimer = null;
    }
    try {
      this.ensureDirs();
      const tmp = `${DB_FILE}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(this.db, null, 2), 'utf8');
      fs.renameSync(tmp, DB_FILE);
    } catch (err) {
      console.error('[store] save failed:', err.message);
    }
  }

  saveLyricsNow() {
    if (this._lyricsTimer) {
      clearTimeout(this._lyricsTimer);
      this._lyricsTimer = null;
    }
    try {
      this.ensureDirs();
      const tmp = `${LYRICS_FILE}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(this.lyricsCache), 'utf8');
      fs.renameSync(tmp, LYRICS_FILE);
    } catch (err) {
      console.error('[store] lyrics save failed:', err.message);
    }
  }

  scheduleLyricsSave() {
    if (this._lyricsTimer) clearTimeout(this._lyricsTimer);
    this._lyricsTimer = setTimeout(() => this.saveLyricsNow(), 300);
  }

  getTracksDir() { return TRACKS_DIR; }
  getCoversDir() { return COVERS_DIR; }
  getStreamCacheDir() { return STREAM_CACHE_DIR; }

  getSession() {
    return {
      isYandexConnected: !!this.db.session.isYandexConnected,
      isGuestMode: !!this.db.session.isGuestMode,
      yandexUid: this.db.session.yandexUid || null,
      displayName: this.db.session.displayName || null,
      login: this.db.session.login || null,
      hasToken: !!this.db.session.yandexToken
    };
  }

  getYandexToken() {
    return this.db.session.yandexToken || null;
  }

  setSession(patch) {
    this.db.session = { ...this.db.session, ...patch };
    this.saveNow();
    return this.getSession();
  }

  getSettings() {
    return this.db.settings;
  }

  updateSettings(patch) {
    const next = { ...this.db.settings, ...patch };
    if (patch.equalizer) {
      next.equalizer = { ...this.db.settings.equalizer, ...patch.equalizer };
    }
    if (patch.waveConfig) {
      next.waveConfig = { ...this.db.settings.waveConfig, ...patch.waveConfig };
    }
    this.db.settings = next;
    this.scheduleSave();
    return this.db.settings;
  }

  upsertTrack(track) {
    if (!track || !track.id) return null;
    const prev = this.db.tracks[track.id] || {};
    const merged = {
      ...prev,
      ...track,
      isLiked: this.db.likedIds.includes(track.id) || !!track.isLiked,
      localFilePath: track.localFilePath || prev.localFilePath || null,
      fileSizeBytes: track.fileSizeBytes || prev.fileSizeBytes || 0,
      isLocalLibrary: track.isLocalLibrary ?? prev.isLocalLibrary ?? false,
      coverUrl: track.coverUrl || prev.coverUrl || null
    };
    if (merged.localFilePath && !fs.existsSync(merged.localFilePath)) {
      merged.localFilePath = null;
      merged.fileSizeBytes = 0;
    }
    this.db.tracks[track.id] = merged;
    this.scheduleSave();
    return merged;
  }

  upsertTracks(tracks) {
    const out = [];
    for (const t of tracks) {
      const m = this.upsertTrack(t);
      if (m) out.push(m);
    }
    return out;
  }

  getTrack(trackId) {
    const t = this.db.tracks[trackId];
    if (!t) return null;
    if (t.localFilePath && !fs.existsSync(t.localFilePath)) {
      t.localFilePath = null;
      t.fileSizeBytes = 0;
    }
    return { ...t, isLiked: this.db.likedIds.includes(t.id) };
  }

  /**
   * 0ms Offline lookup: matches by direct localFilePath, same ID, or normalized artist + title.
   */
  isValidLocalAudioFile(filePath, durationMs = 0) {
    if (!filePath || !fs.existsSync(filePath)) return false;
    try {
      const size = fs.statSync(filePath).size;
      if (size < 32_768) return false;
      // Reject 30-second snippet files (<950 KB) unless track metadata explicitly indicates a short track (<50s)
      const dur = Number(durationMs) || 0;
      if ((dur === 0 || dur >= 50_000) && size < 950_000) return false;
      return true;
    } catch (_) {
      return false;
    }
  }

  findLocalFileForTrack(track) {
    if (!track) return null;
    if (this.isValidLocalAudioFile(track.localFilePath, track.durationMs)) {
      return track.localFilePath;
    }
    const existing = this.db.tracks[track.id];
    if (existing && this.isValidLocalAudioFile(existing.localFilePath, existing.durationMs || track.durationMs)) {
      return existing.localFilePath;
    }
    const normTitle = normalizeMatch(track.title);
    const transTitle = transliterateCyr(normTitle);
    const normArtist = normalizeMatch(track.artist);
    const transArtist = transliterateCyr(normArtist);
    if (!normTitle) return null;

    for (const candidate of Object.values(this.db.tracks)) {
      if (!this.isValidLocalAudioFile(candidate.localFilePath, candidate.durationMs || track.durationMs)) continue;
      const cTitle = normalizeMatch(candidate.title);
      const transCTitle = transliterateCyr(cTitle);
      if (cTitle !== normTitle && transCTitle !== transTitle) continue;
      const cArtist = normalizeMatch(candidate.artist);
      const transCArtist = transliterateCyr(cArtist);
      if (
        !normArtist || !cArtist ||
        cArtist === normArtist || cArtist.includes(normArtist) || normArtist.includes(cArtist) ||
        (transArtist && transCArtist && (transCArtist === transArtist || transCArtist.includes(transArtist) || transArtist.includes(transCArtist)))
      ) {
        return candidate.localFilePath;
      }
    }
    return null;
  }

  annotateTrackWithOfflineState(track) {
    if (!track) return track;
    const localPath = this.findLocalFileForTrack(track);
    return {
      ...track,
      isLiked: this.db.likedIds.includes(track.id),
      localFilePath: localPath || track.localFilePath || null
    };
  }

  toggleLike(track) {
    const stored = this.upsertTrack(track);
    const idx = this.db.likedIds.indexOf(stored.id);
    let nowLiked = false;
    if (idx >= 0) {
      this.db.likedIds.splice(idx, 1);
      stored.isLiked = false;
      nowLiked = false;
    } else {
      this.db.likedIds.unshift(stored.id);
      stored.isLiked = true;
      nowLiked = true;
    }
    this.db.tracks[stored.id] = stored;
    this.scheduleSave();
    return { track: stored, isLiked: nowLiked };
  }

  markPlayed(track) {
    const stored = this.upsertTrack(track);
    if (!stored) return;
    this.db.recentIds = [stored.id, ...this.db.recentIds.filter(id => id !== stored.id)].slice(0, 80);
    this.scheduleSave();
  }

  getLikedTracks() {
    return this.db.likedIds.map(id => this.getTrack(id)).filter(Boolean);
  }

  getRecentTracks() {
    return this.db.recentIds.map(id => this.getTrack(id)).filter(Boolean);
  }

  getDownloadedTracks() {
    return Object.values(this.db.tracks)
      .filter(t => t.localFilePath && !t.isLocalLibrary && fs.existsSync(t.localFilePath))
      .map(t => ({ ...t, isLiked: this.db.likedIds.includes(t.id) }))
      .sort((a, b) => (b.downloadedAt || b.addedAt || 0) - (a.downloadedAt || a.addedAt || 0));
  }

  getLocalLibraryTracks() {
    return this.db.localTrackIds
      .map(id => this.getTrack(id))
      .filter(t => t && t.localFilePath && fs.existsSync(t.localFilePath));
  }

  setLocalLibraryTracks(tracks) {
    const oldSet = new Set(this.db.localTrackIds);
    const newIds = [];
    for (const t of tracks) {
      this.db.tracks[t.id] = {
        ...(this.db.tracks[t.id] || {}),
        ...t,
        isLocalLibrary: true,
        isLiked: this.db.likedIds.includes(t.id)
      };
      newIds.push(t.id);
      oldSet.delete(t.id);
    }
    // Remove stale local-only records that were deleted from disk
    for (const staleId of oldSet) {
      if (this.db.tracks[staleId] && this.db.tracks[staleId].isLocalLibrary) {
        delete this.db.tracks[staleId];
      }
    }
    this.db.localTrackIds = newIds;
    this.saveNow();
    return this.getLocalLibraryTracks();
  }

  searchLocal(query) {
    const q = (query || '').trim().toLowerCase();
    if (!q) return [];
    const results = [];
    for (const t of Object.values(this.db.tracks)) {
      const hay = `${t.title || ''} ${t.artist || ''} ${t.album || ''}`.toLowerCase();
      if (hay.includes(q)) {
        results.push(this.annotateTrackWithOfflineState(t));
      }
    }
    // Prioritize downloaded / local library tracks first
    results.sort((a, b) => {
      const aLocal = a.localFilePath ? 1 : 0;
      const bLocal = b.localFilePath ? 1 : 0;
      if (bLocal !== aLocal) return bLocal - aLocal;
      return (b.isLiked ? 1 : 0) - (a.isLiked ? 1 : 0);
    });
    return results.slice(0, 40);
  }

  getPlaylists() {
    return this.db.playlists.map(p => {
      const ids = Array.isArray(p.trackIds) ? p.trackIds : [];
      const previewCovers = [];
      const seenCovers = new Set();
      let offlineCount = 0;
      for (const id of ids) {
        const t = this.db.tracks[id];
        if (!t) continue;
        if (t.localFilePath && fs.existsSync(t.localFilePath)) offlineCount++;
        if (previewCovers.length < 4 && t.coverUrl && !seenCovers.has(t.coverUrl)) {
          seenCovers.add(t.coverUrl);
          previewCovers.push(t.coverUrl);
        }
      }
      return {
        ...p,
        trackCount: ids.length,
        offlineCount,
        previewCovers
      };
    });
  }

  getPlaylistTracks(playlistId) {
    const pl = this.db.playlists.find(p => p.id === playlistId);
    if (!pl || !Array.isArray(pl.trackIds)) return [];
    return pl.trackIds.map(id => this.getTrack(id)).filter(Boolean);
  }

  createPlaylist({ title, description = '', tracks = [], sourceService = 'LOCAL', coverUrl = null, customAccentHex = null, customIconKey = 'music', customCoverPreset = null, isYandex = false, yandexKind = null, yandexOwnerUid = null, id = null }) {
    const pid = id || `pl_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
    const storedTracks = this.upsertTracks(tracks);
    const trackIds = storedTracks.map(t => t.id);
    const existingIdx = this.db.playlists.findIndex(p => p.id === pid);
    const playlistObj = {
      id: pid,
      title: (title || 'Новый плейлист').trim(),
      description,
      coverUrl: coverUrl || (storedTracks[0] && storedTracks[0].coverUrl) || null,
      trackIds,
      trackCount: trackIds.length,
      isYandex,
      yandexKind,
      yandexOwnerUid,
      sourceService,
      customAccentHex,
      customIconKey,
      customCoverPreset,
      updatedAt: Date.now()
    };
    if (existingIdx >= 0) {
      // Preserve custom appearance if re-syncing Yandex playlist
      const prev = this.db.playlists[existingIdx];
      this.db.playlists[existingIdx] = {
        ...playlistObj,
        customAccentHex: prev.customAccentHex ?? playlistObj.customAccentHex,
        customIconKey: prev.customIconKey || playlistObj.customIconKey,
        customCoverPreset: prev.customCoverPreset ?? playlistObj.customCoverPreset,
        coverUrl: prev.customCoverLocal ? prev.coverUrl : playlistObj.coverUrl,
        customCoverLocal: prev.customCoverLocal || false
      };
    } else {
      this.db.playlists.unshift(playlistObj);
    }
    this.saveNow();
    return playlistObj;
  }

  deletePlaylist(playlistId) {
    this.db.playlists = this.db.playlists.filter(p => p.id !== playlistId);
    this.saveNow();
  }

  addTracksToPlaylistOrdered(playlistId, tracks) {
    const pl = this.db.playlists.find(p => p.id === playlistId);
    if (!pl) throw new Error('Плейлист не найден');
    const stored = this.upsertTracks(tracks);
    if (!Array.isArray(pl.trackIds)) pl.trackIds = [];
    let added = 0;
    for (const t of stored) {
      if (!pl.trackIds.includes(t.id)) {
        pl.trackIds.push(t.id); // strict 1 -> 2 -> 3 order
        added++;
      }
    }
    if (!pl.coverUrl && stored[0] && stored[0].coverUrl) {
      pl.coverUrl = stored[0].coverUrl;
    }
    pl.trackCount = pl.trackIds.length;
    pl.updatedAt = Date.now();
    this.saveNow();
    return { added, playlist: pl };
  }

  removeTracksFromPlaylist(playlistId, trackIds) {
    const pl = this.db.playlists.find(p => p.id === playlistId);
    if (!pl) return;
    const drop = new Set(trackIds);
    pl.trackIds = (pl.trackIds || []).filter(id => !drop.has(id));
    pl.trackCount = pl.trackIds.length;
    pl.updatedAt = Date.now();
    this.saveNow();
  }

  clonePlaylistOrdered(sourcePlaylistId) {
    const src = this.db.playlists.find(p => p.id === sourcePlaylistId);
    if (!src) throw new Error('Исходный плейлист не найден');
    const tracks = this.getPlaylistTracks(sourcePlaylistId);
    return this.createPlaylist({
      title: `${src.title} (копия)`,
      description: `Перенесено по порядку из «${src.title}»`,
      tracks,
      coverUrl: src.coverUrl,
      customAccentHex: src.customAccentHex,
      customIconKey: src.customIconKey,
      sourceService: 'LOCAL'
    });
  }

  updatePlaylistAppearance(playlistId, patch) {
    const pl = this.db.playlists.find(p => p.id === playlistId);
    if (!pl) throw new Error('Плейлист не найден');
    if (typeof patch.title === 'string' && patch.title.trim()) pl.title = patch.title.trim();
    if (typeof patch.description === 'string') pl.description = patch.description;
    if (patch.customAccentHex !== undefined) pl.customAccentHex = patch.customAccentHex;
    if (patch.customIconKey !== undefined) pl.customIconKey = patch.customIconKey;
    if (patch.customCoverPreset !== undefined) pl.customCoverPreset = patch.customCoverPreset;
    if (patch.coverUrl !== undefined) {
      pl.coverUrl = patch.coverUrl;
      pl.customCoverLocal = !!patch.customCoverLocal;
    }
    pl.updatedAt = Date.now();
    this.saveNow();
    return pl;
  }

  getLyrics(trackId) {
    return this.lyricsCache[trackId] || null;
  }

  saveLyrics(trackId, lyricsObj) {
    if (!trackId || !lyricsObj) return;
    this.lyricsCache[trackId] = {
      ...lyricsObj,
      fetchedAt: Date.now()
    };
    this.scheduleLyricsSave();
  }

  removeDownloadedTrack(trackId) {
    const t = this.db.tracks[trackId];
    if (!t) return;
    if (t.localFilePath && !t.isLocalLibrary && fs.existsSync(t.localFilePath)) {
      try { fs.unlinkSync(t.localFilePath); } catch (_) {}
    }
    t.localFilePath = null;
    t.fileSizeBytes = 0;
    this.saveNow();
  }

  clearLyricsCache() {
    this.lyricsCache = {};
    this.saveLyricsNow();
  }

  clearAllDownloads() {
    for (const t of Object.values(this.db.tracks)) {
      if (t.localFilePath && !t.isLocalLibrary) {
        try { if (fs.existsSync(t.localFilePath)) fs.unlinkSync(t.localFilePath); } catch (_) {}
        t.localFilePath = null;
        t.fileSizeBytes = 0;
      }
    }
    try {
      for (const f of fs.readdirSync(STREAM_CACHE_DIR)) {
        try { fs.unlinkSync(path.join(STREAM_CACHE_DIR, f)); } catch (_) {}
      }
    } catch (_) {}
    this.lyricsCache = {};
    this.saveLyricsNow();
    this.saveNow();
  }

  getWaveFeedback() {
    return this.db.waveFeedback || {};
  }

  recordWaveFeedback(track, type, listenedMs = 0) {
    if (!track) return this.getWaveFeedback();
    const key = `${normalizeMatch(track.artist)}|${normalizeMatch(track.title)}`;
    if (!key || key === '|') return this.getWaveFeedback();
    const prev = this.db.waveFeedback[key] || { skipCount: 0, lastSkipAt: 0, nextEligibleAt: 0, completedCount: 0 };
    const now = Date.now();
    if (type === 'skip' && Number(listenedMs) >= 500 && Number(listenedMs) <= 22_000) {
      const nextCount = (prev.skipCount || 0) + 1;
      // 1st fast skip: 1-2 days cooldown; 2nd+ fast skip: 7 days cooldown (not permanent)
      const cooldownMs = nextCount === 1
        ? Math.round((1 + Math.random()) * 86_400_000)
        : 7 * 86_400_000;
      this.db.waveFeedback[key] = {
        ...prev,
        skipCount: nextCount,
        lastSkipAt: now,
        nextEligibleAt: now + cooldownMs
      };
      this.scheduleSave();
    } else if (type === 'complete') {
      this.db.waveFeedback[key] = {
        ...prev,
        skipCount: 0,
        nextEligibleAt: 0,
        completedCount: (prev.completedCount || 0) + 1
      };
      this.scheduleSave();
    }
    return this.db.waveFeedback;
  }

  getStorageStats() {
    let audioBytes = 0;
    let downloadedCount = 0;
    for (const t of Object.values(this.db.tracks)) {
      if (t.localFilePath && !t.isLocalLibrary && fs.existsSync(t.localFilePath)) {
        downloadedCount++;
        try {
          audioBytes += fs.statSync(t.localFilePath).size;
        } catch (_) {}
      }
    }
    let coversBytes = 0;
    try {
      for (const f of fs.readdirSync(COVERS_DIR)) {
        try { coversBytes += fs.statSync(path.join(COVERS_DIR, f)).size; } catch (_) {}
      }
    } catch (_) {}
    try {
      for (const f of fs.readdirSync(STREAM_CACHE_DIR)) {
        try { coversBytes += fs.statSync(path.join(STREAM_CACHE_DIR, f)).size; } catch (_) {}
      }
    } catch (_) {}

    return {
      audioBytes,
      coversBytes,
      totalBytes: audioBytes + coversBytes,
      downloadedCount,
      localLibraryCount: this.getLocalLibraryTracks().length,
      lyricsCount: Object.keys(this.lyricsCache).length,
      tracksDir: TRACKS_DIR
    };
  }
}

function transliterateCyr(str) {
  const map = {
    а:'a', б:'b', в:'v', г:'g', д:'d', е:'e', ё:'e', ж:'zh', з:'z', и:'i', й:'y',
    к:'k', л:'l', м:'m', н:'n', о:'o', п:'p', р:'r', с:'s', т:'t', у:'u', ф:'f',
    х:'kh', ц:'ts', ч:'ch', ш:'sh', щ:'shch', ъ:'', ы:'y', ь:'', э:'e', ю:'yu', я:'ya'
  };
  return String(str || '').toLowerCase().split('').map(c => map[c] ?? c).join('');
}

function normalizeMatch(str) {
  return (str || '')
    .toLowerCase()
    .replace(/\([^)]*\)|\[[^\]]*\]/g, ' ')
    .replace(/feat\.?|ft\.?/g, ' ')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
}

module.exports = { AppStore, normalizeMatch };

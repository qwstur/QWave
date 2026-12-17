'use strict';

const { contextBridge, ipcRenderer, webFrame } = require('electron');

function onChannel(channel, callback) {
  const listener = (_event, payload) => callback(payload);
  ipcRenderer.on(channel, listener);
  return () => ipcRenderer.removeListener(channel, listener);
}

contextBridge.exposeInMainWorld('qwsturs', {
  // Window controls
  windowMinimize: () => ipcRenderer.invoke('window:minimize'),
  windowMaximize: () => ipcRenderer.invoke('window:maximize'),
  windowClose: () => ipcRenderer.invoke('window:close'),
  windowGetSize: () => ipcRenderer.invoke('window:getSize'),
  windowSetSize: (width, height) => ipcRenderer.invoke('window:setSize', { width, height }),

  // Initial state & persistence
  bootstrap: () => ipcRenderer.invoke('app:bootstrap'),
  updateSettings: (patch) => ipcRenderer.invoke('settings:update', patch),
  getNetworkStatus: () => ipcRenderer.invoke('network:status'),
  testNetworkConnection: () => ipcRenderer.invoke('network:test'),
  setZoomFactor: (factor) => webFrame.setZoomFactor(Math.max(0.75, Math.min(1.4, Number(factor) || 1))),
  setAutostart: (enabled, minimized) => ipcRenderer.invoke('linux:setAutostart', { enabled, minimized }),

  // Auth & Yandex Music
  openYandexAuth: () => ipcRenderer.invoke('auth:openYandex'),
  submitYandexToken: (token) => ipcRenderer.invoke('auth:submitYandexToken', token),
  continueGuest: () => ipcRenderer.invoke('auth:continueGuest'),
  disconnectYandex: () => ipcRenderer.invoke('auth:disconnectYandex'),
  syncYandex: () => ipcRenderer.invoke('yandex:sync'),

  // Home / Charts / Search
  getChart: () => ipcRenderer.invoke('music:chart'),
  searchLocal: (query) => ipcRenderer.invoke('search:local', query),
  searchOnlineProgressive: (query, searchId) => ipcRenderer.invoke('search:onlineProgressive', { query, searchId }),
  searchOnlineSnapshot: (query) => ipcRenderer.invoke('search:snapshot', query),

  // Playback stream resolution, prefetch & lyrics
  resolveStream: (track, opts) => ipcRenderer.invoke('stream:resolve', track, opts),
  createWaveSession: (opts) => ipcRenderer.invoke('wave:createSession', opts),
  fetchWaveSessionTracks: (opts) => ipcRenderer.invoke('wave:sessionTracks', opts),
  fetchSmartWaveTracks: (opts) => ipcRenderer.invoke('wave:smartTracks', opts),
  sendWaveFeedback: (opts) => ipcRenderer.invoke('wave:sendFeedback', opts),
  findUncensoredStream: (track) => ipcRenderer.invoke('stream:findUncensored', track),
  invalidateStream: (trackId) => ipcRenderer.invoke('stream:invalidate', trackId),
  prefetchQueue: (tracks) => ipcRenderer.invoke('stream:prefetch', tracks),
  markPlayed: (track) => ipcRenderer.invoke('track:markPlayed', track),
  getLyrics: (track, forceRefresh) => ipcRenderer.invoke('lyrics:get', { track, forceRefresh: !!forceRefresh }),
  searchByLyrics: (snippet) => ipcRenderer.invoke('lyrics:shazam', snippet),
  resolveVideoCanvas: (track) => ipcRenderer.invoke('stream:videoCanvas', track),
  getArtistProfile: (artistName) => ipcRenderer.invoke('artist:profile', artistName),
  getCoverDominantColor: (url) => ipcRenderer.invoke('cover:dominantColor', url),
  getWaveFeedback: () => ipcRenderer.invoke('wave:getFeedback'),
  recordWaveFeedback: (track, type, listenedMs) => ipcRenderer.invoke('wave:recordFeedback', { track, type, listenedMs }),

  // Likes, Downloads, Cache, MP3+Cover Export
  toggleLike: (track) => ipcRenderer.invoke('track:toggleLike', track),
  downloadTrack: (track) => ipcRenderer.invoke('download:track', track),
  exportTrack: (track) => ipcRenderer.invoke('export:track', track),
  pickExportFolder: () => ipcRenderer.invoke('export:pickFolder'),
  openExportFolder: () => ipcRenderer.invoke('export:openFolder'),
  downloadPlaylist: (playlistId, tracks) => ipcRenderer.invoke('download:playlist', { playlistId, tracks }),
  cancelPlaylistDownload: () => ipcRenderer.invoke('download:cancelPlaylist'),
  removeDownload: (trackId) => ipcRenderer.invoke('download:remove', trackId),
  clearLyricsCache: () => ipcRenderer.invoke('cache:clearLyrics'),
  clearAllDownloads: () => ipcRenderer.invoke('cache:clearAll'),
  getStorageStats: () => ipcRenderer.invoke('cache:stats'),

  // Playlists & Ordered Transfers & Appearance
  createPlaylist: (payload) => ipcRenderer.invoke('playlist:create', payload),
  deletePlaylist: (playlistId) => ipcRenderer.invoke('playlist:delete', playlistId),
  getPlaylistTracks: (playlistId) => ipcRenderer.invoke('playlist:tracks', playlistId),
  addTracksToPlaylistOrdered: (playlistId, tracks) => ipcRenderer.invoke('playlist:addOrdered', { playlistId, tracks }),
  removeTracksFromPlaylist: (playlistId, trackIds) => ipcRenderer.invoke('playlist:removeTracks', { playlistId, trackIds }),
  clonePlaylistOrdered: (playlistId) => ipcRenderer.invoke('playlist:clone', playlistId),
  updatePlaylistAppearance: (playlistId, patch) => ipcRenderer.invoke('playlist:updateAppearance', { playlistId, patch }),
  pickImageFile: () => ipcRenderer.invoke('dialog:pickImage'),

  // Multi-Service Import
  importExternalPlaylist: (url) => ipcRenderer.invoke('import:url', url),
  exportPlaylistFile: (playlistId) => ipcRenderer.invoke('playlist:exportFile', playlistId),
  importPlaylistFile: () => ipcRenderer.invoke('import:file'),

  // Local Folders Scanner (MP3/FLAC/OGG/WAV/M4A)
  addLocalFolder: () => ipcRenderer.invoke('local:addFolder'),
  removeLocalFolder: (folderPath) => ipcRenderer.invoke('local:removeFolder', folderPath),
  rescanLocalFolders: () => ipcRenderer.invoke('local:rescan'),

  // Desktop Notifications & Tray State Sync
  notifyTrackChanged: (track) => ipcRenderer.invoke('linux:notifyTrack', track),
  updateTrayPlaybackState: (state) => ipcRenderer.invoke('linux:updateTrayState', state),
  openExternal: (url) => ipcRenderer.invoke('app:openExternal', url),

  // Push Events from Main -> Renderer
  onSearchProgress: (cb) => onChannel('search:progress', cb),
  onSyncProgress: (cb) => onChannel('yandex:syncProgress', cb),
  onDownloadProgress: (cb) => onChannel('download:progress', cb),
  onPlaylistDownloadProgress: (cb) => onChannel('download:playlistProgress', cb),
  onLocalScanProgress: (cb) => onChannel('local:scanProgress', cb),
  onMediaControl: (cb) => onChannel('media:control', cb),
  onSettingsSynced: (cb) => onChannel('settings:synced', cb),
  onLibraryChanged: (cb) => onChannel('library:changed', cb)
});

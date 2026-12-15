'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const AUDIO_EXTENSIONS = new Set(['.mp3', '.flac', '.ogg', '.opus', '.m4a', '.wav', '.aac', '.webm']);

let mmModulePromise = null;
function loadMusicMetadata() {
  if (!mmModulePromise) {
    mmModulePromise = import('music-metadata').catch(() => null);
  }
  return mmModulePromise;
}

function walkAudioFiles(dir, out = []) {
  if (!dir || !fs.existsSync(dir)) return out;
  let entries;
  try {
    entries = fs.readdirSync(dir, { withFileTypes: true });
  } catch (_) {
    return out;
  }
  for (const ent of entries) {
    if (ent.name.startsWith('.')) continue;
    const full = path.join(dir, ent.name);
    if (ent.isDirectory()) {
      walkAudioFiles(full, out);
    } else if (ent.isFile()) {
      const ext = path.extname(ent.name).toLowerCase();
      if (AUDIO_EXTENSIONS.has(ext)) {
        out.push(full);
      }
    }
  }
  return out;
}

async function scanLocalFolders(folders, store, onProgress = () => {}) {
  const uniqueFolders = [...new Set((folders || []).filter(Boolean))];
  const allFiles = [];
  for (const folder of uniqueFolders) {
    walkAudioFiles(folder, allFiles);
  }

  const mm = await loadMusicMetadata();
  const coversDir = store.getCoversDir();
  fs.mkdirSync(coversDir, { recursive: true });

  const tracks = [];
  for (let i = 0; i < allFiles.length; i++) {
    const filePath = allFiles[i];
    const hash = crypto.createHash('md5').update(filePath).digest('hex').slice(0, 12);
    const trackId = `loc_${hash}`;
    const baseName = path.basename(filePath, path.extname(filePath));

    let title = baseName;
    let artist = 'Локальная музыка';
    let album = path.basename(path.dirname(filePath)) || 'Диск';
    let durationMs = 0;
    let coverUrl = null;
    let fileSizeBytes = 0;

    // Fallback parse "Artist - Title" from filename
    const dashSplit = baseName.split(/\s+[-–—]\s+/);
    if (dashSplit.length >= 2) {
      artist = dashSplit[0].trim();
      title = dashSplit.slice(1).join(' - ').trim();
    }

    try {
      fileSizeBytes = fs.statSync(filePath).size;
    } catch (_) {}

    if (mm && typeof mm.parseFile === 'function') {
      try {
        const meta = await mm.parseFile(filePath, { duration: true, skipCovers: false });
        if (meta?.common?.title) title = String(meta.common.title).trim();
        if (meta?.common?.artist) artist = String(meta.common.artist).trim();
        else if (meta?.common?.artists?.length) artist = meta.common.artists.join(', ');
        if (meta?.common?.album) album = String(meta.common.album).trim();
        if (meta?.format?.duration) durationMs = Math.round(meta.format.duration * 1000);

        const pic = meta?.common?.picture?.[0];
        if (pic && pic.data && pic.data.length > 0) {
          const ext = (pic.format || '').includes('png') ? 'png' : 'jpg';
          const coverFile = path.join(coversDir, `cover_${hash}.${ext}`);
          if (!fs.existsSync(coverFile)) {
            fs.writeFileSync(coverFile, Buffer.from(pic.data));
          }
          coverUrl = `qwsturs-media://local?path=${encodeURIComponent(coverFile)}`;
        }
      } catch (_) {
        // Use filename fallback cleanly
      }
    }

    tracks.push({
      id: trackId,
      title,
      artist,
      album,
      durationMs,
      coverUrl,
      localFilePath: filePath,
      fileSizeBytes,
      isLocalLibrary: true,
      source: 'LOCAL_DISK',
      addedAt: Date.now()
    });

    if (i % 12 === 0 || i === allFiles.length - 1) {
      onProgress({ scanned: i + 1, total: allFiles.length, currentFile: path.basename(filePath) });
    }
  }

  return store.setLocalLibraryTracks(tracks);
}

module.exports = { scanLocalFolders, AUDIO_EXTENSIONS };

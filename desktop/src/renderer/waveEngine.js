'use strict';

import { WAVE_MOODS } from './constants.js';

const CYRILLIC_RE = /[а-яё]/i;

const MADKID_RE = /(?:^|[^a-zа-яё0-9])(mad\s*k[i1]d|m[a1]dk[i1]d|m1k[i1]d|моткид|мадкид|м[а1]дкид|м1кид|мэдкид)(?:$|[^a-zа-яё0-9])/i;

export function isBlockedMadkidTrack(track) {
  if (!track) return false;
  const text = `${track.artist || ''} ${track.title || ''}`;
  return MADKID_RE.test(text);
}

const PHONK_RE = /(phonk|фонк|drift|дрифт|cowbell|memphis|lxst|kordhell|dvrst|hensonn|moondeity|ghostface\s*playa|kslv|mupp|raizhell|pharmacist|shadxwbxrn|interworld|dxrk|zwe1hvndxr|hxlxst|automotivo|montagem|brazilian\s*funk|funk\s+(?:ultra|super|slowed|do\s+bounce)|\bmtg\b)/i;

export function isBlockedPhonkTrack(track) {
  if (!track) return false;
  return PHONK_RE.test(`${track.title || ''} ${track.artist || ''} ${track.album || ''}`);
}

const GENRE_RULES = [
  { tag: 'phonk', re: /\b(phonk|drift|cowbell|memphis|lxst|kordhell|фонк|дрифт)\b/i, query: 'phonk drift bass' },
  { tag: 'rap', re: /\b(rap|hip[\s-]?hop|trap|drill|freestyle|рэп|трэп|хип-хоп|биты)\b/i, query: 'rap hip-hop trap' },
  { tag: 'rock', re: /\b(rock|metal|punk|grunge|metalcore|рок|метал|панк|гитар)\b/i, query: 'rock alternative metal' },
  { tag: 'indie', re: /\b(indie|alt|dream[\s-]?pop|shoegaze|инди)\b/i, query: 'indie rock dream pop' },
  { tag: 'electronic', re: /\b(house|techno|edm|dnb|drum|dubstep|electro|club|дип|хаус|техно|электро)\b/i, query: 'electronic house dnb' },
  { tag: 'synthwave', re: /\b(synthwave|retrowave|cyberpunk|outrun|синтвейв)\b/i, query: 'synthwave retrowave' },
  { tag: 'lofi', re: /\b(lofi|lo-fi|chill|ambient|study|sleep|лоуфай|чилл|спокойн)\b/i, query: 'lofi chill ambient' },
  { tag: 'remix', re: /\b(remix|slowed|reverb|nightcore|sped[\s-]?up|mashup|ремикс)\b/i, query: 'remix slowed reverb' },
  { tag: 'pop', re: /\b(pop|dance|поп|танц)\b/i, query: 'pop dance hits' }
];

export function extractGenreTags(track) {
  const hay = `${track?.title || ''} ${track?.artist || ''} ${track?.album || ''}`;
  const tags = [];
  for (const rule of GENRE_RULES) {
    if (rule.re.test(hay)) tags.push(rule.tag);
  }
  if (!tags.length && isRussianTrack(track)) tags.push('ru-pop');
  return tags;
}

function splitArtists(artistStr) {
  return String(artistStr || '')
    .split(/,|&|feat\.?|ft\.?|x\b/i)
    .map(s => s.trim())
    .filter(s => s.length >= 2 && s.toLowerCase() !== 'неизвестный исполнитель');
}

function normArtistKey(name) {
  return String(name || '')
    .toLowerCase()
    .replace(/ё/g, 'е')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
}

function extractTrackArtistKeys(t) {
  const keys = new Set();
  for (const a of splitArtists(t?.artist)) {
    const k = normArtistKey(a);
    if (k && k !== 'youtube' && k !== 'youtube music' && k !== 'soundcloud' && k !== 'hitmo' && k !== 'audius') {
      keys.add(k);
    }
  }
  // Catch reupload accounts whose artist field is the uploader name and real artist is in "Artist - Title"
  const titleStr = String(t?.title || '');
  const dashMatch = titleStr.match(/^([^—–\-|]{2,40})\s*[—–\-]\s+.+/);
  if (dashMatch && dashMatch[1]) {
    for (const a of splitArtists(dashMatch[1])) {
      const k = normArtistKey(a);
      if (k && k.length >= 2) keys.add(k);
    }
  }
  return [...keys];
}

function normTrackKey(t) {
  return `${(t?.artist || '').toLowerCase().trim()}|${(t?.title || '').toLowerCase().trim()}`;
}

function isRussianTrack(t) {
  return CYRILLIC_RE.test(`${t?.title || ''} ${t?.artist || ''}`);
}

export function analyzeSeedProfile(seedTracks) {
  const artistWeights = new Map();
  const genreWeights = new Map();
  let ruCount = 0;
  const durations = [];

  (seedTracks || []).forEach((t, idx) => {
    const recencyWeight = 1 + Math.max(0, 20 - idx) * 0.05 + (t.isLiked ? 0.6 : 0);
    for (const art of splitArtists(t.artist)) {
      artistWeights.set(art, (artistWeights.get(art) || 0) + recencyWeight);
    }
    for (const g of extractGenreTags(t)) {
      genreWeights.set(g, (genreWeights.get(g) || 0) + recencyWeight);
    }
    if (isRussianTrack(t)) ruCount++;
    if (t.durationMs > 20_000) durations.push(t.durationMs);
  });

  const topArtists = [...artistWeights.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 24)
    .map(([name]) => name);

  const topGenres = [...genreWeights.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 5)
    .map(([tag]) => tag);

  durations.sort((a, b) => a - b);
  const medianDurationMs = durations.length ? durations[Math.floor(durations.length / 2)] : 190_000;
  const ruRatio = seedTracks?.length ? ruCount / seedTracks.length : 0.5;

  return { topArtists, topGenres, genreWeights, medianDurationMs, ruRatio };
}

function buildWaveQueries(profile, waveConfig) {
  const moodObj = WAVE_MOODS.find(m => m.id === waveConfig.mood) || WAVE_MOODS[0];
  const moodHint = waveConfig.mood === 'energetic' ? 'remix beat'
    : waveConfig.mood === 'calm' ? 'acoustic chill'
    : waveConfig.mood === 'sad' ? 'slow melancholic'
    : waveConfig.mood === 'work' ? 'instrumental'
    : '';

  const langHint = waveConfig.language === 'ru' ? 'русские треки'
    : waveConfig.language === 'intl' ? 'english indie electronic'
    : '';

  const queries = [];
  // Rotate across inferred genres/mood only as fallback (never raw artist queries that flood bootlegs/reuploads)
  const allowedGenres = (profile.topGenres || []).filter(tag => !(waveConfig.blockPhonk && tag === 'phonk'));
  const shuffledGenres = [...allowedGenres].sort(() => Math.random() - 0.5);
  for (const gTag of shuffledGenres.slice(0, 2)) {
    const genreRule = GENRE_RULES.find(r => r.tag === gTag);
    if (genreRule) {
      const modifiers = ['', '2025', 'hits', 'vibe', 'mix'];
      const mod = modifiers[Math.floor(Math.random() * modifiers.length)];
      queries.push([genreRule.query, langHint, mod].filter(Boolean).join(' ').trim());
    }
  }

  if (waveConfig.airfryerMode) {
    queries.push(waveConfig.blockPhonk ? 'electronic dance remix bass' : 'phonk drift remix bass');
  }

  // Mood + language query for fresh discoveries
  const discovery = [moodObj.query, langHint].filter(Boolean).join(' ').trim();
  if (discovery) queries.push(discovery);
  const cleaned = [...new Set(queries.map(q => String(q || '').trim()).filter(Boolean))];
  if (!cleaned.length) {
    cleaned.push('популярная музыка хиты 2025', 'top hits indie electronic');
  }
  return cleaned.slice(0, 3);
}

function filterByLanguage(tracks, language) {
  if (!language || language === 'all') return tracks;
  const filtered = tracks.filter(t => language === 'ru' ? isRussianTrack(t) : !isRussianTrack(t));
  return filtered.length >= 3 ? filtered : tracks;
}

function interleaveWithoutArtistClumping(tracks) {
  const pool = [...tracks];
  const out = [];
  const recentWindow = [];

  while (pool.length) {
    let pickIdx = pool.findIndex(t => {
      const keys = extractTrackArtistKeys(t);
      return !keys.length || !keys.some(k => recentWindow.includes(k));
    });
    if (pickIdx < 0) {
      const last = recentWindow[recentWindow.length - 1] || '';
      pickIdx = pool.findIndex(t => {
        const keys = extractTrackArtistKeys(t);
        return !keys.length || !keys.includes(last);
      });
    }
    if (pickIdx < 0) pickIdx = 0;
    const [picked] = pool.splice(pickIdx, 1);
    out.push(picked);
    for (const k of extractTrackArtistKeys(picked)) {
      recentWindow.push(k);
    }
    while (recentWindow.length > 4) recentWindow.shift();
  }
  return out;
}

function pickRandomSubset(arr, count) {
  const copy = [...arr];
  for (let i = copy.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy.slice(0, count);
}

export async function generateWaveTracks({
  seedTracks = [],
  fallbackTracks = [],
  likedTracks = [],
  rotorTracks = [],
  rotorPromise = null,
  smartRadioTracks = [],
  smartRadioPromise = null,
  recentArtists = [],
  waveFeedback = {},
  waveConfig = {},
  excludeIds = new Set(),
  fetchOnlineFn = null,
  offlineOnly = false,
  targetSize = 20,
  onInitialReady = null
}) {
  const cfg = {
    mood: 'default',
    novelty: 'balanced',
    language: 'all',
    excludeLiked: false,
    blockMadkid: false,
    blockPhonk: false,
    airfryerMode: false,
    ...waveConfig
  };

  const now = Date.now();
  const likedIdSet = new Set(likedTracks.map(t => t?.id).filter(Boolean));
  const likedKeySet = new Set(likedTracks.map(normTrackKey).filter(Boolean));
  const isExcludedByLike = (t) => cfg.excludeLiked && (likedIdSet.has(t?.id) || likedKeySet.has(normTrackKey(t)) || !!t?.isLiked);
  const isShortPreview = (t) => Number(t?.durationMs || 0) > 0 && Number(t.durationMs) < 45_000;
  const isLongMixOrPodcast = (t) => Number(t?.durationMs || 0) > 600_000 || /\b(?:dj\s*mix|megamix|continuous\s*mix|full\s*album|mix\s+by|live\s+set|podcast|type\s+beat|ai\s+cover)\b|сниппет|минус|караоке/i.test(String(t?.title || ''));
  const isMadkidFiltered = (t) => cfg.blockMadkid && isBlockedMadkidTrack(t);
  const isPhonkFiltered = (t) => cfg.blockPhonk && isBlockedPhonkTrack(t);
  const isSkipCooldown = (t) => {
    const cleanA = (t?.artist || '').toLowerCase().replace(/\([^)]*\)|\[[^\]]*\]/g, ' ').replace(/feat\.?|ft\.?/g, ' ').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    const cleanT = (t?.title || '').toLowerCase().replace(/\([^)]*\)|\[[^\]]*\]/g, ' ').replace(/feat\.?|ft\.?/g, ' ').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    const fb = waveFeedback?.[`${cleanA}|${cleanT}`];
    return !!(fb && Number(fb.nextEligibleAt || 0) > now);
  };
  const isAllowedCandidate = (t) => t && t.id && !isShortPreview(t) && !isLongMixOrPodcast(t) && !isExcludedByLike(t) && !isMadkidFiltered(t) && !isPhonkFiltered(t) && !isSkipCooldown(t);

  const baseSeed = (seedTracks.length ? seedTracks : fallbackTracks).filter(
    t => !isMadkidFiltered(t) && !isPhonkFiltered(t)
  );
  const safeFallback = (fallbackTracks || []).filter(
    t => !isMadkidFiltered(t) && !isPhonkFiltered(t)
  );
  const langSeed = filterByLanguage(baseSeed.length ? baseSeed : safeFallback, cfg.language);
  const profile = analyzeSeedProfile(langSeed.length ? langSeed : baseSeed);

  const seedKeys = new Set(baseSeed.map(normTrackKey));
  const usedIds = new Set(excludeIds);
  const usedKeys = new Set();
  const globalArtistCounts = new Map();
  for (const rawArt of (recentArtists || [])) {
    const k = normArtistKey(rawArt);
    if (k) globalArtistCounts.set(k, Math.max(1, globalArtistCounts.get(k) || 0));
  }

  const canAcceptArtist = (t, maxPerArtist = 1) => {
    const keys = extractTrackArtistKeys(t);
    if (!keys.length) return true;
    return keys.every(k => (globalArtistCounts.get(k) || 0) < maxPerArtist);
  };
  const recordAccepted = (t) => {
    usedIds.add(t.id);
    usedKeys.add(normTrackKey(t));
    for (const k of extractTrackArtistKeys(t)) {
      globalArtistCounts.set(k, (globalArtistCounts.get(k) || 0) + 1);
    }
  };

  const anchorsCount = cfg.excludeLiked
    ? 0
    : cfg.novelty === 'familiar'
      ? Math.ceil(targetSize * 0.45)
      : cfg.novelty === 'discovery'
        ? 0
        : Math.ceil(targetSize * 0.14);

  const chosenAnchors = [];
  if (anchorsCount > 0) {
    const availableAnchors = pickRandomSubset(langSeed.filter(t => !usedIds.has(t.id) && isAllowedCandidate(t)), anchorsCount * 3);
    for (const t of availableAnchors) {
      if (chosenAnchors.length >= anchorsCount) break;
      if (usedIds.has(t.id) || usedKeys.has(normTrackKey(t))) continue;
      if (!canAcceptArtist(t, 1)) continue;
      recordAccepted(t);
      chosenAnchors.push(t);
    }
  }

  const rotorAccepted = [];
  const acceptDistinctList = (list, outArr, maxPerArtist = 1) => {
    for (const item of filterByLanguage(list || [], cfg.language)) {
      if (!isAllowedCandidate(item)) continue;
      const key = normTrackKey(item);
      if (usedIds.has(item.id) || usedKeys.has(key)) continue;
      if (!canAcceptArtist(item, maxPerArtist)) continue;
      recordAccepted(item);
      outArr.push(item);
    }
  };
  acceptDistinctList(rotorTracks, rotorAccepted, 1);

  const radioAccepted = [];
  acceptDistinctList(smartRadioTracks, radioAccepted, 1);

  const discovered = [];
  const scoreAndAcceptOnline = (rawList) => {
    const langPool = filterByLanguage(rawList || [], cfg.language);
    const scoredCandidates = [];
    for (const cand of langPool) {
      if (!isAllowedCandidate(cand)) continue;
      const key = normTrackKey(cand);
      if (usedIds.has(cand.id) || usedKeys.has(key)) continue;
      if (cfg.novelty === 'discovery' && seedKeys.has(key)) continue;

      let score = Math.random() * 4.5;
      for (const g of extractGenreTags(cand)) {
        score += (profile.genreWeights?.get(g) || 0) * 1.1;
      }
      if (cfg.airfryerMode) {
        const hay = `${cand.title} ${cand.artist}`;
        if (!cfg.blockPhonk && /\b(phonk|drift)\b/i.test(hay)) score += 4.5;
        else if (/\b(remix|bass|house|dnb|dance|electronic|аэрогриль)\b/i.test(hay)) score += 4.5;
      }
      scoredCandidates.push({ cand, score });
    }
    scoredCandidates.sort((a, b) => b.score - a.score);
    for (const { cand } of scoredCandidates) {
      const key = normTrackKey(cand);
      if (usedIds.has(cand.id) || usedKeys.has(key)) continue;
      if (!canAcceptArtist(cand, 1)) continue;
      recordAccepted(cand);
      discovered.push(cand);
    }
  };

  let initialEmitted = false;
  const emittedIds = new Set();

  const tryEmitEarly = (force = false) => {
    if (initialEmitted || typeof onInitialReady !== 'function') return;
    // Prefer official Yandex Rotor or Smart Radio tracks; never emit fallback search junk before radio resolves
    const primaryPool = [...rotorAccepted, ...radioAccepted].filter(t => t && !emittedIds.has(t.id));
    const poolSoFar = (primaryPool.length >= 4 || force)
      ? [...primaryPool, ...chosenAnchors, ...(force ? discovered : [])].filter(t => t && !emittedIds.has(t.id))
      : [];
    if (poolSoFar.length >= 6 || (force && poolSoFar.length >= 1)) {
      initialEmitted = true;
      const takeNow = poolSoFar.slice(0, targetSize);
      for (const t of takeNow) emittedIds.add(t.id);
      const initialWave = interleaveWithoutArtistClumping(takeNow);
      onInitialReady(initialWave);
    }
  };

  if (rotorAccepted.length + radioAccepted.length >= 6) {
    tryEmitEarly(false);
  }

  // Wait for Yandex Rotor & Smart Taste Radio first so real Wave recommendations win cleanly
  const primaryTasks = [];
  if (!offlineOnly && rotorPromise && typeof rotorPromise.then === 'function') {
    primaryTasks.push(
      Promise.race([
        Promise.resolve(rotorPromise),
        new Promise(r => setTimeout(() => r(null), 3200))
      ]).then((session) => {
        acceptDistinctList(session?.tracks || [], rotorAccepted, 1);
      }).catch(() => {})
    );
  }
  if (!offlineOnly && smartRadioPromise && typeof smartRadioPromise.then === 'function') {
    primaryTasks.push(
      Promise.race([
        Promise.resolve(smartRadioPromise),
        new Promise(r => setTimeout(() => r([]), 3800))
      ]).then((tracks) => {
        acceptDistinctList(tracks || [], radioAccepted, 1);
      }).catch(() => {})
    );
  }

  if (primaryTasks.length) {
    await Promise.allSettled(primaryTasks);
    // Keep Yandex Rotor pure when Yandex returned real tracks; otherwise use Smart Radio
    if (rotorAccepted.length >= 5 || radioAccepted.length >= 6) {
      tryEmitEarly(false);
    }
  }

  // Only run genre/mood search fallback if primary Yandex Rotor + Smart Radio didn't fill targetSize
  const currentTotal = rotorAccepted.length + radioAccepted.length + chosenAnchors.length;
  if (!offlineOnly && typeof fetchOnlineFn === 'function' && currentTotal < targetSize) {
    const queries = buildWaveQueries(profile, cfg);
    const searchTasks = queries.map(q =>
      Promise.resolve(fetchOnlineFn(q))
        .then((list) => {
          scoreAndAcceptOnline(list);
          if (!initialEmitted && (rotorAccepted.length + radioAccepted.length + discovered.length >= 6)) {
            tryEmitEarly(true);
          }
        })
        .catch(() => {})
    );
    await Promise.race([
      Promise.allSettled(searchTasks),
      new Promise(r => setTimeout(r, 2500))
    ]);
  }

  const remainingRotor = rotorAccepted.filter(t => !emittedIds.has(t.id));
  const remainingRadio = radioAccepted.filter(t => !emittedIds.has(t.id));
  const remainingDiscovered = discovered.filter(t => !emittedIds.has(t.id));
  const remainingAnchors = chosenAnchors.filter(t => !emittedIds.has(t.id));

  const targetRemaining = Math.max(0, targetSize - emittedIds.size);
  // Keep official Yandex Rotor wave pure when Yandex returned real tracks
  const combined = rotorAccepted.length >= 5
    ? [...remainingRotor]
    : [...remainingRotor, ...remainingRadio];
  if (combined.length < targetRemaining && rotorAccepted.length < 5) {
    combined.push(...remainingAnchors.slice(0, targetRemaining - combined.length));
  }
  if (combined.length < targetRemaining) {
    combined.push(...remainingDiscovered.slice(0, targetRemaining - combined.length));
  }

  if (!initialEmitted && combined.length < targetSize) {
    // Allow up to 2 per artist only if still short of targetSize
    acceptDistinctList(rotorTracks, combined, 2);
    acceptDistinctList(smartRadioTracks, combined, 2);
    const extraPool = filterByLanguage([...baseSeed, ...fallbackTracks], cfg.language)
      .filter(t => !usedIds.has(t.id) && !usedKeys.has(normTrackKey(t)) && isAllowedCandidate(t) && canAcceptArtist(t, 2));
    for (const extra of pickRandomSubset(extraPool, targetSize - combined.length)) {
      recordAccepted(extra);
      combined.push(extra);
    }
  }

  return interleaveWithoutArtistClumping(combined.slice(0, targetRemaining));
}

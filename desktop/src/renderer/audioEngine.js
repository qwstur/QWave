'use strict';

export const EQ_BANDS = [
  { freq: 60, label: '60 Гц' },
  { freq: 230, label: '230 Гц' },
  { freq: 910, label: '910 Гц' },
  { freq: 3600, label: '3.6 кГц' },
  { freq: 14000, label: '14 кГц' }
];

export const EQ_PRESETS = {
  FLAT:       { label: 'Ровный',    gains: [0, 0, 0, 0, 0],          bass: 0 },
  ROCK:       { label: 'Рок',       gains: [5, 3, -1.5, 3.5, 5.5],   bass: 0.25 },
  POP:        { label: 'Поп',       gains: [-1, 2.5, 4.5, 2, -1],    bass: 0.15 },
  CLASSICAL:  { label: 'Классика',  gains: [4.5, 2, -1, 2.5, 4],     bass: 0 },
  BASS_BOOST: { label: 'Бас-буст',  gains: [7.5, 4.5, 0, 1, 2],      bass: 0.75 },
  VOCAL:      { label: 'Вокал',     gains: [-2, 1.5, 5, 3.5, 0.5],   bass: 0 },
  CUSTOM:     { label: 'Свой',      gains: [0, 0, 0, 0, 0],          bass: 0 }
};

/**
 * Dual-Deck Web Audio Engine with:
 * - True smooth crossfade (0..8 sec) on manual skip & auto-advance
 * - Real-time 5-band BiquadFilter Equalizer + Low-Shelf Bass Boost
 * - Live AnalyserNode for reactive waveform bars
 * - Native Linux MPRIS2 integration via navigator.mediaSession
 */
export class DesktopAudioEngine {
  constructor(callbacks = {}) {
    this.callbacks = callbacks;
    this.ctx = null;
    this.decks = [this._createDeck(), this._createDeck()];
    this.activeIdx = 0;
    this.volume = 0.85;
    this.playbackRate = 1.0;
    this.crossfadeSec = 4;
    this.eqState = { enabled: false, bandGainsDb: [0, 0, 0, 0, 0], bassBoostStrength: 0 };
    this.crossfadeTriggeredForUrl = null;
    this._playSeq = 0;
    this.analyser = null;
    this.freqData = null;

    this._bindDeckEvents(0);
    this._bindDeckEvents(1);
    this._setupMediaSessionHandlers();
  }

  _createDeck() {
    const audio = new Audio();
    audio.crossOrigin = 'anonymous';
    audio.preload = 'auto';
    return { audio, sourceNode: null, gainNode: null, url: null };
  }

  _ensureGraph() {
    if (this.ctx) {
      if (this.ctx.state === 'suspended') this.ctx.resume().catch(() => {});
      return;
    }
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    this.ctx = new AudioCtx();

    this.masterGain = this.ctx.createGain();
    this.masterGain.gain.value = this.volume;

    // Bass boost low-shelf filter
    this.bassFilter = this.ctx.createBiquadFilter();
    this.bassFilter.type = 'lowshelf';
    this.bassFilter.frequency.value = 95;
    this.bassFilter.gain.value = 0;

    // 5-band peaking EQ
    this.eqFilters = EQ_BANDS.map((band, i) => {
      const f = this.ctx.createBiquadFilter();
      f.type = i === 0 ? 'lowshelf' : i === EQ_BANDS.length - 1 ? 'highshelf' : 'peaking';
      f.frequency.value = band.freq;
      f.Q.value = 1.1;
      f.gain.value = 0;
      return f;
    });

    // Soft limiter / compressor to prevent clipping at +12 dB EQ
    this.compressor = this.ctx.createDynamicsCompressor();
    this.compressor.threshold.value = -4;
    this.compressor.knee.value = 12;
    this.compressor.ratio.value = 4;

    this.analyser = this.ctx.createAnalyser();
    this.analyser.fftSize = 128;
    this.analyser.smoothingTimeConstant = 0.78;
    this.freqData = new Uint8Array(this.analyser.frequencyBinCount);

    // Wire chain: deckGain -> bassFilter -> eq[0..4] -> compressor -> masterGain -> analyser -> destination
    let head = this.bassFilter;
    for (const f of this.eqFilters) {
      head.connect(f);
      head = f;
    }
    head.connect(this.compressor);
    this.compressor.connect(this.masterGain);
    this.masterGain.connect(this.analyser);
    this.analyser.connect(this.ctx.destination);

    for (const deck of this.decks) {
      deck.sourceNode = this.ctx.createMediaElementSource(deck.audio);
      deck.gainNode = this.ctx.createGain();
      deck.gainNode.gain.value = 0;
      deck.sourceNode.connect(deck.gainNode);
      deck.gainNode.connect(this.bassFilter);
    }
    this.decks[this.activeIdx].gainNode.gain.value = 1;
    this.applyEqualizer(this.eqState);
  }

  _bindDeckEvents(idx) {
    const audio = this.decks[idx].audio;
    const emitMeta = () => {
      if (idx !== this.activeIdx) return;
      const currentMs = (audio.currentTime || 0) * 1000;
      const durationMs = Number.isFinite(audio.duration) ? audio.duration * 1000 : 0;
      if (durationMs > 0) this.callbacks.onTimeUpdate?.(currentMs, durationMs);
    };
    audio.addEventListener('loadedmetadata', emitMeta);
    audio.addEventListener('durationchange', emitMeta);

    audio.addEventListener('timeupdate', () => {
      if (idx !== this.activeIdx || audio.paused) return;
      const currentMs = (audio.currentTime || 0) * 1000;
      const durationMs = Number.isFinite(audio.duration) ? audio.duration * 1000 : 0;
      this.callbacks.onTimeUpdate?.(currentMs, durationMs);

      // Update Linux MPRIS2 position state
      if ('mediaSession' in navigator && Number.isFinite(audio.duration) && audio.duration > 0) {
        try {
          navigator.mediaSession.setPositionState({
            duration: audio.duration,
            playbackRate: audio.playbackRate || 1,
            position: Math.min(audio.currentTime, audio.duration)
          });
        } catch (_) {}
      }

      // Trigger smooth auto-crossfade before natural end of track
      if (
        this.crossfadeSec > 0 &&
        durationMs > (this.crossfadeSec + 3) * 1000 &&
        durationMs - currentMs <= this.crossfadeSec * 1000 &&
        this.crossfadeTriggeredForUrl !== this.decks[idx].url
      ) {
        this.crossfadeTriggeredForUrl = this.decks[idx].url;
        this.callbacks.onCrossfadeAdvance?.();
      }
    });

    audio.addEventListener('ended', () => {
      if (idx !== this.activeIdx) return;
      if (this.crossfadeTriggeredForUrl === this.decks[idx].url) return;
      this.callbacks.onEnded?.();
    });

    audio.addEventListener('play', () => {
      if (idx !== this.activeIdx) return;
      this._setMediaSessionPlaybackState('playing');
      this.callbacks.onPlayStateChange?.(true);
    });

    audio.addEventListener('pause', () => {
      if (idx !== this.activeIdx) return;
      this._setMediaSessionPlaybackState('paused');
      this.callbacks.onPlayStateChange?.(false);
    });

    audio.addEventListener('error', () => {
      if (idx !== this.activeIdx) return;
      this.callbacks.onError?.('Ошибка декодирования аудиопотока');
    });
  }

  _setupMediaSessionHandlers() {
    if (!('mediaSession' in navigator)) return;
    const set = (action, fn) => {
      try { navigator.mediaSession.setActionHandler(action, fn); } catch (_) {}
    };
    set('play', () => this.resume());
    set('pause', () => this.pause());
    set('previoustrack', () => this.callbacks.onPrev?.());
    set('nexttrack', () => this.callbacks.onNext?.());
    set('seekto', (details) => {
      if (details && typeof details.seekTime === 'number') {
        this.seekToMs(details.seekTime * 1000);
      }
    });
  }

  _setMediaSessionPlaybackState(state) {
    if ('mediaSession' in navigator) {
      try { navigator.mediaSession.playbackState = state; } catch (_) {}
    }
  }

  updateMediaMetadata(track) {
    if (!('mediaSession' in navigator) || !track) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: track.title || 'qwsturs music',
        artist: track.artist || 'Исполнитель',
        album: track.album || 'qwsturs music',
        artwork: track.coverUrl
          ? [{ src: track.coverUrl, sizes: '512x512', type: 'image/jpeg' }]
          : []
      });
    } catch (_) {}
  }

  get activeDeck() {
    return this.decks[this.activeIdx];
  }

  get isPlaying() {
    return !this.activeDeck.audio.paused;
  }

  get currentTimeMs() {
    return (this.activeDeck.audio.currentTime || 0) * 1000;
  }

  get durationMs() {
    const d = this.activeDeck.audio.duration;
    return Number.isFinite(d) ? d * 1000 : 0;
  }

  stopAll() {
    this._playSeq++;
    const now = this.ctx ? this.ctx.currentTime : 0;
    for (const d of this.decks) {
      d.url = '';
      try { d.audio.pause(); } catch (_) {}
      try { d.audio.currentTime = 0; } catch (_) {}
      if (d.gainNode && this.ctx) {
        try {
          d.gainNode.gain.cancelScheduledValues(now);
          d.gainNode.gain.setValueAtTime(0, now);
        } catch (_) {}
      }
    }
    this.crossfadeTriggeredForUrl = null;
    this._setMediaSessionPlaybackState('paused');
  }

  async playUrl(url, track, { useCrossfade = true, startTimeMs = 0 } = {}) {
    this._ensureGraph();
    if (this.ctx && this.ctx.state === 'suspended') {
      await this.ctx.resume().catch(() => {});
    }
    this.updateMediaMetadata(track);

    const seq = ++this._playSeq;
    const oldIdx = this.activeIdx;
    const newIdx = (oldIdx + 1) % 2;
    const oldDeck = this.decks[oldIdx];
    const newDeck = this.decks[newIdx];

    const wantFade = useCrossfade && !oldDeck.audio.paused && this.crossfadeSec > 0;
    const fadeSec = wantFade ? Math.min(this.crossfadeSec, 8) : 0.14;

    if (!wantFade) {
      try { oldDeck.audio.pause(); } catch (_) {}
      oldDeck.url = '';
      const nowPre = this.ctx.currentTime;
      oldDeck.gainNode.gain.cancelScheduledValues(nowPre);
      oldDeck.gainNode.gain.setValueAtTime(0, nowPre);
    }

    newDeck.audio.pause();
    newDeck.audio.src = url;
    newDeck.audio.playbackRate = this.playbackRate;
    newDeck.url = url;
    const targetSec = startTimeMs > 0 ? startTimeMs / 1000 : 0;
    if (targetSec > 0) {
      const applyResumeSeek = () => {
        if (this._playSeq !== seq) return;
        const dur = Number.isFinite(newDeck.audio.duration) ? newDeck.audio.duration : 0;
        if (dur <= 0 || targetSec < dur) {
          try { newDeck.audio.currentTime = targetSec; } catch (_) {}
        }
      };
      if (newDeck.audio.readyState >= 1) applyResumeSeek();
      else newDeck.audio.addEventListener('loadedmetadata', applyResumeSeek, { once: true });
    } else {
      newDeck.audio.currentTime = 0;
    }

    this.activeIdx = newIdx;
    this.crossfadeTriggeredForUrl = null;

    const now = this.ctx.currentTime;
    newDeck.gainNode.gain.cancelScheduledValues(now);
    newDeck.gainNode.gain.setValueAtTime(wantFade ? 0.001 : 0.02, now);

    try {
      await newDeck.audio.play();
    } catch (err) {
      try { oldDeck.audio.pause(); } catch (_) {}
      throw err;
    }

    if (seq !== this._playSeq) {
      try { newDeck.audio.pause(); } catch (_) {}
      try { oldDeck.audio.pause(); } catch (_) {}
      return;
    }

    const nowAfter = this.ctx.currentTime;
    newDeck.gainNode.gain.cancelScheduledValues(nowAfter);
    newDeck.gainNode.gain.setValueAtTime(wantFade ? 0.001 : 1.0, nowAfter);
    if (wantFade) {
      newDeck.gainNode.gain.linearRampToValueAtTime(1.0, nowAfter + fadeSec);
    }

    if (wantFade && !oldDeck.audio.paused) {
      oldDeck.gainNode.gain.cancelScheduledValues(nowAfter);
      oldDeck.gainNode.gain.setValueAtTime(oldDeck.gainNode.gain.value || 1.0, nowAfter);
      oldDeck.gainNode.gain.linearRampToValueAtTime(0.0001, nowAfter + fadeSec);
      const stopTarget = oldDeck.audio;
      const expectedUrl = oldDeck.url;
      setTimeout(() => {
        if (this.decks[oldIdx].url === expectedUrl && this.activeIdx !== oldIdx) {
          stopTarget.pause();
        }
      }, Math.round(fadeSec * 1000) + 120);
    } else {
      try { oldDeck.audio.pause(); } catch (_) {}
      oldDeck.gainNode.gain.setValueAtTime(0, nowAfter);
    }
  }

  pause() {
    this.activeDeck.audio.pause();
  }

  async resume() {
    this._ensureGraph();
    if (this.activeDeck.audio.src) {
      await this.activeDeck.audio.play();
    }
  }

  togglePlayPause() {
    if (this.isPlaying) this.pause();
    else this.resume().catch(() => {});
  }

  seekToMs(ms) {
    const audio = this.activeDeck.audio;
    if (Number.isFinite(audio.duration) && audio.duration > 0) {
      audio.currentTime = Math.max(0, Math.min(audio.duration, ms / 1000));
    }
  }

  setVolume(val) {
    this.volume = Math.max(0, Math.min(1, Number(val) || 0));
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(this.volume, this.ctx.currentTime, 0.02);
    }
  }

  setPlaybackRate(rate) {
    this.playbackRate = Number(rate) || 1.0;
    for (const d of this.decks) {
      d.audio.playbackRate = this.playbackRate;
    }
  }

  setCrossfadeSec(sec) {
    this.crossfadeSec = Math.max(0, Math.min(8, Number(sec) || 0));
  }

  applyEqualizer(eq) {
    this.eqState = eq || this.eqState;
    if (!this.ctx || !this.eqFilters) return;
    const now = this.ctx.currentTime;
    const enabled = !!this.eqState.enabled;
    const gains = this.eqState.bandGainsDb || [0, 0, 0, 0, 0];
    this.eqFilters.forEach((filter, idx) => {
      const target = enabled ? Math.max(-12, Math.min(12, Number(gains[idx]) || 0)) : 0;
      filter.gain.setTargetAtTime(target, now, 0.03);
    });
    const bassDb = enabled ? Math.max(0, Math.min(1, Number(this.eqState.bassBoostStrength) || 0)) * 9.5 : 0;
    this.bassFilter.gain.setTargetAtTime(bassDb, now, 0.03);
  }

  getFrequencyLevel() {
    if (!this.analyser || !this.freqData || !this.isPlaying) return 0;
    this.analyser.getByteFrequencyData(this.freqData);
    let sum = 0;
    for (let i = 0; i < 24; i++) sum += this.freqData[i];
    return sum / (24 * 255);
  }

  getSpectrumBars(count = 48) {
    if (!this.analyser || !this.freqData || !this.isPlaying) return null;
    this.analyser.getByteFrequencyData(this.freqData);
    const out = new Array(count);
    const len = Math.min(48, this.freqData.length);
    for (let i = 0; i < count; i++) {
      const idx = Math.floor((i / count) * len);
      out[i] = this.freqData[idx] / 255;
    }
    return out;
  }
}

// SoundScope v3 — Audiophile Web Audio Dual-Deck Engine
// Features:
// - Lazy Web Audio API graph initialized on first user gesture (graceful fallback)
// - Dual <audio> decks (A/B) for equal-power crossfade (0-12s)
// - Single-stage Master Gain (fixes legacy vol^2 bug; native deck volume stays 1.0)
// - 10-band BiquadFilterNode Graphic EQ + 7 presets + bypass
// - DynamicsCompressor loudness normalization + ReplayGain dB support
// - Playback speed (0.5x-2.0x) with preservesPitch
// - A-B Loop bracket playback
// - Sleep Timer (Off / 15 / 30 / 45 / 60m / End of Track) with 5s smooth fadeout
// - AnalyserNode (fftSize 2048) for 60fps canvas visualizers
// - Play count reporting (30s or 50%), debounced server+local persistence, Media Session & Ambient sync

import { store } from '../state.js';
import { api, streamUrl } from '../api.js';
import { showToast } from '../ui/toast.js';
import { t } from '../i18n.js';
import { updateAmbientFromTrack, resetAmbient } from './ambient.js';
import { initMediaSession } from './media-session.js';

export const EQ_BANDS = [32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];
export const EQ_BAND_LABELS = ['32', '64', '125', '250', '500', '1k', '2k', '4k', '8k', '16k'];

export const EQ_PRESETS = {
  flat:          [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  bass_boost:    [5.5, 4.5, 3, 1.5, 0, 0, 0, 0.5, 1, 1],
  vocal_clarity: [-2, -1.5, -1, 0, 2, 3.5, 4, 3, 1, -0.5],
  late_night:    [-3, -1.5, 0, 1.5, 2, 2, 1.5, 0, -2, -3.5],
  studio_warm:   [2, 2.5, 1.5, 1, 0.5, 0, -0.5, -1, -1.5, -2],
  electronic:    [4.5, 3.5, 1.5, 0, -1.5, 0.5, 2, 3, 4, 3.5],
  acoustic:      [1.5, 1, 0.5, 0, 1, 1.5, 2.5, 3, 2, 1.5],
};

const LOCAL_STORAGE_KEY = 'soundscope_v3_player_state';
const MAX_CONSECUTIVE_ERRORS = 3;

function clamp(v, min, max) {
  return Math.max(min, Math.min(max, v));
}

function makeEqualPowerCurve(fadeIn, steps = 64) {
  const curve = new Float32Array(steps);
  for (let i = 0; i < steps; i++) {
    const x = i / (steps - 1);
    curve[i] = fadeIn ? Math.sin(x * Math.PI * 0.5) : Math.cos(x * Math.PI * 0.5);
  }
  return curve;
}

const FADE_IN_CURVE = makeEqualPowerCurve(true, 64);
const FADE_OUT_CURVE = makeEqualPowerCurve(false, 64);

class SoundScopeAudioEngine {
  constructor() {
    this.initialized = false;
    this.audioCtx = null;
    this.webAudioFailed = false;

    // Dual decks for seamless equal-power crossfade
    this.decks = [this._createDeck('A'), this._createDeck('B')];
    this.activeIdx = 0;

    // Shared DSP nodes
    this.eqInputNode = null;
    this.eqFilters = [];
    this.normDryGain = null;
    this.normWetGain = null;
    this.compressorNode = null;
    this.makeupGain = null;
    this.masterGain = null;
    this.sleepFadeGain = null;
    this.analyser = null;

    // Internal playback tracking
    this.crossfadeGeneration = 0;
    this.crossfadeInFlight = false;
    this.crossfadeTimer = null;
    this.consecutiveErrors = 0;
    this.shufflePlayed = new Set();

    // Play reporting (30s or 50% duration)
    this.playReportTrackId = null;
    this.playReported = false;
    this.playedAccumSec = 0;
    this.lastTimeSample = 0;

    // Timers
    this.abInterval = null;
    this.sleepInterval = null;
    this.sleepFading = false;
    this.persistTimer = null;
    this.lastPersistPos = 0;
    this.hasRestoredState = false;
    this.pendingRestoredPosition = null;
  }

  _createDeck(label) {
    const el = new Audio();
    el.crossOrigin = 'anonymous';
    el.preload = 'auto';
    el.volume = 1.0;
    el.muted = false;
    return {
      label,
      el,
      source: null,
      fadeGain: null,
      rgGain: null,
      trackId: null,
      connected: false,
    };
  }

  get activeDeck() {
    return this.decks[this.activeIdx];
  }

  get inactiveDeck() {
    return this.decks[1 - this.activeIdx];
  }

  _patchPlayer(patch) {
    const current = store.getState().player;
    store.setState({ player: { ...current, ...patch } });
  }

  _getTrack(trackId) {
    if (trackId == null) return null;
    const { library } = store.getState();
    return library.tracksById.get(trackId)
      || library.tracksById.get(Number(trackId))
      || library.allTracks.find((tr) => tr.id === trackId || tr.id === Number(trackId))
      || null;
  }

  _ensureGraph() {
    if (this.audioCtx) {
      if (this.audioCtx.state === 'suspended') {
        this.audioCtx.resume().catch(() => {});
      }
      return true;
    }
    if (this.webAudioFailed) return false;

    const AudioCtor = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtor) {
      this.webAudioFailed = true;
      return false;
    }

    try {
      const ctx = new AudioCtor();
      this.audioCtx = ctx;

      this.eqInputNode = ctx.createGain();
      this.eqInputNode.gain.value = 1.0;

      // 10-band Graphic EQ chain
      let prev = this.eqInputNode;
      this.eqFilters = EQ_BANDS.map((freq, idx) => {
        const filter = ctx.createBiquadFilter();
        filter.frequency.value = freq;
        if (idx === 0) {
          filter.type = 'lowshelf';
        } else if (idx === EQ_BANDS.length - 1) {
          filter.type = 'highshelf';
        } else {
          filter.type = 'peaking';
          filter.Q.value = 1.4;
        }
        filter.gain.value = 0;
        prev.connect(filter);
        prev = filter;
        return filter;
      });

      // Parallel Wet (Loudness Compressor) / Dry paths for click-free Normalization toggle
      this.normDryGain = ctx.createGain();
      this.normWetGain = ctx.createGain();
      this.compressorNode = ctx.createDynamicsCompressor();
      this.compressorNode.threshold.value = -18;
      this.compressorNode.knee.value = 24;
      this.compressorNode.ratio.value = 4;
      this.compressorNode.attack.value = 0.006;
      this.compressorNode.release.value = 0.25;

      this.makeupGain = ctx.createGain();
      this.makeupGain.gain.value = 1.15;

      this.masterGain = ctx.createGain();
      this.sleepFadeGain = ctx.createGain();
      this.sleepFadeGain.gain.value = 1.0;

      this.analyser = ctx.createAnalyser();
      this.analyser.fftSize = 2048;
      this.analyser.smoothingTimeConstant = 0.82;

      // Wire EQ tail -> dry & wet -> master -> sleepFade -> analyser -> destination
      prev.connect(this.normDryGain);
      this.normDryGain.connect(this.masterGain);

      prev.connect(this.compressorNode);
      this.compressorNode.connect(this.makeupGain);
      this.makeupGain.connect(this.normWetGain);
      this.normWetGain.connect(this.masterGain);

      this.masterGain.connect(this.sleepFadeGain);
      this.sleepFadeGain.connect(this.analyser);
      this.analyser.connect(ctx.destination);

      // Connect both decks cleanly (native deck.volume stays locked to 1.0 -> single-stage master gain!)
      for (let i = 0; i < this.decks.length; i++) {
        const deck = this.decks[i];
        deck.el.volume = 1.0;
        deck.el.muted = false;
        deck.source = ctx.createMediaElementSource(deck.el);
        deck.rgGain = ctx.createGain();
        deck.rgGain.gain.value = 1.0;
        deck.fadeGain = ctx.createGain();
        deck.fadeGain.gain.value = i === this.activeIdx ? 1.0 : 0.0;

        deck.source.connect(deck.rgGain);
        deck.rgGain.connect(deck.fadeGain);
        deck.fadeGain.connect(this.eqInputNode);
        deck.connected = true;
      }

      this._syncAllDspParams();
      if (ctx.state === 'suspended') {
        ctx.resume().catch(() => {});
      }
      return true;
    } catch (err) {
      console.warn('[SoundScope Audio] Web Audio unavailable, falling back to native audio:', err);
      this.webAudioFailed = true;
      this.audioCtx = null;
      this._syncFallbackVolume();
      return false;
    }
  }

  _syncAllDspParams() {
    const p = store.getState().player;
    this._applyMasterVolume(p.volume, p.muted);
    this._applyEqGains(p.eqEnabled, p.eqGains);
    this._applyNormalization(p.normalization);
    this._applyDeckReplayGain(this.activeDeck, this._getTrack(p.currentTrackId));
  }

  _syncFallbackVolume() {
    const p = store.getState().player;
    const v = p.muted ? 0 : clamp(p.volume, 0, 1);
    for (let i = 0; i < this.decks.length; i++) {
      this.decks[i].el.volume = i === this.activeIdx ? v : 0;
      this.decks[i].el.muted = p.muted;
    }
  }

  _applyMasterVolume(volume, muted) {
    const target = muted ? 0 : clamp(Number(volume) || 0, 0, 1);
    if (this.audioCtx && this.masterGain) {
      const now = this.audioCtx.currentTime;
      this.masterGain.gain.cancelScheduledValues(now);
      this.masterGain.gain.setTargetAtTime(target, now, 0.015);
      // Keep native element volume strictly 1.0 so volume is NEVER squared
      for (const deck of this.decks) {
        if (deck.el.volume !== 1.0) deck.el.volume = 1.0;
        if (deck.el.muted) deck.el.muted = false;
      }
    } else {
      this._syncFallbackVolume();
    }
  }

  _applyEqGains(enabled, gains) {
    if (!this.audioCtx || !this.eqFilters.length) return;
    const now = this.audioCtx.currentTime;
    for (let i = 0; i < this.eqFilters.length; i++) {
      const g = enabled ? clamp(Number(gains?.[i]) || 0, -12, 12) : 0;
      this.eqFilters[i].gain.cancelScheduledValues(now);
      this.eqFilters[i].gain.setTargetAtTime(g, now, 0.02);
    }
  }

  _applyNormalization(enabled) {
    if (!this.audioCtx || !this.normDryGain || !this.normWetGain) return;
    const now = this.audioCtx.currentTime;
    const track = this._getTrack(store.getState().player.currentTrackId);
    const hasRg = track && Number.isFinite(Number(track.replaygain_db));
    this.makeupGain.gain.setTargetAtTime(hasRg ? 1.0 : 1.16, now, 0.03);
    this.normDryGain.gain.setTargetAtTime(enabled ? 0.0 : 1.0, now, 0.025);
    this.normWetGain.gain.setTargetAtTime(enabled ? 1.0 : 0.0, now, 0.025);
    this._applyDeckReplayGain(this.activeDeck, track);
  }

  _applyDeckReplayGain(deck, track) {
    if (!this.audioCtx || !deck?.rgGain) return;
    const enabled = store.getState().player.normalization;
    let linear = 1.0;
    if (enabled && track && track.replaygain_db != null && Number.isFinite(Number(track.replaygain_db))) {
      const db = clamp(Number(track.replaygain_db), -12, 12);
      linear = Math.pow(10, db / 20);
    }
    const now = this.audioCtx.currentTime;
    deck.rgGain.gain.cancelScheduledValues(now);
    deck.rgGain.gain.setTargetAtTime(linear, now, 0.03);
  }

  _applyPlaybackRate(el, speed, preservePitch) {
    const safeSpeed = clamp(Number(speed) || 1.0, 0.5, 2.0);
    el.playbackRate = safeSpeed;
    if ('preservesPitch' in el) el.preservesPitch = !!preservePitch;
    if ('mozPreservesPitch' in el) el.mozPreservesPitch = !!preservePitch;
    if ('webkitPreservesPitch' in el) el.webkitPreservesPitch = !!preservePitch;
  }

  _cancelCrossfade() {
    this.crossfadeGeneration += 1;
    this.crossfadeInFlight = false;
    if (this.crossfadeTimer) {
      clearTimeout(this.crossfadeTimer);
      this.crossfadeTimer = null;
    }
    const out = this.inactiveDeck;
    if (out) {
      try { out.el.pause(); } catch {}
      if (this.audioCtx && out.fadeGain) {
        const now = this.audioCtx.currentTime;
        out.fadeGain.gain.cancelScheduledValues(now);
        out.fadeGain.gain.setValueAtTime(0.0, now);
      }
    }
    if (this.audioCtx && this.activeDeck?.fadeGain) {
      const now = this.audioCtx.currentTime;
      this.activeDeck.fadeGain.gain.cancelScheduledValues(now);
      this.activeDeck.fadeGain.gain.setValueAtTime(1.0, now);
    }
  }

  _bindDeckEvents(deckIndex) {
    const deck = this.decks[deckIndex];
    const el = deck.el;

    el.addEventListener('loadedmetadata', () => {
      if (deckIndex !== this.activeIdx) return;
      const dur = Number.isFinite(el.duration) ? el.duration : 0;
      const patch = { duration: dur, audioError: null };
      if (this.pendingRestoredPosition != null && dur > 0) {
        const pos = clamp(this.pendingRestoredPosition, 0, Math.max(0, dur - 1));
        this.pendingRestoredPosition = null;
        el.currentTime = pos;
        patch.currentTime = pos;
      }
      this._patchPlayer(patch);
    });

    el.addEventListener('timeupdate', () => {
      if (deckIndex !== this.activeIdx) return;
      const currentTime = Number.isFinite(el.currentTime) ? el.currentTime : 0;
      const duration = Number.isFinite(el.duration) && el.duration > 0
        ? el.duration
        : store.getState().player.duration;

      this._patchPlayer({ currentTime, duration });

      // Accumulate real playback time for play-count reporting
      if (!el.paused) {
        const dt = currentTime - this.lastTimeSample;
        if (dt > 0 && dt < 2.0) {
          this.playedAccumSec += dt;
        }
        this.lastTimeSample = currentTime;
        this._checkPlayReport(deck.trackId, duration);

        // Periodic position save every 12 seconds
        if (Math.abs(currentTime - this.lastPersistPos) >= 12) {
          this.lastPersistPos = currentTime;
          this._schedulePersist(true);
        }

        // Check A-B Loop
        this._checkAbLoop(currentTime);

        // Check Equal-Power Crossfade trigger
        this._checkCrossfadeTrigger(currentTime, duration);
      }
    });

    el.addEventListener('play', () => {
      if (deckIndex !== this.activeIdx) return;
      this.consecutiveErrors = 0;
      this.lastTimeSample = el.currentTime || 0;
      this._patchPlayer({ isPlaying: true, audioError: null });
      this._updateAbMonitor();
    });

    el.addEventListener('pause', () => {
      if (deckIndex !== this.activeIdx) return;
      // Ignore synthetic pause during immediate swap
      if (this.crossfadeInFlight) return;
      this._patchPlayer({ isPlaying: false });
      this._updateAbMonitor();
      this._schedulePersist(false);
    });

    el.addEventListener('ended', () => {
      if (deckIndex !== this.activeIdx) return;
      if (this.crossfadeInFlight) return;
      this._handleTrackEnded();
    });

    el.addEventListener('error', () => {
      if (deckIndex !== this.activeIdx) return;
      if (!deck.trackId) return;
      this._handleStreamError(deck.trackId);
    });
  }

  _checkPlayReport(trackId, duration) {
    if (!trackId || this.playReported || this.playReportTrackId !== trackId) return;
    const thresholdReached = this.playedAccumSec >= 30 || (duration > 5 && this.playedAccumSec >= duration * 0.5);
    if (!thresholdReached) return;

    this.playReported = true;
    const payload = {
      duration_played: Math.round(this.playedAccumSec),
      completed: duration > 0 && this.playedAccumSec >= duration * 0.85,
    };

    const call = typeof api?.recordPlay === 'function'
      ? api.recordPlay(trackId, payload)
      : fetch(`/api/track/${trackId}/play`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload),
        }).then((r) => (r.ok ? r.json() : null));

    Promise.resolve(call)
      .then((res) => {
        if (!res) return;
        const { library } = store.getState();
        const tr = library.tracksById.get(trackId);
        if (tr) {
          tr.play_count = res.play_count ?? ((tr.play_count || 0) + 1);
          tr.last_played_at = res.last_played_at || new Date().toISOString();
          store.emit('track:played', { trackId, play_count: tr.play_count, last_played_at: tr.last_played_at });
        }
      })
      .catch(() => {});
  }

  _checkAbLoop(currentTime) {
    const { abLoop } = store.getState().player;
    if (!abLoop.active || abLoop.a == null || abLoop.b == null) return;
    if (abLoop.b <= abLoop.a + 0.15) return;
    if (currentTime >= abLoop.b) {
      this.activeDeck.el.currentTime = abLoop.a;
      this.lastTimeSample = abLoop.a;
      this._patchPlayer({ currentTime: abLoop.a });
    }
  }

  _updateAbMonitor() {
    const p = store.getState().player;
    const shouldRun = p.isPlaying && p.abLoop.active && p.abLoop.a != null && p.abLoop.b != null;
    if (shouldRun && !this.abInterval) {
      this.abInterval = setInterval(() => {
        const el = this.activeDeck.el;
        if (!el.paused) this._checkAbLoop(el.currentTime);
      }, 45);
    } else if (!shouldRun && this.abInterval) {
      clearInterval(this.abInterval);
      this.abInterval = null;
    }
  }

  _checkCrossfadeTrigger(currentTime, duration) {
    const p = store.getState().player;
    if (this.crossfadeInFlight) return;
    if (!p.crossfadeSec || p.crossfadeSec <= 0) return;
    if (p.repeat === 'one') return;
    if (p.abLoop.active) return;
    if (p.sleepTimer.mode === 'track') return;
    if (!duration || duration < p.crossfadeSec + 3) return;

    const remaining = duration - currentTime;
    if (remaining <= p.crossfadeSec && remaining > 0.25) {
      const next = this._resolveNextTrackIndex();
      if (next && next.trackId != null) {
        this._executeCrossfade(next, Math.min(p.crossfadeSec, remaining));
      }
    }
  }

  async _executeCrossfade(nextInfo, fadeSec) {
    const track = this._getTrack(nextInfo.trackId);
    if (!track) return;

    this._ensureGraph();
    const gen = ++this.crossfadeGeneration;
    this.crossfadeInFlight = true;

    const outDeck = this.activeDeck;
    const inDeck = this.inactiveDeck;
    const p = store.getState().player;

    // Update active deck pointer immediately so UI reflects incoming track
    this.activeIdx = 1 - this.activeIdx;
    inDeck.trackId = track.id;
    inDeck.el.src = streamUrl(track.id);
    this._applyPlaybackRate(inDeck.el, p.speed, p.preservePitch);
    this._applyDeckReplayGain(inDeck, track);

    // Record outgoing track into history
    const historyIds = [...p.historyIds];
    if (outDeck.trackId != null) {
      historyIds.push(outDeck.trackId);
      if (historyIds.length > 100) historyIds.shift();
    }
    this.shufflePlayed.add(track.id);

    // Reset play reporting & A-B loop for incoming track
    this._resetPerTrackTracking(track.id);

    this._patchPlayer({
      currentTrackId: track.id,
      queueIndex: nextInfo.queueIndex,
      historyIds,
      currentTime: 0,
      duration: track.duration || 0,
      abLoop: { a: null, b: null, active: false },
      audioError: null,
    });
    updateAmbientFromTrack(track);

    if (this.audioCtx && inDeck.fadeGain && outDeck.fadeGain) {
      const now = this.audioCtx.currentTime;
      inDeck.fadeGain.gain.cancelScheduledValues(now);
      inDeck.fadeGain.gain.setValueAtTime(0.0001, now);
      outDeck.fadeGain.gain.cancelScheduledValues(now);
      outDeck.fadeGain.gain.setValueAtTime(outDeck.fadeGain.gain.value || 1.0, now);

      try {
        await inDeck.el.play();
      } catch (err) {
        if (gen !== this.crossfadeGeneration) return;
        this.crossfadeInFlight = false;
        this._handleStreamError(track.id);
        return;
      }

      if (gen !== this.crossfadeGeneration) return;
      const t0 = this.audioCtx.currentTime;
      const dur = Math.max(0.25, fadeSec);
      inDeck.fadeGain.gain.setValueCurveAtTime(FADE_IN_CURVE, t0, dur);
      outDeck.fadeGain.gain.setValueCurveAtTime(FADE_OUT_CURVE, t0, dur);

      this.crossfadeTimer = setTimeout(() => {
        if (gen !== this.crossfadeGeneration) return;
        try { outDeck.el.pause(); } catch {}
        outDeck.el.removeAttribute('src');
        outDeck.trackId = null;
        this.crossfadeInFlight = false;
        this.crossfadeTimer = null;
      }, dur * 1000 + 80);
    } else {
      // Fallback without Web Audio: crisp switch
      try { outDeck.el.pause(); } catch {}
      this._syncFallbackVolume();
      try { await inDeck.el.play(); } catch {}
      this.crossfadeInFlight = false;
    }

    this._schedulePersist(false);
  }

  _resetPerTrackTracking(trackId) {
    this.playReportTrackId = trackId;
    this.playReported = false;
    this.playedAccumSec = 0;
    this.lastTimeSample = 0;
    this.lastPersistPos = 0;
  }

  _shuffleArray(arr) {
    const out = [...arr];
    for (let i = out.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [out[i], out[j]] = [out[j], out[i]];
    }
    return out;
  }

  _buildShuffledQueue(ids, anchorIndex = -1) {
    if (!Array.isArray(ids) || ids.length <= 1) return Array.isArray(ids) ? [...ids] : [];
    const safeAnchor = anchorIndex >= 0 && anchorIndex < ids.length ? anchorIndex : -1;
    if (safeAnchor >= 0) {
      const current = ids[safeAnchor];
      const rest = [];
      for (let i = 0; i < ids.length; i++) {
        if (i !== safeAnchor) rest.push(ids[i]);
      }
      return [current, ...this._shuffleArray(rest)];
    }
    return this._shuffleArray(ids);
  }

  _resolveNextTrackIndex() {
    const p = store.getState().player;
    const { queueIds, queueIndex, repeat } = p;
    if (!queueIds.length) return null;

    // Shuffle mode uses a fixed, pre-shuffled queueIds array, so Next/Prev always walk sequentially.
    if (queueIndex + 1 < queueIds.length) {
      const nextIdx = queueIndex + 1;
      return { queueIndex: nextIdx, trackId: queueIds[nextIdx] };
    }

    if (repeat === 'all' && queueIds.length > 1) {
      return { queueIndex: 0, trackId: queueIds[0] };
    }

    return null;
  }

  async _handleTrackEnded() {
    const p = store.getState().player;

    // Sleep timer "End of Track"
    if (p.sleepTimer.mode === 'track') {
      this.setSleepTimer('off');
      this._patchPlayer({ isPlaying: false });
      showToast(t('fx_sleep_expired') || 'Sleep timer finished. Playback paused.', 'info');
      return;
    }

    // Repeat One
    if (p.repeat === 'one' && p.currentTrackId != null) {
      this._resetPerTrackTracking(p.currentTrackId);
      this.activeDeck.el.currentTime = 0;
      this.activeDeck.el.play().catch(() => {});
      return;
    }

    // Normal / Shuffle next
    const next = this._resolveNextTrackIndex();
    if (next) {
      await this._loadAndPlayIndex(next.queueIndex, { recordHistory: true });
      return;
    }

    // Autoplay Song Radio when queue finishes
    if (p.autoplayRadio && p.currentTrackId != null) {
      const appended = await this._appendRadioContinuation(p.currentTrackId);
      if (appended > 0) {
        const updated = store.getState().player;
        const nextIdx = Math.min(updated.queueIndex + 1, updated.queueIds.length - 1);
        await this._loadAndPlayIndex(nextIdx, { recordHistory: true });
        return;
      }
    }

    // Single-track Repeat All fallback
    if (p.repeat === 'all' && p.currentTrackId != null) {
      this._resetPerTrackTracking(p.currentTrackId);
      this.activeDeck.el.currentTime = 0;
      this.activeDeck.el.play().catch(() => {});
      return;
    }

    this._patchPlayer({ isPlaying: false });
  }

  async _appendRadioContinuation(seedTrackId) {
    try {
      const p = store.getState().player;
      const exclude = Array.from(new Set([...p.queueIds.slice(-30), ...p.historyIds.slice(-30), seedTrackId]));
      const data = typeof api?.getRadio === 'function'
        ? await api.getRadio(seedTrackId, { limit: 20, excludeIds: exclude })
        : await fetch(`/api/radio/${seedTrackId}?limit=20&exclude_ids=${exclude.join(',')}`).then((r) => r.json());

      const freshIds = (data?.tracks || [])
        .map((tr) => tr.id)
        .filter((id) => id !== seedTrackId && !p.queueIds.includes(id));

      if (!freshIds.length) return 0;

      const queueIds = [...p.queueIds, ...freshIds];
      this._patchPlayer({
        queueIds,
        contextLabel: data?.name || p.contextLabel || 'Song Radio',
      });
      showToast(t('radio_autoplay_added', { count: freshIds.length }) || `Autoplay queued ${freshIds.length} similar tracks`, 'info');
      return freshIds.length;
    } catch {
      return 0;
    }
  }

  _handleStreamError(trackId) {
    const track = this._getTrack(trackId);
    const title = track?.title || track?.file_name || `Track #${trackId}`;
    this.consecutiveErrors += 1;
    this._patchPlayer({ isPlaying: false, audioError: title });

    if (this.consecutiveErrors <= MAX_CONSECUTIVE_ERRORS) {
      const next = this._resolveNextTrackIndex();
      if (next && next.trackId !== trackId) {
        showToast(`${t('player_stream_error')}: ${title}`, 'error');
        setTimeout(() => {
          this._loadAndPlayIndex(next.queueIndex, { recordHistory: false });
        }, 350);
        return;
      }
    }

    showToast(`${t('player_stream_error')}: ${title}`, 'error');
  }

  async _loadAndPlayIndex(queueIndex, { recordHistory = true, autoPlay = true, startPosition = null } = {}) {
    const p = store.getState().player;
    const trackId = p.queueIds[queueIndex];
    if (trackId == null) return;
    const track = this._getTrack(trackId);
    if (!track) return;

    this._cancelCrossfade();
    if (autoPlay) this._ensureGraph();

    // Anti-click soft fade-out on currently playing deck when manually switching
    const prevTrackId = p.currentTrackId;
    const prevDeck = this.activeDeck;
    if (this.audioCtx && prevDeck.fadeGain && !prevDeck.el.paused && prevTrackId !== trackId) {
      const now = this.audioCtx.currentTime;
      prevDeck.fadeGain.gain.cancelScheduledValues(now);
      prevDeck.fadeGain.gain.setTargetAtTime(0.0001, now, 0.015);
      // Swap to inactive deck so the outgoing 40ms decay never clicks!
      setTimeout(() => { try { prevDeck.el.pause(); } catch {} }, 60);
      this.activeIdx = 1 - this.activeIdx;
    }

    const deck = this.activeDeck;
    deck.trackId = track.id;
    deck.el.src = streamUrl(track.id);
    this._applyPlaybackRate(deck.el, p.speed, p.preservePitch);
    this._applyDeckReplayGain(deck, track);

    if (this.audioCtx && deck.fadeGain) {
      const now = this.audioCtx.currentTime;
      deck.fadeGain.gain.cancelScheduledValues(now);
      deck.fadeGain.gain.setValueAtTime(1.0, now);
    } else {
      this._syncFallbackVolume();
    }

    const historyIds = [...p.historyIds];
    if (recordHistory && prevTrackId != null && prevTrackId !== track.id) {
      historyIds.push(prevTrackId);
      if (historyIds.length > 100) historyIds.shift();
    }
    this.shufflePlayed.add(track.id);
    this._resetPerTrackTracking(track.id);
    this.pendingRestoredPosition = startPosition;

    this._patchPlayer({
      currentTrackId: track.id,
      queueIndex,
      historyIds,
      currentTime: startPosition || 0,
      duration: track.duration || 0,
      abLoop: { a: null, b: null, active: false },
      audioError: null,
    });

    updateAmbientFromTrack(track);
    this._updateAbMonitor();

    if (autoPlay) {
      try {
        await deck.el.play();
      } catch (err) {
        if (err?.name !== 'AbortError') {
          this._patchPlayer({ isPlaying: false });
        }
      }
    }

    this._schedulePersist(false);
  }

  // ==================== PUBLIC API ====================

  init() {
    if (this.initialized) return;
    this.initialized = true;

    this._bindDeckEvents(0);
    this._bindDeckEvents(1);

    // Subscribe to standard Contract #10 event bus
    store.on('player:playTrack', (payload) => {
      if (!payload || payload.trackId == null) return;
      this.playTrack(payload.trackId, payload);
    });
    store.on('player:playList', (payload) => {
      if (!payload || !Array.isArray(payload.trackIds)) return;
      this.playList(payload.trackIds, payload);
    });
    store.on('player:enqueue', (payload) => {
      if (!payload || !Array.isArray(payload.trackIds)) return;
      this.enqueue(payload.trackIds, payload.position || 'end');
    });
    store.on('player:togglePlay', () => this.togglePlay());
    store.on('player:next', () => this.next());
    store.on('player:prev', () => this.prev());
    store.on('player:seek', (payload) => {
      if (payload && Number.isFinite(payload.time)) this.seek(payload.time);
    });
    store.on('player:seekDelta', (payload) => {
      if (payload && Number.isFinite(payload.delta)) this.seekDelta(payload.delta);
    });
    store.on('player:startRadio', (payload) => {
      const id = payload?.trackId ?? store.getState().player.currentTrackId;
      if (id != null) this.startRadio(id, { radioData: payload?.radioData });
    });
    store.on('player:toggleLike', (payload) => {
      const id = payload?.trackId ?? store.getState().player.currentTrackId;
      if (id != null) this._toggleLike(id);
    });
    store.on('player:toggleShuffle', () => this.toggleShuffle());
    store.on('player:cycleRepeat', () => this.cycleRepeat());
    store.on('player:setVolume', (payload) => {
      if (payload && Number.isFinite(payload.volume)) this.setVolume(payload.volume);
    });
    store.on('player:toggleMute', () => this.toggleMute());

    // Restore player state once tracks are available if not restored yet
    store.subscribe((state) => {
      if (!this.hasRestoredState && state.library.allTracks.length > 0 && state.player.currentTrackId == null) {
        this._autoRestoreFromStorage();
      }
    });

    // Best-effort save on page close
    window.addEventListener('pagehide', () => this._persistNow(true));

    initMediaSession(this);
  }

  getAnalyser() {
    return this.analyser;
  }

  async playTrack(trackId, opts = {}) {
    const id = Number(trackId);
    const p = store.getState().player;
    let queueIds = Array.isArray(opts.queueIds) && opts.queueIds.length
      ? opts.queueIds.map(Number)
      : null;

    let queueIndex = typeof opts.startIndex === 'number' ? opts.startIndex : -1;

    let originalQueueIds = Array.isArray(p.originalQueueIds) ? p.originalQueueIds : [];
    let historyIds = p.historyIds;
    if (queueIds) {
      if (queueIndex < 0 || queueIds[queueIndex] !== id) {
        queueIndex = queueIds.indexOf(id);
        if (queueIndex < 0) {
          queueIds = [id, ...queueIds];
          queueIndex = 0;
        }
      }
      if (p.shuffle) {
        originalQueueIds = [...queueIds];
        queueIds = this._buildShuffledQueue(queueIds, queueIndex);
        queueIndex = 0;
        historyIds = [];
      } else {
        originalQueueIds = [];
      }
      this.shufflePlayed.clear();
    } else {
      const existingIdx = p.queueIds.indexOf(id);
      if (existingIdx >= 0) {
        queueIds = p.queueIds;
        queueIndex = existingIdx;
      } else {
        // Seed queue with this track (or full library if playing cold)
        queueIds = [id];
        originalQueueIds = p.shuffle ? [id] : [];
        queueIndex = 0;
        this.shufflePlayed.clear();
      }
    }

    const contextLabel = opts.contextLabel !== undefined ? opts.contextLabel : p.contextLabel;
    this._patchPlayer({ queueIds, originalQueueIds, queueIndex, historyIds, contextLabel });
    await this._loadAndPlayIndex(queueIndex, { recordHistory: true, autoPlay: true });
  }

  async playList(trackIds, opts = {}) {
    if (!Array.isArray(trackIds) || !trackIds.length) return;
    let list = trackIds.map(Number).filter((n) => Number.isFinite(n));
    if (!list.length) return;

    const wantShuffle = opts.shuffle === true;
    const nextShuffle = wantShuffle ? true : store.getState().player.shuffle;
    let startIndex = typeof opts.startIndex === 'number' ? clamp(opts.startIndex, 0, list.length - 1) : 0;
    let originalQueueIds = [];

    if (nextShuffle) {
      originalQueueIds = [...list];
      const anchorIdx = (wantShuffle && typeof opts.startIndex !== 'number') ? -1 : startIndex;
      list = this._buildShuffledQueue(list, anchorIdx);
      startIndex = 0;
    }

    this.shufflePlayed.clear();
    this._patchPlayer({
      queueIds: list,
      originalQueueIds,
      queueIndex: startIndex,
      historyIds: [],
      shuffle: nextShuffle,
      contextLabel: opts.contextLabel || '',
    });

    await this._loadAndPlayIndex(startIndex, { recordHistory: true, autoPlay: true });
  }

  enqueue(trackIds, position = 'end') {
    const incoming = (Array.isArray(trackIds) ? trackIds : [trackIds])
      .map(Number)
      .filter((n) => Number.isFinite(n));
    if (!incoming.length) return;

    const p = store.getState().player;
    const queueIds = [...p.queueIds];

    if (!queueIds.length || p.currentTrackId == null) {
      this.playList(incoming, { startIndex: 0 });
      return;
    }

    const originalQueueIds = p.shuffle && Array.isArray(p.originalQueueIds) && p.originalQueueIds.length
      ? [...p.originalQueueIds]
      : null;

    if (position === 'next') {
      const insertAt = clamp(p.queueIndex + 1, 0, queueIds.length);
      queueIds.splice(insertAt, 0, ...incoming);
      if (originalQueueIds) originalQueueIds.push(...incoming);
      this._patchPlayer(originalQueueIds ? { queueIds, originalQueueIds } : { queueIds });
      showToast(
        incoming.length === 1
          ? (t('queue_playing_next') || 'Added to play next')
          : (t('queue_added_next_many', { count: incoming.length }) || `Queued ${incoming.length} tracks next`),
        'ok'
      );
    } else {
      queueIds.push(...incoming);
      if (originalQueueIds) originalQueueIds.push(...incoming);
      this._patchPlayer(originalQueueIds ? { queueIds, originalQueueIds } : { queueIds });
      showToast(
        incoming.length === 1
          ? (t('queue_added') || 'Added to queue')
          : (t('queue_added_many', { count: incoming.length }) || `Added ${incoming.length} tracks to queue`),
        'ok'
      );
    }

    this._schedulePersist(false);
  }

  removeFromQueue(index) {
    const p = store.getState().player;
    if (index < 0 || index >= p.queueIds.length) return;
    if (index === p.queueIndex) return; // Don't remove actively playing slot via Up Next remove

    const queueIds = [...p.queueIds];
    const [removedId] = queueIds.splice(index, 1);
    const queueIndex = index < p.queueIndex ? p.queueIndex - 1 : p.queueIndex;
    if (p.shuffle && Array.isArray(p.originalQueueIds) && p.originalQueueIds.length) {
      const originalQueueIds = [...p.originalQueueIds];
      const origPos = originalQueueIds.indexOf(removedId);
      if (origPos >= 0) originalQueueIds.splice(origPos, 1);
      this._patchPlayer({ queueIds, originalQueueIds, queueIndex });
    } else {
      this._patchPlayer({ queueIds, queueIndex });
    }
    this._schedulePersist(false);
  }

  reorderQueue(fromIdx, toIdx) {
    const p = store.getState().player;
    const len = p.queueIds.length;
    if (fromIdx < 0 || fromIdx >= len || toIdx < 0 || toIdx >= len || fromIdx === toIdx) return;

    const queueIds = [...p.queueIds];
    const [moved] = queueIds.splice(fromIdx, 1);
    queueIds.splice(toIdx, 0, moved);

    let queueIndex = p.queueIndex;
    if (fromIdx === queueIndex) {
      queueIndex = toIdx;
    } else if (fromIdx < queueIndex && toIdx >= queueIndex) {
      queueIndex -= 1;
    } else if (fromIdx > queueIndex && toIdx <= queueIndex) {
      queueIndex += 1;
    }

    this._patchPlayer({ queueIds, queueIndex });
    this._schedulePersist(false);
  }

  clearQueue() {
    const p = store.getState().player;
    if (p.currentTrackId != null) {
      this._patchPlayer({
        queueIds: [p.currentTrackId],
        originalQueueIds: p.shuffle ? [p.currentTrackId] : [],
        queueIndex: 0,
        historyIds: [],
      });
    } else {
      this._patchPlayer({ queueIds: [], originalQueueIds: [], queueIndex: -1, historyIds: [] });
    }
    this.shufflePlayed.clear();
    if (p.currentTrackId != null) this.shufflePlayed.add(p.currentTrackId);
    this._schedulePersist(false);
  }

  async play() {
    const p = store.getState().player;
    if (p.currentTrackId == null) {
      // Cold play: start first track of library if available
      const all = store.getState().library.allTracks;
      if (all.length > 0) {
        await this.playList(all.map((tr) => tr.id), { startIndex: 0, contextLabel: 'Library' });
      }
      return;
    }

    this._ensureGraph();
    const deck = this.activeDeck;
    if (!deck.el.src) {
      await this._loadAndPlayIndex(Math.max(0, p.queueIndex), {
        recordHistory: false,
        autoPlay: true,
        startPosition: p.currentTime || 0,
      });
      return;
    }

    try {
      await deck.el.play();
    } catch (err) {
      if (err?.name !== 'AbortError') {
        this._patchPlayer({ isPlaying: false });
      }
    }
  }

  pause() {
    this._cancelCrossfade();
    try { this.activeDeck.el.pause(); } catch {}
    this._patchPlayer({ isPlaying: false });
  }

  togglePlay() {
    const p = store.getState().player;
    if (p.isPlaying) this.pause();
    else this.play();
  }

  async next() {
    this._cancelCrossfade();
    const p = store.getState().player;
    const next = this._resolveNextTrackIndex();
    if (next) {
      await this._loadAndPlayIndex(next.queueIndex, { recordHistory: true, autoPlay: true });
      return;
    }
    if (p.autoplayRadio && p.currentTrackId != null) {
      const added = await this._appendRadioContinuation(p.currentTrackId);
      if (added > 0) {
        const updated = store.getState().player;
        await this._loadAndPlayIndex(Math.min(updated.queueIndex + 1, updated.queueIds.length - 1), {
          recordHistory: true,
          autoPlay: true,
        });
        return;
      }
    }
    if (p.queueIds.length > 0) {
      await this._loadAndPlayIndex(0, { recordHistory: true, autoPlay: true });
    }
  }

  async prev() {
    this._cancelCrossfade();
    const p = store.getState().player;
    const el = this.activeDeck.el;

    // Restart track if past 3 seconds
    if (el.currentTime > 3) {
      this.seek(0);
      return;
    }

    // Walk history first (crucial for shuffle & radio jumps)
    if (p.historyIds.length > 0) {
      const historyIds = [...p.historyIds];
      const prevId = historyIds.pop();
      const idxInQueue = p.queueIds.indexOf(prevId);
      if (idxInQueue >= 0) {
        this._patchPlayer({ historyIds });
        await this._loadAndPlayIndex(idxInQueue, { recordHistory: false, autoPlay: true });
        return;
      }
      if (this._getTrack(prevId)) {
        const queueIds = [...p.queueIds];
        const insertAt = Math.max(0, p.queueIndex);
        queueIds.splice(insertAt, 0, prevId);
        this._patchPlayer({ queueIds, historyIds });
        await this._loadAndPlayIndex(insertAt, { recordHistory: false, autoPlay: true });
        return;
      }
    }

    if (p.queueIndex > 0) {
      await this._loadAndPlayIndex(p.queueIndex - 1, { recordHistory: false, autoPlay: true });
    } else if (p.repeat === 'all' && p.queueIds.length > 1) {
      await this._loadAndPlayIndex(p.queueIds.length - 1, { recordHistory: false, autoPlay: true });
    } else {
      this.seek(0);
    }
  }

  seek(timeSec) {
    const p = store.getState().player;
    const el = this.activeDeck.el;
    const dur = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : p.duration;
    const target = clamp(Number(timeSec) || 0, 0, Math.max(0, dur || 0));
    if (el.src && Number.isFinite(el.duration)) {
      el.currentTime = target;
    } else {
      this.pendingRestoredPosition = target;
    }
    this.lastTimeSample = target;
    this._patchPlayer({ currentTime: target });
  }

  seekDelta(deltaSec) {
    const p = store.getState().player;
    const cur = this.activeDeck.el.src ? (this.activeDeck.el.currentTime || p.currentTime) : p.currentTime;
    this.seek(cur + Number(deltaSec || 0));
  }

  setVolume(v) {
    const vol = clamp(Number(v), 0, 1);
    const muted = vol === 0 ? true : false;
    this._patchPlayer({ volume: vol, muted });
    this._applyMasterVolume(vol, muted);
    this._schedulePersist(false);
  }

  setMuted(muted) {
    const isMuted = !!muted;
    const p = store.getState().player;
    let vol = p.volume;
    if (!isMuted && vol <= 0) vol = 0.7;
    this._patchPlayer({ muted: isMuted, volume: vol });
    this._applyMasterVolume(vol, isMuted);
    this._schedulePersist(false);
  }

  toggleMute() {
    this.setMuted(!store.getState().player.muted);
  }

  toggleShuffle() {
    const p = store.getState().player;
    const next = !p.shuffle;
    this.shufflePlayed.clear();

    if (next) {
      const originalQueueIds = [...p.queueIds];
      const shuffledQueueIds = this._buildShuffledQueue(p.queueIds, p.queueIndex);
      const curId = p.currentTrackId;
      if (curId != null) this.shufflePlayed.add(curId);
      this._patchPlayer({
        shuffle: true,
        queueIds: shuffledQueueIds,
        originalQueueIds,
        queueIndex: shuffledQueueIds.length > 0 ? (curId != null ? shuffledQueueIds.indexOf(curId) : 0) : -1,
        historyIds: [],
      });
    } else {
      const hasOriginal = Array.isArray(p.originalQueueIds) && p.originalQueueIds.length > 0;
      const restoredQueueIds = hasOriginal ? [...p.originalQueueIds] : [...p.queueIds];
      let queueIndex = p.queueIndex;
      if (restoredQueueIds.length > 0 && p.currentTrackId != null) {
        const found = restoredQueueIds.indexOf(p.currentTrackId);
        queueIndex = found >= 0 ? found : clamp(p.queueIndex, 0, restoredQueueIds.length - 1);
      } else if (!restoredQueueIds.length) {
        queueIndex = -1;
      }
      this._patchPlayer({
        shuffle: false,
        queueIds: restoredQueueIds,
        originalQueueIds: [],
        queueIndex,
        historyIds: [],
      });
    }
    this._schedulePersist(false);
  }

  cycleRepeat() {
    const order = ['off', 'all', 'one'];
    const cur = store.getState().player.repeat || 'all';
    const next = order[(order.indexOf(cur) + 1) % order.length];
    this._patchPlayer({ repeat: next });
    this._schedulePersist(false);
  }

  setAutoplayRadio(enabled) {
    this._patchPlayer({ autoplayRadio: !!enabled });
    this._schedulePersist(false);
  }

  // ==================== DSP & AUDIO FX ====================

  setEqEnabled(enabled) {
    const next = !!enabled;
    if (next) this._ensureGraph();
    this._patchPlayer({ eqEnabled: next });
    this._applyEqGains(next, store.getState().player.eqGains);
    this._schedulePersist(false);
  }

  setEqBand(index, db) {
    if (index < 0 || index >= EQ_BANDS.length) return;
    this._ensureGraph();
    const val = Math.round(clamp(Number(db) || 0, -12, 12) * 2) / 2;
    const gains = [...store.getState().player.eqGains];
    gains[index] = val;
    this._patchPlayer({ eqGains: gains, eqPreset: 'custom', eqEnabled: true });
    this._applyEqGains(true, gains);
    this._schedulePersist(false);
  }

  applyEqPreset(name) {
    const preset = EQ_PRESETS[name];
    if (!preset) return;
    const gains = [...preset];
    const shouldEnable = name !== 'flat' ? true : store.getState().player.eqEnabled;
    if (shouldEnable) this._ensureGraph();
    this._patchPlayer({ eqPreset: name, eqGains: gains, eqEnabled: shouldEnable });
    this._applyEqGains(shouldEnable, gains);
    this._schedulePersist(false);
  }

  setNormalization(enabled) {
    const next = !!enabled;
    this._patchPlayer({ normalization: next });
    this._applyNormalization(next);
    this._schedulePersist(false);
  }

  setSpeed(rate, preservePitch = undefined) {
    const safeRate = clamp(Number(rate) || 1.0, 0.5, 2.0);
    const keepPitch = preservePitch !== undefined ? !!preservePitch : store.getState().player.preservePitch;
    this._patchPlayer({ speed: safeRate, preservePitch: keepPitch });
    for (const deck of this.decks) {
      this._applyPlaybackRate(deck.el, safeRate, keepPitch);
    }
    this._schedulePersist(false);
  }

  setCrossfade(sec) {
    const val = clamp(Math.round(Number(sec) || 0), 0, 12);
    this._patchPlayer({ crossfadeSec: val });
    this._schedulePersist(false);
  }

  // ==================== A-B LOOP ====================

  setAbPoint(which) {
    const p = store.getState().player;
    const cur = this.activeDeck.el.src ? (this.activeDeck.el.currentTime || p.currentTime) : p.currentTime;
    const ab = { ...p.abLoop };

    if (which === 'a') {
      ab.a = cur;
      if (ab.b != null && ab.b <= ab.a + 0.2) {
        ab.b = null;
        ab.active = false;
      } else if (ab.b != null) {
        ab.active = true;
      }
    } else if (which === 'b') {
      if (ab.a == null) {
        ab.a = 0;
      }
      if (cur <= ab.a + 0.2) {
        showToast(t('ab_loop_invalid') || 'Point B must be after Point A', 'warn');
        return;
      }
      ab.b = cur;
      ab.active = true;
    }

    this._patchPlayer({ abLoop: ab });
    this._updateAbMonitor();
  }

  toggleAbLoop() {
    const ab = { ...store.getState().player.abLoop };
    if (ab.a == null || ab.b == null) return;
    ab.active = !ab.active;
    this._patchPlayer({ abLoop: ab });
    this._updateAbMonitor();
  }

  clearAbLoop() {
    this._patchPlayer({ abLoop: { a: null, b: null, active: false } });
    this._updateAbMonitor();
  }

  // ==================== SLEEP TIMER ====================

  setSleepTimer(mode) {
    if (this.sleepInterval) {
      clearInterval(this.sleepInterval);
      this.sleepInterval = null;
    }
    this.sleepFading = false;
    if (this.audioCtx && this.sleepFadeGain) {
      const now = this.audioCtx.currentTime;
      this.sleepFadeGain.gain.cancelScheduledValues(now);
      this.sleepFadeGain.gain.setTargetAtTime(1.0, now, 0.05);
    }

    const normalized = String(mode || 'off');
    if (normalized === 'off') {
      this._patchPlayer({ sleepTimer: { mode: 'off', endsAt: null } });
      return;
    }

    if (normalized === 'track') {
      this._patchPlayer({ sleepTimer: { mode: 'track', endsAt: null } });
      showToast(t('sleep_timer_set_track') || 'Sleep timer set for end of track', 'info');
      return;
    }

    const mins = parseInt(normalized, 10);
    if (!Number.isFinite(mins) || mins <= 0) {
      this._patchPlayer({ sleepTimer: { mode: 'off', endsAt: null } });
      return;
    }

    const endsAt = Date.now() + mins * 60 * 1000;
    this._patchPlayer({ sleepTimer: { mode: normalized, endsAt } });
    showToast(t('sleep_timer_set_mins', { mins }) || `Sleep timer set for ${mins} min`, 'info');

    this.sleepInterval = setInterval(() => {
      const st = store.getState().player.sleepTimer;
      if (!st.endsAt) {
        clearInterval(this.sleepInterval);
        this.sleepInterval = null;
        return;
      }
      const remMs = st.endsAt - Date.now();

      // Trigger smooth 5-second fade-out before pausing
      if (remMs <= 5000 && remMs > 0 && !this.sleepFading) {
        this.sleepFading = true;
        if (this.audioCtx && this.sleepFadeGain) {
          const now = this.audioCtx.currentTime;
          this.sleepFadeGain.gain.cancelScheduledValues(now);
          this.sleepFadeGain.gain.setValueAtTime(this.sleepFadeGain.gain.value || 1.0, now);
          this.sleepFadeGain.gain.linearRampToValueAtTime(0.0001, now + remMs / 1000);
        }
      }

      if (remMs <= 0) {
        clearInterval(this.sleepInterval);
        this.sleepInterval = null;
        this.sleepFading = false;
        this.pause();
        if (this.audioCtx && this.sleepFadeGain) {
          const now = this.audioCtx.currentTime;
          this.sleepFadeGain.gain.cancelScheduledValues(now);
          this.sleepFadeGain.gain.setValueAtTime(1.0, now);
        }
        this._patchPlayer({ sleepTimer: { mode: 'off', endsAt: null } });
        showToast(t('fx_sleep_expired') || 'Sleep timer finished. Playback paused.', 'info');
      } else {
        // Trigger lightweight countdown tick for Dock/Drawer UI
        store.emit('sleepTimer:tick', { remainingSec: Math.ceil(remMs / 1000) });
      }
    }, 1000);
  }

  // ==================== RADIO & LIKES ====================

  async startRadio(trackId, opts = {}) {
    const seedId = Number(trackId);
    if (!Number.isFinite(seedId)) return null;

    try {
      const data = opts?.radioData
        || (typeof api?.getRadio === 'function'
          ? await api.getRadio(seedId, { limit: 30 })
          : await fetch(`/api/radio/${seedId}?limit=30`).then((r) => r.json()));

      const tracks = Array.isArray(data?.tracks) ? data.tracks : [];
      const station = data ? { ...data, seedTrackId: seedId, tracks } : null;

      if (station) {
        store.setState({ library: { activeRadio: station } });
        store.emit('radio:loaded', { seedTrackId: seedId, data: station, station });
      }

      if (!tracks.length) {
        showToast(t('radio_empty') || 'No similar tracks found for Song Radio', 'warn');
        return station;
      }
      const ids = tracks.map((tr) => tr.id);
      const label = station.name || 'Song Radio';
      showToast(t('radio_started', { name: label, count: ids.length }) || `Started ${label} (${ids.length} tracks)`, 'ok');
      await this.playList(ids, { startIndex: 0, shuffle: false, contextLabel: label });
      return station;
    } catch {
      store.emit('radio:error', { seedTrackId: seedId });
      showToast(t('radio_error') || 'Could not start Song Radio', 'error');
      return null;
    }
  }

  async _toggleLike(trackId) {
    const track = this._getTrack(trackId);
    if (!track) return;
    const prevLiked = Boolean(track.is_liked);
    const nextLiked = prevLiked ? 0 : 1;

    // Emit without mutating track in-place so main.js's immutable reducer updates
    // allTracks, tracksById, taxonomies.liked_count, and homeData.library_pulse cleanly.
    store.emit('track:likeToggled', { trackId: track.id, isLiked: Boolean(nextLiked) });

    try {
      if (typeof api?.toggleLike === 'function') {
        await api.toggleLike(track.id, nextLiked);
      } else {
        await fetch(`/api/track/${track.id}/like`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ is_liked: nextLiked }),
        });
      }
    } catch {
      store.emit('track:likeToggled', { trackId: track.id, isLiked: prevLiked });
      showToast(t('like_error') || 'Failed to update favorite status', 'error');
    }
  }

  // ==================== PERSISTENCE ====================

  _buildPersistPayload() {
    const state = store.getState();
    const p = state.player;
    return {
      current_track_id: p.currentTrackId,
      position_sec: Math.floor(p.currentTime || 0),
      queue_ids: p.queueIds.slice(0, 200),
      queue_index: p.queueIndex,
      shuffle: !!p.shuffle,
      repeat: p.repeat || 'all',
      volume: Number(p.volume ?? 0.85),
      speed: Number(p.speed ?? 1.0),
      crossfade_sec: Number(p.crossfadeSec ?? 0),
      eq_enabled: !!p.eqEnabled,
      eq_preset: p.eqPreset || 'flat',
      eq_gains: Array.isArray(p.eqGains) && p.eqGains.length === 10 ? p.eqGains : EQ_PRESETS.flat,
      visualizer_mode: state.ui.visualizerMode || 'bars',
      normalization: !!p.normalization,
    };
  }

  _schedulePersist(quiet = false) {
    if (this.persistTimer) clearTimeout(this.persistTimer);
    this.persistTimer = setTimeout(() => {
      this.persistTimer = null;
      this._persistNow(quiet);
    }, quiet ? 500 : 1500);
  }

  _persistNow(isUnload = false) {
    const payload = this._buildPersistPayload();
    try {
      localStorage.setItem(LOCAL_STORAGE_KEY, JSON.stringify(payload));
    } catch {}

    if (isUnload && typeof navigator.sendBeacon === 'function') {
      // sendBeacon uses POST; server expects PUT, so use keepalive fetch instead
      try {
        fetch('/api/player/state', {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload),
          keepalive: true,
        }).catch(() => {});
      } catch {}
      return;
    }

    const req = typeof api?.savePlayerState === 'function'
      ? api.savePlayerState(payload)
      : fetch('/api/player/state', {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload),
        });

    Promise.resolve(req).catch(() => {});
  }

  _autoRestoreFromStorage() {
    this.hasRestoredState = true;
    try {
      const raw = localStorage.getItem(LOCAL_STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        this.restoreState(parsed);
      }
    } catch {}
  }

  restoreState(saved) {
    if (!saved || typeof saved !== 'object') return;
    this.hasRestoredState = true;

    const p = store.getState().player;
    const hasSavedQueue = Array.isArray(saved.queue_ids) && saved.queue_ids.length > 0;
    const validQueue = hasSavedQueue
      ? saved.queue_ids.map(Number).filter((id) => this._getTrack(id) != null)
      : p.queueIds;

    let currentTrackId = saved.current_track_id != null && this._getTrack(Number(saved.current_track_id))
      ? Number(saved.current_track_id)
      : p.currentTrackId;

    let queueIndex = typeof saved.queue_index === 'number' && saved.current_track_id != null
      ? saved.queue_index
      : p.queueIndex;
    if (currentTrackId != null) {
      if (queueIndex < 0 || validQueue[queueIndex] !== currentTrackId) {
        const found = validQueue.indexOf(currentTrackId);
        if (found >= 0) {
          queueIndex = found;
        } else {
          validQueue.unshift(currentTrackId);
          queueIndex = 0;
        }
      }
    }

    const eqGains = Array.isArray(saved.eq_gains) && saved.eq_gains.length === 10
      ? saved.eq_gains.map((n) => clamp(Number(n) || 0, -12, 12))
      : p.eqGains;

    const track = currentTrackId != null ? this._getTrack(currentTrackId) : null;
    const restoredPos = Number.isFinite(Number(saved.position_sec)) ? Math.max(0, Number(saved.position_sec)) : 0;

    this._patchPlayer({
      currentTrackId,
      queueIds: validQueue,
      queueIndex,
      currentTime: restoredPos,
      duration: track?.duration || 0,
      shuffle: saved.shuffle != null ? !!saved.shuffle : p.shuffle,
      repeat: ['off', 'all', 'one'].includes(saved.repeat) ? saved.repeat : p.repeat,
      volume: saved.volume != null ? clamp(Number(saved.volume), 0, 1) : p.volume,
      speed: saved.speed != null ? clamp(Number(saved.speed), 0.5, 2.0) : p.speed,
      crossfadeSec: saved.crossfade_sec != null ? clamp(Number(saved.crossfade_sec), 0, 12) : p.crossfadeSec,
      eqEnabled: saved.eq_enabled != null ? !!saved.eq_enabled : p.eqEnabled,
      eqPreset: saved.eq_preset || p.eqPreset,
      eqGains,
      normalization: saved.normalization != null ? !!saved.normalization : p.normalization,
    });

    if (saved.visualizer_mode && ['bars', 'wave', 'halo', 'minimal'].includes(saved.visualizer_mode)) {
      const ui = store.getState().ui;
      store.setState({ ui: { ...ui, visualizerMode: saved.visualizer_mode } });
    }

    if (track) {
      this.pendingRestoredPosition = restoredPos;
      this.activeDeck.trackId = track.id;
      this.activeDeck.el.src = streamUrl(track.id);
      this._applyPlaybackRate(this.activeDeck.el, store.getState().player.speed, store.getState().player.preservePitch);
      this._resetPerTrackTracking(track.id);
      updateAmbientFromTrack(track);
    } else {
      resetAmbient();
    }

    this._syncAllDspParams();
  }
}

export const audioEngine = new SoundScopeAudioEngine();

export function initAudioEngine() {
  audioEngine.init();
  return audioEngine;
}

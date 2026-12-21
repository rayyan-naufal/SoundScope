// SoundScope v3 — Immersive Full-Screen Now Playing ("Zen Stage")
// Dynamic ambient radial mesh + blurred cover backdrop, auto-fading topbar (4s idle),
// 4 live 60fps Web Audio visualizer modes (Bars, Ribbon Wave, Radial Halo, Minimal),
// synced click-to-seek lyrics, Up Next peek, and floating frosted transport console.

import { store, getTrack, setZenOpen, setDrawer, writePref } from '../state.js';
import { api, coverUrl } from '../api.js';
import { t } from '../i18n.js';
import { escapeHtml, formatTime, renderCover, ICONS } from '../utils.js';
import { audioEngine } from '../audio/engine.js';
import { createVisualizer } from '../audio/visualizer.js';
import { showToast } from './toast.js';
import {
  LYRICS_PROVIDERS,
  formatDeltaSec,
  formatOffsetLabel,
  snapshotBaseLyrics,
  shiftLyricsOffset,
  buildSaveLyricsPayload,
  providerBadgeText,
  getDefaultLyricsProvider,
  resolveDefaultLyrics,
} from './lyrics-helpers.js';

const lyricsCache = new Map();

function formatZenTelemetry(track) {
  if (!track) return '';
  const items = [];
  if (track.codec) items.push(String(track.codec).toUpperCase());
  if (track.bitrate && Number(track.bitrate) > 0) {
    const kbps = Number(track.bitrate) > 2000 ? Math.round(Number(track.bitrate) / 1000) : Math.round(Number(track.bitrate));
    items.push(`${kbps} kbps`);
  }
  if (track.sample_rate && Number(track.sample_rate) > 0) {
    items.push(`${(Number(track.sample_rate) / 1000).toFixed(1)} kHz`);
  }
  if (track.tempo) items.push(track.tempo);
  if (track.release_year) items.push(String(track.release_year));
  return items.join(' · ');
}

function findActiveLyricIndex(lines, currentTime) {
  if (!lines || !lines.length) return -1;
  let active = -1;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].time <= currentTime + 0.15) active = i;
    else break;
  }
  return active;
}

export function initZenStage(zenEl) {
  if (!zenEl) return;

  zenEl.innerHTML = `
    <div class="ss-zen-backdrop">
      <img class="ss-zen-backdrop-img" id="ssZenBgImg" alt="" hidden>
      <div class="ss-zen-backdrop-mesh"></div>
    </div>

    <header class="ss-zen-topbar" data-window-drag="true">
      <div class="ss-zen-context-pill" id="ssZenContextPill">
        ${ICONS.audioWaveform}
        <strong id="ssZenContextText">SoundScope</strong>
      </div>

      <div class="ss-zen-pill-group" id="ssZenVizGroup" role="tablist" aria-label="Visualizer Mode">
        <button type="button" class="ss-zen-pill-btn" data-viz="bars">${escapeHtml(t('viz_bars'))}</button>
        <button type="button" class="ss-zen-pill-btn" data-viz="wave">${escapeHtml(t('viz_wave'))}</button>
        <button type="button" class="ss-zen-pill-btn" data-viz="halo">${escapeHtml(t('viz_halo'))}</button>
        <button type="button" class="ss-zen-pill-btn" data-viz="minimal">${escapeHtml(t('viz_minimal'))}</button>
      </div>

      <div class="ss-zen-top-right">
        <div class="ss-zen-pill-group" id="ssZenPanelGroup" role="tablist" aria-label="Zen Panel">
          <button type="button" class="ss-zen-pill-btn" data-panel="split">${escapeHtml(t('zen_panel_split'))}</button>
          <button type="button" class="ss-zen-pill-btn" data-panel="lyrics">${escapeHtml(t('zen_panel_lyrics'))}</button>
          <button type="button" class="ss-zen-pill-btn" data-panel="queue">${escapeHtml(t('zen_panel_queue'))}</button>
          <button type="button" class="ss-zen-pill-btn" data-panel="art">${escapeHtml(t('zen_panel_art'))}</button>
        </div>
        <button type="button" class="ss-dock-icon-btn" id="ssZenFxBtn" title="${escapeHtml(t('drawer_fx'))}">
          ${ICONS.sliders}
        </button>
        <button type="button" class="ss-dock-icon-btn" id="ssZenCloseBtn" title="${escapeHtml(t('player_zen_close'))}" aria-label="${escapeHtml(t('player_zen_close'))}">
          ${ICONS.minimize}
        </button>
      </div>
    </header>

    <div class="ss-zen-stage">
      <section class="ss-zen-primary">
        <div class="ss-zen-art-stage">
          <canvas class="ss-zen-halo-canvas" id="ssZenHaloCanvas"></canvas>
          <div class="ss-zen-cover-wrap" id="ssZenCoverSlot">${renderCover(null, 'full')}</div>
        </div>
        <div class="ss-zen-track-meta">
          <h1 class="ss-zen-title" id="ssZenTitle">${escapeHtml(t('player_no_track'))}</h1>
          <div class="ss-zen-artist" id="ssZenArtist">${escapeHtml(t('player_select_prompt'))}</div>
          <div class="ss-zen-telemetry-pill" id="ssZenTelemetry" hidden></div>
        </div>
        <div class="ss-zen-viz-wrap">
          <canvas class="ss-zen-viz-canvas" id="ssZenVizCanvas"></canvas>
        </div>
      </section>

      <aside class="ss-zen-side" id="ssZenSide">
        <div class="ss-zen-panel-card" id="ssZenLyricsCard">
          <div class="ss-drawer-section-head">
            <span class="ss-eyebrow" id="ssZenLyricsHeading">${escapeHtml(t('drawer_lyrics'))}</span>
            <span class="ss-eyebrow" id="ssZenLyricsBadge"></span>
          </div>
          <div class="ss-lyrics-provider-bar ss-zen-lyrics-controls">
            <select class="ss-lyrics-provider-select" id="ssZenLyricsProvider" aria-label="Lyrics Provider">
              ${LYRICS_PROVIDERS.map((p) => `<option value="${p.id}">${escapeHtml(p.label)}</option>`).join('')}
            </select>
            <button type="button" class="ss-pill-toggle" id="ssZenLyricsCandBtn" title="${escapeHtml(t('lyrics_find_candidates'))}">${ICONS.search}</button>
            <button type="button" class="ss-pill-toggle is-active" id="ssZenLyricsSaveBtn" hidden>${escapeHtml(t('lyrics_save_online'))}</button>
          </div>
          <div class="ss-lyrics-offset-bar" id="ssZenLyricsOffsetBar" hidden>
            <span class="ss-eyebrow">${escapeHtml(t('lyrics_offset_label'))}</span>
            <div class="ss-lyrics-offset-btns">
              <button type="button" class="ss-size-btn ss-offset-btn" data-zen-offset="-500">-0.5</button>
              <button type="button" class="ss-size-btn ss-offset-btn" data-zen-offset="-100">-0.1</button>
              <button type="button" class="ss-offset-readout mono" id="ssZenOffsetReadout" data-zen-offset-reset="0">0.0s</button>
              <button type="button" class="ss-size-btn ss-offset-btn" data-zen-offset="100">+0.1</button>
              <button type="button" class="ss-size-btn ss-offset-btn" data-zen-offset="500">+0.5</button>
            </div>
          </div>
          <div class="ss-lyrics-candidates-panel" id="ssZenLyricsCandidates" hidden></div>
          <div class="ss-zen-lyrics-scroll" id="ssZenLyricsBody"></div>
        </div>
        <div class="ss-zen-panel-card" id="ssZenQueueCard">
          <div class="ss-drawer-section-head">
            <span class="ss-eyebrow" id="ssZenQueueHeading">${escapeHtml(t('queue_up_next'))}</span>
            <span class="ss-eyebrow" id="ssZenQueueCount"></span>
          </div>
          <div class="ss-zen-upnext-list" id="ssZenQueueList"></div>
        </div>
      </aside>
    </div>

    <div class="ss-zen-transport">
      <div class="ss-scrubber-row">
        <span class="ss-time-code is-elapsed" id="ssZenElapsed">0:00</span>
        <div class="ss-scrubber" id="ssZenScrubber" role="slider" tabindex="0" aria-label="Seek">
          <div class="ss-scrubber-track">
            <div class="ss-scrubber-ab-range" id="ssZenAbRange"></div>
            <div class="ss-scrubber-ab-pin" id="ssZenAbPinA"></div>
            <div class="ss-scrubber-fill" id="ssZenFill"></div>
            <div class="ss-scrubber-thumb" id="ssZenThumb"></div>
          </div>
          <div class="ss-scrubber-tooltip" id="ssZenTooltip">0:00</div>
        </div>
        <span class="ss-time-code" id="ssZenDuration">0:00</span>
      </div>

      <div class="ss-zen-controls-bar">
        <div class="ss-zen-controls-left">
          <button type="button" class="ss-dock-like-btn" id="ssZenLikeBtn" title="${escapeHtml(t('ctx_like'))}">
            <span id="ssZenLikeIcon">${ICONS.heart}</span>
          </button>
          <button type="button" class="ss-dock-icon-btn" id="ssZenRadioBtn" title="${escapeHtml(t('player_radio_tip'))}">
            ${ICONS.radio}
          </button>
        </div>

        <div class="ss-transport-row">
          <button type="button" class="ss-dock-icon-btn" id="ssZenShuffleBtn">${ICONS.shuffle}</button>
          <button type="button" class="ss-dock-icon-btn" id="ssZenPrevBtn">${ICONS.prev}</button>
          <button type="button" class="ss-play-btn" id="ssZenPlayBtn"><span id="ssZenPlayIcon">${ICONS.play}</span></button>
          <button type="button" class="ss-dock-icon-btn" id="ssZenNextBtn">${ICONS.next}</button>
          <button type="button" class="ss-dock-icon-btn" id="ssZenRepeatBtn"><span id="ssZenRepeatIcon">${ICONS.repeat}</span></button>
        </div>

        <div class="ss-zen-controls-right">
          <div class="ss-volume-wrap">
            <button type="button" class="ss-dock-icon-btn" id="ssZenMuteBtn">
              <span id="ssZenVolIcon">${ICONS.volume}</span>
            </button>
            <input type="range" class="ss-volume-slider" id="ssZenVolSlider" min="0" max="1" step="0.01" value="0.85" aria-label="Volume">
          </div>
        </div>
      </div>
    </div>
  `;

  // Refs
  const bgImg = zenEl.querySelector('#ssZenBgImg');
  const contextText = zenEl.querySelector('#ssZenContextText');
  const vizGroup = zenEl.querySelector('#ssZenVizGroup');
  const panelGroup = zenEl.querySelector('#ssZenPanelGroup');
  const fxBtn = zenEl.querySelector('#ssZenFxBtn');
  const closeBtn = zenEl.querySelector('#ssZenCloseBtn');

  const coverSlot = zenEl.querySelector('#ssZenCoverSlot');
  const titleEl = zenEl.querySelector('#ssZenTitle');
  const artistEl = zenEl.querySelector('#ssZenArtist');
  const telemetryEl = zenEl.querySelector('#ssZenTelemetry');
  const vizCanvas = zenEl.querySelector('#ssZenVizCanvas');
  const haloCanvas = zenEl.querySelector('#ssZenHaloCanvas');

  const lyricsCard = zenEl.querySelector('#ssZenLyricsCard');
  const lyricsBadge = zenEl.querySelector('#ssZenLyricsBadge');
  const lyricsProviderSel = zenEl.querySelector('#ssZenLyricsProvider');
  const lyricsCandBtn = zenEl.querySelector('#ssZenLyricsCandBtn');
  const lyricsSaveBtn = zenEl.querySelector('#ssZenLyricsSaveBtn');
  const lyricsOffsetBar = zenEl.querySelector('#ssZenLyricsOffsetBar');
  const lyricsOffsetReadout = zenEl.querySelector('#ssZenOffsetReadout');
  const lyricsCandidatesEl = zenEl.querySelector('#ssZenLyricsCandidates');
  const lyricsBody = zenEl.querySelector('#ssZenLyricsBody');
  const queueCard = zenEl.querySelector('#ssZenQueueCard');
  const queueCountEl = zenEl.querySelector('#ssZenQueueCount');
  const queueListEl = zenEl.querySelector('#ssZenQueueList');

  const elapsedEl = zenEl.querySelector('#ssZenElapsed');
  const durationEl = zenEl.querySelector('#ssZenDuration');
  const scrubber = zenEl.querySelector('#ssZenScrubber');
  const fillEl = zenEl.querySelector('#ssZenFill');
  const thumbEl = zenEl.querySelector('#ssZenThumb');
  const tooltipEl = zenEl.querySelector('#ssZenTooltip');
  const abRangeEl = zenEl.querySelector('#ssZenAbRange');
  const abPinAEl = zenEl.querySelector('#ssZenAbPinA');

  const likeBtn = zenEl.querySelector('#ssZenLikeBtn');
  const likeIcon = zenEl.querySelector('#ssZenLikeIcon');
  const radioBtn = zenEl.querySelector('#ssZenRadioBtn');
  const shuffleBtn = zenEl.querySelector('#ssZenShuffleBtn');
  const prevBtn = zenEl.querySelector('#ssZenPrevBtn');
  const playBtn = zenEl.querySelector('#ssZenPlayBtn');
  const playIcon = zenEl.querySelector('#ssZenPlayIcon');
  const nextBtn = zenEl.querySelector('#ssZenNextBtn');
  const repeatBtn = zenEl.querySelector('#ssZenRepeatBtn');
  const repeatIcon = zenEl.querySelector('#ssZenRepeatIcon');
  const muteBtn = zenEl.querySelector('#ssZenMuteBtn');
  const volIcon = zenEl.querySelector('#ssZenVolIcon');
  const volSlider = zenEl.querySelector('#ssZenVolSlider');

  // Dual visualizer instances: inline canvas (bars/wave/minimal) + orbiting halo canvas
  const inlineViz = createVisualizer(vizCanvas, () => audioEngine.getAnalyser());
  const haloViz = createVisualizer(haloCanvas, () => audioEngine.getAnalyser());
  haloViz.setMode('halo');

  let idleTimer = null;
  let wasZenOpen = false;
  let wasPlaying = false;
  let lastTrackId = Symbol('init');
  let lastQueueSig = '';
  let lastLyricsTrackId = null;
  let currentLyricsData = null;
  let zenLyricsProvider = getDefaultLyricsProvider(store.getState());
  let zenLyricsReqSeq = 0;
  let zenShowCandidates = false;
  let lastActiveLyricIdx = -1;
  let userScrollingLyricsUntil = 0;
  let isScrubbing = false;
  let scrubPreviewTime = 0;

  // ==================== IDLE AUTO-FADE ====================
  function bumpActivity() {
    zenEl.classList.remove('is-idle');
    if (idleTimer) clearTimeout(idleTimer);
    const st = store.getState();
    if (st.ui.zenOpen && st.player.isPlaying) {
      idleTimer = setTimeout(() => {
        if (store.getState().ui.zenOpen && store.getState().player.isPlaying) {
          zenEl.classList.add('is-idle');
        }
      }, 4000);
    }
  }

  zenEl.addEventListener('pointermove', bumpActivity);
  zenEl.addEventListener('pointerdown', bumpActivity);

  // ==================== EVENTS ====================
  closeBtn.addEventListener('click', () => setZenOpen(false));
  fxBtn.addEventListener('click', () => {
    setZenOpen(false);
    setDrawer('fx');
  });

  vizGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-viz]');
    if (!btn) return;
    const mode = btn.dataset.viz;
    writePref('visualizer_mode', mode);
    store.setState({ ui: { visualizerMode: mode } });
    audioEngine._schedulePersist(false);
  });

  panelGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-panel]');
    if (!btn) return;
    const panel = btn.dataset.panel;
    writePref('zen_panel', panel);
    store.setState({ ui: { zenPanel: panel } });
  });

  lyricsBody.addEventListener('click', (e) => {
    const lineBtn = e.target.closest('[data-lyric-time]');
    if (!lineBtn) return;
    const sec = parseFloat(lineBtn.dataset.lyricTime);
    if (Number.isFinite(sec)) audioEngine.seek(sec);
  });

  lyricsBody.addEventListener('wheel', () => {
    userScrollingLyricsUntil = Date.now() + 5000;
  }, { passive: true });

  queueListEl.addEventListener('click', (e) => {
    const row = e.target.closest('[data-queue-idx]');
    if (!row) return;
    const idx = parseInt(row.dataset.queueIdx, 10);
    const p = store.getState().player;
    if (Number.isFinite(idx) && p.queueIds[idx] != null) {
      audioEngine.playTrack(p.queueIds[idx], { queueIds: p.queueIds, startIndex: idx });
    }
  });

  likeBtn.addEventListener('click', () => {
    const id = store.getState().player.currentTrackId;
    if (id != null) store.emit('player:toggleLike', { trackId: id });
  });
  radioBtn.addEventListener('click', () => {
    const id = store.getState().player.currentTrackId;
    if (id != null) audioEngine.startRadio(id);
  });
  shuffleBtn.addEventListener('click', () => audioEngine.toggleShuffle());
  prevBtn.addEventListener('click', () => audioEngine.prev());
  playBtn.addEventListener('click', () => audioEngine.togglePlay());
  nextBtn.addEventListener('click', () => audioEngine.next());
  repeatBtn.addEventListener('click', () => audioEngine.cycleRepeat());
  muteBtn.addEventListener('click', () => audioEngine.toggleMute());
  volSlider.addEventListener('input', () => {
    const v = parseFloat(volSlider.value);
    if (Number.isFinite(v)) audioEngine.setVolume(v);
  });

  // Scrubber interaction
  function calcRatio(clientX) {
    const rect = scrubber.getBoundingClientRect();
    return rect.width > 0 ? Math.max(0, Math.min(1, (clientX - rect.left) / rect.width)) : 0;
  }

  scrubber.addEventListener('pointermove', (e) => {
    const dur = store.getState().player.duration || 0;
    const ratio = calcRatio(e.clientX);
    if (dur > 0) {
      tooltipEl.textContent = formatTime(ratio * dur);
      tooltipEl.style.left = `${ratio * 100}%`;
      tooltipEl.classList.add('has-time');
    }
    if (isScrubbing && dur > 0) {
      scrubPreviewTime = ratio * dur;
      fillEl.style.width = `${ratio * 100}%`;
      thumbEl.style.left = `${ratio * 100}%`;
      elapsedEl.textContent = formatTime(scrubPreviewTime);
    }
  });

  scrubber.addEventListener('pointerdown', (e) => {
    const dur = store.getState().player.duration || 0;
    if (dur <= 0) return;
    isScrubbing = true;
    scrubber.classList.add('is-scrubbing');
    try { scrubber.setPointerCapture(e.pointerId); } catch {}
    const ratio = calcRatio(e.clientX);
    scrubPreviewTime = ratio * dur;
    fillEl.style.width = `${ratio * 100}%`;
    thumbEl.style.left = `${ratio * 100}%`;
    elapsedEl.textContent = formatTime(scrubPreviewTime);
  });

  function finishZenScrub(e) {
    if (!isScrubbing) return;
    isScrubbing = false;
    scrubber.classList.remove('is-scrubbing');
    try { scrubber.releasePointerCapture(e.pointerId); } catch {}
    audioEngine.seek(scrubPreviewTime);
  }
  scrubber.addEventListener('pointerup', finishZenScrub);
  scrubber.addEventListener('pointercancel', finishZenScrub);

  // ==================== LYRICS LOADER ====================
  function syncZenLyricsControls() {
    if (lyricsProviderSel) {
      lyricsProviderSel.value = zenLyricsProvider || 'local';
    }
    if (lyricsSaveBtn) {
      lyricsSaveBtn.hidden = !(currentLyricsData?._isOnlinePreview && currentLyricsData?.has_lyrics);
    }
    if (lyricsOffsetBar) {
      lyricsOffsetBar.hidden = !(currentLyricsData?.has_lyrics && currentLyricsData?.synced);
    }
    if (lyricsOffsetReadout) {
      lyricsOffsetReadout.textContent = formatOffsetLabel(currentLyricsData?.offset_ms || 0);
    }
    if (lyricsCandBtn) {
      lyricsCandBtn.classList.toggle('is-active', zenShowCandidates);
    }
    if (lyricsCandidatesEl) {
      lyricsCandidatesEl.hidden = !zenShowCandidates;
    }
  }

  async function loadZenLyrics(trackId, force = false, providerOverride = null) {
    if (trackId == null) {
      zenLyricsReqSeq += 1;
      currentLyricsData = null;
      lastLyricsTrackId = null;
      zenShowCandidates = false;
      renderZenLyrics(null);
      return;
    }
    const defaultProv = providerOverride || getDefaultLyricsProvider(store.getState());
    if (!force && lastLyricsTrackId === trackId && currentLyricsData) return;
    lastLyricsTrackId = trackId;
    zenShowCandidates = false;

    if (!force && lyricsCache.has(trackId)) {
      currentLyricsData = lyricsCache.get(trackId);
      zenLyricsProvider = currentLyricsData?._isOnlinePreview ? (currentLyricsData.source_provider || defaultProv) : 'local';
      renderZenLyrics(currentLyricsData);
      return;
    }

    const reqId = ++zenLyricsReqSeq;
    zenLyricsProvider = defaultProv;
    lyricsBadge.textContent = '';
    lyricsBody.innerHTML = `<div class="ss-empty-drawer"><p>${escapeHtml(defaultProv !== 'local' ? t('lyrics_searching') : 'Loading lyrics...')}</p></div>`;
    syncZenLyricsControls();
    try {
      const resolved = await resolveDefaultLyrics(api, trackId, defaultProv);
      if (zenLyricsReqSeq !== reqId || lastLyricsTrackId !== trackId) return;
      lyricsCache.set(trackId, resolved.data);
      currentLyricsData = resolved.data;
      zenLyricsProvider = resolved.provider;
      renderZenLyrics(resolved.data);
    } catch {
      if (zenLyricsReqSeq !== reqId || lastLyricsTrackId !== trackId) return;
      currentLyricsData = { has_lyrics: false, synced: false, lines: [], plain: '', offset_ms: 0 };
      zenLyricsProvider = 'local';
      renderZenLyrics(currentLyricsData);
    }
  }

  async function fetchOnlineZenLyrics(provider, candidateId = '') {
    const trackId = store.getState().player.currentTrackId;
    if (trackId == null) return;
    const prevProvider = zenLyricsProvider;
    const reqId = ++zenLyricsReqSeq;
    zenLyricsProvider = provider;
    if (provider === 'local') {
      await loadZenLyrics(trackId, true, 'local');
      if (zenLyricsReqSeq !== reqId) return;
      if (currentLyricsData) store.emit('lyrics:updated', { trackId, lyrics: currentLyricsData });
      return;
    }
    lyricsBody.innerHTML = `<div class="ss-empty-drawer"><p>${escapeHtml(t('lyrics_searching'))}</p></div>`;
    syncZenLyricsControls();
    try {
      const res = await api.fetchOnlineLyrics(trackId, { provider, candidateId, offsetMs: 0 });
      const data = snapshotBaseLyrics({
        ...res,
        _isOnlinePreview: true,
        _candidateId: res?.candidate_id || candidateId || '',
      });
      if (zenLyricsReqSeq !== reqId || lastLyricsTrackId !== trackId) return;
      lyricsCache.set(trackId, data);
      currentLyricsData = data;
      zenShowCandidates = false;
      store.emit('lyrics:updated', { trackId, lyrics: data });
    } catch (err) {
      if (zenLyricsReqSeq !== reqId || lastLyricsTrackId !== trackId) return;
      zenLyricsProvider = prevProvider;
      showToast(err?.message || 'Failed fetching online lyrics', 'error');
      renderZenLyrics(currentLyricsData);
    }
  }

  async function toggleZenCandidates() {
    const trackId = store.getState().player.currentTrackId;
    if (trackId == null) return;
    if (zenShowCandidates) {
      zenShowCandidates = false;
      syncZenLyricsControls();
      return;
    }
    zenShowCandidates = true;
    lyricsCandidatesEl.innerHTML = `<div class="ss-lyrics-cand-empty">${escapeHtml(t('lyrics_searching'))}</div>`;
    syncZenLyricsControls();
    try {
      const prov = zenLyricsProvider === 'local' ? 'all' : zenLyricsProvider;
      const res = await api.searchLyrics(trackId, { provider: prov });
      if (lastLyricsTrackId !== trackId) return;
      const cands = Array.isArray(res?.candidates) ? res.candidates : [];
      if (cands.length === 0) {
        const errMsg = Array.isArray(res?.errors) && res.errors.length
          ? res.errors.map((e) => `${e.provider}: ${e.message}`).join(' · ')
          : t('lyrics_no_candidates');
        lyricsCandidatesEl.innerHTML = `<div class="ss-lyrics-cand-empty">${escapeHtml(errMsg)}</div>`;
      } else {
        lyricsCandidatesEl.innerHTML = cands.slice(0, 8).map((c) => `
          <button type="button" class="ss-lyrics-cand-row" data-zen-cand-provider="${escapeHtml(c.provider)}" data-zen-cand-id="${escapeHtml(c.candidate_id)}">
            <div class="ss-lyrics-cand-main">
              <span class="ss-lyrics-cand-title">${escapeHtml(c.title || 'Untitled')}</span>
              <span class="ss-lyrics-cand-meta">${escapeHtml(c.artist || '')}</span>
            </div>
            <div class="ss-lyrics-cand-badges">
              <span class="ss-cand-tag mono">${escapeHtml(formatDeltaSec(c.duration_delta_sec))}</span>
              <span class="ss-cand-tag ${c.synced ? 'is-synced' : 'is-plain'}">${escapeHtml(c.provider)} · ${c.synced ? 'LRC' : 'TXT'}</span>
            </div>
          </button>
        `).join('');
      }
    } catch (err) {
      if (lastLyricsTrackId !== trackId) return;
      lyricsCandidatesEl.innerHTML = `<div class="ss-lyrics-cand-empty">${escapeHtml(err?.message || 'Search failed')}</div>`;
    }
  }

  function applyZenOffset(deltaMs, absolute = false) {
    const trackId = store.getState().player.currentTrackId;
    if (trackId == null || !currentLyricsData?.synced) return;
    const nextMs = absolute ? deltaMs : (Number(currentLyricsData.offset_ms) || 0) + deltaMs;
    const shifted = shiftLyricsOffset(currentLyricsData, nextMs);
    currentLyricsData = shifted;
    lyricsCache.set(trackId, shifted);
    store.emit('lyrics:updated', { trackId, lyrics: shifted });
  }

  if (lyricsProviderSel) {
    lyricsProviderSel.addEventListener('change', () => {
      fetchOnlineZenLyrics(lyricsProviderSel.value || 'local');
    });
  }
  if (lyricsCandBtn) {
    lyricsCandBtn.addEventListener('click', toggleZenCandidates);
  }
  if (lyricsSaveBtn) {
    lyricsSaveBtn.addEventListener('click', async () => {
      const trackId = store.getState().player.currentTrackId;
      const payload = buildSaveLyricsPayload(currentLyricsData);
      if (trackId == null || !payload) return;
      try {
        const res = await api.saveLyrics(trackId, payload);
        const saved = snapshotBaseLyrics(res?.lyrics || { ...currentLyricsData, _isOnlinePreview: false });
        lyricsCache.set(trackId, saved);
        currentLyricsData = saved;
        store.emit('lyrics:updated', { trackId, lyrics: saved });
        showToast(t('lyrics_online_saved'), 'ok');
      } catch {
        showToast('Failed to save lyrics', 'error');
      }
    });
  }
  if (lyricsOffsetBar) {
    lyricsOffsetBar.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-zen-offset]');
      if (btn) {
        applyZenOffset(parseInt(btn.dataset.zenOffset, 10), false);
        return;
      }
      if (e.target.closest('[data-zen-offset-reset]')) {
        applyZenOffset(0, true);
      }
    });
  }
  if (lyricsCandidatesEl) {
    lyricsCandidatesEl.addEventListener('click', (e) => {
      const row = e.target.closest('[data-zen-cand-provider]');
      if (!row) return;
      fetchOnlineZenLyrics(row.dataset.zenCandProvider, row.dataset.zenCandId || '');
    });
  }

  function renderZenLyrics(data) {
    lastActiveLyricIdx = -1;
    syncZenLyricsControls();
    if (!data || !data.has_lyrics) {
      lyricsBadge.textContent = '';
      lyricsBody.innerHTML = `
        <div class="ss-empty-drawer">
          ${ICONS.lyrics}
          <p>${escapeHtml(t('lyrics_empty'))}</p>
        </div>`;
      return;
    }

    lyricsBadge.textContent = providerBadgeText(data, t);
    if (data.synced && Array.isArray(data.lines) && data.lines.length > 0) {
      lyricsBody.innerHTML = data.lines
        .map((ln, idx) => `<button type="button" class="ss-zen-lyric-line" data-lyric-idx="${idx}" data-lyric-time="${ln.time}">${escapeHtml(ln.text || '···')}</button>`)
        .join('');
      syncActiveLyricLine(store.getState().player.currentTime);
    } else if (data.plain) {
      lyricsBody.innerHTML = `<div class="ss-zen-lyrics-plain">${escapeHtml(data.plain)}</div>`;
    } else {
      lyricsBadge.textContent = '';
      lyricsBody.innerHTML = `<div class="ss-empty-drawer">${ICONS.lyrics}<p>${escapeHtml(t('lyrics_empty'))}</p></div>`;
    }
  }

  function syncActiveLyricLine(currentTime) {
    if (!currentLyricsData?.synced || !currentLyricsData.lines?.length) return;
    const idx = findActiveLyricIndex(currentLyricsData.lines, currentTime);
    if (idx === lastActiveLyricIdx) return;
    lastActiveLyricIdx = idx;

    const nodes = lyricsBody.querySelectorAll('.ss-zen-lyric-line');
    nodes.forEach((el, i) => {
      el.classList.toggle('is-current', i === idx);
    });

    if (idx >= 0 && nodes[idx] && Date.now() > userScrollingLyricsUntil) {
      nodes[idx].scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }

  function renderZenQueue(player) {
    const start = Math.max(0, player.queueIndex + 1);
    const upcoming = player.queueIds.slice(start, start + 14);
    const sig = `${player.queueIndex}:${upcoming.join(',')}`;
    if (sig === lastQueueSig) return;
    lastQueueSig = sig;

    queueCountEl.textContent = upcoming.length ? `${upcoming.length}` : '';
    if (!upcoming.length) {
      queueListEl.innerHTML = `<div class="ss-empty-drawer"><p>${escapeHtml(t('queue_empty'))}</p></div>`;
      return;
    }

    queueListEl.innerHTML = upcoming
      .map((id, offset) => {
        const tr = getTrack(id);
        if (!tr) return '';
        const qIdx = start + offset;
        return `
          <div class="ss-queue-row" data-queue-idx="${qIdx}">
            <div class="ss-queue-art">${renderCover(tr, 'sm')}</div>
            <div class="ss-queue-meta">
              <div class="ss-queue-title">${escapeHtml(tr.title || tr.file_name)}</div>
              <div class="ss-queue-artist">${escapeHtml(tr.artist || 'Unknown Artist')}</div>
            </div>
            <span class="ss-time-code">${formatTime(tr.duration)}</span>
          </div>`;
      })
      .join('');
  }

  // ==================== VISUALIZER LIFECYCLE ====================
  function syncVisualizers(state) {
    const open = state.ui.zenOpen;
    const playing = state.player.isPlaying;
    const mode = state.ui.visualizerMode || 'bars';

    zenEl.dataset.viz = mode;
    if (mode !== 'halo') inlineViz.setMode(mode);

    if (open && playing) {
      if (mode === 'halo') {
        inlineViz.stop();
        haloViz.start();
      } else {
        haloViz.stop();
        inlineViz.start();
      }
    } else {
      inlineViz.stop();
      haloViz.stop();
      if (open) {
        if (mode === 'halo') haloViz.resize();
        else inlineViz.resize();
      }
    }
  }

  // ==================== STATE SYNC ====================
  function syncZen(state) {
    const ui = state.ui;
    const p = state.player;
    const track = getTrack(p.currentTrackId);

    zenEl.classList.toggle('is-playing', p.isPlaying);
    zenEl.dataset.panel = ui.zenPanel || 'split';

    // Update topbar active pill buttons
    vizGroup.querySelectorAll('[data-viz]').forEach((b) => {
      b.classList.toggle('is-active', b.dataset.viz === ui.visualizerMode);
    });
    panelGroup.querySelectorAll('[data-panel]').forEach((b) => {
      b.classList.toggle('is-active', b.dataset.panel === ui.zenPanel);
    });

    // Panel visibility
    const panel = ui.zenPanel || 'split';
    lyricsCard.hidden = panel === 'queue' || panel === 'art';
    queueCard.hidden = panel === 'lyrics' || panel === 'art';

    if (!ui.zenOpen) {
      wasZenOpen = false;
      wasPlaying = false;
      if (idleTimer) { clearTimeout(idleTimer); idleTimer = null; }
      zenEl.classList.remove('is-idle');
      syncVisualizers(state);
      return;
    }

    // Track change updates
    const curId = track ? track.id : null;
    if (curId !== lastTrackId) {
      lastTrackId = curId;
      coverSlot.innerHTML = renderCover(track, 'full');
      const bgUrl = coverUrl(track);
      if (bgUrl) {
        bgImg.src = bgUrl;
        bgImg.hidden = false;
      } else {
        bgImg.removeAttribute('src');
        bgImg.hidden = true;
      }

      if (track) {
        titleEl.textContent = track.title || track.file_name;
        artistEl.textContent = track.album ? `${track.artist || 'Unknown Artist'} — ${track.album}` : (track.artist || 'Unknown Artist');
        const tele = formatZenTelemetry(track);
        telemetryEl.textContent = tele;
        telemetryEl.hidden = !tele;
      } else {
        titleEl.textContent = t('player_no_track');
        artistEl.textContent = t('player_select_prompt');
        telemetryEl.hidden = true;
      }

      loadZenLyrics(curId);
    }

    contextText.textContent = p.contextLabel || state.library.libraries.find((l) => l.is_active)?.name || 'SoundScope';

    // Transport buttons
    const isLiked = Boolean(track && track.is_liked);
    likeBtn.classList.toggle('is-liked', isLiked);
    likeIcon.innerHTML = isLiked ? ICONS.heartFilled : ICONS.heart;
    playBtn.classList.toggle('is-playing', p.isPlaying);
    playIcon.innerHTML = p.isPlaying ? ICONS.pause : ICONS.play;
    shuffleBtn.classList.toggle('is-active', !!p.shuffle);
    repeatBtn.classList.toggle('is-active', p.repeat !== 'off');
    repeatIcon.innerHTML = p.repeat === 'one' ? ICONS.repeat1 : ICONS.repeat;

    // Volume
    const vol = p.muted ? 0 : (p.volume ?? 0.85);
    volIcon.innerHTML = p.muted || vol <= 0 ? ICONS.volumeMute : vol < 0.45 ? ICONS.volumeLow : ICONS.volume;
    volSlider.value = String(vol);
    volSlider.style.setProperty('--vol-pct', `${Math.round(vol * 100)}%`);

    // Scrubber & A-B bracket
    const dur = p.duration || 0;
    const cur = p.currentTime || 0;
    durationEl.textContent = formatTime(dur);
    if (!isScrubbing) {
      elapsedEl.textContent = formatTime(cur);
      const pct = dur > 0 ? Math.max(0, Math.min(100, (cur / dur) * 100)) : 0;
      fillEl.style.width = `${pct}%`;
      thumbEl.style.left = `${pct}%`;
    }
    if (dur > 0 && p.abLoop?.a != null) {
      const pctA = Math.max(0, Math.min(100, (p.abLoop.a / dur) * 100));
      if (p.abLoop.b != null && p.abLoop.b > p.abLoop.a) {
        abPinAEl.classList.remove('is-visible');
        abRangeEl.style.left = `${pctA}%`;
        abRangeEl.style.width = `${Math.min(100, (p.abLoop.b / dur) * 100) - pctA}%`;
        abRangeEl.classList.add('is-visible');
      } else {
        abRangeEl.classList.remove('is-visible');
        abPinAEl.style.left = `${pctA}%`;
        abPinAEl.classList.add('is-visible');
      }
    } else {
      abRangeEl.classList.remove('is-visible');
      abPinAEl.classList.remove('is-visible');
    }

    syncActiveLyricLine(cur);
    renderZenQueue(p);
    syncVisualizers(state);

    // Only reset the 4s idle fade timer on open or play-state transitions (NOT on 4Hz timeupdate ticks)
    const justOpened = !wasZenOpen;
    const playStateChanged = p.isPlaying !== wasPlaying;
    wasZenOpen = true;
    wasPlaying = p.isPlaying;
    if (justOpened || (playStateChanged && p.isPlaying)) {
      bumpActivity();
    } else if (playStateChanged && !p.isPlaying) {
      if (idleTimer) { clearTimeout(idleTimer); idleTimer = null; }
      zenEl.classList.remove('is-idle');
    }
  }

  store.subscribe(syncZen);
  store.on('lyrics:updated', ({ trackId, lyrics }) => {
    if (trackId != null && lyrics) {
      const snap = snapshotBaseLyrics(lyrics);
      lyricsCache.set(trackId, snap);
      if (trackId === lastLyricsTrackId) {
        currentLyricsData = snap;
        zenLyricsProvider = snap._isOnlinePreview ? (snap.source_provider || 'lrclib') : 'local';
        renderZenLyrics(snap);
      }
    }
  });
  store.on('lyrics:defaultProviderChanged', ({ provider }) => {
    lyricsCache.clear();
    currentLyricsData = null;
    zenLyricsProvider = provider || getDefaultLyricsProvider(store.getState());
    const st = store.getState();
    const curId = st.player.currentTrackId;
    if (st.ui.zenOpen && curId != null) {
      loadZenLyrics(curId, true, zenLyricsProvider);
    } else {
      lastLyricsTrackId = null;
    }
  });
  store.on('track:likeToggled', () => {
    if (store.getState().ui.zenOpen) syncZen(store.getState());
  });

  syncZen(store.getState());
}

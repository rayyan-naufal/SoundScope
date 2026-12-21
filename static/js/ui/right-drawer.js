// SoundScope v3 — Contextual 348px Right Drawer
// 4 Tabs: Queue (drag-reorder, autoplay radio, history), Lyrics (synced LRC/SYLT + USLT + inline editor),
//         Inspector (metadata chips, audio telemetry, cover palette, Edit in Studio),
//         Audio FX (10-band Graphic EQ + live SVG curve + 7 presets, Normalization, Crossfade, Speed, A-B Loop, Sleep Timer, Visualizer).

import { store, getTrack, setDrawer, setMode, navigate, writePref } from '../state.js';
import { api } from '../api.js';
import { t } from '../i18n.js';
import { showToast } from './toast.js';
import {
  escapeHtml,
  formatTime,
  formatBytes,
  formatRelativeTime,
  parseArtists,
  renderCover,
  ICONS,
} from '../utils.js';
import { audioEngine, EQ_BANDS, EQ_BAND_LABELS, EQ_PRESETS } from '../audio/engine.js';
import { getTrackSwatches } from '../audio/ambient.js';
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

const PRESET_LIST = [
  { id: 'flat', labelKey: 'fx_preset_flat' },
  { id: 'bass_boost', labelKey: 'fx_preset_bass' },
  { id: 'vocal_clarity', labelKey: 'fx_preset_vocal' },
  { id: 'late_night', labelKey: 'fx_preset_night' },
  { id: 'studio_warm', labelKey: 'fx_preset_warm' },
  { id: 'electronic', labelKey: 'fx_preset_electronic' },
  { id: 'acoustic', labelKey: 'fx_preset_acoustic' },
];

const SPEED_OPTIONS = [0.5, 0.75, 0.85, 1.0, 1.15, 1.25, 1.5, 2.0];
const SLEEP_OPTIONS = [
  { id: 'off', labelKey: 'fx_sleep_off' },
  { id: '15', labelKey: 'fx_sleep_15m' },
  { id: '30', labelKey: 'fx_sleep_30m' },
  { id: '45', labelKey: 'fx_sleep_45m' },
  { id: '60', labelKey: 'fx_sleep_60m' },
  { id: 'track', labelKey: 'fx_sleep_track' },
];
const VIZ_OPTIONS = [
  { id: 'bars', labelKey: 'viz_bars' },
  { id: 'wave', labelKey: 'viz_wave' },
  { id: 'halo', labelKey: 'viz_halo' },
  { id: 'minimal', labelKey: 'viz_minimal' },
];

function buildEqCurveSvg(gains, enabled) {
  const w = 300;
  const h = 62;
  const padX = 12;
  const padY = 8;
  const innerW = w - padX * 2;
  const innerH = h - padY * 2;
  const midY = h / 2;

  const pts = EQ_BANDS.map((_, i) => {
    const db = enabled ? (Number(gains?.[i]) || 0) : 0;
    const x = padX + (i / (EQ_BANDS.length - 1)) * innerW;
    const y = midY - (db / 12) * (innerH / 2);
    return [x, y];
  });

  // Smooth Catmull-Rom-style quadratic spline path
  let linePath = `M ${pts[0][0].toFixed(1)} ${pts[0][1].toFixed(1)}`;
  for (let i = 0; i < pts.length - 1; i++) {
    const mx = ((pts[i][0] + pts[i + 1][0]) / 2).toFixed(1);
    const my = ((pts[i][1] + pts[i + 1][1]) / 2).toFixed(1);
    linePath += ` Q ${pts[i][0].toFixed(1)} ${pts[i][1].toFixed(1)}, ${mx} ${my}`;
  }
  const last = pts[pts.length - 1];
  linePath += ` T ${last[0].toFixed(1)} ${last[1].toFixed(1)}`;

  const areaPath = `${linePath} L ${last[0].toFixed(1)} ${midY.toFixed(1)} L ${pts[0][0].toFixed(1)} ${midY.toFixed(1)} Z`;
  const strokeColor = enabled ? 'var(--accent)' : 'var(--ink-muted)';
  const dots = pts
    .map(([x, y]) => `<circle cx="${x.toFixed(1)}" cy="${y.toFixed(1)}" r="2.3" fill="${strokeColor}"/>`)
    .join('');

  return `
    <svg class="ss-eq-curve-svg" viewBox="0 0 ${w} ${h}" preserveAspectRatio="none" aria-hidden="true">
      <defs>
        <linearGradient id="ssEqAreaGrad" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="rgba(229, 160, 60, ${enabled ? '0.32' : '0.08'})"/>
          <stop offset="100%" stop-color="rgba(229, 160, 60, 0.02)"/>
        </linearGradient>
      </defs>
      <line x1="0" y1="${midY}" x2="${w}" y2="${midY}" stroke="var(--border-default)" stroke-dasharray="3 3" stroke-width="1"/>
      <path d="${areaPath}" fill="url(#ssEqAreaGrad)"/>
      <path d="${linePath}" fill="none" stroke="${strokeColor}" stroke-width="2" stroke-linecap="round"/>
      ${dots}
    </svg>
  `;
}

function findActiveLyricIdx(lines, currentTime) {
  if (!lines || !lines.length) return -1;
  let active = -1;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].time <= currentTime + 0.15) active = i;
    else break;
  }
  return active;
}

function formatDb(val) {
  const n = Number(val) || 0;
  if (Math.abs(n) < 0.05) return '0';
  return `${n > 0 ? '+' : ''}${Number.isInteger(n) ? n : n.toFixed(1)}`;
}

export function initRightDrawer(drawerEl) {
  if (!drawerEl) return;

  let queueSubTab = 'upnext'; // 'upnext' | 'history'
  let lyricsSize = 'md'; // 'sm' | 'md' | 'lg'
  let editingLyrics = false;
  let lyricsTrackId = null;
  let lyricsData = null;
  let lyricsProvider = getDefaultLyricsProvider(store.getState());
  let lyricsReqSeq = 0;
  let lyricsLoadingOnline = false;
  let lyricsCandidates = [];
  let lyricsShowCandidates = false;
  let lyricsCandidatesLoading = false;
  let lyricsSearchError = '';
  let lastActiveLyricIdx = -1;
  let lyricsManualScrollUntil = 0;
  const lyricsCache = new Map();

  let dragFromQueueIdx = null;
  let inspectedTrackId = null;
  let lastPlayingTrackId = store.getState().player.currentTrackId;
  let lastStructuralSig = '';
  let lastDrawerTab = 'closed';

  function getInspectedTrackId(state) {
    if (inspectedTrackId != null) return inspectedTrackId;
    if (state.ui?.inspectedTrackId != null) return state.ui.inspectedTrackId;
    return state.player.currentTrackId;
  }

  // Build stable header + body container once
  drawerEl.innerHTML = `
    <div class="ss-drawer-header">
      <div class="ss-drawer-tabs" role="tablist" id="ssDrawerTabs">
        <button type="button" class="ss-drawer-tab" data-tab="queue" title="${escapeHtml(t('drawer_queue'))} (Q)">${escapeHtml(t('drawer_queue'))}</button>
        <button type="button" class="ss-drawer-tab" data-tab="lyrics" title="${escapeHtml(t('drawer_lyrics'))} (Y)">${escapeHtml(t('drawer_lyrics'))}</button>
        <button type="button" class="ss-drawer-tab" data-tab="inspector" title="${escapeHtml(t('drawer_inspector'))} (I)">${escapeHtml(t('drawer_inspector'))}</button>
        <button type="button" class="ss-drawer-tab" data-tab="fx" title="${escapeHtml(t('drawer_fx'))} (E)">${escapeHtml(t('drawer_fx'))}</button>
      </div>
      <button type="button" class="ss-mini-icon-btn" id="ssDrawerCloseBtn" title="${escapeHtml(t('drawer_close'))}" aria-label="${escapeHtml(t('drawer_close'))}">
        ${ICONS.x}
      </button>
    </div>
    <div class="ss-drawer-body" id="ssDrawerBody"></div>
  `;

  const tabsEl = drawerEl.querySelector('#ssDrawerTabs');
  const closeBtn = drawerEl.querySelector('#ssDrawerCloseBtn');
  const bodyEl = drawerEl.querySelector('#ssDrawerBody');

  tabsEl.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-tab]');
    if (!btn) return;
    setDrawer(btn.dataset.tab);
  });

  closeBtn.addEventListener('click', () => setDrawer('closed'));

  // ==================== TAB RENDERERS ====================

  function renderQueueTab(state) {
    const p = state.player;
    const nowTrack = getTrack(p.currentTrackId);
    const start = Math.max(0, p.queueIndex + 1);
    const upNext = p.queueIds.slice(start);
    const history = [...p.historyIds].reverse();

    const nowHtml = nowTrack
      ? `
        <div class="ss-drawer-section">
          <div class="ss-drawer-section-head">
            <span class="ss-eyebrow">${escapeHtml(t('queue_now_playing'))}</span>
          </div>
          <div class="ss-queue-now-card">
            <div class="ss-queue-art">${renderCover(nowTrack, 'sm')}</div>
            <div class="ss-queue-meta">
              <div class="ss-queue-title" title="${escapeHtml(nowTrack.title || nowTrack.file_name)}">${escapeHtml(nowTrack.title || nowTrack.file_name)}</div>
              <div class="ss-queue-artist" title="${escapeHtml(nowTrack.artist || '')}">${escapeHtml(nowTrack.artist || 'Unknown Artist')}</div>
            </div>
            <button type="button" class="ss-mini-icon-btn" data-action="start-radio" data-track-id="${nowTrack.id}" title="${escapeHtml(t('player_radio_tip'))}">
              ${ICONS.radio}
            </button>
          </div>
        </div>`
      : '';

    let listHtml = '';
    if (queueSubTab === 'upnext') {
      if (!upNext.length) {
        listHtml = `<div class="ss-empty-drawer">${ICONS.queue}<p>${escapeHtml(t('queue_empty'))}</p></div>`;
      } else {
        listHtml = `<div class="ss-queue-list" id="ssQueueDropList">${upNext
          .map((id, offset) => {
            const tr = getTrack(id);
            if (!tr) return '';
            const qIdx = start + offset;
            return `
              <div class="ss-queue-row" draggable="true" data-queue-idx="${qIdx}" data-track-id="${tr.id}">
                <span class="ss-drag-handle" aria-hidden="true">${ICONS.gripVertical}</span>
                <div class="ss-queue-art">${renderCover(tr, 'sm')}</div>
                <div class="ss-queue-meta">
                  <div class="ss-queue-title" title="${escapeHtml(tr.title || tr.file_name)}">${escapeHtml(tr.title || tr.file_name)}</div>
                  <div class="ss-queue-artist">${escapeHtml(tr.artist || 'Unknown Artist')}</div>
                </div>
                <div class="ss-queue-row-actions">
                  <button type="button" class="ss-mini-icon-btn" data-action="move-next" data-queue-idx="${qIdx}" title="${escapeHtml(t('ctx_play_next'))}">${ICONS.chevronUp}</button>
                  <button type="button" class="ss-mini-icon-btn is-danger" data-action="remove-queue" data-queue-idx="${qIdx}" title="${escapeHtml(t('queue_remove'))}">${ICONS.x}</button>
                </div>
              </div>`;
          })
          .join('')}</div>`;
      }
    } else {
      if (!history.length) {
        listHtml = `<div class="ss-empty-drawer">${ICONS.clock}<p>${escapeHtml(t('queue_history_empty'))}</p></div>`;
      } else {
        listHtml = `<div class="ss-queue-list">${history
          .slice(0, 40)
          .map((id) => {
            const tr = getTrack(id);
            if (!tr) return '';
            return `
              <div class="ss-queue-row" data-action="play-history" data-track-id="${tr.id}">
                <div class="ss-queue-art">${renderCover(tr, 'sm')}</div>
                <div class="ss-queue-meta">
                  <div class="ss-queue-title">${escapeHtml(tr.title || tr.file_name)}</div>
                  <div class="ss-queue-artist">${escapeHtml(tr.artist || 'Unknown Artist')}</div>
                </div>
                <span class="ss-time-code">${formatTime(tr.duration)}</span>
              </div>`;
          })
          .join('')}</div>`;
      }
    }

    bodyEl.innerHTML = `
      ${nowHtml}
      <div class="ss-toggle-row">
        <div class="ss-toggle-label">
          <span class="ss-toggle-title">${escapeHtml(t('queue_autoplay'))}</span>
          <span class="ss-toggle-desc">Keep similar tracks playing when queue ends</span>
        </div>
        <button type="button" class="ss-switch ${p.autoplayRadio ? 'is-on' : ''}" data-action="toggle-autoplay" role="switch" aria-checked="${p.autoplayRadio}"></button>
      </div>
      <div class="ss-drawer-section">
        <div class="ss-drawer-section-head">
          <div class="ss-queue-subtabs">
            <button type="button" class="ss-pill-toggle ${queueSubTab === 'upnext' ? 'is-active' : ''}" data-queue-subtab="upnext">${escapeHtml(t('queue_up_next'))} (${upNext.length})</button>
            <button type="button" class="ss-pill-toggle ${queueSubTab === 'history' ? 'is-active' : ''}" data-queue-subtab="history">${escapeHtml(t('queue_history'))}</button>
          </div>
          ${queueSubTab === 'upnext' && upNext.length ? `<button type="button" class="ss-link-btn" data-action="clear-queue">${escapeHtml(t('queue_clear'))}</button>` : ''}
        </div>
        ${listHtml}
      </div>
    `;
  }

  async function fetchLyricsForDrawer(trackId, force = false, providerOverride = null) {
    if (trackId == null) {
      lyricsReqSeq += 1;
      lyricsTrackId = null;
      lyricsData = null;
      lyricsCandidates = [];
      lyricsShowCandidates = false;
      lyricsSearchError = '';
      lyricsLoadingOnline = false;
      return;
    }
    const defaultProv = providerOverride || getDefaultLyricsProvider(store.getState());
    if (!force && lyricsCache.has(trackId)) {
      lyricsTrackId = trackId;
      lyricsData = lyricsCache.get(trackId);
      lyricsProvider = lyricsData?._isOnlinePreview ? (lyricsData.source_provider || defaultProv) : 'local';
      return;
    }
    const reqId = ++lyricsReqSeq;
    lyricsTrackId = trackId;
    lyricsData = null;
    lyricsCandidates = [];
    lyricsShowCandidates = false;
    lyricsSearchError = '';
    lyricsProvider = defaultProv;
    lyricsLoadingOnline = defaultProv !== 'local';
    try {
      const resolved = await resolveDefaultLyrics(api, trackId, defaultProv);
      if (lyricsReqSeq !== reqId || lyricsTrackId !== trackId) return;
      lyricsLoadingOnline = false;
      lyricsCache.set(trackId, resolved.data);
      lyricsData = resolved.data;
      lyricsProvider = resolved.provider;
      if (store.getState().ui.drawerTab === 'lyrics') renderLyricsTab(store.getState());
    } catch {
      if (lyricsReqSeq !== reqId || lyricsTrackId !== trackId) return;
      lyricsLoadingOnline = false;
      lyricsData = { has_lyrics: false, synced: false, lines: [], plain: '', offset_ms: 0 };
      lyricsProvider = 'local';
      if (store.getState().ui.drawerTab === 'lyrics') renderLyricsTab(store.getState());
    }
  }

  async function fetchOnlineLyricsForDrawer(provider, candidateId = '') {
    const trackId = store.getState().player.currentTrackId;
    if (trackId == null) return;
    const prevProvider = lyricsProvider;
    const reqId = ++lyricsReqSeq;
    lyricsProvider = provider;
    lyricsSearchError = '';
    if (provider === 'local') {
      await fetchLyricsForDrawer(trackId, true, 'local');
      if (lyricsReqSeq !== reqId) return;
      if (lyricsData) store.emit('lyrics:updated', { trackId, lyrics: lyricsData });
      else renderLyricsTab(store.getState());
      return;
    }
    lyricsLoadingOnline = true;
    renderLyricsTab(store.getState());
    try {
      const res = await api.fetchOnlineLyrics(trackId, { provider, candidateId, offsetMs: 0 });
      const data = snapshotBaseLyrics({
        ...res,
        _isOnlinePreview: true,
        _candidateId: res?.candidate_id || candidateId || '',
      });
      if (lyricsReqSeq !== reqId || lyricsTrackId !== trackId) return;
      lyricsLoadingOnline = false;
      lyricsCache.set(trackId, data);
      lyricsData = data;
      lyricsShowCandidates = false;
      store.emit('lyrics:updated', { trackId, lyrics: data });
    } catch (err) {
      if (lyricsReqSeq !== reqId || lyricsTrackId !== trackId) return;
      lyricsLoadingOnline = false;
      lyricsProvider = prevProvider;
      lyricsSearchError = err?.message || 'Failed fetching online lyrics';
      showToast(lyricsSearchError, 'error');
      if (store.getState().ui.drawerTab === 'lyrics') renderLyricsTab(store.getState());
    }
  }

  async function searchCandidatesForDrawer() {
    const trackId = store.getState().player.currentTrackId;
    if (trackId == null) return;
    lyricsShowCandidates = true;
    lyricsCandidatesLoading = true;
    lyricsSearchError = '';
    renderLyricsTab(store.getState());
    try {
      const prov = lyricsProvider === 'local' ? 'all' : lyricsProvider;
      const res = await api.searchLyrics(trackId, { provider: prov });
      if (lyricsTrackId !== trackId) return;
      lyricsCandidates = Array.isArray(res?.candidates) ? res.candidates : [];
      if (Array.isArray(res?.errors) && res.errors.length > 0 && lyricsCandidates.length === 0) {
        lyricsSearchError = res.errors.map((er) => `${er.provider}: ${er.message}`).join(' · ');
      }
    } catch (err) {
      if (lyricsTrackId !== trackId) return;
      lyricsCandidates = [];
      lyricsSearchError = err?.message || 'Search failed';
    } finally {
      lyricsCandidatesLoading = false;
      if (store.getState().ui.drawerTab === 'lyrics') renderLyricsTab(store.getState());
    }
  }

  function applyOffsetDeltaForDrawer(deltaMs, absolute = false) {
    const trackId = store.getState().player.currentTrackId;
    if (trackId == null || !lyricsData?.synced) return;
    const nextMs = absolute ? deltaMs : (Number(lyricsData.offset_ms) || 0) + deltaMs;
    const shifted = shiftLyricsOffset(lyricsData, nextMs);
    lyricsData = shifted;
    lyricsCache.set(trackId, shifted);
    lastActiveLyricIdx = -1;
    store.emit('lyrics:updated', { trackId, lyrics: shifted });
  }

  function renderLyricsTab(state) {
    const track = getTrack(state.player.currentTrackId);
    if (!track) {
      bodyEl.innerHTML = `<div class="ss-empty-drawer">${ICONS.lyrics}<p>${escapeHtml(t('inspector_empty'))}</p></div>`;
      return;
    }

    if (lyricsTrackId !== track.id) {
      editingLyrics = false;
      if (lyricsCache.has(track.id)) {
        lyricsTrackId = track.id;
        lyricsData = lyricsCache.get(track.id);
        lyricsProvider = lyricsData?._isOnlinePreview ? (lyricsData.source_provider || 'lrclib') : 'local';
        lyricsCandidates = [];
        lyricsShowCandidates = false;
        lyricsSearchError = '';
      } else {
        bodyEl.innerHTML = `<div class="ss-empty-drawer"><p>Loading lyrics...</p></div>`;
        fetchLyricsForDrawer(track.id);
        return;
      }
    }

    if (editingLyrics) {
      let draft = '';
      if (lyricsData?.synced && (lyricsData._baseLines || lyricsData.lines)?.length) {
        const srcLines = lyricsData._baseLines || lyricsData.lines;
        draft = srcLines
          .map((ln) => {
            const m = Math.floor(ln.time / 60);
            const s = (ln.time % 60).toFixed(2).padStart(5, '0');
            return `[${String(m).padStart(2, '0')}:${s}] ${ln.text}`;
          })
          .join('\n');
      } else if (lyricsData?.plain) {
        draft = lyricsData.plain;
      }

      bodyEl.innerHTML = `
        <div class="ss-lyrics-editor">
          <div class="ss-drawer-section-head">
            <span class="ss-eyebrow">${escapeHtml(t('lyrics_edit'))}</span>
          </div>
          <textarea class="ss-lyrics-textarea" id="ssLyricsTextarea" placeholder="${escapeHtml(t('lyrics_placeholder'))}">${escapeHtml(draft)}</textarea>
          <div class="ss-lyrics-editor-actions">
            <button type="button" class="ss-pill-toggle" data-action="cancel-lyrics-edit">${escapeHtml(t('lyrics_cancel'))}</button>
            <button type="button" class="ss-pill-toggle is-active" data-action="save-lyrics">${escapeHtml(t('lyrics_save'))}</button>
          </div>
        </div>
      `;
      return;
    }

    const badge = providerBadgeText(lyricsData, t);
    const defaultOnline = state.settings?.lyrics_provider || 'lrclib';
    const currentProv = lyricsProvider || (lyricsData?._isOnlinePreview ? lyricsData.source_provider : 'local');

    const providerBarHtml = `
      <div class="ss-lyrics-provider-bar">
        <select class="ss-lyrics-provider-select" id="ssDrawerLyricsProvider" aria-label="Lyrics Provider">
          ${LYRICS_PROVIDERS.map((p) => `<option value="${p.id}" ${currentProv === p.id ? 'selected' : ''}>${escapeHtml(p.label)}</option>`).join('')}
        </select>
        <button type="button" class="ss-pill-toggle ${lyricsShowCandidates ? 'is-active' : ''}" data-action="toggle-lyrics-candidates" title="${escapeHtml(t('lyrics_find_candidates'))}">
          ${ICONS.search}<span>${escapeHtml(t('lyrics_find_candidates'))}</span>
        </button>
        ${lyricsData?._isOnlinePreview && lyricsData?.has_lyrics
          ? `<button type="button" class="ss-pill-toggle is-active" data-action="save-online-lyrics" title="${escapeHtml(t('lyrics_save_online'))}">${ICONS.save}<span>${escapeHtml(t('lyrics_save_online'))}</span></button>`
          : ''}
      </div>
    `;

    const offsetBarHtml = lyricsData?.has_lyrics && lyricsData?.synced
      ? `
        <div class="ss-lyrics-offset-bar">
          <span class="ss-eyebrow">${escapeHtml(t('lyrics_offset_label'))}</span>
          <div class="ss-lyrics-offset-btns">
            <button type="button" class="ss-size-btn ss-offset-btn" data-lyrics-offset="-500">-0.5</button>
            <button type="button" class="ss-size-btn ss-offset-btn" data-lyrics-offset="-100">-0.1</button>
            <button type="button" class="ss-offset-readout mono" data-lyrics-offset-reset="0" title="Reset offset">${escapeHtml(formatOffsetLabel(lyricsData.offset_ms))}</button>
            <button type="button" class="ss-size-btn ss-offset-btn" data-lyrics-offset="100">+0.1</button>
            <button type="button" class="ss-size-btn ss-offset-btn" data-lyrics-offset="500">+0.5</button>
          </div>
        </div>
      `
      : '';

    const candidatesHtml = lyricsShowCandidates
      ? `
        <div class="ss-lyrics-candidates-panel">
          ${lyricsCandidatesLoading
            ? `<div class="ss-lyrics-cand-empty">${escapeHtml(t('lyrics_searching'))}</div>`
            : lyricsCandidates.length === 0
              ? `<div class="ss-lyrics-cand-empty">${escapeHtml(lyricsSearchError || t('lyrics_no_candidates'))}</div>`
              : lyricsCandidates.slice(0, 10).map((c) => `
                  <button type="button" class="ss-lyrics-cand-row" data-cand-provider="${escapeHtml(c.provider)}" data-cand-id="${escapeHtml(c.candidate_id)}">
                    <div class="ss-lyrics-cand-main">
                      <span class="ss-lyrics-cand-title">${escapeHtml(c.title || 'Untitled')}</span>
                      <span class="ss-lyrics-cand-meta">${escapeHtml(c.artist || '')}${c.album ? ` · ${escapeHtml(c.album)}` : ''}</span>
                    </div>
                    <div class="ss-lyrics-cand-badges">
                      <span class="ss-cand-tag mono">${escapeHtml(formatDeltaSec(c.duration_delta_sec))}</span>
                      <span class="ss-cand-tag ${c.synced ? 'is-synced' : 'is-plain'}">${escapeHtml(c.provider)} · ${c.synced ? 'LRC' : 'TXT'}</span>
                    </div>
                  </button>
                `).join('')}
        </div>
      `
      : '';

    const toolbarHtml = `
      <div class="ss-lyrics-toolbar">
        <div class="ss-size-group" role="group" aria-label="Text size">
          <button type="button" class="ss-size-btn ${lyricsSize === 'sm' ? 'is-active' : ''}" data-lyrics-size="sm">S</button>
          <button type="button" class="ss-size-btn ${lyricsSize === 'md' ? 'is-active' : ''}" data-lyrics-size="md">M</button>
          <button type="button" class="ss-size-btn ${lyricsSize === 'lg' ? 'is-active' : ''}" data-lyrics-size="lg">L</button>
        </div>
        <div style="display:flex;align-items:center;gap:6px;">
          ${badge ? `<span class="ss-eyebrow">${escapeHtml(badge)}</span>` : ''}
          <button type="button" class="ss-pill-toggle" data-action="edit-lyrics">${ICONS.edit}<span>${escapeHtml(t('lyrics_edit'))}</span></button>
        </div>
      </div>
      ${providerBarHtml}
      ${offsetBarHtml}
      ${candidatesHtml}
    `;

    if (lyricsLoadingOnline) {
      bodyEl.innerHTML = `${toolbarHtml}<div class="ss-empty-drawer"><p>${escapeHtml(t('lyrics_searching'))}</p></div>`;
      return;
    }

    if (!lyricsData || !lyricsData.has_lyrics) {
      const quickProv = defaultOnline === 'local' ? 'lrclib' : defaultOnline;
      const quickLabel = LYRICS_PROVIDERS.find((p) => p.id === quickProv)?.label || 'LRCLIB';
      bodyEl.innerHTML = `
        ${toolbarHtml}
        <div class="ss-empty-drawer">
          ${ICONS.lyrics}
          <p>${escapeHtml(lyricsSearchError || t('lyrics_empty'))}</p>
          <div style="display:flex;flex-wrap:wrap;justify-content:center;gap:8px;margin-top:4px;">
            <button type="button" class="ss-pill-toggle is-active" data-action="quick-fetch-online" data-provider="${escapeHtml(quickProv)}">${escapeHtml(quickLabel)}</button>
            <button type="button" class="ss-pill-toggle" data-action="toggle-lyrics-candidates">${escapeHtml(t('lyrics_find_candidates'))}</button>
            <button type="button" class="ss-pill-toggle" data-action="edit-lyrics">${escapeHtml(t('lyrics_edit'))}</button>
          </div>
        </div>
      `;
      return;
    }

    lastActiveLyricIdx = -1;
    let contentHtml = '';
    if (lyricsData.synced && Array.isArray(lyricsData.lines) && lyricsData.lines.length > 0) {
      contentHtml = lyricsData.lines
        .map((ln, i) => `<button type="button" class="ss-lyric-line" data-lyric-idx="${i}" data-lyric-time="${ln.time}">${escapeHtml(ln.text || '···')}</button>`)
        .join('');
    } else {
      contentHtml = `<div class="ss-lyrics-plain">${escapeHtml(lyricsData.plain || '')}</div>`;
    }

    bodyEl.innerHTML = `
      ${toolbarHtml}
      <div class="ss-lyrics-container" id="ssDrawerLyricsList" data-size="${lyricsSize}">
        ${contentHtml}
      </div>
    `;
    syncDrawerLyricHighlight(state.player.currentTime);
  }

  function syncDrawerLyricHighlight(currentTime) {
    if (store.getState().ui.drawerTab !== 'lyrics' || editingLyrics) return;
    if (!lyricsData?.synced || !lyricsData.lines?.length) return;
    const list = bodyEl.querySelector('#ssDrawerLyricsList');
    if (!list) return;

    const idx = findActiveLyricIdx(lyricsData.lines, currentTime);
    if (idx === lastActiveLyricIdx) return;
    lastActiveLyricIdx = idx;

    const lines = list.querySelectorAll('.ss-lyric-line');
    lines.forEach((el, i) => {
      el.classList.toggle('is-current', i === idx);
      el.classList.toggle('is-past', idx >= 0 && i < idx);
    });

    if (idx >= 0 && lines[idx] && Date.now() > lyricsManualScrollUntil) {
      lines[idx].scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }

  function renderInspectorTab(state) {
    const targetId = getInspectedTrackId(state);
    const track = getTrack(targetId);
    if (!track) {
      bodyEl.innerHTML = `<div class="ss-empty-drawer">${ICONS.info}<p>${escapeHtml(t('inspector_empty'))}</p></div>`;
      return;
    }

    const isInspectingOther = state.player.currentTrackId != null && track.id !== state.player.currentTrackId;
    const inspectBannerHtml = isInspectingOther
      ? `
        <div class="ss-drawer-section-head">
          <span class="ss-eyebrow">${escapeHtml(t('drawer_inspector'))}</span>
          <button type="button" class="ss-pill-toggle" data-action="inspect-now-playing">${escapeHtml(t('queue_now_playing'))}</button>
        </div>`
      : '';

    const parsed = parseArtists(track.artist, track.album_artist);
    const artistChips = parsed.all
      .map((name) => `<button type="button" class="ss-meta-chip" data-nav-artist="${escapeHtml(name)}">${escapeHtml(name)}</button>`)
      .join('');

    const taxChips = [];
    if (track.decade) taxChips.push(`<button type="button" class="ss-meta-chip" data-filter-key="decade" data-filter-val="${escapeHtml(track.decade)}">${escapeHtml(track.decade)}</button>`);
    if (track.parent_genre) taxChips.push(`<button type="button" class="ss-meta-chip" data-filter-key="parentGenre" data-filter-val="${escapeHtml(track.parent_genre)}">${escapeHtml(track.parent_genre)}</button>`);
    if (track.genre) taxChips.push(`<button type="button" class="ss-meta-chip" data-filter-key="genre" data-filter-val="${escapeHtml(track.genre)}">${escapeHtml(track.genre)}</button>`);
    if (track.sub_genre) taxChips.push(`<button type="button" class="ss-meta-chip" data-filter-key="subGenre" data-filter-val="${escapeHtml(track.sub_genre)}">${escapeHtml(track.sub_genre)}</button>`);
    for (const m of (track.mood || [])) {
      taxChips.push(`<button type="button" class="ss-meta-chip" data-filter-key="mood" data-filter-val="${escapeHtml(m)}">${escapeHtml(m)}</button>`);
    }
    if (track.tempo) taxChips.push(`<span class="ss-meta-chip is-static">${escapeHtml(track.tempo)}</span>`);

    const codec = track.codec ? String(track.codec).toUpperCase() : (track.file_name?.split('.').pop()?.toUpperCase() || '—');
    const bitrate = track.bitrate && Number(track.bitrate) > 0
      ? `${Number(track.bitrate) > 2000 ? Math.round(Number(track.bitrate) / 1000) : Math.round(Number(track.bitrate))} kbps`
      : '—';
    const sr = track.sample_rate && Number(track.sample_rate) > 0
      ? `${(Number(track.sample_rate) / 1000).toFixed(1)} kHz`
      : '—';
    const rg = track.replaygain_db != null && Number.isFinite(Number(track.replaygain_db))
      ? `${Number(track.replaygain_db) > 0 ? '+' : ''}${Number(track.replaygain_db).toFixed(1)} dB`
      : '—';
    const swatches = getTrackSwatches(track.id) || [];

    bodyEl.innerHTML = `
      ${inspectBannerHtml}
      <div class="ss-inspector-art-wrap">${renderCover(track, 'full')}</div>

      <div class="ss-inspector-head">
        <div class="ss-inspector-title">${escapeHtml(track.title || track.file_name)}</div>
        ${track.album ? `<button type="button" class="ss-inspector-album" data-nav-album="${escapeHtml(track.album)}" data-nav-album-artist="${escapeHtml(parsed.primary)}">${escapeHtml(track.album)}${track.release_year ? ` (${track.release_year})` : ''}</button>` : ''}
        <div class="ss-chip-wrap is-centered" style="margin-top:4px;">${artistChips}</div>
      </div>

      ${taxChips.length ? `
        <div class="ss-drawer-section">
          <span class="ss-eyebrow">${escapeHtml(t('inspector_metadata'))}</span>
          <div class="ss-chip-wrap">${taxChips.join('')}</div>
        </div>` : ''}

      <div class="ss-drawer-section">
        <span class="ss-eyebrow">${escapeHtml(t('inspector_technical'))}</span>
        <div class="ss-telemetry-grid">
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('inspector_codec'))}</span><span class="ss-telemetry-val">${escapeHtml(codec)}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('inspector_bitrate'))}</span><span class="ss-telemetry-val">${escapeHtml(bitrate)}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('inspector_sample_rate'))}</span><span class="ss-telemetry-val">${escapeHtml(sr)}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('inspector_file_size'))}</span><span class="ss-telemetry-val">${escapeHtml(formatBytes(track.file_size))}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('col_duration'))}</span><span class="ss-telemetry-val">${escapeHtml(formatTime(track.duration))}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">ReplayGain</span><span class="ss-telemetry-val">${escapeHtml(rg)}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('inspector_plays'))}</span><span class="ss-telemetry-val">${track.play_count || 0}</span></div>
          <div class="ss-telemetry-cell"><span class="ss-telemetry-label">${escapeHtml(t('inspector_last_played'))}</span><span class="ss-telemetry-val">${escapeHtml(formatRelativeTime(track.last_played_at) || '—')}</span></div>
        </div>
      </div>

      ${swatches.length ? `
        <div class="ss-drawer-section">
          <span class="ss-eyebrow">${escapeHtml(t('inspector_palette'))}</span>
          <div class="ss-swatch-strip">
            ${swatches.map((hex) => `<span class="ss-swatch-dot" style="background:${escapeHtml(hex)}" title="${escapeHtml(hex)}"></span>`).join('')}
          </div>
        </div>` : ''}

      <div class="ss-drawer-section">
        <span class="ss-eyebrow">${escapeHtml(t('inspector_file_path'))}</span>
        <div class="ss-telemetry-cell">
          <span class="ss-telemetry-val" style="white-space:normal;word-break:break-all;font-size:10.5px;font-weight:400;color:var(--ink-secondary);">${escapeHtml(track.file_path || track.file_name)}</span>
        </div>
      </div>

      <button type="button" class="ss-pill-toggle is-active" style="justify-content:center;height:34px;" data-action="edit-in-studio" data-track-id="${track.id}">
        ${ICONS.edit}<span>${escapeHtml(t('inspector_edit_studio'))}</span>
      </button>
    `;
  }

  function renderFxTab(state) {
    const p = state.player;
    const ui = state.ui;
    const gains = Array.isArray(p.eqGains) && p.eqGains.length === 10 ? p.eqGains : EQ_PRESETS.flat;

    let sleepCountdown = '';
    if (p.sleepTimer?.mode === 'track') {
      sleepCountdown = t('fx_sleep_track');
    } else if (p.sleepTimer?.endsAt) {
      const rem = Math.max(0, Math.ceil((p.sleepTimer.endsAt - Date.now()) / 1000));
      sleepCountdown = formatTime(rem);
    }

    bodyEl.innerHTML = `
      <!-- 10-Band Graphic EQ -->
      <div class="ss-fx-card">
        <div class="ss-drawer-section-head">
          <span class="ss-eyebrow">${escapeHtml(t('fx_eq_title'))}</span>
          <div style="display:flex;align-items:center;gap:8px;">
            <button type="button" class="ss-link-btn" data-action="eq-reset">${escapeHtml(t('fx_eq_reset'))}</button>
            <button type="button" class="ss-switch ${p.eqEnabled ? 'is-on' : ''}" data-action="toggle-eq" role="switch" aria-checked="${p.eqEnabled}" title="${escapeHtml(p.eqEnabled ? t('fx_eq_enabled') : t('fx_eq_bypass'))}"></button>
          </div>
        </div>

        <div class="ss-eq-curve-box" id="ssEqCurveBox">
          ${buildEqCurveSvg(gains, p.eqEnabled)}
        </div>

        <div class="ss-eq-presets">
          ${PRESET_LIST.map((pr) => `
            <button type="button" class="ss-eq-preset-btn ${p.eqPreset === pr.id ? 'is-active' : ''}" data-eq-preset="${pr.id}">
              ${escapeHtml(t(pr.labelKey))}
            </button>`).join('')}
        </div>

        <div class="ss-eq-bands ${p.eqEnabled ? '' : 'is-bypassed'}" id="ssEqBands">
          ${EQ_BANDS.map((freq, idx) => `
            <div class="ss-eq-band-col">
              <span class="ss-eq-db-readout" data-eq-readout="${idx}">${formatDb(gains[idx])}</span>
              <div class="ss-eq-slider-slot">
                <input type="range" class="ss-eq-slider" data-eq-band="${idx}" min="-12" max="12" step="0.5" value="${gains[idx]}" aria-label="${EQ_BAND_LABELS[idx]} Hz">
              </div>
              <span class="ss-eq-hz">${EQ_BAND_LABELS[idx]}</span>
            </div>`).join('')}
        </div>
      </div>

      <!-- Loudness & Crossfade -->
      <div class="ss-fx-card">
        <span class="ss-eyebrow">${escapeHtml(t('fx_loudness_title'))}</span>

        <div class="ss-toggle-row" style="background:var(--bg-app);">
          <div class="ss-toggle-label">
            <span class="ss-toggle-title">${escapeHtml(t('fx_normalization'))}</span>
            <span class="ss-toggle-desc">${escapeHtml(t('fx_normalization_desc'))}</span>
          </div>
          <button type="button" class="ss-switch ${p.normalization ? 'is-on' : ''}" data-action="toggle-norm" role="switch" aria-checked="${p.normalization}"></button>
        </div>

        <div class="ss-fx-slider-row">
          <div class="ss-fx-slider-head">
            <span>${escapeHtml(t('fx_crossfade'))}</span>
            <span class="ss-time-code" id="ssCrossfadeVal" style="text-align:right;">${p.crossfadeSec > 0 ? `${p.crossfadeSec}s` : t('fx_crossfade_off')}</span>
          </div>
          <input type="range" class="ss-fx-range" id="ssCrossfadeSlider" min="0" max="12" step="1" value="${p.crossfadeSec || 0}" aria-label="${escapeHtml(t('fx_crossfade'))}">
        </div>
      </div>

      <!-- Playback Speed -->
      <div class="ss-fx-card">
        <div class="ss-drawer-section-head">
          <span class="ss-eyebrow">${escapeHtml(t('fx_speed'))}</span>
          <span class="ss-time-code" style="text-align:right;">${(p.speed || 1).toFixed(2).replace(/\.?0+$/, '')}x</span>
        </div>
        <div class="ss-segmented-pills">
          ${SPEED_OPTIONS.map((sp) => `
            <button type="button" class="ss-seg-pill ${Math.abs((p.speed || 1) - sp) < 0.01 ? 'is-active' : ''}" data-speed="${sp}">${sp}x</button>`).join('')}
        </div>
        <div class="ss-toggle-row" style="background:var(--bg-app);padding:7px 10px;">
          <span class="ss-toggle-title">${escapeHtml(t('fx_preserve_pitch'))}</span>
          <button type="button" class="ss-switch ${p.preservePitch ? 'is-on' : ''}" data-action="toggle-pitch" role="switch" aria-checked="${p.preservePitch}"></button>
        </div>
      </div>

      <!-- A-B Loop -->
      <div class="ss-fx-card">
        <div class="ss-drawer-section-head">
          <span class="ss-eyebrow">${escapeHtml(t('fx_ab_loop'))}</span>
          <span class="ss-eyebrow" style="color:${p.abLoop?.active ? 'var(--accent)' : 'var(--ink-muted)'};">${p.abLoop?.active ? 'ACTIVE' : ''}</span>
        </div>
        <div class="ss-ab-grid">
          <button type="button" class="ss-ab-btn ${p.abLoop?.a != null ? 'is-set' : ''}" data-action="ab-a">
            ${escapeHtml(t('fx_ab_set_a'))}${p.abLoop?.a != null ? ` (${formatTime(p.abLoop.a)})` : ''}
          </button>
          <button type="button" class="ss-ab-btn ${p.abLoop?.b != null ? 'is-set' : ''}" data-action="ab-b">
            ${escapeHtml(t('fx_ab_set_b'))}${p.abLoop?.b != null ? ` (${formatTime(p.abLoop.b)})` : ''}
          </button>
          <button type="button" class="ss-ab-btn" data-action="ab-clear" title="${escapeHtml(t('fx_ab_clear'))}">${ICONS.x}</button>
        </div>
      </div>

      <!-- Sleep Timer -->
      <div class="ss-fx-card">
        <div class="ss-drawer-section-head">
          <span class="ss-eyebrow">${escapeHtml(t('fx_sleep_timer'))}</span>
          <span class="ss-time-code" id="ssSleepCountdown" style="text-align:right;color:var(--accent);">${escapeHtml(sleepCountdown)}</span>
        </div>
        <div class="ss-segmented-pills">
          ${SLEEP_OPTIONS.map((opt) => `
            <button type="button" class="ss-seg-pill ${p.sleepTimer?.mode === opt.id ? 'is-active' : ''}" data-sleep-mode="${opt.id}">
              ${escapeHtml(t(opt.labelKey))}
            </button>`).join('')}
        </div>
      </div>

      <!-- Visualizer Style -->
      <div class="ss-fx-card">
        <span class="ss-eyebrow">${escapeHtml(t('fx_visualizer'))}</span>
        <div class="ss-segmented-pills">
          ${VIZ_OPTIONS.map((v) => `
            <button type="button" class="ss-seg-pill ${ui.visualizerMode === v.id ? 'is-active' : ''}" data-viz-mode="${v.id}">
              ${escapeHtml(t(v.labelKey))}
            </button>`).join('')}
        </div>
      </div>
    `;
  }

  // ==================== DELEGATED EVENTS ====================

  bodyEl.addEventListener('wheel', () => {
    if (store.getState().ui.drawerTab === 'lyrics') {
      lyricsManualScrollUntil = Date.now() + 5000;
    }
  }, { passive: true });

  bodyEl.addEventListener('click', async (e) => {
    const target = e.target;

    // Queue sub-tabs
    const subBtn = target.closest('[data-queue-subtab]');
    if (subBtn) {
      queueSubTab = subBtn.dataset.queueSubtab;
      lastStructuralSig = '';
      renderDrawer(store.getState());
      return;
    }

    // Lyrics size
    const sizeBtn = target.closest('[data-lyrics-size]');
    if (sizeBtn) {
      lyricsSize = sizeBtn.dataset.lyricsSize;
      const list = bodyEl.querySelector('#ssDrawerLyricsList');
      if (list) list.dataset.size = lyricsSize;
      bodyEl.querySelectorAll('[data-lyrics-size]').forEach((b) => {
        b.classList.toggle('is-active', b.dataset.lyricsSize === lyricsSize);
      });
      return;
    }

    // Synced lyric seek
    const lyricBtn = target.closest('[data-lyric-time]');
    if (lyricBtn) {
      const sec = parseFloat(lyricBtn.dataset.lyricTime);
      if (Number.isFinite(sec)) audioEngine.seek(sec);
      return;
    }

    // Inspector navigation chips
    const artistChip = target.closest('[data-nav-artist]');
    if (artistChip) {
      navigate('artist', { name: artistChip.dataset.navArtist });
      return;
    }
    const albumChip = target.closest('[data-nav-album]');
    if (albumChip) {
      navigate('album', { name: albumChip.dataset.navAlbum, artist: albumChip.dataset.navAlbumArtist || '' });
      return;
    }
    const filterChip = target.closest('[data-filter-key]');
    if (filterChip) {
      const key = filterChip.dataset.filterKey;
      const val = filterChip.dataset.filterVal;
      store.setState({
        listenFilters: {
          search: '',
          genre: '',
          parentGenre: '',
          subGenre: '',
          mood: '',
          tempo: '',
          decade: '',
          likedOnly: false,
          libraryTab: 'tracks',
          [key]: val,
        },
      });
      navigate('library', { tab: 'tracks' });
      return;
    }

    // EQ preset
    const presetBtn = target.closest('[data-eq-preset]');
    if (presetBtn) {
      audioEngine.applyEqPreset(presetBtn.dataset.eqPreset);
      return;
    }

    // Speed pill
    const speedBtn = target.closest('[data-speed]');
    if (speedBtn) {
      audioEngine.setSpeed(parseFloat(speedBtn.dataset.speed));
      return;
    }

    // Sleep timer pill
    const sleepBtn = target.closest('[data-sleep-mode]');
    if (sleepBtn) {
      audioEngine.setSleepTimer(sleepBtn.dataset.sleepMode);
      return;
    }

    // Visualizer mode pill
    const vizBtn = target.closest('[data-viz-mode]');
    if (vizBtn) {
      const mode = vizBtn.dataset.vizMode;
      writePref('visualizer_mode', mode);
      store.setState({ ui: { visualizerMode: mode } });
      audioEngine._schedulePersist(false);
      return;
    }

    // Lyrics candidate selection
    const candBtn = target.closest('[data-cand-provider]');
    if (candBtn) {
      await fetchOnlineLyricsForDrawer(candBtn.dataset.candProvider, candBtn.dataset.candId || '');
      return;
    }

    // Lyrics offset nudge controls
    const offsetBtn = target.closest('[data-lyrics-offset]');
    if (offsetBtn) {
      applyOffsetDeltaForDrawer(parseInt(offsetBtn.dataset.lyricsOffset, 10), false);
      return;
    }
    const offsetReset = target.closest('[data-lyrics-offset-reset]');
    if (offsetReset) {
      applyOffsetDeltaForDrawer(0, true);
      return;
    }

    // Actions
    const actEl = target.closest('[data-action]');
    if (actEl) {
      const action = actEl.dataset.action;
      if (action === 'start-radio') {
        audioEngine.startRadio(Number(actEl.dataset.trackId));
      } else if (action === 'clear-queue') {
        audioEngine.clearQueue();
      } else if (action === 'toggle-autoplay') {
        audioEngine.setAutoplayRadio(!store.getState().player.autoplayRadio);
      } else if (action === 'remove-queue') {
        e.stopPropagation();
        audioEngine.removeFromQueue(parseInt(actEl.dataset.queueIdx, 10));
      } else if (action === 'move-next') {
        e.stopPropagation();
        const from = parseInt(actEl.dataset.queueIdx, 10);
        const targetIdx = store.getState().player.queueIndex + 1;
        if (from > targetIdx) audioEngine.reorderQueue(from, targetIdx);
      } else if (action === 'play-history') {
        audioEngine.playTrack(Number(actEl.dataset.trackId));
      } else if (action === 'edit-lyrics') {
        editingLyrics = true;
        renderLyricsTab(store.getState());
      } else if (action === 'cancel-lyrics-edit') {
        editingLyrics = false;
        renderLyricsTab(store.getState());
      } else if (action === 'toggle-lyrics-candidates') {
        if (lyricsShowCandidates) {
          lyricsShowCandidates = false;
          renderLyricsTab(store.getState());
        } else {
          await searchCandidatesForDrawer();
        }
      } else if (action === 'quick-fetch-online') {
        await fetchOnlineLyricsForDrawer(actEl.dataset.provider || 'lrclib');
      } else if (action === 'save-online-lyrics') {
        const trackId = store.getState().player.currentTrackId;
        const payload = buildSaveLyricsPayload(lyricsData);
        if (trackId == null || !payload) return;
        try {
          const res = await api.saveLyrics(trackId, payload);
          const saved = snapshotBaseLyrics(res?.lyrics || { ...lyricsData, _isOnlinePreview: false });
          lyricsCache.set(trackId, saved);
          lyricsData = saved;
          store.emit('lyrics:updated', { trackId, lyrics: saved });
          showToast(t('lyrics_online_saved'), 'ok');
        } catch {
          showToast('Failed to save lyrics', 'error');
        }
      } else if (action === 'save-lyrics') {
        const ta = bodyEl.querySelector('#ssLyricsTextarea');
        const trackId = store.getState().player.currentTrackId;
        if (!ta || trackId == null) return;
        const raw = ta.value;
        const isLrc = /\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]/.test(raw);
        try {
          const res = await api.saveLyrics(trackId, isLrc ? { lrc: raw, offset_ms: 0 } : { plain: raw, offset_ms: 0 });
          const saved = snapshotBaseLyrics(res?.lyrics || { has_lyrics: Boolean(raw.trim()), synced: false, lines: [], plain: raw, offset_ms: 0 });
          lyricsCache.set(trackId, saved);
          lyricsData = saved;
          lyricsProvider = 'local';
          editingLyrics = false;
          store.emit('lyrics:updated', { trackId, lyrics: saved });
          showToast(t('lyrics_saved_toast'), 'ok');
        } catch {
          showToast('Failed to save lyrics', 'error');
        }
      } else if (action === 'goto-inspector') {
        setDrawer('inspector');
      } else if (action === 'inspect-now-playing') {
        inspectedTrackId = null;
        store.setState({ ui: { inspectedTrackId: null } });
        lastStructuralSig = '';
        renderDrawer(store.getState());
      } else if (action === 'edit-in-studio') {
        const trackId = Number(actEl.dataset.trackId);
        setMode('studio');
        setTimeout(() => store.emit('modal:open', { type: 'edit-track', payload: { trackId } }), 50);
      } else if (action === 'toggle-eq') {
        audioEngine.setEqEnabled(!store.getState().player.eqEnabled);
      } else if (action === 'eq-reset') {
        audioEngine.applyEqPreset('flat');
      } else if (action === 'toggle-norm') {
        audioEngine.setNormalization(!store.getState().player.normalization);
      } else if (action === 'toggle-pitch') {
        const p = store.getState().player;
        audioEngine.setSpeed(p.speed, !p.preservePitch);
      } else if (action === 'ab-a') {
        audioEngine.setAbPoint('a');
      } else if (action === 'ab-b') {
        audioEngine.setAbPoint('b');
      } else if (action === 'ab-clear') {
        audioEngine.clearAbLoop();
      }
      return;
    }

    // Clicking a Queue Up Next row plays it immediately
    const qRow = target.closest('.ss-queue-row[data-queue-idx]');
    if (qRow) {
      const idx = parseInt(qRow.dataset.queueIdx, 10);
      const p = store.getState().player;
      if (Number.isFinite(idx) && p.queueIds[idx] != null) {
        audioEngine.playTrack(p.queueIds[idx], { queueIds: p.queueIds, startIndex: idx });
      }
    }
  });

  // Lyrics provider dropdown change
  bodyEl.addEventListener('change', (e) => {
    if (e.target.id === 'ssDrawerLyricsProvider') {
      fetchOnlineLyricsForDrawer(e.target.value || 'local');
    }
  });

  // Live EQ band & Crossfade slider input (zero full-drawer re-render while dragging!)
  bodyEl.addEventListener('input', (e) => {
    const eqSlider = e.target.closest('[data-eq-band]');
    if (eqSlider) {
      const idx = parseInt(eqSlider.dataset.eqBand, 10);
      const db = parseFloat(eqSlider.value);
      audioEngine.setEqBand(idx, db);
      const readout = bodyEl.querySelector(`[data-eq-readout="${idx}"]`);
      if (readout) readout.textContent = formatDb(db);
      const curveBox = bodyEl.querySelector('#ssEqCurveBox');
      if (curveBox) curveBox.innerHTML = buildEqCurveSvg(store.getState().player.eqGains, true);
      const bandsEl = bodyEl.querySelector('#ssEqBands');
      if (bandsEl) bandsEl.classList.remove('is-bypassed');
      return;
    }

    if (e.target.id === 'ssCrossfadeSlider') {
      const sec = parseInt(e.target.value, 10);
      audioEngine.setCrossfade(sec);
      const valEl = bodyEl.querySelector('#ssCrossfadeVal');
      if (valEl) valEl.textContent = sec > 0 ? `${sec}s` : t('fx_crossfade_off');
    }
  });

  // Double-click any EQ fader to zero that band
  bodyEl.addEventListener('dblclick', (e) => {
    const eqSlider = e.target.closest('[data-eq-band]');
    if (!eqSlider) return;
    const idx = parseInt(eqSlider.dataset.eqBand, 10);
    eqSlider.value = '0';
    audioEngine.setEqBand(idx, 0);
    const readout = bodyEl.querySelector(`[data-eq-readout="${idx}"]`);
    if (readout) readout.textContent = '0';
    const curveBox = bodyEl.querySelector('#ssEqCurveBox');
    if (curveBox) curveBox.innerHTML = buildEqCurveSvg(store.getState().player.eqGains, store.getState().player.eqEnabled);
  });

  // HTML5 Drag & Drop Queue Reordering
  bodyEl.addEventListener('dragstart', (e) => {
    const row = e.target.closest('.ss-queue-row[data-queue-idx]');
    if (!row) return;
    dragFromQueueIdx = parseInt(row.dataset.queueIdx, 10);
    row.classList.add('is-dragging');
    try {
      e.dataTransfer.effectAllowed = 'move';
      e.dataTransfer.setData('text/plain', String(dragFromQueueIdx));
    } catch {}
  });

  bodyEl.addEventListener('dragover', (e) => {
    if (dragFromQueueIdx == null) return;
    const row = e.target.closest('.ss-queue-row[data-queue-idx]');
    if (!row) return;
    e.preventDefault();
    bodyEl.querySelectorAll('.ss-queue-row.is-drag-over').forEach((r) => r.classList.remove('is-drag-over'));
    row.classList.add('is-drag-over');
  });

  bodyEl.addEventListener('drop', (e) => {
    if (dragFromQueueIdx == null) return;
    const row = e.target.closest('.ss-queue-row[data-queue-idx]');
    bodyEl.querySelectorAll('.ss-queue-row.is-drag-over, .ss-queue-row.is-dragging')
      .forEach((r) => r.classList.remove('is-drag-over', 'is-dragging'));
    if (!row) { dragFromQueueIdx = null; return; }
    e.preventDefault();
    const toIdx = parseInt(row.dataset.queueIdx, 10);
    const fromIdx = dragFromQueueIdx;
    dragFromQueueIdx = null;
    if (Number.isFinite(fromIdx) && Number.isFinite(toIdx) && fromIdx !== toIdx) {
      audioEngine.reorderQueue(fromIdx, toIdx);
    }
  });

  bodyEl.addEventListener('dragend', () => {
    dragFromQueueIdx = null;
    bodyEl.querySelectorAll('.ss-queue-row.is-drag-over, .ss-queue-row.is-dragging')
      .forEach((r) => r.classList.remove('is-drag-over', 'is-dragging'));
  });

  // ==================== SMART RENDER ROUTER ====================

  function computeSig(state) {
    const tab = state.ui.drawerTab;
    const p = state.player;
    if (tab === 'closed') return 'closed';
    if (tab === 'queue') {
      return `queue|${state.ui.lang}|${queueSubTab}|${p.currentTrackId}|${p.queueIndex}|${p.queueIds.join(',')}|${p.historyIds.length}|${p.autoplayRadio}`;
    }
    if (tab === 'lyrics') {
      return `lyrics|${state.ui.lang}|${p.currentTrackId}|${editingLyrics}`;
    }
    if (tab === 'inspector') {
      const targetId = getInspectedTrackId(state);
      const tr = getTrack(targetId);
      return `inspector|${state.ui.lang}|${targetId}|${p.currentTrackId}|${tr?.play_count || 0}|${tr?.updated_at || ''}`;
    }
    if (tab === 'fx') {
      // Avoid rebuilding FX sliders while user actively drags an <input type="range"> inside bodyEl
      const activeEl = document.activeElement;
      if (activeEl && bodyEl.contains(activeEl) && activeEl.type === 'range') {
        return lastStructuralSig;
      }
      return `fx|${state.ui.lang}|${p.eqEnabled}|${p.eqPreset}|${p.eqGains.join(',')}|${p.normalization}|${p.crossfadeSec}|${p.speed}|${p.preservePitch}|${p.abLoop?.a}|${p.abLoop?.b}|${p.abLoop?.active}|${p.sleepTimer?.mode}|${state.ui.visualizerMode}`;
    }
    return tab;
  }

  function renderDrawer(state) {
    const tab = state.ui.drawerTab;

    // Clear explicit non-playing inspection when playback advances to a new track
    if (state.player.currentTrackId !== lastPlayingTrackId) {
      lastPlayingTrackId = state.player.currentTrackId;
      if (inspectedTrackId != null || state.ui?.inspectedTrackId != null) {
        inspectedTrackId = null;
        if (state.ui?.inspectedTrackId != null) {
          store.setState({ ui: { inspectedTrackId: null } });
          return;
        }
      }
    }

    // Update header tab labels & active highlights
    tabsEl.querySelectorAll('[data-tab]').forEach((btn) => {
      const k = btn.dataset.tab;
      btn.classList.toggle('is-active', k === tab);
      btn.textContent = t(`drawer_${k}`);
    });

    if (tab === 'closed') {
      lastDrawerTab = 'closed';
      return;
    }

    // Fast path for lyrics time highlight without DOM rebuild
    if (tab === 'lyrics' && lastDrawerTab === 'lyrics') {
      syncDrawerLyricHighlight(state.player.currentTime);
    }

    const sig = computeSig(state);
    if (sig === lastStructuralSig) return;
    lastStructuralSig = sig;
    lastDrawerTab = tab;

    if (tab === 'queue') renderQueueTab(state);
    else if (tab === 'lyrics') renderLyricsTab(state);
    else if (tab === 'inspector') renderInspectorTab(state);
    else if (tab === 'fx') renderFxTab(state);
  }

  store.subscribe(renderDrawer);

  store.on('inspector:select', ({ trackId } = {}) => {
    if (trackId == null) return;
    inspectedTrackId = Number(trackId);
    lastStructuralSig = '';
    if (store.getState().ui.drawerTab === 'inspector') {
      renderDrawer(store.getState());
    }
  });

  store.on('ambient:updated', ({ trackId }) => {
    const st = store.getState();
    if (st.ui.drawerTab === 'inspector' && getInspectedTrackId(st) === trackId) {
      lastStructuralSig = '';
      renderDrawer(st);
    }
  });

  store.on('track:played', ({ trackId }) => {
    const st = store.getState();
    if (st.ui.drawerTab === 'inspector' && getInspectedTrackId(st) === trackId) {
      lastStructuralSig = '';
      renderDrawer(st);
    }
  });

  store.on('sleepTimer:tick', ({ remainingSec }) => {
    if (store.getState().ui.drawerTab === 'fx') {
      const el = bodyEl.querySelector('#ssSleepCountdown');
      if (el) el.textContent = formatTime(remainingSec);
    }
  });

  // Fix stale cache bug: subscribe to lyrics:updated so Zen Stage / Right Drawer stay in sync
  store.on('lyrics:updated', ({ trackId, lyrics }) => {
    if (trackId != null && lyrics) {
      const snap = snapshotBaseLyrics(lyrics);
      lyricsCache.set(trackId, snap);
      if (trackId === lyricsTrackId) {
        lyricsData = snap;
        lyricsProvider = snap._isOnlinePreview ? (snap.source_provider || 'lrclib') : 'local';
        lastActiveLyricIdx = -1;
        if (store.getState().ui.drawerTab === 'lyrics' && !editingLyrics) {
          renderLyricsTab(store.getState());
        }
      }
    }
  });

  store.on('lyrics:defaultProviderChanged', ({ provider }) => {
    lyricsCache.clear();
    lyricsData = null;
    lyricsProvider = provider || getDefaultLyricsProvider(store.getState());
    const st = store.getState();
    const curId = st.player.currentTrackId;
    if (st.ui.drawerTab === 'lyrics' && curId != null && !editingLyrics) {
      fetchLyricsForDrawer(curId, true, lyricsProvider);
      renderLyricsTab(st);
    } else {
      lyricsTrackId = null;
    }
  });

  renderDrawer(store.getState());
}

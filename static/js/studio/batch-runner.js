// SoundScope v3 "Obsidian Reference" — Studio Batch AI & ID3 Write Runner
// Handles single/batch Gemini AI tagging (15 RPM pacing, 429 retry countdown,
// daily quota halt, abort, Stop & Save Analyzed, minimizable topbar pill in
// #ssTopbarBatchSlot with fixed fallback, stopwatch/ETA, Web Audio completion
// chime) and single/batch ID3 file writes via api.js.

import { store, getTrack } from '../state.js';
import { api } from '../api.js';
import { t, getLanguage } from '../i18n.js';
import { escapeHtml, formatStopwatch, ICONS } from '../utils.js';
import { showToast } from '../ui/toast.js';

const PACING_DELAY_MS = 4100;
const MAX_RETRIES = 4;

const SPINNER_SVG = `<svg class="ss-icon ss-st-spin" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 12a9 9 0 1 1-6.219-8.56"/></svg>`;

let modalRoot = null;
let backdropEl = null;
let pillEl = null;
let chimeCtx = null;

const job = {
  running: false,
  minimized: false,
  cancelled: false,
  mode: 'idle', // 'single' | 'audio' | 'batch' | 'save' | 'idle'
  abortController: null,
  stopwatchId: null,
  startedAt: 0,
  total: 0,
  done: 0,
  failed: 0,
  analyzedIds: [],
  onFinish: null,
};

function tr(key, en, id, params = {}) {
  const translated = t(key, params);
  if (translated && translated !== key) return translated;
  let str = getLanguage() === 'id' ? id : en;
  for (const [k, v] of Object.entries(params)) {
    str = str.replace(new RegExp(`\\{${k}\\}`, 'g'), String(v));
  }
  return str;
}

function formatReadableRuntime(seconds) {
  const lang = getLanguage();
  const sec = Math.max(0, Math.round(seconds));
  if (sec < 60) return lang === 'id' ? `${sec} detik` : `${sec}s`;
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  if (s === 0) return lang === 'id' ? `${m} menit` : `${m}m`;
  return lang === 'id'
    ? `${m}m ${s < 10 ? '0' : ''}${s}d`
    : `${m}m ${s < 10 ? '0' : ''}${s}s`;
}

function formatEta(seconds) {
  if (seconds <= 0) return '0s';
  if (seconds < 60) return `~${Math.round(seconds)}s`;
  const m = Math.floor(seconds / 60);
  const s = Math.round(seconds % 60);
  return `~${m}m ${s < 10 ? '0' : ''}${s}s`;
}

function sleep(ms) {
  return new Promise((resolve) => {
    const id = setTimeout(resolve, ms);
    if (job.abortController) {
      const onAbort = () => {
        clearTimeout(id);
        resolve();
      };
      job.abortController.signal.addEventListener('abort', onAbort, { once: true });
    }
  });
}

function playCompletionChime() {
  try {
    const AudioCtor = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtor) return;
    if (!chimeCtx) chimeCtx = new AudioCtor();
    if (chimeCtx.state === 'suspended') {
      chimeCtx.resume().catch(() => {});
    }
    const now = chimeCtx.currentTime;
    const tone = (freq, start, dur, type, vol) => {
      const osc = chimeCtx.createOscillator();
      const gain = chimeCtx.createGain();
      osc.type = type;
      osc.frequency.setValueAtTime(freq, start);
      osc.frequency.exponentialRampToValueAtTime(freq * 1.04, start + dur);
      gain.gain.setValueAtTime(0.0001, start);
      gain.gain.exponentialRampToValueAtTime(vol, start + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.0001, start + dur);
      osc.connect(gain);
      gain.connect(chimeCtx.destination);
      osc.start(start);
      osc.stop(start + dur);
    };
    tone(523.25, now, 0.15, 'triangle', 0.04);
    tone(659.25, now + 0.08, 0.17, 'sine', 0.032);
    tone(783.99, now + 0.16, 0.22, 'sine', 0.028);
  } catch {
    // Ignore audio context autoplay restrictions
  }
}

function mountPillInBestSlot() {
  if (!pillEl) {
    pillEl = document.createElement('button');
    pillEl.type = 'button';
    pillEl.className = 'ss-batch-pill';
    pillEl.hidden = true;
    pillEl.title = tr('batch_pill_tip', 'Click to open batch progress', 'Klik untuk membuka progres batch');
    pillEl.innerHTML = `${SPINNER_SVG}<span class="ss-batch-pill-text">0 / 0</span>`;
    pillEl.addEventListener('click', () => restoreModal());
  }

  const slot = document.getElementById('ssTopbarBatchSlot');
  if (slot) {
    pillEl.classList.remove('ss-batch-pill--floating');
    if (pillEl.parentElement !== slot) {
      slot.appendChild(pillEl);
    }
  } else {
    pillEl.classList.add('ss-batch-pill--floating');
    if (pillEl.parentElement !== document.body) {
      document.body.appendChild(pillEl);
    }
  }
  return pillEl;
}

function updatePill(text, visible) {
  const pill = mountPillInBestSlot();
  const label = pill.querySelector('.ss-batch-pill-text');
  if (label && text !== undefined) label.textContent = text;
  pill.hidden = !visible;
}

function ensureModal() {
  if (backdropEl) return backdropEl;

  backdropEl = document.createElement('div');
  backdropEl.className = 'ss-st-modal-backdrop';
  backdropEl.dataset.modalId = 'batch-progress';
  backdropEl.dataset.modalPersistent = 'true';
  backdropEl.dataset.studioModal = 'batch-progress';
  backdropEl.innerHTML = `
    <div class="ss-st-modal ss-st-modal--narrow" role="dialog" aria-modal="true" aria-labelledby="ssBatchTitle">
      <div class="ss-st-modal-head">
        <div class="ss-st-modal-title-wrap">
          <h2 class="ss-st-modal-title" id="ssBatchTitle"></h2>
        </div>
        <div class="ss-st-modal-head-actions">
          <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" data-batch-action="minimize" title="${escapeHtml(tr('batch_minimize', 'Minimize', 'Sembunyikan'))}">
            ${ICONS.minimize}
          </button>
        </div>
      </div>
      <div class="ss-st-modal-body">
        <div class="ss-st-prog-center">
          <div class="ss-st-prog-icon" data-role="icon">${SPINNER_SVG}</div>
          <div class="ss-st-modal-sub" data-role="desc" style="white-space:normal; max-width:390px;"></div>
          <div class="ss-st-prog-bar">
            <div class="ss-st-prog-fill" data-role="fill"></div>
          </div>
          <div class="ss-st-prog-grid">
            <div>
              <div class="ss-st-prog-stat-label" data-role="lbl-done">${escapeHtml(tr('batch_stat_done', 'Done', 'Selesai'))}</div>
              <div class="ss-st-prog-stat-val" data-role="count">0 / 0</div>
            </div>
            <div>
              <div class="ss-st-prog-stat-label" data-role="lbl-rem">${escapeHtml(tr('batch_stat_left', 'Left', 'Sisa'))}</div>
              <div class="ss-st-prog-stat-val" data-role="remaining">0</div>
            </div>
            <div>
              <div class="ss-st-prog-stat-label" data-role="lbl-elapsed">${escapeHtml(tr('batch_stat_elapsed', 'Elapsed', 'Berjalan'))}</div>
              <div class="ss-st-prog-stat-val" data-role="elapsed">00:00</div>
            </div>
            <div>
              <div class="ss-st-prog-stat-label" data-role="lbl-eta">${escapeHtml(tr('batch_stat_eta', 'ETA', 'Est. Sisa'))}</div>
              <div class="ss-st-prog-stat-val" data-role="eta">~0s</div>
            </div>
          </div>
          <div class="ss-st-prog-status">
            <span class="ss-studio-dot is-online" data-role="status-dot"></span>
            <span data-role="status-text"></span>
          </div>
        </div>
      </div>
      <div class="ss-st-modal-foot ss-st-modal-foot--center">
        <button type="button" class="ss-st-btn ss-st-btn--danger" data-batch-action="cancel">
          ${ICONS.x}
          <span data-role="cancel-label">${escapeHtml(tr('batch_cancel', 'Cancel', 'Batal'))}</span>
        </button>
        <button type="button" class="ss-st-btn ss-st-btn--accent" data-batch-action="save-analyzed" hidden>
          ${ICONS.save}
          <span data-role="save-analyzed-label"></span>
        </button>
        <button type="button" class="ss-st-btn" data-batch-action="close" hidden>
          <span data-role="close-label">${escapeHtml(tr('common_close', 'Close', 'Tutup'))}</span>
        </button>
      </div>
    </div>
  `;

  backdropEl.addEventListener('click', (e) => {
    if (e.target === backdropEl) {
      if (job.running) minimizeModal();
      else closeModal();
      return;
    }
    const btn = e.target.closest('[data-batch-action]');
    if (!btn) return;
    const action = btn.dataset.batchAction;
    if (action === 'minimize') {
      minimizeModal();
    } else if (action === 'close') {
      closeModal();
    } else if (action === 'cancel') {
      cancelActiveJob();
    } else if (action === 'save-analyzed') {
      const idsToSave = [...job.analyzedIds];
      if (job.running) {
        job.cancelled = true;
        if (job.abortController) job.abortController.abort();
      }
      runBatchApplyTags(idsToSave, job.onFinish);
    }
  });

  return backdropEl;
}

function q(role) {
  return backdropEl ? backdropEl.querySelector(`[data-role="${role}"]`) : null;
}

function qAction(action) {
  return backdropEl ? backdropEl.querySelector(`[data-batch-action="${action}"]`) : null;
}

function setModalUI({
  title,
  desc,
  pct,
  stateTone, // 'active' | 'done' | 'warn'
  countText,
  remainingText,
  elapsedLabel,
  elapsedText,
  etaText,
  statusText,
  showCancel,
  showClose,
  showMinimize,
  saveAnalyzedCount,
  saveAnalyzedLabel,
}) {
  ensureModal();
  const titleEl = backdropEl.querySelector('#ssBatchTitle');
  if (title !== undefined && titleEl) titleEl.textContent = title;
  const descEl = q('desc');
  if (desc !== undefined && descEl) descEl.textContent = desc;

  const fillEl = q('fill');
  if (pct !== undefined && fillEl) {
    fillEl.style.width = `${Math.max(0, Math.min(100, pct))}%`;
  }
  const iconEl = q('icon');
  const dotEl = q('status-dot');
  if (stateTone && iconEl && fillEl) {
    iconEl.classList.remove('is-done', 'is-warn');
    fillEl.classList.remove('is-done', 'is-warn');
    if (dotEl) dotEl.classList.remove('is-online', 'is-warn', 'is-offline');
    if (stateTone === 'done') {
      iconEl.classList.add('is-done');
      iconEl.innerHTML = ICONS.checkCircle;
      fillEl.classList.add('is-done');
      if (dotEl) dotEl.classList.add('is-online');
    } else if (stateTone === 'warn') {
      iconEl.classList.add('is-warn');
      iconEl.innerHTML = ICONS.alertCircle;
      fillEl.classList.add('is-warn');
      if (dotEl) dotEl.classList.add('is-warn');
    } else {
      iconEl.innerHTML = SPINNER_SVG;
      if (dotEl) dotEl.classList.add('is-online');
    }
  }

  if (countText !== undefined && q('count')) q('count').textContent = countText;
  if (remainingText !== undefined && q('remaining')) q('remaining').textContent = remainingText;
  if (elapsedLabel !== undefined && q('lbl-elapsed')) q('lbl-elapsed').textContent = elapsedLabel;
  if (elapsedText !== undefined && q('elapsed')) q('elapsed').textContent = elapsedText;
  if (etaText !== undefined && q('eta')) q('eta').textContent = etaText;
  if (statusText !== undefined && q('status-text')) q('status-text').textContent = statusText;

  const cancelBtn = qAction('cancel');
  const closeBtn = qAction('close');
  const minBtn = qAction('minimize');
  const saveBtn = qAction('save-analyzed');

  if (showCancel !== undefined && cancelBtn) cancelBtn.hidden = !showCancel;
  if (showClose !== undefined && closeBtn) closeBtn.hidden = !showClose;
  if (showMinimize !== undefined && minBtn) minBtn.hidden = !showMinimize;

  if (saveBtn && (saveAnalyzedCount !== undefined || saveAnalyzedLabel !== undefined)) {
    const count = saveAnalyzedCount ?? job.analyzedIds.length;
    saveBtn.hidden = count <= 0;
    saveBtn.disabled = false;
    const labelSpan = saveBtn.querySelector('[data-role="save-analyzed-label"]');
    if (labelSpan) {
      labelSpan.textContent =
        saveAnalyzedLabel ||
        tr('batch_stop_save', `Stop & Save (${count})`, `Hentikan & Simpan (${count})`, { n: count });
    }
  }
}

function startStopwatch() {
  stopStopwatch();
  job.startedAt = Date.now();
  setModalUI({
    elapsedLabel: tr('batch_stat_elapsed', 'Elapsed', 'Berjalan'),
    elapsedText: '00:00',
  });
  job.stopwatchId = setInterval(() => {
    const elapsedSec = (Date.now() - job.startedAt) / 1000;
    const el = q('elapsed');
    if (el) el.textContent = formatStopwatch(elapsedSec);
  }, 1000);
}

function stopStopwatch() {
  if (job.stopwatchId) {
    clearInterval(job.stopwatchId);
    job.stopwatchId = null;
  }
}

function openModal() {
  ensureModal();
  const host = modalRoot || document.getElementById('ssModalRoot') || document.body;
  job.minimized = false;
  backdropEl.hidden = false;
  if (backdropEl.parentElement !== host) {
    host.appendChild(backdropEl);
  }
  updatePill(undefined, false);
}

function minimizeModal() {
  if (!backdropEl) return;
  job.minimized = true;
  if (backdropEl.isConnected) backdropEl.remove();
  if (job.running) {
    updatePill(`${job.done} / ${job.total}`, true);
  }
}

function restoreModal() {
  if (!backdropEl) return;
  const host = modalRoot || document.getElementById('ssModalRoot') || document.body;
  job.minimized = false;
  backdropEl.hidden = false;
  if (backdropEl.parentElement !== host) {
    host.appendChild(backdropEl);
  }
  updatePill(undefined, false);
}

function closeModal() {
  if (!backdropEl) return;
  job.minimized = false;
  if (backdropEl.isConnected) backdropEl.remove();
  updatePill(undefined, false);
}

function cancelActiveJob() {
  job.cancelled = true;
  if (job.abortController) {
    job.abortController.abort();
  }
  if (job.mode === 'single' || job.mode === 'audio') {
    stopStopwatch();
    job.running = false;
    closeModal();
    showToast(tr('batch_cancelled', 'Analysis Cancelled', 'Analisis Dibatalkan'), 'info');
  }
}

function getTrackDisplayName(trackId) {
  const track = getTrack(trackId);
  if (!track) return `Track #${trackId}`;
  return `${track.artist || 'Unknown'} — ${track.title || track.file_name}`;
}

export function initBatchRunner(rootEl) {
  modalRoot = rootEl;

  // Keep minimized pill anchored properly when switching Listen <-> Studio
  store.subscribe((next, prev, changed) => {
    if (job.running && job.minimized && changed.includes('mode')) {
      requestAnimationFrame(() => updatePill(`${job.done} / ${job.total}`, true));
    }
  });

  // Sync Escape dismissal cleanly with centralized shortcuts.js router
  store.on('modal:close', (payload) => {
    if (!backdropEl || !backdropEl.isConnected) return;
    if (payload?.modalId && payload.modalId !== 'batch-progress') return;
    if (job.running) minimizeModal();
    else closeModal();
  });
}

export function isBatchRunning() {
  return job.running;
}

export function openBatchModalIfRunning() {
  if (job.running) restoreModal();
}

export async function analyzeSingleTrack(trackId, onDone) {
  if (job.running) {
    showToast(tr('studio_batch_busy', 'A batch job is already running', 'Proses batch sedang berjalan'), 'warn');
    restoreModal();
    return;
  }

  job.running = true;
  job.cancelled = false;
  job.mode = 'single';
  job.total = 1;
  job.done = 0;
  job.analyzedIds = [];
  job.onFinish = onDone || null;
  job.abortController = new AbortController();

  openModal();
  startStopwatch();
  setModalUI({
    title: tr('batch_analyzing', 'Analyzing with Gemini AI...', 'Menganalisis dengan Gemini AI...'),
    desc: getTrackDisplayName(trackId),
    pct: 42,
    stateTone: 'active',
    countText: '0 / 1',
    remainingText: '1',
    etaText: '~4s',
    statusText: tr('batch_pacing_status', 'Querying Google AI Studio...', 'Menghubungi Google AI Studio...'),
    showCancel: true,
    showClose: false,
    showMinimize: true,
    saveAnalyzedCount: 0,
  });

  try {
    const data = await api.analyzeTrack(trackId, { signal: job.abortController.signal });
    stopStopwatch();
    job.running = false;
    closeModal();
    playCompletionChime();
    const aiData = data?.ai_data || data?.track || {};
    showToast(
      tr(
        'studio_analyze_ok',
        `Tagged: ${aiData.parent_genre || '—'} / ${aiData.genre || '—'}`,
        `Berhasil ditag: ${aiData.parent_genre || '—'} / ${aiData.genre || '—'}`
      ),
      'success'
    );
    store.emit('library:refresh');
    if (onDone) onDone(data);
  } catch (err) {
    stopStopwatch();
    job.running = false;
    closeModal();
    if (err.name === 'AbortError' || job.cancelled) {
      showToast(tr('batch_cancelled', 'Analysis Cancelled', 'Analisis Dibatalkan'), 'info');
    } else {
      showToast(
        tr('studio_analyze_fail', `Analysis failed: ${err.message}`, `Analisa gagal: ${err.message}`),
        'error'
      );
    }
  } finally {
    job.abortController = null;
    updatePill(undefined, false);
  }
}

export async function analyzeTrackAudio(trackId, onDone) {
  if (job.running) {
    showToast(tr('studio_batch_busy', 'A batch job is already running', 'Proses batch sedang berjalan'), 'warn');
    restoreModal();
    return;
  }

  job.running = true;
  job.cancelled = false;
  job.mode = 'audio';
  job.total = 1;
  job.done = 0;
  job.analyzedIds = [];
  job.onFinish = onDone || null;
  job.abortController = new AbortController();

  openModal();
  startStopwatch();
  setModalUI({
    title: tr('studio_action_audio', 'AI Tag (15s Audio Clip)', 'Tag AI (Sampel Audio 15d)'),
    desc: getTrackDisplayName(trackId),
    pct: 50,
    stateTone: 'active',
    countText: '0 / 1',
    remainingText: '1',
    etaText: '~8s',
    statusText: tr('studio_sampling_audio', 'Sampling 15s audio snippet for Gemini...', 'Mengambil sampel audio 15 detik untuk Gemini...'),
    showCancel: true,
    showClose: false,
    showMinimize: true,
    saveAnalyzedCount: 0,
  });

  try {
    const data = await api.analyzeAudio(trackId, { signal: job.abortController.signal });
    stopStopwatch();
    job.running = false;
    closeModal();
    playCompletionChime();
    showToast(tr('studio_audio_ok', '15s audio clip analysis complete', 'Analisa klip audio 15 detik selesai'), 'success');
    store.emit('library:refresh');
    if (onDone) onDone(data);
  } catch (err) {
    stopStopwatch();
    job.running = false;
    closeModal();
    if (err.name === 'AbortError' || job.cancelled) {
      showToast(tr('batch_cancelled', 'Analysis Cancelled', 'Analisis Dibatalkan'), 'info');
    } else {
      showToast(
        tr('studio_audio_fail', `Audio analysis failed: ${err.message}`, `Analisa audio gagal: ${err.message}`),
        'error'
      );
    }
  } finally {
    job.abortController = null;
    updatePill(undefined, false);
  }
}

export async function runBatchAnalysis(trackIds, onDone) {
  const ids = Array.from(new Set(trackIds)).filter((x) => x != null);
  if (ids.length === 0) return;

  if (job.running) {
    showToast(tr('studio_batch_busy', 'A batch job is already running', 'Proses batch sedang berjalan'), 'warn');
    restoreModal();
    return;
  }

  job.running = true;
  job.cancelled = false;
  job.mode = 'batch';
  job.total = ids.length;
  job.done = 0;
  job.failed = 0;
  job.analyzedIds = [];
  job.onFinish = onDone || null;
  job.abortController = new AbortController();

  let dailyLimitHit = false;

  openModal();
  startStopwatch();
  setModalUI({
    title: tr('batch_analyzing', 'Analyzing with Gemini AI...', 'Menganalisis dengan Gemini AI...'),
    desc: tr('studio_batch_queue_desc', `Processing ${ids.length} tracks sequentially.`, `Memproses ${ids.length} lagu secara berurutan.`, { n: ids.length }),
    pct: 0,
    stateTone: 'active',
    countText: `0 / ${ids.length}`,
    remainingText: String(ids.length),
    etaText: formatEta(ids.length * 4.2),
    statusText: tr('studio_pacing_15rpm', '15 RPM pacing active (safe & steady)', 'Kecepatan 15 RPM aktif (aman & stabil)'),
    showCancel: true,
    showClose: false,
    showMinimize: true,
    saveAnalyzedCount: 0,
  });

  for (let i = 0; i < ids.length; i++) {
    if (job.cancelled) break;
    const tid = ids[i];
    const trackLabel = getTrackDisplayName(tid);
    const remaining = ids.length - job.done;
    const estSec = remaining * 4.2;

    setModalUI({
      title: tr('batch_analyzing', 'Analyzing with Gemini AI...', 'Menganalisis dengan Gemini AI...'),
      desc: `[${i + 1}/${ids.length}] ${trackLabel}`,
      countText: `${job.done} / ${ids.length}`,
      remainingText: String(remaining),
      etaText: formatEta(estSec),
      statusText: tr('studio_pacing_15rpm', '15 RPM pacing active (safe & steady)', 'Kecepatan 15 RPM aktif (aman & stabil)'),
    });
    if (job.minimized) updatePill(`${job.done} / ${ids.length}`, true);

    let success = false;
    let attempts = 0;

    while (!success && attempts < MAX_RETRIES && !job.cancelled) {
      attempts++;
      const reqStart = Date.now();
      try {
        await api.analyzeTrack(tid, { signal: job.abortController.signal });

        success = true;
        job.done++;
        job.analyzedIds.push(tid);
        const remNow = ids.length - job.done;
        setModalUI({
          pct: (job.done / ids.length) * 100,
          countText: `${job.done} / ${ids.length}`,
          remainingText: String(remNow),
          etaText: formatEta(remNow * 4.2),
          saveAnalyzedCount: job.done,
          saveAnalyzedLabel: tr('batch_stop_save', `Stop & Save (${job.done})`, `Hentikan & Simpan (${job.done})`, { n: job.done }),
        });
        if (job.minimized) updatePill(`${job.done} / ${ids.length}`, true);

        if (i < ids.length - 1 && !job.cancelled) {
          const elapsed = Date.now() - reqStart;
          const waitMs = Math.max(0, PACING_DELAY_MS - elapsed);
          if (waitMs > 200) {
            setModalUI({
              desc: `[${i + 1}/${ids.length}] ${trackLabel} — next in ${Math.ceil(waitMs / 1000)}s`,
            });
            await sleep(waitMs);
          }
        }
      } catch (err) {
        if (err.name === 'AbortError' || job.cancelled) break;

        if (err.isDailyLimit) {
          dailyLimitHit = true;
          job.cancelled = true;
          break;
        }

        const msgLower = String(err.message || '').toLowerCase();
        const isRateLimit =
          err.status === 429 ||
          msgLower.includes('rate limit') ||
          msgLower.includes('resourceexhausted');

        if (isRateLimit) {
          const retrySec = Number(err.retryAfter) || 15;
          setModalUI({
            title: tr('batch_ratelimit', `Rate Limit Cooldown (${retrySec}s)`, `Batas Kecepatan (${retrySec}d)`, { sec: retrySec }),
            stateTone: 'warn',
          });
          for (let sec = retrySec; sec > 0; sec--) {
            if (job.cancelled) break;
            setModalUI({
              desc: `[${i + 1}/${ids.length}] ${trackLabel} — retrying in ${sec}s (${attempts}/${MAX_RETRIES})`,
              etaText: formatEta(estSec + sec),
              statusText: tr('batch_ratelimit', `Rate Limit Cooldown (${sec}s)`, `Menunggu kuota (${sec}d)`, { sec }),
            });
            await sleep(1000);
          }
          if (!job.cancelled) setModalUI({ stateTone: 'active' });
          continue;
        }

        if (attempts >= MAX_RETRIES) {
          job.failed++;
        } else {
          await sleep(2500);
        }
      }
    }
  }

  stopStopwatch();
  const totalSec = (Date.now() - job.startedAt) / 1000;
  const runtimeStr = formatReadableRuntime(totalSec);
  job.running = false;
  job.abortController = null;
  updatePill(undefined, false);

  if (job.minimized) restoreModal();

  if (dailyLimitHit) {
    setModalUI({
      title: tr('batch_daily_quota', 'Gemini Daily Quota Reached', 'Batas Kuota Harian Gemini Tercapai'),
      desc: tr(
        'studio_daily_quota_desc',
        `Daily free-tier quota exhausted across active models. ${job.done} tracks analyzed and ready to write to disk.`,
        `Kuota harian Gemini habis. ${job.done} lagu berhasil dianalisis dan siap ditulis ke file.`,
        { n: job.done }
      ),
      stateTone: 'warn',
      remainingText: String(ids.length - job.done),
      elapsedLabel: tr('studio_runtime_lbl', 'Run Time', 'Durasi'),
      elapsedText: formatStopwatch(totalSec),
      etaText: '—',
      statusText: tr('batch_daily_quota', 'Gemini Daily Quota Reached', 'Batas Kuota Harian Gemini'),
      showCancel: false,
      showClose: true,
      showMinimize: false,
      saveAnalyzedCount: job.done,
      saveAnalyzedLabel: tr('batch_save_all', `Write All (${job.done}) to Disk`, `Tulis Semua (${job.done}) ke Disk`, { n: job.done }),
    });
  } else if (job.cancelled) {
    setModalUI({
      title: tr('batch_cancelled', 'Analysis Cancelled', 'Analisis Dibatalkan'),
      desc: tr(
        'studio_cancelled_desc',
        `Stopped by user. ${job.done} of ${ids.length} tracks analyzed.`,
        `Dihentikan pengguna. ${job.done} dari ${ids.length} lagu teranalisis.`,
        { done: job.done, total: ids.length }
      ),
      stateTone: 'warn',
      remainingText: String(ids.length - job.done),
      elapsedLabel: tr('studio_runtime_lbl', 'Run Time', 'Durasi'),
      elapsedText: formatStopwatch(totalSec),
      etaText: '—',
      showCancel: false,
      showClose: true,
      showMinimize: false,
      saveAnalyzedCount: job.done,
      saveAnalyzedLabel: tr('batch_save_all', `Write All (${job.done}) to Disk`, `Tulis Semua (${job.done}) ke Disk`, { n: job.done }),
    });
    showToast(tr('batch_cancelled', 'Analysis Cancelled', 'Analisis Dibatalkan'), 'info');
  } else {
    setModalUI({
      title: tr('batch_done', 'Batch Analysis Complete', 'Analisa Batch Selesai'),
      desc: tr(
        'studio_done_desc',
        `Analyzed ${job.done} of ${ids.length} tracks in ${runtimeStr}.`,
        `Berhasil menganalisis ${job.done} dari ${ids.length} lagu dalam ${runtimeStr}.`,
        { done: job.done, total: ids.length, runtime: runtimeStr }
      ),
      pct: 100,
      stateTone: 'done',
      remainingText: '0',
      elapsedLabel: tr('studio_runtime_lbl', 'Run Time', 'Durasi'),
      elapsedText: formatStopwatch(totalSec),
      etaText: tr('batch_stat_done', 'Done', 'Selesai'),
      statusText: `${tr('batch_stat_done', 'Done', 'Selesai')} · ${runtimeStr}`,
      showCancel: false,
      showClose: true,
      showMinimize: false,
      saveAnalyzedCount: job.done,
      saveAnalyzedLabel: tr('batch_save_all', `Write All (${job.done}) to Disk`, `Tulis Semua (${job.done}) ke Disk`, { n: job.done }),
    });
    playCompletionChime();
    showToast(
      tr('studio_done_toast', `Analyzed ${job.done} tracks in ${runtimeStr}`, `Analisa ${job.done} lagu selesai dalam ${runtimeStr}`),
      'success'
    );
  }

  store.emit('library:refresh');
  if (onDone) onDone({ done: job.done, failed: job.failed, analyzedIds: [...job.analyzedIds] });
}

export async function applySingleTrackTags(trackId, actionBtnEl = null, statusPillEl = null) {
  const origBtnHtml = actionBtnEl ? actionBtnEl.innerHTML : null;
  const origStatusHtml = statusPillEl ? statusPillEl.innerHTML : null;
  const origStatusClass = statusPillEl ? statusPillEl.className : null;

  if (actionBtnEl) {
    actionBtnEl.disabled = true;
    actionBtnEl.innerHTML = SPINNER_SVG;
  }
  if (statusPillEl) {
    statusPillEl.className = 'ss-st-status is-saving';
    statusPillEl.innerHTML = `<span class="ss-st-status-dot"></span><span>${escapeHtml(tr('studio_saving_badge', 'SAVING', 'MENYIMPAN'))}</span>`;
  }

  try {
    const data = await api.applyTags(trackId, true);

    if (statusPillEl) {
      statusPillEl.className = 'ss-st-status is-saved';
      statusPillEl.innerHTML = `<span class="ss-st-status-dot"></span><span>${escapeHtml(tr('studio_status_saved_badge', 'SAVED', 'SAVED'))}</span>`;
    }
    if (actionBtnEl) {
      actionBtnEl.innerHTML = ICONS.check;
      setTimeout(() => {
        if (actionBtnEl.isConnected) {
          actionBtnEl.disabled = false;
          actionBtnEl.innerHTML = origBtnHtml || ICONS.save;
        }
      }, 1500);
    }

    showToast(tr('studio_write_ok', 'Tags written to audio file', 'Tag berhasil ditulis ke file audio'), 'success');
    store.emit('library:refresh');
    return data;
  } catch (err) {
    if (statusPillEl && origStatusHtml !== null) {
      statusPillEl.className = origStatusClass;
      statusPillEl.innerHTML = origStatusHtml;
    }
    if (actionBtnEl) {
      actionBtnEl.disabled = false;
      if (origBtnHtml !== null) actionBtnEl.innerHTML = origBtnHtml;
    }
    showToast(
      tr('studio_write_fail', `Write failed: ${err.message}`, `Gagal menulis file: ${err.message}`),
      'error'
    );
    return null;
  }
}

export async function runBatchApplyTags(trackIds, onDone) {
  let ids = Array.from(new Set(trackIds || [])).filter((x) => x != null);
  if (ids.length === 0) {
    const allTracks = store.getState().library.allTracks || [];
    ids = allTracks.filter((x) => x.status === 'analyzed').map((x) => x.id);
  }
  if (ids.length === 0) {
    showToast(tr('studio_no_analyzed', 'No analyzed tracks to write', 'Tidak ada lagu teranalisis untuk ditulis'), 'info');
    return;
  }

  job.running = true;
  job.cancelled = false;
  job.mode = 'save';
  job.total = ids.length;
  job.done = 0;
  job.analyzedIds = [];

  openModal();
  startStopwatch();
  setModalUI({
    title: tr('batch_saving', 'Writing ID3 tags to disk...', 'Menulis tag ID3 ke disk...'),
    desc: tr('studio_batch_write_desc', `Writing metadata frames to ${ids.length} audio files...`, `Menulis metadata ke ${ids.length} file audio...`),
    pct: 35,
    stateTone: 'active',
    countText: `0 / ${ids.length}`,
    remainingText: String(ids.length),
    etaText: `~${Math.max(1, Math.ceil(ids.length * 0.06))}s`,
    statusText: tr('batch_saving', 'Writing ID3 tags to disk...', 'Menulis tag ID3 ke disk...'),
    showCancel: false,
    showClose: false,
    showMinimize: true,
    saveAnalyzedCount: 0,
  });

  try {
    const data = await api.batchApplyTags(ids, true);
    stopStopwatch();
    const totalSec = (Date.now() - job.startedAt) / 1000;
    const runtimeStr = formatReadableRuntime(totalSec);
    const savedCount = data?.saved_count ?? ids.length;

    job.running = false;
    job.done = savedCount;
    updatePill(undefined, false);
    if (job.minimized) restoreModal();

    setModalUI({
      title: tr('studio_write_done_title', 'All Files Written Successfully', 'Semua File Berhasil Disimpan'),
      desc: `${tr('studio_write_done_desc', `Wrote ID3 tags to ${savedCount} audio files`, `Berhasil menulis tag ID3 ke ${savedCount} file audio`)} (${runtimeStr})`,
      pct: 100,
      stateTone: 'done',
      countText: `${savedCount} / ${ids.length}`,
      remainingText: '0',
      elapsedLabel: tr('studio_runtime_lbl', 'Run Time', 'Durasi'),
      elapsedText: formatStopwatch(totalSec),
      etaText: tr('batch_stat_done', 'Done', 'Selesai'),
      statusText: `${tr('studio_status_saved_badge', 'SAVED', 'SAVED')} · ${runtimeStr}`,
      showCancel: false,
      showClose: true,
      showMinimize: false,
      saveAnalyzedCount: 0,
    });

    playCompletionChime();
    showToast(
      tr('studio_write_done_desc', `Wrote ID3 tags to ${savedCount} audio files`, `Berhasil menulis tag ID3 ke ${savedCount} file audio`),
      'success'
    );
    store.emit('library:refresh');
    if (onDone) onDone(data);
  } catch (err) {
    stopStopwatch();
    job.running = false;
    closeModal();
    showToast(
      tr('studio_write_fail', `Write failed: ${err.message}`, `Gagal menulis file: ${err.message}`),
      'error'
    );
  }
}

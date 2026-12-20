// SoundScope v3 — Precision 84px Bottom Playback Dock
// Zero detached SVG bugs, zero inline onclicks, pointer-captured hover-timestamp scrubber with A-B loop bracket.

import { store, getTrack, navigate, toggleDrawer, setZenOpen } from '../state.js';
import { t } from '../i18n.js';
import { escapeHtml, formatTime, parseArtists, renderCover, ICONS } from '../utils.js';
import { audioEngine } from '../audio/engine.js';

function formatTechBadge(track) {
  if (!track) return '';
  const parts = [];
  if (track.codec) {
    parts.push(String(track.codec).toUpperCase().replace(/^MPEG.*/, 'MP3'));
  }
  if (track.bitrate && Number(track.bitrate) > 0) {
    const kbps = Number(track.bitrate) > 2000 ? Math.round(Number(track.bitrate) / 1000) : Math.round(Number(track.bitrate));
    parts.push(`${kbps}k`);
  }
  if (parts.length) return parts.join(' ');
  if (track.tempo) {
    const m = String(track.tempo).match(/(\d{2,3})\s*bpm/i);
    if (m) return `${m[1]} BPM`;
  }
  return '';
}

function getVolumeIcon(volume, muted) {
  if (muted || volume <= 0) return ICONS.volumeMute;
  if (volume < 0.45) return ICONS.volumeLow;
  return ICONS.volume;
}

export function initPlayerDock(dockEl) {
  if (!dockEl) return;

  // Build stable skeleton ONCE so timeupdate never thrashes DOM
  dockEl.innerHTML = `
    <div class="ss-dock-left">
      <button type="button" class="ss-dock-art-btn" id="ssDockArtBtn" title="${escapeHtml(t('player_zen_open'))}" aria-label="${escapeHtml(t('player_zen_open'))}">
        <div id="ssDockArtSlot" style="width:100%;height:100%;">${renderCover(null, 'full')}</div>
        <span class="ss-dock-art-expand">${ICONS.maximize}</span>
      </button>
      <div class="ss-dock-meta">
        <div class="ss-dock-title-row">
          <button type="button" class="ss-dock-title" id="ssDockTitleBtn" disabled>${escapeHtml(t('player_no_track'))}</button>
        </div>
        <div class="ss-dock-sub-row">
          <button type="button" class="ss-dock-artist" id="ssDockArtistBtn" disabled>${escapeHtml(t('player_select_prompt'))}</button>
          <span class="ss-dock-tech-badge" id="ssDockTechBadge" hidden></span>
        </div>
      </div>
      <button type="button" class="ss-dock-like-btn" id="ssDockLikeBtn" title="${escapeHtml(t('ctx_like'))}" aria-label="${escapeHtml(t('ctx_like'))}" disabled>
        <span id="ssDockLikeIcon">${ICONS.heart}</span>
      </button>
    </div>

    <div class="ss-dock-center">
      <div class="ss-transport-row">
        <button type="button" class="ss-dock-icon-btn" id="ssDockShuffleBtn" title="${escapeHtml(t('player_shuffle'))}" aria-label="${escapeHtml(t('player_shuffle'))}">
          ${ICONS.shuffle}
        </button>
        <button type="button" class="ss-dock-icon-btn" id="ssDockPrevBtn" title="${escapeHtml(t('player_prev'))}" aria-label="${escapeHtml(t('player_prev'))}">
          ${ICONS.prev}
        </button>
        <button type="button" class="ss-play-btn" id="ssDockPlayBtn" title="${escapeHtml(t('player_play'))}" aria-label="${escapeHtml(t('player_play'))}">
          <span id="ssDockPlayIcon">${ICONS.play}</span>
        </button>
        <button type="button" class="ss-dock-icon-btn" id="ssDockNextBtn" title="${escapeHtml(t('player_next'))}" aria-label="${escapeHtml(t('player_next'))}">
          ${ICONS.next}
        </button>
        <button type="button" class="ss-dock-icon-btn" id="ssDockRepeatBtn" title="${escapeHtml(t('player_repeat_all'))}" aria-label="${escapeHtml(t('player_repeat_all'))}">
          <span id="ssDockRepeatIcon">${ICONS.repeat}</span>
        </button>
      </div>

      <div class="ss-scrubber-row">
        <span class="ss-time-code is-elapsed" id="ssDockElapsed">0:00</span>
        <div class="ss-scrubber" id="ssDockScrubber" role="slider" tabindex="0" aria-label="Seek" aria-valuemin="0" aria-valuemax="100" aria-valuenow="0">
          <div class="ss-scrubber-track">
            <div class="ss-scrubber-ab-range" id="ssDockAbRange"></div>
            <div class="ss-scrubber-ab-pin" id="ssDockAbPinA"></div>
            <div class="ss-scrubber-fill" id="ssDockFill"></div>
            <div class="ss-scrubber-thumb" id="ssDockThumb"></div>
          </div>
          <div class="ss-scrubber-tooltip" id="ssDockTooltip">0:00</div>
        </div>
        <span class="ss-time-code" id="ssDockDuration">0:00</span>
      </div>
    </div>

    <div class="ss-dock-right">
      <div class="ss-dock-chips" id="ssDockChips"></div>
      <button type="button" class="ss-dock-icon-btn" id="ssDockRadioBtn" title="${escapeHtml(t('player_radio_tip'))}" aria-label="${escapeHtml(t('player_radio_tip'))}" disabled>
        ${ICONS.radio}
      </button>
      <button type="button" class="ss-dock-icon-btn" id="ssDockFxBtn" title="${escapeHtml(t('drawer_fx'))} (E)" aria-label="${escapeHtml(t('drawer_fx'))}">
        ${ICONS.sliders}
      </button>
      <button type="button" class="ss-dock-icon-btn" id="ssDockLyricsBtn" title="${escapeHtml(t('drawer_lyrics'))} (Y)" aria-label="${escapeHtml(t('drawer_lyrics'))}">
        ${ICONS.lyrics}
      </button>
      <button type="button" class="ss-dock-icon-btn" id="ssDockQueueBtn" title="${escapeHtml(t('drawer_queue'))} (Q)" aria-label="${escapeHtml(t('drawer_queue'))}">
        ${ICONS.queue}
        <span class="ss-queue-badge" id="ssDockQueueBadge" hidden>0</span>
      </button>
      <div class="ss-volume-wrap">
        <button type="button" class="ss-dock-icon-btn" id="ssDockMuteBtn" title="${escapeHtml(t('player_mute'))}" aria-label="${escapeHtml(t('player_mute'))}">
          <span id="ssDockVolIcon">${ICONS.volume}</span>
        </button>
        <input type="range" class="ss-volume-slider" id="ssDockVolSlider" min="0" max="1" step="0.01" value="0.85" aria-label="Volume">
      </div>
      <button type="button" class="ss-dock-icon-btn" id="ssDockZenBtn" title="${escapeHtml(t('player_zen_open'))}" aria-label="${escapeHtml(t('player_zen_open'))}">
        ${ICONS.maximize}
      </button>
    </div>
  `;

  // Stable cached DOM refs
  const artBtn = dockEl.querySelector('#ssDockArtBtn');
  const artSlot = dockEl.querySelector('#ssDockArtSlot');
  const titleBtn = dockEl.querySelector('#ssDockTitleBtn');
  const artistBtn = dockEl.querySelector('#ssDockArtistBtn');
  const techBadge = dockEl.querySelector('#ssDockTechBadge');
  const likeBtn = dockEl.querySelector('#ssDockLikeBtn');
  const likeIcon = dockEl.querySelector('#ssDockLikeIcon');

  const shuffleBtn = dockEl.querySelector('#ssDockShuffleBtn');
  const prevBtn = dockEl.querySelector('#ssDockPrevBtn');
  const playBtn = dockEl.querySelector('#ssDockPlayBtn');
  const playIcon = dockEl.querySelector('#ssDockPlayIcon');
  const nextBtn = dockEl.querySelector('#ssDockNextBtn');
  const repeatBtn = dockEl.querySelector('#ssDockRepeatBtn');
  const repeatIcon = dockEl.querySelector('#ssDockRepeatIcon');

  const elapsedEl = dockEl.querySelector('#ssDockElapsed');
  const durationEl = dockEl.querySelector('#ssDockDuration');
  const scrubber = dockEl.querySelector('#ssDockScrubber');
  const fillEl = dockEl.querySelector('#ssDockFill');
  const thumbEl = dockEl.querySelector('#ssDockThumb');
  const tooltipEl = dockEl.querySelector('#ssDockTooltip');
  const abRangeEl = dockEl.querySelector('#ssDockAbRange');
  const abPinAEl = dockEl.querySelector('#ssDockAbPinA');

  const chipsEl = dockEl.querySelector('#ssDockChips');
  const radioBtn = dockEl.querySelector('#ssDockRadioBtn');
  const fxBtn = dockEl.querySelector('#ssDockFxBtn');
  const lyricsBtn = dockEl.querySelector('#ssDockLyricsBtn');
  const queueBtn = dockEl.querySelector('#ssDockQueueBtn');
  const queueBadge = dockEl.querySelector('#ssDockQueueBadge');
  const muteBtn = dockEl.querySelector('#ssDockMuteBtn');
  const volIcon = dockEl.querySelector('#ssDockVolIcon');
  const volSlider = dockEl.querySelector('#ssDockVolSlider');
  const zenBtn = dockEl.querySelector('#ssDockZenBtn');

  // Local UI memoization to avoid redundant DOM writes
  let lastTrackId = Symbol('init');
  let lastLiked = null;
  let lastPlaying = null;
  let lastRepeat = null;
  let lastVolIconKey = null;
  let lastLang = null;
  let isScrubbing = false;
  let scrubPreviewTime = 0;

  // ==================== INTERACTIONS ====================

  artBtn.addEventListener('click', () => setZenOpen(true));
  zenBtn.addEventListener('click', () => setZenOpen(true));

  titleBtn.addEventListener('click', () => {
    const track = getTrack(store.getState().player.currentTrackId);
    if (!track) return;
    if (track.album) {
      const parsed = parseArtists(track.artist, track.album_artist);
      navigate('album', { name: track.album, artist: parsed.primary });
    } else {
      toggleDrawer('inspector');
    }
  });

  artistBtn.addEventListener('click', () => {
    const track = getTrack(store.getState().player.currentTrackId);
    if (!track) return;
    const parsed = parseArtists(track.artist, track.album_artist);
    if (parsed.primary && parsed.primary !== 'Unknown Artist') {
      navigate('artist', { name: parsed.primary });
    }
  });

  likeBtn.addEventListener('click', () => {
    const id = store.getState().player.currentTrackId;
    if (id == null) return;
    likeBtn.classList.remove('is-popping');
    void likeBtn.offsetWidth;
    likeBtn.classList.add('is-popping');
    store.emit('player:toggleLike', { trackId: id });
  });

  shuffleBtn.addEventListener('click', () => audioEngine.toggleShuffle());
  prevBtn.addEventListener('click', () => audioEngine.prev());
  playBtn.addEventListener('click', () => audioEngine.togglePlay());
  nextBtn.addEventListener('click', () => audioEngine.next());
  repeatBtn.addEventListener('click', () => audioEngine.cycleRepeat());

  radioBtn.addEventListener('click', () => {
    const id = store.getState().player.currentTrackId;
    if (id != null) audioEngine.startRadio(id);
  });

  fxBtn.addEventListener('click', () => toggleDrawer('fx'));
  lyricsBtn.addEventListener('click', () => toggleDrawer('lyrics'));
  queueBtn.addEventListener('click', () => toggleDrawer('queue'));

  chipsEl.addEventListener('click', (e) => {
    if (e.target.closest('.ss-dsp-chip')) {
      toggleDrawer('fx');
    }
  });

  muteBtn.addEventListener('click', () => audioEngine.toggleMute());

  volSlider.addEventListener('input', () => {
    const v = parseFloat(volSlider.value);
    if (Number.isFinite(v)) audioEngine.setVolume(v);
  });

  // Pointer-captured Precision Scrubber
  function calcScrubRatio(clientX) {
    const rect = scrubber.getBoundingClientRect();
    if (rect.width <= 0) return 0;
    return Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
  }

  function updateTooltipAt(ratio, dur) {
    if (!dur || dur <= 0) {
      tooltipEl.classList.remove('has-time');
      return;
    }
    const pct = ratio * 100;
    const preview = ratio * dur;
    tooltipEl.textContent = formatTime(preview);
    tooltipEl.style.left = `${pct}%`;
    tooltipEl.classList.add('has-time');
  }

  scrubber.addEventListener('pointermove', (e) => {
    const dur = store.getState().player.duration || 0;
    const ratio = calcScrubRatio(e.clientX);
    updateTooltipAt(ratio, dur);
    if (isScrubbing && dur > 0) {
      scrubPreviewTime = ratio * dur;
      const pct = ratio * 100;
      fillEl.style.width = `${pct}%`;
      thumbEl.style.left = `${pct}%`;
      elapsedEl.textContent = formatTime(scrubPreviewTime);
    }
  });

  scrubber.addEventListener('pointerdown', (e) => {
    const dur = store.getState().player.duration || 0;
    if (dur <= 0) return;
    isScrubbing = true;
    scrubber.classList.add('is-scrubbing');
    try { scrubber.setPointerCapture(e.pointerId); } catch {}
    const ratio = calcScrubRatio(e.clientX);
    scrubPreviewTime = ratio * dur;
    const pct = ratio * 100;
    fillEl.style.width = `${pct}%`;
    thumbEl.style.left = `${pct}%`;
    elapsedEl.textContent = formatTime(scrubPreviewTime);
    updateTooltipAt(ratio, dur);
  });

  function finishScrub(e) {
    if (!isScrubbing) return;
    isScrubbing = false;
    scrubber.classList.remove('is-scrubbing');
    try { scrubber.releasePointerCapture(e.pointerId); } catch {}
    audioEngine.seek(scrubPreviewTime);
  }

  scrubber.addEventListener('pointerup', finishScrub);
  scrubber.addEventListener('pointercancel', finishScrub);

  scrubber.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowRight') { e.preventDefault(); audioEngine.seekDelta(5); }
    else if (e.key === 'ArrowLeft') { e.preventDefault(); audioEngine.seekDelta(-5); }
  });

  // ==================== RENDER SYNC ====================

  function renderChips(player) {
    const chips = [];
    if (player.eqEnabled) {
      chips.push(`<button type="button" class="ss-dsp-chip is-ok" title="${escapeHtml(t('fx_eq_title'))}">EQ</button>`);
    }
    if (player.speed && Math.abs(player.speed - 1.0) > 0.01) {
      chips.push(`<button type="button" class="ss-dsp-chip" title="${escapeHtml(t('fx_speed'))}">${player.speed.toFixed(2).replace(/\.?0+$/, '')}x</button>`);
    }
    if (player.abLoop?.active && player.abLoop.a != null && player.abLoop.b != null) {
      chips.push(`<button type="button" class="ss-dsp-chip" title="${escapeHtml(t('fx_ab_loop'))}">A-B</button>`);
    }
    if (player.sleepTimer?.mode && player.sleepTimer.mode !== 'off') {
      let label = 'END';
      if (player.sleepTimer.endsAt) {
        const rem = Math.max(0, Math.ceil((player.sleepTimer.endsAt - Date.now()) / 1000));
        label = formatTime(rem);
      }
      chips.push(`<button type="button" class="ss-dsp-chip" title="${escapeHtml(t('fx_sleep_timer'))}">${ICONS.clock}<span>${label}</span></button>`);
    }
    const html = chips.join('');
    if (chipsEl.innerHTML !== html) chipsEl.innerHTML = html;
  }

  function renderAbMarkers(abLoop, duration) {
    if (!duration || duration <= 0 || abLoop?.a == null) {
      abRangeEl.classList.remove('is-visible');
      abPinAEl.classList.remove('is-visible');
      return;
    }
    const pctA = Math.max(0, Math.min(100, (abLoop.a / duration) * 100));
    if (abLoop.b != null && abLoop.b > abLoop.a) {
      const pctB = Math.max(pctA, Math.min(100, (abLoop.b / duration) * 100));
      abPinAEl.classList.remove('is-visible');
      abRangeEl.style.left = `${pctA}%`;
      abRangeEl.style.width = `${pctB - pctA}%`;
      abRangeEl.classList.add('is-visible');
    } else {
      abRangeEl.classList.remove('is-visible');
      abPinAEl.style.left = `${pctA}%`;
      abPinAEl.classList.add('is-visible');
    }
  }

  function syncDock(state) {
    const p = state.player;
    const ui = state.ui;
    const track = getTrack(p.currentTrackId);

    // Language labels refresh
    if (ui.lang !== lastLang) {
      lastLang = ui.lang;
      artBtn.title = t('player_zen_open');
      zenBtn.title = t('player_zen_open');
      shuffleBtn.title = t('player_shuffle');
      prevBtn.title = t('player_prev');
      nextBtn.title = t('player_next');
      radioBtn.title = t('player_radio_tip');
      fxBtn.title = `${t('drawer_fx')} (E)`;
      lyricsBtn.title = `${t('drawer_lyrics')} (Y)`;
      queueBtn.title = `${t('drawer_queue')} (Q)`;
      muteBtn.title = t('player_mute');
      if (!track) {
        titleBtn.textContent = t('player_no_track');
        artistBtn.textContent = t('player_select_prompt');
      }
    }

    // Track metadata update only when track changes
    const curId = track ? track.id : null;
    if (curId !== lastTrackId) {
      lastTrackId = curId;
      artSlot.innerHTML = renderCover(track, 'full');
      if (track) {
        const titleStr = track.title || track.file_name || t('player_no_track');
        const artistStr = track.artist || 'Unknown Artist';
        titleBtn.textContent = titleStr;
        titleBtn.title = track.album ? `${titleStr} — ${track.album}` : titleStr;
        titleBtn.disabled = false;
        artistBtn.textContent = artistStr;
        artistBtn.title = artistStr;
        artistBtn.disabled = false;
        likeBtn.disabled = false;
        radioBtn.disabled = false;

        const badge = formatTechBadge(track);
        if (badge) {
          techBadge.textContent = badge;
          techBadge.hidden = false;
        } else {
          techBadge.hidden = true;
        }
      } else {
        titleBtn.textContent = t('player_no_track');
        titleBtn.title = '';
        titleBtn.disabled = true;
        artistBtn.textContent = t('player_select_prompt');
        artistBtn.title = '';
        artistBtn.disabled = true;
        techBadge.hidden = true;
        likeBtn.disabled = true;
        radioBtn.disabled = true;
      }
    }

    // Like state
    const isLiked = Boolean(track && track.is_liked);
    if (isLiked !== lastLiked) {
      lastLiked = isLiked;
      likeBtn.classList.toggle('is-liked', isLiked);
      likeBtn.title = isLiked ? t('ctx_unlike') : t('ctx_like');
      likeIcon.innerHTML = isLiked ? ICONS.heartFilled : ICONS.heart;
    }

    // Play / Pause state
    if (p.isPlaying !== lastPlaying) {
      lastPlaying = p.isPlaying;
      playBtn.classList.toggle('is-playing', p.isPlaying);
      playBtn.title = p.isPlaying ? t('player_pause') : t('player_play');
      playIcon.innerHTML = p.isPlaying ? ICONS.pause : ICONS.play;
    }

    // Shuffle & Repeat
    shuffleBtn.classList.toggle('is-active', !!p.shuffle);
    shuffleBtn.classList.toggle('is-active-dot', !!p.shuffle);

    if (p.repeat !== lastRepeat) {
      lastRepeat = p.repeat;
      repeatBtn.classList.toggle('is-active', p.repeat !== 'off');
      repeatBtn.classList.toggle('is-active-dot', p.repeat !== 'off');
      repeatIcon.innerHTML = p.repeat === 'one' ? ICONS.repeat1 : ICONS.repeat;
      repeatBtn.title = p.repeat === 'one'
        ? t('player_repeat_one')
        : p.repeat === 'all'
          ? t('player_repeat_all')
          : t('player_repeat_off');
    }

    // Scrubber & Timecodes (fast direct DOM style updates)
    const dur = p.duration || 0;
    const cur = p.currentTime || 0;
    durationEl.textContent = formatTime(dur);
    if (!isScrubbing) {
      elapsedEl.textContent = formatTime(cur);
      const pct = dur > 0 ? Math.max(0, Math.min(100, (cur / dur) * 100)) : 0;
      fillEl.style.width = `${pct}%`;
      thumbEl.style.left = `${pct}%`;
      scrubber.setAttribute('aria-valuenow', String(Math.round(pct)));
    }
    renderAbMarkers(p.abLoop, dur);

    // Volume slider + stable SVG icon
    const effectiveVol = p.muted ? 0 : (p.volume ?? 0.85);
    const volKey = p.muted || effectiveVol <= 0 ? 'mute' : effectiveVol < 0.45 ? 'low' : 'high';
    if (volKey !== lastVolIconKey) {
      lastVolIconKey = volKey;
      volIcon.innerHTML = getVolumeIcon(effectiveVol, p.muted);
    }
    const volPct = Math.round(effectiveVol * 100);
    if (Math.abs(parseFloat(volSlider.value) - effectiveVol) > 0.005) {
      volSlider.value = String(effectiveVol);
    }
    volSlider.style.setProperty('--vol-pct', `${volPct}%`);

    // Drawer toggle active indicators & Up Next count badge
    fxBtn.classList.toggle('is-active', ui.drawerTab === 'fx');
    lyricsBtn.classList.toggle('is-active', ui.drawerTab === 'lyrics');
    queueBtn.classList.toggle('is-active', ui.drawerTab === 'queue');

    const upNextCount = p.queueIds.length > 0 && p.queueIndex >= 0
      ? Math.max(0, p.queueIds.length - p.queueIndex - 1)
      : 0;
    if (upNextCount > 0) {
      queueBadge.textContent = upNextCount > 99 ? '99+' : String(upNextCount);
      queueBadge.hidden = false;
    } else {
      queueBadge.hidden = true;
    }

    renderChips(p);
  }

  store.subscribe(syncDock);
  store.on('track:likeToggled', () => {
    lastLiked = null;
    syncDock(store.getState());
  });
  store.on('sleepTimer:tick', () => renderChips(store.getState().player));

  syncDock(store.getState());
}

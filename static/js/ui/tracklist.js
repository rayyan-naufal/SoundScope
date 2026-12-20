// SoundScope v3 — High-Performance Virtualized Tracklist Component
// Windowed 52px rows, pure event delegation, O(1) playback & like updates, DnD playlist reorder.

import { store, navigate } from '../state.js';
import { escapeHtml, formatTime, parseArtists, renderCover, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';

const ROW_HEIGHT = 52;
const OVERSCAN = 10;

function tr(key, en, id, params) {
  const res = t(key, params);
  if (res && res !== key) return res;
  let str = getLanguage() === 'id' ? (id || en) : en;
  if (params) {
    for (const [k, v] of Object.entries(params)) {
      str = str.replace(new RegExp(`\\{${k}\\}`, 'g'), String(v));
    }
  }
  return str;
}

function getIcon(name, fallback = '') {
  return (ICONS && ICONS[name]) || fallback;
}

/**
 * Normalizes parseArtists() output whether it returns string[] or { primary, all }.
 */
export function getArtistInfo(track) {
  const rawArtist = track?.artist || '';
  const rawAlbumArtist = track?.album_artist || '';
  try {
    const parsed = parseArtists(rawArtist, rawAlbumArtist);
    if (Array.isArray(parsed) && parsed.length > 0) {
      return { primary: parsed[0], all: parsed };
    }
    if (parsed && typeof parsed === 'object') {
      const primary = parsed.primary || (Array.isArray(parsed.all) && parsed.all[0]) || rawAlbumArtist || rawArtist || 'Unknown Artist';
      const all = Array.isArray(parsed.all) && parsed.all.length ? parsed.all : [primary];
      return { primary, all };
    }
  } catch (_) {
    // Fallback if parseArtists differs
  }
  const fallbackPrimary = (rawAlbumArtist || rawArtist).split(/,|\/|;|\bfeat\.?\b|\bft\.?\b/i)[0].trim() || 'Unknown Artist';
  return { primary: fallbackPrimary, all: [fallbackPrimary] };
}

function renderEqualizerBars() {
  return `<span class="ss-eq-bars" aria-hidden="true"><span></span><span></span><span></span></span>`;
}

function buildTagChipsHtml(track) {
  const chips = [];
  const genre = track.genre || track.parent_genre || '';
  if (genre) {
    chips.push(`<span class="ss-tl-chip ss-tl-chip--genre" title="${escapeHtml(genre)}">${escapeHtml(genre)}</span>`);
  }
  const moods = Array.isArray(track.mood) ? track.mood : [];
  if (moods.length > 0 && moods[0]) {
    chips.push(`<span class="ss-tl-chip ss-tl-chip--mood" title="${escapeHtml(moods.join(', '))}">${escapeHtml(moods[0])}</span>`);
  }
  if (chips.length === 0) {
    return `<span class="ss-tl-muted">—</span>`;
  }
  return `<div class="ss-tl-chips">${chips.join('')}</div>`;
}

function formatCompactTempo(tempo) {
  if (!tempo) return '—';
  const bpmMatch = String(tempo).match(/(\d{2,3})\s*bpm/i);
  if (bpmMatch) return `${bpmMatch[1]} BPM`;
  return String(tempo).replace(/\s*\(.*?\)\s*/g, '').trim() || String(tempo);
}

/**
 * Creates a windowed / virtualized tracklist inside `containerEl`.
 *
 * Options:
 *  - tracks: Track[]
 *  - contextLabel: string
 *  - sortable: boolean
 *  - sortBy: string
 *  - sortOrder: 'asc' | 'desc'
 *  - onSort: (field) => void
 *  - hideAlbum: boolean
 *  - hideHeader: boolean
 *  - showScore: boolean
 *  - showTrackNumber: boolean (use track.track_number if available in album detail)
 *  - playlistId: number | null
 *  - reorderable: boolean
 *  - onReorder: (newTrackIds: number[]) => void
 *  - onRemoveFromPlaylist: (trackId: number, index: number) => void
 *  - emptyTitle: string
 *  - emptyDesc: string
 *  - emptyActionLabel: string
 *  - onEmptyAction: () => void
 *  - compact: boolean (disables virtualization for tiny lists <= 20 items)
 */
export function createTracklist(containerEl, initialOpts = {}) {
  let opts = {
    tracks: [],
    contextLabel: '',
    sortable: false,
    sortBy: 'title',
    sortOrder: 'asc',
    onSort: null,
    hideAlbum: false,
    hideHeader: false,
    showScore: false,
    showTrackNumber: false,
    playlistId: null,
    reorderable: false,
    onReorder: null,
    onRemoveFromPlaylist: null,
    emptyTitle: '',
    emptyDesc: '',
    emptyActionLabel: '',
    onEmptyAction: null,
    compact: false,
    ...initialOpts
  };

  let tracks = Array.isArray(opts.tracks) ? opts.tracks : [];
  let trackIds = tracks.map(trItem => trItem.id);
  let lastStart = -1;
  let lastEnd = -1;
  let rafId = null;
  let focusedIndex = -1;
  let dragSourceIndex = -1;
  let destroyed = false;

  const scrollEl = containerEl.closest('.ss-viewport') || document.getElementById('ssViewport') || containerEl;

  let headerEl = null;
  let bodyEl = null;
  let windowEl = null;
  let resizeObserver = null;

  function getLayoutClass() {
    const classes = ['ss-tl'];
    if (opts.hideAlbum) classes.push('ss-tl--no-album');
    if (opts.reorderable) classes.push('ss-tl--reorderable');
    if (opts.playlistId != null) classes.push('ss-tl--playlist');
    if (opts.showScore) classes.push('ss-tl--score');
    if (opts.compact) classes.push('ss-tl--compact');
    return classes.join(' ');
  }

  function renderSortIndicator(field) {
    if (!opts.sortable || opts.sortBy !== field) return '';
    return `<span class="ss-tl-sort-arrow" aria-hidden="true">${opts.sortOrder === 'desc' ? '↓' : '↑'}</span>`;
  }

  function buildHeaderHtml() {
    if (opts.hideHeader) return '';
    const sortCls = (field) => opts.sortable ? `ss-tl-col-sort${opts.sortBy === field ? ' is-sorted' : ''}` : '';
    const sortAttr = (field) => opts.sortable ? `data-sort="${field}" role="button" tabindex="0"` : '';

    return `
      <div class="ss-tl-header" role="row">
        <div class="ss-tl-cell ss-tl-col-num">#</div>
        <div class="ss-tl-cell ss-tl-col-title ${sortCls('title')}" ${sortAttr('title')}>
          <span>${escapeHtml(tr('th_title', 'Title', 'Judul'))}</span>${renderSortIndicator('title')}
        </div>
        ${opts.hideAlbum ? '' : `
          <div class="ss-tl-cell ss-tl-col-album ${sortCls('album')}" ${sortAttr('album')}>
            <span>${escapeHtml(tr('th_album', 'Album', 'Album'))}</span>${renderSortIndicator('album')}
          </div>
        `}
        <div class="ss-tl-cell ss-tl-col-tags">
          <span>${escapeHtml(opts.showScore ? tr('th_match', 'Match', 'Kecocokan') : tr('th_genre_mood', 'Genre / Mood', 'Genre / Mood'))}</span>
        </div>
        <div class="ss-tl-cell ss-tl-col-tempo ${sortCls('tempo')}" ${sortAttr('tempo')}>
          <span>${escapeHtml(tr('th_tempo', 'Tempo', 'Tempo'))}</span>${renderSortIndicator('tempo')}
        </div>
        <div class="ss-tl-cell ss-tl-col-year ${sortCls('release_year')}" ${sortAttr('release_year')}>
          <span>${escapeHtml(tr('th_year', 'Year', 'Tahun'))}</span>${renderSortIndicator('release_year')}
        </div>
        <div class="ss-tl-cell ss-tl-col-dur ${sortCls('duration')}" ${sortAttr('duration')}>
          <span title="${escapeHtml(tr('th_duration', 'Duration', 'Durasi'))}">${getIcon('clock')}</span>${renderSortIndicator('duration')}
        </div>
        <div class="ss-tl-cell ss-tl-col-actions" aria-label="${escapeHtml(tr('th_actions', 'Actions', 'Aksi'))}"></div>
      </div>
    `;
  }

  function buildRowHtml(track, idx, currentTrackId, isPlaying) {
    const isCurrent = currentTrackId != null && Number(currentTrackId) === Number(track.id);
    const isActivelyPlaying = isCurrent && isPlaying;
    const isLiked = Number(track.is_liked) === 1;
    const displayNum = opts.showTrackNumber && track.track_number ? track.track_number : (idx + 1);
    const titleText = track.title || track.file_name || tr('untitled', 'Untitled', 'Tanpa Judul');
    const artistRaw = track.artist || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui');
    const artistInfo = getArtistInfo(track);
    const albumText = track.album || '';
    const yearText = track.release_year ? String(track.release_year) : '—';
    const tempoText = formatCompactTempo(track.tempo);
    const durText = formatTime(track.duration || 0);
    const isFocused = idx === focusedIndex;

    let tagsOrScoreHtml;
    if (opts.showScore && track.radio_score != null) {
      const pct = Math.max(10, Math.min(100, Math.round(Number(track.radio_score) <= 1 ? Number(track.radio_score) * 100 : Number(track.radio_score))));
      tagsOrScoreHtml = `
        <div class="ss-tl-score" title="${pct}% ${escapeHtml(tr('radio_match', 'sonic match', 'kecocokan sonik'))}">
          <span class="ss-tl-score-bar"><span style="width:${pct}%"></span></span>
          <span class="ss-tl-score-val mono">${pct}%</span>
        </div>
      `;
    } else {
      tagsOrScoreHtml = buildTagChipsHtml(track);
    }

    const rowClasses = [
      'ss-tl-row',
      isCurrent ? 'is-current' : '',
      isActivelyPlaying ? 'is-playing' : '',
      isFocused ? 'is-focused' : ''
    ].filter(Boolean).join(' ');

    const dragHandleHtml = opts.reorderable
      ? `<span class="ss-tl-drag" title="${escapeHtml(tr('drag_reorder', 'Drag to reorder', 'Seret untuk mengurutkan'))}" aria-hidden="true">${getIcon('gripVertical')}</span>`
      : '';

    const numCellInner = isActivelyPlaying
      ? renderEqualizerBars()
      : `<span class="ss-tl-idx">${displayNum}</span>`;

    const playHoverIcon = isActivelyPlaying ? getIcon('pause') : getIcon('play');

    return `
      <div class="${rowClasses}"
           role="row"
           tabindex="-1"
           data-index="${idx}"
           data-track-id="${track.id}"
           data-display-num="${displayNum}"
           ${opts.reorderable ? 'draggable="true"' : ''}>
        <div class="ss-tl-cell ss-tl-col-num">
          ${dragHandleHtml}
          <button type="button"
                  class="ss-tl-play-btn"
                  data-action="play-row"
                  aria-label="${escapeHtml(isActivelyPlaying ? tr('pause', 'Pause', 'Jeda') : tr('play', 'Play', 'Putar'))} ${escapeHtml(titleText)}">
            <span class="ss-tl-num-default">${numCellInner}</span>
            <span class="ss-tl-num-hover">${playHoverIcon}</span>
          </button>
        </div>

        <div class="ss-tl-cell ss-tl-col-title">
          <div class="ss-tl-art">${renderCover(track, 'sm')}</div>
          <div class="ss-tl-meta">
            <div class="ss-tl-title" title="${escapeHtml(titleText)}">${escapeHtml(titleText)}</div>
            <div class="ss-tl-artist" title="${escapeHtml(artistRaw)}">
              <button type="button" class="ss-tl-link ss-tl-artist-link" data-action="goto-artist" data-artist="${escapeHtml(artistInfo.primary)}">${escapeHtml(artistRaw)}</button>
            </div>
          </div>
        </div>

        ${opts.hideAlbum ? '' : `
          <div class="ss-tl-cell ss-tl-col-album">
            ${albumText
              ? `<button type="button" class="ss-tl-link ss-tl-album-link" data-action="goto-album" data-album="${escapeHtml(albumText)}" data-artist="${escapeHtml(artistInfo.primary)}" title="${escapeHtml(albumText)}">${escapeHtml(albumText)}</button>`
              : `<span class="ss-tl-muted">—</span>`}
          </div>
        `}

        <div class="ss-tl-cell ss-tl-col-tags">${tagsOrScoreHtml}</div>

        <div class="ss-tl-cell ss-tl-col-tempo mono" title="${escapeHtml(track.tempo || '')}">${escapeHtml(tempoText)}</div>

        <div class="ss-tl-cell ss-tl-col-year mono">${escapeHtml(yearText)}</div>

        <div class="ss-tl-cell ss-tl-col-dur mono">${escapeHtml(durText)}</div>

        <div class="ss-tl-cell ss-tl-col-actions">
          <button type="button"
                  class="ss-tl-icon-btn ss-tl-like ${isLiked ? 'is-liked' : ''}"
                  data-action="toggle-like"
                  aria-pressed="${isLiked ? 'true' : 'false'}"
                  title="${escapeHtml(isLiked ? tr('unlike_track', 'Remove from Liked', 'Hapus dari Disukai') : tr('like_track', 'Like track', 'Sukai lagu'))}">
            ${isLiked ? getIcon('heartFilled', getIcon('heart')) : getIcon('heart')}
          </button>
          <button type="button"
                  class="ss-tl-icon-btn ss-tl-queue"
                  data-action="add-queue"
                  title="${escapeHtml(tr('add_to_queue', 'Add to Queue', 'Tambah ke Antrean'))}">
            ${getIcon('queue')}
          </button>
          ${opts.playlistId != null ? `
            <button type="button"
                    class="ss-tl-icon-btn ss-tl-remove"
                    data-action="remove-playlist"
                    title="${escapeHtml(tr('remove_from_playlist', 'Remove from playlist', 'Hapus dari playlist'))}">
              ${getIcon('x')}
            </button>
          ` : ''}
          <button type="button"
                  class="ss-tl-icon-btn ss-tl-more"
                  data-action="open-menu"
                  title="${escapeHtml(tr('more_options', 'More options', 'Opsi lainnya'))}">
            ${getIcon('moreHorizontal')}
          </button>
        </div>
      </div>
    `;
  }

  function renderEmptyState() {
    const title = opts.emptyTitle || tr('empty_tracks_title', 'No matching tracks', 'Tidak ada lagu yang cocok');
    const desc = opts.emptyDesc || tr('empty_tracks_desc', 'Try clearing your filters or switching to another library.', 'Coba hapus filter atau ganti profil pustaka musik.');
    containerEl.innerHTML = `
      <div class="ss-empty-state">
        <div class="ss-empty-icon">${getIcon('disc')}</div>
        <h3 class="ss-empty-title">${escapeHtml(title)}</h3>
        <p class="ss-empty-desc">${escapeHtml(desc)}</p>
        ${opts.emptyActionLabel ? `<button type="button" class="ss-btn ss-btn--primary" data-action="empty-cta">${escapeHtml(opts.emptyActionLabel)}</button>` : ''}
      </div>
    `;
    headerEl = null;
    bodyEl = null;
    windowEl = null;
  }

  function mountShell() {
    if (tracks.length === 0) {
      renderEmptyState();
      return;
    }

    const totalH = tracks.length * ROW_HEIGHT;
    containerEl.innerHTML = `
      <div class="${getLayoutClass()}" role="table">
        ${buildHeaderHtml()}
        <div class="ss-tl-body" role="rowgroup" style="height:${opts.compact ? 'auto' : `${totalH}px`}">
          <div class="ss-tl-window"></div>
        </div>
      </div>
    `;

    headerEl = containerEl.querySelector('.ss-tl-header');
    bodyEl = containerEl.querySelector('.ss-tl-body');
    windowEl = containerEl.querySelector('.ss-tl-window');
    lastStart = -1;
    lastEnd = -1;

    renderSlice(true);
  }

  function renderSlice(force = false) {
    if (destroyed || !bodyEl || !windowEl || tracks.length === 0) return;

    let startIdx = 0;
    let endIdx = tracks.length;

    if (!opts.compact && tracks.length > 30) {
      const bodyRect = bodyEl.getBoundingClientRect();
      const vpRect = scrollEl.getBoundingClientRect();
      const vpHeight = vpRect.height || window.innerHeight || 900;
      const visibleTop = Math.max(0, vpRect.top - bodyRect.top);
      const visibleBottom = Math.min(tracks.length * ROW_HEIGHT, visibleTop + vpHeight);

      startIdx = Math.max(0, Math.floor(visibleTop / ROW_HEIGHT) - OVERSCAN);
      endIdx = Math.min(tracks.length, Math.ceil(visibleBottom / ROW_HEIGHT) + OVERSCAN);

      // Ensure at least initial viewport batch renders even when layout is still settling
      if (endIdx <= startIdx) {
        startIdx = 0;
        endIdx = Math.min(tracks.length, 30);
      }
    }

    if (!force && startIdx === lastStart && endIdx === lastEnd) return;
    lastStart = startIdx;
    lastEnd = endIdx;

    const { player } = store.getState();
    const curId = player?.currentTrackId ?? null;
    const playing = Boolean(player?.isPlaying);

    if (!opts.compact) {
      windowEl.style.transform = `translate3d(0, ${startIdx * ROW_HEIGHT}px, 0)`;
    } else {
      windowEl.style.transform = '';
    }

    const parts = new Array(endIdx - startIdx);
    for (let i = startIdx; i < endIdx; i++) {
      parts[i - startIdx] = buildRowHtml(tracks[i], i, curId, playing);
    }
    windowEl.innerHTML = parts.join('');
  }

  function scheduleRender() {
    if (rafId != null || destroyed) return;
    rafId = requestAnimationFrame(() => {
      rafId = null;
      renderSlice(false);
    });
  }

  /**
   * O(1) update of playing / current row inside the visible window.
   * Restores track numbers accurately without rebuilding DOM.
   */
  function updatePlayingState(currentTrackId, isPlaying) {
    if (!windowEl) return;

    // Clear previous current/playing rows
    const prevRows = windowEl.querySelectorAll('.ss-tl-row.is-current, .ss-tl-row.is-playing');
    prevRows.forEach(row => {
      const rowId = Number(row.dataset.trackId);
      if (currentTrackId == null || rowId !== Number(currentTrackId)) {
        row.classList.remove('is-current', 'is-playing');
        const defSlot = row.querySelector('.ss-tl-num-default');
        const hovSlot = row.querySelector('.ss-tl-num-hover');
        if (defSlot) defSlot.innerHTML = `<span class="ss-tl-idx">${escapeHtml(row.dataset.displayNum || '')}</span>`;
        if (hovSlot) hovSlot.innerHTML = getIcon('play');
      }
    });

    if (currentTrackId == null) return;
    const activeRow = windowEl.querySelector(`.ss-tl-row[data-track-id="${CSS.escape(String(currentTrackId))}"]`);
    if (!activeRow) return;

    activeRow.classList.add('is-current');
    activeRow.classList.toggle('is-playing', Boolean(isPlaying));
    const defSlot = activeRow.querySelector('.ss-tl-num-default');
    const hovSlot = activeRow.querySelector('.ss-tl-num-hover');
    if (defSlot) {
      defSlot.innerHTML = isPlaying
        ? renderEqualizerBars()
        : `<span class="ss-tl-idx">${escapeHtml(activeRow.dataset.displayNum || '')}</span>`;
    }
    if (hovSlot) {
      hovSlot.innerHTML = isPlaying ? getIcon('pause') : getIcon('play');
    }
  }

  /**
   * O(1) like icon update for matching track row in the visible window + internal data sync.
   */
  function updateLikeState(trackId, isLiked) {
    const likedVal = isLiked ? 1 : 0;
    for (let i = 0; i < tracks.length; i++) {
      if (Number(tracks[i].id) === Number(trackId)) {
        tracks[i] = { ...tracks[i], is_liked: likedVal };
      }
    }
    if (!windowEl) return;
    const rows = windowEl.querySelectorAll(`.ss-tl-row[data-track-id="${CSS.escape(String(trackId))}"]`);
    rows.forEach(row => {
      const btn = row.querySelector('.ss-tl-like');
      if (!btn) return;
      btn.classList.toggle('is-liked', Boolean(isLiked));
      btn.setAttribute('aria-pressed', isLiked ? 'true' : 'false');
      btn.innerHTML = isLiked ? getIcon('heartFilled', getIcon('heart')) : getIcon('heart');
      btn.title = isLiked
        ? tr('unlike_track', 'Remove from Liked', 'Hapus dari Disukai')
        : tr('like_track', 'Like track', 'Sukai lagu');
    });
  }

  function playRowAtIndex(idx) {
    const track = tracks[idx];
    if (!track) return;
    const { player } = store.getState();
    if (player && Number(player.currentTrackId) === Number(track.id)) {
      store.emit('player:togglePlay');
      return;
    }
    store.emit('player:playTrack', {
      trackId: track.id,
      queueIds: trackIds,
      startIndex: idx,
      contextLabel: opts.contextLabel || ''
    });
  }

  function setFocusIndex(nextIdx) {
    if (tracks.length === 0) return;
    focusedIndex = Math.max(0, Math.min(tracks.length - 1, nextIdx));

    if (bodyEl && !opts.compact) {
      const rowTop = focusedIndex * ROW_HEIGHT;
      const bodyRect = bodyEl.getBoundingClientRect();
      const vpRect = scrollEl.getBoundingClientRect();
      const absRowTop = bodyRect.top - vpRect.top + scrollEl.scrollTop + rowTop;
      const headerOffset = 56;
      if (absRowTop < scrollEl.scrollTop + headerOffset) {
        scrollEl.scrollTop = Math.max(0, absRowTop - headerOffset);
      } else if (absRowTop + ROW_HEIGHT > scrollEl.scrollTop + scrollEl.clientHeight) {
        scrollEl.scrollTop = absRowTop + ROW_HEIGHT - scrollEl.clientHeight + 12;
      }
      renderSlice(true);
    }

    if (windowEl) {
      windowEl.querySelectorAll('.ss-tl-row.is-focused').forEach(r => r.classList.remove('is-focused'));
      const row = windowEl.querySelector(`.ss-tl-row[data-index="${focusedIndex}"]`);
      if (row) {
        row.classList.add('is-focused');
        row.focus({ preventScroll: true });
      }
    }
  }

  // --- Event Delegation ---
  function onClick(e) {
    const emptyBtn = e.target.closest('[data-action="empty-cta"]');
    if (emptyBtn && typeof opts.onEmptyAction === 'function') {
      opts.onEmptyAction();
      return;
    }

    const sortCell = e.target.closest('[data-sort]');
    if (sortCell && opts.sortable && typeof opts.onSort === 'function') {
      opts.onSort(sortCell.dataset.sort);
      return;
    }

    const row = e.target.closest('.ss-tl-row');
    if (!row) return;
    const idx = Number(row.dataset.index);
    const trackId = Number(row.dataset.trackId);

    const actionEl = e.target.closest('[data-action]');
    if (actionEl) {
      const action = actionEl.dataset.action;
      e.stopPropagation();

      if (action === 'play-row') {
        playRowAtIndex(idx);
      } else if (action === 'goto-artist') {
        const artistName = actionEl.dataset.artist;
        if (artistName) navigate('artist', { name: artistName });
      } else if (action === 'goto-album') {
        const albumName = actionEl.dataset.album;
        const artistName = actionEl.dataset.artist || '';
        if (albumName) navigate('album', { name: albumName, artist: artistName });
      } else if (action === 'toggle-like') {
        store.emit('player:toggleLike', { trackId });
      } else if (action === 'add-queue') {
        store.emit('player:enqueue', { trackIds: [trackId], position: 'end' });
      } else if (action === 'remove-playlist') {
        if (typeof opts.onRemoveFromPlaylist === 'function') {
          opts.onRemoveFromPlaylist(trackId, idx);
        }
      } else if (action === 'open-menu') {
        const rect = actionEl.getBoundingClientRect();
        store.emit('contextMenu:open', {
          trackId,
          x: rect.right,
          y: rect.bottom + 4,
          playlistId: opts.playlistId
        });
      }
      return;
    }

    // Single click focuses row
    focusedIndex = idx;
    if (windowEl) {
      windowEl.querySelectorAll('.ss-tl-row.is-focused').forEach(r => r.classList.remove('is-focused'));
      row.classList.add('is-focused');
    }
  }

  function onDblClick(e) {
    if (e.target.closest('button, a, input')) return;
    const row = e.target.closest('.ss-tl-row');
    if (!row) return;
    playRowAtIndex(Number(row.dataset.index));
  }

  function onContextMenu(e) {
    const row = e.target.closest('.ss-tl-row');
    if (!row) return;
    e.preventDefault();
    const trackId = Number(row.dataset.trackId);
    store.emit('contextMenu:open', {
      trackId,
      x: e.clientX,
      y: e.clientY,
      playlistId: opts.playlistId
    });
  }

  function onKeyDown(e) {
    const sortCell = e.target.closest('[data-sort]');
    if (sortCell && (e.key === 'Enter' || e.key === ' ')) {
      e.preventDefault();
      if (typeof opts.onSort === 'function') opts.onSort(sortCell.dataset.sort);
      return;
    }

    const row = e.target.closest('.ss-tl-row');
    if (!row) return;
    const idx = Number(row.dataset.index);

    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setFocusIndex(idx + 1);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setFocusIndex(idx - 1);
    } else if (e.key === 'Enter') {
      e.preventDefault();
      playRowAtIndex(idx);
    } else if (e.key === 'ContextMenu' || (e.shiftKey && e.key === 'F10')) {
      e.preventDefault();
      const rect = row.getBoundingClientRect();
      store.emit('contextMenu:open', {
        trackId: Number(row.dataset.trackId),
        x: rect.left + Math.min(280, rect.width / 2),
        y: rect.bottom,
        playlistId: opts.playlistId
      });
    }
  }

  // --- Drag & Drop Reordering (Playlist Detail) ---
  function clearDropIndicators() {
    if (!windowEl) return;
    windowEl.querySelectorAll('.is-drop-before, .is-drop-after, .is-dragging').forEach(el => {
      el.classList.remove('is-drop-before', 'is-drop-after', 'is-dragging');
    });
  }

  function onDragStart(e) {
    if (!opts.reorderable) return;
    const row = e.target.closest('.ss-tl-row');
    if (!row) return;
    dragSourceIndex = Number(row.dataset.index);
    row.classList.add('is-dragging');
    if (e.dataTransfer) {
      e.dataTransfer.effectAllowed = 'move';
      e.dataTransfer.setData('text/plain', String(dragSourceIndex));
    }
  }

  function onDragOver(e) {
    if (!opts.reorderable || dragSourceIndex < 0) return;
    const row = e.target.closest('.ss-tl-row');
    if (!row) return;
    e.preventDefault();
    if (e.dataTransfer) e.dataTransfer.dropEffect = 'move';
    const targetIdx = Number(row.dataset.index);
    if (targetIdx === dragSourceIndex) return;

    const rect = row.getBoundingClientRect();
    const after = (e.clientY - rect.top) > rect.height / 2;
    windowEl?.querySelectorAll('.is-drop-before, .is-drop-after').forEach(el => {
      if (el !== row) el.classList.remove('is-drop-before', 'is-drop-after');
    });
    row.classList.toggle('is-drop-before', !after);
    row.classList.toggle('is-drop-after', after);
  }

  function onDrop(e) {
    if (!opts.reorderable || dragSourceIndex < 0) return;
    const row = e.target.closest('.ss-tl-row');
    if (!row) {
      clearDropIndicators();
      dragSourceIndex = -1;
      return;
    }
    e.preventDefault();
    const targetIdx = Number(row.dataset.index);
    const rect = row.getBoundingClientRect();
    const after = (e.clientY - rect.top) > rect.height / 2;

    let insertIdx = after ? targetIdx + 1 : targetIdx;
    if (dragSourceIndex < insertIdx) insertIdx -= 1;

    const src = dragSourceIndex;
    dragSourceIndex = -1;
    clearDropIndicators();

    if (src === insertIdx || insertIdx < 0 || insertIdx >= tracks.length) return;

    const reordered = [...tracks];
    const [moved] = reordered.splice(src, 1);
    reordered.splice(insertIdx, 0, moved);
    tracks = reordered;
    trackIds = tracks.map(trItem => trItem.id);
    renderSlice(true);

    if (typeof opts.onReorder === 'function') {
      opts.onReorder(trackIds, tracks);
    }
  }

  function onDragEnd() {
    dragSourceIndex = -1;
    clearDropIndicators();
  }

  // Attach listeners
  containerEl.addEventListener('click', onClick);
  containerEl.addEventListener('dblclick', onDblClick);
  containerEl.addEventListener('contextmenu', onContextMenu);
  containerEl.addEventListener('keydown', onKeyDown);
  containerEl.addEventListener('dragstart', onDragStart);
  containerEl.addEventListener('dragover', onDragOver);
  containerEl.addEventListener('drop', onDrop);
  containerEl.addEventListener('dragend', onDragEnd);

  if (!opts.compact) {
    scrollEl.addEventListener('scroll', scheduleRender, { passive: true });
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver(() => scheduleRender());
      resizeObserver.observe(scrollEl);
    }
  }

  mountShell();

  return {
    update(newTracks, nextOpts = {}) {
      opts = { ...opts, ...nextOpts };
      tracks = Array.isArray(newTracks) ? newTracks : [];
      trackIds = tracks.map(trItem => trItem.id);
      focusedIndex = -1;
      mountShell();
    },
    updatePlayingState,
    updateLikeState,
    getTrackIds() {
      return trackIds;
    },
    destroy() {
      destroyed = true;
      if (rafId != null) cancelAnimationFrame(rafId);
      containerEl.removeEventListener('click', onClick);
      containerEl.removeEventListener('dblclick', onDblClick);
      containerEl.removeEventListener('contextmenu', onContextMenu);
      containerEl.removeEventListener('keydown', onKeyDown);
      containerEl.removeEventListener('dragstart', onDragStart);
      containerEl.removeEventListener('dragover', onDragOver);
      containerEl.removeEventListener('drop', onDrop);
      containerEl.removeEventListener('dragend', onDragEnd);
      scrollEl.removeEventListener('scroll', scheduleRender);
      if (resizeObserver) resizeObserver.disconnect();
    }
  };
}

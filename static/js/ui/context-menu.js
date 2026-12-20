// SoundScope v3 — Floating Delegated Track Context Menu
// Viewport-clamped frosted menu with inline Add-to-Playlist list, zero inline handlers.

import { store, navigate, setMode, setDrawer } from '../state.js';
import { api } from '../api.js';
import { escapeHtml, renderCover, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';
import { showToast } from './toast.js';
import { getArtistInfo } from './tracklist.js';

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

let activeRoot = null;
let currentPayload = null;
let playlistSubmenuOpen = false;

export function closeContextMenu() {
  if (!activeRoot) return;
  activeRoot.innerHTML = '';
  activeRoot.hidden = true;
  currentPayload = null;
  playlistSubmenuOpen = false;
}

function findTrack(trackId) {
  const { library } = store.getState();
  if (library?.tracksById instanceof Map && library.tracksById.has(Number(trackId))) {
    return library.tracksById.get(Number(trackId));
  }
  return (library?.allTracks || []).find(item => Number(item.id) === Number(trackId)) || null;
}

function clampMenuPosition(menuEl, x, y) {
  const pad = 12;
  const vw = window.innerWidth;
  const vh = window.innerHeight;
  const rect = menuEl.getBoundingClientRect();
  let left = x;
  let top = y;

  if (left + rect.width + pad > vw) {
    left = Math.max(pad, vw - rect.width - pad);
  }
  if (top + rect.height + pad > vh) {
    top = Math.max(pad, vh - rect.height - pad);
  }
  if (left < pad) left = pad;
  if (top < pad) top = pad;

  menuEl.style.left = `${Math.round(left)}px`;
  menuEl.style.top = `${Math.round(top)}px`;
}

export function initContextMenu(rootEl) {
  if (!rootEl) return;
  activeRoot = rootEl;
  rootEl.hidden = true;

  function openMenu(payload) {
    if (!payload || payload.trackId == null) return;
    const track = findTrack(payload.trackId);
    if (!track) return;

    currentPayload = {
      trackId: Number(track.id),
      playlistId: payload.playlistId ?? null,
      x: payload.x ?? 0,
      y: payload.y ?? 0
    };
    playlistSubmenuOpen = false;

    const { library } = store.getState();
    const playlists = library?.playlists || [];
    const isLiked = Number(track.is_liked) === 1;
    const titleText = track.title || track.file_name || tr('untitled', 'Untitled', 'Tanpa Judul');
    const artistRaw = track.artist || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui');
    const artistInfo = getArtistInfo(track);

    const playlistsHtml = playlists.length > 0
      ? playlists.map(pl => `
          <button type="button" class="ss-ctx-subitem" data-action="add-to-playlist" data-playlist-id="${pl.id}">
            <span class="ss-ctx-subitem-name">${escapeHtml(pl.name)}</span>
            <span class="ss-ctx-subitem-count mono">${pl.track_count ?? 0}</span>
          </button>
        `).join('')
      : `<div class="ss-ctx-empty">${escapeHtml(tr('no_playlists_yet', 'No playlists yet', 'Belum ada playlist'))}</div>`;

    rootEl.innerHTML = `
      <div class="ss-ctx-menu" role="menu" tabindex="-1">
        <div class="ss-ctx-head">
          <div class="ss-ctx-art">${renderCover(track, 'xs')}</div>
          <div class="ss-ctx-head-meta">
            <div class="ss-ctx-head-title" title="${escapeHtml(titleText)}">${escapeHtml(titleText)}</div>
            <div class="ss-ctx-head-artist" title="${escapeHtml(artistRaw)}">${escapeHtml(artistRaw)}</div>
          </div>
        </div>

        <div class="ss-ctx-group">
          <button type="button" class="ss-ctx-item" role="menuitem" data-action="play-now">
            <span class="ss-ctx-icon">${getIcon('play')}</span>
            <span>${escapeHtml(tr('ctx_play_now', 'Play Now', 'Putar Sekarang'))}</span>
          </button>
          <button type="button" class="ss-ctx-item" role="menuitem" data-action="play-next">
            <span class="ss-ctx-icon">${getIcon('next')}</span>
            <span>${escapeHtml(tr('ctx_play_next', 'Play Next', 'Putar Berikutnya'))}</span>
          </button>
          <button type="button" class="ss-ctx-item" role="menuitem" data-action="add-queue">
            <span class="ss-ctx-icon">${getIcon('queue')}</span>
            <span>${escapeHtml(tr('ctx_add_queue', 'Add to Queue', 'Tambah ke Antrean'))}</span>
          </button>
        </div>

        <div class="ss-ctx-divider"></div>

        <div class="ss-ctx-group">
          <button type="button" class="ss-ctx-item ss-ctx-item--accent" role="menuitem" data-action="start-radio">
            <span class="ss-ctx-icon">${getIcon('radio')}</span>
            <span>${escapeHtml(tr('ctx_start_radio', 'Start Song Radio', 'Mulai Song Radio'))}</span>
          </button>
          <button type="button" class="ss-ctx-item ${isLiked ? 'is-liked' : ''}" role="menuitem" data-action="toggle-like">
            <span class="ss-ctx-icon">${isLiked ? getIcon('heartFilled', getIcon('heart')) : getIcon('heart')}</span>
            <span>${escapeHtml(isLiked ? tr('ctx_unlike', 'Remove from Liked', 'Hapus dari Disukai') : tr('ctx_like', 'Like Song', 'Sukai Lagu'))}</span>
          </button>

          <button type="button" class="ss-ctx-item ss-ctx-item--expand" role="menuitem" aria-expanded="false" data-action="toggle-playlists">
            <span class="ss-ctx-icon">${getIcon('listMusic')}</span>
            <span>${escapeHtml(tr('ctx_add_playlist', 'Add to Playlist', 'Tambah ke Playlist'))}</span>
            <span class="ss-ctx-chevron">${getIcon('chevronRight')}</span>
          </button>
          <div class="ss-ctx-submenu" hidden>
            <button type="button" class="ss-ctx-subitem ss-ctx-subitem--create" data-action="create-playlist">
              <span class="ss-ctx-icon">${getIcon('plus')}</span>
              <span>${escapeHtml(tr('ctx_new_playlist', 'Create New Playlist...', 'Buat Playlist Baru...'))}</span>
            </button>
            <div class="ss-ctx-sublist">${playlistsHtml}</div>
          </div>

          ${currentPayload.playlistId != null ? `
            <button type="button" class="ss-ctx-item ss-ctx-item--danger" role="menuitem" data-action="remove-from-playlist">
              <span class="ss-ctx-icon">${getIcon('trash')}</span>
              <span>${escapeHtml(tr('ctx_remove_playlist', 'Remove from Playlist', 'Hapus dari Playlist'))}</span>
            </button>
          ` : ''}
        </div>

        <div class="ss-ctx-divider"></div>

        <div class="ss-ctx-group">
          <button type="button" class="ss-ctx-item" role="menuitem" data-action="goto-artist" data-artist="${escapeHtml(artistInfo.primary)}">
            <span class="ss-ctx-icon">${getIcon('users')}</span>
            <span>${escapeHtml(tr('ctx_goto_artist', 'Go to Artist', 'Ke Halaman Artis'))}</span>
          </button>
          ${track.album ? `
            <button type="button" class="ss-ctx-item" role="menuitem" data-action="goto-album" data-album="${escapeHtml(track.album)}" data-artist="${escapeHtml(artistInfo.primary)}">
              <span class="ss-ctx-icon">${getIcon('disc')}</span>
              <span>${escapeHtml(tr('ctx_goto_album', 'Go to Album', 'Ke Halaman Album'))}</span>
            </button>
          ` : ''}
          <button type="button" class="ss-ctx-item" role="menuitem" data-action="inspect-track">
            <span class="ss-ctx-icon">${getIcon('info')}</span>
            <span>${escapeHtml(tr('ctx_inspect', 'Inspect Track', 'Inspeksi Lagu'))}</span>
          </button>
          <button type="button" class="ss-ctx-item" role="menuitem" data-action="edit-studio">
            <span class="ss-ctx-icon">${getIcon('edit')}</span>
            <span>${escapeHtml(tr('ctx_edit_studio', 'Edit in Studio', 'Edit di Studio Mode'))}</span>
          </button>
        </div>
      </div>
    `;

    rootEl.hidden = false;
    const menuEl = rootEl.querySelector('.ss-ctx-menu');
    if (menuEl) {
      clampMenuPosition(menuEl, currentPayload.x, currentPayload.y);
      menuEl.focus({ preventScroll: true });
    }
  }

  // Delegated menu clicks
  rootEl.addEventListener('click', async (e) => {
    const btn = e.target.closest('[data-action]');
    if (!btn || !currentPayload) return;
    e.stopPropagation();

    const action = btn.dataset.action;
    const { trackId, playlistId } = currentPayload;

    if (action === 'toggle-playlists') {
      playlistSubmenuOpen = !playlistSubmenuOpen;
      const submenu = rootEl.querySelector('.ss-ctx-submenu');
      if (submenu) submenu.hidden = !playlistSubmenuOpen;
      btn.setAttribute('aria-expanded', playlistSubmenuOpen ? 'true' : 'false');
      btn.classList.toggle('is-open', playlistSubmenuOpen);
      const menuEl = rootEl.querySelector('.ss-ctx-menu');
      if (menuEl) clampMenuPosition(menuEl, parseFloat(menuEl.style.left) || currentPayload.x, parseFloat(menuEl.style.top) || currentPayload.y);
      return;
    }

    if (action === 'play-now') {
      store.emit('player:playTrack', { trackId });
      closeContextMenu();
    } else if (action === 'play-next') {
      store.emit('player:enqueue', { trackIds: [trackId], position: 'next' });
      closeContextMenu();
    } else if (action === 'add-queue') {
      store.emit('player:enqueue', { trackIds: [trackId], position: 'end' });
      closeContextMenu();
    } else if (action === 'start-radio') {
      store.emit('player:startRadio', { trackId });
      navigate('radio', { seedTrackId: trackId, fromEngine: true });
      closeContextMenu();
    } else if (action === 'toggle-like') {
      store.emit('player:toggleLike', { trackId });
      closeContextMenu();
    } else if (action === 'create-playlist') {
      closeContextMenu();
      store.emit('modal:open', { type: 'create-playlist', payload: { trackIds: [trackId] } });
    } else if (action === 'add-to-playlist') {
      const targetPlId = Number(btn.dataset.playlistId);
      closeContextMenu();
      try {
        await api.addPlaylistTracks(targetPlId, [trackId]);
        showToast(tr('toast_added_playlist', 'Added to playlist', 'Ditambahkan ke playlist'), 'ok');
        store.emit('library:refresh', { playlistsOnly: true });
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Action failed', 'Gagal memproses'), 'error');
      }
    } else if (action === 'remove-from-playlist' && playlistId != null) {
      closeContextMenu();
      try {
        await api.removePlaylistTrack(playlistId, trackId);
        showToast(tr('toast_removed_playlist', 'Removed from playlist', 'Dihapus dari playlist'), 'info');
        store.emit('playlist:changed', { playlistId });
        store.emit('library:refresh', { playlistsOnly: true });
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Action failed', 'Gagal memproses'), 'error');
      }
    } else if (action === 'goto-artist') {
      const name = btn.dataset.artist;
      closeContextMenu();
      if (name) navigate('artist', { name });
    } else if (action === 'goto-album') {
      const name = btn.dataset.album;
      const artist = btn.dataset.artist || '';
      closeContextMenu();
      if (name) navigate('album', { name, artist });
    } else if (action === 'inspect-track') {
      const ui = store.getState().ui || {};
      store.setState({ ui: { ...ui, inspectedTrackId: trackId } });
      setDrawer('inspector');
      store.emit('inspector:select', { trackId });
      closeContextMenu();
    } else if (action === 'edit-studio') {
      closeContextMenu();
      setMode('studio');
      store.emit('modal:open', { type: 'edit-track', payload: { trackId } });
    }
  });

  // Dismiss handlers
  document.addEventListener('pointerdown', (e) => {
    if (!rootEl.hidden && !rootEl.contains(e.target)) {
      closeContextMenu();
    }
  });

  document.addEventListener('keydown', (e) => {
    if (rootEl.hidden) return;
    if (e.key === 'Escape') {
      e.stopPropagation();
      closeContextMenu();
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      const items = [...rootEl.querySelectorAll('.ss-ctx-item:not([hidden]), .ss-ctx-subitem')].filter(el => el.offsetParent !== null);
      if (!items.length) return;
      const cur = items.indexOf(document.activeElement);
      const next = e.key === 'ArrowDown'
        ? (cur + 1) % items.length
        : (cur - 1 + items.length) % items.length;
      items[next].focus();
    }
  });

  window.addEventListener('resize', closeContextMenu);
  window.addEventListener('blur', closeContextMenu);

  const unsubOpen = store.on('contextMenu:open', openMenu);
  const unsubClose = store.on('contextMenu:close', closeContextMenu);
  return () => {
    unsubOpen();
    unsubClose();
    closeContextMenu();
  };
}

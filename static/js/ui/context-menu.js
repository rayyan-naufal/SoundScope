// SoundScope v3 — Floating Spotify-Style Delegated Context Menu
// Supports 6 entity types: track, playlist, mix, album, artist, and canvas (empty area).
// Viewport-clamped frosted surface, keyboard navigation, zero inline handlers.

import {
  store,
  navigate,
  navigateBack,
  navigateForward,
  setMode,
  setDrawer,
  toggleRail,
  cycleTheme
} from '../state.js';
import { api } from '../api.js';
import { escapeHtml, renderCover, parseArtists, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';
import { showToast, showConfirm } from './toast.js';
import { getArtistInfo } from './tracklist.js';
import { openShortcutsModal } from './shortcuts.js';

const COPY_ICON = `<svg class="ss-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect width="14" height="14" x="8" y="8" rx="2" ry="2"/><path d="M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2"/></svg>`;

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

function flattenSmartMixesLocal(smartMixes) {
  if (!smartMixes) return [];
  if (Array.isArray(smartMixes.all_mixes) && smartMixes.all_mixes.length > 0) {
    return smartMixes.all_mixes;
  }
  const combined = [];
  const buckets = [
    smartMixes.style_mixes,
    smartMixes.mood_mixes,
    smartMixes.decade_mixes,
    smartMixes.special_mixes
  ];
  const seen = new Set();
  for (const list of buckets) {
    if (!Array.isArray(list)) continue;
    for (const item of list) {
      if (!item || seen.has(item.id)) continue;
      seen.add(item.id);
      combined.push(item);
    }
  }
  return combined;
}

function findAlbumTracks(albumName, artistHint = '') {
  const allTracks = store.getState().library?.allTracks || [];
  const targetAlbum = String(albumName || '').trim().toLowerCase();
  const targetArtist = String(artistHint || '').trim().toLowerCase();
  if (!targetAlbum) return [];

  let matches = allTracks.filter(trk => ((trk.album || '').trim().toLowerCase() || 'unknown album') === targetAlbum);
  if (matches.length === 0) {
    matches = allTracks.filter(trk => (trk.album || '').trim().toLowerCase() === targetAlbum);
  }
  if (targetArtist && matches.length > 0) {
    const byArtist = matches.filter(trk => {
      const info = getArtistInfo(trk);
      return info.primary.toLowerCase() === targetArtist
        || (trk.album_artist || '').trim().toLowerCase() === targetArtist;
    });
    if (byArtist.length > 0) matches = byArtist;
  }
  matches.sort((a, b) =>
    (Number(a.disc_number) || 1) - (Number(b.disc_number) || 1) ||
    (Number(a.track_number) || 9999) - (Number(b.track_number) || 9999) ||
    (a.title || a.file_name || '').localeCompare(b.title || b.file_name || '')
  );
  return matches;
}

function findArtistTracks(artistName) {
  const allTracks = store.getState().library?.allTracks || [];
  const target = String(artistName || '').trim().toLowerCase();
  if (!target) return [];

  const primary = [];
  const featured = [];
  for (const trk of allTracks) {
    const info = parseArtists(trk.artist || '', trk.album_artist || '');
    if (info.primary.toLowerCase() === target) {
      primary.push(trk);
    } else if (info.all.some(a => a.toLowerCase() === target)) {
      featured.push(trk);
    }
  }
  const combined = [...primary, ...featured];
  combined.sort((a, b) =>
    (Number(b.play_count) || 0) - (Number(a.play_count) || 0) ||
    (Number(b.is_liked) || 0) - (Number(a.is_liked) || 0) ||
    (a.title || a.file_name || '').localeCompare(b.title || b.file_name || '')
  );
  return combined;
}

async function copyTextToClipboard(text) {
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch (_) {}

  try {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.setAttribute('readonly', '');
    ta.style.position = 'fixed';
    ta.style.top = '-9999px';
    ta.style.left = '-9999px';
    document.body.appendChild(ta);
    ta.select();
    const ok = document.execCommand('copy');
    ta.remove();
    return ok;
  } catch (_) {
    return false;
  }
}

function renderPlaylistSubmenuHtml(playlists) {
  const listHtml = playlists.length > 0
    ? playlists.map(pl => `
        <button type="button" class="ss-ctx-subitem" data-action="add-to-playlist" data-playlist-id="${pl.id}">
          <span class="ss-ctx-subitem-name">${escapeHtml(pl.name)}</span>
          <span class="ss-ctx-subitem-count mono">${pl.track_count ?? 0}</span>
        </button>
      `).join('')
    : `<div class="ss-ctx-empty">${escapeHtml(tr('no_playlists_yet', 'No playlists yet', 'Belum ada playlist'))}</div>`;

  return `
    <div class="ss-ctx-submenu" hidden>
      <button type="button" class="ss-ctx-subitem ss-ctx-subitem--create" data-action="create-playlist">
        <span class="ss-ctx-icon">${getIcon('plus')}</span>
        <span>${escapeHtml(tr('ctx_new_playlist', 'Create New Playlist...', 'Buat Playlist Baru...'))}</span>
      </button>
      <div class="ss-ctx-sublist">${listHtml}</div>
    </div>
  `;
}

function menuItemHtml({ action, icon, label, accent = false, danger = false, liked = false, disabled = false, shortcut = '', extraAttrs = '' }) {
  const cls = [
    'ss-ctx-item',
    accent ? 'ss-ctx-item--accent' : '',
    danger ? 'ss-ctx-item--danger' : '',
    liked ? 'is-liked' : ''
  ].filter(Boolean).join(' ');
  return `
    <button type="button" class="${cls}" role="menuitem" data-action="${escapeHtml(action)}" ${disabled ? 'disabled' : ''} ${extraAttrs}>
      <span class="ss-ctx-icon">${icon}</span>
      <span class="ss-ctx-item-label">${escapeHtml(label)}</span>
      ${shortcut ? `<span class="ss-ctx-shortcut">${escapeHtml(shortcut)}</span>` : ''}
    </button>
  `;
}

function clampMenuPosition(menuEl, x, y) {
  const pad = 12;
  const vw = window.innerWidth;
  const vh = window.innerHeight;
  const rect = menuEl.getBoundingClientRect();
  const width = menuEl.offsetWidth || rect.width;
  const height = menuEl.offsetHeight || rect.height;
  let left = x;
  let top = y;

  if (left + width + pad > vw) {
    left = Math.max(pad, vw - width - pad);
  }
  if (top + height + pad > vh) {
    top = Math.max(pad, vh - height - pad);
  }
  if (left < pad) left = pad;
  if (top < pad) top = pad;

  menuEl.style.left = `${Math.round(left)}px`;
  menuEl.style.top = `${Math.round(top)}px`;
}

function getThemeIconAndName() {
  const theme = store.getState().ui?.theme || 'obsidian';
  if (theme === 'light') return { icon: getIcon('sun'), label: tr('theme_light', 'Light Studio', 'Light Studio') };
  if (theme === 'oled') return { icon: getIcon('contrast'), label: tr('theme_oled', 'Midnight OLED', 'Midnight OLED') };
  return { icon: getIcon('moon'), label: tr('theme_obsidian', 'Obsidian', 'Obsidian') };
}

export function initContextMenu(rootEl) {
  if (!rootEl) return;
  activeRoot = rootEl;
  rootEl.hidden = true;

  function renderAndShow(html, x, y) {
    rootEl.innerHTML = `<div class="ss-ctx-menu" role="menu" tabindex="-1">${html}</div>`;
    rootEl.hidden = false;
    const menuEl = rootEl.querySelector('.ss-ctx-menu');
    if (menuEl) {
      clampMenuPosition(menuEl, x, y);
      menuEl.focus({ preventScroll: true });
    }
  }

  function openTrackMenu(payload) {
    const track = findTrack(payload.trackId);
    if (!track) return;

    currentPayload = {
      type: 'track',
      trackId: Number(track.id),
      playlistId: payload.playlistId ?? null,
      trackIds: [Number(track.id)],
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

    const html = `
      <div class="ss-ctx-head">
        <div class="ss-ctx-art">${renderCover(track, 'xs')}</div>
        <div class="ss-ctx-head-meta">
          <div class="ss-ctx-head-title" title="${escapeHtml(titleText)}">${escapeHtml(titleText)}</div>
          <div class="ss-ctx-head-artist" title="${escapeHtml(artistRaw)}">${escapeHtml(artistRaw)}</div>
        </div>
      </div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'play-now', icon: getIcon('play'), label: tr('ctx_play_now', 'Play Now', 'Putar Sekarang') })}
        ${menuItemHtml({ action: 'play-next', icon: getIcon('next'), label: tr('ctx_play_next', 'Play Next', 'Putar Berikutnya') })}
        ${menuItemHtml({ action: 'add-queue', icon: getIcon('queue'), label: tr('ctx_add_queue', 'Add to Queue', 'Tambah ke Antrean') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'start-radio', icon: getIcon('radio'), label: tr('ctx_start_radio', 'Start Song Radio', 'Mulai Song Radio'), accent: true })}
        ${menuItemHtml({
          action: 'toggle-like',
          icon: isLiked ? getIcon('heartFilled', getIcon('heart')) : getIcon('heart'),
          label: isLiked ? tr('ctx_unlike', 'Remove from Liked', 'Hapus dari Disukai') : tr('ctx_like', 'Like Song', 'Sukai Lagu'),
          liked: isLiked
        })}

        <button type="button" class="ss-ctx-item ss-ctx-item--expand" role="menuitem" aria-expanded="false" data-action="toggle-playlists">
          <span class="ss-ctx-icon">${getIcon('listMusic')}</span>
          <span class="ss-ctx-item-label">${escapeHtml(tr('ctx_add_playlist', 'Add to Playlist', 'Tambah ke Playlist'))}</span>
          <span class="ss-ctx-chevron">${getIcon('chevronRight')}</span>
        </button>
        ${renderPlaylistSubmenuHtml(playlists)}

        ${currentPayload.playlistId != null
          ? menuItemHtml({ action: 'remove-from-playlist', icon: getIcon('trash'), label: tr('ctx_remove_playlist', 'Remove from Playlist', 'Hapus dari Playlist'), danger: true })
          : ''}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({
          action: 'goto-artist',
          icon: getIcon('users'),
          label: tr('ctx_go_artist', 'Go to Artist', 'Buka Artis'),
          extraAttrs: `data-artist="${escapeHtml(artistInfo.primary)}"`
        })}
        ${track.album ? menuItemHtml({
          action: 'goto-album',
          icon: getIcon('disc'),
          label: tr('ctx_go_album', 'Go to Album', 'Buka Album'),
          extraAttrs: `data-album="${escapeHtml(track.album)}" data-artist="${escapeHtml(artistInfo.primary)}"`
        }) : ''}
        ${menuItemHtml({ action: 'copy-track', icon: COPY_ICON, label: tr('ctx_copy_track', 'Copy "Artist - Title"', 'Salin "Artis - Judul"') })}
        ${menuItemHtml({ action: 'inspect-track', icon: getIcon('info'), label: tr('ctx_inspect', 'Track Inspector', 'Inspektor Lagu') })}
        ${menuItemHtml({ action: 'edit-studio', icon: getIcon('edit'), label: tr('ctx_edit_studio', 'Edit in Studio', 'Edit di Studio') })}
      </div>
    `;
    renderAndShow(html, currentPayload.x, currentPayload.y);
  }

  function openPlaylistMenu(payload) {
    const playlistId = Number(payload.playlistId);
    const { library } = store.getState();
    const playlist = payload.playlist || (library?.playlists || []).find(p => Number(p.id) === playlistId);
    if (!playlist) return;

    currentPayload = {
      type: 'playlist',
      playlistId,
      playlist,
      x: payload.x ?? 0,
      y: payload.y ?? 0
    };

    const previewTrack = playlist.preview_track_id && library?.tracksById instanceof Map
      ? library.tracksById.get(Number(playlist.preview_track_id))
      : null;
    const count = playlist.track_count ?? (Array.isArray(playlist.tracks) ? playlist.tracks.length : 0);

    const html = `
      <div class="ss-ctx-head">
        ${previewTrack
          ? `<div class="ss-ctx-art">${renderCover(previewTrack, 'xs')}</div>`
          : `<div class="ss-ctx-head-icon">${getIcon('listMusic')}</div>`}
        <div class="ss-ctx-head-meta">
          <div class="ss-ctx-head-title" title="${escapeHtml(playlist.name)}">${escapeHtml(playlist.name)}</div>
          <div class="ss-ctx-head-artist">${count} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
        </div>
      </div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'playlist-play', icon: getIcon('play'), label: tr('ctx_play_playlist', 'Play Playlist', 'Putar Playlist') })}
        ${menuItemHtml({ action: 'playlist-shuffle', icon: getIcon('shuffle'), label: tr('ctx_shuffle_play', 'Shuffle Play', 'Putar Acak') })}
        ${menuItemHtml({ action: 'playlist-queue', icon: getIcon('queue'), label: tr('ctx_add_queue', 'Add to Queue', 'Tambah ke Antrean') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'playlist-rename', icon: getIcon('edit'), label: tr('ctx_rename_playlist', 'Rename / Edit Details', 'Ubah Nama / Detail') })}
        ${menuItemHtml({ action: 'playlist-open', icon: getIcon('externalLink'), label: tr('ctx_open_playlist', 'Open Playlist', 'Buka Playlist') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'playlist-delete', icon: getIcon('trash'), label: tr('ctx_delete_playlist', 'Delete Playlist', 'Hapus Playlist'), danger: true })}
      </div>
    `;
    renderAndShow(html, currentPayload.x, currentPayload.y);
  }

  function openMixMenu(payload) {
    const mixId = payload.mixId;
    const { library } = store.getState();
    const mixes = flattenSmartMixesLocal(library?.smartMixes);
    const mix = payload.mix || mixes.find(m => String(m.id) === String(mixId));
    if (!mix) return;

    currentPayload = {
      type: 'mix',
      mixId: mix.id,
      mix,
      x: payload.x ?? 0,
      y: payload.y ?? 0
    };

    const count = mix.track_count ?? mix.track_ids?.length ?? mix.tracks?.length ?? 0;

    const html = `
      <div class="ss-ctx-head">
        <div class="ss-ctx-head-icon">${getIcon('sparkles')}</div>
        <div class="ss-ctx-head-meta">
          <div class="ss-ctx-head-title" title="${escapeHtml(mix.name)}">${escapeHtml(mix.name)}</div>
          <div class="ss-ctx-head-artist">${escapeHtml(mix.badge || mix.category || 'Smart Mix')} · ${count} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
        </div>
      </div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'mix-play', icon: getIcon('play'), label: tr('ctx_play_mix', 'Play Mix', 'Putar Mix') })}
        ${menuItemHtml({ action: 'mix-shuffle', icon: getIcon('shuffle'), label: tr('ctx_shuffle_play', 'Shuffle Play', 'Putar Acak') })}
        ${menuItemHtml({ action: 'mix-queue', icon: getIcon('queue'), label: tr('ctx_add_queue', 'Add to Queue', 'Tambah ke Antrean') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'mix-save-playlist', icon: getIcon('save'), label: tr('ctx_save_playlist', 'Save as Playlist', 'Simpan sebagai Playlist'), accent: true })}
        ${menuItemHtml({ action: 'mix-open', icon: getIcon('externalLink'), label: tr('ctx_open_mix', 'Open Mix', 'Buka Mix') })}
      </div>
    `;
    renderAndShow(html, currentPayload.x, currentPayload.y);
  }

  function openAlbumMenu(payload) {
    const albumName = payload.albumName || payload.name || '';
    const artistName = payload.artistName || payload.artist || '';
    const tracks = findAlbumTracks(albumName, artistName);
    if (!albumName || tracks.length === 0) return;

    const resolvedArtist = artistName || getArtistInfo(tracks[0]).primary;
    const coverTrack = tracks.find(x => Number(x.has_cover) === 1) || tracks[0];
    const playlists = store.getState().library?.playlists || [];

    currentPayload = {
      type: 'album',
      albumName,
      artistName: resolvedArtist,
      trackIds: tracks.map(x => x.id),
      x: payload.x ?? 0,
      y: payload.y ?? 0
    };
    playlistSubmenuOpen = false;

    const html = `
      <div class="ss-ctx-head">
        <div class="ss-ctx-art">${renderCover(coverTrack, 'xs')}</div>
        <div class="ss-ctx-head-meta">
          <div class="ss-ctx-head-title" title="${escapeHtml(albumName)}">${escapeHtml(albumName)}</div>
          <div class="ss-ctx-head-artist" title="${escapeHtml(resolvedArtist)}">${escapeHtml(resolvedArtist)} · ${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
        </div>
      </div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'album-play', icon: getIcon('play'), label: tr('ctx_play_album', 'Play Album', 'Putar Album') })}
        ${menuItemHtml({ action: 'album-shuffle', icon: getIcon('shuffle'), label: tr('ctx_shuffle_play', 'Shuffle Play', 'Putar Acak') })}
        ${menuItemHtml({ action: 'album-queue', icon: getIcon('queue'), label: tr('ctx_add_queue', 'Add to Queue', 'Tambah ke Antrean') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        <button type="button" class="ss-ctx-item ss-ctx-item--expand" role="menuitem" aria-expanded="false" data-action="toggle-playlists">
          <span class="ss-ctx-icon">${getIcon('listMusic')}</span>
          <span class="ss-ctx-item-label">${escapeHtml(tr('ctx_add_album_playlist', 'Add Album to Playlist', 'Tambah Album ke Playlist'))}</span>
          <span class="ss-ctx-chevron">${getIcon('chevronRight')}</span>
        </button>
        ${renderPlaylistSubmenuHtml(playlists)}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({
          action: 'goto-artist',
          icon: getIcon('users'),
          label: tr('ctx_go_artist', 'Go to Artist', 'Buka Artis'),
          extraAttrs: `data-artist="${escapeHtml(resolvedArtist)}"`
        })}
        ${menuItemHtml({ action: 'album-open', icon: getIcon('disc'), label: tr('ctx_open_album', 'Open Album', 'Buka Album') })}
      </div>
    `;
    renderAndShow(html, currentPayload.x, currentPayload.y);
  }

  function openArtistMenu(payload) {
    const artistName = payload.artistName || payload.name || '';
    const tracks = findArtistTracks(artistName);
    if (!artistName || tracks.length === 0) return;

    const coverTrack = tracks.find(x => Number(x.has_cover) === 1) || tracks[0];
    currentPayload = {
      type: 'artist',
      artistName,
      trackIds: tracks.map(x => x.id),
      topTrackId: tracks[0].id,
      x: payload.x ?? 0,
      y: payload.y ?? 0
    };

    const html = `
      <div class="ss-ctx-head">
        <div class="ss-ctx-art ss-cover--round">${renderCover(coverTrack, 'xs')}</div>
        <div class="ss-ctx-head-meta">
          <div class="ss-ctx-head-title" title="${escapeHtml(artistName)}">${escapeHtml(artistName)}</div>
          <div class="ss-ctx-head-artist">${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
        </div>
      </div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'artist-play', icon: getIcon('play'), label: tr('ctx_play_artist', 'Play Artist', 'Putar Artis') })}
        ${menuItemHtml({ action: 'artist-shuffle', icon: getIcon('shuffle'), label: tr('ctx_shuffle_play', 'Shuffle Play', 'Putar Acak') })}
        ${menuItemHtml({ action: 'artist-queue', icon: getIcon('queue'), label: tr('ctx_add_queue', 'Add to Queue', 'Tambah ke Antrean') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'artist-radio', icon: getIcon('radio'), label: tr('ctx_artist_radio', 'Start Artist Radio', 'Mulai Radio Artis'), accent: true })}
        ${menuItemHtml({ action: 'artist-open', icon: getIcon('users'), label: tr('ctx_open_artist', 'Open Artist', 'Buka Artis') })}
      </div>
    `;
    renderAndShow(html, currentPayload.x, currentPayload.y);
  }

  function openCanvasMenu(payload) {
    const view = store.getState().view || { history: [], historyIndex: 0 };
    const canBack = (view.historyIndex || 0) > 0;
    const canFwd = Array.isArray(view.history) && (view.historyIndex || 0) < view.history.length - 1;
    const themeMeta = getThemeIconAndName();

    currentPayload = {
      type: 'canvas',
      x: payload.x ?? 0,
      y: payload.y ?? 0
    };

    const html = `
      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'nav-back', icon: getIcon('chevronLeft'), label: tr('nav_back', 'Back', 'Kembali'), disabled: !canBack, shortcut: 'Alt+←' })}
        ${menuItemHtml({ action: 'nav-fwd', icon: getIcon('chevronRight'), label: tr('nav_forward', 'Forward', 'Maju'), disabled: !canFwd, shortcut: 'Alt+→' })}
        ${menuItemHtml({ action: 'reload-library', icon: getIcon('refresh'), label: tr('ctx_reload_library', 'Reload Library', 'Muat Ulang Pustaka') })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'toggle-sidebar', icon: getIcon('panelLeft'), label: tr('ctx_toggle_sidebar', 'Toggle Sidebar', 'Tampilkan/Sembunyikan Sidebar'), shortcut: 'Ctrl+B' })}
        ${menuItemHtml({ action: 'cycle-theme', icon: themeMeta.icon, label: `${tr('ctx_cycle_theme', 'Cycle Theme', 'Ganti Tema')} (${themeMeta.label})` })}
      </div>

      <div class="ss-ctx-divider"></div>

      <div class="ss-ctx-group">
        ${menuItemHtml({ action: 'open-settings', icon: getIcon('settings'), label: tr('ctx_settings', 'Settings', 'Pengaturan') })}
        ${menuItemHtml({ action: 'open-shortcuts', icon: getIcon('keyboard'), label: tr('ctx_shortcuts', 'Keyboard Shortcuts', 'Pintasan Keyboard'), shortcut: '?' })}
      </div>
    `;
    renderAndShow(html, currentPayload.x, currentPayload.y);
  }

  function openMenu(payload) {
    if (!payload) return;
    const type = payload.type || (payload.trackId != null ? 'track' : 'canvas');
    if (type === 'track') openTrackMenu(payload);
    else if (type === 'playlist') openPlaylistMenu(payload);
    else if (type === 'mix') openMixMenu(payload);
    else if (type === 'album') openAlbumMenu(payload);
    else if (type === 'artist') openArtistMenu(payload);
    else openCanvasMenu(payload);
  }

  async function resolvePlaylistTrackIds(playlistId) {
    const pl = await api.getPlaylist(playlistId);
    const tracks = Array.isArray(pl?.tracks) ? pl.tracks : (Array.isArray(pl?.playlist?.tracks) ? pl.playlist.tracks : []);
    return { name: pl?.name || pl?.playlist?.name || 'Playlist', ids: tracks.map(x => x.id) };
  }

  async function resolveMixTrackIds(mix) {
    let ids = Array.isArray(mix?.track_ids) && mix.track_ids.length
      ? mix.track_ids
      : (Array.isArray(mix?.tracks) ? mix.tracks.map(x => x.id) : []);
    if (ids.length === 0 && mix?.id != null) {
      const res = await api.getSmartMix(mix.id);
      if (Array.isArray(res?.tracks)) {
        ids = res.tracks.map(x => x.id);
      }
    }
    return ids;
  }

  // Delegated menu clicks
  rootEl.addEventListener('click', async (e) => {
    const btn = e.target.closest('[data-action]');
    if (!btn || btn.disabled || !currentPayload) return;
    e.stopPropagation();

    const action = btn.dataset.action;
    const payload = currentPayload;

    if (action === 'toggle-playlists') {
      playlistSubmenuOpen = !playlistSubmenuOpen;
      const submenu = rootEl.querySelector('.ss-ctx-submenu');
      if (submenu) submenu.hidden = !playlistSubmenuOpen;
      btn.setAttribute('aria-expanded', playlistSubmenuOpen ? 'true' : 'false');
      btn.classList.toggle('is-open', playlistSubmenuOpen);
      const menuEl = rootEl.querySelector('.ss-ctx-menu');
      if (menuEl) {
        clampMenuPosition(
          menuEl,
          parseFloat(menuEl.style.left) || payload.x,
          parseFloat(menuEl.style.top) || payload.y
        );
      }
      return;
    }

    // Track actions
    if (action === 'play-now') {
      store.emit('player:playTrack', { trackId: payload.trackId });
      closeContextMenu();
    } else if (action === 'play-next') {
      store.emit('player:enqueue', { trackIds: [payload.trackId], position: 'next' });
      closeContextMenu();
    } else if (action === 'add-queue') {
      store.emit('player:enqueue', { trackIds: [payload.trackId], position: 'end' });
      closeContextMenu();
    } else if (action === 'start-radio') {
      store.emit('player:startRadio', { trackId: payload.trackId });
      navigate('radio', { seedTrackId: payload.trackId, fromEngine: true });
      closeContextMenu();
    } else if (action === 'toggle-like') {
      store.emit('player:toggleLike', { trackId: payload.trackId });
      closeContextMenu();
    } else if (action === 'create-playlist') {
      const trackIds = Array.isArray(payload.trackIds) ? payload.trackIds : [];
      closeContextMenu();
      store.emit('modal:open', { type: 'create-playlist', payload: { trackIds } });
    } else if (action === 'add-to-playlist') {
      const targetPlId = Number(btn.dataset.playlistId);
      const trackIds = Array.isArray(payload.trackIds) ? payload.trackIds : [];
      closeContextMenu();
      if (!trackIds.length) return;
      try {
        await api.addPlaylistTracks(targetPlId, trackIds);
        showToast(
          trackIds.length > 1
            ? tr('toast_added_n_playlist', 'Added {n} tracks to playlist', 'Menambahkan {n} lagu ke playlist', { n: trackIds.length })
            : tr('toast_added_playlist', 'Added to playlist', 'Ditambahkan ke playlist'),
          'ok'
        );
        store.emit('library:refresh', { playlistsOnly: true });
        store.emit('playlist:changed', { playlistId: targetPlId });
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Action failed', 'Gagal memproses'), 'error');
      }
    } else if (action === 'remove-from-playlist' && payload.playlistId != null) {
      closeContextMenu();
      try {
        await api.removePlaylistTrack(payload.playlistId, payload.trackId);
        showToast(tr('toast_removed_playlist', 'Removed from playlist', 'Dihapus dari playlist'), 'info');
        store.emit('playlist:changed', { playlistId: payload.playlistId });
        store.emit('library:refresh', { playlistsOnly: true });
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Action failed', 'Gagal memproses'), 'error');
      }
    } else if (action === 'copy-track') {
      const track = findTrack(payload.trackId);
      closeContextMenu();
      if (!track) return;
      const title = track.title || track.file_name || 'Untitled';
      const text = track.artist ? `${track.artist} - ${title}` : title;
      const ok = await copyTextToClipboard(text);
      if (ok) {
        showToast(`${tr('ctx_copied_clipboard', 'Copied to clipboard', 'Disalin ke clipboard')}: ${text}`, 'ok', 2200);
      } else {
        showToast(tr('toast_error', 'Could not copy text', 'Gagal menyalin teks'), 'error');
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
      store.setState({ ui: { ...ui, inspectedTrackId: payload.trackId } });
      setDrawer('inspector');
      store.emit('inspector:select', { trackId: payload.trackId });
      closeContextMenu();
    } else if (action === 'edit-studio') {
      closeContextMenu();
      setMode('studio');
      store.emit('modal:open', { type: 'edit-track', payload: { trackId: payload.trackId } });
    }

    // Playlist actions
    else if (action === 'playlist-play' || action === 'playlist-shuffle' || action === 'playlist-queue') {
      const pid = payload.playlistId;
      closeContextMenu();
      try {
        const { name, ids } = await resolvePlaylistTrackIds(pid);
        if (!ids.length) {
          showToast(tr('playlist_empty_toast', 'Playlist is empty', 'Playlist masih kosong'), 'info');
          return;
        }
        if (action === 'playlist-queue') {
          store.emit('player:enqueue', { trackIds: ids, position: 'end' });
        } else {
          store.emit('player:playList', {
            trackIds: ids,
            startIndex: 0,
            shuffle: action === 'playlist-shuffle',
            contextLabel: name
          });
        }
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not load playlist', 'Gagal memuat playlist'), 'error');
      }
    } else if (action === 'playlist-rename') {
      const playlist = payload.playlist;
      closeContextMenu();
      store.emit('modal:open', { type: 'rename-playlist', payload: { playlist } });
    } else if (action === 'playlist-open') {
      const pid = payload.playlistId;
      closeContextMenu();
      navigate('playlist', { id: pid });
    } else if (action === 'playlist-delete') {
      const playlist = payload.playlist;
      const pid = payload.playlistId;
      closeContextMenu();
      const confirmed = await showConfirm({
        title: tr('delete_playlist_title', 'Delete Playlist', 'Hapus Playlist'),
        message: tr('delete_playlist_msg', 'Delete "{name}"? Your audio files on disk will not be affected.', 'Hapus "{name}"? File audio di komputer tidak akan dihapus.', { name: playlist?.name || 'Playlist' }),
        confirmText: tr('delete', 'Delete', 'Hapus'),
        danger: true
      });
      if (!confirmed) return;
      try {
        await api.deletePlaylist(pid);
        const updated = await api.getPlaylists().catch(() => null);
        if (Array.isArray(updated)) {
          store.setState({ library: { playlists: updated } });
        } else {
          store.emit('library:refresh', { playlistsOnly: true });
        }
        showToast(tr('playlist_deleted', 'Playlist deleted', 'Playlist dihapus'), 'info');
        const view = store.getState().view;
        if (view?.name === 'playlist' && Number(view.params?.id) === Number(pid)) {
          navigate('mixes');
        }
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not delete playlist', 'Gagal menghapus playlist'), 'error');
      }
    }

    // Smart Mix actions
    else if (action === 'mix-play' || action === 'mix-shuffle' || action === 'mix-queue') {
      const mix = payload.mix;
      closeContextMenu();
      try {
        const ids = await resolveMixTrackIds(mix);
        if (!ids.length) {
          showToast(tr('mix_empty_toast', 'Smart Mix has no tracks', 'Smart Mix tidak berisi lagu'), 'info');
          return;
        }
        if (action === 'mix-queue') {
          store.emit('player:enqueue', { trackIds: ids, position: 'end' });
        } else {
          store.emit('player:playList', {
            trackIds: ids,
            startIndex: 0,
            shuffle: action === 'mix-shuffle',
            contextLabel: mix.name
          });
        }
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not load Smart Mix', 'Gagal memuat Smart Mix'), 'error');
      }
    } else if (action === 'mix-save-playlist') {
      const mix = payload.mix;
      closeContextMenu();
      try {
        const ids = await resolveMixTrackIds(mix);
        if (!ids.length) {
          showToast(tr('mix_empty_toast', 'Smart Mix has no tracks', 'Smart Mix tidak berisi lagu'), 'info');
          return;
        }
        const created = await api.createPlaylist(mix.name, mix.description || mix.subtitle || '');
        const newId = created?.id ?? created?.playlist?.id;
        if (!newId) throw new Error('Failed to create playlist');
        await api.addPlaylistTracks(newId, ids);
        const updated = await api.getPlaylists().catch(() => null);
        if (Array.isArray(updated)) {
          store.setState({ library: { playlists: updated } });
        } else {
          store.emit('library:refresh', { playlistsOnly: true });
        }
        showToast(tr('toast_saved_playlist', 'Saved "{name}" to Playlists', 'Disimpan "{name}" ke Playlist', { name: mix.name }), 'ok');
        navigate('playlist', { id: newId });
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not save playlist', 'Gagal menyimpan playlist'), 'error');
      }
    } else if (action === 'mix-open') {
      const mix = payload.mix;
      closeContextMenu();
      navigate('mix-detail', { id: mix.id, mixId: mix.id, name: mix.name });
    }

    // Album actions
    else if (action === 'album-play') {
      store.emit('player:playList', { trackIds: payload.trackIds, startIndex: 0, contextLabel: payload.albumName });
      closeContextMenu();
    } else if (action === 'album-shuffle') {
      store.emit('player:playList', { trackIds: payload.trackIds, shuffle: true, contextLabel: payload.albumName });
      closeContextMenu();
    } else if (action === 'album-queue') {
      store.emit('player:enqueue', { trackIds: payload.trackIds, position: 'end' });
      closeContextMenu();
    } else if (action === 'album-open') {
      const { albumName, artistName } = payload;
      closeContextMenu();
      navigate('album', { name: albumName, artist: artistName });
    }

    // Artist actions
    else if (action === 'artist-play') {
      store.emit('player:playList', { trackIds: payload.trackIds, startIndex: 0, contextLabel: payload.artistName });
      closeContextMenu();
    } else if (action === 'artist-shuffle') {
      store.emit('player:playList', { trackIds: payload.trackIds, shuffle: true, contextLabel: payload.artistName });
      closeContextMenu();
    } else if (action === 'artist-queue') {
      store.emit('player:enqueue', { trackIds: payload.trackIds, position: 'end' });
      closeContextMenu();
    } else if (action === 'artist-radio') {
      const seedId = payload.topTrackId;
      closeContextMenu();
      if (seedId != null) {
        store.emit('player:startRadio', { trackId: seedId });
        navigate('radio', { seedTrackId: seedId, fromEngine: true });
      }
    } else if (action === 'artist-open') {
      const name = payload.artistName;
      closeContextMenu();
      navigate('artist', { name });
    }

    // Canvas (empty area) actions
    else if (action === 'nav-back') {
      closeContextMenu();
      navigateBack();
    } else if (action === 'nav-fwd') {
      closeContextMenu();
      navigateForward();
    } else if (action === 'reload-library') {
      closeContextMenu();
      store.emit('library:refresh');
      showToast(tr('ctx_reload_library', 'Reloading library...', 'Memuat ulang pustaka...'), 'info', 1800);
    } else if (action === 'toggle-sidebar') {
      closeContextMenu();
      toggleRail();
    } else if (action === 'cycle-theme') {
      closeContextMenu();
      cycleTheme();
    } else if (action === 'open-settings') {
      closeContextMenu();
      store.emit('modal:open', { type: 'settings' });
    } else if (action === 'open-shortcuts') {
      closeContextMenu();
      openShortcutsModal();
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
      e.preventDefault();
      e.stopImmediatePropagation();
      closeContextMenu();
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      e.stopImmediatePropagation();
      const items = [...rootEl.querySelectorAll('.ss-ctx-item:not([hidden]):not(:disabled), .ss-ctx-subitem')]
        .filter(el => el.offsetParent !== null);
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

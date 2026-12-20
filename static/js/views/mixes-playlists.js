// SoundScope v3 — Liked Songs, Smart Mixes Catalog/Detail, Song Radio & Custom Playlists
// Supports playlist CRUD, M3U export, drag-to-reorder persistence, and Save-Mix-as-Playlist.

import { store, navigate } from '../state.js';
import { api } from '../api.js';
import { escapeHtml, formatDurationLong, debounce, renderCover, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';
import { showToast, showConfirm } from '../ui/toast.js';
import { createTracklist } from '../ui/tracklist.js';
import { flattenSmartMixes, buildMixCardHtml, buildCoverMosaicHtml, resolveMixPreviewTracks } from './home.js';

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

async function saveTracksAsNewPlaylist(name, description, trackIds) {
  if (!trackIds || trackIds.length === 0) return;
  try {
    // api.createPlaylist expects positional (name, description)
    const created = await api.createPlaylist(name, description || '');
    const newId = created?.id ?? created?.playlist?.id;
    if (!newId) throw new Error('Failed to create playlist');
    await api.addPlaylistTracks(newId, trackIds);
    const updatedPlaylists = await api.getPlaylists().catch(() => null);
    if (Array.isArray(updatedPlaylists)) {
      store.setState({ library: { playlists: updatedPlaylists } });
    } else {
      store.emit('library:refresh', { playlistsOnly: true });
    }
    showToast(tr('toast_saved_playlist', 'Saved "{name}" to Playlists', 'Disimpan "{name}" ke Playlist', { name }), 'ok');
    navigate('playlist', { id: newId });
  } catch (err) {
    showToast(err?.message || tr('toast_error', 'Could not save playlist', 'Gagal menyimpan playlist'), 'error');
  }
}

function triggerM3uDownloadFromTracks(filename, tracks) {
  const lines = ['#EXTM3U'];
  for (const trk of tracks) {
    const dur = Math.round(Number(trk.duration) || -1);
    const label = `${trk.artist || 'Unknown'} - ${trk.title || trk.file_name}`;
    lines.push(`#EXTINF:${dur},${label}`);
    lines.push(trk.file_path || trk.file_name || '');
  }
  const blob = new Blob([lines.join('\n')], { type: 'audio/x-mpegurl;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// =========================================================================
// 1. LIKED SONGS HERO VIEW
// =========================================================================
export function renderLikedView(viewportEl) {
  let filterText = '';
  let tlHandle = null;

  function getLikedTracks() {
    const all = store.getState().library.allTracks || [];
    const liked = all.filter(x => Number(x.is_liked) === 1);
    const q = filterText.trim().toLowerCase();
    if (!q) return liked;
    return liked.filter(x =>
      (x.title || '').toLowerCase().includes(q) ||
      (x.artist || '').toLowerCase().includes(q) ||
      (x.album || '').toLowerCase().includes(q)
    );
  }

  const initialLiked = getLikedTracks();
  const totalDur = initialLiked.reduce((a, b) => a + (Number(b.duration) || 0), 0);

  viewportEl.innerHTML = `
    <div class="ss-view ss-detail ss-liked-view">
      <section class="ss-detail-hero ss-detail-hero--liked">
        <div class="ss-hero-emblem ss-hero-emblem--rose">
          ${getIcon('heartFilled', getIcon('heart'))}
        </div>
        <div class="ss-detail-meta">
          <div class="ss-hero-eyebrow ss-mono">${escapeHtml(tr('eyebrow_collection', 'COLLECTION', 'KOLEKSI'))}</div>
          <h1 class="ss-detail-title">${escapeHtml(tr('nav_liked', 'Liked Songs', 'Lagu Disukai'))}</h1>
          <div class="ss-detail-byline ss-mono" id="ssLikedSummary">
            <span>${initialLiked.length.toLocaleString()} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span>
            <span class="ss-dot">·</span>
            <span>${escapeHtml(formatDurationLong(totalDur))}</span>
          </div>
          <div class="ss-hero-actions">
            <button type="button" class="ss-btn ss-btn--primary" data-action="play-liked" ${initialLiked.length ? '' : 'disabled'}>
              ${getIcon('play')}<span>${escapeHtml(tr('play', 'Play', 'Putar'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="shuffle-liked" ${initialLiked.length ? '' : 'disabled'}>
              ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="export-m3u" ${initialLiked.length ? '' : 'disabled'}>
              ${getIcon('download')}<span>${escapeHtml(tr('export_m3u', 'Export .m3u', 'Ekspor .m3u'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="sync-likes">
              ${getIcon('refresh')}<span>${escapeHtml(tr('sync_likes', 'Sync Likes', 'Sinkronisasi'))}</span>
            </button>
          </div>
        </div>
      </section>

      <div class="ss-filter-bar ss-filter-bar--compact">
        <div class="ss-filter-search">
          <span class="ss-filter-search-icon">${getIcon('search')}</span>
          <input type="text" id="ssLikedFilterInput" class="ss-input ss-filter-input"
                 placeholder="${escapeHtml(tr('liked_filter_ph', 'Filter liked songs...', 'Filter lagu yang disukai...'))}">
        </div>
      </div>

      <section class="ss-detail-tracks" id="ssLikedTracklist"></section>
    </div>
  `;

  const tlEl = viewportEl.querySelector('#ssLikedTracklist');
  const summaryEl = viewportEl.querySelector('#ssLikedSummary');
  const filterInput = viewportEl.querySelector('#ssLikedFilterInput');

  function refreshList() {
    const list = getLikedTracks();
    const dur = list.reduce((a, b) => a + (Number(b.duration) || 0), 0);
    if (summaryEl) {
      summaryEl.innerHTML = `<span>${list.length.toLocaleString()} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span><span class="ss-dot">·</span><span>${escapeHtml(formatDurationLong(dur))}</span>`;
    }
    viewportEl.querySelectorAll('[data-action="play-liked"], [data-action="shuffle-liked"], [data-action="export-m3u"]').forEach(b => {
      b.disabled = list.length === 0;
    });

    if (!tlHandle) {
      tlHandle = createTracklist(tlEl, {
        tracks: list,
        contextLabel: tr('nav_liked', 'Liked Songs', 'Lagu Disukai'),
        emptyTitle: tr('liked_empty_title', 'No liked songs yet', 'Belum ada lagu yang disukai'),
        emptyDesc: tr('liked_empty_desc', 'Tap the heart on any track or press H while listening to build your favorites.', 'Tekan ikon hati pada lagu mana pun atau tekan H saat memutar untuk menyimpannya di sini.'),
        emptyActionLabel: tr('browse_library', 'Browse Library', 'Jelajahi Pustaka'),
        onEmptyAction: () => navigate('library', { tab: 'tracks' })
      });
    } else {
      tlHandle.update(list);
    }
  }

  const onFilterDeb = debounce((v) => { filterText = v; refreshList(); }, 120);
  const onInput = (e) => onFilterDeb(e.target.value);

  const onClick = (e) => {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    const act = el.dataset.action;
    const list = getLikedTracks();
    if (act === 'play-liked' && list.length) {
      store.emit('player:playList', { trackIds: list.map(x => x.id), startIndex: 0, contextLabel: tr('nav_liked', 'Liked Songs', 'Lagu Disukai') });
    } else if (act === 'shuffle-liked' && list.length) {
      store.emit('player:playList', { trackIds: list.map(x => x.id), shuffle: true, contextLabel: tr('nav_liked', 'Liked Songs', 'Lagu Disukai') });
    } else if (act === 'export-m3u' && list.length) {
      triggerM3uDownloadFromTracks('SoundScope_Liked_Songs.m3u', list);
      showToast(tr('toast_m3u_exported', 'Exported .m3u playlist', 'Playlist .m3u diekspor'), 'ok');
    } else if (act === 'sync-likes') {
      store.emit('modal:open', { type: 'settings', payload: { tab: 'library' } });
    }
  };

  filterInput?.addEventListener('input', onInput);
  viewportEl.addEventListener('click', onClick);
  refreshList();

  return {
    onPlaybackChange(player) { tlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying); },
    onLikeChange() { refreshList(); },
    cleanup() {
      onFilterDeb.cancel();
      tlHandle?.destroy();
      filterInput?.removeEventListener('input', onInput);
      viewportEl.removeEventListener('click', onClick);
    }
  };
}

// =========================================================================
// 2. SMART MIXES & PLAYLISTS CATALOG VIEW
// =========================================================================
let activeCatalogCat = 'all';
let catalogSearch = '';

export function renderMixesCatalogView(viewportEl, params = {}) {
  if (params?.category) activeCatalogCat = params.category;

  const { library } = store.getState();
  const allTracks = library.allTracks || [];
  const tracksById = library.tracksById || new Map();
  const allMixes = flattenSmartMixes(library.smartMixes);
  const playlists = library.playlists || [];

  const categories = [
    { id: 'all', label: tr('mix_cat_all', 'All', 'Semua') },
    { id: 'style', label: tr('mix_cat_style', 'Style & Genre', 'Style & Genre') },
    { id: 'mood', label: tr('mix_cat_mood', 'Mood & Vibe', 'Mood & Suasana') },
    { id: 'decade', label: tr('mix_cat_decade', 'Decade', 'Dekade') },
    { id: 'special', label: tr('mix_cat_special', 'Special', 'Spesial') }
  ].filter(c => c.id === 'all' || allMixes.some(m => (m.category || '').toLowerCase() === c.id));

  if (!categories.some(c => c.id === activeCatalogCat)) activeCatalogCat = 'all';

  viewportEl.innerHTML = `
    <div class="ss-view ss-mixes-catalog">
      <header class="ss-page-head">
        <div>
          <h1 class="ss-page-title">${escapeHtml(tr('nav_mixes', 'Smart Mixes & Playlists', 'Smart Mix & Playlist'))}</h1>
          <p class="ss-page-sub">${escapeHtml(tr('mixes_sub', 'Intelligent auto-curated collections alongside your custom playlists', 'Koleksi kurasi otomatis cerdas bersama playlist buatan Anda'))}</p>
        </div>
        <button type="button" class="ss-btn ss-btn--primary" data-action="create-playlist">
          ${getIcon('plus')}<span>${escapeHtml(tr('new_playlist', 'New Playlist', 'Playlist Baru'))}</span>
        </button>
      </header>

      <div class="ss-filter-bar">
        <div class="ss-filter-search">
          <span class="ss-filter-search-icon">${getIcon('search')}</span>
          <input type="text" id="ssMixSearchInput" class="ss-input ss-filter-input" value="${escapeHtml(catalogSearch)}"
                 placeholder="${escapeHtml(tr('mixes_filter_ph', 'Search smart mixes & playlists...', 'Cari smart mix & playlist...'))}">
        </div>
        <div class="ss-pill-group" role="tablist">
          ${categories.map(c => `
            <button type="button" class="ss-pill ${activeCatalogCat === c.id ? 'is-active' : ''}" role="tab" data-mix-cat="${c.id}">
              ${escapeHtml(c.label)}
            </button>
          `).join('')}
        </div>
      </div>

      <!-- Custom Playlists Shelf -->
      <section class="ss-section" id="ssCatalogPlaylistsSection">
        <div class="ss-section-head">
          <h2 class="ss-section-title">${escapeHtml(tr('my_playlists', 'Your Playlists', 'Playlist Saya'))}</h2>
          <span class="ss-section-count ss-mono">${playlists.length}</span>
        </div>
        ${playlists.length > 0 ? `
          <div class="ss-card-grid" id="ssCatalogPlaylistsGrid"></div>
        ` : `
          <div class="ss-inline-empty">
            <span>${escapeHtml(tr('no_playlists_yet', 'No custom playlists yet.', 'Belum ada playlist kustom.'))}</span>
            <button type="button" class="ss-link-btn" data-action="create-playlist">${escapeHtml(tr('create_first_playlist', 'Create your first playlist', 'Buat playlist pertama'))}</button>
          </div>
        `}
      </section>

      <!-- Smart Mixes Grid -->
      <section class="ss-section">
        <div class="ss-section-head">
          <h2 class="ss-section-title">${escapeHtml(tr('home_smart_mixes', 'Curated Smart Mixes', 'Smart Mix Pilihan'))}</h2>
          <span class="ss-section-count ss-mono" id="ssMixCountBadge"></span>
        </div>
        <div class="ss-card-grid" id="ssCatalogMixesGrid"></div>
      </section>
    </div>
  `;

  const searchInput = viewportEl.querySelector('#ssMixSearchInput');
  const mixGridEl = viewportEl.querySelector('#ssCatalogMixesGrid');
  const plGridEl = viewportEl.querySelector('#ssCatalogPlaylistsGrid');
  const mixCountEl = viewportEl.querySelector('#ssMixCountBadge');

  function renderGrids() {
    const q = catalogSearch.trim().toLowerCase();

    if (plGridEl) {
      const filteredPls = playlists.filter(pl => !q || (pl.name || '').toLowerCase().includes(q) || (pl.description || '').toLowerCase().includes(q));
      plGridEl.innerHTML = filteredPls.map(pl => {
        const previewTrack = pl.preview_track_id ? tracksById.get(Number(pl.preview_track_id)) : null;
        return `
          <article class="ss-card ss-playlist-card" data-action="open-playlist" data-playlist-id="${pl.id}">
            <div class="ss-card-media">
              ${buildCoverMosaicHtml(previewTrack ? [previewTrack] : [], pl.name)}
              <span class="ss-card-eyebrow">${escapeHtml(tr('eyebrow_playlist', 'Playlist', 'Playlist'))}</span>
              <button type="button" class="ss-card-play" data-action="play-playlist" data-playlist-id="${pl.id}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(pl.name)}">
                ${getIcon('play')}
              </button>
            </div>
            <div class="ss-card-body">
              <h3 class="ss-card-title" title="${escapeHtml(pl.name)}">${escapeHtml(pl.name)}</h3>
              <p class="ss-card-sub" title="${escapeHtml(pl.description || '')}">${escapeHtml(pl.description || tr('custom_playlist', 'Custom playlist', 'Playlist kustom'))}</p>
              <div class="ss-card-meta ss-mono">${pl.track_count ?? 0} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
            </div>
          </article>
        `;
      }).join('');
    }

    const filteredMixes = allMixes.filter(m => {
      if (activeCatalogCat !== 'all' && (m.category || '').toLowerCase() !== activeCatalogCat) return false;
      if (!q) return true;
      return (m.name || '').toLowerCase().includes(q)
        || (m.subtitle || '').toLowerCase().includes(q)
        || (m.description || '').toLowerCase().includes(q);
    });

    if (mixCountEl) mixCountEl.textContent = String(filteredMixes.length);
    if (filteredMixes.length === 0) {
      mixGridEl.innerHTML = `<div class="ss-empty-state"><div class="ss-empty-icon">${getIcon('sparkles')}</div><h3 class="ss-empty-title">${escapeHtml(tr('no_mixes_match', 'No mixes match your search', 'Tidak ada mix yang cocok'))}</h3></div>`;
    } else {
      mixGridEl.innerHTML = filteredMixes.map(m => buildMixCardHtml(m, tracksById, allTracks)).join('');
    }
  }

  const onSearchDeb = debounce((v) => { catalogSearch = v; renderGrids(); }, 120);
  const onInput = (e) => onSearchDeb(e.target.value);

  const onClick = async (e) => {
    const catBtn = e.target.closest('[data-mix-cat]');
    if (catBtn) {
      activeCatalogCat = catBtn.dataset.mixCat;
      viewportEl.querySelectorAll('[data-mix-cat]').forEach(b => b.classList.toggle('is-active', b.dataset.mixCat === activeCatalogCat));
      renderGrids();
      return;
    }

    const el = e.target.closest('[data-action]');
    if (!el) return;
    const act = el.dataset.action;

    if (act === 'create-playlist') {
      store.emit('modal:open', { type: 'create-playlist' });
    } else if (act === 'open-mix') {
      const mixId = el.dataset.mixId;
      const mix = allMixes.find(m => String(m.id) === String(mixId));
      navigate('mix-detail', { id: mixId, mixId, name: mix?.name || '' });
    } else if (act === 'play-mix') {
      e.stopPropagation();
      const mixId = el.dataset.mixId;
      const mix = allMixes.find(m => String(m.id) === String(mixId));
      if (!mix) return;
      const ids = Array.isArray(mix.track_ids) && mix.track_ids.length ? mix.track_ids : (mix.tracks || []).map(x => x.id);
      if (ids.length) {
        store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: mix.name });
      } else {
        navigate('mix-detail', { id: mix.id, mixId: mix.id, autoplay: true });
      }
    } else if (act === 'open-playlist') {
      navigate('playlist', { id: Number(el.dataset.playlistId) });
    } else if (act === 'play-playlist') {
      e.stopPropagation();
      const pid = Number(el.dataset.playlistId);
      try {
        const pl = await api.getPlaylist(pid);
        const ids = (pl?.tracks || []).map(x => x.id);
        if (ids.length) {
          store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: pl.name || 'Playlist' });
        } else {
          showToast(tr('playlist_empty_toast', 'Playlist is empty', 'Playlist masih kosong'), 'info');
        }
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not load playlist', 'Gagal memuat playlist'), 'error');
      }
    }
  };

  const onContextMenu = (e) => {
    const plCard = e.target.closest('[data-playlist-id]');
    if (plCard) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'playlist',
        playlistId: Number(plCard.dataset.playlistId),
        x: e.clientX,
        y: e.clientY
      });
      return;
    }
    const mixCard = e.target.closest('[data-mix-id]');
    if (mixCard) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'mix',
        mixId: mixCard.dataset.mixId,
        x: e.clientX,
        y: e.clientY
      });
    }
  };

  searchInput?.addEventListener('input', onInput);
  viewportEl.addEventListener('click', onClick);
  viewportEl.addEventListener('contextmenu', onContextMenu);
  renderGrids();

  return {
    cleanup() {
      onSearchDeb.cancel();
      searchInput?.removeEventListener('input', onInput);
      viewportEl.removeEventListener('click', onClick);
      viewportEl.removeEventListener('contextmenu', onContextMenu);
    }
  };
}

// =========================================================================
// 3. SMART MIX DETAIL VIEW
// =========================================================================
export function renderMixDetailView(viewportEl, params = {}) {
  const mixId = params?.id ?? params?.mixId;
  const { library } = store.getState();
  const allTracks = library.allTracks || [];
  const tracksById = library.tracksById || new Map();
  const allMixes = flattenSmartMixes(library.smartMixes);

  let mix = allMixes.find(m => String(m.id) === String(mixId)) || null;
  let tracks = [];
  let tlHandle = null;
  let cancelled = false;

  if (mix) {
    if (Array.isArray(mix.tracks) && mix.tracks.length > 0) {
      tracks = mix.tracks;
    } else if (Array.isArray(mix.track_ids) && mix.track_ids.length > 0) {
      tracks = mix.track_ids.map(id => tracksById.get(Number(id))).filter(Boolean);
    }
  }

  function renderUI() {
    if (cancelled) return;
    if (tlHandle) { tlHandle.destroy(); tlHandle = null; }

    if (!mix) {
      viewportEl.innerHTML = `
        <div class="ss-view ss-detail">
          <div class="ss-empty-state">
            <div class="ss-empty-icon">${getIcon('sparkles')}</div>
            <h3 class="ss-empty-title">${escapeHtml(tr('loading_mix', 'Loading Smart Mix...', 'Memuat Smart Mix...'))}</h3>
          </div>
        </div>
      `;
      return;
    }

    const totalDur = tracks.reduce((a, b) => a + (Number(b.duration) || 0), 0);
    const previews = resolveMixPreviewTracks({ ...mix, tracks }, tracksById, allTracks);

    viewportEl.innerHTML = `
      <div class="ss-view ss-detail ss-mix-detail">
        <section class="ss-detail-hero">
          <div class="ss-detail-art ss-detail-art--square">
            ${buildCoverMosaicHtml(previews, mix.name, mix.gradient)}
          </div>
          <div class="ss-detail-meta">
            <div class="ss-hero-eyebrow ss-mono">${escapeHtml(tr('eyebrow_smart_mix', 'SMART MIX', 'SMART MIX'))}${mix.badge ? ` · ${escapeHtml(mix.badge)}` : ''}</div>
            <h1 class="ss-detail-title">${escapeHtml(mix.name)}</h1>
            ${(mix.description || mix.subtitle) ? `<p class="ss-detail-desc">${escapeHtml(mix.description || mix.subtitle)}</p>` : ''}
            <div class="ss-detail-byline ss-mono">
              <span>${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span>
              <span class="ss-dot">·</span>
              <span>${escapeHtml(formatDurationLong(totalDur))}</span>
            </div>
            <div class="ss-hero-actions">
              <button type="button" class="ss-btn ss-btn--primary" data-action="play-mix" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('play')}<span>${escapeHtml(tr('play', 'Play', 'Putar'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="shuffle-mix" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="queue-mix" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('queue')}<span>${escapeHtml(tr('add_to_queue', 'Add to Queue', 'Tambah ke Antrean'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="save-playlist" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('save')}<span>${escapeHtml(tr('save_playlist', 'Save as Playlist', 'Simpan Playlist'))}</span>
              </button>
            </div>
          </div>
        </section>

        <section class="ss-detail-tracks" id="ssMixTracklist"></section>
      </div>
    `;

    tlHandle = createTracklist(viewportEl.querySelector('#ssMixTracklist'), {
      tracks,
      contextLabel: mix.name
    });
  }

  // Always hydrate from backend if track list is incomplete
  if (!mix || tracks.length === 0) {
    renderUI();
    api.getSmartMix(mixId).then(res => {
      if (cancelled || !res) return;
      mix = res.mix || mix || { id: mixId, name: params?.name || 'Smart Mix' };
      tracks = Array.isArray(res.tracks) ? res.tracks : tracks;
      renderUI();
      if (params?.autoplay && tracks.length > 0) {
        store.emit('player:playList', { trackIds: tracks.map(x => x.id), startIndex: 0, contextLabel: mix.name });
      }
    }).catch(() => {
      if (cancelled) return;
      if (!mix) {
        viewportEl.innerHTML = `<div class="ss-view ss-detail"><div class="ss-empty-state"><div class="ss-empty-icon">${getIcon('sparkles')}</div><h3 class="ss-empty-title">${escapeHtml(tr('mix_not_found', 'Smart Mix not found', 'Smart Mix tidak ditemukan'))}</h3></div></div>`;
      }
    });
  } else {
    renderUI();
    if (params?.autoplay && tracks.length > 0) {
      store.emit('player:playList', { trackIds: tracks.map(x => x.id), startIndex: 0, contextLabel: mix.name });
    }
  }

  function onClick(e) {
    const el = e.target.closest('[data-action]');
    if (!el || !mix) return;
    const act = el.dataset.action;
    const ids = tracks.map(x => x.id);
    if (act === 'play-mix' && ids.length) {
      store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: mix.name });
    } else if (act === 'shuffle-mix' && ids.length) {
      store.emit('player:playList', { trackIds: ids, shuffle: true, contextLabel: mix.name });
    } else if (act === 'queue-mix' && ids.length) {
      store.emit('player:enqueue', { trackIds: ids, position: 'end' });
    } else if (act === 'save-playlist' && ids.length) {
      saveTracksAsNewPlaylist(mix.name, mix.description || mix.subtitle || '', ids);
    }
  }

  viewportEl.addEventListener('click', onClick);

  return {
    onPlaybackChange(player) { tlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying); },
    onLikeChange(trackId, isLiked) { tlHandle?.updateLikeState(trackId, isLiked); },
    cleanup() {
      cancelled = true;
      tlHandle?.destroy();
      viewportEl.removeEventListener('click', onClick);
    }
  };
}

// =========================================================================
// 4. SONG RADIO VIEW
// =========================================================================
export function renderRadioView(viewportEl, params = {}) {
  const st = store.getState();
  const seedTrackId = Number(params?.seedTrackId ?? params?.trackId ?? params?.id ?? st.player?.currentTrackId);

  function extractRadioSeedId(station) {
    if (!station) return NaN;
    return Number(station.seed_track?.id ?? station.seed?.id ?? station.seedTrackId ?? station.trackId);
  }

  function adoptCachedRadio() {
    if (params?.radioData) return params.radioData;
    const cached = store.getState().library?.activeRadio || null;
    if (cached && (!Number.isFinite(seedTrackId) || extractRadioSeedId(cached) === seedTrackId)) {
      return cached;
    }
    return null;
  }

  let radioData = adoptCachedRadio();
  let tracks = Array.isArray(radioData?.tracks) ? radioData.tracks : [];
  let tlHandle = null;
  let cancelled = false;
  let engineFallbackTimer = null;

  function clearFallbackTimer() {
    if (engineFallbackTimer != null) {
      clearTimeout(engineFallbackTimer);
      engineFallbackTimer = null;
    }
  }

  function applyStationData(data) {
    if (cancelled || !data) return;
    clearFallbackTimer();
    radioData = data;
    tracks = Array.isArray(data.tracks) ? data.tracks : [];
    renderUI(false);
  }

  function renderUI(loading = false) {
    if (cancelled) return;
    if (tlHandle) { tlHandle.destroy(); tlHandle = null; }

    const seed = radioData?.seed_track || radioData?.seed || st.library.tracksById?.get(seedTrackId) || null;
    if (!seed && loading) {
      viewportEl.innerHTML = `<div class="ss-view ss-detail"><div class="ss-empty-state"><div class="ss-empty-icon">${getIcon('radio')}</div><h3 class="ss-empty-title">${escapeHtml(tr('radio_tuning', 'Tuning Song Radio...', 'Menyiapkan Song Radio...'))}</h3></div></div>`;
      return;
    }
    if (!seed && !radioData) {
      viewportEl.innerHTML = `
        <div class="ss-view ss-detail">
          <div class="ss-empty-state">
            <div class="ss-empty-icon">${getIcon('radio')}</div>
            <h3 class="ss-empty-title">${escapeHtml(tr('radio_no_seed', 'Select a track to start Song Radio', 'Pilih lagu untuk memulai Song Radio'))}</h3>
            <button type="button" class="ss-btn ss-btn--primary" data-action="open-vibe">${escapeHtml(tr('open_vibe_gen', 'Open Vibe & Radio Generator', 'Buka Generator Vibe & Radio'))}</button>
          </div>
        </div>
      `;
      return;
    }

    const stationName = radioData?.name || `${seed?.title || seed?.file_name || 'Track'} Radio`;
    const subtitle = radioData?.subtitle || (seed?.artist ? tr('radio_based_on', 'Sonic matches inspired by {artist}', 'Rekomendasi sonik terinspirasi oleh {artist}', { artist: seed.artist }) : '');
    const totalDur = tracks.reduce((a, b) => a + (Number(b.duration) || 0), 0);

    viewportEl.innerHTML = `
      <div class="ss-view ss-detail ss-radio-view">
        <section class="ss-detail-hero ss-detail-hero--radio">
          <div class="ss-detail-art ss-detail-art--square">
            ${renderCover(seed, 'full')}
            <span class="ss-radio-pulse-badge">${getIcon('radio')}</span>
          </div>
          <div class="ss-detail-meta">
            <div class="ss-hero-eyebrow ss-mono">${escapeHtml(tr('eyebrow_radio', 'SONG RADIO', 'SONG RADIO'))}</div>
            <h1 class="ss-detail-title">${escapeHtml(stationName)}</h1>
            ${subtitle ? `<p class="ss-detail-desc">${escapeHtml(subtitle)}</p>` : ''}
            <div class="ss-detail-byline ss-mono">
              <span>${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span>
              <span class="ss-dot">·</span>
              <span>${escapeHtml(formatDurationLong(totalDur))}</span>
            </div>
            <div class="ss-hero-actions">
              <button type="button" class="ss-btn ss-btn--primary" data-action="play-radio" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('play')}<span>${escapeHtml(tr('play_radio', 'Play Radio', 'Putar Radio'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="refresh-radio">
                ${getIcon('refresh')}<span>${escapeHtml(tr('extend_radio', 'Refresh / Extend', 'Segarkan / Perpanjang'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="save-radio" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('save')}<span>${escapeHtml(tr('save_playlist', 'Save as Playlist', 'Simpan Playlist'))}</span>
              </button>
            </div>
          </div>
        </section>

        <section class="ss-detail-tracks" id="ssRadioTracklist"></section>
      </div>
    `;

    tlHandle = createTracklist(viewportEl.querySelector('#ssRadioTracklist'), {
      tracks,
      contextLabel: stationName,
      showScore: true
    });
  }

  async function fetchStation(append = false) {
    if (!Number.isFinite(seedTrackId)) {
      renderUI(false);
      return;
    }
    if (!append) renderUI(true);
    try {
      const excludeIds = append ? tracks.map(x => x.id) : [];
      const res = await api.getRadio(seedTrackId, { limit: 30, excludeIds });
      if (cancelled) return;
      radioData = res;
      if (append && Array.isArray(res?.tracks) && res.tracks.length > 0) {
        const seen = new Set(tracks.map(x => x.id));
        const fresh = res.tracks.filter(x => !seen.has(x.id));
        tracks = fresh.length > 0 ? [...tracks, ...fresh] : res.tracks;
        showToast(tr('radio_extended', 'Added {n} fresh tracks to radio', 'Menambahkan {n} lagu baru ke radio', { n: fresh.length || res.tracks.length }), 'ok');
      } else {
        tracks = Array.isArray(res?.tracks) ? res.tracks : [];
      }
      store.setState({ library: { activeRadio: { ...radioData, seedTrackId, tracks } } });
      renderUI(false);
    } catch (err) {
      if (!cancelled) {
        showToast(err?.message || tr('radio_error', 'Could not load Song Radio', 'Gagal memuat Song Radio'), 'error');
        renderUI(false);
      }
    }
  }

  const unsubRadioLoaded = store.on('radio:loaded', (payload) => {
    const station = payload?.data || payload?.station || payload;
    if (!station || !Array.isArray(station.tracks)) return;
    const incomingSeed = extractRadioSeedId(station) || Number(payload?.seedTrackId ?? payload?.trackId);
    if (!Number.isFinite(seedTrackId) || !Number.isFinite(incomingSeed) || incomingSeed === seedTrackId) {
      applyStationData(station);
    }
  });

  const unsubActiveRadio = store.subscribe((next, prev) => {
    const nextRadio = next.library?.activeRadio;
    if (!nextRadio || nextRadio === prev?.library?.activeRadio || nextRadio === radioData) return;
    const incomingSeed = extractRadioSeedId(nextRadio);
    if (!Number.isFinite(seedTrackId) || !Number.isFinite(incomingSeed) || incomingSeed === seedTrackId) {
      applyStationData(nextRadio);
    }
  });

  if (radioData) {
    renderUI(false);
  } else if (params?.fromEngine && Number.isFinite(seedTrackId)) {
    // engine.startRadio is already fetching /api/radio/{id}; wait for radio:loaded / activeRadio
    renderUI(true);
    engineFallbackTimer = setTimeout(() => {
      engineFallbackTimer = null;
      if (!cancelled && !radioData) fetchStation(false);
    }, 2500);
  } else {
    fetchStation(false);
  }

  function onClick(e) {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    const act = el.dataset.action;
    const ids = tracks.map(x => x.id);
    const stationName = radioData?.name || 'Song Radio';

    if (act === 'open-vibe') {
      navigate('explore', { tab: 'vibe' });
    } else if (act === 'play-radio' && ids.length) {
      store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: stationName });
    } else if (act === 'refresh-radio') {
      fetchStation(true);
    } else if (act === 'save-radio' && ids.length) {
      saveTracksAsNewPlaylist(stationName, radioData?.subtitle || '', ids);
    }
  }

  viewportEl.addEventListener('click', onClick);

  return {
    onPlaybackChange(player) { tlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying); },
    onLikeChange(trackId, isLiked) { tlHandle?.updateLikeState(trackId, isLiked); },
    cleanup() {
      cancelled = true;
      clearFallbackTimer();
      unsubRadioLoaded();
      unsubActiveRadio();
      tlHandle?.destroy();
      viewportEl.removeEventListener('click', onClick);
    }
  };
}

// =========================================================================
// 5. CUSTOM PLAYLIST DETAIL VIEW (Drag-to-Reorder, Rename, Delete, M3U)
// =========================================================================
export function renderPlaylistDetailView(viewportEl, params = {}) {
  const playlistId = Number(params?.id ?? params?.playlistId);
  const { library } = store.getState();
  let playlist = (library.playlists || []).find(p => Number(p.id) === playlistId) || null;
  let tracks = Array.isArray(playlist?.tracks) ? playlist.tracks : [];
  let loading = true;
  let tlHandle = null;
  let cancelled = false;

  function renderUI() {
    if (cancelled) return;
    if (tlHandle) { tlHandle.destroy(); tlHandle = null; }

    if (!playlist && !loading) {
      viewportEl.innerHTML = `
        <div class="ss-view ss-detail">
          <div class="ss-empty-state">
            <div class="ss-empty-icon">${getIcon('listMusic')}</div>
            <h3 class="ss-empty-title">${escapeHtml(tr('playlist_not_found', 'Playlist not found', 'Playlist tidak ditemukan'))}</h3>
            <button type="button" class="ss-btn ss-btn--secondary" data-action="back-mixes">${escapeHtml(tr('back_to_playlists', 'All Playlists', 'Semua Playlist'))}</button>
          </div>
        </div>
      `;
      return;
    }

    const name = playlist?.name || tr('loading', 'Loading...', 'Memuat...');
    const desc = playlist?.description || '';
    const totalDur = tracks.reduce((a, b) => a + (Number(b.duration) || 0), 0);
    const previews = tracks.filter(x => Number(x.has_cover) === 1).slice(0, 4);

    viewportEl.innerHTML = `
      <div class="ss-view ss-detail ss-playlist-detail">
        <section class="ss-detail-hero">
          <div class="ss-detail-art ss-detail-art--square">
            ${buildCoverMosaicHtml(previews, name)}
          </div>
          <div class="ss-detail-meta">
            <div class="ss-hero-eyebrow ss-mono">${escapeHtml(tr('eyebrow_playlist', 'PLAYLIST', 'PLAYLIST'))}</div>
            <h1 class="ss-detail-title">${escapeHtml(name)}</h1>
            ${desc ? `<p class="ss-detail-desc">${escapeHtml(desc)}</p>` : ''}
            <div class="ss-detail-byline ss-mono">
              <span>${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span>
              <span class="ss-dot">·</span>
              <span>${escapeHtml(formatDurationLong(totalDur))}</span>
              ${tracks.length > 1 ? `<span class="ss-dot">·</span><span>${escapeHtml(tr('drag_to_reorder_hint', 'Drag rows to reorder', 'Seret baris untuk mengurutkan'))}</span>` : ''}
            </div>
            <div class="ss-hero-actions">
              <button type="button" class="ss-btn ss-btn--primary" data-action="play-playlist" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('play')}<span>${escapeHtml(tr('play', 'Play', 'Putar'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="shuffle-playlist" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="queue-playlist" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('queue')}<span>${escapeHtml(tr('add_to_queue', 'Queue', 'Antrean'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--glass" data-action="export-m3u" ${tracks.length ? '' : 'disabled'}>
                ${getIcon('download')}<span>${escapeHtml(tr('export_m3u', 'Export .m3u', 'Ekspor .m3u'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--ghost" data-action="rename-playlist">
                ${getIcon('edit')}<span>${escapeHtml(tr('rename', 'Edit', 'Edit'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--danger" data-action="delete-playlist">
                ${getIcon('trash')}<span>${escapeHtml(tr('delete', 'Delete', 'Hapus'))}</span>
              </button>
            </div>
          </div>
        </section>

        <section class="ss-detail-tracks" id="ssPlaylistTracklist"></section>
      </div>
    `;

    tlHandle = createTracklist(viewportEl.querySelector('#ssPlaylistTracklist'), {
      tracks,
      contextLabel: name,
      playlistId,
      reorderable: tracks.length > 1,
      onReorder: async (newIds, newTracks) => {
        tracks = newTracks;
        try {
          await api.reorderPlaylist(playlistId, newIds);
          showToast(tr('playlist_reordered', 'Playlist order saved', 'Urutan playlist disimpan'), 'ok', 2200);
        } catch (err) {
          showToast(err?.message || tr('toast_error', 'Could not save order', 'Gagal menyimpan urutan'), 'error');
          loadPlaylist();
        }
      },
      onRemoveFromPlaylist: async (trackId) => {
        try {
          await api.removePlaylistTrack(playlistId, trackId);
          tracks = tracks.filter(x => Number(x.id) !== Number(trackId));
          renderUI();
          store.emit('library:refresh', { playlistsOnly: true });
          showToast(tr('toast_removed_playlist', 'Removed from playlist', 'Dihapus dari playlist'), 'info');
        } catch (err) {
          showToast(err?.message || tr('toast_error', 'Could not remove track', 'Gagal menghapus lagu'), 'error');
        }
      },
      emptyTitle: loading
        ? tr('loading', 'Loading tracks...', 'Memuat lagu...')
        : tr('playlist_empty_title', 'This playlist is empty', 'Playlist ini masih kosong'),
      emptyDesc: loading
        ? ''
        : tr('playlist_empty_desc', 'Right-click any track or use the ••• menu to add songs here.', 'Klik kanan lagu mana pun atau gunakan menu ••• untuk menambahkannya ke sini.'),
      emptyActionLabel: loading ? '' : tr('browse_tracks', 'Browse Tracks', 'Jelajahi Lagu'),
      onEmptyAction: () => navigate('library', { tab: 'tracks' })
    });
  }

  async function loadPlaylist() {
    if (!Number.isFinite(playlistId)) {
      loading = false;
      renderUI();
      return;
    }
    try {
      const data = await api.getPlaylist(playlistId);
      if (cancelled) return;
      playlist = data?.playlist || data;
      tracks = Array.isArray(data?.tracks) ? data.tracks : (Array.isArray(playlist?.tracks) ? playlist.tracks : []);
      loading = false;
      renderUI();
    } catch (err) {
      if (cancelled) return;
      loading = false;
      if (!playlist) renderUI();
      showToast(err?.message || tr('toast_error', 'Could not load playlist', 'Gagal memuat playlist'), 'error');
    }
  }

  async function onClick(e) {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    const act = el.dataset.action;
    const ids = tracks.map(x => x.id);

    if (act === 'back-mixes') {
      navigate('mixes');
    } else if (act === 'play-playlist' && ids.length) {
      store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: playlist?.name || 'Playlist' });
    } else if (act === 'shuffle-playlist' && ids.length) {
      store.emit('player:playList', { trackIds: ids, shuffle: true, contextLabel: playlist?.name || 'Playlist' });
    } else if (act === 'queue-playlist' && ids.length) {
      store.emit('player:enqueue', { trackIds: ids, position: 'end' });
    } else if (act === 'export-m3u' && ids.length) {
      window.open(api.exportPlaylistM3uUrl(playlistId), '_blank');
    } else if (act === 'rename-playlist' && playlist) {
      store.emit('modal:open', { type: 'rename-playlist', payload: { playlist } });
    } else if (act === 'delete-playlist' && playlist) {
      const confirmed = await showConfirm({
        title: tr('delete_playlist_title', 'Delete Playlist', 'Hapus Playlist'),
        message: tr('delete_playlist_msg', 'Delete "{name}"? Your audio files on disk will not be affected.', 'Hapus "{name}"? File audio di komputer tidak akan dihapus.', { name: playlist.name }),
        confirmText: tr('delete', 'Delete', 'Hapus'),
        danger: true
      });
      if (!confirmed) return;
      try {
        await api.deletePlaylist(playlistId);
        const updated = await api.getPlaylists().catch(() => null);
        if (Array.isArray(updated)) {
          store.setState({ library: { playlists: updated } });
        } else {
          store.emit('library:refresh', { playlistsOnly: true });
        }
        showToast(tr('playlist_deleted', 'Playlist deleted', 'Playlist dihapus'), 'info');
        navigate('mixes');
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not delete playlist', 'Gagal menghapus playlist'), 'error');
      }
    }
  }

  const unsubChanged = store.on('playlist:changed', (p) => {
    if (p && Number(p.playlistId) === playlistId) loadPlaylist();
  });

  viewportEl.addEventListener('click', onClick);
  renderUI();
  loadPlaylist();

  return {
    onPlaybackChange(player) { tlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying); },
    onLikeChange(trackId, isLiked) { tlHandle?.updateLikeState(trackId, isLiked); },
    onPlaylistsRefreshed(nextPlaylists) {
      const found = (nextPlaylists || []).find(p => Number(p.id) === playlistId);
      if (found && playlist && (found.name !== playlist.name || found.description !== playlist.description)) {
        playlist = { ...playlist, name: found.name, description: found.description };
        renderUI();
      }
    },
    cleanup() {
      cancelled = true;
      unsubChanged();
      tlHandle?.destroy();
      viewportEl.removeEventListener('click', onClick);
    }
  };
}

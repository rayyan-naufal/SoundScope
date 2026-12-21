// SoundScope v3 — Library Views (Tracks, Albums, Artists, Folders) + Album & Artist Detail
// Progressive IntersectionObserver grids, virtualized tracklist, smart primary artist grouping.

import { store, navigate } from '../state.js';
import { api } from '../api.js';
import { escapeHtml, formatDurationLong, debounce, parseArtists, matchTempo, renderCover, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';
import { createTracklist, getArtistInfo } from '../ui/tracklist.js';
import { buildCoverMosaicHtml } from './home.js';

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

// =========================================================================
// Shared Data Aggregators (instant client-side over active library)
// =========================================================================
function aggregateAlbums(allTracks) {
  const map = new Map();
  for (const trk of allTracks) {
    const albumName = (trk.album || '').trim() || tr('unknown_album', 'Unknown Album', 'Album Tidak Diketahui');
    const artistInfo = getArtistInfo(trk);
    const artistKey = (trk.album_artist || artistInfo.primary || '').trim();
    // Group by album name (case-insensitive); distinguish generic titles like "Greatest Hits" by artist
    const isGeneric = /^(greatest hits|singles|unknown album|untitled|best of|compilation)$/i.test(albumName);
    const key = isGeneric ? `${albumName.toLowerCase()}::${artistKey.toLowerCase()}` : albumName.toLowerCase();

    if (!map.has(key)) {
      map.set(key, {
        name: albumName,
        artist: artistKey || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui'),
        year: trk.release_year || null,
        trackCount: 0,
        totalDuration: 0,
        coverTrack: null,
        genres: new Set(),
        tracks: []
      });
    }
    const entry = map.get(key);
    entry.trackCount += 1;
    entry.totalDuration += Number(trk.duration) || 0;
    entry.tracks.push(trk);
    if (!entry.coverTrack && Number(trk.has_cover) === 1) entry.coverTrack = trk;
    if (!entry.year && trk.release_year) entry.year = trk.release_year;
    if (trk.parent_genre) entry.genres.add(trk.parent_genre);
  }
  return [...map.values()].map(a => ({ ...a, genres: [...a.genres] }));
}

function aggregateArtists(allTracks) {
  const map = new Map();
  for (const trk of allTracks) {
    const info = parseArtists(trk.artist || '', trk.album_artist || '');
    const primary = info.primary || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui');
    const key = primary.toLowerCase();

    if (!map.has(key)) {
      map.set(key, {
        name: primary,
        trackCount: 0,
        featuredCount: 0,
        albums: new Set(),
        coverTrack: null,
        genres: new Set(),
        tracks: []
      });
    }
    const entry = map.get(key);
    entry.trackCount += 1;
    entry.tracks.push(trk);
    if (trk.album) entry.albums.add(trk.album.toLowerCase());
    if (!entry.coverTrack && Number(trk.has_cover) === 1) entry.coverTrack = trk;
    if (trk.parent_genre) entry.genres.add(trk.parent_genre);
  }

  // Count featured appearances for existing primary artists
  for (const trk of allTracks) {
    const info = parseArtists(trk.artist || '', trk.album_artist || '');
    for (const feat of (info.featured || [])) {
      const k = feat.toLowerCase();
      if (map.has(k)) {
        map.get(k).featuredCount += 1;
      }
    }
  }

  return [...map.values()].map(a => ({
    ...a,
    albumCount: a.albums.size,
    genres: [...a.genres]
  }));
}

function filterAndSortTracks(allTracks, f) {
  const q = (f.search || '').trim().toLowerCase();
  const list = allTracks.filter(trk => {
    if (f.likedOnly && Number(trk.is_liked) !== 1) return false;
    if (f.parentGenre && trk.parent_genre !== f.parentGenre) return false;
    if (f.genre && trk.genre !== f.genre && trk.sub_genre !== f.genre) return false;
    if (f.subGenre && trk.sub_genre !== f.subGenre) return false;
    if (f.mood && !(Array.isArray(trk.mood) && trk.mood.includes(f.mood))) return false;
    if (f.tempo && !(trk.tempo && matchTempo(trk.tempo, f.tempo))) return false;
    if (f.decade) {
      const dec = trk.decade || (trk.release_year ? `${Math.floor(trk.release_year / 10) * 10}s` : '');
      if (dec !== f.decade) return false;
    }
    if (q) {
      const hay = [
        trk.title, trk.artist, trk.album_artist, trk.album,
        trk.parent_genre, trk.genre, trk.sub_genre,
        Array.isArray(trk.mood) ? trk.mood.join(' ') : '',
        trk.release_year ? String(trk.release_year) : '',
        trk.file_name
      ].join(' ').toLowerCase();
      if (!hay.includes(q)) return false;
    }
    return true;
  });

  const dir = (f.sortOrder || 'asc').toLowerCase() === 'desc' ? -1 : 1;
  const field = f.sortBy || 'title';

  list.sort((a, b) => {
    let cmp = 0;
    if (field === 'title') {
      cmp = (a.title || a.file_name || '').localeCompare(b.title || b.file_name || '', undefined, { sensitivity: 'base' });
    } else if (field === 'artist') {
      cmp = (a.artist || '').localeCompare(b.artist || '', undefined, { sensitivity: 'base' });
    } else if (field === 'album') {
      cmp = (a.album || '').localeCompare(b.album || '', undefined, { sensitivity: 'base' });
    } else if (field === 'release_year') {
      cmp = (Number(a.release_year) || 0) - (Number(b.release_year) || 0);
    } else if (field === 'duration') {
      cmp = (Number(a.duration) || 0) - (Number(b.duration) || 0);
    } else if (field === 'tempo') {
      cmp = (a.tempo || '').localeCompare(b.tempo || '');
    } else if (field === 'play_count') {
      cmp = (Number(a.play_count) || 0) - (Number(b.play_count) || 0);
    } else if (field === 'created_at') {
      cmp = String(a.created_at || '').localeCompare(String(b.created_at || ''));
    } else {
      cmp = (Number(a.id) || 0) - (Number(b.id) || 0);
    }
    if (cmp === 0) {
      cmp = (a.title || a.file_name || '').localeCompare(b.title || b.file_name || '', undefined, { sensitivity: 'base' });
    }
    return cmp * dir;
  });

  return list;
}

function getDirPath(filePath) {
  if (!filePath) return '';
  const idx = Math.max(filePath.lastIndexOf('\\'), filePath.lastIndexOf('/'));
  return idx >= 0 ? filePath.slice(0, idx) : '';
}

function getBaseName(dirPath) {
  if (!dirPath) return tr('root_folder', 'Root Folder', 'Folder Utama');
  const trimmed = dirPath.replace(/[\\/]+$/, '');
  const idx = Math.max(trimmed.lastIndexOf('\\'), trimmed.lastIndexOf('/'));
  return idx >= 0 ? trimmed.slice(idx + 1) : trimmed;
}

// Progressive batch renderer using IntersectionObserver (eliminates massive initial DOM mount)
function mountProgressiveGrid(gridEl, sentinelEl, items, renderItemHtml, batchSize = 48) {
  let rendered = 0;
  let observer = null;

  function appendBatch() {
    if (rendered >= items.length) {
      if (sentinelEl) sentinelEl.hidden = true;
      return;
    }
    const end = Math.min(items.length, rendered + batchSize);
    const fragHtml = items.slice(rendered, end).map(renderItemHtml).join('');
    gridEl.insertAdjacentHTML('beforeend', fragHtml);
    rendered = end;
    if (sentinelEl) sentinelEl.hidden = rendered >= items.length;
  }

  gridEl.innerHTML = '';
  appendBatch();

  if (rendered < items.length && sentinelEl && typeof IntersectionObserver !== 'undefined') {
    const scrollRoot = gridEl.closest('.ss-viewport') || null;
    observer = new IntersectionObserver((entries) => {
      if (entries.some(e => e.isIntersecting)) {
        appendBatch();
      }
    }, { root: scrollRoot, rootMargin: '320px 0px' });
    observer.observe(sentinelEl);
  }

  return () => {
    if (observer) observer.disconnect();
  };
}

// =========================================================================
// MAIN LIBRARY VIEW (Tracks | Albums | Artists | Folders)
// =========================================================================
export function renderLibraryView(viewportEl, params = {}) {
  const initialState = store.getState();
  const activeTab = params?.tab || initialState.listenFilters?.libraryTab || 'tracks';

  let subCleanup = null;
  let tlHandle = null;
  let currentPlayableIds = [];
  let currentContextLabel = tr('nav_library', 'Library', 'Pustaka');

  // Local search/sort state for Albums & Artists grids
  let albumSearch = '';
  let albumSort = 'name';
  let artistSearch = '';
  let artistSort = 'tracks';
  let selectedFolderPath = initialState.listenFilters?.folderPath || '';

  function getTab() {
    return store.getState().listenFilters?.libraryTab || activeTab || 'tracks';
  }

  function updateHeaderCount(count, unitEn, unitId) {
    const countEl = viewportEl.querySelector('#ssLibHeaderCount');
    if (countEl) {
      countEl.textContent = `${count.toLocaleString()} ${tr(`unit_${unitEn}`, unitEn, unitId)}`;
    }
  }

  function mountShell() {
    const tab = getTab();
    viewportEl.innerHTML = `
      <div class="ss-view ss-library">
        <header class="ss-lib-header">
          <div class="ss-lib-header-left">
            <h1 class="ss-page-title">${escapeHtml(tr('nav_library', 'Library', 'Pustaka'))}</h1>
            <div class="ss-segmented" role="tablist">
              <button type="button" class="ss-seg-btn ${tab === 'tracks' ? 'is-active' : ''}" role="tab" data-lib-tab="tracks">
                ${getIcon('music')}<span>${escapeHtml(tr('lib_tab_tracks', 'Tracks', 'Lagu'))}</span>
              </button>
              <button type="button" class="ss-seg-btn ${tab === 'albums' ? 'is-active' : ''}" role="tab" data-lib-tab="albums">
                ${getIcon('disc')}<span>${escapeHtml(tr('lib_tab_albums', 'Albums', 'Album'))}</span>
              </button>
              <button type="button" class="ss-seg-btn ${tab === 'artists' ? 'is-active' : ''}" role="tab" data-lib-tab="artists">
                ${getIcon('users')}<span>${escapeHtml(tr('lib_tab_artists', 'Artists', 'Artis'))}</span>
              </button>
              <button type="button" class="ss-seg-btn ${tab === 'folders' ? 'is-active' : ''}" role="tab" data-lib-tab="folders">
                ${getIcon('folder')}<span>${escapeHtml(tr('lib_tab_folders', 'Folders', 'Folder'))}</span>
              </button>
            </div>
          </div>

          <div class="ss-lib-header-right">
            <span class="ss-lib-count ss-mono" id="ssLibHeaderCount"></span>
            <button type="button" class="ss-btn ss-btn--primary ss-btn--sm" data-lib-action="play-all">
              ${getIcon('play')}<span>${escapeHtml(tr('play_all', 'Play All', 'Putar Semua'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--secondary ss-btn--sm" data-lib-action="shuffle-all">
              ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
            </button>
          </div>
        </header>

        <div class="ss-lib-body" id="ssLibBody"></div>
      </div>
    `;
    renderTabContent();
  }

  function cleanupSub() {
    if (tlHandle) { tlHandle.destroy(); tlHandle = null; }
    if (subCleanup) { subCleanup(); subCleanup = null; }
  }

  function renderTabContent() {
    cleanupSub();
    const bodyEl = viewportEl.querySelector('#ssLibBody');
    if (!bodyEl) return;
    const tab = getTab();

    viewportEl.querySelectorAll('[data-lib-tab]').forEach(btn => {
      btn.classList.toggle('is-active', btn.dataset.libTab === tab);
    });

    if (tab === 'tracks') mountTracksTab(bodyEl);
    else if (tab === 'albums') mountAlbumsTab(bodyEl);
    else if (tab === 'artists') mountArtistsTab(bodyEl);
    else if (tab === 'folders') mountFoldersTab(bodyEl);
  }

  // --- TAB 1: TRACKS ---
  function mountTracksTab(bodyEl) {
    const st = store.getState();
    const allTracks = st.library.allTracks || [];
    const f = st.listenFilters || {};

    // Extract filter options from active library
    const parentGenres = [...new Set(allTracks.map(x => x.parent_genre).filter(Boolean))].sort();
    const coreGenres = [...new Set(allTracks.map(x => x.genre).filter(Boolean))].sort();
    const moods = [...new Set(allTracks.flatMap(x => Array.isArray(x.mood) ? x.mood : []).filter(Boolean))].sort();
    const decades = [...new Set(allTracks.map(x => x.decade || (x.release_year ? `${Math.floor(x.release_year / 10) * 10}s` : '')).filter(Boolean))].sort().reverse();

    const hasFilters = Boolean(f.search || f.parentGenre || f.genre || f.subGenre || f.mood || f.tempo || f.decade || f.likedOnly);

    bodyEl.innerHTML = `
      <div class="ss-filter-bar" id="ssLibFilterBar">
        <div class="ss-filter-search">
          <span class="ss-filter-search-icon">${getIcon('search')}</span>
          <input type="text"
                 id="ssLibSearchInput"
                 class="ss-input ss-filter-input"
                 value="${escapeHtml(f.search || '')}"
                 placeholder="${escapeHtml(tr('lib_filter_ph', 'Filter title, artist, album, genre...', 'Filter judul, artis, album, genre...'))}">
          <button type="button" class="ss-filter-clear-x" id="ssLibSearchClear" ${f.search ? '' : 'hidden'} aria-label="${escapeHtml(tr('clear', 'Clear', 'Hapus'))}">${getIcon('x')}</button>
        </div>

        <div class="ss-filter-pills">
          <select class="ss-filter-select ${f.parentGenre ? 'is-active' : ''}" data-filter-field="parentGenre" aria-label="${escapeHtml(tr('filter_parent_genre', 'Parent Genre', 'Genre Utama'))}">
            <option value="">${escapeHtml(tr('all_genres', 'All Genres', 'Semua Genre'))}</option>
            ${parentGenres.map(g => `<option value="${escapeHtml(g)}" ${f.parentGenre === g ? 'selected' : ''}>${escapeHtml(g)}</option>`).join('')}
          </select>

          ${coreGenres.length > 0 ? `
            <select class="ss-filter-select ${f.genre ? 'is-active' : ''}" data-filter-field="genre" aria-label="${escapeHtml(tr('filter_style', 'Style', 'Style'))}">
              <option value="">${escapeHtml(tr('all_styles', 'All Styles', 'Semua Style'))}</option>
              ${coreGenres.map(g => `<option value="${escapeHtml(g)}" ${f.genre === g ? 'selected' : ''}>${escapeHtml(g)}</option>`).join('')}
            </select>
          ` : ''}

          ${moods.length > 0 ? `
            <select class="ss-filter-select ${f.mood ? 'is-active' : ''}" data-filter-field="mood" aria-label="${escapeHtml(tr('filter_mood', 'Mood', 'Mood'))}">
              <option value="">${escapeHtml(tr('all_moods', 'All Moods', 'Semua Mood'))}</option>
              ${moods.map(m => `<option value="${escapeHtml(m)}" ${f.mood === m ? 'selected' : ''}>${escapeHtml(m)}</option>`).join('')}
            </select>
          ` : ''}

          <select class="ss-filter-select ${f.tempo ? 'is-active' : ''}" data-filter-field="tempo" aria-label="${escapeHtml(tr('filter_tempo', 'Tempo', 'Tempo'))}">
            <option value="">${escapeHtml(tr('all_tempos', 'All Tempos', 'Semua Tempo'))}</option>
            ${['Slow', 'Mid-tempo', 'Fast', 'Very Fast'].map(tp => `<option value="${tp}" ${f.tempo === tp ? 'selected' : ''}>${tp}</option>`).join('')}
          </select>

          ${decades.length > 0 ? `
            <select class="ss-filter-select ${f.decade ? 'is-active' : ''}" data-filter-field="decade" aria-label="${escapeHtml(tr('filter_decade', 'Decade', 'Dekade'))}">
              <option value="">${escapeHtml(tr('all_decades', 'All Eras', 'Semua Era'))}</option>
              ${decades.map(d => `<option value="${escapeHtml(d)}" ${f.decade === d ? 'selected' : ''}>${escapeHtml(d)}</option>`).join('')}
            </select>
          ` : ''}

          <button type="button" class="ss-pill ss-pill--rose ${f.likedOnly ? 'is-active' : ''}" data-filter-action="toggle-liked">
            ${f.likedOnly ? getIcon('heartFilled') : getIcon('heart')}
            <span>${escapeHtml(tr('filter_liked', 'Liked', 'Disukai'))}</span>
          </button>

          <div class="ss-filter-sort">
            <select class="ss-filter-select" data-filter-field="sortBy" aria-label="${escapeHtml(tr('sort_by', 'Sort by', 'Urutkan'))}">
              <option value="title" ${(f.sortBy || 'title') === 'title' ? 'selected' : ''}>${escapeHtml(tr('sort_title', 'Sort: Title', 'Urut: Judul'))}</option>
              <option value="artist" ${f.sortBy === 'artist' ? 'selected' : ''}>${escapeHtml(tr('sort_artist', 'Sort: Artist', 'Urut: Artis'))}</option>
              <option value="album" ${f.sortBy === 'album' ? 'selected' : ''}>${escapeHtml(tr('sort_album', 'Sort: Album', 'Urut: Album'))}</option>
              <option value="release_year" ${f.sortBy === 'release_year' ? 'selected' : ''}>${escapeHtml(tr('sort_year', 'Sort: Year', 'Urut: Tahun'))}</option>
              <option value="duration" ${f.sortBy === 'duration' ? 'selected' : ''}>${escapeHtml(tr('sort_duration', 'Sort: Duration', 'Urut: Durasi'))}</option>
              <option value="play_count" ${f.sortBy === 'play_count' ? 'selected' : ''}>${escapeHtml(tr('sort_plays', 'Sort: Plays', 'Urut: Diputar'))}</option>
              <option value="created_at" ${f.sortBy === 'created_at' ? 'selected' : ''}>${escapeHtml(tr('sort_recent', 'Sort: Added', 'Urut: Terbaru'))}</option>
            </select>
            <button type="button" class="ss-btn-icon" data-filter-action="toggle-sort-dir" title="${escapeHtml(tr('toggle_sort_dir', 'Toggle sort direction', 'Balik urutan'))}">
              ${getIcon('arrowUpDown')}
            </button>
          </div>

          <button type="button" class="ss-btn ss-btn--ghost ss-btn--sm" id="ssLibClearFiltersBtn" data-filter-action="clear-all" ${hasFilters ? '' : 'hidden'}>
            ${getIcon('x')}<span>${escapeHtml(tr('clear_filters', 'Clear', 'Reset'))}</span>
          </button>
        </div>
      </div>

      <div class="ss-lib-tracklist" id="ssLibTracklist"></div>
    `;

    const tlContainer = bodyEl.querySelector('#ssLibTracklist');
    const searchInput = bodyEl.querySelector('#ssLibSearchInput');
    const searchClear = bodyEl.querySelector('#ssLibSearchClear');
    const clearAllBtn = bodyEl.querySelector('#ssLibClearFiltersBtn');

    function applyFilterRender(nextFilters) {
      const stNow = store.getState();
      const tracksNow = stNow.library.allTracks || [];
      const flt = nextFilters || stNow.listenFilters || {};
      const filtered = filterAndSortTracks(tracksNow, flt);

      currentPlayableIds = filtered.map(x => x.id);
      currentContextLabel = tr('lib_tab_tracks', 'Library Tracks', 'Semua Lagu');
      updateHeaderCount(filtered.length, 'tracks', 'lagu');

      const anyActive = Boolean(flt.search || flt.parentGenre || flt.genre || flt.subGenre || flt.mood || flt.tempo || flt.decade || flt.likedOnly);
      if (clearAllBtn) clearAllBtn.hidden = !anyActive;
      if (searchClear) searchClear.hidden = !flt.search;

      bodyEl.querySelectorAll('.ss-filter-select[data-filter-field]').forEach(sel => {
        const fld = sel.dataset.filterField;
        if (fld !== 'sortBy') {
          sel.value = flt[fld] || '';
          sel.classList.toggle('is-active', Boolean(flt[fld]));
        } else {
          sel.value = flt.sortBy || 'title';
        }
      });
      const likedBtn = bodyEl.querySelector('[data-filter-action="toggle-liked"]');
      if (likedBtn) {
        likedBtn.classList.toggle('is-active', Boolean(flt.likedOnly));
        likedBtn.innerHTML = `${flt.likedOnly ? getIcon('heartFilled') : getIcon('heart')}<span>${escapeHtml(tr('filter_liked', 'Liked', 'Disukai'))}</span>`;
      }

      if (!tlHandle) {
        tlHandle = createTracklist(tlContainer, {
          tracks: filtered,
          contextLabel: currentContextLabel,
          sortable: true,
          sortBy: flt.sortBy || 'title',
          sortOrder: flt.sortOrder || 'asc',
          onSort: handleSortColumn,
          emptyActionLabel: anyActive ? tr('clear_filters', 'Clear Filters', 'Hapus Filter') : '',
          onEmptyAction: anyActive ? clearAllFilters : null
        });
      } else {
        tlHandle.update(filtered, {
          sortBy: flt.sortBy || 'title',
          sortOrder: flt.sortOrder || 'asc',
          emptyActionLabel: anyActive ? tr('clear_filters', 'Clear Filters', 'Hapus Filter') : '',
          onEmptyAction: anyActive ? clearAllFilters : null
        });
      }
    }

    function handleSortColumn(field) {
      const cur = store.getState().listenFilters || {};
      const nextOrder = (cur.sortBy === field && cur.sortOrder === 'asc') ? 'desc' : 'asc';
      store.setState({ listenFilters: { sortBy: field, sortOrder: nextOrder } });
    }

    function clearAllFilters() {
      if (searchInput) searchInput.value = '';
      store.setState({
        listenFilters: {
          search: '',
          parentGenre: '',
          genre: '',
          subGenre: '',
          mood: '',
          tempo: '',
          decade: '',
          likedOnly: false
        }
      });
    }

    const onSearchDebounced = debounce((val) => {
      store.setState({ listenFilters: { search: val } });
    }, 140);

    const onSearchInput = (e) => {
      const val = e.target.value;
      if (searchClear) searchClear.hidden = !val;
      onSearchDebounced(val);
    };

    const onFilterChange = (e) => {
      const sel = e.target.closest('[data-filter-field]');
      if (!sel) return;
      const field = sel.dataset.filterField;
      store.setState({ listenFilters: { [field]: sel.value } });
    };

    const onFilterClick = (e) => {
      if (e.target.closest('#ssLibSearchClear')) {
        if (searchInput) { searchInput.value = ''; searchInput.focus(); }
        onSearchDebounced.cancel();
        store.setState({ listenFilters: { search: '' } });
        return;
      }
      const btn = e.target.closest('[data-filter-action]');
      if (!btn) return;
      const act = btn.dataset.filterAction;
      const cur = store.getState().listenFilters || {};
      if (act === 'toggle-liked') {
        store.setState({ listenFilters: { likedOnly: !cur.likedOnly } });
      } else if (act === 'toggle-sort-dir') {
        store.setState({ listenFilters: { sortOrder: cur.sortOrder === 'desc' ? 'asc' : 'desc' } });
      } else if (act === 'clear-all') {
        clearAllFilters();
      }
    };

    searchInput?.addEventListener('input', onSearchInput);
    bodyEl.addEventListener('change', onFilterChange);
    bodyEl.addEventListener('click', onFilterClick);

    applyFilterRender(f);

    // Expose live filter sync hook on bodyEl
    bodyEl._applyFilters = applyFilterRender;

    subCleanup = () => {
      onSearchDebounced.cancel();
      searchInput?.removeEventListener('input', onSearchInput);
      bodyEl.removeEventListener('change', onFilterChange);
      bodyEl.removeEventListener('click', onFilterClick);
      delete bodyEl._applyFilters;
    };
  }

  // --- TAB 2: ALBUMS ---
  function mountAlbumsTab(bodyEl) {
    const allTracks = store.getState().library.allTracks || [];
    const allAlbums = aggregateAlbums(allTracks);
    let stopGridObserver = null;

    bodyEl.innerHTML = `
      <div class="ss-filter-bar">
        <div class="ss-filter-search">
          <span class="ss-filter-search-icon">${getIcon('search')}</span>
          <input type="text" id="ssAlbumSearchInput" class="ss-input ss-filter-input" value="${escapeHtml(albumSearch)}"
                 placeholder="${escapeHtml(tr('albums_filter_ph', 'Filter albums or artists...', 'Filter album atau artis...'))}">
        </div>
        <div class="ss-filter-pills">
          <select id="ssAlbumSortSelect" class="ss-filter-select">
            <option value="name" ${albumSort === 'name' ? 'selected' : ''}>${escapeHtml(tr('sort_name', 'Sort: Name', 'Urut: Nama'))}</option>
            <option value="artist" ${albumSort === 'artist' ? 'selected' : ''}>${escapeHtml(tr('sort_artist', 'Sort: Artist', 'Urut: Artis'))}</option>
            <option value="year" ${albumSort === 'year' ? 'selected' : ''}>${escapeHtml(tr('sort_year', 'Sort: Year', 'Urut: Tahun'))}</option>
            <option value="tracks" ${albumSort === 'tracks' ? 'selected' : ''}>${escapeHtml(tr('sort_track_count', 'Sort: Track Count', 'Urut: Jumlah Lagu'))}</option>
          </select>
        </div>
      </div>
      <div class="ss-card-grid ss-card-grid--albums" id="ssAlbumsGrid"></div>
      <div class="ss-grid-sentinel" id="ssAlbumsSentinel" hidden></div>
    `;

    const gridEl = bodyEl.querySelector('#ssAlbumsGrid');
    const sentinelEl = bodyEl.querySelector('#ssAlbumsSentinel');
    const searchInput = bodyEl.querySelector('#ssAlbumSearchInput');
    const sortSelect = bodyEl.querySelector('#ssAlbumSortSelect');

    function renderGrid() {
      if (stopGridObserver) { stopGridObserver(); stopGridObserver = null; }
      const q = albumSearch.trim().toLowerCase();
      let list = allAlbums.filter(al => !q || al.name.toLowerCase().includes(q) || al.artist.toLowerCase().includes(q));

      list.sort((a, b) => {
        if (albumSort === 'artist') return a.artist.localeCompare(b.artist) || a.name.localeCompare(b.name);
        if (albumSort === 'year') return (b.year || 0) - (a.year || 0) || a.name.localeCompare(b.name);
        if (albumSort === 'tracks') return b.trackCount - a.trackCount || a.name.localeCompare(b.name);
        return a.name.localeCompare(b.name);
      });

      updateHeaderCount(list.length, 'albums', 'album');
      currentPlayableIds = list.flatMap(al => al.tracks.map(x => x.id));
      currentContextLabel = tr('lib_tab_albums', 'Albums', 'Album');

      if (list.length === 0) {
        gridEl.innerHTML = `<div class="ss-empty-state"><div class="ss-empty-icon">${getIcon('disc')}</div><h3 class="ss-empty-title">${escapeHtml(tr('no_albums', 'No albums found', 'Album tidak ditemukan'))}</h3></div>`;
        return;
      }

      stopGridObserver = mountProgressiveGrid(gridEl, sentinelEl, list, (al) => `
        <article class="ss-card ss-album-card" data-album-open="${escapeHtml(al.name)}" data-album-artist="${escapeHtml(al.artist)}">
          <div class="ss-card-media">
            ${renderCover(al.coverTrack, 'full')}
            <div class="ss-card-hover-actions">
              <button type="button" class="ss-card-queue" data-album-queue="${escapeHtml(al.name)}" data-album-artist="${escapeHtml(al.artist)}" title="${escapeHtml(tr('add_to_queue', 'Add to Queue', 'Tambah ke Antrean'))}">
                ${getIcon('queue')}
              </button>
              <button type="button" class="ss-card-play" data-album-play="${escapeHtml(al.name)}" data-album-artist="${escapeHtml(al.artist)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(al.name)}">
                ${getIcon('play')}
              </button>
            </div>
          </div>
          <div class="ss-card-body">
            <h3 class="ss-card-title ss-clamp-2" title="${escapeHtml(al.name)}">${escapeHtml(al.name)}</h3>
            <p class="ss-card-sub" title="${escapeHtml(al.artist)}">${escapeHtml(al.artist)}</p>
            <div class="ss-card-meta ss-mono">${al.year ? `${al.year} · ` : ''}${al.trackCount} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
          </div>
        </article>
      `, 48);
    }

    const onSearchDeb = debounce((v) => { albumSearch = v; renderGrid(); }, 140);
    const onInput = (e) => onSearchDeb(e.target.value);
    const onSort = (e) => { albumSort = e.target.value; renderGrid(); };

    const findAlbumTracks = (name, artist) => {
      const match = allAlbums.find(al => al.name === name && (!artist || al.artist === artist))
        || allAlbums.find(al => al.name.toLowerCase() === name.toLowerCase());
      if (!match) return [];
      return [...match.tracks].sort((a, b) => (a.disc_number || 1) - (b.disc_number || 1) || (a.track_number || 9999) - (b.track_number || 9999));
    };

    const onClick = (e) => {
      const playBtn = e.target.closest('[data-album-play]');
      if (playBtn) {
        e.stopPropagation();
        const tracks = findAlbumTracks(playBtn.dataset.albumPlay, playBtn.dataset.albumArtist);
        if (tracks.length) {
          store.emit('player:playList', { trackIds: tracks.map(x => x.id), startIndex: 0, contextLabel: playBtn.dataset.albumPlay });
        }
        return;
      }
      const qBtn = e.target.closest('[data-album-queue]');
      if (qBtn) {
        e.stopPropagation();
        const tracks = findAlbumTracks(qBtn.dataset.albumQueue, qBtn.dataset.albumArtist);
        if (tracks.length) {
          store.emit('player:enqueue', { trackIds: tracks.map(x => x.id), position: 'end' });
        }
        return;
      }
      const card = e.target.closest('[data-album-open]');
      if (card) {
        navigate('album', { name: card.dataset.albumOpen, artist: card.dataset.albumArtist });
      }
    };

    const onContextMenu = (e) => {
      const card = e.target.closest('[data-album-open]');
      if (!card) return;
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'album',
        albumName: card.dataset.albumOpen,
        artistName: card.dataset.albumArtist || '',
        x: e.clientX,
        y: e.clientY
      });
    };

    searchInput?.addEventListener('input', onInput);
    sortSelect?.addEventListener('change', onSort);
    gridEl?.addEventListener('click', onClick);
    gridEl?.addEventListener('contextmenu', onContextMenu);
    renderGrid();

    subCleanup = () => {
      onSearchDeb.cancel();
      if (stopGridObserver) stopGridObserver();
      searchInput?.removeEventListener('input', onInput);
      sortSelect?.removeEventListener('change', onSort);
      gridEl?.removeEventListener('click', onClick);
      gridEl?.removeEventListener('contextmenu', onContextMenu);
    };
  }

  // --- TAB 3: ARTISTS ---
  function mountArtistsTab(bodyEl) {
    const allTracks = store.getState().library.allTracks || [];
    const allArtists = aggregateArtists(allTracks);
    let stopGridObserver = null;

    bodyEl.innerHTML = `
      <div class="ss-filter-bar">
        <div class="ss-filter-search">
          <span class="ss-filter-search-icon">${getIcon('search')}</span>
          <input type="text" id="ssArtistSearchInput" class="ss-input ss-filter-input" value="${escapeHtml(artistSearch)}"
                 placeholder="${escapeHtml(tr('artists_filter_ph', 'Filter artists...', 'Filter artis...'))}">
        </div>
        <div class="ss-filter-pills">
          <select id="ssArtistSortSelect" class="ss-filter-select">
            <option value="tracks" ${artistSort === 'tracks' ? 'selected' : ''}>${escapeHtml(tr('sort_track_count', 'Sort: Most Tracks', 'Urut: Lagu Terbanyak'))}</option>
            <option value="name" ${artistSort === 'name' ? 'selected' : ''}>${escapeHtml(tr('sort_name', 'Sort: Name', 'Urut: Nama'))}</option>
            <option value="albums" ${artistSort === 'albums' ? 'selected' : ''}>${escapeHtml(tr('sort_albums', 'Sort: Most Albums', 'Urut: Album Terbanyak'))}</option>
          </select>
        </div>
      </div>
      <div class="ss-card-grid ss-card-grid--artists" id="ssArtistsGrid"></div>
      <div class="ss-grid-sentinel" id="ssArtistsSentinel" hidden></div>
    `;

    const gridEl = bodyEl.querySelector('#ssArtistsGrid');
    const sentinelEl = bodyEl.querySelector('#ssArtistsSentinel');
    const searchInput = bodyEl.querySelector('#ssArtistSearchInput');
    const sortSelect = bodyEl.querySelector('#ssArtistSortSelect');

    function renderGrid() {
      if (stopGridObserver) { stopGridObserver(); stopGridObserver = null; }
      const q = artistSearch.trim().toLowerCase();
      let list = allArtists.filter(a => !q || a.name.toLowerCase().includes(q));

      list.sort((a, b) => {
        if (artistSort === 'name') return a.name.localeCompare(b.name);
        if (artistSort === 'albums') return b.albumCount - a.albumCount || b.trackCount - a.trackCount;
        return b.trackCount - a.trackCount || a.name.localeCompare(b.name);
      });

      updateHeaderCount(list.length, 'artists', 'artis');
      currentPlayableIds = allTracks.map(x => x.id);
      currentContextLabel = tr('lib_tab_artists', 'Artists', 'Artis');

      if (list.length === 0) {
        gridEl.innerHTML = `<div class="ss-empty-state"><div class="ss-empty-icon">${getIcon('users')}</div><h3 class="ss-empty-title">${escapeHtml(tr('no_artists', 'No artists found', 'Artis tidak ditemukan'))}</h3></div>`;
        return;
      }

      stopGridObserver = mountProgressiveGrid(gridEl, sentinelEl, list, (a) => `
        <article class="ss-artist-card ss-artist-card--grid" data-artist-open="${escapeHtml(a.name)}">
          <div class="ss-artist-avatar">
            ${renderCover(a.coverTrack, 'full')}
            <button type="button" class="ss-card-play" data-artist-play="${escapeHtml(a.name)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(a.name)}">
              ${getIcon('play')}
            </button>
          </div>
          <h3 class="ss-artist-name" title="${escapeHtml(a.name)}">${escapeHtml(a.name)}</h3>
          <div class="ss-artist-meta ss-mono">
            ${a.trackCount} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}${a.albumCount > 0 ? ` · ${a.albumCount} ${escapeHtml(tr('albums_unit', 'alb', 'alb'))}` : ''}
          </div>
        </article>
      `, 48);
    }

    const onSearchDeb = debounce((v) => { artistSearch = v; renderGrid(); }, 140);
    const onInput = (e) => onSearchDeb(e.target.value);
    const onSort = (e) => { artistSort = e.target.value; renderGrid(); };

    const onClick = (e) => {
      const playBtn = e.target.closest('[data-artist-play]');
      if (playBtn) {
        e.stopPropagation();
        const name = playBtn.dataset.artistPlay;
        const entry = allArtists.find(a => a.name === name);
        if (entry && entry.tracks.length) {
          store.emit('player:playList', { trackIds: entry.tracks.map(x => x.id), startIndex: 0, contextLabel: name });
        }
        return;
      }
      const card = e.target.closest('[data-artist-open]');
      if (card) {
        navigate('artist', { name: card.dataset.artistOpen });
      }
    };

    const onContextMenu = (e) => {
      const card = e.target.closest('[data-artist-open]');
      if (!card) return;
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'artist',
        artistName: card.dataset.artistOpen,
        x: e.clientX,
        y: e.clientY
      });
    };

    searchInput?.addEventListener('input', onInput);
    sortSelect?.addEventListener('change', onSort);
    gridEl?.addEventListener('click', onClick);
    gridEl?.addEventListener('contextmenu', onContextMenu);
    renderGrid();

    subCleanup = () => {
      onSearchDeb.cancel();
      if (stopGridObserver) stopGridObserver();
      searchInput?.removeEventListener('input', onInput);
      sortSelect?.removeEventListener('change', onSort);
      gridEl?.removeEventListener('click', onClick);
      gridEl?.removeEventListener('contextmenu', onContextMenu);
    };
  }

  // --- TAB 4: FOLDERS ---
  function mountFoldersTab(bodyEl) {
    const st = store.getState();
    const allTracks = st.library.allTracks || [];
    const tracksById = st.library.tracksById || new Map();
    let cancelled = false;

    // Group tracks by directory immediately (client-side fallback + merged with /api/folders)
    function buildClientFolders() {
      const dirMap = new Map();
      for (const trk of allTracks) {
        const dir = getDirPath(trk.file_path);
        if (!dirMap.has(dir)) {
          dirMap.set(dir, { path: dir, name: getBaseName(dir), tracks: [], coverTrack: null });
        }
        const entry = dirMap.get(dir);
        entry.tracks.push(trk);
        if (!entry.coverTrack && Number(trk.has_cover) === 1) entry.coverTrack = trk;
      }
      return [...dirMap.values()].sort((a, b) => b.tracks.length - a.tracks.length || a.name.localeCompare(b.name));
    }

    let folders = buildClientFolders();
    let rootPathDisplay = folders[0]?.path || '';

    function renderFoldersUI() {
      if (cancelled) return;
      if (tlHandle) { tlHandle.destroy(); tlHandle = null; }

      // If only 1 folder exists (e.g. flat 2020s directory), show it expanded immediately
      const autoExpandSingle = folders.length === 1;
      const activeFolder = selectedFolderPath
        ? folders.find(f => f.path === selectedFolderPath)
        : (autoExpandSingle ? folders[0] : null);

      if (activeFolder) {
        const tracks = activeFolder.tracks;
        const totalDur = tracks.reduce((a, b) => a + (Number(b.duration) || 0), 0);
        currentPlayableIds = tracks.map(x => x.id);
        currentContextLabel = activeFolder.name;
        updateHeaderCount(tracks.length, 'tracks', 'lagu');

        bodyEl.innerHTML = `
          <div class="ss-folder-banner">
            <div class="ss-folder-banner-left">
              ${!autoExpandSingle ? `
                <button type="button" class="ss-btn ss-btn--ghost ss-btn--sm" data-folder-action="back">
                  ${getIcon('chevronLeft')}<span>${escapeHtml(tr('all_folders', 'All Folders', 'Semua Folder'))}</span>
                </button>
              ` : ''}
              <div class="ss-folder-banner-icon">${getIcon('folder')}</div>
              <div class="ss-folder-banner-meta">
                <h2 class="ss-folder-banner-name">${escapeHtml(activeFolder.name)}</h2>
                <div class="ss-folder-banner-path ss-mono" title="${escapeHtml(activeFolder.path)}">${escapeHtml(activeFolder.path)}</div>
              </div>
            </div>
            <div class="ss-folder-banner-right">
              <span class="ss-badge">${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))} · ${escapeHtml(formatDurationLong(totalDur))}</span>
              <button type="button" class="ss-btn ss-btn--primary ss-btn--sm" data-folder-play="${escapeHtml(activeFolder.path)}">
                ${getIcon('play')}<span>${escapeHtml(tr('play_folder', 'Play Folder', 'Putar Folder'))}</span>
              </button>
              <button type="button" class="ss-btn ss-btn--secondary ss-btn--sm" data-folder-shuffle="${escapeHtml(activeFolder.path)}">
                ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
              </button>
            </div>
          </div>
          <div class="ss-folder-tracklist" id="ssFolderTracklist"></div>
        `;
        const tlEl = bodyEl.querySelector('#ssFolderTracklist');
        tlHandle = createTracklist(tlEl, {
          tracks,
          contextLabel: activeFolder.name
        });
        return;
      }

      updateHeaderCount(folders.length, 'folders', 'folder');
      currentPlayableIds = allTracks.map(x => x.id);
      currentContextLabel = tr('lib_tab_folders', 'Folders', 'Folder');

      bodyEl.innerHTML = `
        ${rootPathDisplay ? `
          <div class="ss-folder-root-pill ss-mono">
            ${getIcon('hardDrive')}
            <span>${escapeHtml(rootPathDisplay)}</span>
          </div>
        ` : ''}
        <div class="ss-folder-grid">
          ${folders.map(f => {
            const previews = f.tracks.filter(tItem => Number(tItem.has_cover) === 1).slice(0, 4);
            return `
              <article class="ss-folder-card" data-folder-open="${escapeHtml(f.path)}">
                <div class="ss-folder-card-art">
                  ${buildCoverMosaicHtml(previews, f.name)}
                </div>
                <div class="ss-folder-card-info">
                  <div class="ss-folder-card-name" title="${escapeHtml(f.name)}">${escapeHtml(f.name)}</div>
                  <div class="ss-folder-card-path ss-mono" title="${escapeHtml(f.path)}">${escapeHtml(f.relativePath || f.path)}</div>
                  <div class="ss-folder-card-count ss-mono">${f.tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
                </div>
                <div class="ss-folder-card-actions">
                  <button type="button" class="ss-btn-icon" data-folder-shuffle="${escapeHtml(f.path)}" title="${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}">${getIcon('shuffle')}</button>
                  <button type="button" class="ss-btn-icon ss-folder-play-btn" data-folder-play="${escapeHtml(f.path)}" title="${escapeHtml(tr('play_folder', 'Play Folder', 'Putar Folder'))}">${getIcon('play')}</button>
                </div>
              </article>
            `;
          }).join('')}
        </div>
      `;
    }

    // Also query /api/folders to get authoritative root_path & relative_path
    api.getFolders().then(res => {
      if (cancelled || !res) return;
      if (res.root_path) rootPathDisplay = res.root_path;
      if (Array.isArray(res.folders) && res.folders.length > 0) {
        const clientMap = new Map(folders.map(f => [f.path.toLowerCase(), f]));
        folders = res.folders.map(rf => {
          const existing = clientMap.get((rf.path || '').toLowerCase());
          const matchedTracks = existing
            ? existing.tracks
            : allTracks.filter(x => getDirPath(x.file_path).toLowerCase() === (rf.path || '').toLowerCase());
          const coverTrack = rf.cover_track_id ? tracksById.get(Number(rf.cover_track_id)) : matchedTracks.find(x => Number(x.has_cover) === 1);
          return {
            path: rf.path,
            relativePath: rf.relative_path || rf.name,
            name: rf.name || getBaseName(rf.path),
            tracks: matchedTracks,
            coverTrack
          };
        }).filter(f => f.tracks.length > 0);
        if (folders.length === 0) folders = buildClientFolders();
        renderFoldersUI();
      }
    }).catch(() => {});

    const onClick = (e) => {
      if (e.target.closest('[data-folder-action="back"]')) {
        selectedFolderPath = '';
        store.setState({ listenFilters: { folderPath: '' } });
        renderFoldersUI();
        return;
      }
      const playBtn = e.target.closest('[data-folder-play]');
      if (playBtn) {
        e.stopPropagation();
        const f = folders.find(x => x.path === playBtn.dataset.folderPlay);
        if (f && f.tracks.length) {
          store.emit('player:playList', { trackIds: f.tracks.map(x => x.id), startIndex: 0, contextLabel: f.name });
        }
        return;
      }
      const shufBtn = e.target.closest('[data-folder-shuffle]');
      if (shufBtn) {
        e.stopPropagation();
        const f = folders.find(x => x.path === shufBtn.dataset.folderShuffle);
        if (f && f.tracks.length) {
          store.emit('player:playList', { trackIds: f.tracks.map(x => x.id), shuffle: true, contextLabel: f.name });
        }
        return;
      }
      const card = e.target.closest('[data-folder-open]');
      if (card) {
        selectedFolderPath = card.dataset.folderOpen;
        store.setState({ listenFilters: { folderPath: selectedFolderPath } });
        renderFoldersUI();
      }
    };

    bodyEl.addEventListener('click', onClick);
    renderFoldersUI();

    subCleanup = () => {
      cancelled = true;
      bodyEl.removeEventListener('click', onClick);
    };
  }

  function onHeaderClick(e) {
    const tabBtn = e.target.closest('[data-lib-tab]');
    if (tabBtn) {
      const nextTab = tabBtn.dataset.libTab;
      if (nextTab !== getTab()) {
        store.setState({ listenFilters: { libraryTab: nextTab } });
        navigate('library', { tab: nextTab }, { replace: true });
        renderTabContent();
      }
      return;
    }
    const actBtn = e.target.closest('[data-lib-action]');
    if (!actBtn) return;
    const act = actBtn.dataset.libAction;
    if (currentPlayableIds.length === 0) return;
    if (act === 'play-all') {
      store.emit('player:playList', { trackIds: currentPlayableIds, startIndex: 0, contextLabel: currentContextLabel });
    } else if (act === 'shuffle-all') {
      store.emit('player:playList', { trackIds: currentPlayableIds, shuffle: true, contextLabel: currentContextLabel });
    }
  }

  viewportEl.addEventListener('click', onHeaderClick);
  mountShell();

  return {
    onFiltersChange(nextFilters) {
      const bodyEl = viewportEl.querySelector('#ssLibBody');
      if (getTab() === 'tracks' && bodyEl && typeof bodyEl._applyFilters === 'function') {
        bodyEl._applyFilters(nextFilters);
      } else {
        renderTabContent();
      }
    },
    onPlaybackChange(player) {
      tlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying);
    },
    onLikeChange(trackId, isLiked) {
      tlHandle?.updateLikeState(trackId, isLiked);
    },
    cleanup() {
      viewportEl.removeEventListener('click', onHeaderClick);
      cleanupSub();
    }
  };
}

// =========================================================================
// ALBUM DETAIL VIEW
// =========================================================================
export function renderAlbumDetailView(viewportEl, params = {}) {
  const allTracks = store.getState().library.allTracks || [];
  const albumName = params?.name || params?.album || '';
  const artistHint = params?.artist || '';

  let tracks = allTracks.filter(trk => (trk.album || '').toLowerCase() === albumName.toLowerCase());
  if (artistHint && tracks.length > 0) {
    const byArtist = tracks.filter(trk => {
      const info = getArtistInfo(trk);
      return info.primary.toLowerCase() === artistHint.toLowerCase()
        || (trk.album_artist || '').toLowerCase() === artistHint.toLowerCase();
    });
    if (byArtist.length > 0) tracks = byArtist;
  }

  tracks.sort((a, b) =>
    (Number(a.disc_number) || 1) - (Number(b.disc_number) || 1) ||
    (Number(a.track_number) || 9999) - (Number(b.track_number) || 9999) ||
    (a.title || a.file_name || '').localeCompare(b.title || b.file_name || '')
  );

  if (tracks.length === 0) {
    viewportEl.innerHTML = `
      <div class="ss-view ss-detail">
        <div class="ss-empty-state">
          <div class="ss-empty-icon">${getIcon('disc')}</div>
          <h3 class="ss-empty-title">${escapeHtml(tr('album_not_found', 'Album not found', 'Album tidak ditemukan'))}</h3>
          <button type="button" class="ss-btn ss-btn--secondary" data-action="back-albums">${escapeHtml(tr('back_to_albums', 'Browse Albums', 'Lihat Semua Album'))}</button>
        </div>
      </div>
    `;
    const onEmptyClick = (e) => {
      if (e.target.closest('[data-action="back-albums"]')) navigate('library', { tab: 'albums' });
    };
    viewportEl.addEventListener('click', onEmptyClick);
    return { cleanup() { viewportEl.removeEventListener('click', onEmptyClick); } };
  }

  const coverTrack = tracks.find(x => Number(x.has_cover) === 1) || tracks[0];
  const primaryArtist = artistHint || getArtistInfo(tracks[0]).primary;
  const year = tracks.find(x => x.release_year)?.release_year || null;
  const totalDur = tracks.reduce((a, b) => a + (Number(b.duration) || 0), 0);
  const genres = [...new Set(tracks.map(x => x.genre || x.parent_genre).filter(Boolean))].slice(0, 3);
  const trackIds = tracks.map(x => x.id);

  // Other albums by the same primary artist
  const moreAlbums = aggregateAlbums(allTracks)
    .filter(al => al.artist.toLowerCase() === primaryArtist.toLowerCase() && al.name.toLowerCase() !== albumName.toLowerCase())
    .slice(0, 6);

  viewportEl.innerHTML = `
    <div class="ss-view ss-detail ss-album-detail">
      <section class="ss-detail-hero">
        <div class="ss-detail-art ss-detail-art--square">${renderCover(coverTrack, 'full')}</div>
        <div class="ss-detail-meta">
          <div class="ss-hero-eyebrow ss-mono">${escapeHtml(tr('eyebrow_album', 'ALBUM', 'ALBUM'))}${year ? ` · ${year}` : ''}</div>
          <h1 class="ss-detail-title">${escapeHtml(albumName)}</h1>
          <div class="ss-detail-byline">
            <button type="button" class="ss-detail-artist-btn" data-action="goto-artist" data-artist="${escapeHtml(primaryArtist)}">
              ${escapeHtml(primaryArtist)}
            </button>
            <span class="ss-dot">·</span>
            <span class="ss-mono">${tracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span>
            <span class="ss-dot">·</span>
            <span class="ss-mono">${escapeHtml(formatDurationLong(totalDur))}</span>
          </div>
          ${genres.length > 0 ? `
            <div class="ss-detail-tags">
              ${genres.map(g => `<span class="ss-badge">${escapeHtml(g)}</span>`).join('')}
            </div>
          ` : ''}
          <div class="ss-hero-actions">
            <button type="button" class="ss-btn ss-btn--primary" data-action="play-album">
              ${getIcon('play')}<span>${escapeHtml(tr('play', 'Play', 'Putar'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="shuffle-album">
              ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="queue-album">
              ${getIcon('queue')}<span>${escapeHtml(tr('add_to_queue', 'Add to Queue', 'Tambah ke Antrean'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="radio-album">
              ${getIcon('radio')}<span>${escapeHtml(tr('start_radio', 'Radio', 'Radio'))}</span>
            </button>
          </div>
        </div>
      </section>

      <section class="ss-detail-tracks" id="ssAlbumTracklist"></section>

      ${moreAlbums.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('more_by_artist', 'More by {name}', 'Lainnya dari {name}', { name: primaryArtist }))}</h2>
          </div>
          <div class="ss-shelf">
            ${moreAlbums.map(al => `
              <article class="ss-card ss-album-card" data-action="open-album" data-album="${escapeHtml(al.name)}" data-artist="${escapeHtml(al.artist)}">
                <div class="ss-card-media">${renderCover(al.coverTrack, 'full')}</div>
                <div class="ss-card-body">
                  <h3 class="ss-card-title" title="${escapeHtml(al.name)}">${escapeHtml(al.name)}</h3>
                  <div class="ss-card-meta ss-mono">${al.year ? `${al.year} · ` : ''}${al.trackCount} ${escapeHtml(al.trackCount === 1 ? tr('track_unit', 'track', 'lagu') : tr('tracks_unit', 'tracks', 'lagu'))}</div>
                </div>
              </article>
            `).join('')}
          </div>
        </section>
      ` : ''}
    </div>
  `;

  const tlHandle = createTracklist(viewportEl.querySelector('#ssAlbumTracklist'), {
    tracks,
    contextLabel: albumName,
    hideAlbum: true,
    showTrackNumber: true
  });

  function onClick(e) {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    const act = el.dataset.action;
    if (act === 'play-album') {
      store.emit('player:playList', { trackIds, startIndex: 0, contextLabel: albumName });
    } else if (act === 'shuffle-album') {
      store.emit('player:playList', { trackIds, shuffle: true, contextLabel: albumName });
    } else if (act === 'queue-album') {
      store.emit('player:enqueue', { trackIds, position: 'end' });
    } else if (act === 'radio-album') {
      store.emit('player:startRadio', { trackId: tracks[0].id });
      navigate('radio', { seedTrackId: tracks[0].id, fromEngine: true });
    } else if (act === 'goto-artist') {
      navigate('artist', { name: el.dataset.artist });
    } else if (act === 'open-album') {
      navigate('album', { name: el.dataset.album, artist: el.dataset.artist });
    }
  }

  function onContextMenu(e) {
    const albumCard = e.target.closest('[data-action="open-album"]');
    if (albumCard && albumCard.dataset.album) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'album',
        albumName: albumCard.dataset.album,
        artistName: albumCard.dataset.artist || primaryArtist,
        x: e.clientX,
        y: e.clientY
      });
    }
  }

  viewportEl.addEventListener('click', onClick);
  viewportEl.addEventListener('contextmenu', onContextMenu);

  return {
    onPlaybackChange(player) { tlHandle.updatePlayingState(player?.currentTrackId, player?.isPlaying); },
    onLikeChange(trackId, isLiked) { tlHandle.updateLikeState(trackId, isLiked); },
    cleanup() {
      tlHandle.destroy();
      viewportEl.removeEventListener('click', onClick);
      viewportEl.removeEventListener('contextmenu', onContextMenu);
    }
  };
}

// =========================================================================
// ARTIST DETAIL VIEW
// =========================================================================
export function renderArtistDetailView(viewportEl, params = {}) {
  const allTracks = store.getState().library.allTracks || [];
  const artistName = params?.name || params?.artist || '';
  const target = artistName.toLowerCase();

  const primaryTracks = [];
  const featuredTracks = [];

  for (const trk of allTracks) {
    const info = parseArtists(trk.artist || '', trk.album_artist || '');
    if (info.primary.toLowerCase() === target) {
      primaryTracks.push(trk);
    } else if (info.all.some(a => a.toLowerCase() === target)) {
      featuredTracks.push(trk);
    }
  }

  const combinedTracks = [...primaryTracks, ...featuredTracks];
  if (combinedTracks.length === 0) {
    viewportEl.innerHTML = `
      <div class="ss-view ss-detail">
        <div class="ss-empty-state">
          <div class="ss-empty-icon">${getIcon('users')}</div>
          <h3 class="ss-empty-title">${escapeHtml(tr('artist_not_found', 'Artist not found', 'Artis tidak ditemukan'))}</h3>
          <button type="button" class="ss-btn ss-btn--secondary" data-action="back-artists">${escapeHtml(tr('back_to_artists', 'Browse Artists', 'Lihat Semua Artis'))}</button>
        </div>
      </div>
    `;
    const onEmptyClick = (e) => {
      if (e.target.closest('[data-action="back-artists"]')) navigate('library', { tab: 'artists' });
    };
    viewportEl.addEventListener('click', onEmptyClick);
    return { cleanup() { viewportEl.removeEventListener('click', onEmptyClick); } };
  }

  // Sort primary tracks by play_count desc -> liked -> title
  const topTracks = [...(primaryTracks.length ? primaryTracks : featuredTracks)].sort((a, b) =>
    (Number(b.play_count) || 0) - (Number(a.play_count) || 0) ||
    (Number(b.is_liked) || 0) - (Number(a.is_liked) || 0) ||
    (a.title || a.file_name || '').localeCompare(b.title || b.file_name || '')
  );

  const coverTrack = topTracks.find(x => Number(x.has_cover) === 1) || combinedTracks[0];
  const artistAlbums = aggregateAlbums(primaryTracks.length ? primaryTracks : featuredTracks)
    .sort((a, b) => (b.year || 0) - (a.year || 0) || b.trackCount - a.trackCount);

  const genreCounts = new Map();
  combinedTracks.forEach(x => {
    if (x.parent_genre) genreCounts.set(x.parent_genre, (genreCounts.get(x.parent_genre) || 0) + 1);
    if (x.genre && x.genre !== x.parent_genre) genreCounts.set(x.genre, (genreCounts.get(x.genre) || 0) + 1);
  });
  const topGenres = [...genreCounts.entries()].sort((a, b) => b[1] - a[1]).slice(0, 4).map(([g]) => g);
  const topGenreSet = new Set(topGenres.map(g => g.toLowerCase()));

  // Related artists (collaborators first, then shared genres)
  const collabScores = new Map();
  combinedTracks.forEach(trk => {
    const info = parseArtists(trk.artist || '', trk.album_artist || '');
    info.all.forEach(a => {
      const k = a.toLowerCase();
      if (k !== target) collabScores.set(k, (collabScores.get(k) || 0) + 5);
    });
  });

  const relatedArtists = aggregateArtists(allTracks)
    .filter(a => a.name.toLowerCase() !== target)
    .map(a => {
      let score = collabScores.get(a.name.toLowerCase()) || 0;
      a.genres.forEach(g => { if (topGenreSet.has(g.toLowerCase())) score += 2; });
      return { artist: a, score };
    })
    .filter(item => item.score > 0)
    .sort((a, b) => b.score - a.score || b.artist.trackCount - a.artist.trackCount)
    .slice(0, 8)
    .map(item => item.artist);

  let showAllTop = topTracks.length <= 6;
  let topTlHandle = null;
  let featTlHandle = null;

  viewportEl.innerHTML = `
    <div class="ss-view ss-detail ss-artist-detail">
      <section class="ss-detail-hero ss-detail-hero--artist">
        <div class="ss-detail-art ss-detail-art--round">${renderCover(coverTrack, 'full')}</div>
        <div class="ss-detail-meta">
          <div class="ss-hero-eyebrow ss-mono">${escapeHtml(tr('eyebrow_artist', 'ARTIST', 'ARTIS'))}</div>
          <h1 class="ss-detail-title">${escapeHtml(artistName)}</h1>
          <div class="ss-detail-byline ss-mono">
            <span>${primaryTracks.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</span>
            ${featuredTracks.length > 0 ? `<span class="ss-dot">·</span><span>${featuredTracks.length} ${escapeHtml(tr('featured_unit', 'featured', 'kolaborasi'))}</span>` : ''}
            <span class="ss-dot">·</span>
            <span>${artistAlbums.length} ${escapeHtml(tr('albums_unit', 'albums', 'album'))}</span>
          </div>
          ${topGenres.length > 0 ? `
            <div class="ss-detail-tags">
              ${topGenres.map(g => `<span class="ss-badge">${escapeHtml(g)}</span>`).join('')}
            </div>
          ` : ''}
          <div class="ss-hero-actions">
            <button type="button" class="ss-btn ss-btn--primary" data-action="play-top">
              ${getIcon('play')}<span>${escapeHtml(tr('play_top', 'Play Top Tracks', 'Putar Teratas'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="shuffle-artist">
              ${getIcon('shuffle')}<span>${escapeHtml(tr('shuffle', 'Shuffle', 'Acak'))}</span>
            </button>
            <button type="button" class="ss-btn ss-btn--glass" data-action="artist-radio">
              ${getIcon('radio')}<span>${escapeHtml(tr('artist_radio', 'Artist Radio', 'Radio Artis'))}</span>
            </button>
          </div>
        </div>
      </section>

      <!-- Top Tracks -->
      <section class="ss-section">
        <div class="ss-section-head">
          <h2 class="ss-section-title">${escapeHtml(tr('artist_top_tracks', 'Top Tracks', 'Lagu Teratas'))}</h2>
          ${topTracks.length > 6 ? `
            <button type="button" class="ss-link-btn" id="ssArtistToggleAllBtn" data-action="toggle-show-all">
              ${escapeHtml(tr('show_all_n', 'Show All ({n})', 'Tampilkan Semua ({n})', { n: topTracks.length }))}
            </button>
          ` : ''}
        </div>
        <div id="ssArtistTopTracks"></div>
      </section>

      <!-- Albums Shelf -->
      ${artistAlbums.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('lib_tab_albums', 'Albums', 'Album'))}</h2>
            <span class="ss-section-count ss-mono">${artistAlbums.length}</span>
          </div>
          <div class="ss-shelf">
            ${artistAlbums.map(al => `
              <article class="ss-card ss-album-card" data-action="open-album" data-album="${escapeHtml(al.name)}" data-artist="${escapeHtml(artistName)}">
                <div class="ss-card-media">
                  ${renderCover(al.coverTrack, 'full')}
                  <button type="button" class="ss-card-play" data-action="play-artist-album" data-album="${escapeHtml(al.name)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(al.name)}">
                    ${getIcon('play')}
                  </button>
                </div>
                <div class="ss-card-body">
                  <h3 class="ss-card-title" title="${escapeHtml(al.name)}">${escapeHtml(al.name)}</h3>
                  <div class="ss-card-meta ss-mono">${al.year ? `${al.year} · ` : ''}${al.trackCount} ${escapeHtml(al.trackCount === 1 ? tr('track_unit', 'track', 'lagu') : tr('tracks_unit', 'tracks', 'lagu'))}</div>
                </div>
              </article>
            `).join('')}
          </div>
        </section>
      ` : ''}

      <!-- Featured Appearances -->
      ${featuredTracks.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('artist_appears_on', 'Appears On & Collaborations', 'Kolaborasi & Penampilan'))}</h2>
            <span class="ss-section-count ss-mono">${featuredTracks.length}</span>
          </div>
          <div id="ssArtistFeaturedTracks"></div>
        </section>
      ` : ''}

      <!-- Related Artists -->
      ${relatedArtists.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('artist_related', 'Related in Your Library', 'Artis Terkait di Pustaka'))}</h2>
          </div>
          <div class="ss-shelf ss-shelf--artists">
            ${relatedArtists.map(rel => `
              <article class="ss-artist-card" data-action="open-artist" data-artist="${escapeHtml(rel.name)}">
                <div class="ss-artist-avatar">${renderCover(rel.coverTrack, 'full')}</div>
                <h3 class="ss-artist-name" title="${escapeHtml(rel.name)}">${escapeHtml(rel.name)}</h3>
                <div class="ss-artist-meta ss-mono">${rel.trackCount} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
              </article>
            `).join('')}
          </div>
        </section>
      ` : ''}
    </div>
  `;

  function mountTopList() {
    if (topTlHandle) { topTlHandle.destroy(); topTlHandle = null; }
    const slice = showAllTop ? topTracks : topTracks.slice(0, 5);
    topTlHandle = createTracklist(viewportEl.querySelector('#ssArtistTopTracks'), {
      tracks: slice,
      contextLabel: artistName,
      compact: !showAllTop
    });
  }

  mountTopList();

  if (featuredTracks.length > 0) {
    featTlHandle = createTracklist(viewportEl.querySelector('#ssArtistFeaturedTracks'), {
      tracks: featuredTracks,
      contextLabel: `${artistName} · ${tr('artist_appears_on', 'Collaborations', 'Kolaborasi')}`,
      compact: featuredTracks.length <= 12
    });
  }

  function onClick(e) {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    const act = el.dataset.action;

    if (act === 'play-top') {
      store.emit('player:playList', { trackIds: topTracks.map(x => x.id), startIndex: 0, contextLabel: artistName });
    } else if (act === 'shuffle-artist') {
      store.emit('player:playList', { trackIds: combinedTracks.map(x => x.id), shuffle: true, contextLabel: artistName });
    } else if (act === 'artist-radio') {
      store.emit('player:startRadio', { trackId: topTracks[0].id });
      navigate('radio', { seedTrackId: topTracks[0].id, fromEngine: true });
    } else if (act === 'toggle-show-all') {
      showAllTop = !showAllTop;
      el.textContent = showAllTop
        ? tr('show_less', 'Show Top 5', 'Tampilkan 5 Teratas')
        : tr('show_all_n', 'Show All ({n})', 'Tampilkan Semua ({n})', { n: topTracks.length });
      mountTopList();
    } else if (act === 'play-artist-album') {
      e.stopPropagation();
      const al = artistAlbums.find(x => x.name === el.dataset.album);
      if (al && al.tracks.length) {
        store.emit('player:playList', { trackIds: al.tracks.map(x => x.id), startIndex: 0, contextLabel: al.name });
      }
    } else if (act === 'open-album') {
      navigate('album', { name: el.dataset.album, artist: el.dataset.artist });
    } else if (act === 'open-artist') {
      navigate('artist', { name: el.dataset.artist });
    }
  }

  function onContextMenu(e) {
    const albumCard = e.target.closest('[data-action="open-album"]');
    if (albumCard && albumCard.dataset.album) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'album',
        albumName: albumCard.dataset.album,
        artistName: albumCard.dataset.artist || artistName,
        x: e.clientX,
        y: e.clientY
      });
      return;
    }
    const artistCard = e.target.closest('[data-action="open-artist"]');
    if (artistCard && artistCard.dataset.artist) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'artist',
        artistName: artistCard.dataset.artist,
        x: e.clientX,
        y: e.clientY
      });
    }
  }

  viewportEl.addEventListener('click', onClick);
  viewportEl.addEventListener('contextmenu', onContextMenu);

  return {
    onPlaybackChange(player) {
      topTlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying);
      featTlHandle?.updatePlayingState(player?.currentTrackId, player?.isPlaying);
    },
    onLikeChange(trackId, isLiked) {
      topTlHandle?.updateLikeState(trackId, isLiked);
      featTlHandle?.updateLikeState(trackId, isLiked);
    },
    cleanup() {
      topTlHandle?.destroy();
      featTlHandle?.destroy();
      viewportEl.removeEventListener('click', onClick);
      viewportEl.removeEventListener('contextmenu', onContextMenu);
    }
  };
}

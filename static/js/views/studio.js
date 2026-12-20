// SoundScope v3 "Obsidian Reference" — Studio Mode (AI Tagger & Library Manager)
// Strict lazy rendering: zero DOM rows mounted while mode === 'listen'.
// Windowed 44px virtualized table, strict studioFilters isolation, O(1) playing-row
// highlight, Shift+Click range selection across full filtered set, delegated events.

import { store } from '../state.js';
import { api } from '../api.js';
import { t, getLanguage } from '../i18n.js';
import { escapeHtml, debounce, renderCover, ICONS } from '../utils.js';
import { showToast } from '../ui/toast.js';
import {
  initBatchRunner,
  analyzeSingleTrack,
  analyzeTrackAudio,
  runBatchAnalysis,
  applySingleTrackTags,
  runBatchApplyTags,
} from '../studio/batch-runner.js';
import {
  initTagEditor,
  openEditTrackModal,
  openBatchEditModal,
  openTaxonomyBrowserModal,
} from '../studio/tag-editor.js';

const ROW_HEIGHT = 44;
const OVERSCAN = 8;

const STATUS_RANK = { unprocessed: 0, analyzed: 1, saved: 2 };

function tr(key, en, id, params = {}) {
  const translated = t(key, params);
  if (translated && translated !== key) return translated;
  let str = getLanguage() === 'id' ? id : en;
  for (const [k, v] of Object.entries(params)) {
    str = str.replace(new RegExp(`\\{${k}\\}`, 'g'), String(v));
  }
  return str;
}

function parseCsv(val) {
  return String(val || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
}

function extractTempoBpm(tempoStr) {
  if (!tempoStr) return -1;
  const m = String(tempoStr).match(/(\d{2,3})/);
  if (m) return parseInt(m[1], 10);
  const low = String(tempoStr).toLowerCase();
  if (low.includes('very fast')) return 155;
  if (low.includes('fast')) return 130;
  if (low.includes('mid')) return 105;
  if (low.includes('slow')) return 75;
  return -1;
}

function getActiveLibrary(state) {
  const libs = state.library?.libraries || [];
  const activeId = state.library?.activeLibraryId;
  return (
    libs.find((l) => l.id === activeId) ||
    libs.find((l) => l.is_active) ||
    libs[0] ||
    null
  );
}

function computeStatsFromTracks(tracks, serverStats) {
  if (serverStats && typeof serverStats.total === 'number' && serverStats.total === tracks.length) {
    return serverStats;
  }
  let unprocessed = 0;
  let analyzed = 0;
  let saved = 0;
  for (let i = 0; i < tracks.length; i++) {
    const s = tracks[i].status;
    if (s === 'saved') saved++;
    else if (s === 'analyzed') analyzed++;
    else unprocessed++;
  }
  return { total: tracks.length, unprocessed, analyzed, saved };
}

function filterAndSortTracks(allTracks, filters) {
  const q = (filters.search || '').trim().toLowerCase();
  const status = filters.status || '';
  const decade = filters.decade || '';
  const parentGenre = filters.parentGenre || '';
  const genre = filters.genre || '';
  const subGenre = filters.subGenre || '';

  const filtered = [];
  for (let i = 0; i < allTracks.length; i++) {
    const trk = allTracks[i];
    if (status && trk.status !== status) continue;
    if (decade && trk.decade !== decade) continue;
    if (parentGenre === '__missing__') {
      if (trk.parent_genre && trk.parent_genre.trim() !== '') continue;
    } else if (parentGenre && trk.parent_genre !== parentGenre) {
      continue;
    }
    if (genre) {
      const styles = Array.isArray(trk.styles) ? trk.styles : [];
      if (trk.genre !== genre && !styles.includes(genre)) continue;
    }
    if (subGenre) {
      const styles = Array.isArray(trk.styles) ? trk.styles : [];
      const subs = parseCsv(trk.sub_genre);
      if (!subs.includes(subGenre) && !styles.includes(subGenre) && trk.sub_genre !== subGenre) {
        continue;
      }
    }
    if (q) {
      const hay = [
        trk.title,
        trk.artist,
        trk.album_artist,
        trk.album,
        trk.file_name,
        trk.parent_genre,
        trk.genre,
        trk.sub_genre,
        trk.tempo,
        trk.decade,
        trk.release_year,
        ...(Array.isArray(trk.styles) ? trk.styles : []),
        ...(Array.isArray(trk.mood) ? trk.mood : []),
        ...(Array.isArray(trk.tags) ? trk.tags : []),
      ]
        .filter((x) => x !== null && x !== undefined)
        .join(' ')
        .toLowerCase();
      if (!hay.includes(q)) continue;
    }
    filtered.push(trk);
  }

  const sortBy = filters.sortBy || 'title';
  const dir = (filters.sortOrder || 'asc').toLowerCase() === 'desc' ? -1 : 1;

  filtered.sort((a, b) => {
    let cmp = 0;
    if (sortBy === 'release_year') {
      cmp = (Number(a.release_year) || 0) - (Number(b.release_year) || 0);
    } else if (sortBy === 'tempo') {
      cmp = extractTempoBpm(a.tempo) - extractTempoBpm(b.tempo);
    } else if (sortBy === 'status') {
      cmp = (STATUS_RANK[a.status] ?? 0) - (STATUS_RANK[b.status] ?? 0);
    } else {
      const av = String(a[sortBy] || (sortBy === 'title' ? a.file_name : '') || '');
      const bv = String(b[sortBy] || (sortBy === 'title' ? b.file_name : '') || '');
      cmp = av.localeCompare(bv, undefined, { numeric: true, sensitivity: 'base' });
    }
    if (cmp === 0) return (a.id || 0) - (b.id || 0);
    return cmp * dir;
  });

  return filtered;
}

export function initStudio(studioRootEl, modalRootEl) {
  if (!studioRootEl) return;

  // Always wire batch runner + tag editors so 'modal:open' works even from Listen mode
  initBatchRunner(modalRootEl);
  initTagEditor(modalRootEl, {
    getSelectedIds: () => Array.from(store.getState().studioFilters.selectedIds || []),
    applyTaxonomyFilter: (field, value, parent) => {
      const patch = {};
      if (field === 'parentGenre') {
        patch.parentGenre = value;
        patch.genre = '';
        patch.subGenre = '';
      } else if (field === 'genre') {
        if (parent) patch.parentGenre = parent;
        patch.genre = value;
        patch.subGenre = '';
      } else if (field === 'subGenre') {
        if (parent) patch.parentGenre = parent;
        patch.subGenre = value;
      } else if (field === 'decade') {
        patch.decade = value;
      } else if (field === 'search') {
        patch.search = value;
      }
      store.setState({ studioFilters: patch });
    },
  });

  let mounted = false;
  let railCollapsed = window.innerWidth < 1080;
  let collapsedFacets = { decades: false, parents: false };
  let filteredTracks = [];
  let lastCheckedIdx = null;
  let lastRenderedRange = { start: -1, end: -1 };
  let scrollRafId = null;
  let resizeObserver = null;
  let isScanning = false;
  let isBackfilling = false;

  // Cached shell node refs (created lazily on first Studio open)
  let railEl = null;
  let toolbarEl = null;
  let progressStripEl = null;
  let headerEl = null;
  let viewportEl = null;
  let spacerEl = null;
  let rowsEl = null;
  let emptyEl = null;

  function setStudioFilters(patch) {
    store.setState({ studioFilters: patch });
  }

  function updateSelectedIds(nextSet) {
    store.setState({ studioFilters: { selectedIds: new Set(nextSet) } });
  }

  function hasActiveFilters(f) {
    return Boolean(f.search || f.status || f.decade || f.parentGenre || f.genre || f.subGenre);
  }

  function resetStudioFilters() {
    lastCheckedIdx = null;
    setStudioFilters({
      search: '',
      status: '',
      decade: '',
      parentGenre: '',
      genre: '',
      subGenre: '',
    });
  }

  function buildShellOnce() {
    if (mounted) return;
    mounted = true;

    studioRootEl.innerHTML = `
      <div class="ss-studio-shell">
        <aside class="ss-studio-rail ${railCollapsed ? 'is-collapsed' : ''}" data-st="rail" aria-label="${escapeHtml(tr('studio_facets', 'Taxonomy Facets', 'Filter Taksonomi'))}"></aside>
        <section class="ss-studio-main">
          <div class="ss-studio-toolbar" data-st="toolbar"></div>
          <div class="ss-studio-progress-strip" data-st="progress"></div>
          <div class="ss-studio-table-wrap">
            <div class="ss-st-header" data-st="header" role="row"></div>
            <div class="ss-st-viewport" data-st="viewport">
              <div class="ss-st-spacer" data-st="spacer">
                <div class="ss-st-rows" data-st="rows"></div>
              </div>
              <div class="ss-studio-empty" data-st="empty" hidden></div>
            </div>
          </div>
        </section>
      </div>
    `;

    railEl = studioRootEl.querySelector('[data-st="rail"]');
    toolbarEl = studioRootEl.querySelector('[data-st="toolbar"]');
    progressStripEl = studioRootEl.querySelector('[data-st="progress"]');
    headerEl = studioRootEl.querySelector('[data-st="header"]');
    viewportEl = studioRootEl.querySelector('[data-st="viewport"]');
    spacerEl = studioRootEl.querySelector('[data-st="spacer"]');
    rowsEl = studioRootEl.querySelector('[data-st="rows"]');
    emptyEl = studioRootEl.querySelector('[data-st="empty"]');

    wireDelegatedEvents();

    if (typeof ResizeObserver !== 'undefined' && viewportEl) {
      resizeObserver = new ResizeObserver(() => {
        if (store.getState().mode === 'studio') {
          scheduleVirtualRender(true);
        }
      });
      resizeObserver.observe(viewportEl);
    }
  }

  function renderSubRail() {
    if (!railEl) return;
    const state = store.getState();
    const tracks = state.library.allTracks || [];
    const tax = state.library.taxonomies || {};
    const stats = computeStatsFromTracks(tracks, state.library.stats);
    const f = state.studioFilters;
    const activeLib = getActiveLibrary(state);
    const settings = state.settings || {};

    const libName = activeLib?.name || tr('studio_library_card', 'Active Library', 'Pustaka Aktif');
    const libPath = activeLib?.root_path || settings.default_music_dir || '—';
    const isOnline = activeLib ? activeLib.available !== false : Boolean(settings.default_music_dir);

    // Decade counts from taxonomies or fallback to tracks
    const decadeCounts = (tax.decade_counts && Object.keys(tax.decade_counts).length > 0)
      ? tax.decade_counts
      : tracks.reduce((acc, x) => {
          if (x.decade) acc[x.decade] = (acc[x.decade] || 0) + 1;
          return acc;
        }, {});
    const decades = Object.keys(decadeCounts).sort((a, b) => b.localeCompare(a));

    // Parent counts from taxonomies or fallback to tracks
    const parentCounts = (tax.parent_genre_counts && Object.keys(tax.parent_genre_counts).length > 0)
      ? tax.parent_genre_counts
      : tracks.reduce((acc, x) => {
          if (x.parent_genre) acc[x.parent_genre] = (acc[x.parent_genre] || 0) + 1;
          return acc;
        }, {});
    const parents = Object.keys(parentCounts).sort((a, b) => a.localeCompare(b));
    const missingParentCount = typeof tax.missing_parent_count === 'number'
      ? tax.missing_parent_count
      : tracks.filter((x) => !x.parent_genre || !x.parent_genre.trim()).length;

    // Core & Sub-genre options (cascaded by active parentGenre if set)
    const coreOptions = (f.parentGenre && f.parentGenre !== '__missing__' && tax.parent_to_genres?.[f.parentGenre])
      ? tax.parent_to_genres[f.parentGenre]
      : (tax.genres || Array.from(new Set(tracks.map((x) => x.genre).filter(Boolean))).sort());

    const subOptions = (f.genre && tax.genre_to_subgenres?.[f.genre])
      ? tax.genre_to_subgenres[f.genre]
      : (f.parentGenre && f.parentGenre !== '__missing__' && tax.parent_to_subgenres?.[f.parentGenre])
        ? tax.parent_to_subgenres[f.parentGenre]
        : (tax.sub_genres || Array.from(new Set(tracks.flatMap((x) => parseCsv(x.sub_genre)))).sort());

    const hasApiKey = Boolean(settings.has_api_key);
    const cascade = Array.isArray(settings.model_cascade) ? settings.model_cascade : [];
    const primaryModel = cascade[0] || 'gemini-3.1-flash-lite';
    const analyzeTempoOn = settings.analyze_tempo !== false;
    const anyFilter = hasActiveFilters(f);

    railEl.classList.toggle('is-collapsed', railCollapsed);
    railEl.innerHTML = `
      <!-- Active Library Profile Card -->
      <div class="ss-studio-lib-card">
        <div class="ss-studio-lib-top">
          <div class="ss-studio-lib-identity">
            <span class="ss-studio-dot ${isOnline ? 'is-online' : 'is-offline'}"></span>
            <span class="ss-studio-lib-name" title="${escapeHtml(libName)}">${escapeHtml(libName)}</span>
          </div>
          <span class="ss-studio-lib-count">${stats.total}</span>
        </div>
        <div class="ss-studio-lib-path" title="${escapeHtml(libPath)}">${escapeHtml(libPath)}</div>
        <div class="ss-studio-lib-actions">
          <button type="button" class="ss-st-btn ss-st-btn--accent ss-st-btn--sm" data-rail-action="scan" ${isScanning || !isOnline ? 'disabled' : ''}>
            ${ICONS.refresh}
            <span>${escapeHtml(isScanning ? tr('studio_scanning', 'Scanning...', 'Memindai...') : tr('studio_scan_folder', 'Scan Folder', 'Scan Folder'))}</span>
          </button>
          <button type="button" class="ss-st-btn ss-st-btn--sm" data-rail-action="switch-library">
            ${ICONS.hardDrive}
            <span>${escapeHtml(tr('studio_switch_library', 'Switch', 'Ganti'))}</span>
          </button>
        </div>
      </div>

      <!-- Pipeline Status Filters -->
      <div class="ss-studio-facet">
        <div class="ss-studio-facet-head">
          <span class="ss-studio-facet-title">${escapeHtml(tr('studio_pipeline', 'Tagging Pipeline', 'Status Tag'))}</span>
          ${anyFilter ? `<button type="button" class="ss-studio-facet-link" data-rail-action="reset-all">${escapeHtml(tr('studio_reset_filters', 'Reset All', 'Reset'))}</button>` : ''}
        </div>
        <div class="ss-studio-facet-body">
          <button type="button" class="ss-studio-facet-btn ${!f.status ? 'is-active' : ''}" data-facet-status="">
            <span class="ss-studio-facet-label">${escapeHtml(tr('studio_status_all', 'All Tracks', 'Semua Lagu'))}</span>
            <span class="ss-studio-facet-count">${stats.total}</span>
          </button>
          <button type="button" class="ss-studio-facet-btn ${f.status === 'unprocessed' ? 'is-active' : ''}" data-facet-status="unprocessed">
            <span class="ss-studio-facet-label"><span class="ss-studio-dot"></span>${escapeHtml(tr('studio_status_untagged', 'Untagged', 'Belum Ditag'))}</span>
            <span class="ss-studio-facet-count">${stats.unprocessed}</span>
          </button>
          <button type="button" class="ss-studio-facet-btn ${f.status === 'analyzed' ? 'is-active' : ''}" data-facet-status="analyzed">
            <span class="ss-studio-facet-label"><span class="ss-studio-dot is-warn"></span>${escapeHtml(tr('studio_status_analyzed', 'AI Suggested', 'Saran AI'))}</span>
            <span class="ss-studio-facet-count">${stats.analyzed}</span>
          </button>
          <button type="button" class="ss-studio-facet-btn ${f.status === 'saved' ? 'is-active' : ''}" data-facet-status="saved">
            <span class="ss-studio-facet-label"><span class="ss-studio-dot is-online"></span>${escapeHtml(tr('studio_status_saved', 'Saved to File', 'Tersimpan'))}</span>
            <span class="ss-studio-facet-count">${stats.saved}</span>
          </button>
        </div>
      </div>

      <!-- Decades Facet -->
      <div class="ss-studio-facet ${collapsedFacets.decades ? 'is-collapsed' : ''}">
        <div class="ss-studio-facet-head">
          <button type="button" class="ss-studio-facet-title" data-toggle-facet="decades">
            ${ICONS.chevronDown}
            <span>${escapeHtml(tr('studio_decades', 'Decades', 'Dekade'))}</span>
          </button>
          ${f.decade ? `<button type="button" class="ss-studio-facet-link" data-facet-decade="">${escapeHtml(tr('lib_filter_clear', 'Reset', 'Reset'))}</button>` : ''}
        </div>
        <div class="ss-studio-facet-body">
          <button type="button" class="ss-studio-facet-btn ${!f.decade ? 'is-active' : ''}" data-facet-decade="">
            <span class="ss-studio-facet-label">${escapeHtml(tr('studio_all_decades', 'All Decades', 'Semua Dekade'))}</span>
            <span class="ss-studio-facet-count">${stats.total}</span>
          </button>
          ${decades.map((d) => `
            <button type="button" class="ss-studio-facet-btn ${f.decade === d ? 'is-active' : ''}" data-facet-decade="${escapeHtml(d)}">
              <span class="ss-studio-facet-label">${escapeHtml(d)}</span>
              <span class="ss-studio-facet-count">${decadeCounts[d] || 0}</span>
            </button>
          `).join('')}
        </div>
      </div>

      <!-- Parent Genres Facet -->
      <div class="ss-studio-facet ${collapsedFacets.parents ? 'is-collapsed' : ''}">
        <div class="ss-studio-facet-head">
          <button type="button" class="ss-studio-facet-title" data-toggle-facet="parents">
            ${ICONS.chevronDown}
            <span>${escapeHtml(tr('studio_parent_genres', 'Parent Genres', 'Genre Utama'))}</span>
          </button>
          ${f.parentGenre ? `<button type="button" class="ss-studio-facet-link" data-facet-parent="">${escapeHtml(tr('lib_filter_clear', 'Reset', 'Reset'))}</button>` : ''}
        </div>
        <div class="ss-studio-facet-body">
          <div class="ss-studio-facet-scroll">
            <button type="button" class="ss-studio-facet-btn ${!f.parentGenre ? 'is-active' : ''}" data-facet-parent="">
              <span class="ss-studio-facet-label">${escapeHtml(tr('studio_all_genres', 'All Genres', 'Semua Genre'))}</span>
              <span class="ss-studio-facet-count">${stats.total}</span>
            </button>
            ${parents.map((p) => `
              <button type="button" class="ss-studio-facet-btn ${f.parentGenre === p ? 'is-active' : ''}" data-facet-parent="${escapeHtml(p)}">
                <span class="ss-studio-facet-label" title="${escapeHtml(p)}">${escapeHtml(p)}</span>
                <span class="ss-studio-facet-count">${parentCounts[p] || 0}</span>
              </button>
            `).join('')}
            ${missingParentCount > 0 ? `
              <button type="button" class="ss-studio-facet-btn is-warn-item ${f.parentGenre === '__missing__' ? 'is-active' : ''}" data-facet-parent="__missing__">
                <span class="ss-studio-facet-label">${escapeHtml(tr('studio_missing_parent', 'Missing Parent', 'Tanpa Parent'))}</span>
                <span class="ss-studio-facet-count">${missingParentCount}</span>
              </button>
            ` : ''}
          </div>
          ${missingParentCount > 0 ? `
            <button type="button" class="ss-studio-backfill-btn" data-rail-action="backfill" ${isBackfilling ? 'disabled' : ''}>
              ${ICONS.wand}
              <span>${escapeHtml(tr('studio_backfill_parents', 'Backfill Parents', 'Isi Parent Otomatis'))}</span>
            </button>
          ` : ''}
        </div>
      </div>

      <!-- Core & Sub-Genre Selects -->
      <div class="ss-studio-facet">
        <div class="ss-studio-facet-head">
          <span class="ss-studio-facet-title">${escapeHtml(tr('studio_facets', 'Specific Filters', 'Filter Spesifik'))}</span>
        </div>
        <div class="ss-studio-select-stack">
          <select class="ss-studio-select" data-rail-select="genre" aria-label="${escapeHtml(tr('edit_genre', 'Core Genre', 'Genre Utama'))}">
            <option value="">${escapeHtml(tr('studio_all_core', 'All Core Genres', 'Semua Core Genre'))}</option>
            ${coreOptions.map((g) => `<option value="${escapeHtml(g)}" ${f.genre === g ? 'selected' : ''}>${escapeHtml(g)}</option>`).join('')}
          </select>
          <select class="ss-studio-select" data-rail-select="subGenre" aria-label="${escapeHtml(tr('edit_subgenre', 'Sub-Genre', 'Sub-Genre'))}">
            <option value="">${escapeHtml(tr('studio_all_sub', 'All Sub-Genres', 'Semua Sub-Genre'))}</option>
            ${subOptions.map((sg) => `<option value="${escapeHtml(sg)}" ${f.subGenre === sg ? 'selected' : ''}>${escapeHtml(sg)}</option>`).join('')}
          </select>
        </div>
      </div>

      <!-- Tempo Toggle -->
      <div class="ss-studio-toggle-box">
        <label class="ss-studio-toggle-row">
          <span class="ss-st-check">
            <input type="checkbox" data-rail-toggle="tempo" ${analyzeTempoOn ? 'checked' : ''}>
            <span class="ss-st-check-box">${ICONS.check}</span>
          </span>
          <span>${escapeHtml(tr('studio_analyze_tempo', 'Analyze Tempo / Pace', 'Analisa Tempo / Pace'))}</span>
        </label>
        <div class="ss-studio-toggle-help">${escapeHtml(tr('studio_tempo_hint', 'Disable to conserve AI tokens & quota.', 'Matikan untuk hemat token & kuota AI.'))}</div>
      </div>

      <!-- AI Engine Status Card -->
      <div class="ss-studio-ai-card">
        <div class="ss-studio-ai-head">
          <span class="ss-studio-ai-status">
            <span class="ss-studio-dot ${hasApiKey ? 'is-online' : 'is-warn'}"></span>
            <span>${escapeHtml(hasApiKey ? tr('studio_api_ready', 'AI Ready', 'AI Siap') : tr('studio_api_unset', 'API Key Not Set', 'API Key Kosong'))}</span>
          </span>
          <span class="ss-studio-lib-count">${cascade.length || 1}</span>
        </div>
        <div class="ss-studio-ai-meta" title="${escapeHtml(primaryModel)}">${escapeHtml(primaryModel)}</div>
        <button type="button" class="ss-st-btn ss-st-btn--sm" data-rail-action="config-ai">
          ${ICONS.settings}
          <span>${escapeHtml(tr('studio_configure_ai', 'Configure AI', 'Atur AI'))}</span>
        </button>
      </div>
    `;
  }

  function renderToolbarAndProgress() {
    if (!toolbarEl || !progressStripEl) return;
    const state = store.getState();
    const tracks = state.library.allTracks || [];
    const stats = computeStatsFromTracks(tracks, state.library.stats);
    const f = state.studioFilters;
    const selSize = f.selectedIds ? f.selectedIds.size : 0;

    // Count how many of the currently visible filtered tracks are selected
    let visibleSelected = 0;
    if (selSize > 0) {
      for (let i = 0; i < filteredTracks.length; i++) {
        if (f.selectedIds.has(filteredTracks[i].id)) visibleSelected++;
      }
    }
    const allVisibleSelected = filteredTracks.length > 0 && visibleSelected === filteredTracks.length;
    const someVisibleSelected = visibleSelected > 0 && visibleSelected < filteredTracks.length;

    const untaggedInView = filteredTracks.filter((x) => x.status === 'unprocessed').length;
    const untaggedTotal = untaggedInView > 0 ? untaggedInView : stats.unprocessed;

    // Preserve focus & selection if user is typing in Studio search box
    const existingSearch = toolbarEl.querySelector('[data-st-search]');
    const wasSearchFocused = existingSearch && document.activeElement === existingSearch;
    const selStart = wasSearchFocused ? existingSearch.selectionStart : null;

    toolbarEl.innerHTML = `
      <div class="ss-studio-tb-left">
        <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" data-tb-action="toggle-rail" title="${escapeHtml(tr('studio_toggle_facets', 'Toggle Facet Rail', 'Tampilkan / Sembunyikan Panel Filter'))}">
          ${ICONS.panelLeft}
        </button>

        <label class="ss-st-check" title="${escapeHtml(tr('studio_select_all_tip', 'Select all visible tracks', 'Pilih semua lagu yang tampil'))}">
          <input type="checkbox" data-tb-select-all ${allVisibleSelected ? 'checked' : ''}>
          <span class="ss-st-check-box">${ICONS.check}</span>
        </label>

        <span class="ss-studio-sel-pill ${selSize > 0 ? 'has-selection' : ''}">
          ${escapeHtml(tr('studio_selected_n', `${selSize} selected`, `${selSize} dipilih`, { n: selSize }))}
        </span>

        ${selSize > 0 ? `
          <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--sm" data-tb-action="clear-selection">
            ${ICONS.x}
            <span>${escapeHtml(tr('studio_deselect', 'Clear', 'Batal'))}</span>
          </button>
        ` : ''}

        <div class="ss-studio-search">
          ${ICONS.search}
          <input type="text" data-st-search value="${escapeHtml(f.search || '')}" placeholder="${escapeHtml(tr('lib_filter_search', 'Filter tracks...', 'Filter lagu...'))}" autocomplete="off">
          ${f.search ? `<button type="button" class="ss-studio-search-clear" data-tb-action="clear-search" aria-label="${escapeHtml(tr('studio_deselect', 'Clear', 'Hapus'))}">${ICONS.x}</button>` : ''}
        </div>
      </div>

      <div class="ss-studio-tb-right">
        <button type="button" class="ss-st-btn ss-st-btn--ai" data-tb-action="analyze-selected" ${selSize === 0 ? 'disabled' : ''}>
          ${ICONS.sparkles}
          <span>${escapeHtml(selSize > 0 ? `${tr('studio_analyze_selected', 'Analyze Selected', 'Analisa Dipilih')} (${selSize})` : tr('studio_analyze_selected', 'Analyze Selected', 'Analisa Dipilih'))}</span>
        </button>

        <button type="button" class="ss-st-btn" data-tb-action="auto-tag" ${untaggedTotal === 0 ? 'disabled' : ''}>
          ${ICONS.zap}
          <span>${escapeHtml(tr('studio_auto_tag', 'Auto-Tag Untagged', 'Auto-Tag'))} (${untaggedTotal})</span>
        </button>

        <button type="button" class="ss-st-btn" data-tb-action="batch-edit" ${selSize === 0 ? 'disabled' : ''}>
          ${ICONS.edit}
          <span>${escapeHtml(tr('studio_batch_edit', 'Batch Edit', 'Edit Massal'))}</span>
        </button>

        <button type="button" class="ss-st-btn ss-st-btn--accent" data-tb-action="save-selected" ${selSize === 0 ? 'disabled' : ''}>
          ${ICONS.save}
          <span>${escapeHtml(selSize > 0 ? `${tr('studio_save_to_file', 'Save to File', 'Simpan File')} (${selSize})` : tr('studio_save_to_file', 'Save to File', 'Simpan File'))}</span>
        </button>

        <button type="button" class="ss-st-btn" data-tb-action="batch-like" ${selSize === 0 ? 'disabled' : ''} title="${escapeHtml(tr('studio_batch_like', 'Like Selected', 'Sukai Dipilih'))}">
          ${ICONS.heart}
        </button>

        <button type="button" class="ss-st-btn" data-tb-action="taxonomy">
          ${ICONS.filter}
          <span>${escapeHtml(tr('studio_taxonomy_browser', 'Taxonomy', 'Taksonomi'))}</span>
        </button>
      </div>
    `;

    const selAllCb = toolbarEl.querySelector('[data-tb-select-all]');
    if (selAllCb) selAllCb.indeterminate = someVisibleSelected;

    if (wasSearchFocused) {
      const nextSearch = toolbarEl.querySelector('[data-st-search]');
      if (nextSearch) {
        nextSearch.focus();
        if (selStart !== null) nextSearch.setSelectionRange(selStart, selStart);
      }
    }

    // Inline tagging completion progress bar
    const total = stats.total || 0;
    const savedPct = total > 0 ? (stats.saved / total) * 100 : 0;
    const analyzedPct = total > 0 ? (stats.analyzed / total) * 100 : 0;
    const taggedPct = total > 0 ? Math.round(((stats.saved + stats.analyzed) / total) * 100) : 0;

    progressStripEl.innerHTML = `
      <div class="ss-studio-progress-track" title="${taggedPct}% tagged">
        <div class="ss-studio-progress-saved" style="width:${savedPct.toFixed(1)}%"></div>
        <div class="ss-studio-progress-analyzed" style="width:${analyzedPct.toFixed(1)}%"></div>
      </div>
      <div class="ss-studio-progress-meta">
        <span>${taggedPct}%</span>
        <span class="ss-studio-progress-legend"><span class="ss-studio-dot is-online"></span>${stats.saved} ${escapeHtml(tr('studio_status_saved_badge', 'SAVED', 'SAVED'))}</span>
        <span class="ss-studio-progress-legend"><span class="ss-studio-dot is-warn"></span>${stats.analyzed} ${escapeHtml(tr('studio_status_suggested_badge', 'SUGGESTED', 'SARAN'))}</span>
        <span class="ss-studio-progress-legend"><span class="ss-studio-dot"></span>${stats.unprocessed} ${escapeHtml(tr('studio_status_untagged_badge', 'UNTAGGED', 'UNTAGGED'))}</span>
      </div>
      <div class="ss-studio-progress-right">
        <span>${filteredTracks.length} / ${total}</span>
        <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" style="width:24px;height:24px;" data-strip-action="play-all" ${filteredTracks.length === 0 ? 'disabled' : ''} title="${escapeHtml(tr('lib_play_all', 'Play All', 'Putar Semua'))}">
          ${ICONS.play}
        </button>
        <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" style="width:24px;height:24px;" data-strip-action="shuffle-all" ${filteredTracks.length === 0 ? 'disabled' : ''} title="${escapeHtml(tr('lib_shuffle', 'Shuffle', 'Acak'))}">
          ${ICONS.shuffle}
        </button>
      </div>
    `;
  }

  function renderTableHeader() {
    if (!headerEl) return;
    const f = store.getState().studioFilters;
    const sortArrow = (field) => {
      if (f.sortBy !== field) return '';
      return `<span class="ss-st-sort-icon">${f.sortOrder === 'desc' ? '▼' : '▲'}</span>`;
    };
    const cls = (field, extra = '') =>
      `ss-st-th ss-st-th--sortable ${f.sortBy === field ? 'is-sorted' : ''} ${extra}`;

    headerEl.innerHTML = `
      <span class="ss-st-th"></span>
      <span class="ss-st-th"></span>
      <button type="button" class="${cls('title')}" data-sort-col="title">${escapeHtml(tr('col_title', 'Title & Artist', 'Judul & Artis'))}${sortArrow('title')}</button>
      <button type="button" class="${cls('release_year', 'ss-st-col-year')}" data-sort-col="release_year">${escapeHtml(tr('col_year', 'Year', 'Tahun'))}${sortArrow('release_year')}</button>
      <button type="button" class="${cls('parent_genre')}" data-sort-col="parent_genre">${escapeHtml(tr('col_genre', 'Genre & Mood', 'Genre & Mood'))}${sortArrow('parent_genre')}</button>
      <button type="button" class="${cls('tempo', 'ss-st-col-tempo')}" data-sort-col="tempo">${escapeHtml(tr('col_tempo', 'Tempo / BPM', 'Tempo / BPM'))}${sortArrow('tempo')}</button>
      <button type="button" class="${cls('status')}" data-sort-col="status">${escapeHtml(tr('col_status', 'Status', 'Status'))}${sortArrow('status')}</button>
      <span class="ss-st-th ss-st-th--right">${escapeHtml(tr('col_actions', 'Actions', 'Aksi'))}</span>
    `;
  }

  function buildChipsHtml(track, f) {
    const chips = [];
    const overflow = [];

    if (track.parent_genre) {
      const active = f.parentGenre === track.parent_genre ? 'is-active' : '';
      chips.push(
        `<button type="button" class="ss-st-chip ss-st-chip--parent ${active}" data-chip-field="parentGenre" data-chip-val="${escapeHtml(track.parent_genre)}" title="${escapeHtml(track.parent_genre)}">${escapeHtml(track.parent_genre)}</button>`
      );
    }

    const styles = Array.isArray(track.styles) && track.styles.length > 0
      ? track.styles
      : [track.genre, ...parseCsv(track.sub_genre)].filter(Boolean);

    const core = track.genre || styles[0] || '';
    if (core && core !== track.parent_genre) {
      const active = f.genre === core ? 'is-active' : '';
      chips.push(
        `<button type="button" class="ss-st-chip ss-st-chip--genre ${active}" data-chip-field="genre" data-chip-val="${escapeHtml(core)}" title="${escapeHtml(core)}">${escapeHtml(core)}</button>`
      );
    }

    const subs = styles.filter((s) => s && s !== track.parent_genre && s !== core);
    const moods = Array.isArray(track.mood) ? track.mood : [];

    // Strict single-line budget: show up to 3 chips + compact "+N" overflow pill with full tooltip
    for (const sg of subs) {
      if (chips.length < 3) {
        const active = f.subGenre === sg ? 'is-active' : '';
        chips.push(
          `<button type="button" class="ss-st-chip ss-st-chip--sub ${active}" data-chip-field="subGenre" data-chip-val="${escapeHtml(sg)}" title="${escapeHtml(sg)}">${escapeHtml(sg)}</button>`
        );
      } else {
        overflow.push(sg);
      }
    }

    for (const m of moods) {
      if (chips.length < 3) {
        const active = (f.search || '').toLowerCase() === m.toLowerCase() ? 'is-active' : '';
        chips.push(
          `<button type="button" class="ss-st-chip ss-st-chip--mood ${active}" data-chip-field="search" data-chip-val="${escapeHtml(m)}" title="Mood: ${escapeHtml(m)}">${escapeHtml(m)}</button>`
        );
      } else {
        overflow.push(m);
      }
    }

    if (chips.length === 0) {
      return `<span class="ss-st-empty-dash">—</span>`;
    }
    if (overflow.length > 0) {
      chips.push(
        `<span class="ss-st-chip-more" title="${escapeHtml(overflow.join(', '))}">+${overflow.length}</span>`
      );
    }
    return chips.join('');
  }

  function buildRowHtml(track, idx, state) {
    const f = state.studioFilters;
    const isSelected = Boolean(f.selectedIds && f.selectedIds.has(track.id));
    const isPlaying = state.player.currentTrackId === track.id && state.player.isPlaying;
    const isCurrent = state.player.currentTrackId === track.id;

    let statusClass = '';
    let statusLabel = tr('studio_status_untagged_badge', 'UNTAGGED', 'UNTAGGED');
    if (track.status === 'saved') {
      statusClass = 'is-saved';
      statusLabel = tr('studio_status_saved_badge', 'SAVED', 'SAVED');
    } else if (track.status === 'analyzed') {
      statusClass = 'is-suggested';
      statusLabel = tr('studio_status_suggested_badge', 'SUGGESTED', 'SARAN');
    }

    const title = track.title || track.file_name || 'Untitled';
    const artist = track.artist || '—';
    const yearStr = track.release_year ? String(track.release_year) : '—';
    const decadeShort = track.decade ? track.decade : '';
    const tempoStr = track.tempo || '—';

    return `
      <div
        class="ss-st-row ${isSelected ? 'is-selected' : ''} ${isCurrent ? 'is-playing' : ''}"
        data-track-id="${track.id}"
        data-row-idx="${idx}"
        style="top:${idx * ROW_HEIGHT}px"
        role="row"
      >
        <div class="ss-st-cell ss-st-cell--center">
          <label class="ss-st-check">
            <input type="checkbox" class="ss-st-row-cb" data-track-id="${track.id}" data-row-idx="${idx}" ${isSelected ? 'checked' : ''}>
            <span class="ss-st-check-box">${ICONS.check}</span>
          </label>
        </div>

        <div class="ss-st-cell ss-st-cell--center">
          <div class="ss-st-art" data-action="play" title="${escapeHtml(isPlaying ? tr('player_pause', 'Pause', 'Jeda') : tr('player_play', 'Play', 'Putar'))}">
            ${renderCover(track, 'xs')}
            <div class="ss-st-art-overlay" data-role="play-overlay">${isPlaying ? ICONS.pause : ICONS.play}</div>
          </div>
        </div>

        <div class="ss-st-cell">
          <div class="ss-st-title-stack">
            <div class="ss-st-title" title="${escapeHtml(title)}">${escapeHtml(title)}</div>
            <div class="ss-st-artist" title="${escapeHtml(artist)}">${escapeHtml(artist)}</div>
          </div>
        </div>

        <div class="ss-st-cell ss-st-col-year">
          <div class="ss-st-year-cell" title="${escapeHtml(yearStr + (decadeShort ? ' · ' + decadeShort : ''))}">
            <span>${escapeHtml(yearStr)}</span>
            ${decadeShort ? `<span class="ss-st-decade">${escapeHtml(decadeShort)}</span>` : ''}
          </div>
        </div>

        <div class="ss-st-cell">
          <div class="ss-st-chips">${buildChipsHtml(track, f)}</div>
        </div>

        <div class="ss-st-cell ss-st-col-tempo">
          <span class="ss-st-tempo" title="${escapeHtml(tempoStr)}">${escapeHtml(tempoStr)}</span>
        </div>

        <div class="ss-st-cell">
          <span class="ss-st-status ${statusClass}" data-role="status-pill">
            <span class="ss-st-status-dot"></span>
            <span>${escapeHtml(statusLabel)}</span>
          </span>
        </div>

        <div class="ss-st-cell ss-st-cell--right">
          <div class="ss-st-actions">
            <button type="button" class="ss-st-act-btn" data-action="play" title="${escapeHtml(isPlaying ? tr('player_pause', 'Pause', 'Jeda') : tr('player_play', 'Play', 'Putar'))}">
              ${isPlaying ? ICONS.pause : ICONS.play}
            </button>
            <button type="button" class="ss-st-act-btn" data-action="ai" title="${escapeHtml(tr('studio_action_ai', 'AI Tag (Metadata)', 'Tag AI (Metadata)'))}">
              ${ICONS.sparkles}
            </button>
            <button type="button" class="ss-st-act-btn" data-action="audio" title="${escapeHtml(tr('studio_action_audio', 'AI Tag (15s Audio Clip)', 'Tag AI (Klip 15d)'))}">
              ${ICONS.audioWaveform}
            </button>
            <button type="button" class="ss-st-act-btn" data-action="edit" title="${escapeHtml(tr('studio_action_edit', 'Edit Metadata', 'Edit Metadata'))}">
              ${ICONS.edit}
            </button>
            <button type="button" class="ss-st-act-btn" data-action="write" title="${escapeHtml(tr('studio_action_write', 'Write Tags to File', 'Tulis Tag ke File'))}">
              ${ICONS.save}
            </button>
          </div>
        </div>
      </div>
    `;
  }

  function renderVirtualRows(force = false) {
    if (!viewportEl || !spacerEl || !rowsEl || !emptyEl) return;
    const state = store.getState();
    const total = filteredTracks.length;

    if (total === 0) {
      spacerEl.style.height = '0px';
      rowsEl.innerHTML = '';
      lastRenderedRange = { start: -1, end: -1 };
      const anyFilter = hasActiveFilters(state.studioFilters);
      emptyEl.hidden = false;
      emptyEl.innerHTML = `
        <div class="ss-studio-empty-icon">${ICONS.disc}</div>
        <div class="ss-studio-empty-title">${escapeHtml(anyFilter ? tr('lib_no_tracks', 'No matching tracks', 'Tidak ada lagu yang cocok') : tr('home_empty_title', 'Your music library is empty', 'Pustaka musik masih kosong'))}</div>
        <div class="ss-studio-empty-desc">${escapeHtml(anyFilter ? tr('studio_empty_filter_desc', 'Adjust or reset your Studio filters to see tracks.', 'Ubah atau reset filter Studio untuk melihat lagu.') : tr('home_empty_desc', 'Select or scan a music folder to start tagging.', 'Pilih atau scan folder musik untuk mulai menandai tag.'))}</div>
        ${anyFilter
          ? `<button type="button" class="ss-st-btn ss-st-btn--accent" data-empty-action="reset">${escapeHtml(tr('studio_reset_filters', 'Reset Filters', 'Reset Filter'))}</button>`
          : `<button type="button" class="ss-st-btn ss-st-btn--accent" data-empty-action="library">${ICONS.hardDrive}<span>${escapeHtml(tr('home_scan_cta', 'Manage Libraries', 'Kelola Pustaka'))}</span></button>`}
      `;
      return;
    }

    emptyEl.hidden = true;
    spacerEl.style.height = `${total * ROW_HEIGHT}px`;

    const viewH = viewportEl.clientHeight || 640;
    const scrollTop = viewportEl.scrollTop || 0;
    const start = Math.max(0, Math.floor(scrollTop / ROW_HEIGHT) - OVERSCAN);
    const end = Math.min(total, Math.ceil((scrollTop + viewH) / ROW_HEIGHT) + OVERSCAN);

    if (!force && start === lastRenderedRange.start && end === lastRenderedRange.end) {
      return;
    }
    lastRenderedRange = { start, end };

    let html = '';
    for (let i = start; i < end; i++) {
      html += buildRowHtml(filteredTracks[i], i, state);
    }
    rowsEl.innerHTML = html;
  }

  function scheduleVirtualRender(force = false) {
    if (force) {
      if (scrollRafId) cancelAnimationFrame(scrollRafId);
      scrollRafId = null;
      renderVirtualRows(true);
      return;
    }
    if (scrollRafId) return;
    scrollRafId = requestAnimationFrame(() => {
      scrollRafId = null;
      renderVirtualRows(false);
    });
  }

  // O(1) playing-row visual sync without rebuilding virtualized DOM
  function syncPlayingRowFast(prevTrackId, nextTrackId, isPlaying) {
    if (!rowsEl) return;
    const updateRow = (tid, active, playing) => {
      if (tid == null) return;
      const row = rowsEl.querySelector(`.ss-st-row[data-track-id="${tid}"]`);
      if (!row) return;
      row.classList.toggle('is-playing', active);
      const overlay = row.querySelector('[data-role="play-overlay"]');
      if (overlay) overlay.innerHTML = playing ? ICONS.pause : ICONS.play;
      const playBtn = row.querySelector('.ss-st-act-btn[data-action="play"]');
      if (playBtn) playBtn.innerHTML = playing ? ICONS.pause : ICONS.play;
    };
    if (prevTrackId !== nextTrackId) {
      updateRow(prevTrackId, false, false);
    }
    updateRow(nextTrackId, true, isPlaying);
  }

  function renderAllStudio(resetScroll = false) {
    const state = store.getState();
    if (state.mode !== 'studio') return;
    buildShellOnce();

    filteredTracks = filterAndSortTracks(state.library.allTracks || [], state.studioFilters);
    renderSubRail();
    renderToolbarAndProgress();
    renderTableHeader();
    if (resetScroll && viewportEl) {
      viewportEl.scrollTop = 0;
    }
    renderVirtualRows(true);
  }

  function playTrackFromStudio(trackId) {
    const state = store.getState();
    if (state.player.currentTrackId === trackId) {
      store.emit('player:togglePlay');
      return;
    }
    const queueIds = filteredTracks.map((x) => x.id);
    const startIndex = Math.max(0, queueIds.indexOf(trackId));
    store.emit('player:playTrack', {
      trackId,
      queueIds,
      startIndex,
      contextLabel: tr('mode_studio', 'Studio', 'Studio'),
    });
  }

  async function handleScanActiveLibrary() {
    const state = store.getState();
    const activeLib = getActiveLibrary(state);
    const dir = activeLib?.root_path || state.settings?.default_music_dir || '';
    if (!dir) {
      store.emit('modal:open', { type: 'library' });
      return;
    }
    isScanning = true;
    renderSubRail();
    try {
      const data = await api.scan(dir, false);
      const count = data?.scanned_count ?? 0;
      showToast(tr('toast_scan_done', `Scanned ${count} tracks`, `Memindai ${count} lagu`, { n: count }), 'success');
      store.emit('library:refresh');
    } catch (err) {
      showToast(tr('studio_scan_fail', `Scan failed: ${err.message}`, `Scan gagal: ${err.message}`), 'error');
    } finally {
      isScanning = false;
      renderSubRail();
    }
  }

  async function handleBackfillParents() {
    isBackfilling = true;
    renderSubRail();
    try {
      const data = await api.backfillParents();
      const count = data?.backfilled_count ?? 0;
      showToast(
        tr('toast_backfill_done', `Backfilled parent genres for ${count} tracks`, `Berhasil mengisi parent genre untuk ${count} lagu`, { n: count }),
        'success'
      );
      store.emit('library:refresh');
    } catch (err) {
      showToast(tr('studio_backfill_fail', `Backfill failed: ${err.message}`, `Backfill gagal: ${err.message}`), 'error');
    } finally {
      isBackfilling = false;
      renderSubRail();
    }
  }

  async function handleBatchLike() {
    const state = store.getState();
    const ids = Array.from(state.studioFilters.selectedIds || []);
    if (ids.length === 0) return;
    const tracksById = state.library.tracksById;
    const allAlreadyLiked = ids.every((id) => Boolean(tracksById?.get(id)?.is_liked));
    const nextLiked = !allAlreadyLiked;

    try {
      await api.batchLike(ids, nextLiked);
      showToast(
        nextLiked
          ? tr('toast_liked', `Liked ${ids.length} tracks`, `${ids.length} lagu ditambahkan ke Disukai`)
          : tr('toast_unliked', `Unliked ${ids.length} tracks`, `${ids.length} lagu dihapus dari Disukai`),
        'success'
      );
      store.emit('library:refresh');
    } catch (err) {
      showToast(err.message, 'error');
    }
  }

  function wireDelegatedEvents() {
    const debouncedSearch = debounce((val) => {
      setStudioFilters({ search: val });
    }, 160);

    // 1. Sub-Rail events
    railEl.addEventListener('click', (e) => {
      const toggleFacet = e.target.closest('[data-toggle-facet]');
      if (toggleFacet) {
        const key = toggleFacet.dataset.toggleFacet;
        collapsedFacets[key] = !collapsedFacets[key];
        renderSubRail();
        return;
      }

      const statusBtn = e.target.closest('[data-facet-status]');
      if (statusBtn) {
        setStudioFilters({ status: statusBtn.dataset.facetStatus });
        return;
      }

      const decadeBtn = e.target.closest('[data-facet-decade]');
      if (decadeBtn) {
        setStudioFilters({ decade: decadeBtn.dataset.facetDecade });
        return;
      }

      const parentBtn = e.target.closest('[data-facet-parent]');
      if (parentBtn) {
        setStudioFilters({ parentGenre: parentBtn.dataset.facetParent, genre: '', subGenre: '' });
        return;
      }

      const actBtn = e.target.closest('[data-rail-action]');
      if (!actBtn) return;
      const action = actBtn.dataset.railAction;
      if (action === 'scan') handleScanActiveLibrary();
      else if (action === 'switch-library') store.emit('modal:open', { type: 'library' });
      else if (action === 'backfill') handleBackfillParents();
      else if (action === 'reset-all') resetStudioFilters();
      else if (action === 'config-ai') store.emit('modal:open', { type: 'settings', payload: { tab: 'ai' } });
    });

    railEl.addEventListener('change', async (e) => {
      const sel = e.target.closest('[data-rail-select]');
      if (sel) {
        const key = sel.dataset.railSelect;
        if (key === 'genre') {
          setStudioFilters({ genre: sel.value, subGenre: '' });
        } else if (key === 'subGenre') {
          setStudioFilters({ subGenre: sel.value });
        }
        return;
      }

      const toggle = e.target.closest('[data-rail-toggle="tempo"]');
      if (toggle) {
        const checked = toggle.checked;
        try {
          await api.updateSettings({ analyze_tempo: checked });
          store.setState({ settings: { analyze_tempo: checked } });
          showToast(
            checked
              ? tr('studio_tempo_on', 'Tempo analysis enabled', 'Analisa tempo diaktifkan')
              : tr('studio_tempo_off', 'Tempo analysis disabled', 'Analisa tempo dinonaktifkan'),
            'info'
          );
        } catch (err) {
          toggle.checked = !checked;
          showToast(err.message, 'error');
        }
      }
    });

    // 2. Toolbar events
    toolbarEl.addEventListener('input', (e) => {
      const searchEl = e.target.closest('[data-st-search]');
      if (searchEl) {
        debouncedSearch(searchEl.value);
      }
    });

    toolbarEl.addEventListener('change', (e) => {
      const selectAll = e.target.closest('[data-tb-select-all]');
      if (!selectAll) return;
      const next = new Set(store.getState().studioFilters.selectedIds || []);
      if (selectAll.checked) {
        filteredTracks.forEach((x) => next.add(x.id));
      } else {
        filteredTracks.forEach((x) => next.delete(x.id));
      }
      updateSelectedIds(next);
    });

    toolbarEl.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-tb-action]');
      if (!btn) return;
      const action = btn.dataset.tbAction;
      const selectedIds = Array.from(store.getState().studioFilters.selectedIds || []);

      if (action === 'toggle-rail') {
        railCollapsed = !railCollapsed;
        railEl.classList.toggle('is-collapsed', railCollapsed);
      } else if (action === 'clear-selection') {
        lastCheckedIdx = null;
        updateSelectedIds(new Set());
      } else if (action === 'clear-search') {
        debouncedSearch.cancel?.();
        setStudioFilters({ search: '' });
      } else if (action === 'analyze-selected') {
        if (selectedIds.length > 0) runBatchAnalysis(selectedIds);
      } else if (action === 'auto-tag') {
        let untagged = filteredTracks.filter((x) => x.status === 'unprocessed').map((x) => x.id);
        if (untagged.length === 0) {
          untagged = (store.getState().library.allTracks || [])
            .filter((x) => x.status === 'unprocessed')
            .map((x) => x.id);
        }
        if (untagged.length === 0) {
          showToast(tr('studio_all_tagged', 'All tracks already have AI tags', 'Semua lagu sudah memiliki tag AI'), 'info');
          return;
        }
        updateSelectedIds(new Set(untagged));
        runBatchAnalysis(untagged);
      } else if (action === 'batch-edit') {
        openBatchEditModal(selectedIds);
      } else if (action === 'save-selected') {
        if (selectedIds.length > 0) runBatchApplyTags(selectedIds);
      } else if (action === 'batch-like') {
        handleBatchLike();
      } else if (action === 'taxonomy') {
        openTaxonomyBrowserModal();
      }
    });

    // 3. Progress strip Play All / Shuffle
    progressStripEl.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-strip-action]');
      if (!btn || filteredTracks.length === 0) return;
      const trackIds = filteredTracks.map((x) => x.id);
      if (btn.dataset.stripAction === 'play-all') {
        store.emit('player:playList', {
          trackIds,
          startIndex: 0,
          shuffle: false,
          contextLabel: tr('mode_studio', 'Studio', 'Studio'),
        });
      } else if (btn.dataset.stripAction === 'shuffle-all') {
        store.emit('player:playList', {
          trackIds,
          shuffle: true,
          contextLabel: tr('mode_studio', 'Studio', 'Studio'),
        });
      }
    });

    // 4. Sortable Column Headers
    headerEl.addEventListener('click', (e) => {
      const th = e.target.closest('[data-sort-col]');
      if (!th) return;
      const field = th.dataset.sortCol;
      const cur = store.getState().studioFilters;
      const nextOrder = cur.sortBy === field && cur.sortOrder === 'asc' ? 'desc' : 'asc';
      setStudioFilters({ sortBy: field, sortOrder: nextOrder });
    });

    // 5. Virtualized Viewport Scroll
    viewportEl.addEventListener(
      'scroll',
      () => {
        scheduleVirtualRender(false);
      },
      { passive: true }
    );

    // 6. Empty State CTA
    emptyEl.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-empty-action]');
      if (!btn) return;
      if (btn.dataset.emptyAction === 'reset') resetStudioFilters();
      else if (btn.dataset.emptyAction === 'library') store.emit('modal:open', { type: 'library' });
    });

    // 7. Virtualized Rows Delegated Interactions (Checkbox + Shift-Click, Chips, Actions, Play, ContextMenu)
    rowsEl.addEventListener('click', (e) => {
      const row = e.target.closest('.ss-st-row');
      if (!row) return;
      const trackId = Number(row.dataset.trackId);
      const rowIdx = Number(row.dataset.rowIdx);

      // Checkbox with Shift+Click range selection across full filteredTracks array
      const cb = e.target.closest('.ss-st-row-cb');
      if (cb) {
        const next = new Set(store.getState().studioFilters.selectedIds || []);
        const shouldCheck = cb.checked;
        if (e.shiftKey && lastCheckedIdx !== null && lastCheckedIdx !== rowIdx) {
          const lo = Math.min(lastCheckedIdx, rowIdx);
          const hi = Math.max(lastCheckedIdx, rowIdx);
          for (let i = lo; i <= hi; i++) {
            const trk = filteredTracks[i];
            if (!trk) continue;
            if (shouldCheck) next.add(trk.id);
            else next.delete(trk.id);
          }
        } else {
          if (shouldCheck) next.add(trackId);
          else next.delete(trackId);
        }
        lastCheckedIdx = rowIdx;
        updateSelectedIds(next);
        return;
      }

      // Clickable genre/mood filter chip
      const chip = e.target.closest('[data-chip-field]');
      if (chip) {
        e.stopPropagation();
        const field = chip.dataset.chipField;
        const val = chip.dataset.chipVal;
        const cur = store.getState().studioFilters;
        const nextVal = cur[field] === val ? '' : val;
        if (field === 'parentGenre') {
          setStudioFilters({ parentGenre: nextVal, genre: '', subGenre: '' });
        } else {
          setStudioFilters({ [field]: nextVal });
        }
        return;
      }

      // Row action button or cover art play
      const act = e.target.closest('[data-action]');
      if (act) {
        e.stopPropagation();
        const kind = act.dataset.action;
        if (kind === 'play') {
          playTrackFromStudio(trackId);
        } else if (kind === 'ai') {
          analyzeSingleTrack(trackId);
        } else if (kind === 'audio') {
          analyzeTrackAudio(trackId);
        } else if (kind === 'edit') {
          openEditTrackModal(trackId);
        } else if (kind === 'write') {
          const statusPill = row.querySelector('[data-role="status-pill"]');
          applySingleTrackTags(trackId, act, statusPill);
        }
      }
    });

    rowsEl.addEventListener('dblclick', (e) => {
      if (e.target.closest('button, input, label, [data-chip-field]')) return;
      const row = e.target.closest('.ss-st-row');
      if (!row) return;
      playTrackFromStudio(Number(row.dataset.trackId));
    });

    rowsEl.addEventListener('contextmenu', (e) => {
      const row = e.target.closest('.ss-st-row');
      if (!row) return;
      e.preventDefault();
      store.emit('contextMenu:open', {
        trackId: Number(row.dataset.trackId),
        x: e.clientX,
        y: e.clientY,
      });
    });
  }

  // Subscribe to store with strict lazy guards + O(1) player fast-path
  store.subscribe((next, prev, changed) => {
    const enteringStudio = next.mode === 'studio' && prev.mode !== 'studio';
    const leavingStudio = next.mode !== 'studio' && prev.mode === 'studio';

    if (leavingStudio) {
      // Unmount virtualized row DOM when returning to Listen mode to keep DOM ultra-lean
      if (rowsEl) rowsEl.innerHTML = '';
      lastRenderedRange = { start: -1, end: -1 };
      return;
    }

    if (next.mode !== 'studio') return;

    if (enteringStudio) {
      renderAllStudio(false);
      // Re-measure viewport height on next paint once [hidden] is removed
      requestAnimationFrame(() => renderVirtualRows(true));
      return;
    }

    // Fast path: only player track/play-state changed -> O(1) row class/icon swap
    const onlyPlayerChanged = changed.length === 1 && changed[0] === 'player';
    if (onlyPlayerChanged) {
      if (
        next.player.currentTrackId !== prev.player.currentTrackId ||
        next.player.isPlaying !== prev.player.isPlaying
      ) {
        syncPlayingRowFast(prev.player.currentTrackId, next.player.currentTrackId, next.player.isPlaying);
      }
      return;
    }

    const relevant = changed.some(
      (k) => k === 'library' || k === 'studioFilters' || k === 'settings' || (k === 'ui' && next.ui.lang !== prev.ui.lang)
    );
    if (!relevant) return;

    const filterChanged =
      changed.includes('studioFilters') &&
      (next.studioFilters.search !== prev.studioFilters.search ||
        next.studioFilters.status !== prev.studioFilters.status ||
        next.studioFilters.decade !== prev.studioFilters.decade ||
        next.studioFilters.parentGenre !== prev.studioFilters.parentGenre ||
        next.studioFilters.genre !== prev.studioFilters.genre ||
        next.studioFilters.subGenre !== prev.studioFilters.subGenre);

    // If only selectedIds changed inside studioFilters, keep scroll & update checkboxes/toolbar cleanly
    renderAllStudio(filterChanged);
  });

  // Only render immediately if startup mode is ALREADY 'studio' (strict lazy rendering!)
  if (store.getState().mode === 'studio') {
    renderAllStudio(false);
  }
}

// SoundScope v3 — Listening Views Router
// Subscribes to store state changes, manages view lifecycles cleanly (zero rAF/listener leaks),
// preserves scroll positions across history back/forward, and dispatches O(1) playback/like/filter hooks.

import { store } from '../state.js';
import { renderHomeView } from './home.js';
import { renderExploreView } from './explore.js';
import { renderLibraryView, renderAlbumDetailView, renderArtistDetailView } from './library.js';
import {
  renderLikedView,
  renderMixesCatalogView,
  renderMixDetailView,
  renderRadioView,
  renderPlaylistDetailView
} from './mixes-playlists.js';

const VIEW_RENDERERS = {
  home: renderHomeView,
  explore: renderExploreView,
  library: renderLibraryView,
  album: renderAlbumDetailView,
  artist: renderArtistDetailView,
  liked: renderLikedView,
  mixes: renderMixesCatalogView,
  'mix-detail': renderMixDetailView,
  radio: renderRadioView,
  playlist: renderPlaylistDetailView
};

function makeRouteKey(view) {
  if (!view) return 'home:{}';
  return `${view.name || 'home'}:${JSON.stringify(view.params || {})}`;
}

export function initListenViews(viewportEl) {
  if (!viewportEl) return () => {};

  let activeHandle = null;
  let activeRouteKey = '';
  let activeHistoryIdx = -1;
  let activeLang = null;
  let lastLibraryRef = null;
  let lastFiltersRef = null;
  let lastCurrentTrackId = null;
  let lastIsPlaying = false;
  let lastTheme = null;
  let pendingLikeEvent = null;
  const scrollByHistoryIdx = new Map();

  function unmountActive() {
    if (activeHistoryIdx >= 0) {
      scrollByHistoryIdx.set(activeHistoryIdx, viewportEl.scrollTop);
    }
    if (activeHandle && typeof activeHandle.cleanup === 'function') {
      try {
        activeHandle.cleanup();
      } catch (err) {
        console.error('[SoundScope:router] view cleanup error:', err);
      }
    }
    activeHandle = null;
  }

  function mountCurrentView(state, preserveScroll = false) {
    const savedScroll = preserveScroll ? viewportEl.scrollTop : null;
    unmountActive();

    const view = state.view || { name: 'home', params: {}, historyIndex: 0 };
    const renderer = VIEW_RENDERERS[view.name] || renderHomeView;
    const nextKey = makeRouteKey(view);
    const nextHistIdx = view.historyIndex ?? 0;

    activeRouteKey = nextKey;
    activeHistoryIdx = nextHistIdx;
    activeLang = state.ui?.lang || 'en';
    lastTheme = state.ui?.theme || 'obsidian';
    lastLibraryRef = state.library;
    lastFiltersRef = state.listenFilters;
    lastCurrentTrackId = state.player?.currentTrackId ?? null;
    lastIsPlaying = Boolean(state.player?.isPlaying);

    try {
      activeHandle = renderer(viewportEl, view.params || {}) || null;
    } catch (err) {
      console.error(`[SoundScope:router] error rendering '${view.name}':`, err);
      activeHandle = null;
    }

    if (preserveScroll && savedScroll != null) {
      viewportEl.scrollTop = savedScroll;
    } else if (scrollByHistoryIdx.has(nextHistIdx) && view.historyIndex !== undefined) {
      // Restore scroll position on Back/Forward navigation
      requestAnimationFrame(() => {
        viewportEl.scrollTop = scrollByHistoryIdx.get(nextHistIdx) || 0;
      });
    } else {
      viewportEl.scrollTop = 0;
    }
  }

  function onStateChange(next, prev, changedKeys = []) {
    // When leaving Listen mode (into Studio), cleanly unmount to pause any canvas/scroll loops
    if (next.mode !== 'listen') {
      if (activeHandle) {
        unmountActive();
        activeRouteKey = '';
      }
      return;
    }

    const nextKey = makeRouteKey(next.view);
    const modeJustEntered = prev && prev.mode !== 'listen';
    const routeChanged = nextKey !== activeRouteKey || !activeHandle;
    const langChanged = (next.ui?.lang || 'en') !== activeLang;
    const themeChanged = (next.ui?.theme || 'obsidian') !== lastTheme;

    // 1. Mode entered, route changed, or language changed -> full view mount
    if (modeJustEntered || routeChanged || langChanged) {
      const goingBackOrForward = !modeJustEntered && prev && prev.view && next.view
        && prev.view.history === next.view.history
        && prev.view.historyIndex !== next.view.historyIndex;

      if (!goingBackOrForward && !langChanged && !modeJustEntered) {
        // Fresh forward navigation clears saved scroll for the new slot
        scrollByHistoryIdx.delete(next.view?.historyIndex ?? 0);
      }
      mountCurrentView(next, langChanged || modeJustEntered);
      return;
    }

    // 2. Theme changed on Explore canvas -> trigger redraw without destroying camera
    if (themeChanged) {
      lastTheme = next.ui?.theme || 'obsidian';
      if (next.view?.name === 'explore' && activeHandle?.onPlaybackChange) {
        activeHandle.onPlaybackChange(next.player);
      }
    }

    // 3. Library data changed (tracks loaded, active library switched, smart mixes/home/playlists updated)
    if (next.library !== lastLibraryRef && changedKeys.includes('library')) {
      const prevLib = lastLibraryRef || {};
      lastLibraryRef = next.library;

      // Single-track like toggle updates allTracks ref in main.js; route O(1) without remounting!
      if (
        pendingLikeEvent &&
        prevLib.activeLibraryId === next.library.activeLibraryId &&
        prevLib.loading === next.library.loading &&
        (prevLib.allTracks?.length ?? 0) === (next.library.allTracks?.length ?? 0)
      ) {
        const ev = pendingLikeEvent;
        pendingLikeEvent = null;
        activeHandle?.onLikeChange?.(ev.trackId, ev.isLiked);
        return;
      }

      const tracksChanged = prevLib.allTracks !== next.library.allTracks
        || prevLib.activeLibraryId !== next.library.activeLibraryId
        || prevLib.loading !== next.library.loading;
      const homeChanged = prevLib.homeData !== next.library.homeData
        || prevLib.smartMixes !== next.library.smartMixes;
      const playlistsChanged = prevLib.playlists !== next.library.playlists;

      if (tracksChanged) {
        mountCurrentView(next, true);
        return;
      }
      if (homeChanged && (next.view.name === 'home' || next.view.name === 'mixes' || next.view.name === 'mix-detail')) {
        mountCurrentView(next, true);
        return;
      }
      if (playlistsChanged) {
        if (next.view.name === 'mixes') {
          mountCurrentView(next, true);
          return;
        }
        if (next.view.name === 'playlist' && activeHandle?.onPlaylistsRefreshed) {
          activeHandle.onPlaylistsRefreshed(next.library.playlists);
        }
      }
    }

    // 4. Listen filters changed on Library -> surgical update (preserves search input focus!)
    if (next.listenFilters !== lastFiltersRef && changedKeys.includes('listenFilters')) {
      const prevTab = lastFiltersRef?.libraryTab;
      lastFiltersRef = next.listenFilters;
      if (next.view?.name === 'library') {
        if (prevTab !== next.listenFilters.libraryTab) {
          mountCurrentView(next, false);
          return;
        }
        if (activeHandle?.onFiltersChange) {
          activeHandle.onFiltersChange(next.listenFilters);
        }
      }
    }

    // 5. Playback track or play/pause state changed -> O(1) active row/beacon update
    const nextTrackId = next.player?.currentTrackId ?? null;
    const nextPlaying = Boolean(next.player?.isPlaying);
    if (nextTrackId !== lastCurrentTrackId || nextPlaying !== lastIsPlaying) {
      lastCurrentTrackId = nextTrackId;
      lastIsPlaying = nextPlaying;
      activeHandle?.onPlaybackChange?.(next.player);
    }
  }

  const unsubStore = store.subscribe(onStateChange);
  const unsubLike = store.on('track:likeToggled', ({ trackId, isLiked } = {}) => {
    if (trackId == null) return;
    const ev = { trackId, isLiked: Boolean(isLiked) };
    pendingLikeEvent = ev;
    queueMicrotask(() => {
      if (pendingLikeEvent === ev) {
        pendingLikeEvent = null;
        activeHandle?.onLikeChange?.(ev.trackId, ev.isLiked);
      }
    });
  });

  // Initial mount if already in listen mode
  const initialState = store.getState();
  if (initialState.mode === 'listen') {
    mountCurrentView(initialState, false);
  }

  return () => {
    unsubStore();
    unsubLike();
    unmountActive();
  };
}

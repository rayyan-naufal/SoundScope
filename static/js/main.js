// SoundScope v3 "Obsidian Reference" — Application Entry & Single-Pass Boot Coordinator

import {
  store,
  readPref,
  setMode,
  syncRootAttributes
} from "./state.js";
import { api } from "./api.js";
import { applyTranslations, setLanguage } from "./i18n.js";
import { installCoverErrorGuard } from "./utils.js";
import { initShortcuts } from "./ui/shortcuts.js";

// Peer module mounts (Contract #10 §2)
import { initAudioEngine, audioEngine } from "./audio/engine.js";
import { initPlayerDock } from "./ui/player-dock.js";
import { initZenStage } from "./ui/zen-stage.js";
import { initRightDrawer } from "./ui/right-drawer.js";
import { initListenViews } from "./views/router.js";
import { initContextMenu } from "./ui/context-menu.js";
import { initStudio } from "./views/studio.js";
import { initSidebar } from "./ui/sidebar.js";
import { initCommandPalette } from "./ui/command-palette.js";
import { initSettingsModal } from "./ui/settings-modal.js";
import { initLibraryModal } from "./ui/library-modal.js";

let refreshInFlight = null;
let refreshQueued = false;

function safeMount(label, fn) {
  try {
    return fn();
  } catch (err) {
    console.error(`[SoundScope:boot] Failed to mount ${label}:`, err);
    return null;
  }
}

function buildTracksMap(tracks) {
  const map = new Map();
  if (Array.isArray(tracks)) {
    for (const trk of tracks) {
      if (trk && trk.id !== undefined && trk.id !== null) {
        map.set(trk.id, trk);
      }
    }
  }
  return map;
}

async function fetchLibraryBundle({ includeSettings = false, includePlayerState = false } = {}) {
  const jobs = [
    api.getLibraries().catch((e) => { console.warn("[SoundScope] getLibraries:", e.message); return null; }),
    api.getStats().catch((e) => { console.warn("[SoundScope] getStats:", e.message); return null; }),
    api.getTaxonomies().catch((e) => { console.warn("[SoundScope] getTaxonomies:", e.message); return null; }),
    api.getTracks().catch((e) => { console.warn("[SoundScope] getTracks:", e.message); return []; }),
    api.getPlaylists().catch((e) => { console.warn("[SoundScope] getPlaylists:", e.message); return []; }),
    api.getSmartMixes().catch((e) => { console.warn("[SoundScope] getSmartMixes:", e.message); return null; }),
    api.getHome().catch((e) => { console.warn("[SoundScope] getHome:", e.message); return null; }),
    includeSettings
      ? api.getSettings().catch((e) => { console.warn("[SoundScope] getSettings:", e.message); return null; })
      : Promise.resolve(null),
    includePlayerState
      ? api.getPlayerState().catch(() => null)
      : Promise.resolve(null)
  ];

  const [
    librariesRes,
    statsRes,
    taxonomiesRes,
    tracksRes,
    playlistsRes,
    smartMixesRes,
    homeRes,
    settingsRes,
    playerStateRes
  ] = await Promise.all(jobs);

  const prevLib = store.getState().library;
  const allTracks = Array.isArray(tracksRes) ? tracksRes : prevLib.allTracks;
  const libraries = Array.isArray(librariesRes?.libraries)
    ? librariesRes.libraries
    : (Array.isArray(librariesRes) ? librariesRes : prevLib.libraries);
  const activeLibraryId = librariesRes?.active_library_id ?? prevLib.activeLibraryId;

  const patch = {
    library: {
      libraries,
      activeLibraryId,
      allTracks,
      tracksById: buildTracksMap(allTracks),
      playlists: Array.isArray(playlistsRes) ? playlistsRes : prevLib.playlists,
      smartMixes: smartMixesRes || prevLib.smartMixes,
      homeData: homeRes || prevLib.homeData,
      taxonomies: taxonomiesRes || prevLib.taxonomies,
      stats: statsRes || prevLib.stats,
      loading: false
    }
  };

  if (includeSettings && settingsRes && typeof settingsRes === "object") {
    patch.settings = settingsRes;

    // Apply server language only if user has no explicit v3/legacy local preference
    const hasLocalLang = readPref("lang", null, ["soundscope_language", "sonictag_language"]) !== null;
    if (!hasLocalLang && settingsRes.language) {
      setLanguage(settingsRes.language);
    }

    // Apply server default mode only if user has no explicit v3 local mode saved
    const hasLocalMode = readPref("mode", null) !== null;
    if (!hasLocalMode && settingsRes.default_app_mode) {
      const mapped = settingsRes.default_app_mode === "studio" ? "studio" : "listen";
      setMode(mapped);
    }

    if (typeof settingsRes.audio_gain_normalization === "boolean" && !playerStateRes) {
      patch.player = { normalization: settingsRes.audio_gain_normalization };
    }
  }

  store.setState(patch);

  if (includePlayerState && playerStateRes && typeof audioEngine?.restoreState === "function") {
    try {
      audioEngine.restoreState(playerStateRes);
    } catch (err) {
      console.warn("[SoundScope] restoreState skipped:", err);
    }
  }
}

async function refreshLibrary(opts = {}) {
  if (refreshInFlight) {
    refreshQueued = true;
    return refreshInFlight;
  }

  refreshInFlight = fetchLibraryBundle({
    includeSettings: Boolean(opts?.includeSettings),
    includePlayerState: false
  }).finally(() => {
    refreshInFlight = null;
    if (refreshQueued) {
      refreshQueued = false;
      refreshLibrary();
    }
  });

  return refreshInFlight;
}

let playlistsRefreshInFlight = null;

async function refreshPlaylistsOnly() {
  if (playlistsRefreshInFlight) return playlistsRefreshInFlight;
  playlistsRefreshInFlight = api.getPlaylists()
    .then((playlists) => {
      if (Array.isArray(playlists)) {
        store.setState({ library: { playlists } });
      }
    })
    .catch((e) => {
      console.warn("[SoundScope] refreshPlaylistsOnly:", e.message);
    })
    .finally(() => {
      playlistsRefreshInFlight = null;
    });
  return playlistsRefreshInFlight;
}

function bindGlobalEvents() {
  store.on("library:refresh", (opts) => {
    if (opts && opts.playlistsOnly) {
      refreshPlaylistsOnly();
      return;
    }
    refreshLibrary(opts || {});
  });

  store.on("playlist:changed", () => {
    refreshPlaylistsOnly();
  });

  store.on("track:likeToggled", ({ trackId, isLiked } = {}) => {
    if (trackId === undefined || trackId === null) return;
    const lib = store.getState().library;
    const likedInt = isLiked ? 1 : 0;
    let changed = false;

    const updatedTracks = lib.allTracks.map((trk) => {
      if (trk.id === trackId && trk.is_liked !== likedInt) {
        changed = true;
        return { ...trk, is_liked: likedInt };
      }
      return trk;
    });

    const likedCount = updatedTracks.reduce((acc, trk) => acc + (trk.is_liked ? 1 : 0), 0);
    const nextTaxonomies = lib.taxonomies
      ? { ...lib.taxonomies, liked_count: likedCount }
      : lib.taxonomies;
    const nextHome = lib.homeData && lib.homeData.library_pulse
      ? {
          ...lib.homeData,
          library_pulse: { ...lib.homeData.library_pulse, liked_count: likedCount }
        }
      : lib.homeData;

    store.setState({
      library: {
        ...(changed ? { allTracks: updatedTracks, tracksById: buildTracksMap(updatedTracks) } : {}),
        taxonomies: nextTaxonomies,
        homeData: nextHome
      }
    });
  });

  store.on("track:played", async () => {
    try {
      const homeData = await api.getHome();
      if (homeData) {
        store.setState({ library: { homeData } });
      }
    } catch (_) {}
  });

  store.on("i18n:changed", () => {
    applyTranslations(document);
  });
}

async function boot() {
  // 1. Apply persisted theme, language, mode, rail state to DOM before mounting UI
  installCoverErrorGuard();
  syncRootAttributes();
  applyTranslations(document);

  // Auto-collapse rail on tablet/compact screens if user hasn't explicitly chosen
  if (window.innerWidth < 1024 && readPref("rail_collapsed", null) === null) {
    store.setState({ ui: { railCollapsed: true } });
  }

  // 2. Locate exact contract DOM mount roots
  const railEl = document.getElementById("ssRail");
  const topbarEl = document.getElementById("ssTopbar");
  const viewportEl = document.getElementById("ssViewport");
  const studioRootEl = document.getElementById("ssStudioRoot");
  const drawerEl = document.getElementById("ssDrawer");
  const dockEl = document.getElementById("ssDock");
  const zenEl = document.getElementById("ssZenStage");
  const paletteRootEl = document.getElementById("ssPaletteRoot");
  const modalRootEl = document.getElementById("ssModalRoot");
  const contextMenuRootEl = document.getElementById("ssContextMenuRoot");

  // 3. Mount all modular subsystems once (zero duplicate initialization)
  safeMount("audioEngine", () => initAudioEngine());
  safeMount("sidebar", () => initSidebar(railEl, topbarEl));
  safeMount("playerDock", () => initPlayerDock(dockEl));
  safeMount("zenStage", () => initZenStage(zenEl));
  safeMount("rightDrawer", () => initRightDrawer(drawerEl));
  safeMount("listenViews", () => initListenViews(viewportEl));
  safeMount("contextMenu", () => initContextMenu(contextMenuRootEl));
  safeMount("studio", () => initStudio(studioRootEl, modalRootEl));
  safeMount("commandPalette", () => initCommandPalette(paletteRootEl));
  safeMount("settingsModal", () => initSettingsModal(modalRootEl));
  safeMount("libraryModal", () => initLibraryModal(modalRootEl));
  safeMount("shortcuts", () => initShortcuts());

  // 4. Bind cross-module bus listeners & global context menu guard
  bindGlobalEvents();
  document.addEventListener("contextmenu", (e) => {
    const target = e.target;
    if (target && typeof target.closest === "function") {
      if (target.closest("#ssContextMenuRoot")) {
        e.preventDefault();
        return; // Keep active entity menu intact while blocking browser menu
      }
      const editable = target.closest("input, textarea, [contenteditable]");
      if (editable) {
        const tag = editable.tagName;
        const type = (editable.getAttribute("type") || "").toLowerCase();
        const isNonTextInput =
          tag === "INPUT" &&
          ["button", "submit", "reset", "checkbox", "radio", "range", "color", "file"].includes(type);
        const isTextEditable =
          (tag === "INPUT" && !isNonTextInput) ||
          tag === "TEXTAREA" ||
          Boolean(editable.isContentEditable);
        if (isTextEditable) {
          store.emit("contextMenu:close");
          return; // Allow native Cut/Copy/Paste/Select-All in text editing fields
        }
      }
    }
    if (e.defaultPrevented) return; // Already handled by an entity-specific menu
    e.preventDefault();
    store.emit("contextMenu:open", {
      type: "canvas",
      x: e.clientX,
      y: e.clientY
    });
  });

  // 5. Single-pass parallel initial data hydration
  await fetchLibraryBundle({ includeSettings: true, includePlayerState: true });
}

if (document.readyState === "loading") {
  document.addEventListener("DOMContentLoaded", boot, { once: true });
} else {
  boot();
}

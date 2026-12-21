// ============================================================================
// SoundScope v3 — Left Navigation Rail & Slim Translucent Sticky Topbar
// ============================================================================

import {
  store,
  navigate,
  navigateBack,
  navigateForward,
  setMode,
  toggleDrawer,
  setZenOpen,
  cycleTheme,
  setPaletteOpen,
  toggleRail,
} from "../state.js";
import { escapeHtml, ICONS } from "../utils.js";
import { t, getLanguage } from "../i18n.js";
import { openShortcutsModal } from "./shortcuts.js";

const BRAND_SVG = `
<svg width="22" height="22" viewBox="0 0 100 100" fill="none" aria-hidden="true">
  <g transform="translate(50 50) scale(0.92) translate(-50 -50)">
    <path d="M 13.66 36.41 A 38.80 38.80 0 0 1 86.34 36.41" stroke="var(--accent)" stroke-width="5.0" stroke-linecap="round"/>
    <path d="M 86.34 63.59 A 38.80 38.80 0 0 1 13.66 63.59" stroke="var(--accent)" stroke-width="5.0" stroke-linecap="round"/>
    <rect x="7.8" y="45.8" width="3.6" height="8.4" rx="1.8" fill="var(--accent)" opacity="0.78"/>
    <rect x="13.2" y="39.5" width="3.6" height="21.0" rx="1.8" fill="var(--accent)"/>
    <rect x="18.6" y="43.8" width="3.6" height="12.4" rx="1.8" fill="var(--accent)"/>
    <rect x="77.8" y="43.8" width="3.6" height="12.4" rx="1.8" fill="var(--accent)"/>
    <rect x="83.2" y="39.5" width="3.6" height="21.0" rx="1.8" fill="var(--accent)"/>
    <rect x="88.6" y="45.8" width="3.6" height="8.4" rx="1.8" fill="var(--accent)" opacity="0.78"/>
    <path d="M36.7 66.5Q33.9 66.5 31.7 65.9Q29.4 65.3 27.9 64.1Q26.3 62.9 25.4 61.0Q24.5 59.2 24.4 56.8L29.8 54.8Q29.9 57.0 30.8 58.4Q31.7 59.8 33.3 60.5Q35.0 61.2 37.0 61.2Q38.9 61.2 40.3 60.6Q41.6 60.1 42.3 59.2Q43.0 58.3 43.0 57.3Q43.0 56.0 42.1 55.3Q41.3 54.5 39.8 54.0Q38.3 53.5 36.4 53.0Q34.3 52.4 32.2 51.8Q30.2 51.1 28.5 50.0Q26.8 49.0 25.9 47.3Q24.9 45.6 24.9 43.1Q24.9 40.2 26.2 38.0Q27.5 35.9 30.1 34.7Q32.6 33.5 36.2 33.5Q39.8 33.5 42.4 34.7Q45.0 35.9 46.4 38.0Q47.8 40.1 48.0 43.0L42.3 44.8Q42.3 43.3 41.9 42.2Q41.5 41.1 40.7 40.3Q39.9 39.6 38.8 39.2Q37.6 38.8 36.2 38.8Q34.5 38.8 33.3 39.3Q32.0 39.8 31.4 40.6Q30.8 41.4 30.8 42.5Q30.8 43.8 31.7 44.7Q32.7 45.5 34.3 46.0Q36.0 46.5 37.9 47.0Q39.8 47.5 41.7 48.1Q43.6 48.8 45.3 49.8Q46.9 50.8 47.9 52.6Q49.0 54.3 49.0 57.0Q49.0 59.8 47.6 62.0Q46.2 64.1 43.4 65.3Q40.7 66.5 36.7 66.5Z" fill="var(--accent)"/>
    <path d="M63.4 66.5Q60.5 66.5 58.3 65.9Q56.1 65.3 54.5 64.1Q52.9 62.9 52.1 61.0Q51.2 59.2 51.1 56.8L56.5 54.8Q56.6 57.0 57.5 58.4Q58.3 59.8 60.0 60.5Q61.6 61.2 63.7 61.2Q65.6 61.2 66.9 60.6Q68.3 60.1 69.0 59.2Q69.7 58.3 69.7 57.3Q69.7 56.0 68.8 55.3Q67.9 54.5 66.4 54.0Q65.0 53.5 63.1 53.0Q60.9 52.4 58.9 51.8Q56.8 51.1 55.2 50.0Q53.5 49.0 52.5 47.3Q51.6 45.6 51.6 43.1Q51.6 40.2 52.9 38.0Q54.2 35.9 56.7 34.7Q59.3 33.5 62.9 33.5Q66.5 33.5 69.1 34.7Q71.6 35.9 73.1 38.0Q74.5 40.1 74.6 43.0L69.0 44.8Q69.0 43.3 68.6 42.2Q68.1 41.1 67.4 40.3Q66.6 39.6 65.4 39.2Q64.3 38.8 62.8 38.8Q61.2 38.8 59.9 39.3Q58.7 39.8 58.1 40.6Q57.4 41.4 57.4 42.5Q57.4 43.8 58.4 44.7Q59.4 45.5 61.0 46.0Q62.6 46.5 64.6 47.0Q66.4 47.5 68.3 48.1Q70.3 48.8 71.9 49.8Q73.6 50.8 74.6 52.6Q75.6 54.3 75.6 57.0Q75.6 59.8 74.2 62.0Q72.9 64.1 70.1 65.3Q67.4 66.5 63.4 66.5Z" fill="var(--accent)"/>
  </g>
</svg>`;

const WIN_ICON_MIN = `<svg viewBox="0 0 10 10" aria-hidden="true"><line x1="0" y1="5" x2="10" y2="5" stroke="currentColor" stroke-width="1"/></svg>`;
const WIN_ICON_MAX = `<svg viewBox="0 0 10 10" aria-hidden="true"><rect x="0.5" y="0.5" width="9" height="9" fill="none" stroke="currentColor" stroke-width="1"/></svg>`;
const WIN_ICON_RESTORE = `<svg viewBox="0 0 10 10" aria-hidden="true"><path d="M2.5 2.5V0.5H9.5V7.5H7.5" fill="none" stroke="currentColor" stroke-width="1"/><rect x="0.5" y="2.5" width="7" height="7" fill="none" stroke="currentColor" stroke-width="1"/></svg>`;
const WIN_ICON_CLOSE = `<svg viewBox="0 0 10 10" aria-hidden="true"><line x1="0.5" y1="0.5" x2="9.5" y2="9.5" stroke="currentColor" stroke-width="1.1"/><line x1="9.5" y1="0.5" x2="0.5" y2="9.5" stroke="currentColor" stroke-width="1.1"/></svg>`;

const DRAG_IGNORE_SELECTOR =
  'button, a, input, select, textarea, kbd, [role="button"], [role="tab"], [data-window-drag-ignore], .ss-win-controls, .ss-topbar-search-trigger, .ss-studio-topbar-pill, .ss-zen-pill-group, .ss-zen-context-pill, .ss-fx-pill';

function isNativeShell() {
  return typeof window !== "undefined" && window.__SOUNDSCOPE_NATIVE__ === true;
}

function sendWindowIpc(msg) {
  try {
    if (typeof window.__SOUNDSCOPE_IPC__ === "function") {
      return window.__SOUNDSCOPE_IPC__(msg);
    }
    if (window.ipc && typeof window.ipc.postMessage === "function") {
      window.ipc.postMessage(String(msg));
      return true;
    }
  } catch (_) {}
  return false;
}

function isWindowDragHit(e) {
  if (!e || e.button !== 0) return false;
  const target = e.target;
  if (!target || typeof target.closest !== "function") return false;
  if (target.closest(DRAG_IGNORE_SELECTOR)) return false;
  if (target.closest('[data-window-drag="true"]')) return true;
  // Seamless continuation across the 52px glass spacer above the open right drawer
  const drawer = target.closest("#ssDrawer");
  if (drawer && e.clientY >= 0 && e.clientY < 52) return true;
  return false;
}

function mountNativeWindowChrome(topbarEl) {
  if (!isNativeShell()) return;
  document.documentElement.dataset.native = "true";
  if (topbarEl) {
    topbarEl.dataset.windowDrag = "true";
  }

  let controlsEl = document.getElementById("ssWinControls");
  if (!controlsEl) {
    controlsEl = document.createElement("div");
    controlsEl.id = "ssWinControls";
    controlsEl.className = "ss-win-controls";
    controlsEl.setAttribute("data-window-drag-ignore", "true");
    controlsEl.innerHTML = `
      <button type="button" class="ss-win-btn" data-win-action="minimize" title="${escapeHtml(tr("win_minimize", "Minimize"))}" aria-label="${escapeHtml(tr("win_minimize", "Minimize"))}">${WIN_ICON_MIN}</button>
      <button type="button" class="ss-win-btn" data-win-action="maximize" title="${escapeHtml(tr("win_maximize", "Maximize"))}" aria-label="${escapeHtml(tr("win_maximize", "Maximize"))}">${WIN_ICON_MAX}</button>
      <button type="button" class="ss-win-btn ss-win-btn--close" data-win-action="close" title="${escapeHtml(tr("win_close", "Close"))}" aria-label="${escapeHtml(tr("win_close", "Close"))}">${WIN_ICON_CLOSE}</button>
    `;
    document.body.appendChild(controlsEl);

    controlsEl.addEventListener("click", (e) => {
      const btn = e.target.closest("[data-win-action]");
      if (!btn) return;
      const act = btn.dataset.winAction;
      if (act === "minimize") sendWindowIpc("window:minimize");
      else if (act === "maximize") sendWindowIpc("window:toggle_maximize");
      else if (act === "close") sendWindowIpc("window:close");
    });

    const syncMaxBtn = (isMaximized) => {
      const maxBtn = controlsEl.querySelector('[data-win-action="maximize"]');
      if (!maxBtn) return;
      const label = isMaximized ? tr("win_restore", "Restore") : tr("win_maximize", "Maximize");
      maxBtn.innerHTML = isMaximized ? WIN_ICON_RESTORE : WIN_ICON_MAX;
      maxBtn.title = label;
      maxBtn.setAttribute("aria-label", label);
    };

    const syncLabels = () => {
      const minBtn = controlsEl.querySelector('[data-win-action="minimize"]');
      const closeBtn = controlsEl.querySelector('[data-win-action="close"]');
      if (minBtn) {
        const l = tr("win_minimize", "Minimize");
        minBtn.title = l;
        minBtn.setAttribute("aria-label", l);
      }
      if (closeBtn) {
        const l = tr("win_close", "Close");
        closeBtn.title = l;
        closeBtn.setAttribute("aria-label", l);
      }
      syncMaxBtn(Boolean(window.__SOUNDSCOPE_MAXIMIZED__));
    };

    window.addEventListener("ss-window-state", (e) => {
      syncMaxBtn(Boolean(e?.detail?.isMaximized));
    });
    store.on("i18n:changed", syncLabels);
    syncMaxBtn(Boolean(window.__SOUNDSCOPE_MAXIMIZED__));
    sendWindowIpc("window:query_state");

    let lastNativeTheme = "";
    const syncNativeTheme = (theme) => {
      const next = theme || "obsidian";
      if (next !== lastNativeTheme) {
        lastNativeTheme = next;
        sendWindowIpc(`theme:${next}`);
      }
    };
    syncNativeTheme(store.getState().ui?.theme);
    store.subscribe((state, _prev, changedKeys) => {
      if (changedKeys.includes("ui")) {
        syncNativeTheme(state.ui?.theme);
      }
    });

    let lastMaxToggleAt = 0;
    const toggleMaxGuarded = () => {
      const now = Date.now();
      if (now - lastMaxToggleAt < 350) return;
      lastMaxToggleAt = now;
      sendWindowIpc("window:toggle_maximize");
    };

    document.addEventListener("mousedown", (e) => {
      if (!isWindowDragHit(e)) return;
      if (e.detail === 2) {
        e.preventDefault();
        toggleMaxGuarded();
        return;
      }
      if (e.detail > 2) return;
      e.preventDefault();
      sendWindowIpc("window:drag");
    });

    document.addEventListener("dblclick", (e) => {
      if (!isWindowDragHit(e)) return;
      e.preventDefault();
      toggleMaxGuarded();
    });
  }
}

function tr(key, fallback, params) {
  const val = t(key, params);
  return val && val !== key ? val : fallback;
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

function getLikedCount(state) {
  const tax = state.library?.taxonomies;
  if (tax && typeof tax.liked_count === "number") return tax.liked_count;
  const tracks = state.library?.allTracks || [];
  let count = 0;
  for (let i = 0; i < tracks.length; i++) {
    if (tracks[i].is_liked) count++;
  }
  return count;
}

function getActiveViewTitle(state) {
  if (state.mode === "studio") {
    return tr("studio_title", "Metadata & AI Studio");
  }
  const view = state.view || { name: "home", params: {} };
  const tab = state.listenFilters?.libraryTab || "tracks";
  switch (view.name) {
    case "home":
      return tr("nav_home", "Home");
    case "explore":
      return tr("nav_explore", "Explore");
    case "library": {
      const map = {
        tracks: tr("nav_tracks", "Tracks"),
        albums: tr("nav_albums", "Albums"),
        artists: tr("nav_artists", "Artists"),
        folders: tr("nav_folders", "Folders"),
      };
      return map[view.params?.tab || tab] || tr("nav_library", "Library");
    }
    case "liked":
      return tr("nav_liked", "Liked Songs");
    case "mixes":
      return tr("nav_mixes", "Smart Mixes");
    case "mix-detail":
      return view.params?.name || tr("nav_mixes", "Smart Mix");
    case "radio":
      return view.params?.name || tr("radio_badge", "Song Radio");
    case "album":
      return view.params?.name || tr("nav_albums", "Album");
    case "artist":
      return view.params?.name || tr("nav_artists", "Artist");
    case "playlist": {
      const pid = view.params?.id;
      const pl = (state.library?.playlists || []).find((p) => String(p.id) === String(pid));
      return pl ? pl.name : tr("nav_playlists", "Playlist");
    }
    default:
      return "SoundScope";
  }
}

function getFxSummary(player) {
  if (!player) return "";
  const parts = [];
  if (player.eqEnabled) parts.push("EQ");
  if (player.speed && Math.abs(player.speed - 1) > 0.01) {
    parts.push(`${Number(player.speed).toFixed(2).replace(/\.?0+$/, "")}x`);
  }
  if (player.abLoop?.active) parts.push("A-B");
  if (player.crossfadeSec > 0) parts.push(`XF ${player.crossfadeSec}s`);
  if (player.sleepTimer && player.sleepTimer.mode && player.sleepTimer.mode !== "off") {
    if (player.sleepTimer.mode === "track" || player.sleepTimer.mode === "end_of_track") {
      parts.push("EOT");
    } else if (player.sleepTimer.endsAt) {
      const mins = Math.max(1, Math.ceil((player.sleepTimer.endsAt - Date.now()) / 60000));
      parts.push(`${mins}m`);
    } else {
      parts.push(`${player.sleepTimer.mode}m`);
    }
  }
  return parts.join(" · ");
}

function getThemeMeta(theme) {
  switch (theme) {
    case "oled":
      return {
        icon: ICONS.contrast,
        label: tr("theme_oled", "Midnight OLED"),
      };
    case "light":
      return {
        icon: ICONS.sun,
        label: tr("theme_light", "Light Studio"),
      };
    default:
      return {
        icon: ICONS.moon,
        label: tr("theme_obsidian", "Obsidian Reference"),
      };
  }
}

function getUpcomingQueueCount(player) {
  if (!player || !Array.isArray(player.queueIds)) return 0;
  if (player.queueIndex >= 0) {
    return Math.max(0, player.queueIds.length - player.queueIndex - 1);
  }
  return player.queueIds.length;
}

export function initSidebar(railEl, topbarEl) {
  if (!railEl || !topbarEl) return;

  let lastRailSig = "";
  let lastTopbarSig = "";
  let mobileBackdrop = null;

  function isMobileViewport() {
    return window.innerWidth < 768;
  }

  function closeMobileRail() {
    if (mobileBackdrop) {
      mobileBackdrop.remove();
      mobileBackdrop = null;
    }
    if (isMobileViewport() && !store.getState().ui.railCollapsed) {
      store.setState({ ui: { railCollapsed: true } });
    }
  }

  function openMobileRail() {
    if (!isMobileViewport()) {
      store.setState({ ui: { railCollapsed: false } });
      return;
    }
    store.setState({ ui: { railCollapsed: false } });
    if (!mobileBackdrop) {
      mobileBackdrop = document.createElement("div");
      mobileBackdrop.className = "ss-rail-mobile-backdrop";
      mobileBackdrop.addEventListener("click", closeMobileRail);
      document.body.appendChild(mobileBackdrop);
    }
  }

  function renderRail(state) {
    const mode = state.mode || "listen";
    const viewName = state.view?.name || "home";
    const viewParams = state.view?.params || {};
    const libTab = viewParams.tab || state.listenFilters?.libraryTab || "tracks";
    const activeLib = getActiveLibrary(state);
    const totalTracks =
      state.library?.stats?.total ??
      state.library?.allTracks?.length ??
      activeLib?.track_count ??
      0;
    const savedTracks = state.library?.stats?.saved ?? 0;
    const untaggedTracks = state.library?.stats?.unprocessed ?? 0;
    const likedCount = getLikedCount(state);
    const playlists = state.library?.playlists || [];
    const theme = state.ui?.theme || "obsidian";
    const lang = state.ui?.lang || getLanguage();
    const collapsed = Boolean(state.ui?.railCollapsed);

    const plSig = playlists.map((p) => `${p.id}:${p.name}:${p.track_count}`).join("|");
    const sig = [
      mode,
      viewName,
      libTab,
      viewParams.id || "",
      activeLib?.id || "",
      activeLib?.name || "",
      activeLib?.available,
      totalTracks,
      savedTracks,
      untaggedTracks,
      likedCount,
      plSig,
      theme,
      lang,
      collapsed,
    ].join("::");

    if (sig === lastRailSig) return;
    lastRailSig = sig;

    const themeMeta = getThemeMeta(theme);
    const libName = activeLib?.name || tr("studio_library_card", "Library");
    const libDotClass = !activeLib
      ? ""
      : activeLib.available === false
        ? "is-offline"
        : "is-online";

    const isLibActive = (tab) =>
      mode === "listen" && viewName === "library" && libTab === tab;

    const listenNavHtml = `
      <nav class="ss-nav-group" aria-label="${escapeHtml(tr("nav_discover", "Discover"))}">
        <div class="ss-nav-group-header">
          <span class="ss-nav-label">${escapeHtml(tr("nav_discover", "Discover"))}</span>
        </div>
        <button type="button" class="ss-nav-item ${viewName === "home" ? "is-active" : ""}" data-nav="home" title="${escapeHtml(tr("nav_home", "Home"))}">
          ${ICONS.home}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_home", "Home"))}</span>
        </button>
        <button type="button" class="ss-nav-item ${viewName === "explore" ? "is-active" : ""}" data-nav="explore" title="${escapeHtml(tr("nav_explore", "Explore"))}">
          ${ICONS.compass}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_explore", "Explore"))}</span>
        </button>
      </nav>

      <nav class="ss-nav-group" aria-label="${escapeHtml(tr("nav_library", "Library"))}">
        <div class="ss-nav-group-header">
          <span class="ss-nav-label">${escapeHtml(tr("nav_library", "Library"))}</span>
        </div>
        <button type="button" class="ss-nav-item ${isLibActive("tracks") ? "is-active" : ""}" data-nav="library" data-tab="tracks" title="${escapeHtml(tr("nav_tracks", "Tracks"))}">
          ${ICONS.music}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_tracks", "Tracks"))}</span>
          <span class="ss-nav-pill">${totalTracks}</span>
        </button>
        <button type="button" class="ss-nav-item ${isLibActive("albums") || viewName === "album" ? "is-active" : ""}" data-nav="library" data-tab="albums" title="${escapeHtml(tr("nav_albums", "Albums"))}">
          ${ICONS.disc}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_albums", "Albums"))}</span>
        </button>
        <button type="button" class="ss-nav-item ${isLibActive("artists") || viewName === "artist" ? "is-active" : ""}" data-nav="library" data-tab="artists" title="${escapeHtml(tr("nav_artists", "Artists"))}">
          ${ICONS.users}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_artists", "Artists"))}</span>
        </button>
        <button type="button" class="ss-nav-item ${isLibActive("folders") ? "is-active" : ""}" data-nav="library" data-tab="folders" title="${escapeHtml(tr("nav_folders", "Folders"))}">
          ${ICONS.folder}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_folders", "Folders"))}</span>
        </button>
      </nav>

      <nav class="ss-nav-group" aria-label="${escapeHtml(tr("nav_collection", "Collection"))}">
        <div class="ss-nav-group-header">
          <span class="ss-nav-label">${escapeHtml(tr("nav_collection", "Collection"))}</span>
        </div>
        <button type="button" class="ss-nav-item is-liked-item ${viewName === "liked" ? "is-active" : ""}" data-nav="liked" title="${escapeHtml(tr("nav_liked", "Liked Songs"))}">
          ${likedCount > 0 ? ICONS.heartFilled : ICONS.heart}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_liked", "Liked Songs"))}</span>
          <span class="ss-nav-pill is-rose">${likedCount}</span>
        </button>
        <button type="button" class="ss-nav-item ${viewName === "mixes" || viewName === "mix-detail" ? "is-active" : ""}" data-nav="mixes" title="${escapeHtml(tr("nav_mixes", "Smart Mixes"))}">
          ${ICONS.sparkles}
          <span class="ss-nav-item-text">${escapeHtml(tr("nav_mixes", "Smart Mixes"))}</span>
        </button>
      </nav>

      <nav class="ss-nav-group" aria-label="${escapeHtml(tr("nav_playlists", "Playlists"))}">
        <div class="ss-nav-group-header">
          <span class="ss-nav-label">${escapeHtml(tr("nav_playlists", "Playlists"))}</span>
          <button type="button" class="ss-nav-add-btn" data-action="create-playlist" title="${escapeHtml(tr("nav_new_playlist", "New Playlist"))}">
            ${ICONS.plus}
          </button>
        </div>
        <div class="ss-nav-playlists">
          ${
            playlists.length === 0
              ? `<div class="ss-nav-empty">${escapeHtml(tr("rail_empty_playlists", "No playlists yet. Click + to create one."))}</div>`
              : playlists
                  .map((pl) => {
                    const active =
                      viewName === "playlist" && String(viewParams.id) === String(pl.id);
                    return `
                      <button type="button" class="ss-nav-item ${active ? "is-active" : ""}" data-playlist-id="${pl.id}" title="${escapeHtml(pl.name)}">
                        ${ICONS.listMusic}
                        <span class="ss-nav-item-text">${escapeHtml(pl.name)}</span>
                        <span class="ss-nav-pill">${pl.track_count ?? 0}</span>
                      </button>`;
                  })
                  .join("")
          }
        </div>
      </nav>
    `;

    const pct = totalTracks > 0 ? Math.round((savedTracks / totalTracks) * 100) : 0;
    const studioNavHtml = `
      <div class="ss-nav-group">
        <div class="ss-nav-group-header">
          <span class="ss-nav-label">${escapeHtml(tr("mode_studio", "Studio"))}</span>
        </div>
        <button type="button" class="ss-nav-item" data-action="open-library" title="${escapeHtml(tr("settings_manage_libraries", "Manage Library Profiles"))}">
          ${ICONS.hardDrive}
          <span class="ss-nav-item-text">${escapeHtml(tr("settings_manage_libraries", "Manage Library Profiles"))}</span>
        </button>
        <button type="button" class="ss-nav-item" data-action="open-taxonomy" title="${escapeHtml(tr("taxonomy_modal_title", "Taxonomy Browser"))}">
          ${ICONS.filter}
          <span class="ss-nav-item-text">${escapeHtml(tr("taxonomy_modal_title", "Taxonomy Browser"))}</span>
        </button>
        <button type="button" class="ss-nav-item" data-action="open-ai-settings" title="${escapeHtml(tr("settings_tab_ai", "AI Engine"))}">
          ${ICONS.sparkles}
          <span class="ss-nav-item-text">${escapeHtml(tr("settings_tab_ai", "AI Engine"))}</span>
        </button>
      </div>

      <div class="ss-rail-studio-note">
        <div class="ss-rail-studio-note-title">
          ${ICONS.wand}
          <span>${escapeHtml(tr("home_tagged_pct", `${pct}% tagged`, { pct }))}</span>
        </div>
        <div class="ss-rail-studio-note-desc">
          <span class="ss-mono" style="color:var(--ink-primary)">${savedTracks} / ${totalTracks}</span>
          ${escapeHtml(tr("studio_status_saved", "Saved to File"))}
          ${untaggedTracks > 0 ? ` · <span class="ss-mono">${untaggedTracks}</span> ${escapeHtml(tr("studio_status_untagged", "Untagged"))}` : ""}
        </div>
      </div>

      <div class="ss-nav-group">
        <button type="button" class="ss-nav-item" data-mode-switch="listen" title="${escapeHtml(tr("mode_listen_tip", "Switch to Listening Mode"))}">
          ${ICONS.audioWaveform}
          <span class="ss-nav-item-text">${escapeHtml(tr("mode_listen_tip", "Switch to Listening Mode"))}</span>
        </button>
      </div>
    `;

    railEl.innerHTML = `
      <div class="ss-rail-header">
        <div class="ss-rail-brand-row" data-window-drag="true">
          <button type="button" class="ss-brand" data-action="go-home" title="SoundScope">
            <span class="ss-brand-emblem">${BRAND_SVG}</span>
            <span class="ss-brand-wordmark">SoundScope</span>
          </button>
          <button type="button" class="ss-rail-collapse-btn" data-action="toggle-rail" title="${escapeHtml(tr("rail_collapse_tip", "Toggle Sidebar (Ctrl+B)"))}">
            ${ICONS.panelLeft}
          </button>
        </div>

        <div class="ss-mode-switch" role="tablist" aria-label="Mode">
          <button type="button" role="tab" aria-selected="${mode === "listen"}" class="ss-mode-btn ${mode === "listen" ? "is-active" : ""}" data-mode-switch="listen" title="${escapeHtml(tr("mode_listen_tip", "Switch to Listening Mode"))}">
            ${ICONS.audioWaveform}
            <span>${escapeHtml(tr("mode_listen", "Listen"))}</span>
          </button>
          <button type="button" role="tab" aria-selected="${mode === "studio"}" class="ss-mode-btn ${mode === "studio" ? "is-active" : ""}" data-mode-switch="studio" title="${escapeHtml(tr("mode_studio_tip", "Switch to AI Tagger & Metadata Studio"))}">
            ${ICONS.wand}
            <span>${escapeHtml(tr("mode_studio", "Studio"))}</span>
          </button>
        </div>

        <button type="button" class="ss-rail-search" data-action="open-palette" title="${escapeHtml(tr("sc_palette", "Open Command Palette"))}">
          ${ICONS.search}
          <span class="ss-rail-search-label">${escapeHtml(tr("nav_search_short", "Search..."))}</span>
          <kbd class="ss-kbd">Ctrl K</kbd>
        </button>

        <button type="button" class="ss-rail-library" data-action="open-library" title="${escapeHtml(activeLib?.root_path || tr("rail_library_switch_tip", "Switch Music Library Profile"))}">
          <span class="ss-status-dot ${libDotClass}"></span>
          <span class="ss-rail-library-meta">
            <span class="ss-rail-library-name">${escapeHtml(libName)}</span>
            <span class="ss-rail-library-count">${totalTracks}</span>
          </span>
          <span class="ss-rail-library-chev">${ICONS.chevronDown}</span>
        </button>
      </div>

      <div class="ss-rail-scroll">
        ${mode === "studio" ? studioNavHtml : listenNavHtml}
      </div>

      <div class="ss-rail-footer">
        <button type="button" class="ss-rail-util-btn" data-action="cycle-theme" title="${escapeHtml(`${tr("rail_theme_tip", "Cycle Theme")} · ${themeMeta.label}`)}">
          ${themeMeta.icon}
        </button>
        <button type="button" class="ss-rail-util-btn" data-action="open-shortcuts" title="${escapeHtml(tr("rail_shortcuts_tip", "Keyboard Shortcuts (?)"))}">
          ${ICONS.keyboard}
        </button>
        <button type="button" class="ss-rail-util-btn" data-action="open-settings" title="${escapeHtml(tr("rail_settings_tip", "Settings"))}">
          ${ICONS.settings}
        </button>
      </div>
    `;
  }

  function renderTopbar(state) {
    const mode = state.mode || "listen";
    const view = state.view || { name: "home", history: [], historyIndex: 0 };
    const canBack = (view.historyIndex || 0) > 0;
    const canFwd =
      Array.isArray(view.history) && (view.historyIndex || 0) < view.history.length - 1;
    const title = getActiveViewTitle(state);
    const drawerTab = state.ui?.drawerTab || "closed";
    const fxSummary = getFxSummary(state.player);
    const queueRemaining = getUpcomingQueueCount(state.player);
    const lang = state.ui?.lang || getLanguage();
    const activeLib = getActiveLibrary(state);
    const totalTracks =
      state.library?.stats?.total ?? state.library?.allTracks?.length ?? 0;
    const hasApiKey = Boolean(state.settings?.has_api_key);

    const sig = [
      mode,
      title,
      canBack,
      canFwd,
      drawerTab,
      fxSummary,
      queueRemaining,
      lang,
      activeLib?.name || "",
      totalTracks,
      hasApiKey,
    ].join("::");

    if (sig === lastTopbarSig) return;
    lastTopbarSig = sig;

    const existingBatchSlot = topbarEl.querySelector("#ssTopbarBatchSlot");
    const detachedBatchNodes = existingBatchSlot ? [...existingBatchSlot.childNodes] : [];

    const centerHtml =
      mode === "studio"
        ? `
          <div class="ss-studio-topbar-pill">
            <span class="ss-status-dot ${activeLib?.available === false ? "is-offline" : "is-online"}"></span>
            <span>${escapeHtml(activeLib?.name || tr("studio_library_card", "Library"))}</span>
            <span class="ss-mono">${totalTracks}</span>
            <span class="ss-studio-topbar-sep"></span>
            <span class="ss-status-dot ${hasApiKey ? "is-online" : "is-offline"}"></span>
            <span>${escapeHtml(hasApiKey ? tr("studio_api_ready", "AI Ready") : tr("studio_api_unset", "API Key Not Set"))}</span>
          </div>
          <div id="ssTopbarBatchSlot"></div>
        `
        : `
          <button type="button" class="ss-topbar-search-trigger" data-action="open-palette">
            ${ICONS.search}
            <span class="ss-topbar-search-text">${escapeHtml(tr("nav_search_placeholder", "Search tracks, artists, moods, actions..."))}</span>
            <kbd class="ss-kbd">Ctrl K</kbd>
          </button>
        `;

    topbarEl.innerHTML = `
      <div class="ss-topbar-left">
        <button type="button" class="ss-top-icon-btn ss-topbar-mobile-menu" data-action="mobile-rail" title="${escapeHtml(tr("rail_collapse_tip", "Menu"))}">
          ${ICONS.panelLeft}
        </button>
        <div class="ss-history-group">
          <button type="button" class="ss-top-icon-btn" data-action="nav-back" ${canBack ? "" : "disabled"} title="${escapeHtml(tr("nav_back", "Back"))}">
            ${ICONS.chevronLeft}
          </button>
          <button type="button" class="ss-top-icon-btn" data-action="nav-fwd" ${canFwd ? "" : "disabled"} title="${escapeHtml(tr("nav_forward", "Forward"))}">
            ${ICONS.chevronRight}
          </button>
        </div>
        <h1 class="ss-topbar-title" title="${escapeHtml(title)}">${escapeHtml(title)}</h1>
      </div>

      <div class="ss-topbar-center">
        ${centerHtml}
      </div>

      <div class="ss-topbar-right">
        ${
          fxSummary
            ? `<button type="button" class="ss-fx-pill" data-drawer-toggle="fx" title="${escapeHtml(tr("sc_fx", "Toggle Audio FX / Graphic EQ"))}">
                 <span class="ss-fx-pill-dot"></span>
                 <span>${escapeHtml(fxSummary)}</span>
               </button>`
            : ""
        }
        <button type="button" class="ss-top-icon-btn ${drawerTab === "fx" ? "is-active" : ""}" data-drawer-toggle="fx" title="${escapeHtml(tr("drawer_fx", "Audio FX"))} (E)">
          ${ICONS.sliders}
        </button>
        <button type="button" class="ss-top-icon-btn ${drawerTab === "lyrics" ? "is-active" : ""}" data-drawer-toggle="lyrics" title="${escapeHtml(tr("drawer_lyrics", "Lyrics"))} (Y)">
          ${ICONS.lyrics}
        </button>
        <button type="button" class="ss-top-icon-btn ${drawerTab === "inspector" ? "is-active" : ""}" data-drawer-toggle="inspector" title="${escapeHtml(tr("drawer_inspector", "Inspector"))} (I)">
          ${ICONS.info}
        </button>
        <button type="button" class="ss-top-icon-btn ${drawerTab === "queue" ? "is-active" : ""}" data-drawer-toggle="queue" title="${escapeHtml(tr("drawer_queue", "Queue"))} (Q)">
          ${ICONS.queue}
          ${queueRemaining > 0 ? `<span class="ss-top-badge">${queueRemaining > 99 ? "99+" : queueRemaining}</span>` : ""}
        </button>
        <span class="ss-topbar-divider"></span>
        <button type="button" class="ss-top-icon-btn" data-action="open-zen" title="${escapeHtml(tr("player_zen_open", "Immersive Zen Stage (F)"))}">
          ${ICONS.maximize}
        </button>
      </div>
    `;

    if (detachedBatchNodes.length > 0) {
      const slot = topbarEl.querySelector("#ssTopbarBatchSlot");
      if (slot) detachedBatchNodes.forEach((n) => slot.appendChild(n));
    }
  }

  // --- Event Delegation: Left Rail ---
  railEl.addEventListener("click", (e) => {
    const modeBtn = e.target.closest("[data-mode-switch]");
    if (modeBtn) {
      setMode(modeBtn.dataset.modeSwitch);
      closeMobileRail();
      return;
    }

    const navBtn = e.target.closest("[data-nav]");
    if (navBtn) {
      const dest = navBtn.dataset.nav;
      const tab = navBtn.dataset.tab;
      if (dest === "library" && tab) {
        navigate("library", { tab });
      } else {
        navigate(dest);
      }
      closeMobileRail();
      return;
    }

    const plBtn = e.target.closest("[data-playlist-id]");
    if (plBtn) {
      navigate("playlist", { id: Number(plBtn.dataset.playlistId) });
      closeMobileRail();
      return;
    }

    const actBtn = e.target.closest("[data-action]");
    if (!actBtn) return;

    switch (actBtn.dataset.action) {
      case "go-home":
        navigate("home");
        closeMobileRail();
        break;
      case "toggle-rail":
        toggleRail();
        break;
      case "open-palette":
        setPaletteOpen(true);
        closeMobileRail();
        break;
      case "open-library":
        store.emit("modal:open", { type: "library" });
        closeMobileRail();
        break;
      case "create-playlist":
        store.emit("modal:open", { type: "create-playlist" });
        closeMobileRail();
        break;
      case "open-taxonomy":
        store.emit("modal:open", { type: "taxonomy" });
        closeMobileRail();
        break;
      case "open-ai-settings":
        store.emit("modal:open", { type: "settings", payload: { tab: "ai" } });
        closeMobileRail();
        break;
      case "cycle-theme":
        cycleTheme();
        break;
      case "open-shortcuts":
        openShortcutsModal();
        closeMobileRail();
        break;
      case "open-settings":
        store.emit("modal:open", { type: "settings" });
        closeMobileRail();
        break;
    }
  });

  // --- Right-Click Context Menu on Sidebar Playlists ---
  railEl.addEventListener("contextmenu", (e) => {
    const plBtn = e.target.closest("[data-playlist-id]");
    if (!plBtn) return;
    e.preventDefault();
    store.emit("contextMenu:open", {
      type: "playlist",
      playlistId: Number(plBtn.dataset.playlistId),
      x: e.clientX,
      y: e.clientY,
    });
  });

  // --- Event Delegation: Topbar ---
  topbarEl.addEventListener("click", (e) => {
    const drawerBtn = e.target.closest("[data-drawer-toggle]");
    if (drawerBtn) {
      toggleDrawer(drawerBtn.dataset.drawerToggle);
      return;
    }

    const actBtn = e.target.closest("[data-action]");
    if (!actBtn) return;

    switch (actBtn.dataset.action) {
      case "mobile-rail":
        if (!isMobileViewport()) {
          toggleRail();
          break;
        }
        if (store.getState().ui.railCollapsed) openMobileRail();
        else closeMobileRail();
        break;
      case "nav-back":
        navigateBack();
        break;
      case "nav-fwd":
        navigateForward();
        break;
      case "open-palette":
        setPaletteOpen(true);
        break;
      case "open-zen":
        setZenOpen(true);
        break;
    }
  });

  store.subscribe((state) => {
    renderRail(state);
    renderTopbar(state);
  });

  mountNativeWindowChrome(topbarEl);

  const initial = store.getState();
  renderRail(initial);
  renderTopbar(initial);
}

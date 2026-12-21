// SoundScope v3 — Reactive Store, Event Bus & Navigation State

const PREF_PREFIX = "soundscope_v3_";

export function readPref(key, fallback = null, legacyKeys = []) {
  try {
    const val = localStorage.getItem(PREF_PREFIX + key);
    if (val !== null) return val;
    for (const legacy of legacyKeys) {
      const legacyVal = localStorage.getItem(legacy);
      if (legacyVal !== null) return legacyVal;
    }
  } catch (_) {}
  return fallback;
}

export function writePref(key, value) {
  try {
    if (value === null || value === undefined) {
      localStorage.removeItem(PREF_PREFIX + key);
    } else {
      localStorage.setItem(PREF_PREFIX + key, String(value));
    }
  } catch (_) {}
}

export function readJsonPref(key, fallback = null) {
  const raw = readPref(key, null);
  if (!raw) return fallback;
  try {
    return JSON.parse(raw);
  } catch (_) {
    return fallback;
  }
}

export function writeJsonPref(key, value) {
  try {
    writePref(key, JSON.stringify(value));
  } catch (_) {}
}

const VALID_THEMES = ["obsidian", "oled", "light"];
const VALID_MODES = ["listen", "studio"];
const VALID_DRAWERS = ["closed", "queue", "lyrics", "inspector", "fx"];

function normalizeMode(raw) {
  if (raw === "studio") return "studio";
  if (raw === "listen" || raw === "player") return "listen";
  return "listen";
}

function normalizeTheme(raw) {
  return VALID_THEMES.includes(raw) ? raw : "obsidian";
}

function normalizeLang(raw) {
  return raw === "id" ? "id" : "en";
}

const initialTheme = normalizeTheme(readPref("theme", "obsidian"));
const initialLang = normalizeLang(readPref("lang", "en", ["soundscope_language", "sonictag_language"]));
const initialMode = normalizeMode(readPref("mode", "listen", ["soundscope_default_mode", "soundscope_app_mode", "sonictag_app_mode"]));
const initialRailCollapsed = readPref("rail_collapsed", "false", ["soundscope_sidebar_collapsed", "sonictag_sidebar_collapsed"]) === "true";
const initialAmbient = readPref("ambient", "true") !== "false";

const MERGEABLE_SLICES = new Set([
  "view",
  "ui",
  "library",
  "player",
  "listenFilters",
  "studioFilters",
  "settings"
]);

function isPlainObject(v) {
  return v !== null && typeof v === "object" && !Array.isArray(v) && !(v instanceof Map) && !(v instanceof Set);
}

let state = {
  mode: initialMode,
  view: {
    name: "home",
    params: {},
    history: [{ name: "home", params: {} }],
    historyIndex: 0
  },
  ui: {
    theme: initialTheme,
    lang: initialLang,
    railCollapsed: initialRailCollapsed,
    drawerTab: "closed",
    zenOpen: false,
    zenPanel: readPref("zen_panel", "split"),
    visualizerMode: readPref("visualizer_mode", "bars"),
    ambientEnabled: initialAmbient,
    paletteOpen: false
  },
  library: {
    libraries: [],
    activeLibraryId: null,
    allTracks: [],
    tracksById: new Map(),
    playlists: [],
    smartMixes: null,
    homeData: null,
    taxonomies: null,
    stats: null,
    loading: true
  },
  player: {
    currentTrackId: null,
    isPlaying: false,
    currentTime: 0,
    duration: 0,
    volume: parseFloat(readPref("volume", "0.85")) || 0.85,
    muted: false,
    shuffle: false,
    repeat: "all",
    queueIds: [],
    originalQueueIds: [],
    queueIndex: -1,
    historyIds: [],
    autoplayRadio: readPref("autoplay_radio", "true") !== "false",
    contextLabel: "",
    speed: 1.0,
    preservePitch: true,
    crossfadeSec: 0,
    normalization: true,
    eqEnabled: false,
    eqPreset: "flat",
    eqGains: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
    abLoop: { a: null, b: null, active: false },
    sleepTimer: { mode: "off", endsAt: null },
    audioError: null
  },
  listenFilters: {
    search: "",
    genre: "",
    parentGenre: "",
    subGenre: "",
    mood: "",
    tempo: "",
    decade: "",
    likedOnly: false,
    sortBy: "title",
    sortOrder: "asc",
    libraryTab: "tracks",
    folderPath: ""
  },
  studioFilters: {
    search: "",
    status: "",
    decade: "",
    parentGenre: "",
    genre: "",
    subGenre: "",
    sortBy: "title",
    sortOrder: "asc",
    selectedIds: new Set()
  },
  settings: {}
};

const stateListeners = new Set();
const eventListeners = new Map();

function syncDomAttributes(next) {
  const html = document.documentElement;
  if (html && html.dataset.theme !== next.ui.theme) {
    html.dataset.theme = next.ui.theme;
  }
  if (html && html.lang !== next.ui.lang) {
    html.lang = next.ui.lang;
  }

  const metaTheme = document.querySelector('meta[name="theme-color"]');
  if (metaTheme) {
    const colorMap = { obsidian: "#0A0908", oled: "#000000", light: "#EFECE6" };
    metaTheme.setAttribute("content", colorMap[next.ui.theme] || "#0A0908");
  }

  const appEl = document.getElementById("ssApp");
  if (appEl) {
    appEl.dataset.mode = next.mode;
    appEl.dataset.view = next.view.name;
    appEl.dataset.rail = next.ui.railCollapsed ? "collapsed" : "expanded";
    appEl.dataset.drawer = next.ui.drawerTab;
  }

  const viewportEl = document.getElementById("ssViewport");
  const studioEl = document.getElementById("ssStudioRoot");
  if (viewportEl) viewportEl.hidden = next.mode !== "listen";
  if (studioEl) studioEl.hidden = next.mode !== "studio";

  const zenEl = document.getElementById("ssZenStage");
  if (zenEl) zenEl.hidden = !next.ui.zenOpen;

  const paletteEl = document.getElementById("ssPaletteRoot");
  if (paletteEl) paletteEl.hidden = !next.ui.paletteOpen;
}

export const store = {
  getState() {
    return state;
  },

  setState(patchOrFn) {
    const patch = typeof patchOrFn === "function" ? patchOrFn(state) : patchOrFn;
    if (!patch || !isPlainObject(patch)) return state;

    const prevState = state;
    const nextState = { ...state };
    const changedKeys = [];

    for (const [key, val] of Object.entries(patch)) {
      if (MERGEABLE_SLICES.has(key) && isPlainObject(val)) {
        const merged = { ...prevState[key], ...val };
        // Keep library.tracksById synchronized whenever allTracks changes without explicit tracksById
        if (key === "library" && Array.isArray(val.allTracks) && !val.tracksById) {
          const map = new Map();
          for (const trk of val.allTracks) {
            if (trk && trk.id !== undefined) map.set(trk.id, trk);
          }
          merged.tracksById = map;
        }
        nextState[key] = merged;
      } else {
        nextState[key] = val;
      }
      changedKeys.push(key);
    }

    state = nextState;
    syncDomAttributes(state);

    for (const fn of stateListeners) {
      try {
        fn(state, prevState, changedKeys);
      } catch (err) {
        console.error("[SoundScope:store] subscriber error:", err);
      }
    }
    return state;
  },

  subscribe(fn) {
    if (typeof fn !== "function") return () => {};
    stateListeners.add(fn);
    return () => stateListeners.delete(fn);
  },

  emit(event, payload) {
    const handlers = eventListeners.get(event);
    if (!handlers || handlers.size === 0) return;
    for (const fn of Array.from(handlers)) {
      try {
        fn(payload);
      } catch (err) {
        console.error(`[SoundScope:bus] error in '${event}' listener:`, err);
      }
    }
  },

  on(event, fn) {
    if (typeof fn !== "function") return () => {};
    let set = eventListeners.get(event);
    if (!set) {
      set = new Set();
      eventListeners.set(event, set);
    }
    set.add(fn);
    return () => {
      const current = eventListeners.get(event);
      if (current) current.delete(fn);
    };
  }
};

export function getTrack(trackId) {
  if (trackId === null || trackId === undefined) return null;
  const { tracksById, allTracks } = state.library;
  const numId = Number(trackId);
  if (tracksById instanceof Map) {
    const found = tracksById.get(numId) ?? tracksById.get(trackId);
    if (found) return found;
  }
  return allTracks.find((t) => t.id === numId || t.id === trackId) || null;
}

export function navigate(name, params = {}, opts = {}) {
  if (!name) return;
  const cleanParams = isPlainObject(params) ? { ...params } : {};
  const cur = state.view;
  const curEntry = cur.history[cur.historyIndex];
  const sameRoute = curEntry && curEntry.name === name && JSON.stringify(curEntry.params || {}) === JSON.stringify(cleanParams);

  let nextHistory = cur.history;
  let nextIndex = cur.historyIndex;

  if (!sameRoute) {
    if (opts.replace) {
      nextHistory = cur.history.slice();
      nextHistory[nextIndex] = { name, params: cleanParams };
    } else {
      nextHistory = cur.history.slice(0, cur.historyIndex + 1);
      nextHistory.push({ name, params: cleanParams });
      if (nextHistory.length > 60) {
        nextHistory.shift();
      }
      nextIndex = nextHistory.length - 1;
    }
  }

  const patch = {
    view: {
      name,
      params: cleanParams,
      history: nextHistory,
      historyIndex: nextIndex
    }
  };

  if (name === "library" && cleanParams.tab) {
    patch.listenFilters = { libraryTab: cleanParams.tab };
  }

  if (!opts.keepMode && state.mode !== "listen") {
    patch.mode = "listen";
    writePref("mode", "listen");
  }

  store.setState(patch);
}

export function navigateBack() {
  const { history, historyIndex } = state.view;
  if (historyIndex <= 0) return false;
  const nextIndex = historyIndex - 1;
  const entry = history[nextIndex];
  if (!entry) return false;
  const patch = {
    mode: "listen",
    view: {
      name: entry.name,
      params: entry.params || {},
      history,
      historyIndex: nextIndex
    }
  };
  if (entry.name === "library" && entry.params?.tab) {
    patch.listenFilters = { libraryTab: entry.params.tab };
  }
  store.setState(patch);
  return true;
}

export function navigateForward() {
  const { history, historyIndex } = state.view;
  if (historyIndex >= history.length - 1) return false;
  const nextIndex = historyIndex + 1;
  const entry = history[nextIndex];
  if (!entry) return false;
  const patch = {
    mode: "listen",
    view: {
      name: entry.name,
      params: entry.params || {},
      history,
      historyIndex: nextIndex
    }
  };
  if (entry.name === "library" && entry.params?.tab) {
    patch.listenFilters = { libraryTab: entry.params.tab };
  }
  store.setState(patch);
  return true;
}

export function setMode(mode) {
  const next = VALID_MODES.includes(mode) ? mode : normalizeMode(mode);
  writePref("mode", next);
  store.setState({ mode: next });
}

export function setDrawer(tab) {
  const next = VALID_DRAWERS.includes(tab) ? tab : "closed";
  const patch = { ui: { drawerTab: next } };
  if (next !== "closed" && window.innerWidth >= 1024 && window.innerWidth < 1280 && !state.ui.railCollapsed) {
    patch.ui.railCollapsed = true;
  }
  store.setState(patch);
}

export function toggleDrawer(tab) {
  if (!VALID_DRAWERS.includes(tab) || tab === "closed") {
    setDrawer("closed");
    return;
  }
  setDrawer(state.ui.drawerTab === tab ? "closed" : tab);
}

export function setZenOpen(open) {
  const isOpen = Boolean(open);
  store.setState({ ui: { zenOpen: isOpen } });
}

export function setTheme(theme) {
  const next = normalizeTheme(theme);
  writePref("theme", next);
  store.setState({ ui: { theme: next } });
}

export function cycleTheme() {
  const idx = VALID_THEMES.indexOf(state.ui.theme);
  const next = VALID_THEMES[(idx + 1) % VALID_THEMES.length];
  setTheme(next);
  return next;
}

export function setPaletteOpen(open) {
  const isOpen = Boolean(open);
  store.setState({ ui: { paletteOpen: isOpen } });
}

export function setRailCollapsed(collapsed) {
  const isCollapsed = Boolean(collapsed);
  writePref("rail_collapsed", isCollapsed ? "true" : "false");
  store.setState({ ui: { railCollapsed: isCollapsed } });
}

export function toggleRail() {
  setRailCollapsed(!state.ui.railCollapsed);
}

export function syncRootAttributes() {
  syncDomAttributes(state);
}

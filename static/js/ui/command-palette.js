// ============================================================================
// SoundScope v3 — Universal Command Palette (Ctrl+K / /)
// Zero-lag client fuzzy search across tracks, artists, albums, playlists,
// smart mixes, moods, + live server merge & quick actions.
// ============================================================================

import {
  store,
  navigate,
  setMode,
  setDrawer,
  setZenOpen,
  cycleTheme,
  setPaletteOpen,
} from "../state.js";
import { api, coverUrl } from "../api.js";
import { escapeHtml, formatTime, debounce, parseArtists, ICONS } from "../utils.js";
import { t } from "../i18n.js";
import { showToast } from "./toast.js";
import { openShortcutsModal } from "./shortcuts.js";
import { audioEngine } from "../audio/engine.js";

function tr(key, fallback, params) {
  const val = t(key, params);
  return val && val !== key ? val : fallback;
}

function fuzzyScore(text, query) {
  if (!text || !query) return 0;
  const hay = String(text).toLowerCase();
  const q = query.toLowerCase().trim();
  if (!q) return 0;
  if (hay === q) return 120;
  if (hay.startsWith(q)) return 95;
  const wordIdx = hay.indexOf(" " + q);
  if (wordIdx !== -1) return 80;
  const subIdx = hay.indexOf(q);
  if (subIdx !== -1) return 65 - Math.min(20, subIdx * 0.5);

  let qi = 0;
  let streak = 0;
  let maxStreak = 0;
  for (let i = 0; i < hay.length && qi < q.length; i++) {
    if (hay[i] === q[qi]) {
      qi++;
      streak++;
      if (streak > maxStreak) maxStreak = streak;
    } else {
      streak = 0;
    }
  }
  if (qi === q.length) {
    return 25 + maxStreak * 4;
  }
  return 0;
}

function scoreTrack(track, q) {
  const title = track.title || track.file_name || "";
  const artist = track.artist || "";
  const album = track.album || "";
  const genre = [track.parent_genre, track.genre, track.sub_genre].filter(Boolean).join(" ");
  const mood = Array.isArray(track.mood) ? track.mood.join(" ") : "";
  const extra = [track.decade, track.tempo].filter(Boolean).join(" ");

  return Math.max(
    fuzzyScore(title, q) * 1.25,
    fuzzyScore(artist, q) * 1.15,
    fuzzyScore(`${artist} ${title}`, q) * 1.1,
    fuzzyScore(album, q) * 0.9,
    fuzzyScore(genre, q) * 0.78,
    fuzzyScore(mood, q) * 0.75,
    fuzzyScore(extra, q) * 0.65
  );
}

function getActiveLib(state) {
  const libs = state.library?.libraries || [];
  return (
    libs.find((l) => l.id === state.library?.activeLibraryId) ||
    libs.find((l) => l.is_active) ||
    null
  );
}

function buildQuickActions(state) {
  const currentId = state.player?.currentTrackId;
  const mode = state.mode || "listen";
  const activeLib = getActiveLib(state);

  const actions = [
    {
      id: "act-zen",
      kind: "action",
      title: tr("action_open_zen", "Open Zen Stage"),
      subtitle: tr("player_zen_open", "Immersive visualizer, lyrics & album art"),
      tag: "F",
      icon: ICONS.maximize,
      keywords: "zen fullscreen now playing visualizer stage",
      run: () => setZenOpen(true),
    },
    {
      id: "act-eq",
      kind: "action",
      title: tr("action_open_eq", "Open Graphic EQ & Audio FX"),
      subtitle: tr("fx_eq_title", "10-Band EQ, crossfade, speed, A-B loop, sleep timer"),
      tag: "E",
      icon: ICONS.sliders,
      keywords: "eq equalizer dsp audio fx bass crossfade speed loop",
      run: () => setDrawer("fx"),
    },
    {
      id: "act-lyrics",
      kind: "action",
      title: tr("sc_lyrics", "Toggle Lyrics Drawer"),
      subtitle: tr("drawer_lyrics", "Synced & unsynced lyrics panel"),
      tag: "Y",
      icon: ICONS.lyrics,
      keywords: "lyrics lrc sing text",
      run: () => setDrawer("lyrics"),
    },
    {
      id: "act-queue",
      kind: "action",
      title: tr("sc_queue", "Toggle Queue Drawer"),
      subtitle: tr("queue_up_next", "Reorder Up Next & listening history"),
      tag: "Q",
      icon: ICONS.queue,
      keywords: "queue up next history",
      run: () => setDrawer("queue"),
    },
    {
      id: "act-explore",
      kind: "action",
      title: tr("explore_tab_atlas", "Explore Sonic Atlas"),
      subtitle: tr("explore_subtitle", "Navigate your library by sonic energy, mood, genre, and era"),
      tag: "Explore",
      icon: ICONS.compass,
      keywords: "explore map atlas sonic universe constellation vibe",
      run: () => navigate("explore"),
    },
    {
      id: "act-mode",
      kind: "action",
      title: tr("action_toggle_mode", "Switch Listen / Studio Mode"),
      subtitle:
        mode === "listen"
          ? tr("mode_studio_tip", "Switch to AI Tagger & Metadata Studio")
          : tr("mode_listen_tip", "Switch to Listening Mode"),
      tag: mode === "listen" ? "Studio" : "Listen",
      icon: mode === "listen" ? ICONS.wand : ICONS.audioWaveform,
      keywords: "studio tagger ai listen player mode switch",
      run: () => setMode(mode === "listen" ? "studio" : "listen"),
    },
    {
      id: "act-library",
      kind: "action",
      title: tr("action_open_library", "Switch Music Library"),
      subtitle: tr("library_modal_subtitle", "Switch between local folders and external drives safely"),
      tag: "Library",
      icon: ICONS.hardDrive,
      keywords: "library folder scan drive external 2020s profile",
      run: () => store.emit("modal:open", { type: "library" }),
    },
    {
      id: "act-scan",
      kind: "action",
      title: tr("action_scan_library", "Scan Active Library Folder"),
      subtitle: activeLib?.root_path || tr("library_scan_refresh", "Refresh active folder tracks"),
      tag: "Scan",
      icon: ICONS.refresh,
      keywords: "scan refresh folder rescan sync",
      run: async () => {
        if (!activeLib?.root_path) {
          store.emit("modal:open", { type: "library" });
          return;
        }
        try {
          showToast(tr("studio_scanning", "Scanning..."), "info", 2200);
          const res = await api.scan({ directory: activeLib.root_path, clear_previous: false });
          showToast(
            tr("toast_scan_done", `Scanned ${res?.scanned_count ?? 0} tracks`, {
              n: res?.scanned_count ?? 0,
            }),
            "ok"
          );
          store.emit("library:refresh");
        } catch (err) {
          showToast(err?.message || "Scan failed", "error");
        }
      },
    },
    {
      id: "act-sleep",
      kind: "action",
      title: tr("action_sleep_30", "Set Sleep Timer (30 min)"),
      subtitle: tr("fx_sleep_timer", "Automatically fade out and pause after 30 minutes"),
      tag: "30m",
      icon: ICONS.clock,
      keywords: "sleep timer 30m night pause",
      run: () => {
        if (audioEngine && typeof audioEngine.setSleepTimer === "function") {
          audioEngine.setSleepTimer("30");
        }
      },
    },
    {
      id: "act-theme",
      kind: "action",
      title: tr("action_cycle_theme", "Cycle Theme"),
      subtitle: tr("rail_theme_tip", "Obsidian Reference / Midnight OLED / Light Studio"),
      tag: "Theme",
      icon: ICONS.contrast,
      keywords: "theme dark light oled obsidian appearance color",
      run: () => cycleTheme(),
    },
    {
      id: "act-playlist",
      kind: "action",
      title: tr("nav_new_playlist", "New Playlist"),
      subtitle: tr("playlist_create_title", "Create a new custom playlist"),
      tag: "+",
      icon: ICONS.plus,
      keywords: "playlist create new collection",
      run: () => store.emit("modal:open", { type: "create-playlist" }),
    },
    {
      id: "act-settings",
      kind: "action",
      title: tr("action_open_settings", "Open Settings"),
      subtitle: tr("settings_tab_general", "Appearance, language, library sync & Gemini AI"),
      tag: "Settings",
      icon: ICONS.settings,
      keywords: "settings preferences language gemini api key sync",
      run: () => store.emit("modal:open", { type: "settings" }),
    },
    {
      id: "act-shortcuts",
      kind: "action",
      title: tr("action_open_shortcuts", "Show Keyboard Shortcuts"),
      subtitle: tr("shortcuts_title", "Complete playback & navigation shortcut sheet"),
      tag: "?",
      icon: ICONS.keyboard,
      keywords: "shortcuts hotkeys keys help",
      run: () => openShortcutsModal(),
    },
  ];

  if (currentId) {
    actions.splice(2, 0, {
      id: "act-radio",
      kind: "action",
      title: tr("action_start_radio", "Start Song Radio from Current Track"),
      subtitle: tr("radio_badge", "Queue 30 sonically similar tracks"),
      tag: "Radio",
      icon: ICONS.radio,
      keywords: "radio similar station vibe autoplay",
      run: () => store.emit("player:startRadio", { trackId: currentId }),
    });
  }

  return actions;
}

export function initCommandPalette(paletteRootEl) {
  if (!paletteRootEl) return;

  let isOpen = false;
  let query = "";
  let selectedIdx = 0;
  let flatItems = [];
  let serverResults = null;

  const fetchServerSearch = debounce(async (q) => {
    if (!isOpen || !q || q.trim().length < 2) return;
    try {
      const res = await api.search(q.trim(), 8);
      if (isOpen && query.trim() === q.trim()) {
        serverResults = res;
        renderResults();
      }
    } catch (_) {
      // Client fuzzy index already covers all loaded tracks
    }
  }, 160);

  function makeTrackItem(trk) {
    return {
      id: `trk-${trk.id}`,
      kind: "track",
      track: trk,
      title: trk.title || trk.file_name,
      subtitle: [trk.artist || "—", trk.album].filter(Boolean).join(" · "),
      tag: trk.duration ? formatTime(trk.duration) : "",
      coverTrack: trk,
      run: () => {
        store.emit("player:playTrack", {
          trackId: trk.id,
          contextLabel: trk.album || tr("palette_quick_search", "Quick Search"),
        });
      },
      playNext: () => {
        store.emit("player:enqueue", { trackIds: [trk.id], position: "next" });
      },
    };
  }

  function collectGroups(state, rawQuery) {
    const q = rawQuery.trim();
    const allTracks = state.library?.allTracks || [];
    const playlists = state.library?.playlists || [];
    const mixesObj = state.library?.smartMixes || {};
    const allMixes = [
      ...(mixesObj.style_mixes || []),
      ...(mixesObj.mood_mixes || []),
      ...(mixesObj.decade_mixes || []),
      ...(mixesObj.special_mixes || []),
    ];
    const actions = buildQuickActions(state);

    if (!q) {
      const groups = [];
      const recent = state.library?.homeData?.recent || [];
      const featured = recent.length > 0 ? recent.slice(0, 4) : allTracks.slice(0, 4);
      if (featured.length > 0) {
        groups.push({
          title:
            recent.length > 0
              ? tr("home_recently_played", "Recently Played")
              : tr("palette_group_tracks", "Tracks"),
          items: featured.map((trk) => makeTrackItem(trk)),
        });
      }
      groups.push({
        title: tr("palette_group_actions", "Quick Actions"),
        items: actions.slice(0, 8),
      });
      return groups;
    }

    // 1. Tracks
    const scoredTracks = [];
    for (let i = 0; i < allTracks.length; i++) {
      const trk = allTracks[i];
      const sc = scoreTrack(trk, q);
      if (sc > 0) scoredTracks.push({ trk, sc });
    }
    scoredTracks.sort((a, b) => b.sc - a.sc);
    const trackMatches = scoredTracks.slice(0, 8).map((x) => ({
      ...makeTrackItem(x.trk),
      _score: x.sc,
    }));

    if (serverResults && Array.isArray(serverResults.tracks)) {
      const seen = new Set(trackMatches.map((x) => x.track.id));
      for (const st of serverResults.tracks) {
        if (!seen.has(st.id) && trackMatches.length < 10) {
          seen.add(st.id);
          trackMatches.push({ ...makeTrackItem(st), _score: 50 });
        }
      }
    }

    // 2. Artists & Albums derived via parseArtists({ primary, all, featured })
    const artistMap = new Map();
    const albumMap = new Map();
    for (let i = 0; i < allTracks.length; i++) {
      const trk = allTracks[i];
      const parsed = parseArtists(trk.artist, trk.album_artist);
      const artistNames = Array.isArray(parsed) ? parsed : parsed?.all || [];
      for (const name of artistNames) {
        if (!name || name === "Unknown Artist") continue;
        if (!artistMap.has(name)) {
          artistMap.set(name, { name, count: 0, coverTrack: trk });
        }
        artistMap.get(name).count++;
      }
      if (trk.album) {
        if (!albumMap.has(trk.album)) {
          albumMap.set(trk.album, {
            name: trk.album,
            artist: trk.album_artist || trk.artist || "",
            year: trk.release_year,
            count: 0,
            coverTrack: trk,
          });
        }
        albumMap.get(trk.album).count++;
      }
    }

    const artistMatches = [];
    for (const a of artistMap.values()) {
      const sc = fuzzyScore(a.name, q);
      if (sc > 0) {
        artistMatches.push({
          id: `art-${a.name}`,
          kind: "artist",
          title: a.name,
          subtitle: tr("lib_tracks_count", `${a.count} tracks`, { n: a.count }),
          tag: tr("lib_artist_label", "Artist"),
          coverTrack: a.coverTrack,
          roundThumb: true,
          _score: sc * 1.1,
          run: () => navigate("artist", { name: a.name }),
        });
      }
    }
    artistMatches.sort((a, b) => b._score - a._score);

    const albumMatches = [];
    for (const al of albumMap.values()) {
      const sc = Math.max(fuzzyScore(al.name, q), fuzzyScore(al.artist, q) * 0.75);
      if (sc > 0) {
        albumMatches.push({
          id: `alb-${al.name}`,
          kind: "album",
          title: al.name,
          subtitle: [al.artist, al.year].filter(Boolean).join(" · "),
          tag: tr("lib_album_label", "Album"),
          coverTrack: al.coverTrack,
          _score: sc,
          run: () => navigate("album", { name: al.name }),
        });
      }
    }
    albumMatches.sort((a, b) => b._score - a._score);

    // 3. Playlists & Smart Mixes
    const collectionMatches = [];
    for (const pl of playlists) {
      const sc = fuzzyScore(pl.name, q);
      if (sc > 0) {
        collectionMatches.push({
          id: `pl-${pl.id}`,
          kind: "playlist",
          title: pl.name,
          subtitle: tr("lib_tracks_count", `${pl.track_count ?? 0} tracks`, { n: pl.track_count ?? 0 }),
          tag: tr("playlist_badge", "Playlist"),
          icon: ICONS.listMusic,
          _score: sc,
          run: () => navigate("playlist", { id: pl.id }),
        });
      }
    }
    for (const mx of allMixes) {
      const sc = Math.max(
        fuzzyScore(mx.name, q),
        fuzzyScore(mx.subtitle || "", q) * 0.8,
        fuzzyScore(mx.filter_value || "", q) * 0.9
      );
      if (sc > 0) {
        collectionMatches.push({
          id: `mix-${mx.id}`,
          kind: "mix",
          title: mx.name,
          subtitle: mx.subtitle || tr("lib_tracks_count", `${mx.track_count || 0} tracks`, { n: mx.track_count || 0 }),
          tag: tr("mix_badge", "Smart Mix"),
          icon: ICONS.sparkles,
          _score: sc,
          run: () => navigate("mix-detail", { id: mx.id, name: mx.name }),
        });
      }
    }
    collectionMatches.sort((a, b) => b._score - a._score);

    // 4. Quick Actions
    const actionMatches = actions
      .map((a) => ({
        ...a,
        _score: Math.max(fuzzyScore(a.title, q) * 1.1, fuzzyScore(a.keywords, q) * 0.95),
      }))
      .filter((a) => a._score > 0)
      .sort((a, b) => b._score - a._score)
      .slice(0, 5);

    const groups = [];
    const topCandidates = [
      trackMatches[0],
      artistMatches[0],
      albumMatches[0],
      collectionMatches[0],
      actionMatches[0],
    ]
      .filter(Boolean)
      .sort((a, b) => (b._score || 0) - (a._score || 0));

    const topMatch = topCandidates[0] || null;
    if (topMatch) {
      groups.push({
        title: tr("palette_group_top", "Top Match"),
        items: [{ ...topMatch, isTopMatch: true }],
      });
    }

    const skipId = topMatch ? topMatch.id : null;
    const remTracks = trackMatches.filter((x) => x.id !== skipId).slice(0, 6);
    if (remTracks.length > 0) {
      groups.push({ title: tr("palette_group_tracks", "Tracks"), items: remTracks });
    }

    const remArtists = artistMatches.filter((x) => x.id !== skipId).slice(0, 3);
    if (remArtists.length > 0) {
      groups.push({ title: tr("palette_group_artists", "Artists"), items: remArtists });
    }

    const remAlbums = albumMatches.filter((x) => x.id !== skipId).slice(0, 3);
    if (remAlbums.length > 0) {
      groups.push({ title: tr("palette_group_albums", "Albums"), items: remAlbums });
    }

    const remCols = collectionMatches.filter((x) => x.id !== skipId).slice(0, 4);
    if (remCols.length > 0) {
      groups.push({
        title: tr("palette_group_playlists", "Playlists & Mixes"),
        items: remCols,
      });
    }

    const remActions = actionMatches.filter((x) => x.id !== skipId);
    if (remActions.length > 0) {
      groups.push({
        title: tr("palette_group_actions", "Quick Actions"),
        items: remActions,
      });
    }

    return groups;
  }

  function renderThumb(item) {
    if (item.coverTrack) {
      const cls = `ss-palette-thumb ${item.roundThumb ? "is-round" : ""}`;
      const url = coverUrl(item.coverTrack);
      return `<div class="${cls}"><span class="ss-cover-fallback">${ICONS.disc}</span>${
        url ? `<img class="ss-cover-img" src="${escapeHtml(url)}" alt="" loading="lazy">` : ""
      }</div>`;
    }
    return `<div class="ss-palette-thumb">${item.icon || ICONS.search}</div>`;
  }

  function renderResults() {
    const body = paletteRootEl.querySelector(".ss-palette-body");
    if (!body) return;
    const groups = collectGroups(store.getState(), query);
    flatItems = [];

    if (groups.length === 0) {
      body.innerHTML = `<div class="ss-palette-empty">${escapeHtml(tr("palette_empty", "No matches found"))}</div>`;
      return;
    }

    let idx = 0;
    const html = groups
      .map((g) => {
        const rows = g.items
          .map((item) => {
            const myIdx = idx++;
            flatItems.push(item);
            const selected = myIdx === selectedIdx;
            const quickNextBtn =
              item.kind === "track"
                ? `<button type="button" class="ss-palette-quick-btn" data-palette-next="${myIdx}" title="${escapeHtml(tr("ctx_play_next", "Play Next"))}">${ICONS.queue}</button>`
                : "";
            return `
              <div role="option" aria-selected="${selected}" class="ss-palette-item ${selected ? "is-selected" : ""} ${item.isTopMatch ? "is-top-match" : ""}" data-palette-idx="${myIdx}">
                ${renderThumb(item)}
                <div class="ss-palette-meta">
                  <div class="ss-palette-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</div>
                  <div class="ss-palette-sub" title="${escapeHtml(item.subtitle || "")}">${escapeHtml(item.subtitle || "")}</div>
                </div>
                <div class="ss-palette-right">
                  ${quickNextBtn}
                  ${item.tag ? `<span class="ss-palette-tag">${escapeHtml(item.tag)}</span>` : ""}
                </div>
              </div>
            `;
          })
          .join("");
        return `
          <div class="ss-palette-group">
            <div class="ss-palette-group-title">${escapeHtml(g.title)}</div>
            ${rows}
          </div>
        `;
      })
      .join("");

    if (selectedIdx >= flatItems.length) {
      selectedIdx = Math.max(0, flatItems.length - 1);
    }
    body.innerHTML = html;
  }

  function updateSelectedHighlight() {
    const nodes = paletteRootEl.querySelectorAll(".ss-palette-item");
    nodes.forEach((el) => {
      const i = Number(el.dataset.paletteIdx);
      const isSel = i === selectedIdx;
      el.classList.toggle("is-selected", isSel);
      el.setAttribute("aria-selected", String(isSel));
      if (isSel) el.scrollIntoView({ block: "nearest" });
    });
  }

  function executeItem(idx, shiftKey = false) {
    const item = flatItems[idx];
    if (!item) return;
    setPaletteOpen(false);
    if (shiftKey && typeof item.playNext === "function") {
      item.playNext();
    } else if (typeof item.run === "function") {
      item.run();
    }
  }

  function open() {
    isOpen = true;
    query = "";
    selectedIdx = 0;
    serverResults = null;

    paletteRootEl.innerHTML = `
      <div class="ss-palette" role="dialog" aria-modal="true" aria-label="${escapeHtml(tr("sc_palette", "Command Palette"))}">
        <div class="ss-palette-head">
          <span class="ss-palette-head-icon">${ICONS.search}</span>
          <input type="text" class="ss-palette-input" autocomplete="off" spellcheck="false" placeholder="${escapeHtml(tr("palette_placeholder", "Type to search tracks, artists, albums, mixes, or commands..."))}" />
          <button type="button" class="ss-palette-clear" data-palette-clear hidden title="${escapeHtml(tr("studio_deselect", "Clear"))}">${ICONS.x}</button>
          <kbd class="ss-kbd">ESC</kbd>
        </div>
        <div class="ss-palette-body" role="listbox"></div>
        <div class="ss-palette-foot">
          <div class="ss-palette-hints">
            <span class="ss-palette-hint"><kbd class="ss-kbd">↑↓</kbd> ${escapeHtml(tr("shortcuts_group_navigation", "Navigate"))}</span>
            <span class="ss-palette-hint"><kbd class="ss-kbd">↵</kbd> ${escapeHtml(tr("palette_hint_enter", "Play / Open"))}</span>
            <span class="ss-palette-hint"><kbd class="ss-kbd">⇧↵</kbd> ${escapeHtml(tr("palette_hint_shift_enter", "Play Next"))}</span>
            <span class="ss-palette-hint"><kbd class="ss-kbd">Esc</kbd> ${escapeHtml(tr("palette_hint_esc", "Close"))}</span>
          </div>
          <span>SoundScope</span>
        </div>
      </div>
    `;
    paletteRootEl.hidden = false;
    renderResults();

    const input = paletteRootEl.querySelector(".ss-palette-input");
    const clearBtn = paletteRootEl.querySelector("[data-palette-clear]");
    if (input) {
      requestAnimationFrame(() => input.focus());
      input.addEventListener("input", () => {
        query = input.value;
        selectedIdx = 0;
        serverResults = null;
        if (clearBtn) clearBtn.hidden = query.length === 0;
        renderResults();
        if (query.trim().length >= 2) fetchServerSearch(query);
      });
      input.addEventListener("keydown", (e) => {
        if (e.key === "ArrowDown") {
          e.preventDefault();
          if (flatItems.length > 0) {
            selectedIdx = (selectedIdx + 1) % flatItems.length;
            updateSelectedHighlight();
          }
        } else if (e.key === "ArrowUp") {
          e.preventDefault();
          if (flatItems.length > 0) {
            selectedIdx = (selectedIdx - 1 + flatItems.length) % flatItems.length;
            updateSelectedHighlight();
          }
        } else if (e.key === "Enter") {
          e.preventDefault();
          executeItem(selectedIdx, e.shiftKey);
        } else if (e.key === "Escape") {
          e.preventDefault();
          setPaletteOpen(false);
        }
      });
    }
  }

  function close() {
    if (!isOpen) return;
    isOpen = false;
    paletteRootEl.hidden = true;
    paletteRootEl.innerHTML = "";
    flatItems = [];
  }

  paletteRootEl.addEventListener("click", (e) => {
    if (e.target === paletteRootEl) {
      setPaletteOpen(false);
      return;
    }
    if (e.target.closest("[data-palette-clear]")) {
      const input = paletteRootEl.querySelector(".ss-palette-input");
      if (input) {
        input.value = "";
        input.dispatchEvent(new Event("input"));
        input.focus();
      }
      return;
    }
    const nextBtn = e.target.closest("[data-palette-next]");
    if (nextBtn) {
      e.stopPropagation();
      executeItem(Number(nextBtn.dataset.paletteNext), true);
      return;
    }
    const row = e.target.closest("[data-palette-idx]");
    if (row) {
      executeItem(Number(row.dataset.paletteIdx), e.shiftKey);
    }
  });

  paletteRootEl.addEventListener("mousemove", (e) => {
    const row = e.target.closest("[data-palette-idx]");
    if (!row) return;
    const idx = Number(row.dataset.paletteIdx);
    if (idx !== selectedIdx) {
      selectedIdx = idx;
      updateSelectedHighlight();
    }
  });

  store.subscribe((state) => {
    const wantOpen = Boolean(state.ui?.paletteOpen);
    if (wantOpen && !isOpen) open();
    else if (!wantOpen && isOpen) close();
  });
}

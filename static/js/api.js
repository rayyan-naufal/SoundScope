// SoundScope v3 — Unified HTTP API Client

function fastHash(str) {
  let h = 2166136261;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return (h >>> 0).toString(36);
}

export function coverUrl(trackOrId, version = null) {
  if (trackOrId === null || trackOrId === undefined) return "";
  let id = trackOrId;
  let v = version;

  if (typeof trackOrId === "object") {
    if (trackOrId.has_cover === 0 || trackOrId.has_cover === false) {
      return "";
    }
    id = trackOrId.id ?? trackOrId.cover_track_id ?? trackOrId.preview_track_id;
    v = version || trackOrId.cover_v || (trackOrId.file_path ? fastHash(trackOrId.file_path + (trackOrId.updated_at || "")) : null);
  }

  if (id === null || id === undefined || id === "") return "";
  return v ? `/api/cover/${encodeURIComponent(id)}?v=${encodeURIComponent(v)}` : `/api/cover/${encodeURIComponent(id)}`;
}

export function streamUrl(trackId) {
  if (trackId === null || trackId === undefined) return "";
  return `/api/stream/${encodeURIComponent(trackId)}`;
}

async function request(path, options = {}) {
  const { method = "GET", body, signal, headers = {} } = options;
  const fetchOpts = { method, signal, headers: { ...headers } };

  if (body !== undefined) {
    if (typeof body === "string" || body instanceof FormData) {
      fetchOpts.body = body;
    } else {
      fetchOpts.headers["Content-Type"] = "application/json";
      fetchOpts.body = JSON.stringify(body);
    }
  }

  const res = await fetch(path, fetchOpts);
  const contentType = res.headers.get("content-type") || "";
  let data = null;

  if (res.status !== 204) {
    if (contentType.includes("application/json")) {
      data = await res.json().catch(() => null);
    } else {
      const text = await res.text().catch(() => "");
      try {
        data = text ? JSON.parse(text) : null;
      } catch (_) {
        data = { message: text };
      }
    }
  }

  if (!res.ok) {
    const msg = (data && (data.detail || data.error || data.message)) || `HTTP ${res.status} ${res.statusText}`;
    const err = new Error(msg);
    err.status = res.status;
    err.data = data;
    const headerRetry = parseInt(res.headers.get("Retry-After") || "", 10);
    err.retryAfter = (data && data.retry_after) || (Number.isFinite(headerRetry) ? headerRetry : null);
    err.isDailyLimit = Boolean(
      (data && data.is_daily_limit) ||
      String(msg).toLowerCase().includes("daily") ||
      String(msg).toLowerCase().includes("generaterequestsperday")
    );
    throw err;
  }

  return data;
}

function buildQuery(params = {}) {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v === undefined || v === null || v === "" || v === "All") continue;
    qs.set(k, String(v));
  }
  const str = qs.toString();
  return str ? `?${str}` : "";
}

export const api = {
  // --- Config & System ---
  getSettings() {
    return request("/api/settings");
  },
  updateSettings(payload) {
    return request("/api/settings", { method: "POST", body: payload });
  },
  getStats(params = {}) {
    return request(`/api/stats${buildQuery(params)}`);
  },
  getTaxonomies(params = {}) {
    return request(`/api/taxonomies${buildQuery(params)}`);
  },
  browseFolder() {
    return request("/api/browse-folder", { method: "POST" });
  },
  scan(dirOrOpts, clearPrevious = false) {
    const body = typeof dirOrOpts === "object" && dirOrOpts !== null
      ? { directory: dirOrOpts.directory, clear_previous: Boolean(dirOrOpts.clear_previous ?? dirOrOpts.clearPrevious) }
      : { directory: dirOrOpts, clear_previous: Boolean(clearPrevious) };
    return request("/api/scan", { method: "POST", body });
  },
  clearLibrary(params = {}) {
    return request(`/api/clear${buildQuery(params)}`, { method: "POST" });
  },
  backfillParents() {
    return request("/api/backfill-parents", { method: "POST" });
  },

  // --- Safe Multi-Root Libraries ---
  getLibraries() {
    return request("/api/libraries");
  },
  activateLibrary(libraryId) {
    return request("/api/libraries/activate", { method: "POST", body: { library_id: libraryId } });
  },
  relocateLibrary(libraryId, newRootPath) {
    return request(`/api/libraries/${encodeURIComponent(libraryId)}/relocate`, {
      method: "POST",
      body: { new_root_path: newRootPath }
    });
  },
  deleteLibrary(libraryId) {
    return request(`/api/libraries/${encodeURIComponent(libraryId)}`, { method: "DELETE" });
  },

  // --- Tracks & Metadata ---
  getTracks(filters = {}, opts = {}) {
    const query = {
      search: filters.search,
      decade: filters.decade,
      parent_genre: filters.parent_genre ?? filters.parentGenre,
      genre: filters.genre,
      sub_genre: filters.sub_genre ?? filters.subGenre,
      style: filters.style,
      mood: filters.mood,
      tempo: filters.tempo,
      is_liked: filters.is_liked !== undefined ? filters.is_liked : (filters.likedOnly ? 1 : undefined),
      status: filters.status,
      sort_by: filters.sort_by ?? filters.sortBy,
      sort_order: (filters.sort_order ?? filters.sortOrder) ? String(filters.sort_order ?? filters.sortOrder).toUpperCase() : undefined,
      library: filters.library,
      library_id: filters.library_id ?? filters.libraryId
    };
    return request(`/api/tracks${buildQuery(query)}`, opts);
  },
  getTrack(trackId) {
    return request(`/api/track/${encodeURIComponent(trackId)}`);
  },
  updateTrack(trackId, payload) {
    return request(`/api/track/${encodeURIComponent(trackId)}`, { method: "PUT", body: payload });
  },
  batchUpdateTracks(trackIds, updates) {
    return request("/api/tracks/batch-update", {
      method: "POST",
      body: { track_ids: trackIds, updates }
    });
  },
  toggleLike(trackId, isLiked) {
    const body = isLiked === undefined ? {} : { is_liked: isLiked ? 1 : 0 };
    return request(`/api/track/${encodeURIComponent(trackId)}/like`, { method: "POST", body });
  },
  batchLike(trackIds, isLiked) {
    return request("/api/tracks/batch-like", {
      method: "POST",
      body: { track_ids: trackIds, is_liked: isLiked ? 1 : 0 }
    });
  },

  // --- AI Tagger & ID3 ---
  analyzeTrack(trackId, opts = {}) {
    return request(`/api/analyze/${encodeURIComponent(trackId)}`, { method: "POST", signal: opts.signal });
  },
  analyzeAudio(trackId, opts = {}) {
    return request(`/api/analyze-audio/${encodeURIComponent(trackId)}`, { method: "POST", signal: opts.signal });
  },
  batchAnalyze(trackIds, opts = {}) {
    return request("/api/batch-analyze", { method: "POST", body: { track_ids: trackIds }, signal: opts.signal });
  },
  applyTags(trackId, writeToFile = true) {
    return request(`/api/apply-tags/${encodeURIComponent(trackId)}`, {
      method: "POST",
      body: { write_to_file: writeToFile }
    });
  },
  batchApplyTags(trackIds, writeToFile = true) {
    return request("/api/batch-apply-tags", {
      method: "POST",
      body: { track_ids: trackIds, write_to_file: writeToFile }
    });
  },

  // --- Discovery, Home, Albums, Artists, Folders, Search ---
  getHome() {
    return request("/api/home");
  },
  getSmartMixes() {
    return request("/api/smart-mixes");
  },
  getSmartMix(mixId) {
    return request(`/api/smart-mixes/${encodeURIComponent(mixId)}`);
  },
  getRadio(trackId, { limit = 30, excludeIds = [], mode, era } = {}) {
    const query = { limit };
    if (Array.isArray(excludeIds) && excludeIds.length > 0) {
      query.exclude_ids = excludeIds.join(",");
    }
    if (mode) query.mode = mode;
    if (era) query.era = era;
    return request(`/api/radio/${encodeURIComponent(trackId)}${buildQuery(query)}`);
  },
  getAlbums() {
    return request("/api/albums");
  },
  getAlbum(name, artist = "") {
    return request(`/api/album${buildQuery({ name, artist })}`);
  },
  getArtists() {
    return request("/api/artists");
  },
  getArtist(name) {
    return request(`/api/artist${buildQuery({ name })}`);
  },
  getFolders() {
    return request("/api/folders");
  },
  search(q, limit = 8, opts = {}) {
    return request(`/api/search${buildQuery({ q, limit })}`, { signal: opts.signal });
  },

  // --- Lyrics, History, Listening Stats & Player Session ---
  getLyrics(trackId) {
    return request(`/api/track/${encodeURIComponent(trackId)}/lyrics`);
  },
  saveLyrics(trackId, payload) {
    return request(`/api/track/${encodeURIComponent(trackId)}/lyrics`, { method: "PUT", body: payload });
  },
  searchLyrics(trackId, { provider = "lrclib", q = "" } = {}) {
    const query = { provider };
    if (q && q.trim()) query.q = q.trim();
    return request(`/api/track/${encodeURIComponent(trackId)}/lyrics/search${buildQuery(query)}`);
  },
  fetchOnlineLyrics(trackId, { provider = "lrclib", candidateId = "", offsetMs = 0 } = {}) {
    const query = { provider };
    if (candidateId) query.candidate_id = candidateId;
    if (offsetMs) query.offset_ms = offsetMs;
    return request(`/api/track/${encodeURIComponent(trackId)}/lyrics/fetch${buildQuery(query)}`);
  },
  recordPlay(trackId, payload = {}) {
    return request(`/api/track/${encodeURIComponent(trackId)}/play`, { method: "POST", body: payload });
  },
  getRecentHistory(limit = 30) {
    return request(`/api/history/recent${buildQuery({ limit })}`);
  },
  getListeningStats(range = "30d") {
    return request(`/api/stats/listening${buildQuery({ range })}`);
  },
  getPlayerState() {
    return request("/api/player/state");
  },
  savePlayerState(payload) {
    return request("/api/player/state", { method: "PUT", body: payload });
  },

  // --- Playlists ---
  getPlaylists() {
    return request("/api/playlists");
  },
  createPlaylist(name, description = "") {
    return request("/api/playlists", { method: "POST", body: { name, description } });
  },
  getPlaylist(playlistId) {
    return request(`/api/playlists/${encodeURIComponent(playlistId)}`);
  },
  updatePlaylist(playlistId, payload) {
    return request(`/api/playlists/${encodeURIComponent(playlistId)}`, { method: "PUT", body: payload });
  },
  deletePlaylist(playlistId) {
    return request(`/api/playlists/${encodeURIComponent(playlistId)}`, { method: "DELETE" });
  },
  addPlaylistTracks(playlistId, trackIds) {
    return request(`/api/playlists/${encodeURIComponent(playlistId)}/tracks`, {
      method: "POST",
      body: { track_ids: trackIds }
    });
  },
  removePlaylistTrack(playlistId, trackId) {
    return request(`/api/playlists/${encodeURIComponent(playlistId)}/tracks/${encodeURIComponent(trackId)}`, {
      method: "DELETE"
    });
  },
  reorderPlaylist(playlistId, trackIds) {
    return request(`/api/playlists/${encodeURIComponent(playlistId)}/reorder`, {
      method: "PUT",
      body: { track_ids: trackIds }
    });
  },
  exportPlaylistM3uUrl(playlistId) {
    return `/api/playlists/${encodeURIComponent(playlistId)}/export-m3u`;
  },

  // --- Android Companion & Sync ---
  exportMetadataUrl() {
    return "/api/export-metadata?download=true";
  },
  exportLikesUrl() {
    return "/api/export-likes?download=true";
  },
  importLikes(data) {
    return request("/api/import-likes", { method: "POST", body: data });
  }
};

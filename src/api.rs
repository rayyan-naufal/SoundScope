use crate::ai_analyzer::{analyze_track_audio, analyze_track_metadata, AiError};
use crate::audio_streamer::stream_audio;
use crate::config::{
    get_base_dir, get_data_dir, get_masked_settings, load_settings, save_settings,
};
use crate::database::*;
use crate::folder_picker::browse_folder;
use crate::lyrics_providers::{
    fetch_online_lyrics, normalize_provider_name, search_lyrics_candidates,
};
use crate::models::*;
use crate::tag_reader::{extract_cover_bytes, scan_directory};
use crate::tag_writer::write_tags_to_file;
use crate::taxonomy::{normalize_era_mode, normalize_radio_mode, resolve_full_taxonomy};
use axum::body::Body;
use axum::extract::{Path as AxPath, Query, State};
use axum::http::header::{
    ACCEPT_RANGES, CACHE_CONTROL, CONTENT_DISPOSITION, CONTENT_LENGTH, CONTENT_RANGE, CONTENT_TYPE,
    ETAG, IF_NONE_MATCH, IF_RANGE, LAST_MODIFIED, RANGE, RETRY_AFTER,
};
use axum::http::{HeaderMap, Method, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::routing::{delete, get, post, put};
use axum::Json;
use axum::Router;
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet, VecDeque};
use std::fs;
use std::path::Path;
use std::sync::{Arc, Mutex};
use tower_http::cors::{Any, CorsLayer};
use tower_http::services::{ServeDir, ServeFile};

#[derive(Clone)]
pub struct AppState {
    pub pool: DbPool,
    pub cover_cache: Arc<Mutex<CoverCache>>,
    pub auto_sync_metadata: bool,
}

#[derive(Clone)]
pub struct CachedCover {
    pub data: Vec<u8>,
    pub mime: String,
    pub etag: String,
}

pub struct CoverCache {
    cache: HashMap<i64, CachedCover>,
    order: VecDeque<i64>,
    max_entries: usize,
    total_bytes: usize,
    max_bytes: usize,
}

fn fnv1a_etag(bytes: &[u8]) -> String {
    let mut hash: u64 = 0xcbf29ce484222325;
    for &b in bytes {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    format!("\"{:016x}\"", hash)
}

impl CoverCache {
    pub fn new(max_entries: usize) -> Self {
        let max_bytes = (max_entries.saturating_mul(160 * 1024))
            .clamp(16 * 1024 * 1024, 96 * 1024 * 1024);
        Self {
            cache: HashMap::new(),
            order: VecDeque::new(),
            max_entries: max_entries.max(32),
            total_bytes: 0,
            max_bytes,
        }
    }

    pub fn get(&mut self, track_id: i64) -> Option<CachedCover> {
        let entry = self.cache.get(&track_id)?.clone();
        // Move to back (MRU)
        if let Some(pos) = self.order.iter().position(|&id| id == track_id) {
            self.order.remove(pos);
            self.order.push_back(track_id);
        }
        Some(entry)
    }

    pub fn insert(&mut self, track_id: i64, data: Vec<u8>, mime: String) -> CachedCover {
        let etag = fnv1a_etag(&data);
        let entry_size = data.len();
        let cached = CachedCover { data, mime, etag };

        if let Some(old) = self.cache.remove(&track_id) {
            self.total_bytes = self.total_bytes.saturating_sub(old.data.len());
            if let Some(pos) = self.order.iter().position(|&id| id == track_id) {
                self.order.remove(pos);
            }
        }

        // Skip caching single pathological images larger than 25% of budget
        if entry_size > self.max_bytes / 4 {
            return cached;
        }

        while (self.cache.len() >= self.max_entries
            || self.total_bytes.saturating_add(entry_size) > self.max_bytes)
            && !self.order.is_empty()
        {
            if let Some(evict_id) = self.order.pop_front() {
                if let Some(evicted) = self.cache.remove(&evict_id) {
                    self.total_bytes = self.total_bytes.saturating_sub(evicted.data.len());
                }
            }
        }

        self.total_bytes = self.total_bytes.saturating_add(entry_size);
        self.order.push_back(track_id);
        self.cache.insert(track_id, cached.clone());
        cached
    }

    pub fn remove(&mut self, track_id: i64) {
        if let Some(old) = self.cache.remove(&track_id) {
            self.total_bytes = self.total_bytes.saturating_sub(old.data.len());
        }
        if let Some(pos) = self.order.iter().position(|&id| id == track_id) {
            self.order.remove(pos);
        }
    }

    pub fn clear(&mut self) {
        self.cache.clear();
        self.order.clear();
        self.total_bytes = 0;
    }
}

pub fn auto_sync_metadata_json(state: &AppState) {
    if !state.auto_sync_metadata {
        return;
    }
    let pool = state.pool.clone();
    tokio::task::spawn_blocking(move || {
        let active_root = resolve_library_scope(&pool, None, None).ok().flatten();
        let settings = load_settings();
        let folder = active_root.or_else(|| {
            if !settings.default_music_dir.is_empty() {
                Some(settings.default_music_dir.clone())
            } else {
                None
            }
        });

        if let Ok(metadata) = export_all_metadata(&pool, folder.as_deref()) {
            if let Ok(json_str) = serde_json::to_string_pretty(&metadata) {
                let data_json = get_data_dir().join("soundscope_metadata.json");
                let _ = fs::write(&data_json, &json_str);

                if let Some(ref f) = folder {
                    let f_path = Path::new(f);
                    if f_path.exists() && f_path.is_dir() {
                        let folder_json = f_path.join("soundscope_metadata.json");
                        let _ = fs::write(&folder_json, &json_str);
                    }
                }
            }
        }
    });
}

pub fn create_router(state: AppState) -> Router {
    let cors = CorsLayer::new()
        .allow_origin(Any)
        .allow_methods(Any)
        .allow_headers(Any)
        .expose_headers([
            ACCEPT_RANGES,
            CONTENT_RANGE,
            CONTENT_LENGTH,
            ETAG,
            LAST_MODIFIED,
            RETRY_AFTER,
        ]);

    let static_dir = get_base_dir().join("static");
    let index_file = static_dir.join("index.html");
    let serve_static = Router::new()
        .fallback_service(ServeDir::new(&static_dir).fallback(ServeFile::new(&index_file)))
        .layer(axum::middleware::map_response(|mut res: Response| async move {
            res.headers_mut().insert(
                CACHE_CONTROL,
                axum::http::HeaderValue::from_static("no-cache"),
            );
            res
        }));

    Router::new()
        // Settings & system
        .route(
            "/api/settings",
            get(get_settings_handler).post(update_settings_handler),
        )
        .route("/api/stats", get(get_stats_handler))
        .route("/api/stats/listening", get(get_listening_stats_handler))
        .route("/api/taxonomies", get(get_taxonomies_handler))
        .route("/api/clear", post(clear_catalog_handler))
        .route("/api/browse-folder", post(browse_folder_handler))
        .route("/api/scan", post(scan_handler))
        // Multi-root Library Management
        .route("/api/libraries", get(list_libraries_handler))
        .route("/api/libraries/activate", post(activate_library_handler))
        .route(
            "/api/libraries/{library_id}/relocate",
            post(relocate_library_handler),
        )
        .route("/api/libraries/{library_id}", delete(delete_library_handler))
        // Listening Mode Discovery & Views
        .route("/api/home", get(get_home_handler))
        .route("/api/albums", get(get_albums_handler))
        .route("/api/album", get(get_album_detail_handler))
        .route("/api/artists", get(get_artists_handler))
        .route("/api/artist", get(get_artist_detail_handler))
        .route("/api/folders", get(get_folders_handler))
        .route("/api/search", get(search_handler))
        .route("/api/history/recent", get(get_recent_history_handler))
        .route(
            "/api/player/state",
            get(get_player_state_handler).put(put_player_state_handler),
        )
        // Tracks & Discovery
        .route("/api/tracks", get(list_tracks_handler))
        .route("/api/tracks/batch-like", post(batch_like_handler))
        .route("/api/tracks/batch-update", post(batch_update_tracks_handler))
        .route("/api/smart-mixes", get(smart_mixes_handler))
        .route("/api/smart-mixes/{*mix_id}", get(smart_mix_detail_handler))
        .route("/api/radio/{track_id}", get(song_radio_handler))
        .route(
            "/api/track/{track_id}",
            get(get_track_handler).put(update_track_handler),
        )
        .route("/api/track/{track_id}/like", post(toggle_like_handler))
        .route(
            "/api/track/{track_id}/lyrics",
            get(get_track_lyrics_handler).put(put_track_lyrics_handler),
        )
        .route(
            "/api/track/{track_id}/lyrics/search",
            get(search_track_lyrics_handler),
        )
        .route(
            "/api/track/{track_id}/lyrics/fetch",
            get(fetch_track_lyrics_handler),
        )
        .route("/api/track/{track_id}/play", post(record_play_handler))
        .route("/api/tracks/{track_id}/play", post(record_play_handler))
        // Taxonomy & Metadata Sync
        .route("/api/backfill-parents", post(backfill_parents_handler))
        .route("/api/export-metadata", get(export_metadata_handler))
        .route("/api/export-likes", get(export_likes_handler))
        .route("/api/import-likes", post(import_likes_handler))
        // AI Tagger
        .route("/api/analyze/{track_id}", post(analyze_track_handler))
        .route("/api/analyze-audio/{track_id}", post(analyze_audio_handler))
        .route("/api/batch-analyze", post(batch_analyze_handler))
        .route("/api/apply-tags/{track_id}", post(apply_tags_handler))
        .route("/api/batch-apply-tags", post(batch_apply_tags_handler))
        // Media
        .route("/api/cover/{track_id}", get(get_cover_handler))
        .route("/api/stream/{track_id}", get(stream_track_handler))
        // Playlists
        .route(
            "/api/playlists",
            get(list_playlists_handler).post(create_playlist_handler),
        )
        .route(
            "/api/playlists/{playlist_id}",
            get(get_playlist_handler)
                .put(update_playlist_handler)
                .delete(delete_playlist_handler),
        )
        .route(
            "/api/playlists/{playlist_id}/tracks",
            post(add_tracks_to_playlist_handler),
        )
        .route(
            "/api/playlists/{playlist_id}/reorder",
            put(reorder_playlist_handler),
        )
        .route(
            "/api/playlists/{playlist_id}/tracks/{track_id}",
            delete(remove_track_from_playlist_handler),
        )
        .route(
            "/api/playlists/{playlist_id}/export-m3u",
            get(export_playlist_m3u_handler),
        )
        // Static file serving fallback
        .fallback_service(serve_static)
        .layer(cors)
        .with_state(state)
}

fn scope_from_query(pool: &DbPool, q: &LibraryScopeQuery) -> Result<Option<String>, rusqlite::Error> {
    resolve_library_scope(pool, q.library.as_deref(), q.library_id)
}

// --- Settings & System Handlers ---

async fn get_settings_handler() -> Json<Value> {
    let settings = load_settings();
    Json(get_masked_settings(&settings))
}

async fn update_settings_handler(Json(update): Json<Value>) -> Response {
    match save_settings(&update) {
        Ok(saved) => (
            StatusCode::OK,
            Json(json!({ "status": "ok", "settings": get_masked_settings(&saved) })),
        )
            .into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e })),
        )
            .into_response(),
    }
}

async fn get_stats_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_stats_scoped(&state.pool, scope.as_deref()) {
        Ok(stats) => Json(stats).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_taxonomies_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_taxonomies_scoped(&state.pool, scope.as_deref()) {
        Ok(tax) => Json(tax).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn clear_catalog_handler(
    State(state): State<AppState>,
    Query(q_params): Query<HashMap<String, String>>,
    body: axum::body::Bytes,
) -> Response {
    let clear_all_libraries = q_params
        .get("clear_all_libraries")
        .map(|s| s == "true")
        .unwrap_or(false)
        || (!body.is_empty()
            && serde_json::from_slice::<Value>(&body)
                .ok()
                .and_then(|v| v.get("clear_all_libraries").and_then(|b| b.as_bool()))
                .unwrap_or(false));

    let scope = if clear_all_libraries {
        None
    } else {
        let lib_param = q_params.get("library").map(|s| s.as_str());
        let lib_id_param = q_params
            .get("library_id")
            .and_then(|s| s.parse::<i64>().ok());
        resolve_library_scope(&state.pool, lib_param, lib_id_param)
            .ok()
            .flatten()
    };

    if let Err(e) = clear_tracks_scoped(&state.pool, scope.as_deref()) {
        return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response();
    }
    state
        .cover_cache
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clear();

    let stats = get_stats_scoped(&state.pool, scope.as_deref()).unwrap_or(StatsResponse {
        total: 0,
        unprocessed: 0,
        analyzed: 0,
        saved: 0,
    });
    let taxonomies = get_taxonomies_scoped(&state.pool, scope.as_deref()).ok();

    Json(json!({
        "status": "success",
        "message": if scope.is_some() { "Active library cleared" } else { "Library cleared" },
        "stats": stats,
        "taxonomies": taxonomies
    }))
    .into_response()
}

async fn browse_folder_handler() -> Json<Value> {
    let settings = load_settings();
    let initial_dir = if !settings.default_music_dir.is_empty() {
        Some(settings.default_music_dir)
    } else {
        None
    };

    let selected = tokio::task::spawn_blocking(move || browse_folder(initial_dir.as_deref()))
        .await
        .ok()
        .flatten();

    match selected {
        Some(folder) => Json(json!({ "status": "ok", "directory": folder })),
        None => Json(json!({ "status": "cancelled", "directory": null })),
    }
}

async fn scan_handler(
    State(state): State<AppState>,
    Json(req): Json<ScanRequest>,
) -> Response {
    let folder_path = req.directory.trim().to_string();
    let p = Path::new(&folder_path);
    if folder_path.is_empty() || !p.exists() || !p.is_dir() {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "detail": format!("Directory does not exist: {}", folder_path) })),
        )
            .into_response();
    }

    let canon_root = fs::canonicalize(p)
        .unwrap_or_else(|_| p.to_path_buf())
        .to_string_lossy()
        .to_string()
        .replace("\\\\?\\", "");
    let norm_root = normalize_root_path(&canon_root);

    // SAFE SCOPED CLEAR: clear_previous only clears tracks belonging to THIS scanned folder!
    if req.clear_previous == Some(true) {
        let _ = clear_tracks_scoped(&state.pool, Some(&norm_root));
        state
            .cover_cache
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .clear();
    }

    let scan_path = norm_root.clone();
    let pool = state.pool.clone();
    let scan_res = tokio::task::spawn_blocking(move || {
        let tracks = scan_directory(&scan_path);
        let count = upsert_scanned_tracks_batch(&pool, &tracks, &scan_path)?;
        let _ = backfill_missing_parent_genres_scoped(&pool, Some(&scan_path));
        let _ = enrich_library_metadata(&pool, Some(&scan_path));
        Ok::<usize, rusqlite::Error>(count)
    })
    .await;

    let count = match scan_res {
        Ok(Ok(c)) => c,
        Ok(Err(e)) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let _ = save_settings(&json!({ "default_music_dir": norm_root }));

    let stats = get_stats_scoped(&state.pool, Some(&norm_root)).ok();
    let taxonomies = get_taxonomies_scoped(&state.pool, Some(&norm_root)).ok();
    let libraries = get_libraries(&state.pool).ok();

    Json(json!({
        "status": "success",
        "scanned_count": count,
        "stats": stats,
        "taxonomies": taxonomies,
        "libraries": libraries
    }))
    .into_response()
}

// --- Multi-Root Library Management Handlers ---

async fn list_libraries_handler(State(state): State<AppState>) -> Response {
    match get_libraries(&state.pool) {
        Ok(resp) => Json(resp).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn activate_library_handler(
    State(state): State<AppState>,
    Json(req): Json<ActivateLibraryRequest>,
) -> Response {
    let target: Option<i64> = if req.library_id.is_null() {
        None
    } else if let Some(s) = req.library_id.as_str() {
        if s.eq_ignore_ascii_case("all") {
            None
        } else if let Ok(id) = s.parse::<i64>() {
            Some(id)
        } else {
            return (
                StatusCode::BAD_REQUEST,
                Json(json!({ "detail": "Invalid library_id" })),
            )
                .into_response();
        }
    } else if let Some(id) = req.library_id.as_i64() {
        Some(id)
    } else {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "detail": "Invalid library_id" })),
        )
            .into_response();
    };

    match activate_library(&state.pool, target) {
        Ok(Some(active_id)) => {
            let scope = resolve_library_scope(&state.pool, None, None).ok().flatten();
            // Trigger fast mood/tempo/tech enrichment for the newly activated library if available
            if let Some(ref root) = scope {
                if Path::new(root).is_dir() {
                    let pool = state.pool.clone();
                    let root_owned = root.clone();
                    let _ = tokio::task::spawn_blocking(move || {
                        let _ = enrich_library_metadata(&pool, Some(&root_owned));
                    })
                    .await;
                }
            }
            let stats = get_stats_scoped(&state.pool, scope.as_deref()).ok();
            let taxonomies = get_taxonomies_scoped(&state.pool, scope.as_deref()).ok();
            Json(json!({
                "status": "ok",
                "active_library_id": active_id,
                "stats": stats,
                "taxonomies": taxonomies
            }))
            .into_response()
        }
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Library not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn relocate_library_handler(
    State(state): State<AppState>,
    AxPath(library_id): AxPath<i64>,
    Json(req): Json<RelocateLibraryRequest>,
) -> Response {
    let trimmed = req.new_root_path.trim();
    if trimmed.is_empty() {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "detail": "new_root_path cannot be empty" })),
        )
            .into_response();
    }
    match relocate_library(&state.pool, library_id, trimmed) {
        Ok(Some((updated_tracks, library))) => {
            state
                .cover_cache
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .clear();
            Json(json!({
                "status": "ok",
                "updated_tracks": updated_tracks,
                "library": library
            }))
            .into_response()
        }
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Library not found" })),
        )
            .into_response(),
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "detail": e.to_string() })),
        )
            .into_response(),
    }
}

async fn delete_library_handler(
    State(state): State<AppState>,
    AxPath(library_id): AxPath<i64>,
) -> Response {
    match delete_library(&state.pool, library_id) {
        Ok(true) => {
            state
                .cover_cache
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .clear();
            Json(json!({ "status": "ok" })).into_response()
        }
        Ok(false) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Library not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

// --- Listening Mode Discovery & Telemetry Handlers ---

async fn get_home_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_home_data(&state.pool, scope.as_deref()) {
        Ok(home) => Json(home).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_albums_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_albums(&state.pool, scope.as_deref()) {
        Ok(albums) => Json(json!({ "albums": albums })).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_album_detail_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let name = params.get("name").map(|s| s.as_str()).unwrap_or("");
    let artist = params.get("artist").map(|s| s.as_str());
    let lib_param = params.get("library").map(|s| s.as_str());
    let lib_id_param = params.get("library_id").and_then(|s| s.parse::<i64>().ok());
    let scope = match resolve_library_scope(&state.pool, lib_param, lib_id_param) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_album_detail(&state.pool, scope.as_deref(), name, artist) {
        Ok(Some(detail)) => Json(detail).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Album not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_artists_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_artists(&state.pool, scope.as_deref()) {
        Ok(artists) => Json(json!({ "artists": artists })).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_artist_detail_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let name = params.get("name").map(|s| s.as_str()).unwrap_or("");
    let lib_param = params.get("library").map(|s| s.as_str());
    let lib_id_param = params.get("library_id").and_then(|s| s.parse::<i64>().ok());
    let scope = match resolve_library_scope(&state.pool, lib_param, lib_id_param) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_artist_detail(&state.pool, scope.as_deref(), name) {
        Ok(Some(detail)) => Json(detail).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Artist not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_folders_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_folders(&state.pool, scope.as_deref()) {
        Ok(resp) => Json(resp).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn search_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let q = params.get("q").map(|s| s.as_str()).unwrap_or("");
    let limit = params
        .get("limit")
        .and_then(|s| s.parse::<usize>().ok())
        .unwrap_or(8);
    let lib_param = params.get("library").map(|s| s.as_str());
    let lib_id_param = params.get("library_id").and_then(|s| s.parse::<i64>().ok());
    let scope = match resolve_library_scope(&state.pool, lib_param, lib_id_param) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    match search_catalog(&state.pool, scope.as_deref(), q, limit) {
        Ok(resp) => Json(resp).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn record_play_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    payload: Option<Json<PlayEventRequest>>,
) -> Response {
    let req = payload.map(|p| p.0).unwrap_or_default();
    match record_track_play(&state.pool, track_id, &req) {
        Ok(Some((play_count, last_played_at))) => Json(json!({
            "status": "ok",
            "track_id": track_id,
            "play_count": play_count,
            "last_played_at": last_played_at
        }))
        .into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Track not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_recent_history_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let limit = params
        .get("limit")
        .and_then(|s| s.parse::<usize>().ok())
        .unwrap_or(30);
    let lib_param = params.get("library").map(|s| s.as_str());
    let lib_id_param = params.get("library_id").and_then(|s| s.parse::<i64>().ok());
    let scope = match resolve_library_scope(&state.pool, lib_param, lib_id_param) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    match get_recent_history(&state.pool, scope.as_deref(), limit) {
        Ok(tracks) => Json(json!({ "tracks": tracks })).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_listening_stats_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let range = params.get("range").map(|s| s.as_str()).unwrap_or("all");
    let lib_param = params.get("library").map(|s| s.as_str());
    let lib_id_param = params.get("library_id").and_then(|s| s.parse::<i64>().ok());
    let scope = match resolve_library_scope(&state.pool, lib_param, lib_id_param) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    match get_listening_stats(&state.pool, scope.as_deref(), range) {
        Ok(stats) => Json(stats).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_player_state_handler(State(state): State<AppState>) -> Response {
    match get_player_state(&state.pool) {
        Ok(ps) => Json(ps).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn put_player_state_handler(
    State(state): State<AppState>,
    Json(ps): Json<PlayerState>,
) -> Response {
    match save_player_state(&state.pool, &ps) {
        Ok(_) => Json(json!({ "status": "ok", "state": ps })).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

// --- Tracks, Lyrics, Smart Mixes & Radio Handlers ---

async fn list_tracks_handler(
    State(state): State<AppState>,
    Query(params): Query<TracksQueryParams>,
) -> Response {
    match query_tracks(&state.pool, &params) {
        Ok(tracks) => Json(tracks).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn smart_mixes_handler(
    State(state): State<AppState>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_smart_mixes_scoped(&state.pool, scope.as_deref()) {
        Ok(mixes) => Json(mixes).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn smart_mix_detail_handler(
    State(state): State<AppState>,
    AxPath(mix_id): AxPath<String>,
    Query(scope_q): Query<LibraryScopeQuery>,
) -> Response {
    let clean_id = mix_id.trim_start_matches('/');
    let scope = match scope_from_query(&state.pool, &scope_q) {
        Ok(s) => s,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };
    match get_smart_mix_detail(&state.pool, clean_id, scope.as_deref()) {
        Ok(Some(detail)) => Json(detail).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Smart mix not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn song_radio_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let limit = params
        .get("limit")
        .and_then(|s| s.parse::<usize>().ok())
        .unwrap_or(30)
        .clamp(1, 100);

    let exclude_ids: HashSet<i64> = params
        .get("exclude_ids")
        .map(|raw| {
            raw.split(',')
                .filter_map(|s| s.trim().parse::<i64>().ok())
                .collect()
        })
        .unwrap_or_default();

    let lib_param = params.get("library").map(|s| s.as_str());
    let lib_id_param = params.get("library_id").and_then(|s| s.parse::<i64>().ok());
    let scope = resolve_library_scope(&state.pool, lib_param, lib_id_param)
        .ok()
        .flatten();

    let mode = normalize_radio_mode(params.get("mode").map(|s| s.as_str())).to_string();
    let era = normalize_era_mode(params.get("era").map(|s| s.as_str())).to_string();

    let opts = SongRadioOptions {
        limit,
        exclude_ids,
        scope_root: scope,
        mode,
        era,
    };

    match get_song_radio_with_options(&state.pool, track_id, &opts) {
        Ok(Some(radio)) => Json(radio).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Seed track not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_track_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
) -> Response {
    match get_track(&state.pool, track_id) {
        Ok(Some(t)) => Json(t).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Track not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn update_track_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Json(data): Json<TagUpdate>,
) -> Response {
    match get_track(&state.pool, track_id) {
        Ok(Some(_)) => {
            if let Err(e) = update_track_ai_tags(&state.pool, track_id, &data, "analyzed") {
                return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response();
            }
            auto_sync_metadata_json(&state);
            let updated = get_track(&state.pool, track_id).unwrap_or(None);
            Json(json!({ "status": "ok", "track": updated })).into_response()
        }
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Track not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn batch_update_tracks_handler(
    State(state): State<AppState>,
    Json(req): Json<BatchUpdateTracksRequest>,
) -> Response {
    let updated_count = match batch_update_tracks(&state.pool, &req.track_ids, &req.updates) {
        Ok(c) => c,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    if req.write_to_file == Some(true) {
        let settings = load_settings();
        let pool = state.pool.clone();
        let ids = req.track_ids.clone();
        let cover_cache = state.cover_cache.clone();
        let _ = tokio::task::spawn_blocking(move || {
            for tid in ids {
                if let Ok(Some(t)) = get_track(&pool, tid) {
                    if write_tags_to_file(&t.file_path, &t, &settings).is_ok() {
                        cover_cache
                            .lock()
                            .unwrap_or_else(|e| e.into_inner())
                            .remove(tid);
                        let _ = mark_track_saved(&pool, tid);
                    }
                }
            }
        })
        .await;
    }

    auto_sync_metadata_json(&state);
    Json(json!({
        "status": "ok",
        "updated_count": updated_count
    }))
    .into_response()
}

async fn toggle_like_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    payload: Option<Json<LikeRequest>>,
) -> Response {
    match get_track(&state.pool, track_id) {
        Ok(Some(_)) => {
            let desired = payload.and_then(|p| p.0.is_liked);
            match toggle_track_like(&state.pool, track_id, desired) {
                Ok(new_val) => Json(json!({
                    "status": "ok",
                    "track_id": track_id,
                    "is_liked": new_val
                }))
                .into_response(),
                Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
            }
        }
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Track not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn batch_like_handler(
    State(state): State<AppState>,
    Json(req): Json<BatchLikeRequest>,
) -> Response {
    let mut count = 0;
    for tid in req.track_ids {
        if toggle_track_like(&state.pool, tid, Some(req.is_liked)).is_ok() {
            count += 1;
        }
    }
    Json(json!({ "status": "ok", "count": count, "is_liked": req.is_liked })).into_response()
}

async fn get_track_lyrics_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let pool = state.pool.clone();
    match tokio::task::spawn_blocking(move || get_track_lyrics(&pool, &track)).await {
        Ok(Ok(lyrics)) => Json(lyrics).into_response(),
        Ok(Err(e)) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn put_track_lyrics_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Json(req): Json<LyricsUpdateRequest>,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let pool = state.pool.clone();
    match tokio::task::spawn_blocking(move || save_track_lyrics(&pool, &track, &req)).await {
        Ok(Ok(lyrics)) => Json(json!({ "status": "ok", "lyrics": lyrics })).into_response(),
        Ok(Err(e)) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn search_track_lyrics_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let settings = load_settings();
    let provider_param = params
        .get("provider")
        .map(|s| s.as_str())
        .filter(|s| !s.trim().is_empty())
        .unwrap_or(settings.lyrics_provider.as_str());
    let provider = normalize_provider_name(Some(provider_param));
    if provider == "local" {
        return Json(json!({
            "track_id": track_id,
            "query": "",
            "provider": "local",
            "candidates": [],
            "errors": []
        }))
        .into_response();
    }

    let artist = track.artist.as_deref().unwrap_or("");
    let title = track
        .title
        .as_deref()
        .unwrap_or_else(|| track.file_name.as_str());
    let custom_q = params.get("q").map(|s| s.as_str());
    let track_dur = if track.duration > 0.0 {
        Some(track.duration)
    } else {
        None
    };

    let res =
        search_lyrics_candidates(track_id, &provider, artist, title, custom_q, track_dur).await;
    Json(res).into_response()
}

async fn fetch_track_lyrics_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let settings = load_settings();
    let provider_param = params
        .get("provider")
        .map(|s| s.as_str())
        .filter(|s| !s.trim().is_empty())
        .unwrap_or(settings.lyrics_provider.as_str());
    let provider = normalize_provider_name(Some(provider_param));
    if provider == "local" {
        let pool = state.pool.clone();
        return match tokio::task::spawn_blocking(move || get_track_lyrics(&pool, &track)).await {
            Ok(Ok(lyrics)) => Json(lyrics).into_response(),
            Ok(Err(e)) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
            Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        };
    }

    let candidate_id = params.get("candidate_id").map(|s| s.as_str());
    let offset_ms = params
        .get("offset_ms")
        .and_then(|s| s.parse::<i32>().ok())
        .unwrap_or(0)
        .clamp(-30_000, 30_000);
    let artist = track.artist.as_deref().unwrap_or("");
    let title = track
        .title
        .as_deref()
        .unwrap_or_else(|| track.file_name.as_str());
    let track_dur = if track.duration > 0.0 {
        Some(track.duration)
    } else {
        None
    };

    match fetch_online_lyrics(
        track_id,
        &provider,
        candidate_id,
        artist,
        title,
        track_dur,
        offset_ms,
    )
    .await
    {
        Ok(res) => Json(res).into_response(),
        Err(e) => {
            let status = if e.retry_after.is_some() {
                StatusCode::TOO_MANY_REQUESTS
            } else {
                StatusCode::BAD_GATEWAY
            };
            let mut headers = HeaderMap::new();
            if let Some(ra) = e.retry_after {
                if let Ok(v) = ra.to_string().parse() {
                    headers.insert(RETRY_AFTER, v);
                }
            }
            (
                status,
                headers,
                Json(json!({
                    "detail": e.message,
                    "provider": e.provider,
                    "retry_after": e.retry_after
                })),
            )
                .into_response()
        }
    }
}

async fn backfill_parents_handler(State(state): State<AppState>) -> Response {
    let scope = resolve_library_scope(&state.pool, None, None).ok().flatten();
    match backfill_missing_parent_genres_scoped(&state.pool, scope.as_deref()) {
        Ok(count) => {
            let stats = get_stats_scoped(&state.pool, scope.as_deref()).ok();
            let taxonomies = get_taxonomies_scoped(&state.pool, scope.as_deref()).ok();
            Json(json!({
                "status": "success",
                "backfilled_count": count,
                "stats": stats,
                "taxonomies": taxonomies
            }))
            .into_response()
        }
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn export_metadata_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let active_root = resolve_library_scope(&state.pool, None, None).ok().flatten();
    let settings = load_settings();
    let folder = params
        .get("folder")
        .cloned()
        .or(active_root)
        .or_else(|| {
            if !settings.default_music_dir.is_empty() {
                Some(settings.default_music_dir.clone())
            } else {
                None
            }
        });

    let metadata = match export_all_metadata(&state.pool, folder.as_deref()) {
        Ok(m) => m,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    if params
        .get("save_to_disk")
        .map(|s| s == "true")
        .unwrap_or(false)
    {
        if let Some(ref target) = folder {
            let target_path = Path::new(target);
            if target_path.exists() {
                if let Ok(json_str) = serde_json::to_string_pretty(&metadata) {
                    let _ = fs::write(target_path.join("soundscope_metadata.json"), json_str);
                }
            }
        }
    }

    if params
        .get("download")
        .map(|s| s == "true")
        .unwrap_or(false)
    {
        let json_str = serde_json::to_string_pretty(&metadata).unwrap_or_default();
        let mut headers = HeaderMap::new();
        headers.insert(CONTENT_TYPE, "application/json".parse().unwrap());
        headers.insert(
            CONTENT_DISPOSITION,
            "attachment; filename=\"soundscope_metadata.json\""
                .parse()
                .unwrap(),
        );
        return (StatusCode::OK, headers, Body::from(json_str)).into_response();
    }

    Json(metadata).into_response()
}

async fn export_likes_handler(
    State(state): State<AppState>,
    Query(params): Query<HashMap<String, String>>,
) -> Response {
    let active_root = resolve_library_scope(&state.pool, None, None).ok().flatten();
    let settings = load_settings();
    let folder = params
        .get("folder")
        .cloned()
        .or(active_root)
        .or_else(|| {
            if !settings.default_music_dir.is_empty() {
                Some(settings.default_music_dir.clone())
            } else {
                None
            }
        });

    match export_liked_tracks(&state.pool, folder.as_deref()) {
        Ok(likes) => {
            if params
                .get("download")
                .map(|s| s == "true")
                .unwrap_or(false)
            {
                let json_str = serde_json::to_string_pretty(&likes).unwrap_or_default();
                let mut headers = HeaderMap::new();
                headers.insert(CONTENT_TYPE, "application/json".parse().unwrap());
                headers.insert(
                    CONTENT_DISPOSITION,
                    "attachment; filename=\"soundscope_likes.json\""
                        .parse()
                        .unwrap(),
                );
                return (StatusCode::OK, headers, Body::from(json_str)).into_response();
            }
            Json(likes).into_response()
        }
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "detail": e.to_string() })),
        )
            .into_response(),
    }
}

async fn import_likes_handler(
    State(state): State<AppState>,
    Json(payload): Json<Value>,
) -> Response {
    let items = if let Some(arr) = payload.as_array() {
        arr.clone()
    } else if let Some(arr) = payload.get("likes").and_then(|v| v.as_array()) {
        arr.clone()
    } else if let Some(arr) = payload.get("tracks").and_then(|v| v.as_array()) {
        arr.clone()
    } else {
        Vec::new()
    };

    match import_liked_tracks(&state.pool, items) {
        Ok(res) => {
            let scope = resolve_library_scope(&state.pool, None, None).ok().flatten();
            let stats = get_stats_scoped(&state.pool, scope.as_deref()).ok();
            let mut val = res;
            if let Some(obj) = val.as_object_mut() {
                obj.insert("status".to_string(), json!("success"));
                obj.insert("stats".to_string(), json!(stats));
            }
            Json(val).into_response()
        }
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "detail": e.to_string() })),
        )
            .into_response(),
    }
}

// --- AI Tagger Handlers ---

async fn analyze_track_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let settings = load_settings();
    match analyze_track_metadata(&track, &settings).await {
        Ok(ai_res) => {
            let update_data = TagUpdate::from(ai_res.clone());
            let _ = update_track_ai_tags(&state.pool, track_id, &update_data, "analyzed");
            auto_sync_metadata_json(&state);
            let updated = get_track(&state.pool, track_id).unwrap_or(None);

            Json(json!({
                "status": "success",
                "ai_data": ai_res,
                "track": updated
            }))
            .into_response()
        }
        Err(AiError::RateLimit {
            message,
            retry_after,
            is_daily_limit,
        }) => {
            let mut headers = HeaderMap::new();
            headers.insert(RETRY_AFTER, retry_after.to_string().parse().unwrap());
            (
                StatusCode::TOO_MANY_REQUESTS,
                headers,
                Json(json!({
                    "detail": message,
                    "retry_after": retry_after,
                    "is_daily_limit": is_daily_limit
                })),
            )
                .into_response()
        }
        Err(AiError::General(err_msg)) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "detail": err_msg })),
        )
            .into_response(),
    }
}

async fn analyze_audio_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let settings = load_settings();
    match analyze_track_audio(&track, &settings).await {
        Ok(ai_res) => {
            let update_data = TagUpdate::from(ai_res.clone());
            let _ = update_track_ai_tags(&state.pool, track_id, &update_data, "analyzed");
            auto_sync_metadata_json(&state);
            let updated = get_track(&state.pool, track_id).unwrap_or(None);

            Json(json!({
                "status": "success",
                "ai_data": ai_res,
                "track": updated
            }))
            .into_response()
        }
        Err(AiError::RateLimit {
            message,
            retry_after,
            is_daily_limit,
        }) => {
            let mut headers = HeaderMap::new();
            headers.insert(RETRY_AFTER, retry_after.to_string().parse().unwrap());
            (
                StatusCode::TOO_MANY_REQUESTS,
                headers,
                Json(json!({
                    "detail": message,
                    "retry_after": retry_after,
                    "is_daily_limit": is_daily_limit
                })),
            )
                .into_response()
        }
        Err(AiError::General(err_msg)) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "detail": err_msg })),
        )
            .into_response(),
    }
}

async fn batch_analyze_handler(
    State(state): State<AppState>,
    Json(req): Json<BatchActionRequest>,
) -> Response {
    let settings = load_settings();
    let mut results = Vec::new();
    let mut errors = Vec::new();

    for tid in req.track_ids {
        let t = match get_track(&state.pool, tid) {
            Ok(Some(track)) => track,
            _ => continue,
        };

        match analyze_track_metadata(&t, &settings).await {
            Ok(ai_res) => {
                let update_data = TagUpdate::from(ai_res);
                let _ = update_track_ai_tags(&state.pool, tid, &update_data, "analyzed");
                results.push(json!({
                    "id": tid,
                    "title": t.title.unwrap_or(t.file_name),
                    "success": true
                }));
            }
            Err(e) => {
                errors.push(json!({
                    "id": tid,
                    "title": t.title.unwrap_or(t.file_name),
                    "error": e.to_string()
                }));
            }
        }
    }

    auto_sync_metadata_json(&state);
    let scope = resolve_library_scope(&state.pool, None, None).ok().flatten();
    let taxonomies = get_taxonomies_scoped(&state.pool, scope.as_deref()).ok();

    Json(json!({
        "status": "completed",
        "processed": results.len(),
        "failed": errors.len(),
        "results": results,
        "errors": errors,
        "taxonomies": taxonomies
    }))
    .into_response()
}

async fn apply_tags_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Query(params): Query<HashMap<String, String>>,
    body: axum::body::Bytes,
) -> Response {
    let mut write_to_file = params
        .get("write_to_file")
        .map(|s| s == "true")
        .unwrap_or(false);
    if !write_to_file && !body.is_empty() {
        if let Ok(val) = serde_json::from_slice::<Value>(&body) {
            if let Some(b) = val.get("write_to_file").and_then(|v| v.as_bool()) {
                write_to_file = b;
            }
        }
    }

    let t = match get_track(&state.pool, track_id) {
        Ok(Some(track)) => track,
        Ok(None) => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Track not found" })),
            )
                .into_response()
        }
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    let settings = load_settings();
    if write_to_file {
        let t_clone = t.clone();
        let write_res = tokio::task::spawn_blocking(move || {
            write_tags_to_file(&t_clone.file_path, &t_clone, &settings)
        })
        .await;
        match write_res {
            Ok(Ok(_)) => {
                state
                    .cover_cache
                    .lock()
                    .unwrap_or_else(|e| e.into_inner())
                    .remove(track_id);
            }
            Ok(Err(e)) => {
                return (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "detail": format!("Failed saving metadata: {}", e) })),
                )
                    .into_response()
            }
            Err(e) => {
                return (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "detail": format!("Failed saving metadata: {}", e) })),
                )
                    .into_response()
            }
        }
    }

    let _ = mark_track_saved(&state.pool, track_id);
    auto_sync_metadata_json(&state);

    let updated = get_track(&state.pool, track_id).unwrap_or(None);
    Json(json!({
        "status": "success",
        "message": format!("Metadata saved to catalog ({})", t.file_name),
        "track": updated
    }))
    .into_response()
}

async fn batch_apply_tags_handler(
    State(state): State<AppState>,
    Json(req): Json<BatchActionRequest>,
) -> Response {
    let settings = load_settings();
    let write_to_file = req.write_to_file.unwrap_or(false);
    let pool = state.pool.clone();
    let cover_cache = state.cover_cache.clone();
    let ids = req.track_ids;

    let batch_res = tokio::task::spawn_blocking(move || {
        let mut success_count = 0usize;
        let mut errors = Vec::new();

        for tid in ids {
            let mut t = match get_track(&pool, tid) {
                Ok(Some(track)) => track,
                _ => continue,
            };

            let resolved = resolve_full_taxonomy(
                t.parent_genre.as_deref(),
                t.genre.as_deref(),
                t.sub_genre.as_deref(),
                Some(&t.styles),
                Some(&t.mood),
            );

            if resolved.parent_genre.is_some() && resolved.parent_genre != t.parent_genre {
                let update_data = TagUpdate {
                    parent_genre: resolved.parent_genre.clone(),
                    genre: resolved.genre.clone(),
                    sub_genre: resolved.sub_genre.clone(),
                    styles: Some(resolved.styles.clone()),
                    mood: Some(resolved.mood.clone()),
                    ..Default::default()
                };
                let _ = update_track_ai_tags(&pool, tid, &update_data, "saved");
                if let Ok(Some(refreshed)) = get_track(&pool, tid) {
                    t = refreshed;
                }
            }

            if write_to_file {
                match write_tags_to_file(&t.file_path, &t, &settings) {
                    Ok(_) => {
                        cover_cache
                            .lock()
                            .unwrap_or_else(|e| e.into_inner())
                            .remove(tid);
                    }
                    Err(e) => {
                        errors.push(json!({
                            "id": tid,
                            "title": t.title.unwrap_or(t.file_name),
                            "error": e
                        }));
                        continue;
                    }
                }
            }

            let _ = mark_track_saved(&pool, tid);
            success_count += 1;
        }
        (success_count, errors)
    })
    .await;

    let (success_count, errors) = match batch_res {
        Ok(res) => res,
        Err(e) => return (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    };

    auto_sync_metadata_json(&state);
    let scope = resolve_library_scope(&state.pool, None, None).ok().flatten();
    let taxonomies = get_taxonomies_scoped(&state.pool, scope.as_deref()).ok();

    Json(json!({
        "status": "completed",
        "saved_count": success_count,
        "failed_count": errors.len(),
        "errors": errors,
        "taxonomies": taxonomies
    }))
    .into_response()
}

// --- Media Handlers ---

fn cover_response(cached: CachedCover, if_none_match: Option<&str>, has_version_query: bool) -> Response {
    if let Some(inm) = if_none_match {
        if inm.trim() == cached.etag || inm.trim() == "*" {
            let mut headers = HeaderMap::new();
            if let Ok(v) = cached.etag.parse() {
                headers.insert(ETAG, v);
            }
            headers.insert(
                CACHE_CONTROL,
                if has_version_query {
                    "public, max-age=604800, immutable"
                } else {
                    "public, max-age=3600, must-revalidate"
                }
                .parse()
                .unwrap(),
            );
            return (StatusCode::NOT_MODIFIED, headers, Body::empty()).into_response();
        }
    }

    let mut headers = HeaderMap::new();
    if let Ok(v) = cached.mime.parse() {
        headers.insert(CONTENT_TYPE, v);
    }
    headers.insert(
        CACHE_CONTROL,
        if has_version_query {
            "public, max-age=604800, immutable"
        } else {
            "public, max-age=3600, must-revalidate"
        }
        .parse()
        .unwrap(),
    );
    if let Ok(v) = cached.etag.parse() {
        headers.insert(ETAG, v);
    }
    headers.insert(CONTENT_LENGTH, cached.data.len().to_string().parse().unwrap());
    (StatusCode::OK, headers, Body::from(cached.data)).into_response()
}

async fn get_cover_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    Query(params): Query<HashMap<String, String>>,
    req_headers: HeaderMap,
) -> Response {
    let if_none_match = req_headers
        .get(IF_NONE_MATCH)
        .and_then(|h| h.to_str().ok());
    let has_v = params.contains_key("v");

    let cached = state
        .cover_cache
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .get(track_id);
    if let Some(entry) = cached {
        return cover_response(entry, if_none_match, has_v);
    }

    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        _ => return (StatusCode::NOT_FOUND, "Track not found").into_response(),
    };

    let fp = track.file_path;
    let extracted = tokio::task::spawn_blocking(move || extract_cover_bytes(&fp))
        .await
        .ok()
        .flatten();

    if let Some((data, mime)) = extracted {
        let entry = state
            .cover_cache
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .insert(track_id, data, mime);
        cover_response(entry, if_none_match, has_v)
    } else {
        (StatusCode::NOT_FOUND, "No cover art found").into_response()
    }
}

async fn stream_track_handler(
    State(state): State<AppState>,
    AxPath(track_id): AxPath<i64>,
    method: Method,
    headers: HeaderMap,
) -> Response {
    let track = match get_track(&state.pool, track_id) {
        Ok(Some(t)) => t,
        _ => return (StatusCode::NOT_FOUND, "Track not found").into_response(),
    };

    let range_header = headers.get(RANGE).and_then(|h| h.to_str().ok());
    let if_range_header = headers.get(IF_RANGE).and_then(|h| h.to_str().ok());
    let is_head = method == Method::HEAD;

    stream_audio(&track.file_path, range_header, if_range_header, is_head).await
}

// --- Playlists Handlers ---

async fn list_playlists_handler(State(state): State<AppState>) -> Response {
    match get_playlists(&state.pool) {
        Ok(list) => Json(list).into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn create_playlist_handler(
    State(state): State<AppState>,
    Json(data): Json<PlaylistCreate>,
) -> Response {
    let name = data.name.trim();
    if name.is_empty() {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "detail": "Playlist name cannot be empty" })),
        )
            .into_response();
    }

    match create_playlist(&state.pool, name, data.description.as_deref().unwrap_or("")) {
        Ok(pid) => {
            let p = get_playlist(&state.pool, pid).unwrap_or(None);
            Json(json!({ "status": "ok", "id": pid, "playlist": p })).into_response()
        }
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn get_playlist_handler(
    State(state): State<AppState>,
    AxPath(playlist_id): AxPath<i64>,
) -> Response {
    match get_playlist(&state.pool, playlist_id) {
        Ok(Some(p)) => Json(p).into_response(),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Playlist not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn update_playlist_handler(
    State(state): State<AppState>,
    AxPath(playlist_id): AxPath<i64>,
    Json(data): Json<PlaylistUpdate>,
) -> Response {
    let existing = match get_playlist(&state.pool, playlist_id) {
        Ok(Some(p)) => p,
        _ => {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "detail": "Playlist not found" })),
            )
                .into_response()
        }
    };

    let name = data.name.unwrap_or(existing.name);
    let desc = data.description.unwrap_or(existing.description);

    match update_playlist(&state.pool, playlist_id, &name, &desc) {
        Ok(_) => {
            let updated = get_playlist(&state.pool, playlist_id).unwrap_or(None);
            Json(json!({ "status": "ok", "playlist": updated })).into_response()
        }
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn delete_playlist_handler(
    State(state): State<AppState>,
    AxPath(playlist_id): AxPath<i64>,
) -> Response {
    match get_playlist(&state.pool, playlist_id) {
        Ok(Some(_)) => match delete_playlist(&state.pool, playlist_id) {
            Ok(_) => Json(json!({ "status": "ok", "message": "Playlist deleted" })).into_response(),
            Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        },
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Playlist not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn add_tracks_to_playlist_handler(
    State(state): State<AppState>,
    AxPath(playlist_id): AxPath<i64>,
    Json(data): Json<PlaylistAddTracks>,
) -> Response {
    match get_playlist(&state.pool, playlist_id) {
        Ok(Some(_)) => match add_tracks_to_playlist(&state.pool, playlist_id, &data.track_ids) {
            Ok(added) => {
                let updated = get_playlist(&state.pool, playlist_id).unwrap_or(None);
                Json(json!({ "status": "ok", "added_count": added, "playlist": updated }))
                    .into_response()
            }
            Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        },
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Playlist not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn reorder_playlist_handler(
    State(state): State<AppState>,
    AxPath(playlist_id): AxPath<i64>,
    Json(data): Json<PlaylistReorderRequest>,
) -> Response {
    match get_playlist(&state.pool, playlist_id) {
        Ok(Some(_)) => match reorder_playlist_tracks(&state.pool, playlist_id, &data.track_ids) {
            Ok(_) => {
                let updated = get_playlist(&state.pool, playlist_id).unwrap_or(None);
                Json(json!({ "status": "ok", "playlist": updated })).into_response()
            }
            Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        },
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Playlist not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn remove_track_from_playlist_handler(
    State(state): State<AppState>,
    AxPath((playlist_id, track_id)): AxPath<(i64, i64)>,
) -> Response {
    match get_playlist(&state.pool, playlist_id) {
        Ok(Some(_)) => match remove_track_from_playlist(&state.pool, playlist_id, track_id) {
            Ok(_) => {
                let updated = get_playlist(&state.pool, playlist_id).unwrap_or(None);
                Json(json!({ "status": "ok", "playlist": updated })).into_response()
            }
            Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
        },
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "detail": "Playlist not found" })),
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn export_playlist_m3u_handler(
    State(state): State<AppState>,
    AxPath(playlist_id): AxPath<i64>,
) -> Response {
    let playlist = match get_playlist(&state.pool, playlist_id) {
        Ok(Some(p)) => p,
        _ => return (StatusCode::NOT_FOUND, "Playlist not found").into_response(),
    };

    match export_playlist_m3u(&state.pool, playlist_id) {
        Ok(m3u) => {
            let safe_stem: String = playlist
                .name
                .chars()
                .map(|c| {
                    if c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.') {
                        c
                    } else {
                        '_'
                    }
                })
                .collect();
            let trimmed_stem = safe_stem.trim_matches('_');
            let filename = if trimmed_stem.is_empty() {
                format!("playlist_{}.m3u", playlist_id)
            } else {
                format!("{}.m3u", trimmed_stem)
            };
            let mut headers = HeaderMap::new();
            headers.insert(CONTENT_TYPE, "audio/x-mpegurl".parse().unwrap());
            if let Ok(val) = format!("attachment; filename=\"{}\"", filename).parse() {
                headers.insert(CONTENT_DISPOSITION, val);
            } else {
                headers.insert(
                    CONTENT_DISPOSITION,
                    format!("attachment; filename=\"playlist_{}.m3u\"", playlist_id)
                        .parse()
                        .unwrap(),
                );
            }
            (StatusCode::OK, headers, Body::from(m3u)).into_response()
        }
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

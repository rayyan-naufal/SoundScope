use axum::body::{to_bytes, Body};
use axum::http::{Request, StatusCode};
use serde_json::{json, Value};
use soundscope::api::{create_router, AppState, CoverCache};
use soundscope::database::{create_pool, init_db, upsert_scanned_track};
use soundscope::tag_reader::ScannedTrack;
use std::env;
use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tower::ServiceExt;

fn setup_test_app_with_pool() -> (axum::Router, soundscope::database::DbPool, PathBuf) {
    let temp_db = env::temp_dir().join(format!(
        "soundscope_api_test_{}_{}.db",
        std::process::id(),
        rand::random::<u32>()
    ));
    let _ = fs::remove_file(&temp_db);
    let pool = create_pool(&temp_db);
    init_db(&pool).expect("init_db");

    let t1 = ScannedTrack {
        file_path: "C:\\Music\\LibA\\test1.mp3".to_string(),
        file_name: "test1.mp3".to_string(),
        file_size: 4_000_000,
        duration: 200.0,
        title: Some("Song One".to_string()),
        artist: Some("Artist Alpha".to_string()),
        album: Some("Album One".to_string()),
        album_artist: Some("Artist Alpha".to_string()),
        track_number: Some(1),
        disc_number: Some(1),
        release_year: Some(2020),
        decade: Some("2020s".to_string()),
        parent_genre: Some("Electronic".to_string()),
        genre: Some("Synthwave".to_string()),
        sub_genre: Some("Retrowave".to_string()),
        mood: vec!["Dreamy".to_string()],
        tempo: Some("Mid-tempo (~115 BPM)".to_string()),
        tags: vec!["2020s".to_string(), "Electronic".to_string()],
        status: "saved".to_string(),
        has_cover: 0,
        bitrate: Some(320),
        sample_rate: Some(48000),
        codec: Some("MP3".to_string()),
        library_root: Some("C:\\Music\\LibA".to_string()),
        ..Default::default()
    };
    upsert_scanned_track(&pool, &t1).expect("upsert");

    let cover_cache = Arc::new(Mutex::new(CoverCache::new(500)));
    let state = AppState {
        pool: pool.clone(),
        cover_cache,
        auto_sync_metadata: false,
    };
    (create_router(state), pool, temp_db)
}

fn setup_test_app() -> axum::Router {
    let (app, _, _) = setup_test_app_with_pool();
    app
}

#[tokio::test]
async fn test_api_settings_redacts_raw_key() {
    let app = setup_test_app();
    let req = Request::builder()
        .uri("/api/settings")
        .body(Body::empty())
        .unwrap();

    let resp = app.oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let json_val: Value = serde_json::from_slice(&body).unwrap();
    assert!(json_val.get("port").is_some());
    assert!(json_val.get("tag_separator").is_some());
    assert!(json_val.get("gemini_api_key_masked").is_some());
    assert!(json_val.get("has_api_key").is_some());
    assert!(json_val.get("gemini_api_key").is_none());
}

#[tokio::test]
async fn test_api_stats() {
    let app = setup_test_app();
    let req = Request::builder()
        .uri("/api/stats")
        .body(Body::empty())
        .unwrap();

    let resp = app.oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let json_val: Value = serde_json::from_slice(&body).unwrap();
    assert_eq!(json_val["total"], 1);
    assert_eq!(json_val["saved"], 1);
}

#[tokio::test]
async fn test_api_tracks() {
    let app = setup_test_app();
    let req = Request::builder()
        .uri("/api/tracks")
        .body(Body::empty())
        .unwrap();

    let resp = app.oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let tracks: Vec<Value> = serde_json::from_slice(&body).unwrap();
    assert_eq!(tracks.len(), 1);
    assert_eq!(tracks[0]["title"], "Song One");
    assert_eq!(tracks[0]["codec"], "MP3");
    assert_eq!(tracks[0]["bitrate"], 320);
}

#[tokio::test]
async fn test_api_playlists_and_reorder() {
    let (app, pool, temp_db) = setup_test_app_with_pool();

    let t2 = ScannedTrack {
        file_path: "C:\\Music\\LibA\\test2.mp3".to_string(),
        file_name: "test2.mp3".to_string(),
        file_size: 3_000_000,
        duration: 180.0,
        title: Some("Song Two".to_string()),
        artist: Some("Artist Beta".to_string()),
        album: Some("Album Two".to_string()),
        library_root: Some("C:\\Music\\LibA".to_string()),
        status: "saved".to_string(),
        ..Default::default()
    };
    let id2 = upsert_scanned_track(&pool, &t2).expect("upsert t2");

    let create_payload = json!({
        "name": "Integration Test Playlist",
        "description": "Testing from Rust"
    });
    let req = Request::builder()
        .method("POST")
        .uri("/api/playlists")
        .header("content-type", "application/json")
        .body(Body::from(create_payload.to_string()))
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let json_val: Value = serde_json::from_slice(&body).unwrap();
    let pid = json_val["id"].as_i64().unwrap();
    assert!(pid > 0);

    let req = Request::builder()
        .method("POST")
        .uri(format!("/api/playlists/{}/tracks", pid))
        .header("content-type", "application/json")
        .body(Body::from(json!({ "track_ids": [1, id2] }).to_string()))
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let req = Request::builder()
        .method("PUT")
        .uri(format!("/api/playlists/{}/reorder", pid))
        .header("content-type", "application/json")
        .body(Body::from(json!({ "track_ids": [id2, 1] }).to_string()))
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let reordered: Value = serde_json::from_slice(&body).unwrap();
    assert_eq!(reordered["playlist"]["tracks"][0]["id"], id2);
    assert_eq!(reordered["playlist"]["tracks"][1]["id"], 1);

    // Export M3U for playlist with quotes / non-ASCII name must not panic
    let req = Request::builder()
        .method("PUT")
        .uri(format!("/api/playlists/{}", pid))
        .header("content-type", "application/json")
        .body(Body::from(json!({ "name": "My \"Best\" 日本語 Mix" }).to_string()))
        .unwrap();
    assert_eq!(app.clone().oneshot(req).await.unwrap().status(), StatusCode::OK);

    let req = Request::builder()
        .uri(format!("/api/playlists/{}/export-m3u", pid))
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let disp = resp.headers().get("content-disposition").unwrap().to_str().unwrap();
    assert!(disp.starts_with("attachment; filename=\"") && disp.ends_with(".m3u\""));
    assert!(!disp.contains("日本語"));

    let _ = fs::remove_file(&temp_db);
}

#[tokio::test]
async fn test_api_404_validations() {
    let app = setup_test_app();

    let req = Request::builder()
        .method("POST")
        .uri("/api/track/999999/like")
        .header("content-type", "application/json")
        .body(Body::from(json!({ "is_liked": 1 }).to_string()))
        .unwrap();
    assert_eq!(app.clone().oneshot(req).await.unwrap().status(), StatusCode::NOT_FOUND);

    let req = Request::builder()
        .method("DELETE")
        .uri("/api/playlists/999999")
        .body(Body::empty())
        .unwrap();
    assert_eq!(app.clone().oneshot(req).await.unwrap().status(), StatusCode::NOT_FOUND);

    let req = Request::builder()
        .method("POST")
        .uri("/api/playlists/999999/tracks")
        .header("content-type", "application/json")
        .body(Body::from(json!({ "track_ids": [1] }).to_string()))
        .unwrap();
    assert_eq!(app.clone().oneshot(req).await.unwrap().status(), StatusCode::NOT_FOUND);

    let req = Request::builder()
        .method("DELETE")
        .uri("/api/playlists/999999/tracks/1")
        .body(Body::empty())
        .unwrap();
    assert_eq!(app.clone().oneshot(req).await.unwrap().status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn test_api_partial_track_update() {
    let app = setup_test_app();

    let req = Request::builder()
        .uri("/api/track/1")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let track_before: Value = serde_json::from_slice(&body).unwrap();
    assert_eq!(track_before["parent_genre"], "Electronic");
    assert_eq!(track_before["genre"], "Synthwave");

    let req = Request::builder()
        .method("PUT")
        .uri("/api/track/1")
        .header("content-type", "application/json")
        .body(Body::from(json!({ "title": "Updated Song Title Only" }).to_string()))
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let req = Request::builder()
        .uri("/api/track/1")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let track_after: Value = serde_json::from_slice(&body).unwrap();
    assert_eq!(track_after["title"], "Updated Song Title Only");
    assert_eq!(track_after["parent_genre"], "Electronic");
    assert_eq!(track_after["genre"], "Synthwave");
}

#[tokio::test]
async fn test_api_stream_audio_full_range_suffix_head_416() {
    let temp_audio = env::temp_dir().join(format!(
        "soundscope_stream_test_{}_{}.mp3",
        std::process::id(),
        rand::random::<u32>()
    ));
    let mut fake_data = vec![0x42u8; 2_500_000];
    for (i, b) in fake_data[2_499_500..].iter_mut().enumerate() {
        *b = (i % 251) as u8;
    }
    fs::write(&temp_audio, &fake_data).expect("write temp audio");

    let temp_db = env::temp_dir().join(format!(
        "soundscope_stream_db_{}_{}.db",
        std::process::id(),
        rand::random::<u32>()
    ));
    let pool = create_pool(&temp_db);
    init_db(&pool).expect("init_db");

    let t = ScannedTrack {
        file_path: temp_audio.to_string_lossy().to_string(),
        file_name: "stream_test.mp3".to_string(),
        file_size: 2_500_000,
        duration: 120.0,
        title: Some("Stream Test".to_string()),
        artist: Some("Test Artist".to_string()),
        release_year: Some(2024),
        decade: Some("2020s".to_string()),
        parent_genre: Some("EDM".to_string()),
        genre: Some("House".to_string()),
        status: "saved".to_string(),
        ..Default::default()
    };
    let tid = upsert_scanned_track(&pool, &t).expect("upsert");

    let cover_cache = Arc::new(Mutex::new(CoverCache::new(100)));
    let state = AppState {
        pool,
        cover_cache,
        auto_sync_metadata: false,
    };
    let app = create_router(state);

    // 1. Full file streaming
    let req = Request::builder()
        .uri(format!("/api/stream/{}", tid))
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    assert_eq!(resp.headers().get("content-length").unwrap(), "2500000");
    assert_eq!(resp.headers().get("content-type").unwrap(), "audio/mpeg");
    assert!(resp.headers().get("etag").is_some());
    assert!(resp.headers().get("last-modified").is_some());
    let full_body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    assert_eq!(full_body.len(), 2_500_000);

    // 2. HEAD request returns headers with empty body
    let req = Request::builder()
        .method("HEAD")
        .uri(format!("/api/stream/{}", tid))
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    assert_eq!(resp.headers().get("content-length").unwrap(), "2500000");
    assert!(to_bytes(resp.into_body(), usize::MAX).await.unwrap().is_empty());

    // 3. Explicit range 0-499
    let req = Request::builder()
        .uri(format!("/api/stream/{}", tid))
        .header("range", "bytes=0-499")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
    assert_eq!(resp.headers().get("content-range").unwrap(), "bytes 0-499/2500000");
    assert_eq!(to_bytes(resp.into_body(), usize::MAX).await.unwrap().len(), 500);

    // 4. Open range 1000000-
    let req = Request::builder()
        .uri(format!("/api/stream/{}", tid))
        .header("range", "bytes=1000000-")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
    assert_eq!(resp.headers().get("content-range").unwrap(), "bytes 1000000-2499999/2500000");
    assert_eq!(to_bytes(resp.into_body(), usize::MAX).await.unwrap().len(), 1_500_000);

    // 5. Suffix range bytes=-500 (RFC 9110)
    let req = Request::builder()
        .uri(format!("/api/stream/{}", tid))
        .header("range", "bytes=-500")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
    assert_eq!(resp.headers().get("content-range").unwrap(), "bytes 2499500-2499999/2500000");
    let suffix_body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    assert_eq!(suffix_body.len(), 500);
    assert_eq!(&suffix_body[..], &fake_data[2_499_500..]);

    // 6. Unsatisfiable range -> 416
    let req = Request::builder()
        .uri(format!("/api/stream/{}", tid))
        .header("range", "bytes=9999999-")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::RANGE_NOT_SATISFIABLE);
    assert_eq!(resp.headers().get("content-range").unwrap(), "bytes */2500000");

    let _ = fs::remove_file(&temp_audio);
    let _ = fs::remove_file(&temp_db);
}

#[tokio::test]
async fn test_multi_root_library_isolation_and_relocation() {
    let (app, pool, temp_db) = setup_test_app_with_pool();

    let t_b = ScannedTrack {
        file_path: "D:\\ExternalHDD\\All Music\\classic.mp3".to_string(),
        file_name: "classic.mp3".to_string(),
        file_size: 5_000_000,
        duration: 240.0,
        title: Some("Classic Anthem".to_string()),
        artist: Some("Legend Band".to_string()),
        album: Some("Greatest Hits".to_string()),
        release_year: Some(1992),
        decade: Some("1990s".to_string()),
        parent_genre: Some("Rock".to_string()),
        genre: Some("Grunge".to_string()),
        mood: vec!["Dark".to_string()],
        status: "analyzed".to_string(),
        library_root: Some("D:\\ExternalHDD\\All Music".to_string()),
        ..Default::default()
    };
    let id_b = upsert_scanned_track(&pool, &t_b).expect("upsert libB");

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/libraries").body(Body::empty()).unwrap())
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let libs: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(libs["libraries"].as_array().unwrap().len(), 2);

    // Active library is LibA -> only LibA track returned
    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/tracks").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let tracks_a: Vec<Value> =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(tracks_a.len(), 1);
    assert_eq!(tracks_a[0]["title"], "Song One");

    // ?library=all returns both
    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/tracks?library=all").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let tracks_all: Vec<Value> =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(tracks_all.len(), 2);

    // POST /api/clear ONLY clears active library (LibA), preserving LibB!
    let resp = app
        .clone()
        .oneshot(Request::builder().method("POST").uri("/api/clear").body(Body::empty()).unwrap())
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let lib_b_id = libs["libraries"]
        .as_array()
        .unwrap()
        .iter()
        .find(|l| l["name"] == "All Music")
        .unwrap()["id"]
        .as_i64()
        .unwrap();

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .method("POST")
                .uri("/api/libraries/activate")
                .header("content-type", "application/json")
                .body(Body::from(json!({ "library_id": lib_b_id }).to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/tracks").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let tracks_b: Vec<Value> =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(tracks_b.len(), 1);
    assert_eq!(tracks_b[0]["id"], id_b);

    // Relocate LibB -> preserves ID & remaps file_path
    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .method("POST")
                .uri(format!("/api/libraries/{}/relocate", lib_b_id))
                .header("content-type", "application/json")
                .body(Body::from(
                    json!({ "new_root_path": "E:\\Backup\\All Music" }).to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let reloc: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(reloc["updated_tracks"], 1);

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri(format!("/api/track/{}", id_b))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    let moved_track: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(moved_track["file_path"], "E:\\Backup\\All Music\\classic.mp3");

    let _ = fs::remove_file(&temp_db);
}

#[tokio::test]
async fn test_listening_mode_v3_endpoints() {
    let (app, _pool, temp_db) = setup_test_app_with_pool();

    // 1. Play event + recent history + listening stats
    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .method("POST")
                .uri("/api/track/1/play")
                .header("content-type", "application/json")
                .body(Body::from(
                    json!({ "duration_played": 185.0, "completed": true }).to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let play_res: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(play_res["play_count"], 1);

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri("/api/history/recent?limit=10")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    let recent: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(recent["tracks"].as_array().unwrap().len(), 1);

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri("/api/stats/listening?range=7d")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    let lstats: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(lstats["total_plays"], 1);
    assert_eq!(lstats["total_listen_seconds"], 185.0);

    // 2. Home, Albums, Album Detail, Artists, Artist Detail, Folders, Search
    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/home").body(Body::empty()).unwrap())
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let home: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(home["library_pulse"]["total_tracks"], 1);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/albums").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let albums: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(albums["albums"][0]["name"], "Album One");

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri("/api/album?name=Album%20One")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let alb_detail: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(alb_detail["tracks"].as_array().unwrap().len(), 1);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/artists").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let artists: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(artists["artists"][0]["name"], "Artist Alpha");

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri("/api/artist?name=Artist%20Alpha")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let art_detail: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(art_detail["tracks"].as_array().unwrap().len(), 1);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/folders").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let folders: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(folders["folders"].as_array().unwrap().len(), 1);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/search?q=Alpha").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let search: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(search["tracks"].as_array().unwrap().len(), 1);
    assert_eq!(search["artists"].as_array().unwrap().len(), 1);

    // 3. Smart Mixes lean list + detail
    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/smart-mixes").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let mixes: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    let first_mix_id = mixes["style_mixes"][0]["id"].as_str().unwrap().to_string();
    assert!(mixes["style_mixes"][0].get("tracks").is_none());
    assert!(!mixes["style_mixes"][0]["track_ids"].as_array().unwrap().is_empty());

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri(format!("/api/smart-mixes/{}", first_mix_id))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let mix_detail: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(mix_detail["tracks"].as_array().unwrap().len(), 1);

    // 4. Lyrics PUT + GET
    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .method("PUT")
                .uri("/api/track/1/lyrics")
                .header("content-type", "application/json")
                .body(Body::from(
                    json!({ "lrc": "[00:01.50]First line\n[00:05.00]Second line" }).to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/track/1/lyrics").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let lyrics: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(lyrics["has_lyrics"], true);
    assert_eq!(lyrics["synced"], true);
    assert_eq!(lyrics["lines"][0]["time"], 1.5);

    // 5. Player State PUT + GET
    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .method("PUT")
                .uri("/api/player/state")
                .header("content-type", "application/json")
                .body(Body::from(
                    json!({
                        "current_track_id": 1,
                        "position_sec": 42.5,
                        "queue_ids": [1],
                        "queue_index": 0,
                        "shuffle": true,
                        "repeat": "one",
                        "volume": 0.7,
                        "speed": 1.25,
                        "crossfade_sec": 4.0,
                        "eq_enabled": true,
                        "eq_preset": "bass-boost",
                        "eq_gains": [4.0, 3.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 2.0],
                        "visualizer_mode": "halo",
                        "normalization": true
                    })
                    .to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);

    let resp = app
        .clone()
        .oneshot(Request::builder().uri("/api/player/state").body(Body::empty()).unwrap())
        .await
        .unwrap();
    let pstate: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(pstate["current_track_id"], 1);
    assert_eq!(pstate["position_sec"], 42.5);
    assert_eq!(pstate["visualizer_mode"], "halo");

    // 6. Batch Update Tracks
    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .method("POST")
                .uri("/api/tracks/batch-update")
                .header("content-type", "application/json")
                .body(Body::from(
                    json!({
                        "track_ids": [1],
                        "updates": { "tempo": "Fast (~132 BPM)" }
                    })
                    .to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let bres: Value =
        serde_json::from_slice(&to_bytes(resp.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(bres["updated_count"], 1);

    let _ = fs::remove_file(&temp_db);
}

#[tokio::test]
async fn test_cover_etag_and_304() {
    let temp_db = env::temp_dir().join(format!(
        "soundscope_cover_test_{}_{}.db",
        std::process::id(),
        rand::random::<u32>()
    ));
    let _ = fs::remove_file(&temp_db);
    let pool = create_pool(&temp_db);
    init_db(&pool).expect("init_db");

    let t = ScannedTrack {
        file_path: "C:\\Music\\cov.mp3".to_string(),
        file_name: "cov.mp3".to_string(),
        title: Some("Cover Track".to_string()),
        has_cover: 1,
        ..Default::default()
    };
    let tid = upsert_scanned_track(&pool, &t).expect("upsert");

    let mut cache = CoverCache::new(64);
    cache.insert(
        tid,
        b"\x89PNG\r\n\x1a\nFAKEPNGDATA".to_vec(),
        "image/png".to_string(),
    );
    let state = AppState {
        pool,
        cover_cache: Arc::new(Mutex::new(cache)),
        auto_sync_metadata: false,
    };
    let app = create_router(state);

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri(format!("/api/cover/{}?v=abc123", tid))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let etag = resp
        .headers()
        .get("etag")
        .unwrap()
        .to_str()
        .unwrap()
        .to_string();
    assert_ne!(etag, format!("\"{}\"", tid));
    assert!(!to_bytes(resp.into_body(), usize::MAX).await.unwrap().is_empty());

    let resp = app
        .clone()
        .oneshot(
            Request::builder()
                .uri(format!("/api/cover/{}?v=abc123", tid))
                .header("if-none-match", &etag)
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::NOT_MODIFIED);
    assert!(to_bytes(resp.into_body(), usize::MAX).await.unwrap().is_empty());

    let _ = fs::remove_file(&temp_db);
}

#[tokio::test]
async fn test_api_radio_mode_and_era_params() {
    let (app, pool, temp_db) = setup_test_app_with_pool();
    let t2 = ScannedTrack {
        file_path: "C:\\Music\\LibA\\test2.mp3".to_string(),
        file_name: "test2.mp3".to_string(),
        duration: 210.0,
        title: Some("Song Two".to_string()),
        artist: Some("Artist Beta".to_string()),
        release_year: Some(1998),
        decade: Some("1990s".to_string()),
        parent_genre: Some("EDM".to_string()),
        genre: Some("House".to_string()),
        mood: vec!["Energetic".to_string()],
        tempo: Some("Fast (~126 BPM)".to_string()),
        status: "saved".to_string(),
        library_root: Some("C:\\Music\\LibA".to_string()),
        ..Default::default()
    };
    let _ = upsert_scanned_track(&pool, &t2).expect("upsert t2");

    let req = Request::builder()
        .uri("/api/radio/1?limit=10&mode=cross-genre&era=all")
        .body(Body::empty())
        .unwrap();
    let resp = app.clone().oneshot(req).await.unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let body = to_bytes(resp.into_body(), usize::MAX).await.unwrap();
    let json_val: Value = serde_json::from_slice(&body).unwrap();
    assert_eq!(json_val["mode"], "cross-genre");
    assert_eq!(json_val["era"], "all");
    assert!(json_val["tracks"].as_array().unwrap().len() >= 1);

    // Invalid mode/era gracefully normalize to defaults
    let req2 = Request::builder()
        .uri("/api/radio/1?mode=bogus&era=bogus")
        .body(Body::empty())
        .unwrap();
    let resp2 = app.clone().oneshot(req2).await.unwrap();
    assert_eq!(resp2.status(), StatusCode::OK);
    let json_val2: Value = serde_json::from_slice(&to_bytes(resp2.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(json_val2["mode"], "cohesive");
    assert_eq!(json_val2["era"], "auto");

    let _ = fs::remove_file(&temp_db);
}

#[tokio::test]
async fn test_api_lyrics_search_and_fetch_local_and_404() {
    let (app, _pool, temp_db) = setup_test_app_with_pool();

    // Missing track returns 404
    let req404 = Request::builder()
        .uri("/api/track/99999/lyrics/search?provider=lrclib")
        .body(Body::empty())
        .unwrap();
    let resp404 = app.clone().oneshot(req404).await.unwrap();
    assert_eq!(resp404.status(), StatusCode::NOT_FOUND);

    let req404_fetch = Request::builder()
        .uri("/api/track/99999/lyrics/fetch?provider=lrclib")
        .body(Body::empty())
        .unwrap();
    let resp404_fetch = app.clone().oneshot(req404_fetch).await.unwrap();
    assert_eq!(resp404_fetch.status(), StatusCode::NOT_FOUND);

    // Local provider short-circuits cleanly without network
    let req_local = Request::builder()
        .uri("/api/track/1/lyrics/search?provider=local")
        .body(Body::empty())
        .unwrap();
    let resp_local = app.clone().oneshot(req_local).await.unwrap();
    assert_eq!(resp_local.status(), StatusCode::OK);
    let j: Value = serde_json::from_slice(&to_bytes(resp_local.into_body(), usize::MAX).await.unwrap()).unwrap();
    assert_eq!(j["provider"], "local");
    assert_eq!(j["candidates"].as_array().unwrap().len(), 0);

    let req_local_fetch = Request::builder()
        .uri("/api/track/1/lyrics/fetch?provider=local")
        .body(Body::empty())
        .unwrap();
    let resp_local_fetch = app.clone().oneshot(req_local_fetch).await.unwrap();
    assert_eq!(resp_local_fetch.status(), StatusCode::OK);

    let _ = fs::remove_file(&temp_db);
}

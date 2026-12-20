use soundscope::database::*;
use soundscope::models::*;
use soundscope::tag_reader::ScannedTrack;
use std::env;
use std::fs;

fn setup_test_db(name: &str) -> DbPool {
    let temp_db = env::temp_dir().join(format!(
        "soundscope_test_{}_{}.db",
        name,
        std::process::id()
    ));
    let _ = fs::remove_file(&temp_db);
    let pool = create_pool(&temp_db);
    init_db(&pool).expect("init_db failed");
    pool
}

#[test]
fn test_database_crud_and_queries() {
    let pool = setup_test_db("crud");

    let t1 = ScannedTrack {
        file_path: "C:\\Music\\test1.mp3".to_string(),
        file_name: "test1.mp3".to_string(),
        file_size: 5_000_000,
        duration: 210.5,
        title: Some("Song One".to_string()),
        artist: Some("Artist Alpha".to_string()),
        album: Some("Album One".to_string()),
        release_year: Some(1995),
        decade: Some("1990s".to_string()),
        parent_genre: Some("Rock".to_string()),
        genre: Some("Alternative Rock".to_string()),
        sub_genre: Some("Grunge".to_string()),
        tempo: Some("Mid-tempo (~110 BPM)".to_string()),
        tags: vec![
            "1990s".to_string(),
            "Rock".to_string(),
            "Grunge".to_string(),
        ],
        status: "saved".to_string(),
        has_cover: 1,
        library_root: Some("C:\\Music".to_string()),
        ..Default::default()
    };

    let t2 = ScannedTrack {
        file_path: "C:\\Music\\test2.mp3".to_string(),
        file_name: "test2.mp3".to_string(),
        file_size: 4_000_000,
        duration: 180.0,
        title: Some("Song Two".to_string()),
        artist: Some("Artist Beta".to_string()),
        album: Some("Album Two".to_string()),
        release_year: Some(2021),
        decade: Some("2020s".to_string()),
        parent_genre: Some("EDM".to_string()),
        genre: Some("Techno".to_string()),
        sub_genre: Some("Acid Techno".to_string()),
        tempo: Some("Fast (~135 BPM)".to_string()),
        tags: vec![
            "2020s".to_string(),
            "EDM".to_string(),
            "Techno".to_string(),
        ],
        status: "unprocessed".to_string(),
        has_cover: 0,
        library_root: Some("C:\\Music".to_string()),
        ..Default::default()
    };

    let id1 = upsert_scanned_track(&pool, &t1).expect("upsert t1");
    let id2 = upsert_scanned_track(&pool, &t2).expect("upsert t2");

    assert!(id1 > 0);
    assert!(id2 > 0);

    // Verify get_track
    let fetched1 = get_track(&pool, id1).expect("get_track").expect("track exists");
    assert_eq!(fetched1.title, Some("Song One".to_string()));
    assert_eq!(fetched1.artist, Some("Artist Alpha".to_string()));
    assert_eq!(fetched1.parent_genre, Some("Rock".to_string()));
    assert_eq!(fetched1.has_cover, 1);
    assert_eq!(fetched1.is_liked, 0);

    // Toggle like
    let new_like = toggle_track_like(&pool, id1, None).expect("toggle_like");
    assert_eq!(new_like, 1);
    let refreshed1 = get_track(&pool, id1).expect("refreshed").unwrap();
    assert_eq!(refreshed1.is_liked, 1);

    // Query stats
    let stats = get_stats(&pool).expect("get_stats");
    assert_eq!(stats.total, 2);
    assert_eq!(stats.saved, 1);
    assert_eq!(stats.unprocessed, 1);

    // Query tracks with search filter
    let mut qp = TracksQueryParams::default();
    qp.search = Some("Alpha".to_string());
    let results = query_tracks(&pool, &qp).expect("query_tracks");
    assert_eq!(results.len(), 1);
    assert_eq!(results[0].id, id1);

    // Query tracks with genre filter
    qp = TracksQueryParams::default();
    qp.parent_genre = Some("EDM".to_string());
    let edm_results = query_tracks(&pool, &qp).expect("query_tracks EDM");
    assert_eq!(edm_results.len(), 1);
    assert_eq!(edm_results[0].id, id2);

    // Query taxonomies
    let tax = get_taxonomies(&pool).expect("taxonomies");
    assert!(tax.decades.contains(&"1990s".to_string()));
    assert!(tax.decades.contains(&"2020s".to_string()));
    assert!(tax.parent_genres.contains(&"Rock".to_string()));
    assert!(tax.parent_genres.contains(&"EDM".to_string()));
    assert_eq!(tax.liked_count, 1);

    // Smart mixes (lean v3 structure)
    let mixes = get_smart_mixes(&pool).expect("smart mixes");
    assert!(!mixes.style_mixes.is_empty());
    assert!(!mixes.special_mixes.is_empty());

    // Song radio
    let radio = get_song_radio(&pool, id1, 10).expect("song radio").expect("radio");
    assert_eq!(radio.seed.id, id1);
    assert!(!radio.tracks.is_empty());

    // Metadata export
    let export = export_all_metadata(&pool, Some("C:\\Music")).expect("export");
    assert_eq!(export.total_tracks, 2);
    assert_eq!(export.tracks[0].relative_path, "test1.mp3");

    // Playlists CRUD
    let pid = create_playlist(&pool, "My Favorites", "Cool songs").expect("create playlist");
    assert!(pid > 0);

    let added = add_tracks_to_playlist(&pool, pid, &[id1, id2]).expect("add tracks");
    assert_eq!(added, 2);

    let pl = get_playlist(&pool, pid).expect("get playlist").expect("playlist");
    assert_eq!(pl.name, "My Favorites");
    assert_eq!(pl.track_count, 2);

    let m3u = export_playlist_m3u(&pool, pid).expect("export m3u");
    assert!(m3u.contains("#EXTM3U"));
    assert!(m3u.contains("test1.mp3"));

    let removed = remove_track_from_playlist(&pool, pid, id1).expect("remove track");
    assert!(removed);
    let pl_after = get_playlist(&pool, pid).expect("get playlist").expect("playlist");
    assert_eq!(pl_after.track_count, 1);

    let deleted = delete_playlist(&pool, pid).expect("delete playlist");
    assert!(deleted);
    assert!(get_playlist(&pool, pid).unwrap().is_none());
}

fn insert_track(
    pool: &DbPool,
    idx: usize,
    artist: &str,
    parent: &str,
    genre: &str,
    styles: &[&str],
    mood: &[&str],
    tempo: &str,
    year: i32,
    status: &str,
    extra_tags: &[&str],
) -> i64 {
    let dec = format!("{}s", (year / 10) * 10);
    let mut tags: Vec<String> = vec![dec.clone(), parent.to_string(), genre.to_string()];
    tags.extend(styles.iter().map(|s| s.to_string()));
    tags.extend(mood.iter().map(|s| s.to_string()));
    tags.extend(extra_tags.iter().map(|s| s.to_string()));
    let trk = ScannedTrack {
        file_path: format!("C:\\TestLib\\track_{}.mp3", idx),
        file_name: format!("track_{}.mp3", idx),
        file_size: 3_000_000,
        duration: 200.0,
        title: Some(format!("Track {}", idx)),
        artist: Some(artist.to_string()),
        album: Some(format!("Album {}", idx)),
        release_year: Some(year),
        decade: Some(dec),
        parent_genre: Some(parent.to_string()),
        genre: Some(genre.to_string()),
        sub_genre: styles.get(1).map(|s| s.to_string()),
        mood: mood.iter().map(|s| s.to_string()).collect(),
        tags: tags.clone(),
        tempo: Some(tempo.to_string()),
        status: status.to_string(),
        library_root: Some("C:\\TestLib".to_string()),
        ..Default::default()
    };
    let id = upsert_scanned_track(pool, &trk).expect("upsert track");
    let upd = TagUpdate {
        parent_genre: Some(parent.to_string()),
        genre: Some(genre.to_string()),
        sub_genre: styles.get(1).map(|s| s.to_string()),
        styles: Some(styles.iter().map(|s| s.to_string()).collect()),
        mood: Some(mood.iter().map(|s| s.to_string()).collect()),
        tempo: Some(tempo.to_string()),
        tags: Some(tags),
        ..Default::default()
    };
    update_track_ai_tags(pool, id, &upd, status).expect("update track tags");
    id
}

#[test]
fn test_radio_modes_era_confidence_and_no_double_counting() {
    let pool = setup_test_db("radio_v3");

    // Seed: Hip Hop unprocessed with Cloud Rap / Horrorcore
    let seed_id = insert_track(
        &pool,
        1,
        "SeedRap",
        "Hip Hop",
        "Cloud Rap",
        &["Cloud Rap", "Horrorcore"],
        &["Dark", "Dreamy"],
        "Slow",
        2021,
        "unprocessed",
        &["nocturnal-bass"],
    );
    // Same family (Hip Hop)
    let hh_id = insert_track(
        &pool,
        2,
        "DarkArtist",
        "Hip Hop",
        "Dark Trap",
        &["Dark Trap"],
        &["Dark", "Energetic"],
        "Mid-tempo",
        2020,
        "unprocessed",
        &[],
    );
    // Pop track sharing Dreamy + Slow (must NOT outrank Hip Hop in Cohesive!)
    let pop_id = insert_track(
        &pool,
        3,
        "DreamPopper",
        "Pop",
        "Bedroom Pop",
        &["Bedroom Pop"],
        &["Dreamy", "Chill"],
        "Slow",
        2022,
        "unprocessed",
        &["nocturnal-bass"],
    );
    // Electronic track sharing nocturnal-bass descriptor tag + Dark + Slow
    let elec_id = insert_track(
        &pool,
        4,
        "NightSynth",
        "Electronic",
        "Synthwave",
        &["Synthwave"],
        &["Dark", "Dreamy"],
        "Slow",
        2021,
        "analyzed",
        &["nocturnal-bass"],
    );

    // Cohesive mode: Hip Hop ranks first; Pop gated out of top slot
    let cohesive_opts = SongRadioOptions {
        limit: 10,
        mode: "cohesive".to_string(),
        era: "auto".to_string(),
        ..Default::default()
    };
    let cohesive = get_song_radio_with_options(&pool, seed_id, &cohesive_opts)
        .unwrap()
        .unwrap();
    let cohesive_ids: Vec<i64> = cohesive.tracks.iter().skip(1).map(|t| t.id).collect();
    assert_eq!(cohesive_ids[0], hh_id, "Expected Hip Hop first in cohesive mode, got {:?}", cohesive_ids);
    let pos_pop = cohesive_ids.iter().position(|&id| id == pop_id).unwrap();
    assert!(pos_pop > 0, "Pop must not beat Hip Hop in cohesive mode");

    // Cross-genre mode: Electronic track with matching descriptor tag + Dark/Dreamy + Slow bridges to top!
    let xg_opts = SongRadioOptions {
        limit: 10,
        mode: "cross-genre".to_string(),
        era: "auto".to_string(),
        ..Default::default()
    };
    let xg = get_song_radio_with_options(&pool, seed_id, &xg_opts)
        .unwrap()
        .unwrap();
    let xg_ids: Vec<i64> = xg.tracks.iter().skip(1).map(|t| t.id).collect();
    assert_eq!(xg_ids[0], elec_id, "Expected Electronic bridge first in cross-genre, got {:?}", xg_ids);
}

#[test]
fn test_smart_mixes_thresholds_caps_and_era_splitting() {
    let pool = setup_test_db("mixes_v4");
    let mut idx = 1usize;

    // 18 Classic Rock (1975-1982) + 18 90s-00s Rock (1994-2003) + 12 Modern Rock (2015-2020)
    for i in 0..18 {
        let yr = 1972 + (i % 10) as i32;
        insert_track(&pool, idx, &format!("ClassicRocker{}", i), "Rock", "Classic Rock", &["Classic Rock"], &["Energetic", "Party/Groovy"], "Mid-tempo", yr, "analyzed", &[]);
        idx += 1;
    }
    for i in 0..18 {
        let yr = 1991 + (i % 15) as i32;
        insert_track(&pool, idx, &format!("AltRocker{}", i), "Rock", "Alternative Rock", &["Alternative Rock"], &["Melancholic", "Energetic"], "Mid-tempo", yr, "analyzed", &[]);
        idx += 1;
    }
    for i in 0..12 {
        let yr = 2015 + (i % 6) as i32;
        insert_track(&pool, idx, &format!("ModRocker{}", i), "Rock", "Indie Rock", &["Indie Rock"], &["Energetic", "Melancholic"], "Mid-tempo", yr, "analyzed", &[]);
        idx += 1;
    }

    // 15 Mid-tempo Aggressive tracks (MUST NOT enter Deep Focus & Flow!)
    for i in 0..15 {
        insert_track(&pool, idx, &format!("Aggro{}", i), "Hip Hop", "Trap", &["Trap"], &["Aggressive", "Energetic"], "Mid-tempo", 2020, "analyzed", &[]);
        idx += 1;
    }

    // 12 Ambient Focus tracks
    for i in 0..12 {
        insert_track(&pool, idx, &format!("Ambient{}", i), "Electronic", "Ambient", &["Ambient"], &["Focus/Atmospheric", "Chill"], "Slow", 1985 + (i * 3) as i32, "analyzed", &[]);
        idx += 1;
    }

    // 15 Electronic tracks across 1980s-2010s (should stay combined cross-era!)
    for i in 0..15 {
        insert_track(&pool, idx, &format!("Synth{}", i), "Electronic", "Synthwave", &["Synthwave"], &["Dreamy", "Focus/Atmospheric"], "Mid-tempo", 1982 + (i * 2) as i32, "analyzed", &[]);
        idx += 1;
    }

    let mixes = get_smart_mixes(&pool).expect("smart mixes");

    // Deep Focus & Flow must NOT include any Aggressive mid-tempo Trap tracks!
    let focus = mixes.mood_mixes.iter().find(|m| m.id == "mood:deep-focus").expect("deep focus exists");
    assert!(focus.track_count <= 40);
    for &tid in &focus.track_ids {
        let tr = get_track(&pool, tid).unwrap().unwrap();
        assert!(!tr.mood.iter().any(|m| m == "Aggressive"), "Aggressive track leaked into Deep Focus: {:?}", tr.title);
    }

    // Rock (era-sensitive) should split into parent_era:* clusters
    let rock_clusters: Vec<_> = mixes
        .style_mixes
        .iter()
        .filter(|m| m.id.starts_with("parent_era:") && m.filter_value == "Rock")
        .collect();
    assert!(rock_clusters.len() >= 2, "Expected Rock era clusters, got {:?}", mixes.style_mixes.iter().map(|m| &m.id).collect::<Vec<_>>());

    // Electronic (era-tolerant) should NOT be split into parent_era:*
    let elec_splits: Vec<_> = mixes
        .style_mixes
        .iter()
        .filter(|m| m.id.starts_with("parent_era:") && m.filter_value == "Electronic")
        .collect();
    assert!(elec_splits.is_empty(), "Electronic should remain cross-era");
}

#[test]
fn test_save_track_lyrics_offset_and_clear_deletes_sidecar() {
    let pool = setup_test_db("lyrics_clear");
    let dir = env::temp_dir().join(format!("soundscope_lrc_db_{}", rand::random::<u32>()));
    fs::create_dir_all(&dir).unwrap();
    let mp3 = dir.join("song.mp3");
    let lrc = dir.join("song.lrc");
    fs::write(&mp3, b"fake").unwrap();

    let t = ScannedTrack {
        file_path: mp3.to_string_lossy().to_string(),
        file_name: "song.mp3".to_string(),
        title: Some("Song".to_string()),
        library_root: Some(dir.to_string_lossy().to_string()),
        status: "saved".to_string(),
        ..Default::default()
    };
    let tid = upsert_scanned_track(&pool, &t).unwrap();
    let trk = get_track(&pool, tid).unwrap().unwrap();

    // Save online lyrics with +500ms offset
    let saved = save_track_lyrics(
        &pool,
        &trk,
        &LyricsUpdateRequest {
            lrc: Some("[00:10.00]Hello World".to_string()),
            plain: None,
            source_provider: Some("lrclib".to_string()),
            offset_ms: Some(500),
        },
    )
    .unwrap();
    assert!(saved.has_lyrics);
    assert!(saved.synced);
    assert_eq!(saved.offset_ms, 500);
    assert_eq!(saved.source_provider.as_deref(), Some("lrclib"));
    assert_eq!(saved.lines[0].time, Some(10.5));
    assert!(lrc.is_file(), "Sidecar .lrc should be written");

    // Re-read from DB preserves source_provider, raw_lrc, and offset shift
    let fetched = get_track_lyrics(&pool, &trk).unwrap();
    assert_eq!(fetched.offset_ms, 500);
    assert_eq!(fetched.source_provider.as_deref(), Some("lrclib"));
    assert_eq!(fetched.lines[0].time, Some(10.5));

    // Clearing lyrics MUST delete previously written sidecar .lrc!
    let cleared = save_track_lyrics(
        &pool,
        &trk,
        &LyricsUpdateRequest {
            lrc: Some("".to_string()),
            plain: Some("".to_string()),
            source_provider: None,
            offset_ms: None,
        },
    )
    .unwrap();
    assert!(!cleared.has_lyrics);
    assert!(!lrc.exists(), "Sidecar .lrc must be deleted when clearing lyrics");

    let _ = fs::remove_dir_all(&dir);
}

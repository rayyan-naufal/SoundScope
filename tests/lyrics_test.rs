use soundscope::lyrics::{extract_lyrics_for_file, parse_lrc};
use std::env;
use std::fs;

#[test]
fn test_parse_synced_lrc_with_multi_timestamps_and_offset() {
    let raw = r#"
[ti:Midnight Echoes]
[ar:SoundScope]
[offset:500]
[00:10.00][01:02.25]Chorus line
[00:04.50]Opening verse
"#;
    let (synced, lines, plain) = parse_lrc(raw);
    assert!(synced);
    assert_eq!(lines.len(), 3);
    assert_eq!(lines[0].time, Some(5.0)); // 4.5 + 0.5 offset
    assert_eq!(lines[0].text, "Opening verse");
    assert_eq!(lines[1].time, Some(10.5));
    assert_eq!(lines[1].text, "Chorus line");
    assert_eq!(lines[2].time, Some(62.75));
    assert_eq!(lines[2].text, "Chorus line");
    assert!(plain.contains("Opening verse"));
}

#[test]
fn test_parse_plain_unsynced_lyrics() {
    let raw = "[Verse 1]\nLine one\nLine two";
    let (synced, lines, plain) = parse_lrc(raw);
    assert!(!synced);
    assert_eq!(lines.len(), 3);
    assert_eq!(lines[0].time, None);
    assert_eq!(lines[0].text, "[Verse 1]");
    assert_eq!(plain, "[Verse 1]\nLine one\nLine two");
}

#[test]
fn test_sidecar_lrc_extraction() {
    let base = env::temp_dir().join(format!("soundscope_lrc_test_{}", rand::random::<u32>()));
    let mp3 = base.with_extension("mp3");
    let lrc = base.with_extension("lrc");
    fs::write(&mp3, b"fake").unwrap();
    fs::write(&lrc, "[00:02.00]Hello Sidecar\n[00:05.50]Second").unwrap();

    let res = extract_lyrics_for_file(42, mp3.to_str().unwrap());
    assert!(res.has_lyrics);
    assert!(res.synced);
    assert_eq!(res.source, "lrc");
    assert_eq!(res.lines.len(), 2);
    assert_eq!(res.lines[0].time, Some(2.0));
    assert_eq!(res.lines[0].text, "Hello Sidecar");

    let _ = fs::remove_file(&mp3);
    let _ = fs::remove_file(&lrc);
}

#[test]
fn test_real_2020s_uslt_lyrics_extraction() {
    let dir = std::path::Path::new(r"C:\Users\VICTUS 16\Music\2020s");
    if !dir.is_dir() {
        return;
    }
    let mut found_uslt = 0;
    if let Ok(entries) = fs::read_dir(dir) {
        for entry in entries.filter_map(|e| e.ok()) {
            let p = entry.path();
            if p.extension().and_then(|e| e.to_str()).map(|s| s.eq_ignore_ascii_case("mp3")) == Some(true) {
                let res = extract_lyrics_for_file(1, p.to_str().unwrap_or_default());
                if res.has_lyrics && res.source == "uslt" {
                    assert!(!res.plain.is_empty());
                    assert!(!res.lines.is_empty());
                    found_uslt += 1;
                    if found_uslt >= 3 {
                        break;
                    }
                }
            }
        }
    }
    assert!(found_uslt >= 1, "Expected at least one USLT track in 2020s folder");
}

#[test]
fn test_query_normalization_and_lrc_offset() {
    use soundscope::lyrics_providers::{apply_lrc_offset, normalize_search_query};

    let (art, ttl) = normalize_search_query(
        "The Weeknd, Ariana Grande",
        "Save Your Tears (Official Music Video) [feat. Ariana Grande]",
    );
    assert_eq!(art, "The Weeknd");
    assert_eq!(ttl, "Save Your Tears");

    let (art2, ttl2) = normalize_search_query(
        "Queen",
        "Bohemian Rhapsody (Remastered 2011)",
    );
    assert_eq!(art2, "Queen");
    assert_eq!(ttl2, "Bohemian Rhapsody");

    let raw = "[offset:100]\n[00:10.00]Line one\n[00:12.50]Line two";
    let shifted = apply_lrc_offset(raw, -500);
    assert!(shifted.starts_with("[offset:-500]\n"));
    assert!(!shifted.contains("[offset:100]"));
    let (synced, lines, _) = parse_lrc(&shifted);
    assert!(synced);
    assert_eq!(lines[0].time, Some(9.5));
    assert_eq!(lines[1].time, Some(12.0));

    let zeroed = apply_lrc_offset(&shifted, 0);
    assert!(!zeroed.contains("[offset:"));
}

#[test]
fn test_provider_parsers_and_duration_ranking() {
    use base64::engine::general_purpose::STANDARD;
    use base64::Engine;
    use serde_json::json;
    use soundscope::lyrics_providers::{
        parse_kugou_download_json, parse_kugou_search_json, parse_lrclib_search_json,
        parse_lyrics_ovh_json, parse_netease_lyric_json, parse_netease_search_json,
        rank_candidates,
    };

    // LRCLIB parser (synced vs plain, far duration vs close duration)
    let lrclib_json = json!([
        {
            "id": 1,
            "trackName": "Song (Live)",
            "artistName": "Artist",
            "duration": 240.0,
            "syncedLyrics": "[00:01.00]Live line"
        },
        {
            "id": 2,
            "trackName": "Song",
            "artistName": "Artist",
            "duration": 200.4,
            "syncedLyrics": "[00:01.00]Studio line"
        },
        {
            "id": 3,
            "trackName": "Song",
            "artistName": "Artist",
            "duration": 200.0,
            "plainLyrics": "Plain only"
        }
    ]);
    let mut cands = parse_lrclib_search_json(&lrclib_json, Some(200.0));
    assert_eq!(cands.len(), 3);
    rank_candidates(&mut cands, Some(200.0));
    assert_eq!(cands[0].candidate_id, "2", "Close synced match must rank first");
    assert_eq!(cands[0].duration_delta_sec, Some(0.4));
    assert_eq!(cands[1].candidate_id, "1", "Far synced match ranks before plain");
    assert_eq!(cands[2].candidate_id, "3", "Plain ranks last");
    assert!(!cands[2].synced);

    // NetEase cloudsearch/pc + lyric parser
    let ne_search = json!({
        "result": {
            "songs": [
                { "id": 1868553, "name": "Bohemian Rhapsody", "dt": 355195, "ar": [{ "name": "Queen" }], "al": { "name": "A Night At The Opera" } }
            ]
        }
    });
    let ne_cands = parse_netease_search_json(&ne_search, Some(354.0));
    assert_eq!(ne_cands.len(), 1);
    assert_eq!(ne_cands[0].candidate_id, "1868553");
    assert_eq!(ne_cands[0].artist, "Queen");
    assert!((ne_cands[0].duration_sec.unwrap() - 355.2).abs() < 0.1);

    let ne_lyric = json!({ "lrc": { "lyric": "[00:00.13]Is this the real life" } });
    assert_eq!(
        parse_netease_lyric_json(&ne_lyric).as_deref(),
        Some("[00:00.13]Is this the real life")
    );

    // KuGou search + Base64 decoder
    let kg_search = json!({
        "candidates": [
            { "id": "864818271", "accesskey": "ABC123", "song": "Yellow", "singer": "Coldplay", "duration": 269000 }
        ]
    });
    let kg_cands = parse_kugou_search_json(&kg_search, Some(269.0));
    assert_eq!(kg_cands.len(), 1);
    assert_eq!(kg_cands[0].candidate_id, "864818271:ABC123");
    assert_eq!(kg_cands[0].duration_delta_sec, Some(0.0));

    let raw_lrc = "[id:$00000000]\n[00:05.00]Look at the stars";
    let kg_dl = json!({ "content": STANDARD.encode(raw_lrc) });
    let decoded = parse_kugou_download_json(&kg_dl).unwrap();
    assert_eq!(decoded, raw_lrc);
    let (synced, lines, _) = parse_lrc(&decoded);
    assert!(synced);
    assert_eq!(lines.len(), 1);
    assert_eq!(lines[0].text, "Look at the stars");

    // Lyrics.ovh parser
    let ovh = json!({ "lyrics": "Line 1\r\nLine 2\r\n" });
    assert_eq!(parse_lyrics_ovh_json(&ovh).as_deref(), Some("Line 1\nLine 2"));
}

#[test]
fn test_bom_offset_extraction_and_variant_tiebreak() {
    use soundscope::lyrics_providers::{
        apply_lrc_offset, extract_and_strip_lrc_offset, rank_candidates_for_title, LyricsCandidate,
    };

    // UTF-8 BOM + existing offset must be parsed & stripped cleanly
    let bom_lrc = "\u{feff}[offset:1000]\r\n[00:10.00]Hello\r\n[00:12.00]World";
    let (ext_off, body) = extract_and_strip_lrc_offset(bom_lrc);
    assert_eq!(ext_off, 1000);
    assert!(!body.contains("[offset:"));
    assert!(!body.starts_with('\u{feff}'));

    let (synced, lines, _) = parse_lrc(bom_lrc);
    assert!(synced);
    assert_eq!(lines[0].time, Some(11.0));

    let shifted = apply_lrc_offset(bom_lrc, 500);
    assert!(shifted.starts_with("[offset:+500]\n"));
    let (_, s_lines, _) = parse_lrc(&shifted);
    assert_eq!(s_lines[0].time, Some(10.5));

    // Variant tie-break: clean title beats (Paused) at identical Δ=0.0s
    let mut cands = vec![
        LyricsCandidate {
            provider: "lrclib".to_string(),
            candidate_id: "paused".to_string(),
            title: "My Song (Paused)".to_string(),
            artist: "Artist".to_string(),
            album: None,
            duration_sec: Some(200.0),
            duration_delta_sec: None,
            synced: true,
            preview: String::new(),
        },
        LyricsCandidate {
            provider: "lrclib".to_string(),
            candidate_id: "clean".to_string(),
            title: "My Song".to_string(),
            artist: "Artist".to_string(),
            album: None,
            duration_sec: Some(200.0),
            duration_delta_sec: None,
            synced: true,
            preview: String::new(),
        },
    ];
    rank_candidates_for_title(&mut cands, Some(200.0), "My Song");
    assert_eq!(cands[0].candidate_id, "clean");

    // If user's target track itself says (Slowed), don't penalize (Slowed)
    let mut slowed = vec![
        LyricsCandidate {
            provider: "lrclib".to_string(),
            candidate_id: "slow".to_string(),
            title: "My Song (Slowed)".to_string(),
            artist: "Artist".to_string(),
            album: None,
            duration_sec: Some(220.0),
            duration_delta_sec: None,
            synced: true,
            preview: String::new(),
        },
        LyricsCandidate {
            provider: "lrclib".to_string(),
            candidate_id: "orig".to_string(),
            title: "My Song".to_string(),
            artist: "Artist".to_string(),
            album: None,
            duration_sec: Some(220.0),
            duration_delta_sec: None,
            synced: true,
            preview: String::new(),
        },
    ];
    rank_candidates_for_title(&mut slowed, Some(220.0), "My Song (Slowed)");
    assert_eq!(slowed[0].candidate_id, "slow");
}

#[test]
fn test_candidate_title_bom_and_mojibake_stripped() {
    use serde_json::json;
    use soundscope::lyrics_providers::{
        parse_kugou_search_json, parse_lrclib_search_json, parse_netease_search_json,
    };

    let lrclib_json = json!([
        {
            "id": 10,
            "trackName": "\u{feff}BOM Track",
            "artistName": "ï»¿BOM Artist",
            "albumName": "\u{feff}BOM Album",
            "duration": 200.0,
            "syncedLyrics": "[00:01.00]Line"
        },
        {
            "id": 11,
            "trackName": "ï»¿Mojibake Track",
            "artistName": "\u{feff}Artist Two",
            "albumName": "ï»¿Album Two",
            "duration": 200.0,
            "syncedLyrics": "[00:01.00]Line"
        }
    ]);
    let lc = parse_lrclib_search_json(&lrclib_json, Some(200.0));
    assert_eq!(lc[0].title, "BOM Track");
    assert_eq!(lc[0].artist, "BOM Artist");
    assert_eq!(lc[0].album.as_deref(), Some("BOM Album"));
    assert_eq!(lc[1].title, "Mojibake Track");
    assert_eq!(lc[1].artist, "Artist Two");
    assert_eq!(lc[1].album.as_deref(), Some("Album Two"));

    let ne_json = json!({
        "result": {
            "songs": [
                { "id": 1, "name": "\u{feff}NE Song", "dt": 180000, "ar": [{ "name": "ï»¿NE Art" }], "al": { "name": "\u{feff}NE Alb" } }
            ]
        }
    });
    let nc = parse_netease_search_json(&ne_json, Some(180.0));
    assert_eq!(nc[0].title, "NE Song");
    assert_eq!(nc[0].artist, "NE Art");
    assert_eq!(nc[0].album.as_deref(), Some("NE Alb"));

    let kg_json = json!({
        "candidates": [
            { "id": "1", "accesskey": "A", "song": "ï»¿KG Song", "singer": "\u{feff}KG Art", "duration": 180000 }
        ]
    });
    let kc = parse_kugou_search_json(&kg_json, Some(180.0));
    assert_eq!(kc[0].title, "KG Song");
    assert_eq!(kc[0].artist, "KG Art");
}

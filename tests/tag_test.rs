use soundscope::config::load_settings;
use soundscope::models::Track;
use soundscope::tag_reader::{extract_cover_bytes, parse_filename_fallback, read_audio_file};
use soundscope::tag_writer::write_tags_to_file;
use std::env;
use std::fs;
use std::path::Path;

#[test]
fn test_filename_fallback() {
    let (artist, title) = parse_filename_fallback("01 - Linkin Park - Numb.mp3");
    assert_eq!(artist, Some("Linkin Park".to_string()));
    assert_eq!(title, "Numb");

    let (artist2, title2) = parse_filename_fallback("Queen - Bohemian Rhapsody.flac");
    assert_eq!(artist2, Some("Queen".to_string()));
    assert_eq!(title2, "Bohemian Rhapsody");

    let (artist3, title3) = parse_filename_fallback("SimpleTrackName.mp3");
    assert_eq!(artist3, None);
    assert_eq!(title3, "SimpleTrackName");
}

#[test]
fn test_read_and_write_real_audio() {
    let sample_dir = Path::new(r"C:\Users\VICTUS 16\Music\tagger test");
    if !sample_dir.exists() {
        return; // Skip if directory not present on this machine
    }

    let mut sample_file = None;
    if let Ok(entries) = fs::read_dir(sample_dir) {
        for entry in entries.filter_map(|e| e.ok()) {
            let p = entry.path();
            if p.extension().map(|e| e.to_string_lossy().to_lowercase()) == Some("mp3".to_string())
            {
                sample_file = Some(p);
                break;
            }
        }
    }

    let original_path = match sample_file {
        Some(p) => p,
        None => return,
    };

    // Test tag reader
    let scanned = read_audio_file(&original_path).expect("read_audio_file failed");
    assert!(!scanned.file_name.is_empty());
    assert!(scanned.duration > 0.0);
    assert!(scanned.title.is_some());
    assert!(scanned.artist.is_some());
    assert!(scanned.codec.is_some());

    // Test cover extraction if file has cover
    if scanned.has_cover == 1 {
        let cover = extract_cover_bytes(&scanned.file_path);
        assert!(cover.is_some());
        let (bytes, mime) = cover.unwrap();
        assert!(!bytes.is_empty());
        assert!(mime.starts_with("image/"));
    }

    // Test tag writer on temporary copy
    let temp_copy = env::temp_dir().join(format!("soundscope_test_tag_{}", scanned.file_name));
    fs::copy(&original_path, &temp_copy).expect("copy audio file to temp");

    let track_to_write = Track {
        id: 999,
        file_path: temp_copy.to_string_lossy().to_string(),
        file_name: scanned.file_name.clone(),
        file_size: scanned.file_size,
        duration: scanned.duration,
        title: Some("SoundScope Test Title".to_string()),
        artist: Some("SoundScope Test Artist".to_string()),
        album: Some("SoundScope Test Album".to_string()),
        release_year: Some(2025),
        decade: Some("2020s".to_string()),
        parent_genre: Some("Electronic".to_string()),
        genre: Some("Synthwave".to_string()),
        sub_genre: Some("Darksynth".to_string()),
        styles: vec!["Synthwave".to_string(), "Darksynth".to_string()],
        mood: vec!["Dark".to_string(), "Energetic".to_string()],
        tags: vec![
            "2020s".to_string(),
            "Electronic".to_string(),
            "Synthwave".to_string(),
        ],
        tempo: Some("Fast (~130 BPM)".to_string()),
        status: "saved".to_string(),
        has_cover: scanned.has_cover,
        ai_notes: Some("Unit test write".to_string()),
        is_liked: 1,
        ..Default::default()
    };

    let settings = load_settings();
    let write_res = write_tags_to_file(&track_to_write.file_path, &track_to_write, &settings);
    assert!(
        write_res.is_ok(),
        "write_tags_to_file returned error: {:?}",
        write_res
    );

    let write_res2 = write_tags_to_file(&track_to_write.file_path, &track_to_write, &settings);
    assert!(
        write_res2.is_ok(),
        "second write_tags_to_file returned error: {:?}",
        write_res2
    );

    let read_back = read_audio_file(&temp_copy).expect("read back written audio file");
    assert_eq!(read_back.title, Some("SoundScope Test Title".to_string()));
    assert_eq!(read_back.artist, Some("SoundScope Test Artist".to_string()));
    assert_eq!(read_back.album, Some("SoundScope Test Album".to_string()));
    assert_eq!(read_back.release_year, Some(2025));

    let _ = fs::remove_file(&temp_copy);
}

use crate::lyrics::tag_or_sidecar_has_lyrics;
use crate::taxonomy::{infer_mood_from_genre, infer_parent_from_genre, infer_tempo};
use lofty::file::{AudioFile, FileType};
use lofty::prelude::*;
use lofty::probe::Probe;
use lofty::tag::ItemKey;
use regex::Regex;
use std::collections::HashSet;
use std::fs;
use std::path::Path;
use std::sync::LazyLock;
use std::time::UNIX_EPOCH;
use walkdir::WalkDir;

pub const SUPPORTED_EXTENSIONS: &[&str] = &[
    "mp3", "flac", "m4a", "mp4", "aac", "ogg", "opus", "wav", "webm",
];

static RE_FILENAME_NUM: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"^[0-9]+[\s.\-_]+").unwrap());
static RE_YEAR: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\b(19\d{2}|20\d{2})\b").unwrap());
static RE_RG_DB: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"([+-]?\d+(?:\.\d+)?)").unwrap());

#[derive(Debug, Clone, Default)]
pub struct ScannedTrack {
    pub file_path: String,
    pub file_name: String,
    pub file_size: i64,
    pub duration: f64,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub track_number: Option<i32>,
    pub disc_number: Option<i32>,
    pub release_year: Option<i32>,
    pub decade: Option<String>,
    pub parent_genre: Option<String>,
    pub genre: Option<String>,
    pub sub_genre: Option<String>,
    pub mood: Vec<String>,
    pub tempo: Option<String>,
    pub tags: Vec<String>,
    pub status: String,
    pub has_cover: i32,
    pub bitrate: Option<i32>,
    pub sample_rate: Option<i32>,
    pub codec: Option<String>,
    pub has_lyrics: i32,
    pub replaygain_db: Option<f64>,
    pub cover_v: Option<String>,
    pub library_root: Option<String>,
}

#[derive(Debug, Clone, Default)]
pub struct TechMetadata {
    pub album_artist: Option<String>,
    pub track_number: Option<i32>,
    pub disc_number: Option<i32>,
    pub bitrate: Option<i32>,
    pub sample_rate: Option<i32>,
    pub codec: Option<String>,
    pub has_lyrics: i32,
    pub replaygain_db: Option<f64>,
    pub cover_v: Option<String>,
    pub has_cover: i32,
}

pub fn parse_filename_fallback(filename: &str) -> (Option<String>, String) {
    let stem = Path::new(filename)
        .file_stem()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| filename.to_string());

    let cleaned_stem = RE_FILENAME_NUM.replace(&stem, "").to_string();

    if let Some((artist, title)) = cleaned_stem.split_once(" - ") {
        let a = artist.trim().to_string();
        let t = title.trim().to_string();
        if !a.is_empty() && !t.is_empty() {
            return (Some(a), t);
        }
    }

    (None, cleaned_stem)
}

fn compute_decade(year: Option<i32>) -> Option<String> {
    match year {
        Some(y) if (1900..=2099).contains(&y) => Some(format!("{}s", (y / 10) * 10)),
        _ => None,
    }
}

pub fn compute_cover_v(file_path: &str, file_size: i64, mtime_secs: u64) -> String {
    // Fast deterministic FNV-1a 64-bit hash rendered as compact hex
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in file_path.as_bytes() {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    for b in file_size.to_le_bytes() {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    for b in mtime_secs.to_le_bytes() {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    format!("{:012x}", hash & 0xffff_ffff_ffff)
}

fn file_type_to_codec(ft: FileType, ext: &str) -> String {
    match ft {
        FileType::Mpeg => "MP3".to_string(),
        FileType::Flac => "FLAC".to_string(),
        FileType::Mp4 => "M4A".to_string(),
        FileType::Aac => "AAC".to_string(),
        FileType::Opus => "OPUS".to_string(),
        FileType::Vorbis => "OGG".to_string(),
        FileType::Wav => "WAV".to_string(),
        _ => ext.to_uppercase(),
    }
}

fn parse_replaygain_db(tag: &lofty::tag::Tag) -> Option<f64> {
    if let Some(s) = tag.get_string(ItemKey::ReplayGainTrackGain) {
        if let Some(cap) = RE_RG_DB.captures(s) {
            if let Ok(v) = cap[1].parse::<f64>() {
                if v.is_finite() && (-30.0..=30.0).contains(&v) {
                    return Some((v * 100.0).round() / 100.0);
                }
            }
        }
    }
    None
}

pub fn read_tech_metadata(file_path: &Path) -> Option<TechMetadata> {
    if !file_path.is_file() {
        return None;
    }
    let meta = fs::metadata(file_path).ok()?;
    let file_size = meta.len() as i64;
    let mtime_secs = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0);

    let ext = file_path
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_lowercase())
        .unwrap_or_default();

    let mut tech = TechMetadata {
        codec: if ext.is_empty() {
            None
        } else {
            Some(ext.to_uppercase())
        },
        ..Default::default()
    };

    if let Ok(tagged_file) = Probe::open(file_path).and_then(|p| p.read()) {
        let props = tagged_file.properties();
        tech.bitrate = props.audio_bitrate().map(|b| b as i32);
        tech.sample_rate = props.sample_rate().map(|s| s as i32);
        tech.codec = Some(file_type_to_codec(tagged_file.file_type(), &ext));

        if let Some(t) = tagged_file.primary_tag().or_else(|| tagged_file.first_tag()) {
            tech.album_artist = t
                .get_string(ItemKey::AlbumArtist)
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            tech.track_number = t.track().map(|n| n as i32);
            tech.disc_number = t.disk().map(|n| n as i32);
            tech.replaygain_db = parse_replaygain_db(t);
            if !t.pictures().is_empty() {
                tech.has_cover = 1;
            }
        }

        if tech.has_cover == 0 {
            for other_tag in tagged_file.tags() {
                if !other_tag.pictures().is_empty() {
                    tech.has_cover = 1;
                    break;
                }
            }
        }

        if tag_or_sidecar_has_lyrics(file_path, Some(&tagged_file)) {
            tech.has_lyrics = 1;
        }
    } else if tag_or_sidecar_has_lyrics(file_path, None) {
        tech.has_lyrics = 1;
    }

    if tech.has_cover == 1 {
        let abs_str = file_path.to_string_lossy();
        tech.cover_v = Some(compute_cover_v(&abs_str, file_size, mtime_secs));
    }

    Some(tech)
}

pub fn read_audio_file(file_path: &Path) -> Option<ScannedTrack> {
    if !file_path.exists() || !file_path.is_file() {
        return None;
    }

    let ext = file_path
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_lowercase())?;

    if !SUPPORTED_EXTENSIONS.contains(&ext.as_str()) {
        return None;
    }

    let fs_meta = fs::metadata(file_path).ok();
    let file_size = fs_meta.as_ref().map(|m| m.len() as i64).unwrap_or(0);
    let mtime_secs = fs_meta
        .as_ref()
        .and_then(|m| m.modified().ok())
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0);

    let mut duration = 0.0f64;
    let mut title: Option<String> = None;
    let mut artist: Option<String> = None;
    let mut album: Option<String> = None;
    let mut album_artist: Option<String> = None;
    let mut track_number: Option<i32> = None;
    let mut disc_number: Option<i32> = None;
    let mut release_year: Option<i32> = None;
    let mut parent_genre: Option<String> = None;
    let mut genre: Option<String> = None;
    let mut sub_genre: Option<String> = None;
    let mut tempo: Option<String> = None;
    let mut bpm_val: Option<f64> = None;
    let mut has_cover = 0;
    let mut bitrate: Option<i32> = None;
    let mut sample_rate: Option<i32> = None;
    let mut codec: Option<String> = Some(ext.to_uppercase());
    let mut has_lyrics = 0;
    let mut replaygain_db: Option<f64> = None;

    if let Ok(tagged_file) = Probe::open(file_path).and_then(|p| p.read()) {
        let props = tagged_file.properties();
        duration = (props.duration().as_secs_f64() * 10.0).round() / 10.0;
        bitrate = props.audio_bitrate().map(|b| b as i32);
        sample_rate = props.sample_rate().map(|s| s as i32);
        codec = Some(file_type_to_codec(tagged_file.file_type(), &ext));

        let tag = tagged_file.primary_tag().or_else(|| tagged_file.first_tag());
        if let Some(t) = tag {
            title = t
                .title()
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            artist = t
                .artist()
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            album = t
                .album()
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            album_artist = t
                .get_string(ItemKey::AlbumArtist)
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            track_number = t.track().map(|n| n as i32);
            disc_number = t.disk().map(|n| n as i32);
            replaygain_db = parse_replaygain_db(t);

            release_year = t.date().map(|d| d.year as i32).or_else(|| {
                let yr_str = t
                    .get_string(ItemKey::RecordingDate)
                    .or_else(|| t.get_string(ItemKey::Year))?;
                let cap = RE_YEAR.captures(yr_str)?;
                cap.get(1)?.as_str().parse::<i32>().ok()
            });

            if let Some(g_str) = t.genre().map(|s| s.to_string()) {
                if g_str.contains(';') {
                    let parts: Vec<&str> = g_str
                        .split(';')
                        .map(|p| p.trim())
                        .filter(|p| !p.is_empty())
                        .collect();
                    if parts.len() >= 3 {
                        parent_genre = Some(parts[0].to_string());
                        genre = Some(parts[1].to_string());
                        sub_genre = Some(parts[2].to_string());
                    } else if parts.len() == 2 {
                        parent_genre = Some(parts[0].to_string());
                        genre = Some(parts[1].to_string());
                    } else if !parts.is_empty() {
                        genre = Some(parts[0].to_string());
                    }
                } else if !g_str.trim().is_empty() {
                    genre = Some(g_str.trim().to_string());
                }
            }

            // Check custom tags & items
            for item in t.items() {
                if item.key() == ItemKey::Bpm {
                    if let Some(bpm) = item.value().text() {
                        if let Ok(parsed) = bpm.trim().parse::<f64>() {
                            bpm_val = Some(parsed);
                        }
                        if tempo.is_none() {
                            tempo = Some(format!("~{} BPM", bpm.trim()));
                        }
                    }
                    continue;
                }
                let key_repr = format!("{:?}", item.key()).to_uppercase();
                let desc_repr = item.description().to_uppercase();

                if key_repr.contains("PARENT_GENRE") || desc_repr.contains("PARENT_GENRE") {
                    if let Some(val) = item.value().text() {
                        let clean = val.trim();
                        if !clean.is_empty() {
                            parent_genre = Some(clean.to_string());
                        }
                    }
                } else if key_repr.contains("SUBGENRE")
                    || desc_repr.contains("SUBGENRE")
                    || desc_repr.contains("SUB_GENRE")
                {
                    if let Some(val) = item.value().text() {
                        let clean = val.trim();
                        if !clean.is_empty() {
                            sub_genre = Some(clean.to_string());
                        }
                    }
                } else if key_repr.contains("TEMPO")
                    || key_repr.contains("PACE")
                    || desc_repr.contains("TEMPO")
                    || desc_repr.contains("PACE")
                {
                    if let Some(val) = item.value().text() {
                        let clean = val.trim();
                        if !clean.is_empty() {
                            tempo = Some(clean.to_string());
                        }
                    }
                }
            }

            if !t.pictures().is_empty() {
                has_cover = 1;
            }
        }

        if has_cover == 0 {
            for other_tag in tagged_file.tags() {
                if !other_tag.pictures().is_empty() {
                    has_cover = 1;
                    break;
                }
            }
        }

        if tag_or_sidecar_has_lyrics(file_path, Some(&tagged_file)) {
            has_lyrics = 1;
        }
    } else if tag_or_sidecar_has_lyrics(file_path, None) {
        has_lyrics = 1;
    }

    let file_name = file_path
        .file_name()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| "unknown.mp3".to_string());

    if title.is_none() || artist.is_none() {
        let (fb_artist, fb_title) = parse_filename_fallback(&file_name);
        if title.is_none() {
            title = Some(fb_title);
        }
        if artist.is_none() {
            artist = fb_artist;
        }
    }

    let decade = compute_decade(release_year);

    let had_explicit_parent = parent_genre.is_some();
    if parent_genre.is_none() {
        parent_genre = infer_parent_from_genre(genre.as_deref());
    }

    let inferred_mood = if parent_genre.is_some() || genre.is_some() {
        infer_mood_from_genre(genre.as_deref(), parent_genre.as_deref())
    } else {
        Vec::new()
    };

    let final_tempo = if tempo.is_some() || bpm_val.is_some() || genre.is_some() || parent_genre.is_some() {
        Some(infer_tempo(
            genre.as_deref(),
            parent_genre.as_deref(),
            bpm_val,
            tempo.as_deref(),
        ))
    } else {
        None
    };

    let status = if had_explicit_parent {
        "saved".to_string()
    } else {
        "unprocessed".to_string()
    };

    let tags = crate::taxonomy::format_track_tags(
        parent_genre.as_deref(),
        genre.as_deref(),
        sub_genre.as_deref(),
        decade.as_deref(),
        None,
        None,
        Some(&inferred_mood),
    );

    let abs_path = fs::canonicalize(file_path)
        .unwrap_or_else(|_| file_path.to_path_buf())
        .to_string_lossy()
        .to_string()
        .replace("\\\\?\\", "");

    let cover_v = if has_cover == 1 {
        Some(compute_cover_v(&abs_path, file_size, mtime_secs))
    } else {
        None
    };

    Some(ScannedTrack {
        file_path: abs_path,
        file_name,
        file_size,
        duration,
        title,
        artist,
        album,
        album_artist,
        track_number,
        disc_number,
        release_year,
        decade,
        parent_genre,
        genre,
        sub_genre,
        mood: inferred_mood,
        tempo: final_tempo,
        tags,
        status,
        has_cover,
        bitrate,
        sample_rate,
        codec,
        has_lyrics,
        replaygain_db,
        cover_v,
        library_root: None,
    })
}

pub fn scan_directory(dir_path: &str) -> Vec<ScannedTrack> {
    let p = Path::new(dir_path);
    if !p.exists() || !p.is_dir() {
        return Vec::new();
    }

    let canon_root = fs::canonicalize(p)
        .unwrap_or_else(|_| p.to_path_buf())
        .to_string_lossy()
        .to_string()
        .replace("\\\\?\\", "");

    let mut results = Vec::new();
    let ext_set: HashSet<&str> = SUPPORTED_EXTENSIONS.iter().copied().collect();

    for entry in WalkDir::new(p).into_iter().filter_map(|e| e.ok()) {
        if entry.file_type().is_file() {
            let path = entry.path();
            if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
                if ext_set.contains(ext.to_lowercase().as_str()) {
                    if let Some(mut track) = read_audio_file(path) {
                        track.library_root = Some(canon_root.clone());
                        results.push(track);
                    }
                }
            }
        }
    }

    results
}

pub fn extract_cover_bytes(file_path: &str) -> Option<(Vec<u8>, String)> {
    let p = Path::new(file_path);
    if !p.exists() {
        return None;
    }

    let tagged_file = Probe::open(p).and_then(|pr| pr.read()).ok()?;

    let check_tag = |tag: &lofty::tag::Tag| -> Option<(Vec<u8>, String)> {
        for pic in tag.pictures() {
            let data = pic.data().to_vec();
            if data.is_empty() {
                continue;
            }
            let mime = if let Some(m) = pic.mime_type() {
                m.as_str().to_string()
            } else if data.starts_with(b"\x89PNG") {
                "image/png".to_string()
            } else if data.starts_with(b"RIFF") && data.len() > 12 && &data[8..12] == b"WEBP" {
                "image/webp".to_string()
            } else {
                "image/jpeg".to_string()
            };
            return Some((data, mime));
        }
        None
    };

    if let Some(tag) = tagged_file.primary_tag().or_else(|| tagged_file.first_tag()) {
        if let Some(result) = check_tag(tag) {
            return Some(result);
        }
    }

    for tag in tagged_file.tags() {
        if let Some(result) = check_tag(tag) {
            return Some(result);
        }
    }

    None
}

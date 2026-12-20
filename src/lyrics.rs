use lofty::config::ParseOptions;
use lofty::id3::v2::{Frame, FrameFlags, SynchronizedTextFrame, TimestampFormat};
use lofty::mpeg::MpegFile;
use lofty::prelude::*;
use lofty::probe::Probe;
use lofty::tag::ItemKey;
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::LazyLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct LyricsLine {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub time: Option<f64>,
    pub text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricsResponse {
    pub track_id: i64,
    pub has_lyrics: bool,
    pub synced: bool,
    pub source: String,
    pub lines: Vec<LyricsLine>,
    pub plain: String,
    #[serde(default)]
    pub offset_ms: i32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub source_provider: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub raw_lrc: Option<String>,
}

static RE_LRC_TS: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]").unwrap());
static RE_LRC_META: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)^\s*\[(ar|ti|al|by|re|ve|length|tool|au|id|total|sign|hash):.*\]\s*$")
        .unwrap()
});
static RE_LRC_OFFSET: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)^\s*\[offset:\s*([+-]?\d+)\s*\]\s*$").unwrap());

/// Parses raw lyrics text (either LRC synced or plain text).
/// Returns `(is_synced, lines, plain_text)`.
pub fn parse_lrc(raw: &str) -> (bool, Vec<LyricsLine>, String) {
    let normalized = raw
        .trim_start_matches('\u{feff}')
        .replace("\r\n", "\n")
        .replace('\r', "\n");
    let trimmed = normalized.trim();
    if trimmed.is_empty() {
        return (false, Vec::new(), String::new());
    }

    let mut offset_sec: f64 = 0.0;
    let mut synced_lines: Vec<LyricsLine> = Vec::new();
    let mut plain_parts: Vec<String> = Vec::new();

    for raw_line in trimmed.lines() {
        if let Some(cap) = RE_LRC_OFFSET.captures(raw_line) {
            if let Some(m) = cap.get(1) {
                if let Ok(ms) = m.as_str().parse::<f64>() {
                    offset_sec = ms / 1000.0;
                }
            }
            continue;
        }
        if RE_LRC_META.is_match(raw_line) {
            continue;
        }

        let matches: Vec<_> = RE_LRC_TS.captures_iter(raw_line).collect();
        if !matches.is_empty() {
            let text_only = RE_LRC_TS.replace_all(raw_line, "").trim().to_string();
            for cap in matches {
                let mins: f64 = cap
                    .get(1)
                    .and_then(|m| m.as_str().parse().ok())
                    .unwrap_or(0.0);
                let secs: f64 = cap
                    .get(2)
                    .and_then(|m| m.as_str().parse().ok())
                    .unwrap_or(0.0);
                let frac: f64 = match cap.get(3).map(|m| m.as_str()) {
                    Some(f) if f.len() == 1 => f.parse::<f64>().unwrap_or(0.0) / 10.0,
                    Some(f) if f.len() == 2 => f.parse::<f64>().unwrap_or(0.0) / 100.0,
                    Some(f) => f.parse::<f64>().unwrap_or(0.0) / 1000.0,
                    None => 0.0,
                };
                let t = (mins * 60.0 + secs + frac + offset_sec).max(0.0);
                let rounded = (t * 1000.0).round() / 1000.0;
                synced_lines.push(LyricsLine {
                    time: Some(rounded),
                    text: text_only.clone(),
                });
            }
        } else {
            plain_parts.push(raw_line.trim_end().to_string());
        }
    }

    if !synced_lines.is_empty() {
        synced_lines.sort_by(|a, b| {
            a.time
                .unwrap_or(0.0)
                .partial_cmp(&b.time.unwrap_or(0.0))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        let plain = synced_lines
            .iter()
            .map(|l| l.text.as_str())
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join("\n");
        return (true, synced_lines, plain);
    }

    let lines: Vec<LyricsLine> = trimmed
        .lines()
        .map(|l| LyricsLine {
            time: None,
            text: l.trim_end().to_string(),
        })
        .collect();
    (false, lines, trimmed.to_string())
}

pub fn sidecar_lrc_path(audio_file_path: &str) -> PathBuf {
    let p = Path::new(audio_file_path);
    p.with_extension("lrc")
}

pub fn save_sidecar_lrc(audio_file_path: &str, content: &str) -> Result<PathBuf, String> {
    let audio_path = Path::new(audio_file_path);
    let parent = audio_path
        .parent()
        .ok_or_else(|| "Invalid audio path".to_string())?;
    if !parent.exists() {
        return Err("Audio directory does not exist on disk".to_string());
    }
    let lrc_path = sidecar_lrc_path(audio_file_path);
    fs::write(&lrc_path, content).map_err(|e| format!("Failed writing .lrc file: {}", e))?;
    Ok(lrc_path)
}

pub fn delete_sidecar_lrc(audio_file_path: &str) -> Result<bool, String> {
    let lrc_path = sidecar_lrc_path(audio_file_path);
    if lrc_path.is_file() {
        fs::remove_file(&lrc_path)
            .map_err(|e| format!("Failed removing .lrc file: {}", e))?;
        return Ok(true);
    }
    Ok(false)
}

fn extract_sylt_from_file(file_path: &Path) -> Option<Vec<LyricsLine>> {
    let ext = file_path
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_lowercase())
        .unwrap_or_default();
    if ext != "mp3" {
        return None;
    }
    let mut f = fs::File::open(file_path).ok()?;
    let mpeg = MpegFile::read_from(&mut f, ParseOptions::new()).ok()?;
    let id3v2 = mpeg.id3v2()?;
    for frame in id3v2 {
        if let Frame::Binary(bin) = frame {
            if bin.id().as_str().eq_ignore_ascii_case("SYLT") {
                if let Ok(sf) = SynchronizedTextFrame::parse(&bin.data, FrameFlags::default()) {
                    if sf.timestamp_format == TimestampFormat::MS && !sf.content.is_empty() {
                        let mut lines: Vec<LyricsLine> = sf
                            .content
                            .into_iter()
                            .map(|(ms, text)| LyricsLine {
                                time: Some((ms as f64) / 1000.0),
                                text: text.trim().to_string(),
                            })
                            .filter(|l| !l.text.is_empty())
                            .collect();
                        lines.sort_by(|a, b| {
                            a.time
                                .unwrap_or(0.0)
                                .partial_cmp(&b.time.unwrap_or(0.0))
                                .unwrap_or(std::cmp::Ordering::Equal)
                        });
                        if !lines.is_empty() {
                            return Some(lines);
                        }
                    }
                }
            }
        }
    }
    None
}

fn extract_uslt_from_tag(tag: &lofty::tag::Tag) -> Option<String> {
    for key in [ItemKey::Lyrics, ItemKey::UnsyncLyrics] {
        if let Some(val) = tag.get_string(key) {
            let trimmed = val.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    for item in tag.items() {
        if matches!(item.key(), ItemKey::Lyrics | ItemKey::UnsyncLyrics) {
            if let Some(text) = item.value().text() {
                let trimmed = text.trim();
                if !trimmed.is_empty() {
                    return Some(trimmed.to_string());
                }
            }
        }
    }
    None
}

/// Fast check whether an already-parsed lofty TaggedFile or sidecar .lrc contains lyrics.
pub fn tag_or_sidecar_has_lyrics(file_path: &Path, tagged_file: Option<&lofty::file::TaggedFile>) -> bool {
    if file_path.with_extension("lrc").is_file() {
        return true;
    }
    if let Some(tf) = tagged_file {
        for tag in tf.tags() {
            if extract_uslt_from_tag(tag).is_some() {
                return true;
            }
        }
    }
    extract_sylt_from_file(file_path).is_some()
}

/// Resolves lyrics from sidecar `.lrc`, embedded `SYLT`, or embedded `USLT`/Vorbis/MP4 tags.
pub fn extract_lyrics_for_file(track_id: i64, file_path: &str) -> LyricsResponse {
    // 1. Sidecar .lrc file
    let lrc_path = sidecar_lrc_path(file_path);
    if lrc_path.is_file() {
        if let Ok(content) = fs::read_to_string(&lrc_path) {
            let (synced, lines, plain) = parse_lrc(&content);
            if !lines.is_empty() || !plain.is_empty() {
                return LyricsResponse {
                    track_id,
                    has_lyrics: true,
                    synced,
                    source: "lrc".to_string(),
                    lines,
                    plain,
                    offset_ms: 0,
                    source_provider: Some("local".to_string()),
                    raw_lrc: Some(content),
                };
            }
        }
    }

    // 2. Embedded audio tags (SYLT -> USLT / LYRICS / ©lyr)
    let p = Path::new(file_path);
    if p.is_file() {
        if let Some(lines) = extract_sylt_from_file(p) {
            let plain = lines
                .iter()
                .map(|l| l.text.as_str())
                .collect::<Vec<_>>()
                .join("\n");
            return LyricsResponse {
                track_id,
                has_lyrics: true,
                synced: true,
                source: "sylt".to_string(),
                lines,
                plain,
                offset_ms: 0,
                source_provider: Some("local".to_string()),
                raw_lrc: None,
            };
        }

        if let Ok(tagged_file) = Probe::open(p).and_then(|pr| pr.read()) {
            // Check USLT / LYRICS / ©lyr (auto-detecting embedded LRC timestamps!)
            if let Some(primary) = tagged_file.primary_tag().or_else(|| tagged_file.first_tag()) {
                if let Some(raw) = extract_uslt_from_tag(primary) {
                    let (synced, lines, plain) = parse_lrc(&raw);
                    return LyricsResponse {
                        track_id,
                        has_lyrics: true,
                        synced,
                        source: "uslt".to_string(),
                        lines,
                        plain,
                        offset_ms: 0,
                        source_provider: Some("local".to_string()),
                        raw_lrc: Some(raw),
                    };
                }
            }
            for tag in tagged_file.tags() {
                if let Some(raw) = extract_uslt_from_tag(tag) {
                    let (synced, lines, plain) = parse_lrc(&raw);
                    return LyricsResponse {
                        track_id,
                        has_lyrics: true,
                        synced,
                        source: "uslt".to_string(),
                        lines,
                        plain,
                        offset_ms: 0,
                        source_provider: Some("local".to_string()),
                        raw_lrc: Some(raw),
                    };
                }
            }
        }
    }

    LyricsResponse {
        track_id,
        has_lyrics: false,
        synced: false,
        source: "none".to_string(),
        lines: Vec::new(),
        plain: String::new(),
        offset_ms: 0,
        source_provider: None,
        raw_lrc: None,
    }
}

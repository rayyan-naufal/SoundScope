use crate::lyrics::{parse_lrc, LyricsLine};
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use base64::Engine;
use regex::Regex;
use reqwest::header::{HeaderMap, HeaderValue, REFERER, RETRY_AFTER, USER_AGENT};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::sync::LazyLock;
use std::time::Duration;

pub const SOUND_SCOPE_UA: &str = "SoundScope v2.0.0 (https://github.com/rayyan-naufal/SoundScope)";
pub const BROWSER_UA: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

pub const ALLOWED_PROVIDERS: &[&str] = &["local", "lrclib", "netease", "kugou", "lyrics_ovh"];

static LYRICS_CLIENT: LazyLock<Client> = LazyLock::new(|| {
    Client::builder()
        .timeout(Duration::from_secs(10))
        .connect_timeout(Duration::from_secs(6))
        .build()
        .expect("Failed to build reqwest client for lyrics providers")
});

static RE_TITLE_NOISE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(
        r"(?i)\s*[\(\[]\s*(?:official(?:\s+music)?\s+(?:video|audio)|lyric(?:s)?(?:\s+video)?|visualizer|audio|video|hd|4k|hq|explicit|clean|remaster(?:ed)?(?:\s+\d{4})?|mono|stereo|radio\s+edit|album\s+version|single\s+version)\s*[\)\]]",
    )
    .unwrap()
});
static RE_FEAT_PAREN: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\s*[\(\[]\s*(?:feat\.?|ft\.?|featuring|with)\s+[^\)\]]+[\)\]]").unwrap()
});
static RE_FEAT_INLINE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\s+(?:feat\.?|ft\.?|featuring)\s+.*$").unwrap());
static RE_MULTI_SPACE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\s+").unwrap());
static RE_LRC_OFFSET_LINE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?im)^\s*\[offset:\s*([+-]?\d+)\s*\]\s*$").unwrap());
static RE_VARIANT_NOISE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)[\(\[]\s*(?:paused|slowed|sped\s*up|speed\s*up|nightcore|karaoke|instrumental|8d|reverb|bass\s*boosted)\b").unwrap()
});

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricsCandidate {
    pub provider: String,
    pub candidate_id: String,
    pub title: String,
    pub artist: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub album: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub duration_sec: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub duration_delta_sec: Option<f64>,
    pub synced: bool,
    pub preview: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProviderError {
    pub provider: String,
    pub message: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub retry_after: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricsSearchResponse {
    pub track_id: i64,
    pub query: String,
    pub provider: String,
    pub candidates: Vec<LyricsCandidate>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub errors: Vec<ProviderError>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnlineLyricsFetchResponse {
    pub track_id: i64,
    pub provider: String,
    pub candidate_id: String,
    pub has_lyrics: bool,
    pub synced: bool,
    pub source: String,
    pub source_provider: String,
    pub offset_ms: i32,
    pub raw_lrc: String,
    pub lines: Vec<LyricsLine>,
    pub plain: String,
}

pub fn normalize_provider_name(raw: Option<&str>) -> String {
    match raw
        .map(|s| s.trim().to_lowercase().replace('-', "_"))
        .as_deref()
    {
        Some("netease") | Some("netease_cloud") | Some("163") => "netease".to_string(),
        Some("kugou") => "kugou".to_string(),
        Some("lyrics_ovh") | Some("lyricsovh") | Some("ovh") => "lyrics_ovh".to_string(),
        Some("local") => "local".to_string(),
        Some("all") => "all".to_string(),
        _ => "lrclib".to_string(),
    }
}

pub fn normalize_setting_provider(raw: &str) -> String {
    let p = normalize_provider_name(Some(raw));
    if ALLOWED_PROVIDERS.contains(&p.as_str()) {
        p
    } else {
        "lrclib".to_string()
    }
}

/// Cleans noisy video/remaster/feat suffixes from artist & title to improve search hit rates.
pub fn normalize_search_query(artist: &str, title: &str) -> (String, String) {
    let mut clean_title = RE_TITLE_NOISE.replace_all(title, " ").to_string();
    clean_title = RE_FEAT_PAREN.replace_all(&clean_title, " ").to_string();
    clean_title = RE_FEAT_INLINE.replace_all(&clean_title, " ").to_string();
    clean_title = RE_MULTI_SPACE.replace_all(clean_title.trim(), " ").to_string();

    let mut clean_artist = RE_FEAT_PAREN.replace_all(artist, " ").to_string();
    clean_artist = RE_FEAT_INLINE.replace_all(&clean_artist, " ").to_string();
    // Use first artist if comma/semicolon list (unless "Tyler, The Creator")
    if !clean_artist.to_lowercase().contains("tyler, the creator") {
        if let Some(first) = clean_artist
            .split(&[';', ','][..])
            .map(str::trim)
            .find(|s| !s.is_empty())
        {
            clean_artist = first.to_string();
        }
    }
    clean_artist = RE_MULTI_SPACE
        .replace_all(clean_artist.trim(), " ")
        .to_string();

    (clean_artist, clean_title)
}

fn strip_bom_text(raw: &str) -> String {
    let mut s = raw.trim();
    loop {
        let next = s
            .strip_prefix('\u{feff}')
            .or_else(|| s.strip_prefix("ï»¿"))
            .map(str::trim);
        match next {
            Some(n) => s = n,
            None => break,
        }
    }
    s.to_string()
}

/// Extracts any existing `[offset:±ms]` tag (last occurrence wins, matching `parse_lrc`)
/// and returns `(offset_ms, body_without_offset_lines)` with any leading UTF-8 BOM stripped.
pub fn extract_and_strip_lrc_offset(raw: &str) -> (i32, String) {
    let normalized = raw
        .trim_start_matches('\u{feff}')
        .replace("\r\n", "\n")
        .replace('\r', "\n");
    let mut existing_ms: i32 = 0;
    let mut kept: Vec<&str> = Vec::new();
    for line in normalized.lines() {
        if let Some(cap) = RE_LRC_OFFSET_LINE.captures(line) {
            if let Some(m) = cap.get(1) {
                if let Ok(ms) = m.as_str().parse::<i32>() {
                    existing_ms = ms;
                }
            }
            continue;
        }
        kept.push(line);
    }
    (existing_ms, kept.join("\n").trim().to_string())
}

/// Injects or replaces an `[offset:±ms]` header tag inside raw LRC content.
/// If `offset_ms == 0`, existing `[offset:...]` lines are stripped.
pub fn apply_lrc_offset(raw: &str, offset_ms: i32) -> String {
    let (_, body) = extract_and_strip_lrc_offset(raw);
    if body.is_empty() || offset_ms == 0 {
        return body;
    }
    let sign = if offset_ms > 0 { "+" } else { "" };
    format!("[offset:{}{}]\n{}", sign, offset_ms, body)
}

fn provider_priority(provider: &str) -> u8 {
    match provider {
        "lrclib" => 0,
        "netease" => 1,
        "kugou" => 2,
        "lyrics_ovh" => 3,
        _ => 4,
    }
}

fn truncate_preview(text: &str, max_chars: usize) -> String {
    let flat = text
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty() && !l.starts_with('['))
        .take(3)
        .collect::<Vec<_>>()
        .join(" / ");
    let source = if flat.is_empty() {
        text.lines()
            .map(str::trim)
            .filter(|l| !l.is_empty())
            .take(2)
            .collect::<Vec<_>>()
            .join(" / ")
    } else {
        flat
    };
    let mut chars = source.chars();
    let snippet: String = chars.by_ref().take(max_chars).collect();
    if chars.next().is_some() {
        format!("{}...", snippet.trim_end())
    } else {
        snippet
    }
}

fn signed_delta(candidate_dur: Option<f64>, track_dur: Option<f64>) -> Option<f64> {
    match (candidate_dur, track_dur) {
        (Some(cd), Some(td)) if cd.is_finite() && td.is_finite() && td > 0.0 => {
            Some(((cd - td) * 10.0).round() / 10.0)
        }
        _ => None,
    }
}

/// Computes `duration_delta_sec` and ranks candidates:
/// Tier 0: synced with |delta| <= 2.0s
/// Tier 1: synced (other or missing duration)
/// Tier 2: plain (unsynced)
pub fn rank_candidates_for_title(
    candidates: &mut [LyricsCandidate],
    track_duration: Option<f64>,
    target_title: &str,
) {
    let target_low = target_title.to_lowercase();
    let variant_penalty = |c: &LyricsCandidate| -> u8 {
        if RE_VARIANT_NOISE.is_match(&c.title) && !RE_VARIANT_NOISE.is_match(&target_low) {
            1
        } else {
            0
        }
    };
    for c in candidates.iter_mut() {
        c.duration_delta_sec = signed_delta(c.duration_sec, track_duration);
    }
    candidates.sort_by(|a, b| {
        let tier = |c: &LyricsCandidate| -> u8 {
            if c.synced {
                if let Some(d) = c.duration_delta_sec {
                    if d.abs() <= 2.0 {
                        return 0;
                    }
                }
                1
            } else {
                2
            }
        };
        let abs_d = |c: &LyricsCandidate| -> f64 {
            c.duration_delta_sec.map(|d| d.abs()).unwrap_or(9999.0)
        };
        tier(a)
            .cmp(&tier(b))
            .then_with(|| variant_penalty(a).cmp(&variant_penalty(b)))
            .then_with(|| {
                abs_d(a)
                    .partial_cmp(&abs_d(b))
                    .unwrap_or(std::cmp::Ordering::Equal)
            })
            .then_with(|| provider_priority(&a.provider).cmp(&provider_priority(&b.provider)))
    });
}

pub fn rank_candidates(candidates: &mut [LyricsCandidate], track_duration: Option<f64>) {
    rank_candidates_for_title(candidates, track_duration, "");
}

// --- Pure JSON parsers (directly unit-testable without network) ---

pub fn parse_lrclib_search_json(val: &Value, track_dur: Option<f64>) -> Vec<LyricsCandidate> {
    let arr = match val.as_array() {
        Some(a) => a,
        None => return Vec::new(),
    };
    let mut out = Vec::new();
    for item in arr.iter().take(20) {
        let id = match item.get("id").and_then(|v| v.as_i64()) {
            Some(i) => i.to_string(),
            None => continue,
        };
        let synced_raw = item
            .get("syncedLyrics")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim();
        let plain_raw = item
            .get("plainLyrics")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim();
        if synced_raw.is_empty() && plain_raw.is_empty() {
            continue;
        }
        let synced = !synced_raw.is_empty();
        let preview_src = if synced { synced_raw } else { plain_raw };
        let dur = item.get("duration").and_then(|v| v.as_f64());
        let title = strip_bom_text(
            item.get("trackName")
                .or_else(|| item.get("name"))
                .and_then(|v| v.as_str())
                .unwrap_or(""),
        );
        let artist = strip_bom_text(
            item.get("artistName")
                .and_then(|v| v.as_str())
                .unwrap_or(""),
        );
        let album = item
            .get("albumName")
            .and_then(|v| v.as_str())
            .map(strip_bom_text)
            .filter(|s| !s.is_empty());

        let preview = if synced {
            let (_, _, plain) = parse_lrc(preview_src);
            truncate_preview(&plain, 140)
        } else {
            truncate_preview(preview_src, 140)
        };

        out.push(LyricsCandidate {
            provider: "lrclib".to_string(),
            candidate_id: id,
            title,
            artist,
            album,
            duration_sec: dur,
            duration_delta_sec: signed_delta(dur, track_dur),
            synced,
            preview,
        });
    }
    out
}

pub fn parse_netease_search_json(val: &Value, track_dur: Option<f64>) -> Vec<LyricsCandidate> {
    let songs = match val
        .get("result")
        .and_then(|r| r.get("songs"))
        .and_then(|s| s.as_array())
    {
        Some(a) => a,
        None => return Vec::new(),
    };
    let mut out = Vec::new();
    for s in songs.iter().take(12) {
        let id = match s.get("id").and_then(|v| v.as_i64()) {
            Some(i) => i.to_string(),
            None => continue,
        };
        let title = strip_bom_text(s.get("name").and_then(|v| v.as_str()).unwrap_or(""));
        // cloudsearch/pc uses `ar`/`al`/`dt` (ms); legacy search uses `artists`/`album`/`duration`
        let artist = strip_bom_text(
            &s.get("ar")
                .or_else(|| s.get("artists"))
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .filter_map(|a| a.get("name").and_then(|n| n.as_str()))
                        .collect::<Vec<_>>()
                        .join(", ")
                })
                .unwrap_or_default(),
        );
        let album = s
            .get("al")
            .or_else(|| s.get("album"))
            .and_then(|al| al.get("name"))
            .and_then(|v| v.as_str())
            .map(strip_bom_text)
            .filter(|s| !s.is_empty());
        let dur_ms = s
            .get("dt")
            .or_else(|| s.get("duration"))
            .and_then(|v| v.as_f64());
        let dur_sec = dur_ms.map(|ms| (ms / 100.0).round() / 10.0);

        out.push(LyricsCandidate {
            provider: "netease".to_string(),
            candidate_id: id,
            title,
            artist,
            album,
            duration_sec: dur_sec,
            duration_delta_sec: signed_delta(dur_sec, track_dur),
            synced: true, // NetEase LRC fetched in step 2; verified on fetch
            preview: "Click to load NetEase synced lyrics".to_string(),
        });
    }
    out
}

pub fn parse_netease_lyric_json(val: &Value) -> Option<String> {
    let raw = val
        .get("lrc")
        .and_then(|l| l.get("lyric"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())?;
    Some(raw.to_string())
}

pub fn parse_kugou_search_json(val: &Value, track_dur: Option<f64>) -> Vec<LyricsCandidate> {
    let cands = match val.get("candidates").and_then(|c| c.as_array()) {
        Some(a) => a,
        None => return Vec::new(),
    };
    let mut out = Vec::new();
    for c in cands.iter().take(12) {
        let id = c
            .get("id")
            .and_then(|v| {
                v.as_str()
                    .map(|s| s.to_string())
                    .or_else(|| v.as_i64().map(|n| n.to_string()))
            })
            .unwrap_or_default();
        let accesskey = c
            .get("accesskey")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim();
        if id.is_empty() || accesskey.is_empty() {
            continue;
        }
        let title = strip_bom_text(c.get("song").and_then(|v| v.as_str()).unwrap_or(""));
        let artist = strip_bom_text(c.get("singer").and_then(|v| v.as_str()).unwrap_or(""));
        let dur_ms = c.get("duration").and_then(|v| v.as_f64());
        let dur_sec = dur_ms.map(|ms| (ms / 100.0).round() / 10.0);

        out.push(LyricsCandidate {
            provider: "kugou".to_string(),
            candidate_id: format!("{}:{}", id, accesskey),
            title,
            artist,
            album: None,
            duration_sec: dur_sec,
            duration_delta_sec: signed_delta(dur_sec, track_dur),
            synced: true, // KuGou returns Base64 LRC in step 2; verified on fetch
            preview: "Click to load KuGou synced lyrics".to_string(),
        });
    }
    out
}

pub fn parse_kugou_download_json(val: &Value) -> Result<String, String> {
    let encoded = val
        .get("content")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "KuGou response contained no lyric content".to_string())?;
    let cleaned = encoded.replace(['\r', '\n', ' '], "");
    let bytes = BASE64_STANDARD
        .decode(cleaned)
        .map_err(|e| format!("Failed to decode KuGou base64 lyrics: {}", e))?;
    let text = String::from_utf8_lossy(&bytes).trim().to_string();
    if text.is_empty() {
        return Err("Decoded KuGou lyrics were empty".to_string());
    }
    Ok(text)
}

pub fn parse_lyrics_ovh_json(val: &Value) -> Option<String> {
    val.get("lyrics")
        .and_then(|v| v.as_str())
        .map(|s| s.replace("\r\n", "\n").trim().to_string())
        .filter(|s| !s.is_empty())
}

// --- Live HTTPS Requests ---

fn parse_retry_after(headers: &HeaderMap) -> Option<u64> {
    headers
        .get(RETRY_AFTER)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.trim().parse::<u64>().ok())
}

fn check_http_status(provider: &str, resp: &reqwest::Response) -> Result<(), ProviderError> {
    let status = resp.status();
    if status.is_success() {
        return Ok(());
    }
    if status.as_u16() == 429 {
        let ra = parse_retry_after(resp.headers());
        return Err(ProviderError {
            provider: provider.to_string(),
            message: match ra {
                Some(sec) => format!("Rate limited (429). Retry after {}s.", sec),
                None => "Rate limited (429). Try again shortly.".to_string(),
            },
            retry_after: ra,
        });
    }
    Err(ProviderError {
        provider: provider.to_string(),
        message: format!("HTTP {}", status.as_u16()),
        retry_after: None,
    })
}

fn err_msg(provider: &str, msg: impl Into<String>) -> ProviderError {
    ProviderError {
        provider: provider.to_string(),
        message: msg.into(),
        retry_after: None,
    }
}

fn netease_headers() -> HeaderMap {
    let mut headers = HeaderMap::new();
    headers.insert(REFERER, HeaderValue::from_static("https://music.163.com"));
    headers.insert(USER_AGENT, HeaderValue::from_static(BROWSER_UA));
    headers
}

pub async fn search_lrclib(
    query: &str,
    track_dur: Option<f64>,
) -> Result<Vec<LyricsCandidate>, ProviderError> {
    let resp = LYRICS_CLIENT
        .get("https://lrclib.net/api/search")
        .header(USER_AGENT, SOUND_SCOPE_UA)
        .query(&[("q", query)])
        .send()
        .await
        .map_err(|e| err_msg("lrclib", format!("Request failed: {}", e)))?;
    check_http_status("lrclib", &resp)?;
    let val: Value = resp
        .json()
        .await
        .map_err(|e| err_msg("lrclib", format!("Invalid JSON: {}", e)))?;
    Ok(parse_lrclib_search_json(&val, track_dur))
}

pub async fn search_netease(
    query: &str,
    track_dur: Option<f64>,
) -> Result<Vec<LyricsCandidate>, ProviderError> {
    // Use POST cloudsearch/pc — GET /api/search/get/web returns encrypted hex strings.
    let resp = LYRICS_CLIENT
        .post("https://music.163.com/api/cloudsearch/pc")
        .headers(netease_headers())
        .form(&[("s", query), ("type", "1"), ("limit", "10")])
        .send()
        .await
        .map_err(|e| err_msg("netease", format!("Request failed: {}", e)))?;
    check_http_status("netease", &resp)?;
    let val: Value = resp
        .json()
        .await
        .map_err(|e| err_msg("netease", format!("Invalid JSON: {}", e)))?;
    if let Some(code) = val.get("code").and_then(|v| v.as_i64()) {
        if code != 200 {
            return Err(err_msg(
                "netease",
                format!("NetEase returned code {}", code),
            ));
        }
    }
    Ok(parse_netease_search_json(&val, track_dur))
}

pub async fn search_kugou(
    artist: &str,
    title: &str,
    custom_query: Option<&str>,
    track_dur: Option<f64>,
) -> Result<Vec<LyricsCandidate>, ProviderError> {
    // KuGou requires "Artist - Title" format for reliable candidate hits.
    let keyword = match custom_query.map(str::trim).filter(|s| !s.is_empty()) {
        Some(q) => q.to_string(),
        None if !artist.is_empty() && !title.is_empty() => format!("{} - {}", artist, title),
        None => format!("{}{}", artist, title),
    };
    let dur_ms = track_dur
        .filter(|d| d.is_finite() && *d > 0.0)
        .map(|d| (d * 1000.0).round() as i64)
        .unwrap_or(0);
    let dur_str = dur_ms.to_string();

    let resp = LYRICS_CLIENT
        .get("https://lyrics.kugou.com/search")
        .header(USER_AGENT, BROWSER_UA)
        .query(&[
            ("ver", "1"),
            ("man", "yes"),
            ("client", "pc"),
            ("keyword", keyword.as_str()),
            ("duration", dur_str.as_str()),
            ("hash", ""),
        ])
        .send()
        .await
        .map_err(|e| err_msg("kugou", format!("Request failed: {}", e)))?;
    check_http_status("kugou", &resp)?;
    let val: Value = resp
        .json()
        .await
        .map_err(|e| err_msg("kugou", format!("Invalid JSON: {}", e)))?;
    if let Some(status) = val.get("status").and_then(|v| v.as_i64()) {
        if status != 200 {
            return Err(err_msg(
                "kugou",
                format!("KuGou returned status {}", status),
            ));
        }
    }
    Ok(parse_kugou_search_json(&val, track_dur))
}

pub async fn search_lyrics_ovh(
    artist: &str,
    title: &str,
) -> Result<Vec<LyricsCandidate>, ProviderError> {
    if artist.trim().is_empty() || title.trim().is_empty() {
        return Ok(Vec::new());
    }
    let url = format!(
        "https://api.lyrics.ovh/v1/{}/{}",
        url_encode_segment(artist),
        url_encode_segment(title)
    );
    let resp = LYRICS_CLIENT
        .get(&url)
        .header(USER_AGENT, SOUND_SCOPE_UA)
        .send()
        .await
        .map_err(|e| err_msg("lyrics_ovh", format!("Request failed: {}", e)))?;
    if resp.status().as_u16() == 404 {
        return Ok(Vec::new());
    }
    check_http_status("lyrics_ovh", &resp)?;
    let val: Value = resp
        .json()
        .await
        .map_err(|e| err_msg("lyrics_ovh", format!("Invalid JSON: {}", e)))?;
    if let Some(lyrics) = parse_lyrics_ovh_json(&val) {
        return Ok(vec![LyricsCandidate {
            provider: "lyrics_ovh".to_string(),
            candidate_id: format!("{}|||{}", artist, title),
            title: strip_bom_text(title),
            artist: strip_bom_text(artist),
            album: None,
            duration_sec: None,
            duration_delta_sec: None,
            synced: false,
            preview: truncate_preview(&lyrics, 140),
        }]);
    }
    Ok(Vec::new())
}

fn url_encode_segment(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{:02X}", b));
        }
    }
    out
}

pub async fn search_lyrics_candidates(
    track_id: i64,
    provider: &str,
    artist: &str,
    title: &str,
    custom_query: Option<&str>,
    track_dur: Option<f64>,
) -> LyricsSearchResponse {
    let prov = normalize_provider_name(Some(provider));
    let (clean_artist, clean_title) = normalize_search_query(artist, title);
    let default_q = if !clean_artist.is_empty() && !clean_title.is_empty() {
        format!("{} {}", clean_artist, clean_title)
    } else if !clean_title.is_empty() {
        clean_title.clone()
    } else {
        clean_artist.clone()
    };
    let query = custom_query
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .unwrap_or(default_q);

    let mut candidates = Vec::new();
    let mut errors = Vec::new();

    match prov.as_str() {
        "lrclib" => match search_lrclib(&query, track_dur).await {
            Ok(c) => candidates = c,
            Err(e) => errors.push(e),
        },
        "netease" => match search_netease(&query, track_dur).await {
            Ok(c) => candidates = c,
            Err(e) => errors.push(e),
        },
        "kugou" => match search_kugou(&clean_artist, &clean_title, custom_query, track_dur).await {
            Ok(c) => candidates = c,
            Err(e) => errors.push(e),
        },
        "lyrics_ovh" => {
            let (ovh_artist, ovh_title) = match custom_query.map(str::trim).filter(|s| !s.is_empty()) {
                Some(cq) => {
                    if let Some((a, t)) = cq.split_once(" - ") {
                        (a.trim().to_string(), t.trim().to_string())
                    } else {
                        (clean_artist.clone(), cq.to_string())
                    }
                }
                None => (clean_artist.clone(), clean_title.clone()),
            };
            match search_lyrics_ovh(&ovh_artist, &ovh_title).await {
                Ok(c) => candidates = c,
                Err(e) => errors.push(e),
            }
        }
        "all" => {
            let (ovh_artist, ovh_title) = match custom_query.map(str::trim).filter(|s| !s.is_empty()) {
                Some(cq) => {
                    if let Some((a, t)) = cq.split_once(" - ") {
                        (a.trim().to_string(), t.trim().to_string())
                    } else {
                        (clean_artist.clone(), cq.to_string())
                    }
                }
                None => (clean_artist.clone(), clean_title.clone()),
            };
            let (r1, r2, r3, r4) = tokio::join!(
                search_lrclib(&query, track_dur),
                search_netease(&query, track_dur),
                search_kugou(&clean_artist, &clean_title, custom_query, track_dur),
                search_lyrics_ovh(&ovh_artist, &ovh_title),
            );
            for res in [r1, r2, r3, r4] {
                match res {
                    Ok(mut c) => candidates.append(&mut c),
                    Err(e) => errors.push(e),
                }
            }
        }
        _ => {}
    }

    rank_candidates_for_title(&mut candidates, track_dur, &clean_title);

    LyricsSearchResponse {
        track_id,
        query,
        provider: prov,
        candidates,
        errors,
    }
}

pub async fn fetch_online_lyrics(
    track_id: i64,
    provider: &str,
    candidate_id: Option<&str>,
    artist: &str,
    title: &str,
    track_dur: Option<f64>,
    offset_ms: i32,
) -> Result<OnlineLyricsFetchResponse, ProviderError> {
    let prov = normalize_provider_name(Some(provider));
    let (clean_artist, clean_title) = normalize_search_query(artist, title);
    let cid_opt = candidate_id.map(str::trim).filter(|s| !s.is_empty());

    let (raw_text, resolved_id) = match prov.as_str() {
        "lrclib" => {
            if let Some(cid) = cid_opt {
                let url = format!("https://lrclib.net/api/get/{}", url_encode_segment(cid));
                let resp = LYRICS_CLIENT
                    .get(&url)
                    .header(USER_AGENT, SOUND_SCOPE_UA)
                    .send()
                    .await
                    .map_err(|e| err_msg("lrclib", format!("Request failed: {}", e)))?;
                check_http_status("lrclib", &resp)?;
                let val: Value = resp
                    .json()
                    .await
                    .map_err(|e| err_msg("lrclib", format!("Invalid JSON: {}", e)))?;
                let synced = val
                    .get("syncedLyrics")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim();
                let plain = val
                    .get("plainLyrics")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim();
                let text = if !synced.is_empty() { synced } else { plain };
                (text.to_string(), cid.to_string())
            } else {
                // Direct best-match fetch using /api/search so duration ranking picks closest match
                let q = format!("{} {}", clean_artist, clean_title).trim().to_string();
                let mut cands = search_lrclib(&q, track_dur).await?;
                rank_candidates_for_title(&mut cands, track_dur, &clean_title);
                if let Some(best) = cands.first() {
                    let url = format!(
                        "https://lrclib.net/api/get/{}",
                        url_encode_segment(&best.candidate_id)
                    );
                    let resp = LYRICS_CLIENT
                        .get(&url)
                        .header(USER_AGENT, SOUND_SCOPE_UA)
                        .send()
                        .await
                        .map_err(|e| err_msg("lrclib", format!("Request failed: {}", e)))?;
                    check_http_status("lrclib", &resp)?;
                    let val: Value = resp
                        .json()
                        .await
                        .map_err(|e| err_msg("lrclib", format!("Invalid JSON: {}", e)))?;
                    let synced = val
                        .get("syncedLyrics")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .trim();
                    let plain = val
                        .get("plainLyrics")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .trim();
                    let text = if !synced.is_empty() { synced } else { plain };
                    (text.to_string(), best.candidate_id.clone())
                } else {
                    (String::new(), String::new())
                }
            }
        }
        "netease" => {
            let id = match cid_opt {
                Some(c) => c.to_string(),
                None => {
                    let q = format!("{} {}", clean_artist, clean_title).trim().to_string();
                    let mut cands = search_netease(&q, track_dur).await?;
                    rank_candidates_for_title(&mut cands, track_dur, &clean_title);
                    match cands.first() {
                        Some(best) => best.candidate_id.clone(),
                        None => return Ok(empty_online_lyrics(track_id, &prov, offset_ms)),
                    }
                }
            };
            let resp = LYRICS_CLIENT
                .get("https://music.163.com/api/song/lyric")
                .headers(netease_headers())
                .query(&[
                    ("os", "pc"),
                    ("id", id.as_str()),
                    ("lv", "-1"),
                    ("kv", "-1"),
                    ("tv", "-1"),
                ])
                .send()
                .await
                .map_err(|e| err_msg("netease", format!("Request failed: {}", e)))?;
            check_http_status("netease", &resp)?;
            let val: Value = resp
                .json()
                .await
                .map_err(|e| err_msg("netease", format!("Invalid JSON: {}", e)))?;
            (parse_netease_lyric_json(&val).unwrap_or_default(), id)
        }
        "kugou" => {
            let cid = match cid_opt {
                Some(c) => c.to_string(),
                None => {
                    let mut cands =
                        search_kugou(&clean_artist, &clean_title, None, track_dur).await?;
                    rank_candidates_for_title(&mut cands, track_dur, &clean_title);
                    match cands.first() {
                        Some(best) => best.candidate_id.clone(),
                        None => return Ok(empty_online_lyrics(track_id, &prov, offset_ms)),
                    }
                }
            };
            let (id, accesskey) = cid
                .split_once(':')
                .ok_or_else(|| err_msg("kugou", "Invalid KuGou candidate_id (expected id:accesskey)"))?;
            let resp = LYRICS_CLIENT
                .get("https://lyrics.kugou.com/download")
                .header(USER_AGENT, BROWSER_UA)
                .query(&[
                    ("ver", "1"),
                    ("client", "pc"),
                    ("id", id),
                    ("accesskey", accesskey),
                    ("fmt", "lrc"),
                    ("charset", "utf8"),
                ])
                .send()
                .await
                .map_err(|e| err_msg("kugou", format!("Request failed: {}", e)))?;
            check_http_status("kugou", &resp)?;
            let val: Value = resp
                .json()
                .await
                .map_err(|e| err_msg("kugou", format!("Invalid JSON: {}", e)))?;
            let decoded =
                parse_kugou_download_json(&val).map_err(|m| err_msg("kugou", m))?;
            (decoded, cid)
        }
        "lyrics_ovh" => {
            let (art, ttl) = if let Some(cid) = cid_opt {
                if let Some((a, t)) = cid.split_once("|||") {
                    (a.to_string(), t.to_string())
                } else {
                    (clean_artist.clone(), clean_title.clone())
                }
            } else {
                (clean_artist.clone(), clean_title.clone())
            };
            let url = format!(
                "https://api.lyrics.ovh/v1/{}/{}",
                url_encode_segment(&art),
                url_encode_segment(&ttl)
            );
            let resp = LYRICS_CLIENT
                .get(&url)
                .header(USER_AGENT, SOUND_SCOPE_UA)
                .send()
                .await
                .map_err(|e| err_msg("lyrics_ovh", format!("Request failed: {}", e)))?;
            if resp.status().as_u16() == 404 {
                return Ok(empty_online_lyrics(track_id, &prov, offset_ms));
            }
            check_http_status("lyrics_ovh", &resp)?;
            let val: Value = resp
                .json()
                .await
                .map_err(|e| err_msg("lyrics_ovh", format!("Invalid JSON: {}", e)))?;
            (
                parse_lyrics_ovh_json(&val).unwrap_or_default(),
                format!("{}|||{}", art, ttl),
            )
        }
        other => {
            return Err(err_msg(other, format!("Unsupported lyrics provider: {}", other)));
        }
    };

    if raw_text.trim().is_empty() {
        return Ok(empty_online_lyrics(track_id, &prov, offset_ms));
    }

    // Normalize any embedded [offset:±ms] out of raw_lrc so saving/nudging never jumps or double-applies offsets.
    let (base_offset_ms, clean_raw) = extract_and_strip_lrc_offset(&raw_text);
    let effective_offset_ms = (base_offset_ms.saturating_add(offset_ms)).clamp(-30_000, 30_000);
    let adjusted = if effective_offset_ms != 0 {
        apply_lrc_offset(&clean_raw, effective_offset_ms)
    } else {
        clean_raw.clone()
    };
    let (synced, lines, plain) = parse_lrc(&adjusted);
    let is_synced = synced && prov != "lyrics_ovh";

    Ok(OnlineLyricsFetchResponse {
        track_id,
        provider: prov.clone(),
        candidate_id: resolved_id,
        has_lyrics: !lines.is_empty() || !plain.is_empty(),
        synced: is_synced,
        source: prov.clone(),
        source_provider: prov,
        offset_ms: effective_offset_ms,
        raw_lrc: clean_raw,
        lines,
        plain,
    })
}

fn empty_online_lyrics(track_id: i64, provider: &str, offset_ms: i32) -> OnlineLyricsFetchResponse {
    OnlineLyricsFetchResponse {
        track_id,
        provider: provider.to_string(),
        candidate_id: String::new(),
        has_lyrics: false,
        synced: false,
        source: "none".to_string(),
        source_provider: provider.to_string(),
        offset_ms,
        raw_lrc: String::new(),
        lines: Vec::new(),
        plain: String::new(),
    }
}

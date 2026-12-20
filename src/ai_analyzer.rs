use crate::config::Settings;
use crate::models::{TagUpdate, Track};
use crate::taxonomy::{
    format_track_tags, resolve_full_taxonomy, PARENT_GENRES, STANDARD_MOODS,
};
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use base64::Engine as _;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::HashSet;
use std::env;
use std::path::Path;
use tokio::process::Command;
use std::sync::{LazyLock, Mutex};
use std::time::Duration;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AiAnalysisResult {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub release_year: Option<i32>,
    pub decade: Option<String>,
    pub parent_genre: Option<String>,
    pub genre: Option<String>,
    pub sub_genre: Option<String>,
    pub styles: Vec<String>,
    pub mood: Vec<String>,
    pub tempo: Option<String>,
    pub tags: Vec<String>,
    pub ai_notes: Option<String>,
    pub confidence: Option<String>,
    pub used_model: Option<String>,
}

#[derive(Debug)]
pub enum AiError {
    RateLimit {
        message: String,
        retry_after: u64,
        is_daily_limit: bool,
    },
    General(String),
}

impl std::fmt::Display for AiError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            AiError::RateLimit { message, .. } => write!(f, "{}", message),
            AiError::General(msg) => write!(f, "{}", msg),
        }
    }
}

static EXHAUSTED_DAILY_MODELS: LazyLock<Mutex<HashSet<String>>> =
    LazyLock::new(|| Mutex::new(HashSet::new()));

fn is_rate_limit_error(err_str: &str) -> bool {
    let low = err_str.to_lowercase();
    ["429", "resourceexhausted", "quota", "rate limit", "ratelimit"]
        .iter()
        .any(|k| low.contains(k))
}

fn is_daily_quota_error(err_str: &str) -> bool {
    let low = err_str.to_lowercase();
    [
        "generaterequestsperday",
        "perdayperprojectpermodel",
        "limit: 500",
        "free_tier_requests",
        "daily quota",
    ]
    .iter()
    .any(|k| low.contains(k))
}

pub fn get_system_instruction(include_tempo: bool, focus_tempo_only: bool) -> String {
    let tempo_instruction = if include_tempo {
        "9. tempo: The tempo/pace of the track. MUST be one of: 'Slow', 'Mid-tempo', 'Fast', 'Very Fast'. Optionally include estimated BPM if recognized (e.g. 'Slow (~75 BPM)', 'Mid-tempo (~108 BPM)', 'Fast (~128 BPM)', 'Very Fast (~150+ BPM)').\n"
    } else {
        ""
    };

    if focus_tempo_only {
        return format!(
            "You are a music metadata quality assistant. Preserve the existing genre hierarchy, styles, and mood exactly as provided and do NOT reclassify them.

Your task is only to determine the track tempo/pace for a song that already has valid 3D music metadata.

Rules:
1. Keep parent_genre, styles, mood, genre, and sub_genre unchanged from the provided values.
2. Only update the tempo field.
3. If tempo is uncertain, choose the closest valid value: Slow, Mid-tempo, Fast, or Very Fast.
4. notes should be brief and mention that the hierarchy was preserved while tempo was refreshed.
{}",
            tempo_instruction
        );
    }

    format!(
        "You are an expert musicologist, Spotify playlist curator, and audio archivist. Your job is to classify music tracks using the \"3-Dimensional Music Matrix\" (Styles + Mood + Context/Era) so they can power an intelligent offline Spotify-style recommendation and smart mix engine.

CRITICAL PRIORITY RULES:
1. parent_genre (ABSOLUTE HIGHEST PRIORITY): Broad macro-category. MUST be non-null and strictly chosen from one of these 14 categories:
   {:?}.
   Never leave parent_genre empty or null under any circumstance.
2. styles (MULTI-SUBGENRE DNA — 1 TO 4 ITEMS): An array of 1 to 4 specific musical styles/subgenres ordered by dominance:
   - Minimum 1 item for purist tracks (e.g. [\"Hard Rock\"] or [\"Baroque\"]).
   - Typically 2 to 3 items for most modern/hybrid tracks (e.g. [\"Synth-Pop\", \"Electropop\", \"Dream Pop\"] or [\"Alternative Rock\", \"Nu Metal\", \"Rap Rock\"]).
   - Hard maximum of 4 items only for heavily crossover tracks.
   - Do NOT repeat parent_genre inside styles if more specific subgenres exist.
3. mood (EMOTIONAL VIBE — 1 TO 2 ITEMS): An array of 1 to 2 emotional descriptors strictly chosen from this standardized vocabulary:
   {:?}.
4. release_year: Integer representing the official first release year of the song/single/album (e.g. 2000).
5. decade: Formatted string representing the decade (e.g. \"2000s\", \"2010s\", \"2020s\", \"1990s\", \"1980s\", \"1970s\").
6. tags (RICH DISCOVERY INDEX — 8 TO 15+ ITEMS): A rich array of 8 to 15+ lowercase/concise search & discovery tags covering:
   - The track's styles, subgenres, mood, and decade
   - Listening activities & contexts (e.g. \"workout\", \"gym\", \"late-night-drive\", \"study\", \"focus\", \"party\", \"road-trip\", \"gaming\", \"rainy-day\")
   - Musical textures, production & instruments (e.g. \"heavy-bass\", \"synth-heavy\", \"distorted-guitar\", \"piano-riff\", \"acoustic\", \"female-vocals\", \"male-vocals\", \"808-drums\", \"anthemic-chorus\")
   - Cultural/aesthetic vibes (e.g. \"y2k\", \"nostalgic\", \"retro\", \"cyberpunk\", \"underground\", \"summer-vibes\")
7. title: Cleaned canonical track title (without rip artifacts like 'Official Audio' or 'MP3').
8. artist: Cleaned canonical primary artist name.
9. notes: A concise 1-sentence explanation of why this classification and mood were chosen.
{}",
        PARENT_GENRES, STANDARD_MOODS, tempo_instruction
    )
}

fn should_focus_tempo_only(track: &Track, settings: &Settings) -> bool {
    if !settings.analyze_tempo {
        return false;
    }
    let has_parent = track
        .parent_genre
        .as_ref()
        .map(|s| !s.trim().is_empty())
        .unwrap_or(false);
    let has_styles = !track.styles.is_empty();
    let has_mood = !track.mood.is_empty();
    let tempo_missing = track
        .tempo
        .as_ref()
        .map(|s| s.trim().is_empty())
        .unwrap_or(true);

    has_parent && has_styles && has_mood && tempo_missing
}

async fn execute_gemini_cascade(
    settings: &Settings,
    system_instruction: &str,
    parts: Vec<Value>,
) -> Result<(Value, String), AiError> {
    let api_key = &settings.gemini_api_key;
    if api_key.is_empty() {
        return Err(AiError::General(
            "Gemini API Key is not set. Please provide your key in Settings (⚙️).".to_string(),
        ));
    }

    let client = Client::builder()
        .timeout(Duration::from_secs(30))
        .build()
        .map_err(|e| AiError::General(e.to_string()))?;

    let cascade = &settings.model_cascade;
    let mut last_error = String::new();

    for model in cascade {
        {
            let exhausted = EXHAUSTED_DAILY_MODELS.lock().unwrap();
            if exhausted.contains(model) {
                continue;
            }
        }

        let url = format!(
            "https://generativelanguage.googleapis.com/v1beta/models/{}:generateContent?key={}",
            model, api_key
        );

        let payload = json!({
            "contents": [{ "parts": parts }],
            "generationConfig": {
                "responseMimeType": "application/json"
            },
            "system_instruction": {
                "parts": [{ "text": system_instruction }]
            }
        });

        match client.post(&url).json(&payload).send().await {
            Ok(resp) => {
                let status = resp.status();
                let text = resp.text().await.unwrap_or_default();

                if status.is_success() {
                    if let Ok(res_json) = serde_json::from_str::<Value>(&text) {
                        if let Some(candidate_text) = res_json
                            .get("candidates")
                            .and_then(|c| c.get(0))
                            .and_then(|c0| c0.get("content"))
                            .and_then(|ct| ct.get("parts"))
                            .and_then(|p| p.get(0))
                            .and_then(|p0| p0.get("text"))
                            .and_then(|t| t.as_str())
                        {
                            let clean_text = candidate_text
                                .trim()
                                .trim_start_matches("```json")
                                .trim_start_matches("```")
                                .trim_end_matches("```")
                                .trim();

                            if let Ok(parsed) = serde_json::from_str::<Value>(clean_text) {
                                return Ok((parsed, model.clone()));
                            }
                        }
                    }
                    last_error = format!("Malformed JSON from model {}: {}", model, text);
                } else {
                    last_error = format!("HTTP {} from model {}: {}", status, model, text);

                    if is_daily_quota_error(&text) {
                        let mut exhausted = EXHAUSTED_DAILY_MODELS.lock().unwrap();
                        exhausted.insert(model.clone());
                    }

                    if status.as_u16() == 429 || is_rate_limit_error(&text) {
                        // try next model in cascade
                        continue;
                    }
                }
            }
            Err(e) => {
                last_error = format!("Request error for model {}: {}", model, e);
            }
        }
    }

    if is_rate_limit_error(&last_error) {
        let is_daily = is_daily_quota_error(&last_error);
        Err(AiError::RateLimit {
            message: "Gemini API rate limit reached across cascade models. Please retry shortly.".to_string(),
            retry_after: if is_daily { 60 } else { 15 },
            is_daily_limit: is_daily,
        })
    } else {
        Err(AiError::General(format!("All cascade models failed: {}", last_error)))
    }
}

pub async fn analyze_track_metadata(
    track: &Track,
    settings: &Settings,
) -> Result<AiAnalysisResult, AiError> {
    let focus_tempo = should_focus_tempo_only(track, settings);
    let system_instruction = get_system_instruction(settings.analyze_tempo, focus_tempo);

    let prompt = format!(
        "Analyze and classify this audio track based on metadata:
Filename: {}
Title: {}
Artist: {}
Album: {}
Existing Release Year: {:?}
Existing Parent Genre: {:?}
Existing Genre: {:?}
Existing Subgenre: {:?}
Existing Styles: {:?}
Existing Mood: {:?}
Duration (seconds): {:.1}

Return ONLY a valid JSON object matching the requested schema.",
        track.file_name,
        track.title.as_deref().unwrap_or("Unknown"),
        track.artist.as_deref().unwrap_or("Unknown"),
        track.album.as_deref().unwrap_or(""),
        track.release_year,
        track.parent_genre,
        track.genre,
        track.sub_genre,
        track.styles,
        track.mood,
        track.duration,
    );

    let parts = vec![json!({ "text": prompt })];
    let (data, model) = execute_gemini_cascade(settings, &system_instruction, parts).await?;

    let parsed_styles = data
        .get("styles")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect::<Vec<String>>()
        })
        .unwrap_or_else(|| track.styles.clone());

    let parsed_mood = data
        .get("mood")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect::<Vec<String>>()
        })
        .unwrap_or_else(|| track.mood.clone());

    let parsed_parent = data
        .get("parent_genre")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.parent_genre.clone());

    let parsed_genre = data
        .get("genre")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.genre.clone());

    let parsed_sub = data
        .get("sub_genre")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.sub_genre.clone());

    let resolved = resolve_full_taxonomy(
        parsed_parent.as_deref(),
        parsed_genre.as_deref(),
        parsed_sub.as_deref(),
        Some(&parsed_styles),
        Some(&parsed_mood),
    );

    let release_year = data
        .get("release_year")
        .and_then(|v| v.as_i64())
        .map(|y| y as i32)
        .or(track.release_year);

    let decade = data
        .get("decade")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| release_year.map(|yr| format!("{}s", (yr / 10) * 10)));

    let extra_tags = data
        .get("tags")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect::<Vec<String>>()
        });

    let final_tags = format_track_tags(
        resolved.parent_genre.as_deref(),
        resolved.genre.as_deref(),
        resolved.sub_genre.as_deref(),
        decade.as_deref(),
        extra_tags.as_deref(),
        Some(&resolved.styles),
        Some(&resolved.mood),
    );

    let tempo = data
        .get("tempo")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.tempo.clone());

    let ai_notes = data
        .get("notes")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());

    Ok(AiAnalysisResult {
        title: data
            .get("title")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .or_else(|| track.title.clone()),
        artist: data
            .get("artist")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .or_else(|| track.artist.clone()),
        release_year,
        decade,
        parent_genre: resolved.parent_genre,
        genre: resolved.genre,
        sub_genre: resolved.sub_genre,
        styles: resolved.styles,
        mood: resolved.mood,
        tempo,
        tags: final_tags,
        ai_notes,
        confidence: Some("high".to_string()),
        used_model: Some(model),
    })
}

pub async fn analyze_track_audio(
    track: &Track,
    settings: &Settings,
) -> Result<AiAnalysisResult, AiError> {
    let src_path = Path::new(&track.file_path);
    if !src_path.exists() {
        return Err(AiError::General(format!(
            "Audio file does not exist: {}",
            track.file_path
        )));
    }

    let temp_snippet_path = env::temp_dir().join(format!("soundscope_snip_{}.mp3", track.id));

    // Try ffmpeg snippet extraction
    let start_sec = if track.duration > 60.0 { "30" } else { "0" };
    let ffmpeg_status = Command::new("ffmpeg")
        .args([
            "-y",
            "-ss",
            start_sec,
            "-i",
            &track.file_path,
            "-t",
            "15",
            "-c:a",
            "mp3",
            "-b:a",
            "128k",
            temp_snippet_path.to_str().unwrap(),
        ])
        .output()
        .await;

    let parts = match ffmpeg_status {
        Ok(out) if out.status.success() && temp_snippet_path.exists() => {
            let bytes = tokio::fs::read(&temp_snippet_path).await.map_err(|e| {
                AiError::General(format!("Failed reading audio snippet: {}", e))
            })?;
            let _ = tokio::fs::remove_file(&temp_snippet_path).await;
            let b64 = BASE64_STANDARD.encode(&bytes);

            vec![
                json!({
                    "inline_data": {
                        "mime_type": "audio/mp3",
                        "data": b64
                    }
                }),
                json!({
                    "text": format!(
                        "Analyze this 15-second audio snippet along with metadata:\nFilename: {}\nTitle: {}\nArtist: {}\nDuration: {:.1}s\nDetermine acoustic tempo, mood, and genre hierarchy.",
                        track.file_name,
                        track.title.as_deref().unwrap_or("Unknown"),
                        track.artist.as_deref().unwrap_or("Unknown"),
                        track.duration
                    )
                }),
            ]
        }
        _ => {
            // Fallback to metadata analysis if ffmpeg is unavailable
            return analyze_track_metadata(track, settings).await;
        }
    };

    let system_instruction = get_system_instruction(settings.analyze_tempo, false);
    let (data, model) = execute_gemini_cascade(settings, &system_instruction, parts).await?;

    let parsed_styles = data
        .get("styles")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect::<Vec<String>>()
        })
        .unwrap_or_else(|| track.styles.clone());

    let parsed_mood = data
        .get("mood")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect::<Vec<String>>()
        })
        .unwrap_or_else(|| track.mood.clone());

    let parsed_parent = data
        .get("parent_genre")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.parent_genre.clone());

    let parsed_genre = data
        .get("genre")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.genre.clone());

    let parsed_sub = data
        .get("sub_genre")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.sub_genre.clone());

    let resolved = resolve_full_taxonomy(
        parsed_parent.as_deref(),
        parsed_genre.as_deref(),
        parsed_sub.as_deref(),
        Some(&parsed_styles),
        Some(&parsed_mood),
    );

    let release_year = data
        .get("release_year")
        .and_then(|v| v.as_i64())
        .map(|y| y as i32)
        .or(track.release_year);

    let decade = data
        .get("decade")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| release_year.map(|yr| format!("{}s", (yr / 10) * 10)));

    let extra_tags = data
        .get("tags")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect::<Vec<String>>()
        });

    let final_tags = format_track_tags(
        resolved.parent_genre.as_deref(),
        resolved.genre.as_deref(),
        resolved.sub_genre.as_deref(),
        decade.as_deref(),
        extra_tags.as_deref(),
        Some(&resolved.styles),
        Some(&resolved.mood),
    );

    let tempo = data
        .get("tempo")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .or_else(|| track.tempo.clone());

    let ai_notes = data
        .get("notes")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());

    Ok(AiAnalysisResult {
        title: data
            .get("title")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .or_else(|| track.title.clone()),
        artist: data
            .get("artist")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .or_else(|| track.artist.clone()),
        release_year,
        decade,
        parent_genre: resolved.parent_genre,
        genre: resolved.genre,
        sub_genre: resolved.sub_genre,
        styles: resolved.styles,
        mood: resolved.mood,
        tempo,
        tags: final_tags,
        ai_notes,
        confidence: Some("audio_verified".to_string()),
        used_model: Some(model),
    })
}

impl From<AiAnalysisResult> for TagUpdate {
    fn from(res: AiAnalysisResult) -> Self {
        TagUpdate {
            title: res.title,
            artist: res.artist,
            album: None,
            album_artist: None,
            track_number: None,
            disc_number: None,
            release_year: res.release_year,
            decade: res.decade,
            parent_genre: res.parent_genre,
            genre: res.genre,
            sub_genre: res.sub_genre,
            styles: Some(res.styles),
            mood: Some(res.mood),
            tempo: res.tempo,
            tags: Some(res.tags),
            ai_notes: res.ai_notes,
        }
    }
}

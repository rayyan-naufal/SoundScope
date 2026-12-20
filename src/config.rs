use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::env;
use std::fs;
use std::path::PathBuf;

pub const DEFAULT_PORT: u16 = 8765;

pub const MODEL_CASCADE: &[&str] = &[
    "gemini-3.5-flash-lite",
    "gemini-flash-lite-latest",
    "gemini-3-flash-preview",
    "gemini-3.1-flash-lite",
    "gemini-2.5-flash",
    "gemini-3.5-flash",
    "gemini-flash-latest",
    "gemini-3.7-flash",
];

fn default_theme() -> String {
    "obsidian".to_string()
}

fn default_true() -> bool {
    true
}

fn default_lyrics_provider() -> String {
    "lrclib".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Settings {
    pub gemini_api_key: String,
    pub default_music_dir: String,
    pub tag_separator: String,
    pub model_cascade: Vec<String>,
    pub write_custom_frames: bool,
    pub write_standard_genre: bool,
    pub analyze_tempo: bool,
    pub audio_gain_normalization: bool,
    pub default_app_mode: String,
    pub language: String,
    pub port: u16,
    #[serde(default = "default_theme")]
    pub theme: String,
    #[serde(default = "default_true")]
    pub ambient_tinting: bool,
    #[serde(default = "default_lyrics_provider")]
    pub lyrics_provider: String,
}

impl Default for Settings {
    fn default() -> Self {
        let default_music_dir = dirs::audio_dir()
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_default();

        Self {
            gemini_api_key: env::var("GEMINI_API_KEY").unwrap_or_default(),
            default_music_dir,
            tag_separator: "; ".to_string(),
            model_cascade: MODEL_CASCADE.iter().map(|s| s.to_string()).collect(),
            write_custom_frames: true,
            write_standard_genre: true,
            analyze_tempo: true,
            audio_gain_normalization: true,
            default_app_mode: "player".to_string(),
            language: "en".to_string(),
            port: DEFAULT_PORT,
            theme: default_theme(),
            ambient_tinting: true,
            lyrics_provider: default_lyrics_provider(),
        }
    }
}

pub fn get_base_dir() -> PathBuf {
    env::current_dir().unwrap_or_else(|_| PathBuf::from("."))
}

pub fn get_data_dir() -> PathBuf {
    let data_dir = get_base_dir().join("data");
    let _ = fs::create_dir_all(&data_dir);
    data_dir
}

pub fn get_settings_path() -> PathBuf {
    get_data_dir().join("settings.json")
}

pub fn load_settings() -> Settings {
    let mut settings = Settings::default();

    // 1. Read .env file if it exists
    let env_file = get_base_dir().join(".env");
    if env_file.exists() {
        if let Ok(content) = fs::read_to_string(env_file) {
            for line in content.lines() {
                let trimmed = line.trim();
                if !trimmed.is_empty() && !trimmed.starts_with('#') && trimmed.contains('=') {
                    let parts: Vec<&str> = trimmed.splitn(2, '=').collect();
                    if parts.len() == 2 {
                        let k = parts[0].trim();
                        let v = parts[1].trim().trim_matches(|c| c == '\'' || c == '"');
                        if k == "GEMINI_API_KEY" && !v.is_empty() {
                            settings.gemini_api_key = v.to_string();
                        }
                    }
                }
            }
        }
    }

    // 2. Read settings.json if it exists
    let settings_file = get_settings_path();
    if settings_file.exists() {
        if let Ok(content) = fs::read_to_string(settings_file) {
            if let Ok(val) = serde_json::from_str::<Value>(&content) {
                if let Some(obj) = val.as_object() {
                    if let Some(k) = obj.get("gemini_api_key").and_then(|v| v.as_str()) {
                        if !k.is_empty() {
                            settings.gemini_api_key = k.to_string();
                        }
                    }
                    if let Some(d) = obj.get("default_music_dir").and_then(|v| v.as_str()) {
                        settings.default_music_dir = d.to_string();
                    }
                    if let Some(s) = obj.get("tag_separator").and_then(|v| v.as_str()) {
                        settings.tag_separator = s.to_string();
                    }
                    if let Some(arr) = obj.get("model_cascade").and_then(|v| v.as_array()) {
                        let cascade: Vec<String> = arr
                            .iter()
                            .filter_map(|x| x.as_str().map(|s| s.to_string()))
                            .collect();
                        if !cascade.is_empty() {
                            settings.model_cascade = cascade;
                        }
                    }
                    if let Some(b) = obj.get("write_custom_frames").and_then(|v| v.as_bool()) {
                        settings.write_custom_frames = b;
                    }
                    if let Some(b) = obj.get("write_standard_genre").and_then(|v| v.as_bool()) {
                        settings.write_standard_genre = b;
                    }
                    if let Some(b) = obj.get("analyze_tempo").and_then(|v| v.as_bool()) {
                        settings.analyze_tempo = b;
                    }
                    if let Some(b) = obj.get("audio_gain_normalization").and_then(|v| v.as_bool()) {
                        settings.audio_gain_normalization = b;
                    }
                    if let Some(s) = obj.get("default_app_mode").and_then(|v| v.as_str()) {
                        settings.default_app_mode = s.to_string();
                    }
                    if let Some(s) = obj.get("language").and_then(|v| v.as_str()) {
                        settings.language = s.to_string();
                    }
                    if let Some(p) = obj.get("port").and_then(|v| v.as_u64()) {
                        settings.port = p as u16;
                    }
                    if let Some(s) = obj.get("theme").and_then(|v| v.as_str()) {
                        if !s.trim().is_empty() {
                            settings.theme = s.to_string();
                        }
                    }
                    if let Some(b) = obj.get("ambient_tinting").and_then(|v| v.as_bool()) {
                        settings.ambient_tinting = b;
                    }
                    if let Some(s) = obj.get("lyrics_provider").and_then(|v| v.as_str()) {
                        if !s.trim().is_empty() {
                            settings.lyrics_provider =
                                crate::lyrics_providers::normalize_setting_provider(s);
                        }
                    }
                }
            }
        }
    }

    // 3. Environment variable override
    if let Ok(env_key) = env::var("GEMINI_API_KEY") {
        if !env_key.is_empty()
            && (settings.gemini_api_key.is_empty() || env_key.starts_with("AIza"))
        {
            settings.gemini_api_key = env_key;
        }
    }

    settings
}

pub fn save_settings(new_values: &Value) -> Result<Settings, String> {
    let mut current = load_settings();

    if let Some(obj) = new_values.as_object() {
        if let Some(k) = obj.get("gemini_api_key").and_then(|v| v.as_str()) {
            let trimmed = k.trim();
            if !trimmed.is_empty() && !trimmed.contains("...") && trimmed != "Configured" {
                current.gemini_api_key = trimmed.to_string();
                env::set_var("GEMINI_API_KEY", trimmed);
            }
        }
        if let Some(d) = obj.get("default_music_dir").and_then(|v| v.as_str()) {
            current.default_music_dir = d.to_string();
        }
        if let Some(s) = obj.get("tag_separator").and_then(|v| v.as_str()) {
            current.tag_separator = s.to_string();
        }
        if let Some(arr) = obj.get("model_cascade").and_then(|v| v.as_array()) {
            let cascade: Vec<String> = arr
                .iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect();
            if !cascade.is_empty() {
                current.model_cascade = cascade;
            }
        }
        if let Some(b) = obj.get("write_custom_frames").and_then(|v| v.as_bool()) {
            current.write_custom_frames = b;
        }
        if let Some(b) = obj.get("write_standard_genre").and_then(|v| v.as_bool()) {
            current.write_standard_genre = b;
        }
        if let Some(b) = obj.get("analyze_tempo").and_then(|v| v.as_bool()) {
            current.analyze_tempo = b;
        }
        if let Some(b) = obj.get("audio_gain_normalization").and_then(|v| v.as_bool()) {
            current.audio_gain_normalization = b;
        }
        if let Some(s) = obj.get("default_app_mode").and_then(|v| v.as_str()) {
            current.default_app_mode = s.to_string();
        }
        if let Some(s) = obj.get("language").and_then(|v| v.as_str()) {
            current.language = s.to_string();
        }
        if let Some(p) = obj.get("port").and_then(|v| v.as_u64()) {
            current.port = p as u16;
        }
        if let Some(s) = obj.get("theme").and_then(|v| v.as_str()) {
            if !s.trim().is_empty() {
                current.theme = s.to_string();
            }
        }
        if let Some(b) = obj.get("ambient_tinting").and_then(|v| v.as_bool()) {
            current.ambient_tinting = b;
        }
        if let Some(s) = obj.get("lyrics_provider").and_then(|v| v.as_str()) {
            if !s.trim().is_empty() {
                current.lyrics_provider = crate::lyrics_providers::normalize_setting_provider(s);
            }
        }
    }

    let json_str = serde_json::to_string_pretty(&current).map_err(|e| e.to_string())?;
    fs::write(get_settings_path(), json_str).map_err(|e| e.to_string())?;

    Ok(current)
}

/// Returns settings JSON safe for HTTP responses: raw `gemini_api_key` is ALWAYS stripped.
pub fn get_masked_settings(settings: &Settings) -> Value {
    let key = &settings.gemini_api_key;
    let masked = if key.len() > 10 {
        format!("{}...{}", &key[..6], &key[key.len() - 4..])
    } else if !key.is_empty() {
        "Configured".to_string()
    } else {
        "".to_string()
    };

    let mut val = serde_json::to_value(settings).unwrap_or(json!({}));
    if let Some(obj) = val.as_object_mut() {
        obj.remove("gemini_api_key");
        obj.insert("gemini_api_key_masked".to_string(), json!(masked));
        obj.insert("has_api_key".to_string(), json!(!key.is_empty()));
    }
    val
}

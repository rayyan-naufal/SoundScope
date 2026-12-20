use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashMap;

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Track {
    pub id: i64,
    pub file_path: String,
    pub file_name: String,
    pub file_size: i64,
    pub duration: f64,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub release_year: Option<i32>,
    pub decade: Option<String>,
    pub parent_genre: Option<String>,
    pub genre: Option<String>,
    pub sub_genre: Option<String>,
    pub styles: Vec<String>,
    pub mood: Vec<String>,
    pub tags: Vec<String>,
    pub tempo: Option<String>,
    pub status: String,
    pub has_cover: i32,
    pub ai_notes: Option<String>,
    pub is_liked: i32,
    pub created_at: Option<String>,
    pub updated_at: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub radio_score: Option<f64>,
    // v3 Listening Mode additive fields
    pub library_root: Option<String>,
    pub album_artist: Option<String>,
    pub track_number: Option<i32>,
    pub disc_number: Option<i32>,
    pub bitrate: Option<i32>,
    pub sample_rate: Option<i32>,
    pub codec: Option<String>,
    pub has_lyrics: i32,
    pub play_count: i64,
    pub last_played_at: Option<String>,
    pub replaygain_db: Option<f64>,
    pub cover_v: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Playlist {
    pub id: i64,
    pub name: String,
    pub description: String,
    pub cover_url: String,
    pub created_at: String,
    pub updated_at: String,
    #[serde(default)]
    pub track_count: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tracks: Option<Vec<Track>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub has_cover_preview: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub preview_track_id: Option<i64>,
}

// Library Profiles
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibraryInfo {
    pub id: i64,
    pub name: String,
    pub root_path: String,
    pub is_active: bool,
    pub available: bool,
    pub track_count: i64,
    pub last_scanned_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibrariesResponse {
    pub active_library_id: Option<i64>,
    pub libraries: Vec<LibraryInfo>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ActivateLibraryRequest {
    pub library_id: Value,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RelocateLibraryRequest {
    pub new_root_path: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct LibraryScopeQuery {
    pub library: Option<String>,
    pub library_id: Option<i64>,
}

// Request DTOs
#[derive(Debug, Clone, Deserialize)]
pub struct ScanRequest {
    pub directory: String,
    #[serde(default)]
    pub clear_previous: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
#[allow(dead_code)]
pub struct SettingsUpdate {
    pub gemini_api_key: Option<String>,
    pub default_music_dir: Option<String>,
    pub tag_separator: Option<String>,
    pub model_cascade: Option<Vec<String>>,
    pub write_custom_frames: Option<bool>,
    pub write_standard_genre: Option<bool>,
    pub analyze_tempo: Option<bool>,
    pub audio_gain_normalization: Option<bool>,
    pub default_app_mode: Option<String>,
    pub language: Option<String>,
    pub port: Option<u16>,
    pub theme: Option<String>,
    pub ambient_tinting: Option<bool>,
    pub lyrics_provider: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct TagUpdate {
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
    pub styles: Option<Vec<String>>,
    pub mood: Option<Vec<String>>,
    pub tempo: Option<String>,
    pub tags: Option<Vec<String>>,
    pub ai_notes: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct BatchActionRequest {
    pub track_ids: Vec<i64>,
    #[serde(default)]
    pub write_to_file: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct BatchUpdateTracksRequest {
    pub track_ids: Vec<i64>,
    pub updates: TagUpdate,
    #[serde(default)]
    pub write_to_file: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PlaylistCreate {
    pub name: String,
    #[serde(default)]
    pub description: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PlaylistUpdate {
    pub name: Option<String>,
    pub description: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PlaylistAddTracks {
    pub track_ids: Vec<i64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PlaylistReorderRequest {
    pub track_ids: Vec<i64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct LikeRequest {
    pub is_liked: Option<i32>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct BatchLikeRequest {
    pub track_ids: Vec<i64>,
    pub is_liked: i32,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct PlayEventRequest {
    pub duration_played: Option<f64>,
    pub completed: Option<bool>,
    pub source: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct LyricsUpdateRequest {
    pub plain: Option<String>,
    pub lrc: Option<String>,
    pub source_provider: Option<String>,
    pub offset_ms: Option<i32>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlayerState {
    #[serde(default)]
    pub current_track_id: Option<i64>,
    #[serde(default)]
    pub position_sec: f64,
    #[serde(default)]
    pub queue_ids: Vec<i64>,
    #[serde(default = "default_neg_one")]
    pub queue_index: i64,
    #[serde(default)]
    pub shuffle: bool,
    #[serde(default = "default_repeat")]
    pub repeat: String,
    #[serde(default = "default_volume")]
    pub volume: f64,
    #[serde(default = "default_speed")]
    pub speed: f64,
    #[serde(default)]
    pub crossfade_sec: f64,
    #[serde(default)]
    pub eq_enabled: bool,
    #[serde(default = "default_eq_preset")]
    pub eq_preset: String,
    #[serde(default = "default_eq_gains")]
    pub eq_gains: Vec<f64>,
    #[serde(default = "default_visualizer")]
    pub visualizer_mode: String,
    #[serde(default = "default_true")]
    pub normalization: bool,
}

fn default_neg_one() -> i64 {
    -1
}
fn default_repeat() -> String {
    "all".to_string()
}
fn default_volume() -> f64 {
    0.85
}
fn default_speed() -> f64 {
    1.0
}
fn default_eq_preset() -> String {
    "flat".to_string()
}
fn default_eq_gains() -> Vec<f64> {
    vec![0.0; 10]
}
fn default_visualizer() -> String {
    "bars".to_string()
}
fn default_true() -> bool {
    true
}

impl Default for PlayerState {
    fn default() -> Self {
        Self {
            current_track_id: None,
            position_sec: 0.0,
            queue_ids: Vec::new(),
            queue_index: -1,
            shuffle: false,
            repeat: default_repeat(),
            volume: default_volume(),
            speed: default_speed(),
            crossfade_sec: 0.0,
            eq_enabled: false,
            eq_preset: default_eq_preset(),
            eq_gains: default_eq_gains(),
            visualizer_mode: default_visualizer(),
            normalization: true,
        }
    }
}

// Response DTOs
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StatsResponse {
    pub total: i64,
    pub unprocessed: i64,
    pub analyzed: i64,
    pub saved: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TaxonomiesResponse {
    pub decades: Vec<String>,
    pub decade_counts: HashMap<String, i64>,
    pub parent_genres: Vec<String>,
    pub parent_genre_counts: HashMap<String, i64>,
    pub missing_parent_count: i64,
    pub total_tracks: i64,
    pub genres: Vec<String>,
    pub sub_genres: Vec<String>,
    pub styles: Vec<String>,
    pub style_counts: HashMap<String, i64>,
    pub moods: Vec<String>,
    pub mood_counts: HashMap<String, i64>,
    pub standard_moods: Vec<String>,
    pub tempos: Vec<String>,
    pub tempo_counts: HashMap<String, i64>,
    pub liked_count: i64,
    pub parent_to_genres: HashMap<String, Vec<String>>,
    pub parent_to_subgenres: HashMap<String, Vec<String>>,
    pub genre_to_subgenres: HashMap<String, Vec<String>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixPreviewTrack {
    pub id: i64,
    pub title: String,
    pub artist: String,
    pub has_cover: i32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_v: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SmartMix {
    pub id: String,
    pub name: String,
    pub subtitle: String,
    pub description: String,
    pub category: String,
    pub filter_type: String,
    pub filter_value: String,
    pub badge: String,
    pub gradient: Vec<String>,
    pub track_count: usize,
    pub preview_tracks: Vec<MixPreviewTrack>,
    pub track_ids: Vec<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tracks: Option<Vec<Track>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SmartMixesResponse {
    pub style_mixes: Vec<SmartMix>,
    pub mood_mixes: Vec<SmartMix>,
    pub decade_mixes: Vec<SmartMix>,
    pub special_mixes: Vec<SmartMix>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SmartMixDetailResponse {
    pub mix: SmartMix,
    pub tracks: Vec<Track>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SongRadioResponse {
    pub seed: Track,
    pub seed_track: Track,
    pub name: String,
    pub subtitle: String,
    pub tracks: Vec<Track>,
    pub total: usize,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mode: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub era: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AlbumSummary {
    pub name: String,
    pub artist: String,
    pub year: Option<i32>,
    pub track_count: usize,
    pub total_duration: f64,
    pub cover_track_id: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_v: Option<String>,
    pub genres: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistSummary {
    pub name: String,
    pub track_count: usize,
    pub album_count: usize,
    pub cover_track_id: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_v: Option<String>,
    pub genres: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FolderSummary {
    pub path: String,
    pub relative_path: String,
    pub name: String,
    pub track_count: usize,
    pub cover_track_id: Option<i64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FoldersResponse {
    pub root_path: String,
    pub folders: Vec<FolderSummary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibraryPulse {
    pub total_tracks: i64,
    pub total_duration_sec: f64,
    pub tagged_count: i64,
    pub untagged_count: i64,
    pub liked_count: i64,
    pub active_library_name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HomeResponse {
    pub recent: Vec<Track>,
    pub top_played: Vec<Track>,
    pub quick_picks: Vec<Track>,
    pub top_artists: Vec<ArtistSummary>,
    pub library_pulse: LibraryPulse,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GenrePlayCount {
    pub name: String,
    pub plays: i64,
    pub seconds: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistPlayCount {
    pub name: String,
    pub plays: i64,
    pub seconds: f64,
    pub cover_track_id: Option<i64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ListeningStatsResponse {
    pub total_plays: i64,
    pub total_listen_seconds: f64,
    pub top_tracks: Vec<Track>,
    pub top_artists: Vec<ArtistPlayCount>,
    pub top_genres: Vec<GenrePlayCount>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SearchResponse {
    pub tracks: Vec<Track>,
    pub artists: Vec<ArtistSummary>,
    pub albums: Vec<AlbumSummary>,
    pub playlists: Vec<Playlist>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ExportTrackMetadata {
    pub relative_path: String,
    pub file_name: String,
    pub file_size: i64,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub release_year: Option<i32>,
    pub decade: Option<String>,
    pub parent_genre: Option<String>,
    pub genre: Option<String>,
    pub sub_genre: Option<String>,
    pub styles: Vec<String>,
    pub mood: Vec<String>,
    pub tags: Vec<String>,
    pub tempo: Option<String>,
    pub duration_ms: i64,
    pub has_cover: bool,
    pub ai_tagged: bool,
    pub is_liked: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ExportMetadataResponse {
    pub version: String,
    pub generated_at: String,
    pub library_root_name: String,
    pub total_tracks: usize,
    pub tagged_tracks: usize,
    pub unprocessed_count: usize,
    pub tracks: Vec<ExportTrackMetadata>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct TracksQueryParams {
    pub search: Option<String>,
    pub decade: Option<String>,
    pub parent_genre: Option<String>,
    pub genre: Option<String>,
    pub sub_genre: Option<String>,
    pub style: Option<String>,
    pub mood: Option<String>,
    pub tempo: Option<String>,
    pub is_liked: Option<String>,
    pub status: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub folder: Option<String>,
    pub library: Option<String>,
    pub library_id: Option<i64>,
    #[serde(default = "default_sort_by")]
    pub sort_by: String,
    #[serde(default = "default_sort_order")]
    pub sort_order: String,
}

fn default_sort_by() -> String {
    "id".to_string()
}

fn default_sort_order() -> String {
    "ASC".to_string()
}

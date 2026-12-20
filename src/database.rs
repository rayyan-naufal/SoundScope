use crate::config::{get_data_dir, load_settings};
use crate::lyrics::{
    delete_sidecar_lrc, extract_lyrics_for_file, parse_lrc, save_sidecar_lrc, LyricsResponse,
};
use crate::lyrics_providers::apply_lrc_offset;
use crate::models::*;
use crate::tag_reader::{read_tech_metadata, ScannedTrack};
use crate::taxonomy::{
    canonicalize_style_casing, compute_era_score, era_half_life, format_track_tags,
    genre_family_affinity, infer_mood_from_styles, infer_parent_from_genre,
    infer_tempo, infer_tempo_from_styles, normalize_era_mode, normalize_radio_mode,
    resolve_full_taxonomy, resolve_genre_hierarchy, STANDARD_MOODS,
};
use chrono::{Duration as ChronoDuration, Utc};
use r2d2::{Pool, PooledConnection};
use r2d2_sqlite::SqliteConnectionManager;
use regex::Regex;
use rusqlite::{params, Connection, OptionalExtension, Row};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::LazyLock;

pub type DbPool = Pool<SqliteConnectionManager>;
type DbConn = PooledConnection<SqliteConnectionManager>;

static RE_NORM_TEXT: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\[.*?\]|\(.*?\)|[^a-zA-Z0-9]").unwrap());
static RE_NORM_NUM: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"^[0-9]+[\s.\-_]+").unwrap());
static RE_NON_ALNUM: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[^a-zA-Z0-9]").unwrap());

fn get_conn(pool: &DbPool) -> Result<DbConn, rusqlite::Error> {
    pool.get().map_err(|e| {
        rusqlite::Error::SqliteFailure(
            rusqlite::ffi::Error::new(rusqlite::ffi::SQLITE_BUSY),
            Some(format!("DB pool error: {}", e)),
        )
    })
}

pub fn get_db_path() -> PathBuf {
    get_data_dir().join("music_catalog.db")
}

/// Creates a one-time pre-v3 backup copy of the SQLite database before running v3 migrations.
pub fn backup_db_once(db_path: &Path) -> Result<Option<PathBuf>, String> {
    if !db_path.is_file() {
        return Ok(None);
    }
    let meta = fs::metadata(db_path).map_err(|e| e.to_string())?;
    if meta.len() == 0 {
        return Ok(None);
    }
    let parent = db_path
        .parent()
        .ok_or_else(|| "Invalid DB path".to_string())?;
    let backups_dir = parent.join("backups");
    let stem = db_path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("music_catalog");
    let backup_path = backups_dir.join(format!("{}.pre_v3.db", stem));
    if backup_path.exists() {
        return Ok(Some(backup_path));
    }
    fs::create_dir_all(&backups_dir).map_err(|e| e.to_string())?;
    fs::copy(db_path, &backup_path).map_err(|e| e.to_string())?;
    Ok(Some(backup_path))
}

pub fn create_pool(db_path: &Path) -> DbPool {
    let manager = SqliteConnectionManager::file(db_path).with_init(|c| {
        c.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA synchronous = NORMAL;
             PRAGMA foreign_keys = ON;
             PRAGMA busy_timeout = 5000;",
        )
    });
    Pool::builder()
        .max_size(16)
        .build(manager)
        .expect("Failed to create SQLite connection pool")
}

pub fn normalize_root_path(path: &str) -> String {
    let trimmed = path.trim().replace("\\\\?\\", "");
    if trimmed.is_empty() {
        return String::new();
    }
    #[cfg(target_os = "windows")]
    let mut normalized = trimmed.replace('/', "\\");
    #[cfg(not(target_os = "windows"))]
    let mut normalized = trimmed;

    while normalized.len() > 3 && (normalized.ends_with('\\') || normalized.ends_with('/')) {
        normalized.pop();
    }
    normalized
}

pub fn library_name_from_path(root: &str) -> String {
    Path::new(root)
        .file_name()
        .and_then(|s| s.to_str())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| {
            if root.is_empty() {
                "Music Library".to_string()
            } else {
                root.to_string()
            }
        })
}

fn path_starts_with_root(file_path: &str, root: &str) -> bool {
    let fp = normalize_root_path(file_path);
    let rt = normalize_root_path(root);
    if fp.is_empty() || rt.is_empty() {
        return false;
    }
    #[cfg(target_os = "windows")]
    let (fp_cmp, rt_cmp) = (fp.to_lowercase(), rt.to_lowercase());
    #[cfg(not(target_os = "windows"))]
    let (fp_cmp, rt_cmp) = (fp, rt);

    if fp_cmp == rt_cmp {
        return true;
    }
    if let Some(rest) = fp_cmp.strip_prefix(&rt_cmp) {
        rest.starts_with('\\') || rest.starts_with('/')
    } else {
        false
    }
}

fn infer_root_for_file(file_path: &str, known_roots: &[String]) -> String {
    let mut best_match: Option<&String> = None;
    for r in known_roots {
        if path_starts_with_root(file_path, r) {
            if best_match.map(|b| r.len() > b.len()).unwrap_or(true) {
                best_match = Some(r);
            }
        }
    }
    if let Some(m) = best_match {
        return normalize_root_path(m);
    }
    Path::new(file_path)
        .parent()
        .map(|p| normalize_root_path(&p.to_string_lossy()))
        .unwrap_or_default()
}

pub fn init_db(pool: &DbPool) -> Result<(), rusqlite::Error> {
    let mut conn = get_conn(pool)?;

    conn.execute_batch(
        "
        CREATE TABLE IF NOT EXISTS tracks (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            file_path TEXT UNIQUE NOT NULL,
            file_name TEXT NOT NULL,
            file_size INTEGER DEFAULT 0,
            duration REAL DEFAULT 0,
            title TEXT,
            artist TEXT,
            album TEXT,
            release_year INTEGER,
            decade TEXT,
            parent_genre TEXT,
            genre TEXT,
            sub_genre TEXT,
            styles TEXT DEFAULT '[]',
            mood TEXT DEFAULT '[]',
            tags TEXT DEFAULT '[]',
            tempo TEXT,
            status TEXT DEFAULT 'unprocessed',
            has_cover INTEGER DEFAULT 0,
            ai_notes TEXT,
            is_liked INTEGER DEFAULT 0,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
        CREATE INDEX IF NOT EXISTS idx_file_path ON tracks(file_path);
        CREATE INDEX IF NOT EXISTS idx_decade ON tracks(decade);
        CREATE INDEX IF NOT EXISTS idx_parent_genre ON tracks(parent_genre);
        CREATE INDEX IF NOT EXISTS idx_status ON tracks(status);
        ",
    )?;

    // Idempotent column migrations
    let alter_stmts = [
        "ALTER TABLE tracks ADD COLUMN tempo TEXT",
        "ALTER TABLE tracks ADD COLUMN is_liked INTEGER DEFAULT 0",
        "ALTER TABLE tracks ADD COLUMN styles TEXT DEFAULT '[]'",
        "ALTER TABLE tracks ADD COLUMN mood TEXT DEFAULT '[]'",
        "ALTER TABLE tracks ADD COLUMN library_root TEXT",
        "ALTER TABLE tracks ADD COLUMN album_artist TEXT",
        "ALTER TABLE tracks ADD COLUMN track_number INTEGER",
        "ALTER TABLE tracks ADD COLUMN disc_number INTEGER",
        "ALTER TABLE tracks ADD COLUMN bitrate INTEGER",
        "ALTER TABLE tracks ADD COLUMN sample_rate INTEGER",
        "ALTER TABLE tracks ADD COLUMN codec TEXT",
        "ALTER TABLE tracks ADD COLUMN has_lyrics INTEGER DEFAULT 0",
        "ALTER TABLE tracks ADD COLUMN play_count INTEGER DEFAULT 0",
        "ALTER TABLE tracks ADD COLUMN last_played_at TEXT",
        "ALTER TABLE tracks ADD COLUMN skip_count INTEGER DEFAULT 0",
        "ALTER TABLE tracks ADD COLUMN replaygain_db REAL",
        "ALTER TABLE tracks ADD COLUMN cover_v TEXT",
    ];
    for sql in alter_stmts {
        let _ = conn.execute(sql, []);
    }

    conn.execute_batch(
        "
        CREATE INDEX IF NOT EXISTS idx_is_liked ON tracks(is_liked);
        CREATE INDEX IF NOT EXISTS idx_library_root ON tracks(library_root);
        CREATE INDEX IF NOT EXISTS idx_artist ON tracks(artist);
        CREATE INDEX IF NOT EXISTS idx_album ON tracks(album);
        CREATE INDEX IF NOT EXISTS idx_play_count ON tracks(play_count);
        CREATE INDEX IF NOT EXISTS idx_last_played_at ON tracks(last_played_at);

        CREATE TABLE IF NOT EXISTS playlists (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            description TEXT DEFAULT '',
            cover_url TEXT DEFAULT '',
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
        CREATE TABLE IF NOT EXISTS playlist_tracks (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            playlist_id INTEGER NOT NULL,
            track_id INTEGER NOT NULL,
            position INTEGER DEFAULT 0,
            added_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE,
            FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE CASCADE,
            UNIQUE(playlist_id, track_id)
        );
        CREATE INDEX IF NOT EXISTS idx_playlist_tracks ON playlist_tracks(playlist_id, position);

        CREATE TABLE IF NOT EXISTS libraries (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            root_path TEXT UNIQUE NOT NULL,
            is_active INTEGER DEFAULT 0,
            created_at TEXT DEFAULT CURRENT_TIMESTAMP,
            last_scanned_at TEXT
        );

        CREATE TABLE IF NOT EXISTS play_history (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            track_id INTEGER NOT NULL,
            played_at TEXT NOT NULL,
            duration_played REAL DEFAULT 0,
            completed INTEGER DEFAULT 1,
            source TEXT DEFAULT '',
            FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE CASCADE
        );
        CREATE INDEX IF NOT EXISTS idx_play_history_played_at ON play_history(played_at DESC);
        CREATE INDEX IF NOT EXISTS idx_play_history_track_id ON play_history(track_id);

        CREATE TABLE IF NOT EXISTS playback_state (
            id INTEGER PRIMARY KEY CHECK (id = 1),
            state_json TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS track_lyrics (
            track_id INTEGER PRIMARY KEY,
            plain TEXT NOT NULL DEFAULT '',
            lrc TEXT NOT NULL DEFAULT '',
            updated_at TEXT NOT NULL,
            FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE CASCADE
        );

        CREATE TABLE IF NOT EXISTS app_kv (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );
        ",
    )?;

    // Idempotent column migrations for track_lyrics (multi-provider online lyrics)
    for sql in [
        "ALTER TABLE track_lyrics ADD COLUMN source_provider TEXT",
        "ALTER TABLE track_lyrics ADD COLUMN offset_ms INTEGER DEFAULT 0",
    ] {
        let _ = conn.execute(sql, []);
    }

    sync_libraries_from_tracks(&mut conn)?;
    Ok(())
}

fn sync_libraries_from_tracks(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    let known_roots: Vec<String> = {
        let mut stmt = conn.prepare("SELECT root_path FROM libraries")?;
        let rows = stmt
            .query_map([], |r| r.get::<_, String>(0))?
            .filter_map(|r| r.ok())
            .collect();
        rows
    };

    // Backfill missing library_root on tracks
    let missing_rows: Vec<(i64, String)> = {
        let mut stmt = conn.prepare(
            "SELECT id, file_path FROM tracks WHERE library_root IS NULL OR library_root = ''",
        )?;
        let rows = stmt
            .query_map([], |r| Ok((r.get::<_, i64>(0)?, r.get::<_, String>(1)?)))?
            .filter_map(|r| r.ok())
            .collect();
        rows
    };

    if !missing_rows.is_empty() {
        let tx = conn.transaction()?;
        {
            let mut upd = tx.prepare("UPDATE tracks SET library_root = ? WHERE id = ?")?;
            for (id, fp) in &missing_rows {
                let root = infer_root_for_file(fp, &known_roots);
                if !root.is_empty() {
                    upd.execute(params![root, id])?;
                }
            }
        }
        tx.commit()?;
    }

    // Ensure every distinct library_root in tracks exists in libraries table
    let distinct_roots: Vec<String> = {
        let mut stmt = conn.prepare(
            "SELECT DISTINCT library_root FROM tracks WHERE library_root IS NOT NULL AND library_root != ''",
        )?;
        let rows = stmt
            .query_map([], |r| r.get::<_, String>(0))?
            .filter_map(|r| r.ok())
            .collect();
        rows
    };

    let now = Utc::now().to_rfc3339();
    for root in &distinct_roots {
        let norm = normalize_root_path(root);
        if norm.is_empty() {
            continue;
        }
        let name = library_name_from_path(&norm);
        conn.execute(
            "INSERT OR IGNORE INTO libraries (name, root_path, is_active, created_at) VALUES (?, ?, 0, ?)",
            params![name, norm, now],
        )?;
    }

    // Check if user explicitly selected "all" mode
    let explicit_all: bool = conn
        .query_row(
            "SELECT value FROM app_kv WHERE key = 'active_library_mode'",
            [],
            |r| r.get::<_, String>(0),
        )
        .optional()?
        .map(|v| v == "all")
        .unwrap_or(false);

    if explicit_all {
        return Ok(());
    }

    let active_count: i64 =
        conn.query_row("SELECT COUNT(*) FROM libraries WHERE is_active = 1", [], |r| r.get(0))?;

    if active_count == 0 {
        let libs: Vec<(i64, String)> = {
            let mut stmt = conn.prepare("SELECT id, root_path FROM libraries ORDER BY id ASC")?;
            let rows = stmt
                .query_map([], |r| Ok((r.get::<_, i64>(0)?, r.get::<_, String>(1)?)))?
                .filter_map(|r| r.ok())
                .collect();
            rows
        };

        if !libs.is_empty() {
            let settings = load_settings();
            let pref = normalize_root_path(&settings.default_music_dir);

            // Priority 1: configured default_music_dir if available on disk
            let mut chosen_id = libs
                .iter()
                .find(|(_, rp)| rp.eq_ignore_ascii_case(&pref) && Path::new(rp).is_dir())
                .map(|(id, _)| *id);

            // Priority 2: any available library on disk (e.g. C:\Users\VICTUS 16\Music\2020s)
            if chosen_id.is_none() {
                chosen_id = libs
                    .iter()
                    .find(|(_, rp)| Path::new(rp).is_dir())
                    .map(|(id, _)| *id);
            }

            // Priority 3: first library (e.g. synthetic test paths)
            if chosen_id.is_none() {
                chosen_id = libs.first().map(|(id, _)| *id);
            }

            if let Some(cid) = chosen_id {
                conn.execute("UPDATE libraries SET is_active = 0", [])?;
                conn.execute("UPDATE libraries SET is_active = 1 WHERE id = ?", params![cid])?;
            }
        }
    }

    Ok(())
}

/// Resolves the effective library_root filter from optional query overrides or active library.
/// Returns `Ok(None)` when viewing "all" libraries or when no library exists yet.
pub fn resolve_library_scope(
    pool: &DbPool,
    library_param: Option<&str>,
    library_id_param: Option<i64>,
) -> Result<Option<String>, rusqlite::Error> {
    let conn = get_conn(pool)?;

    if let Some(lib_str) = library_param {
        let trimmed = lib_str.trim();
        if trimmed.eq_ignore_ascii_case("all") {
            return Ok(None);
        }
        if !trimmed.is_empty() {
            if let Ok(parsed_id) = trimmed.parse::<i64>() {
                let root = conn
                    .query_row(
                        "SELECT root_path FROM libraries WHERE id = ?",
                        params![parsed_id],
                        |r| r.get::<_, String>(0),
                    )
                    .optional()?;
                return Ok(root);
            }
            return Ok(Some(normalize_root_path(trimmed)));
        }
    }

    if let Some(lib_id) = library_id_param {
        let root = conn
            .query_row(
                "SELECT root_path FROM libraries WHERE id = ?",
                params![lib_id],
                |r| r.get::<_, String>(0),
            )
            .optional()?;
        return Ok(root);
    }

    let explicit_all: bool = conn
        .query_row(
            "SELECT value FROM app_kv WHERE key = 'active_library_mode'",
            [],
            |r| r.get::<_, String>(0),
        )
        .optional()?
        .map(|v| v == "all")
        .unwrap_or(false);
    if explicit_all {
        return Ok(None);
    }

    let active_root = conn
        .query_row(
            "SELECT root_path FROM libraries WHERE is_active = 1 LIMIT 1",
            [],
            |r| r.get::<_, String>(0),
        )
        .optional()?;

    Ok(active_root)
}

pub fn get_active_library_info(pool: &DbPool) -> Result<Option<LibraryInfo>, rusqlite::Error> {
    let libs = get_libraries(pool)?;
    Ok(libs.libraries.into_iter().find(|l| l.is_active))
}

pub fn get_libraries(pool: &DbPool) -> Result<LibrariesResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let mut stmt = conn.prepare(
        "SELECT l.id, l.name, l.root_path, l.is_active, l.last_scanned_at,
                (SELECT COUNT(*) FROM tracks t WHERE t.library_root = l.root_path) as track_count
         FROM libraries l
         ORDER BY l.is_active DESC, track_count DESC, l.id ASC",
    )?;

    let mut active_library_id = None;
    let mut libraries = Vec::new();
    let rows = stmt.query_map([], |r| {
        let id: i64 = r.get(0)?;
        let name: String = r.get(1)?;
        let root_path: String = r.get(2)?;
        let is_active = r.get::<_, i32>(3)? == 1;
        let last_scanned_at: Option<String> = r.get(4)?;
        let track_count: i64 = r.get(5)?;
        let available = Path::new(&root_path).is_dir();
        Ok(LibraryInfo {
            id,
            name,
            root_path,
            is_active,
            available,
            track_count,
            last_scanned_at,
        })
    })?;

    for item in rows {
        let info = item?;
        if info.is_active {
            active_library_id = Some(info.id);
        }
        libraries.push(info);
    }

    Ok(LibrariesResponse {
        active_library_id,
        libraries,
    })
}

pub fn ensure_library_registered(
    pool: &DbPool,
    root_path: &str,
    activate: bool,
) -> Result<i64, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let norm = normalize_root_path(root_path);
    let name = library_name_from_path(&norm);
    let now = Utc::now().to_rfc3339();

    conn.execute(
        "INSERT INTO libraries (name, root_path, is_active, created_at, last_scanned_at)
         VALUES (?, ?, 0, ?, ?)
         ON CONFLICT(root_path) DO UPDATE SET last_scanned_at = excluded.last_scanned_at",
        params![name, norm, now, now],
    )?;

    let lib_id: i64 = conn.query_row(
        "SELECT id FROM libraries WHERE root_path = ?",
        params![norm],
        |r| r.get(0),
    )?;

    if activate {
        conn.execute("UPDATE libraries SET is_active = 0", [])?;
        conn.execute(
            "UPDATE libraries SET is_active = 1 WHERE id = ?",
            params![lib_id],
        )?;
        conn.execute(
            "INSERT OR REPLACE INTO app_kv (key, value) VALUES ('active_library_mode', 'single')",
            [],
        )?;
    }

    Ok(lib_id)
}

pub fn activate_library(
    pool: &DbPool,
    library_id: Option<i64>,
) -> Result<Option<Option<i64>>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    match library_id {
        None => {
            conn.execute("UPDATE libraries SET is_active = 0", [])?;
            conn.execute(
                "INSERT OR REPLACE INTO app_kv (key, value) VALUES ('active_library_mode', 'all')",
                [],
            )?;
            Ok(Some(None))
        }
        Some(id) => {
            let exists: Option<i64> = conn
                .query_row("SELECT id FROM libraries WHERE id = ?", params![id], |r| {
                    r.get(0)
                })
                .optional()?;
            if exists.is_none() {
                return Ok(None);
            }
            conn.execute("UPDATE libraries SET is_active = 0", [])?;
            conn.execute(
                "UPDATE libraries SET is_active = 1 WHERE id = ?",
                params![id],
            )?;
            conn.execute(
                "INSERT OR REPLACE INTO app_kv (key, value) VALUES ('active_library_mode', 'single')",
                [],
            )?;
            Ok(Some(Some(id)))
        }
    }
}

pub fn relocate_library(
    pool: &DbPool,
    library_id: i64,
    new_root_path: &str,
) -> Result<Option<(usize, LibraryInfo)>, rusqlite::Error> {
    let mut conn = get_conn(pool)?;
    let old_root_opt: Option<String> = conn
        .query_row(
            "SELECT root_path FROM libraries WHERE id = ?",
            params![library_id],
            |r| r.get(0),
        )
        .optional()?;

    let old_root = match old_root_opt {
        Some(r) => r,
        None => return Ok(None),
    };

    let new_root = normalize_root_path(new_root_path);
    let new_name = library_name_from_path(&new_root);
    let now = Utc::now().to_rfc3339();

    let rows: Vec<(i64, String)> = {
        let mut stmt = conn.prepare("SELECT id, file_path FROM tracks WHERE library_root = ?")?;
        let out = stmt
            .query_map(params![old_root], |r| {
                Ok((r.get::<_, i64>(0)?, r.get::<_, String>(1)?))
            })?
            .filter_map(|r| r.ok())
            .collect();
        out
    };

    let mut updated = 0usize;
    let tx = conn.transaction()?;
    {
        tx.execute(
            "UPDATE libraries SET root_path = ?, name = ? WHERE id = ?",
            params![new_root, new_name, library_id],
        )?;

        let mut upd =
            tx.prepare("UPDATE tracks SET file_path = ?, library_root = ?, updated_at = ? WHERE id = ?")?;
        let old_norm = normalize_root_path(&old_root);
        let old_low = old_norm.to_lowercase();

        for (tid, fp) in rows {
            let fp_norm = normalize_root_path(&fp);
            let new_fp = if fp_norm.to_lowercase().starts_with(&old_low) {
                let suffix = &fp_norm[old_norm.len()..];
                format!("{}{}", new_root, suffix)
            } else {
                let fname = Path::new(&fp)
                    .file_name()
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_default();
                Path::new(&new_root)
                    .join(fname)
                    .to_string_lossy()
                    .to_string()
            };
            upd.execute(params![new_fp, new_root, now, tid])?;
            updated += 1;
        }
    }
    tx.commit()?;

    let libs = get_libraries(pool)?;
    let info = libs
        .libraries
        .into_iter()
        .find(|l| l.id == library_id)
        .unwrap_or(LibraryInfo {
            id: library_id,
            name: new_name,
            root_path: new_root.clone(),
            is_active: false,
            available: Path::new(&new_root).is_dir(),
            track_count: updated as i64,
            last_scanned_at: None,
        });

    Ok(Some((updated, info)))
}

pub fn delete_library(pool: &DbPool, library_id: i64) -> Result<bool, rusqlite::Error> {
    let mut conn = get_conn(pool)?;
    let target: Option<(String, i32)> = conn
        .query_row(
            "SELECT root_path, is_active FROM libraries WHERE id = ?",
            params![library_id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;

    let (root_path, was_active) = match target {
        Some(t) => t,
        None => return Ok(false),
    };

    let tx = conn.transaction()?;
    tx.execute("DELETE FROM tracks WHERE library_root = ?", params![root_path])?;
    tx.execute("DELETE FROM libraries WHERE id = ?", params![library_id])?;
    tx.commit()?;

    if was_active == 1 {
        let mut conn2 = get_conn(pool)?;
        sync_libraries_from_tracks(&mut conn2)?;
    }

    Ok(true)
}

/// Offline enrichment for an active library:
/// 1) Infers missing mood & tempo from genre/parent_genre without overwriting existing values or status.
/// 2) Extracts missing tech metadata (album_artist, track_number, disc_number, bitrate, sample_rate,
///    codec, has_lyrics, replaygain_db, cover_v) from files existing on disk.
pub fn enrich_library_metadata(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<(usize, usize), rusqlite::Error> {
    let mut conn = get_conn(pool)?;

    // Part 1: Offline mood & tempo backfill
    let mood_candidates: Vec<(
        i64,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<String>,
    )> = {
        let sql = if scope_root.is_some() {
            "SELECT id, parent_genre, genre, sub_genre, decade, styles, mood, tempo, tags, status
             FROM tracks
             WHERE library_root = ?
               AND ((mood IS NULL OR mood = '' OR mood = '[]') OR (tempo IS NULL OR tempo = ''))"
        } else {
            "SELECT id, parent_genre, genre, sub_genre, decade, styles, mood, tempo, tags, status
             FROM tracks
             WHERE (mood IS NULL OR mood = '' OR mood = '[]') OR (tempo IS NULL OR tempo = '')"
        };
        let mut stmt = conn.prepare(sql)?;
        let mapper = |r: &Row| {
            Ok((
                r.get(0)?,
                r.get(1)?,
                r.get(2)?,
                r.get(3)?,
                r.get(4)?,
                r.get(5)?,
                r.get(6)?,
                r.get(7)?,
                r.get(8)?,
                r.get(9)?,
            ))
        };
        if let Some(root) = scope_root {
            stmt.query_map(params![root], mapper)?
                .filter_map(|r| r.ok())
                .collect()
        } else {
            stmt.query_map([], mapper)?
                .filter_map(|r| r.ok())
                .collect()
        }
    };

    let mut enriched_mood_tempo = 0usize;
    if !mood_candidates.is_empty() {
        let tx = conn.transaction()?;
        {
            let mut upd =
                tx.prepare("UPDATE tracks SET mood = ?, tempo = ?, tags = ? WHERE id = ?")?;
            for (id, p_opt, g_opt, sg_opt, dec_opt, styles_raw, mood_raw, tempo_opt, tags_raw, _) in
                mood_candidates
            {
                let mut styles: Vec<String> = parse_json_array(styles_raw.as_deref())
                    .into_iter()
                    .map(|s| canonicalize_style_casing(&s))
                    .collect();
                let clean_genre = g_opt
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(canonicalize_style_casing);
                let mut mood = parse_json_array(mood_raw.as_deref());
                let mut changed = false;

                // Gather ALL style signals (styles + sub_genre + genre) instead of only the first
                let mut all_style_tokens: Vec<String> = styles.clone();
                if let Some(ref sg) = sg_opt {
                    for part in sg.split(&[',', ';', '/'][..]) {
                        let t = canonicalize_style_casing(part);
                        if !t.is_empty() && !all_style_tokens.iter().any(|x| x.eq_ignore_ascii_case(&t)) {
                            all_style_tokens.push(t);
                        }
                    }
                }
                if let Some(ref g) = clean_genre {
                    if !all_style_tokens.iter().any(|x| x.eq_ignore_ascii_case(g)) {
                        all_style_tokens.push(g.clone());
                    }
                }

                if mood.is_empty() && (!all_style_tokens.is_empty() || p_opt.is_some()) {
                    mood = infer_mood_from_styles(&all_style_tokens, p_opt.as_deref());
                    changed = true;
                }

                let final_tempo = match tempo_opt.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
                    Some(existing) => {
                        let validated = infer_tempo_from_styles(
                            &all_style_tokens,
                            clean_genre.as_deref(),
                            sg_opt.as_deref(),
                            p_opt.as_deref(),
                            None,
                            Some(existing),
                        );
                        if validated != existing {
                            changed = true;
                        }
                        Some(validated)
                    }
                    None if !all_style_tokens.is_empty() || p_opt.is_some() => {
                        changed = true;
                        Some(infer_tempo_from_styles(
                            &all_style_tokens,
                            clean_genre.as_deref(),
                            sg_opt.as_deref(),
                            p_opt.as_deref(),
                            None,
                            None,
                        ))
                    }
                    None => None,
                };

                if styles.is_empty() && clean_genre.is_some() {
                    styles = vec![clean_genre.clone().unwrap()];
                }

                if changed {
                    let existing_tags = parse_json_array(tags_raw.as_deref());
                    let merged_tags = format_track_tags(
                        p_opt.as_deref(),
                        clean_genre.as_deref(),
                        sg_opt.as_deref(),
                        dec_opt.as_deref(),
                        Some(&existing_tags),
                        Some(&styles),
                        Some(&mood),
                    );
                    let mood_json =
                        serde_json::to_string(&mood).unwrap_or_else(|_| "[]".to_string());
                    let tags_json =
                        serde_json::to_string(&merged_tags).unwrap_or_else(|_| "[]".to_string());
                    upd.execute(params![mood_json, final_tempo, tags_json, id])?;
                    enriched_mood_tempo += 1;
                }
            }
        }
        tx.commit()?;
    }

    // Part 2: Disk tech metadata probe (only for rows missing codec or cover_v)
    let tech_candidates: Vec<(i64, String)> = {
        let sql = if scope_root.is_some() {
            "SELECT id, file_path FROM tracks
             WHERE library_root = ?
               AND (codec IS NULL OR codec = '' OR (has_cover = 1 AND (cover_v IS NULL OR cover_v = '')))"
        } else {
            "SELECT id, file_path FROM tracks
             WHERE codec IS NULL OR codec = '' OR (has_cover = 1 AND (cover_v IS NULL OR cover_v = ''))"
        };
        let mut stmt = conn.prepare(sql)?;
        if let Some(root) = scope_root {
            stmt.query_map(params![root], |r| Ok((r.get(0)?, r.get(1)?)))?
                .filter_map(|r| r.ok())
                .collect()
        } else {
            stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))?
                .filter_map(|r| r.ok())
                .collect()
        }
    };

    let mut tech_updates = Vec::new();
    for (id, fp) in tech_candidates {
        let p = Path::new(&fp);
        if p.is_file() {
            if let Some(tech) = read_tech_metadata(p) {
                tech_updates.push((id, tech));
            }
        }
    }

    let enriched_tech = tech_updates.len();
    if !tech_updates.is_empty() {
        let tx = conn.transaction()?;
        {
            let mut upd = tx.prepare(
                "UPDATE tracks SET
                    album_artist = COALESCE(?, album_artist),
                    track_number = COALESCE(?, track_number),
                    disc_number = COALESCE(?, disc_number),
                    bitrate = COALESCE(?, bitrate),
                    sample_rate = COALESCE(?, sample_rate),
                    codec = COALESCE(?, codec),
                    has_lyrics = CASE WHEN has_lyrics = 1 THEN 1 ELSE ? END,
                    replaygain_db = COALESCE(?, replaygain_db),
                    cover_v = COALESCE(?, cover_v),
                    has_cover = ?
                 WHERE id = ?",
            )?;
            for (id, tech) in tech_updates {
                upd.execute(params![
                    tech.album_artist,
                    tech.track_number,
                    tech.disc_number,
                    tech.bitrate,
                    tech.sample_rate,
                    tech.codec,
                    tech.has_lyrics,
                    tech.replaygain_db,
                    tech.cover_v,
                    tech.has_cover,
                    id
                ])?;
            }
        }
        tx.commit()?;
    }

    Ok((enriched_mood_tempo, enriched_tech))
}

#[derive(Debug, Clone, Default, serde::Serialize)]
pub struct TaxonomyCleanupReport {
    pub dry_run: bool,
    pub total_rows_updated: usize,
    pub bpm_tempo_fixed: usize,
    pub doom_metal_fixed: usize,
    pub pop_mood_fixed: usize,
    pub casing_fixed: usize,
    pub multi_style_mood_fixed: usize,
    pub sample_changes: Vec<String>,
}

/// One-time safe offline taxonomy cleanup targeting known Phase 1 defects without
/// touching `status`, `is_liked`, `play_count`, or unrelated analyzed rows.
pub fn cleanup_taxonomy_metadata(
    pool: &DbPool,
    dry_run: bool,
) -> Result<TaxonomyCleanupReport, rusqlite::Error> {
    let mut conn = get_conn(pool)?;
    let mut report = TaxonomyCleanupReport {
        dry_run,
        ..Default::default()
    };

    let rows: Vec<Track> = {
        let mut stmt = conn.prepare("SELECT * FROM tracks ORDER BY id ASC")?;
        let collected: Vec<Track> = stmt
            .query_map([], row_to_track)?
            .filter_map(|r| r.ok())
            .collect();
        collected
    };

    let mut updates: Vec<(i64, Option<String>, Vec<String>, Vec<String>, Option<String>, Vec<String>)> =
        Vec::new();

    for t in rows {
        let orig_genre = t.genre.clone();
        let orig_styles = t.styles.clone();
        let orig_mood = t.mood.clone();
        let orig_tempo = t.tempo.clone();
        let orig_tags = t.tags.clone();

        let new_genre = orig_genre.as_deref().map(canonicalize_style_casing);
        let new_styles: Vec<String> = orig_styles
            .iter()
            .map(|s| canonicalize_style_casing(s))
            .collect();
        let mut new_mood = orig_mood.clone();
        let mut new_tempo = orig_tempo.clone();

        let mut row_changed = false;
        let mut old_moods_to_strip: HashSet<String> = HashSet::new();
        let mut old_casing_to_strip: HashSet<String> = HashSet::new();

        // 1. Casing normalization (e.g. "Edm" -> "EDM")
        if orig_genre != new_genre || orig_styles != new_styles {
            if let Some(ref og) = orig_genre {
                if new_genre.as_deref() != Some(og.as_str()) {
                    old_casing_to_strip.insert(og.clone());
                }
            }
            for os in &orig_styles {
                if canonicalize_style_casing(os) != *os {
                    old_casing_to_strip.insert(os.clone());
                }
            }
            report.casing_fixed += 1;
            row_changed = true;
        }

        // Gather ALL style signals (styles + sub_genre + genre)
        let mut all_style_tokens: Vec<String> = new_styles.clone();
        if let Some(ref sg) = t.sub_genre {
            for part in sg.split(&[',', ';', '/'][..]) {
                let c = canonicalize_style_casing(part);
                if !c.is_empty() && !all_style_tokens.iter().any(|x| x.eq_ignore_ascii_case(&c)) {
                    all_style_tokens.push(c);
                }
            }
        }
        if let Some(ref g) = new_genre {
            if !g.is_empty() && !all_style_tokens.iter().any(|x| x.eq_ignore_ascii_case(g)) {
                all_style_tokens.push(g.clone());
            }
        }

        // 2. BPM-vs-tempo label validation (fixes 568 mismatches in All Music, preserving '+' suffix)
        if let Some(ref cur_tempo) = orig_tempo {
            let trimmed = cur_tempo.trim();
            if !trimmed.is_empty() && trimmed.to_lowercase().contains("bpm") {
                let re_derived = infer_tempo(None, None, None, Some(trimmed));
                if re_derived != trimmed {
                    new_tempo = Some(re_derived);
                    report.bpm_tempo_fixed += 1;
                    row_changed = true;
                }
            }
        }

        // 3. Doom Metal tempo & mood fix (Black Sabbath / Proto-Doom / Psychedelic Doom)
        let is_doom_metal = t
            .parent_genre
            .as_deref()
            .map(|p| p.eq_ignore_ascii_case("metal"))
            .unwrap_or(false)
            && all_style_tokens
                .iter()
                .any(|s| s.to_lowercase().contains("doom"));
        if is_doom_metal {
            let has_bpm = new_tempo
                .as_deref()
                .map(|s| s.to_lowercase().contains("bpm"))
                .unwrap_or(false);
            if !has_bpm && new_tempo.as_deref() != Some("Slow") {
                new_tempo = Some("Slow".to_string());
                let inferred = infer_mood_from_styles(&all_style_tokens, t.parent_genre.as_deref());
                if inferred != orig_mood {
                    for m in &orig_mood {
                        old_moods_to_strip.insert(m.to_lowercase());
                    }
                    new_mood = inferred;
                }
                report.doom_metal_fixed += 1;
                row_changed = true;
            }
        }

        // 4. Plain Pop ["Chill", "Dreamy"] bug fix (from reversed key.contains("pop") -> "bedroom pop")
        let is_pop_genre = new_genre
            .as_deref()
            .map(|g| g.eq_ignore_ascii_case("pop"))
            .unwrap_or(false);
        let is_chill_dreamy = orig_mood.len() == 2
            && orig_mood.iter().any(|m| m.eq_ignore_ascii_case("chill"))
            && orig_mood.iter().any(|m| m.eq_ignore_ascii_case("dreamy"));
        if is_pop_genre && is_chill_dreamy {
            let inferred = infer_mood_from_styles(&all_style_tokens, t.parent_genre.as_deref());
            let old_set: HashSet<String> = orig_mood.iter().map(|m| m.to_lowercase()).collect();
            let new_set: HashSet<String> = inferred.iter().map(|m| m.to_lowercase()).collect();
            if old_set != new_set {
                for m in &orig_mood {
                    old_moods_to_strip.insert(m.to_lowercase());
                }
                new_mood = inferred;
                report.pop_mood_fixed += 1;
                row_changed = true;
            }
        }

        // 5. Unprocessed multi-style tracks missing mood signal from secondary styles (e.g. ID 633 $uicideboy$)
        if t.status.eq_ignore_ascii_case("unprocessed") && all_style_tokens.len() > 1 {
            let inferred = infer_mood_from_styles(&all_style_tokens, t.parent_genre.as_deref());
            let old_set: HashSet<String> = new_mood.iter().map(|m| m.to_lowercase()).collect();
            let new_set: HashSet<String> = inferred.iter().map(|m| m.to_lowercase()).collect();
            if old_set != new_set {
                for m in &new_mood {
                    old_moods_to_strip.insert(m.to_lowercase());
                }
                new_mood = inferred;
                report.multi_style_mood_fixed += 1;
                row_changed = true;
            }
        }

        if row_changed {
            // Preserve genuine extra tags while dropping stale replaced moods/casing tokens
            let new_mood_set: HashSet<String> =
                new_mood.iter().map(|m| m.to_lowercase()).collect();
            let filtered_extra: Vec<String> = orig_tags
                .iter()
                .filter(|tg| {
                    let low = tg.to_lowercase();
                    if old_moods_to_strip.contains(&low) && !new_mood_set.contains(&low) {
                        return false;
                    }
                    if old_casing_to_strip.iter().any(|oc| oc == *tg) {
                        return false;
                    }
                    true
                })
                .cloned()
                .collect();

            let new_tags = format_track_tags(
                t.parent_genre.as_deref(),
                new_genre.as_deref(),
                t.sub_genre.as_deref(),
                t.decade.as_deref(),
                Some(&filtered_extra),
                Some(&new_styles),
                Some(&new_mood),
            );

            if report.sample_changes.len() < 25 {
                report.sample_changes.push(format!(
                    "id={} ({} - {}): genre {:?}->{:?} mood {:?}->{:?} tempo {:?}->{:?}",
                    t.id,
                    t.artist.as_deref().unwrap_or(""),
                    t.title.as_deref().unwrap_or(""),
                    orig_genre,
                    new_genre,
                    orig_mood,
                    new_mood,
                    orig_tempo,
                    new_tempo
                ));
            }
            updates.push((t.id, new_genre, new_styles, new_mood, new_tempo, new_tags));
        }
    }

    report.total_rows_updated = updates.len();

    if !dry_run && !updates.is_empty() {
        let tx = conn.transaction()?;
        {
            let mut upd = tx.prepare(
                "UPDATE tracks SET genre = ?, styles = ?, mood = ?, tempo = ?, tags = ? WHERE id = ?",
            )?;
            for (id, g, styles, mood, tempo, tags) in updates {
                let styles_json =
                    serde_json::to_string(&styles).unwrap_or_else(|_| "[]".to_string());
                let mood_json = serde_json::to_string(&mood).unwrap_or_else(|_| "[]".to_string());
                let tags_json = serde_json::to_string(&tags).unwrap_or_else(|_| "[]".to_string());
                upd.execute(params![g, styles_json, mood_json, tempo, tags_json, id])?;
            }
        }
        tx.commit()?;
    }

    Ok(report)
}

fn parse_json_array(s: Option<&str>) -> Vec<String> {
    match s {
        Some(raw) if !raw.trim().is_empty() => {
            serde_json::from_str::<Vec<String>>(raw).unwrap_or_default()
        }
        _ => Vec::new(),
    }
}

pub fn row_to_track(row: &Row) -> Result<Track, rusqlite::Error> {
    let id: i64 = row.get("id")?;
    let file_path: String = row.get("file_path")?;
    let file_name: String = row.get("file_name")?;
    let file_size: i64 = row.get("file_size")?;
    let duration: f64 = row.get("duration")?;
    let title: Option<String> = row.get("title")?;
    let artist: Option<String> = row.get("artist")?;
    let album: Option<String> = row.get("album")?;
    let release_year: Option<i32> = row.get("release_year")?;
    let decade: Option<String> = row.get("decade")?;
    let parent_genre: Option<String> = row.get("parent_genre")?;
    let genre: Option<String> = row.get("genre")?;
    let sub_genre: Option<String> = row.get("sub_genre")?;
    let styles_raw: Option<String> = row.get("styles")?;
    let mood_raw: Option<String> = row.get("mood")?;
    let tags_raw: Option<String> = row.get("tags")?;
    let tempo: Option<String> = row.get("tempo")?;
    let status: String = row.get("status")?;
    let has_cover: i32 = row.get("has_cover")?;
    let ai_notes: Option<String> = row.get("ai_notes")?;
    let is_liked: i32 = row.get::<_, Option<i32>>("is_liked")?.unwrap_or(0);
    let created_at: Option<String> = row.get("created_at")?;
    let updated_at: Option<String> = row.get("updated_at")?;

    let library_root: Option<String> = row.get("library_root").unwrap_or(None);
    let album_artist: Option<String> = row.get("album_artist").unwrap_or(None);
    let track_number: Option<i32> = row.get("track_number").unwrap_or(None);
    let disc_number: Option<i32> = row.get("disc_number").unwrap_or(None);
    let bitrate: Option<i32> = row.get("bitrate").unwrap_or(None);
    let sample_rate: Option<i32> = row.get("sample_rate").unwrap_or(None);
    let codec: Option<String> = row.get("codec").unwrap_or(None);
    let has_lyrics: i32 = row
        .get::<_, Option<i32>>("has_lyrics")
        .unwrap_or(None)
        .unwrap_or(0);
    let play_count: i64 = row
        .get::<_, Option<i64>>("play_count")
        .unwrap_or(None)
        .unwrap_or(0);
    let last_played_at: Option<String> = row.get("last_played_at").unwrap_or(None);
    let replaygain_db: Option<f64> = row.get("replaygain_db").unwrap_or(None);
    let cover_v: Option<String> = row.get("cover_v").unwrap_or(None);

    let mut styles = parse_json_array(styles_raw.as_deref());
    if styles.is_empty() {
        if let Some(ref g) = genre {
            if !g.trim().is_empty() {
                styles.push(g.trim().to_string());
            }
        }
        if let Some(ref sg) = sub_genre {
            for part in sg.split(',') {
                let clean = part.trim();
                if !clean.is_empty() && !styles.iter().any(|s| s.eq_ignore_ascii_case(clean)) {
                    styles.push(clean.to_string());
                }
            }
        }
    }

    let mood = parse_json_array(mood_raw.as_deref());
    let tags = parse_json_array(tags_raw.as_deref());

    Ok(Track {
        id,
        file_path,
        file_name,
        file_size,
        duration,
        title,
        artist,
        album,
        release_year,
        decade,
        parent_genre,
        genre,
        sub_genre,
        styles,
        mood,
        tags,
        tempo,
        status,
        has_cover,
        ai_notes,
        is_liked,
        created_at,
        updated_at,
        radio_score: None,
        library_root,
        album_artist,
        track_number,
        disc_number,
        bitrate,
        sample_rate,
        codec,
        has_lyrics,
        play_count,
        last_played_at,
        replaygain_db,
        cover_v,
    })
}

pub fn get_track(pool: &DbPool, track_id: i64) -> Result<Option<Track>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let mut stmt = conn.prepare("SELECT * FROM tracks WHERE id = ?")?;
    let mut rows = stmt.query(params![track_id])?;
    if let Some(row) = rows.next()? {
        Ok(Some(row_to_track(row)?))
    } else {
        Ok(None)
    }
}

pub fn get_stats(pool: &DbPool) -> Result<StatsResponse, rusqlite::Error> {
    let scope = resolve_library_scope(pool, None, None)?;
    get_stats_scoped(pool, scope.as_deref())
}

pub fn get_stats_scoped(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<StatsResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    if let Some(root) = scope_root {
        let total: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE library_root = ?",
            params![root],
            |r| r.get(0),
        )?;
        let unprocessed: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE library_root = ? AND status = 'unprocessed'",
            params![root],
            |r| r.get(0),
        )?;
        let analyzed: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE library_root = ? AND status = 'analyzed'",
            params![root],
            |r| r.get(0),
        )?;
        let saved: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE library_root = ? AND status = 'saved'",
            params![root],
            |r| r.get(0),
        )?;
        Ok(StatsResponse {
            total,
            unprocessed,
            analyzed,
            saved,
        })
    } else {
        let total: i64 = conn.query_row("SELECT COUNT(*) FROM tracks", [], |r| r.get(0))?;
        let unprocessed: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE status = 'unprocessed'",
            [],
            |r| r.get(0),
        )?;
        let analyzed: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE status = 'analyzed'",
            [],
            |r| r.get(0),
        )?;
        let saved: i64 = conn.query_row(
            "SELECT COUNT(*) FROM tracks WHERE status = 'saved'",
            [],
            |r| r.get(0),
        )?;
        Ok(StatsResponse {
            total,
            unprocessed,
            analyzed,
            saved,
        })
    }
}

pub fn clear_all_tracks(pool: &DbPool) -> Result<(), rusqlite::Error> {
    let conn = get_conn(pool)?;
    conn.execute("DELETE FROM tracks", [])?;
    let _ = conn.execute("DELETE FROM sqlite_sequence WHERE name = 'tracks'", []);
    Ok(())
}

pub fn clear_tracks_scoped(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<usize, rusqlite::Error> {
    let conn = get_conn(pool)?;
    if let Some(root) = scope_root {
        let deleted = conn.execute("DELETE FROM tracks WHERE library_root = ?", params![root])?;
        Ok(deleted)
    } else {
        let deleted = conn.execute("DELETE FROM tracks", [])?;
        let _ = conn.execute("DELETE FROM sqlite_sequence WHERE name = 'tracks'", []);
        Ok(deleted)
    }
}

pub fn toggle_track_like(
    pool: &DbPool,
    track_id: i64,
    desired_val: Option<i32>,
) -> Result<i32, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let current_val: i32 = conn
        .query_row(
            "SELECT COALESCE(is_liked, 0) FROM tracks WHERE id = ?",
            params![track_id],
            |r| r.get(0),
        )
        .unwrap_or(0);

    let new_val = match desired_val {
        Some(v) => {
            if v == 1 {
                1
            } else {
                0
            }
        }
        None => {
            if current_val == 1 {
                0
            } else {
                1
            }
        }
    };

    let now = Utc::now().to_rfc3339();
    conn.execute(
        "UPDATE tracks SET is_liked = ?, updated_at = ? WHERE id = ?",
        params![new_val, now, track_id],
    )?;

    Ok(new_val)
}

pub fn mark_track_saved(pool: &DbPool, track_id: i64) -> Result<(), rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();
    conn.execute(
        "UPDATE tracks SET status = 'saved', updated_at = ? WHERE id = ?",
        params![now, track_id],
    )?;
    Ok(())
}

fn upsert_scanned_track_on_conn(
    conn: &Connection,
    scanned: &ScannedTrack,
    default_root: Option<&str>,
) -> Result<i64, rusqlite::Error> {
    let now = Utc::now().to_rfc3339();
    let lib_root = scanned
        .library_root
        .as_deref()
        .or(default_root)
        .map(normalize_root_path)
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| {
            Path::new(&scanned.file_path)
                .parent()
                .map(|p| normalize_root_path(&p.to_string_lossy()))
                .unwrap_or_default()
        });

    let existing = conn
        .query_row(
            "SELECT id, status, release_year, decade, parent_genre, genre, sub_genre, styles, mood, tags, tempo
             FROM tracks WHERE file_path = ?",
            params![&scanned.file_path],
            |row| {
                Ok((
                    row.get::<_, i64>(0)?,
                    row.get::<_, String>(1)?,
                    row.get::<_, Option<i32>>(2)?,
                    row.get::<_, Option<String>>(3)?,
                    row.get::<_, Option<String>>(4)?,
                    row.get::<_, Option<String>>(5)?,
                    row.get::<_, Option<String>>(6)?,
                    row.get::<_, Option<String>>(7)?,
                    row.get::<_, Option<String>>(8)?,
                    row.get::<_, Option<String>>(9)?,
                    row.get::<_, Option<String>>(10)?,
                ))
            },
        )
        .optional()?;

    if let Some((
        track_id,
        _status,
        year,
        decade,
        p_genre,
        genre,
        sub_genre,
        styles_raw,
        mood_raw,
        tags_raw,
        tempo,
    )) = existing
    {
        let final_year = year.or(scanned.release_year);
        let final_decade = decade.or(scanned.decade.clone());
        let final_parent = p_genre.or(scanned.parent_genre.clone());
        let final_genre = genre.or(scanned.genre.clone());
        let final_sub = sub_genre.or(scanned.sub_genre.clone());
        let final_tempo = tempo.or(scanned.tempo.clone());

        let current_styles = parse_json_array(styles_raw.as_deref());
        let current_mood = parse_json_array(mood_raw.as_deref());
        let mood_to_use = if !current_mood.is_empty() {
            current_mood
        } else {
            scanned.mood.clone()
        };
        let current_tags = parse_json_array(tags_raw.as_deref());
        let tags_to_use = if !current_tags.is_empty() {
            current_tags
        } else {
            scanned.tags.clone()
        };

        let formatted_tags = format_track_tags(
            final_parent.as_deref(),
            final_genre.as_deref(),
            final_sub.as_deref(),
            final_decade.as_deref(),
            Some(&tags_to_use),
            Some(&current_styles),
            Some(&mood_to_use),
        );
        let mood_json = serde_json::to_string(&mood_to_use).unwrap_or_else(|_| "[]".to_string());
        let tags_json = serde_json::to_string(&formatted_tags).unwrap_or_else(|_| "[]".to_string());

        conn.execute(
            "UPDATE tracks SET
                file_name = ?,
                file_size = ?,
                duration = ?,
                title = COALESCE(title, ?),
                artist = COALESCE(artist, ?),
                album = COALESCE(album, ?),
                album_artist = COALESCE(?, album_artist),
                track_number = COALESCE(?, track_number),
                disc_number = COALESCE(?, disc_number),
                has_cover = ?,
                release_year = ?,
                decade = ?,
                parent_genre = ?,
                genre = ?,
                sub_genre = ?,
                mood = ?,
                tags = ?,
                tempo = ?,
                bitrate = COALESCE(?, bitrate),
                sample_rate = COALESCE(?, sample_rate),
                codec = COALESCE(?, codec),
                has_lyrics = CASE WHEN has_lyrics = 1 THEN 1 ELSE ? END,
                replaygain_db = COALESCE(?, replaygain_db),
                cover_v = COALESCE(?, cover_v),
                library_root = ?,
                updated_at = ?
            WHERE id = ?",
            params![
                &scanned.file_name,
                scanned.file_size,
                scanned.duration,
                &scanned.title,
                &scanned.artist,
                &scanned.album,
                &scanned.album_artist,
                scanned.track_number,
                scanned.disc_number,
                scanned.has_cover,
                final_year,
                final_decade,
                final_parent,
                final_genre,
                final_sub,
                mood_json,
                tags_json,
                final_tempo,
                scanned.bitrate,
                scanned.sample_rate,
                &scanned.codec,
                scanned.has_lyrics,
                scanned.replaygain_db,
                &scanned.cover_v,
                lib_root,
                now,
                track_id
            ],
        )?;

        Ok(track_id)
    } else {
        let mut initial_styles = Vec::new();
        if let Some(ref g) = scanned.genre {
            if !g.trim().is_empty() {
                initial_styles.push(g.trim().to_string());
            }
        }
        if let Some(ref sg) = scanned.sub_genre {
            for part in sg.split(',') {
                let c = part.trim();
                if !c.is_empty() && !initial_styles.iter().any(|s| s.eq_ignore_ascii_case(c)) {
                    initial_styles.push(c.to_string());
                }
            }
        }
        let formatted_tags = format_track_tags(
            scanned.parent_genre.as_deref(),
            scanned.genre.as_deref(),
            scanned.sub_genre.as_deref(),
            scanned.decade.as_deref(),
            Some(&scanned.tags),
            Some(&initial_styles),
            Some(&scanned.mood),
        );
        let styles_json =
            serde_json::to_string(&initial_styles).unwrap_or_else(|_| "[]".to_string());
        let mood_json = serde_json::to_string(&scanned.mood).unwrap_or_else(|_| "[]".to_string());
        let tags_json = serde_json::to_string(&formatted_tags).unwrap_or_else(|_| "[]".to_string());

        let status = if scanned.status.is_empty() {
            "unprocessed"
        } else {
            scanned.status.as_str()
        };

        conn.execute(
            "INSERT INTO tracks (
                file_path, file_name, file_size, duration,
                title, artist, album, album_artist, track_number, disc_number,
                release_year, decade, parent_genre, genre, sub_genre,
                styles, mood, tags, tempo, status, has_cover,
                bitrate, sample_rate, codec, has_lyrics, replaygain_db, cover_v,
                library_root, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            params![
                &scanned.file_path,
                &scanned.file_name,
                scanned.file_size,
                scanned.duration,
                &scanned.title,
                &scanned.artist,
                &scanned.album,
                &scanned.album_artist,
                scanned.track_number,
                scanned.disc_number,
                scanned.release_year,
                &scanned.decade,
                &scanned.parent_genre,
                &scanned.genre,
                &scanned.sub_genre,
                styles_json,
                mood_json,
                tags_json,
                &scanned.tempo,
                status,
                scanned.has_cover,
                scanned.bitrate,
                scanned.sample_rate,
                &scanned.codec,
                scanned.has_lyrics,
                scanned.replaygain_db,
                &scanned.cover_v,
                lib_root,
                now
            ],
        )?;

        Ok(conn.last_insert_rowid())
    }
}

pub fn upsert_scanned_track(
    pool: &DbPool,
    scanned: &ScannedTrack,
) -> Result<i64, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let id = upsert_scanned_track_on_conn(&conn, scanned, None)?;
    let lib_root = scanned
        .library_root
        .as_deref()
        .map(normalize_root_path)
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| {
            Path::new(&scanned.file_path)
                .parent()
                .map(|p| normalize_root_path(&p.to_string_lossy()))
                .unwrap_or_default()
        });
    if !lib_root.is_empty() {
        let name = library_name_from_path(&lib_root);
        let now = Utc::now().to_rfc3339();
        conn.execute(
            "INSERT OR IGNORE INTO libraries (name, root_path, is_active, created_at) VALUES (?, ?, 0, ?)",
            params![name, lib_root, now],
        )?;
        let active_count: i64 =
            conn.query_row("SELECT COUNT(*) FROM libraries WHERE is_active = 1", [], |r| {
                r.get(0)
            })?;
        if active_count == 0 {
            conn.execute(
                "UPDATE libraries SET is_active = 1 WHERE root_path = ?",
                params![lib_root],
            )?;
        }
    }
    Ok(id)
}

/// Inserts/updates a full directory scan inside a single SQLite transaction.
pub fn upsert_scanned_tracks_batch(
    pool: &DbPool,
    tracks: &[ScannedTrack],
    root_dir: &str,
) -> Result<usize, rusqlite::Error> {
    let mut conn = get_conn(pool)?;
    let norm_root = normalize_root_path(root_dir);
    let tx = conn.transaction()?;
    let mut count = 0usize;
    for t in tracks {
        if upsert_scanned_track_on_conn(&tx, t, Some(&norm_root)).is_ok() {
            count += 1;
        }
    }
    tx.commit()?;
    let _ = ensure_library_registered(pool, &norm_root, true);
    Ok(count)
}

pub fn update_track_ai_tags(
    pool: &DbPool,
    track_id: i64,
    data: &TagUpdate,
    status: &str,
) -> Result<(), rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();

    let existing = conn
        .query_row(
            "SELECT title, artist, album, album_artist, track_number, disc_number,
                    release_year, decade, parent_genre, genre, sub_genre, styles, mood, tags, tempo, ai_notes
             FROM tracks WHERE id = ?",
            params![track_id],
            |r| {
                Ok((
                    r.get::<_, Option<String>>(0)?,
                    r.get::<_, Option<String>>(1)?,
                    r.get::<_, Option<String>>(2)?,
                    r.get::<_, Option<String>>(3)?,
                    r.get::<_, Option<i32>>(4)?,
                    r.get::<_, Option<i32>>(5)?,
                    r.get::<_, Option<i32>>(6)?,
                    r.get::<_, Option<String>>(7)?,
                    r.get::<_, Option<String>>(8)?,
                    r.get::<_, Option<String>>(9)?,
                    r.get::<_, Option<String>>(10)?,
                    r.get::<_, Option<String>>(11)?,
                    r.get::<_, Option<String>>(12)?,
                    r.get::<_, Option<String>>(13)?,
                    r.get::<_, Option<String>>(14)?,
                    r.get::<_, Option<String>>(15)?,
                ))
            },
        )
        .optional()?;

    let (
        ex_title,
        ex_artist,
        ex_album,
        ex_album_artist,
        ex_track_num,
        ex_disc_num,
        ex_year,
        ex_decade,
        ex_parent,
        ex_genre,
        ex_sub,
        ex_styles_raw,
        ex_mood_raw,
        ex_tags_raw,
        ex_tempo,
        ex_notes,
    ) = match existing {
        Some(tuple) => tuple,
        None => return Ok(()),
    };

    let title = data.title.clone().or(ex_title);
    let artist = data.artist.clone().or(ex_artist);
    let album = data.album.clone().or(ex_album);
    let album_artist = data.album_artist.clone().or(ex_album_artist);
    let track_number = data.track_number.or(ex_track_num);
    let disc_number = data.disc_number.or(ex_disc_num);
    let release_year = data.release_year.or(ex_year);
    let decade = data
        .decade
        .clone()
        .or_else(|| {
            if data.release_year.is_some() {
                release_year.map(|yr| format!("{}s", (yr / 10) * 10))
            } else {
                ex_decade
            }
        })
        .or_else(|| release_year.map(|yr| format!("{}s", (yr / 10) * 10)));
    let parent_in = data.parent_genre.clone().or(ex_parent);
    let genre_in = data.genre.clone().or(ex_genre);
    let sub_genre_in = data.sub_genre.clone().or(ex_sub);
    let tempo = data.tempo.clone().or(ex_tempo);
    let ai_notes = data.ai_notes.clone().or(ex_notes);

    let styles_in = data
        .styles
        .clone()
        .unwrap_or_else(|| parse_json_array(ex_styles_raw.as_deref()));
    let mood_in = data
        .mood
        .clone()
        .unwrap_or_else(|| parse_json_array(ex_mood_raw.as_deref()));
    let existing_tags = parse_json_array(ex_tags_raw.as_deref());
    let tags_to_use = data.tags.as_ref().unwrap_or(&existing_tags);

    let resolved = resolve_full_taxonomy(
        parent_in.as_deref(),
        genre_in.as_deref(),
        sub_genre_in.as_deref(),
        Some(&styles_in),
        Some(&mood_in),
    );

    let final_tags = format_track_tags(
        resolved.parent_genre.as_deref(),
        resolved.genre.as_deref(),
        resolved.sub_genre.as_deref(),
        decade.as_deref(),
        Some(tags_to_use),
        Some(&resolved.styles),
        Some(&resolved.mood),
    );

    let styles_json = serde_json::to_string(&resolved.styles).unwrap_or_else(|_| "[]".to_string());
    let mood_json = serde_json::to_string(&resolved.mood).unwrap_or_else(|_| "[]".to_string());
    let tags_json = serde_json::to_string(&final_tags).unwrap_or_else(|_| "[]".to_string());

    conn.execute(
        "UPDATE tracks SET
            title = ?,
            artist = ?,
            album = ?,
            album_artist = ?,
            track_number = ?,
            disc_number = ?,
            release_year = ?,
            decade = ?,
            parent_genre = ?,
            genre = ?,
            sub_genre = ?,
            styles = ?,
            mood = ?,
            tags = ?,
            tempo = ?,
            status = ?,
            ai_notes = ?,
            updated_at = ?
        WHERE id = ?",
        params![
            title,
            artist,
            album,
            album_artist,
            track_number,
            disc_number,
            release_year,
            decade,
            resolved.parent_genre,
            resolved.genre,
            resolved.sub_genre,
            styles_json,
            mood_json,
            tags_json,
            tempo,
            status,
            ai_notes,
            now,
            track_id
        ],
    )?;

    Ok(())
}

pub fn batch_update_tracks(
    pool: &DbPool,
    track_ids: &[i64],
    updates: &TagUpdate,
) -> Result<usize, rusqlite::Error> {
    let mut updated = 0usize;
    for &tid in track_ids {
        if get_track(pool, tid)?.is_some() {
            update_track_ai_tags(pool, tid, updates, "analyzed")?;
            updated += 1;
        }
    }
    Ok(updated)
}

pub fn backfill_missing_parent_genres(pool: &DbPool) -> Result<usize, rusqlite::Error> {
    let scope = resolve_library_scope(pool, None, None)?;
    backfill_missing_parent_genres_scoped(pool, scope.as_deref())
}

pub fn backfill_missing_parent_genres_scoped(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<usize, rusqlite::Error> {
    let mut conn = get_conn(pool)?;

    struct PendingBackfill {
        id: i64,
        parent: String,
        genre: Option<String>,
        sub: Option<String>,
        tags: Vec<String>,
    }

    let pending: Vec<PendingBackfill> = {
        let sql = if scope_root.is_some() {
            "SELECT id, release_year, decade, parent_genre, genre, sub_genre, tags FROM tracks
             WHERE library_root = ? AND (parent_genre IS NULL OR parent_genre = '')"
        } else {
            "SELECT id, release_year, decade, parent_genre, genre, sub_genre, tags FROM tracks
             WHERE parent_genre IS NULL OR parent_genre = ''"
        };
        let mut stmt = conn.prepare(sql)?;
        let mapper = |r: &Row| {
            let id: i64 = r.get(0)?;
            let _year: Option<i32> = r.get(1)?;
            let decade: Option<String> = r.get(2)?;
            let parent: Option<String> = r.get(3)?;
            let genre: Option<String> = r.get(4)?;
            let sub: Option<String> = r.get(5)?;
            let tags_raw: Option<String> = r.get(6)?;

            let (p, g, s) =
                resolve_genre_hierarchy(parent.as_deref(), genre.as_deref(), sub.as_deref(), None);
            if let Some(final_p) = p {
                let current_tags = parse_json_array(tags_raw.as_deref());
                let clean_tags = format_track_tags(
                    Some(&final_p),
                    g.as_deref(),
                    s.as_deref(),
                    decade.as_deref(),
                    Some(&current_tags),
                    None,
                    None,
                );
                return Ok(Some(PendingBackfill {
                    id,
                    parent: final_p,
                    genre: g,
                    sub: s,
                    tags: clean_tags,
                }));
            }
            Ok(None)
        };
        let mut out = Vec::new();
        if let Some(root) = scope_root {
            for item in stmt.query_map(params![root], mapper)? {
                if let Some(p) = item? {
                    out.push(p);
                }
            }
        } else {
            for item in stmt.query_map([], mapper)? {
                if let Some(p) = item? {
                    out.push(p);
                }
            }
        }
        out
    };

    let count = pending.len();
    if count > 0 {
        let now = Utc::now().to_rfc3339();
        let tx = conn.transaction()?;
        {
            let mut upd = tx.prepare(
                "UPDATE tracks SET parent_genre = ?, genre = ?, sub_genre = ?, tags = ?, updated_at = ? WHERE id = ?",
            )?;
            for p in pending {
                let tags_json =
                    serde_json::to_string(&p.tags).unwrap_or_else(|_| "[]".to_string());
                upd.execute(params![p.parent, p.genre, p.sub, tags_json, now, p.id])?;
            }
        }
        tx.commit()?;
    }

    Ok(count)
}

pub fn query_tracks(
    pool: &DbPool,
    params: &TracksQueryParams,
) -> Result<Vec<Track>, rusqlite::Error> {
    let scope = resolve_library_scope(pool, params.library.as_deref(), params.library_id)?;
    query_tracks_scoped(pool, params, scope.as_deref())
}

pub fn query_tracks_scoped(
    pool: &DbPool,
    params: &TracksQueryParams,
    scope_root: Option<&str>,
) -> Result<Vec<Track>, rusqlite::Error> {
    let conn = get_conn(pool)?;

    let mut conditions = Vec::new();
    let mut param_values: Vec<String> = Vec::new();

    if let Some(root) = scope_root {
        conditions.push("library_root = ?".to_string());
        param_values.push(root.to_string());
    }

    if let Some(ref search) = params.search {
        let trimmed = search.trim();
        if !trimmed.is_empty() {
            let term = format!("%{}%", trimmed);
            conditions.push("(title LIKE ? OR artist LIKE ? OR album_artist LIKE ? OR album LIKE ? OR file_name LIKE ? OR tags LIKE ? OR parent_genre LIKE ? OR genre LIKE ? OR sub_genre LIKE ? OR styles LIKE ? OR mood LIKE ?)".to_string());
            for _ in 0..11 {
                param_values.push(term.clone());
            }
        }
    }

    if let Some(ref artist) = params.artist {
        let trimmed = artist.trim();
        if !trimmed.is_empty() && trimmed != "All" {
            conditions.push("(LOWER(album_artist) = LOWER(?) OR LOWER(artist) = LOWER(?) OR artist LIKE ?)".to_string());
            param_values.push(trimmed.to_string());
            param_values.push(trimmed.to_string());
            param_values.push(format!("%{}%", trimmed));
        }
    }

    if let Some(ref album) = params.album {
        let trimmed = album.trim();
        if !trimmed.is_empty() && trimmed != "All" {
            conditions.push("LOWER(TRIM(album)) = LOWER(?)".to_string());
            param_values.push(trimmed.to_string());
        }
    }

    if let Some(ref folder) = params.folder {
        let trimmed = normalize_root_path(folder);
        if !trimmed.is_empty() && trimmed != "All" {
            conditions.push("file_path LIKE ?".to_string());
            param_values.push(format!("{}%", trimmed));
        }
    }

    if let Some(ref decade) = params.decade {
        if decade != "All" && !decade.trim().is_empty() {
            conditions.push("decade = ?".to_string());
            param_values.push(decade.clone());
        }
    }

    if let Some(ref parent) = params.parent_genre {
        if parent != "All" && !parent.trim().is_empty() {
            if parent == "__missing__" {
                conditions.push("(parent_genre IS NULL OR parent_genre = '')".to_string());
            } else {
                conditions.push("parent_genre = ?".to_string());
                param_values.push(parent.clone());
            }
        }
    }

    if let Some(ref genre) = params.genre {
        if genre != "All" && !genre.trim().is_empty() {
            conditions.push("(genre = ? OR styles LIKE ?)".to_string());
            param_values.push(genre.clone());
            param_values.push(format!("%\"{}\"%", genre));
        }
    }

    let target_style = params
        .style
        .as_ref()
        .filter(|s| *s != "All" && !s.trim().is_empty())
        .or_else(|| {
            params
                .sub_genre
                .as_ref()
                .filter(|s| *s != "All" && !s.trim().is_empty())
        });

    if let Some(style) = target_style {
        conditions.push("(sub_genre = ? OR genre = ? OR styles LIKE ?)".to_string());
        param_values.push(style.clone());
        param_values.push(style.clone());
        param_values.push(format!("%\"{}\"%", style));
    }

    if let Some(ref mood) = params.mood {
        if mood != "All" && !mood.trim().is_empty() {
            conditions.push("(mood LIKE ? OR tags LIKE ?)".to_string());
            param_values.push(format!("%\"{}\"%", mood));
            param_values.push(format!("%{}%", mood.to_lowercase()));
        }
    }

    if let Some(ref tempo) = params.tempo {
        if tempo != "All" && !tempo.trim().is_empty() {
            match tempo.as_str() {
                "Slow" => {
                    conditions.push("(tempo LIKE '%Slow%' OR tempo LIKE '%slow%')".to_string())
                }
                "Mid-tempo" => conditions.push(
                    "(tempo LIKE '%Mid-tempo%' OR tempo LIKE '%Mid tempo%' OR tempo LIKE '%Mid%')"
                        .to_string(),
                ),
                "Fast" => conditions.push(
                    "((tempo LIKE '%Fast%' OR tempo LIKE '%fast%') AND tempo NOT LIKE '%Very Fast%' AND tempo NOT LIKE '%very fast%')"
                        .to_string(),
                ),
                "Very Fast" => conditions
                    .push("(tempo LIKE '%Very Fast%' OR tempo LIKE '%very fast%')".to_string()),
                _ => {
                    conditions.push("tempo LIKE ?".to_string());
                    param_values.push(format!("%{}%", tempo));
                }
            }
        }
    }

    if let Some(ref liked) = params.is_liked {
        if liked != "All" && !liked.trim().is_empty() {
            if liked == "1" || liked.eq_ignore_ascii_case("true") {
                conditions.push("is_liked = 1".to_string());
            } else if liked == "0" || liked.eq_ignore_ascii_case("false") {
                conditions.push("(is_liked IS NULL OR is_liked = 0)".to_string());
            }
        }
    }

    if let Some(ref status) = params.status {
        if status != "All" && !status.trim().is_empty() {
            conditions.push("status = ?".to_string());
            param_values.push(status.clone());
        }
    }

    let where_clause = if conditions.is_empty() {
        String::new()
    } else {
        format!("WHERE {}", conditions.join(" AND "))
    };

    let allowed_sort = [
        "id",
        "title",
        "artist",
        "album",
        "album_artist",
        "release_year",
        "decade",
        "parent_genre",
        "genre",
        "sub_genre",
        "tempo",
        "is_liked",
        "status",
        "duration",
        "play_count",
        "last_played_at",
        "track_number",
        "disc_number",
        "bitrate",
        "created_at",
        "updated_at",
    ];
    let sort_by = if allowed_sort.contains(&params.sort_by.as_str()) {
        params.sort_by.as_str()
    } else {
        "id"
    };

    let sort_dir = if params.sort_order.eq_ignore_ascii_case("DESC") {
        "DESC"
    } else {
        "ASC"
    };

    let text_sort_fields = [
        "title",
        "artist",
        "album",
        "album_artist",
        "parent_genre",
        "genre",
        "sub_genre",
        "tempo",
        "status",
        "decade",
        "last_played_at",
    ];

    let order_clause = if sort_by == "track_number" {
        format!(
            "COALESCE(disc_number, 1) {}, COALESCE(track_number, 9999) {}, title COLLATE NOCASE ASC, id ASC",
            sort_dir, sort_dir
        )
    } else if text_sort_fields.contains(&sort_by) {
        let nulls_clause = format!("CASE WHEN ({0} IS NULL OR {0} = '') THEN 1 ELSE 0 END", sort_by);
        format!(
            "{} ASC, {} COLLATE NOCASE {}, id ASC",
            nulls_clause, sort_by, sort_dir
        )
    } else {
        format!("{} {}, id ASC", sort_by, sort_dir)
    };

    let query_str = format!("SELECT * FROM tracks {} ORDER BY {}", where_clause, order_clause);
    let mut stmt = conn.prepare(&query_str)?;

    let rusqlite_params: Vec<&dyn rusqlite::ToSql> = param_values
        .iter()
        .map(|v| v as &dyn rusqlite::ToSql)
        .collect();

    let rows = stmt.query_map(rusqlite_params.as_slice(), row_to_track)?;
    let mut tracks = Vec::new();
    for t in rows {
        tracks.push(t?);
    }

    Ok(tracks)
}

pub fn get_taxonomies(pool: &DbPool) -> Result<TaxonomiesResponse, rusqlite::Error> {
    let scope = resolve_library_scope(pool, None, None)?;
    get_taxonomies_scoped(pool, scope.as_deref())
}

pub fn get_taxonomies_scoped(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<TaxonomiesResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;

    let (scope_where, scope_and, scope_vec): (&str, &str, Vec<String>) = match scope_root {
        Some(r) => ("WHERE library_root = ?", "AND library_root = ?", vec![r.to_string()]),
        None => ("", "", Vec::new()),
    };
    let s_params: Vec<&dyn rusqlite::ToSql> = scope_vec
        .iter()
        .map(|v| v as &dyn rusqlite::ToSql)
        .collect();

    // Decades
    let mut stmt = conn.prepare(&format!(
        "SELECT decade, COUNT(*) FROM tracks WHERE decade IS NOT NULL AND decade != '' {} GROUP BY decade ORDER BY decade DESC",
        scope_and
    ))?;
    let mut decades = Vec::new();
    let mut decade_counts = HashMap::new();
    let d_rows = stmt.query_map(s_params.as_slice(), |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    for row in d_rows {
        let (d, c) = row?;
        decades.push(d.clone());
        decade_counts.insert(d, c);
    }

    // Parent genres
    let mut stmt = conn.prepare(&format!(
        "SELECT parent_genre, COUNT(*) FROM tracks WHERE parent_genre IS NOT NULL AND parent_genre != '' {} GROUP BY parent_genre ORDER BY parent_genre ASC",
        scope_and
    ))?;
    let mut parent_genres = Vec::new();
    let mut parent_genre_counts = HashMap::new();
    let p_rows = stmt.query_map(s_params.as_slice(), |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    for row in p_rows {
        let (p, c) = row?;
        parent_genres.push(p.clone());
        parent_genre_counts.insert(p, c);
    }

    let missing_parent_count: i64 = conn.query_row(
        &format!(
            "SELECT COUNT(*) FROM tracks WHERE (parent_genre IS NULL OR parent_genre = '') {}",
            scope_and
        ),
        s_params.as_slice(),
        |r| r.get(0),
    )?;

    let total_tracks: i64 = conn.query_row(
        &format!("SELECT COUNT(*) FROM tracks {}", scope_where),
        s_params.as_slice(),
        |r| r.get(0),
    )?;

    // Genres
    let mut stmt = conn.prepare(&format!(
        "SELECT DISTINCT genre FROM tracks WHERE genre IS NOT NULL AND genre != '' {} ORDER BY genre ASC",
        scope_and
    ))?;
    let genres: Vec<String> = stmt
        .query_map(s_params.as_slice(), |r| r.get::<_, String>(0))?
        .filter_map(|r| r.ok())
        .collect();

    // Tempo counts
    let mut stmt = conn.prepare(&format!(
        "SELECT tempo FROM tracks WHERE tempo IS NOT NULL AND tempo != '' {}",
        scope_and
    ))?;
    let mut tempo_counts = HashMap::new();
    tempo_counts.insert("Slow".to_string(), 0);
    tempo_counts.insert("Mid-tempo".to_string(), 0);
    tempo_counts.insert("Fast".to_string(), 0);
    tempo_counts.insert("Very Fast".to_string(), 0);

    let t_rows = stmt.query_map(s_params.as_slice(), |r| r.get::<_, String>(0))?;
    for t_res in t_rows {
        if let Ok(t_val) = t_res {
            let low = t_val.to_lowercase();
            if low.contains("very fast") {
                *tempo_counts.get_mut("Very Fast").unwrap() += 1;
            } else if low.contains("mid") {
                *tempo_counts.get_mut("Mid-tempo").unwrap() += 1;
            } else if low.contains("slow") {
                *tempo_counts.get_mut("Slow").unwrap() += 1;
            } else if low.contains("fast") {
                *tempo_counts.get_mut("Fast").unwrap() += 1;
            }
        }
    }

    // Taxonomy relations
    let mut stmt = conn.prepare(&format!(
        "SELECT parent_genre, genre, sub_genre, styles, mood FROM tracks
         WHERE ((parent_genre IS NOT NULL AND parent_genre != '')
            OR (genre IS NOT NULL AND genre != '')
            OR (sub_genre IS NOT NULL AND sub_genre != '')
            OR (styles IS NOT NULL AND styles != '' AND styles != '[]')
            OR (mood IS NOT NULL AND mood != '' AND mood != '[]')) {}",
        scope_and
    ))?;

    let mut parent_to_genres: HashMap<String, HashSet<String>> = HashMap::new();
    let mut parent_to_subgenres: HashMap<String, HashSet<String>> = HashMap::new();
    let mut genre_to_subgenres: HashMap<String, HashSet<String>> = HashMap::new();
    let mut style_counts: HashMap<String, i64> = HashMap::new();
    let mut mood_counts: HashMap<String, i64> = HashMap::new();
    let mut sub_genre_set = HashSet::new();

    let tax_rows = stmt.query_map(s_params.as_slice(), |r| {
        Ok((
            r.get::<_, Option<String>>(0)?,
            r.get::<_, Option<String>>(1)?,
            r.get::<_, Option<String>>(2)?,
            r.get::<_, Option<String>>(3)?,
            r.get::<_, Option<String>>(4)?,
        ))
    })?;

    for r_res in tax_rows {
        let (p_opt, g_opt, sg_opt, styles_raw, mood_raw) = r_res?;
        let mut row_styles = parse_json_array(styles_raw.as_deref());
        if row_styles.is_empty() {
            if let Some(ref g) = g_opt {
                row_styles.push(g.clone());
            }
            if let Some(ref sg) = sg_opt {
                for part in sg.split(',') {
                    let clean = part.trim();
                    if !clean.is_empty() && !row_styles.contains(&clean.to_string()) {
                        row_styles.push(clean.to_string());
                    }
                }
            }
        }

        let row_moods = parse_json_array(mood_raw.as_deref());
        for m in row_moods {
            if !m.is_empty() {
                *mood_counts.entry(m).or_insert(0) += 1;
            }
        }

        for st in &row_styles {
            if !st.is_empty() {
                *style_counts.entry(st.clone()).or_insert(0) += 1;
                sub_genre_set.insert(st.clone());
            }
        }

        let mut p = p_opt;
        if p.is_none() && (g_opt.is_some() || !row_styles.is_empty()) {
            let candidate = g_opt
                .as_deref()
                .or_else(|| row_styles.first().map(|s| s.as_str()));
            if let Some(inferred) = infer_parent_from_genre(candidate) {
                p = Some(inferred);
            }
        }

        if let Some(ref parent) = p {
            if let Some(ref g) = g_opt {
                parent_to_genres
                    .entry(parent.clone())
                    .or_default()
                    .insert(g.clone());
            }
            for st in &row_styles {
                parent_to_genres
                    .entry(parent.clone())
                    .or_default()
                    .insert(st.clone());
                parent_to_subgenres
                    .entry(parent.clone())
                    .or_default()
                    .insert(st.clone());
            }
        }

        if let Some(ref g) = g_opt {
            if row_styles.len() > 1 {
                for st in &row_styles[1..] {
                    genre_to_subgenres
                        .entry(g.clone())
                        .or_default()
                        .insert(st.clone());
                }
            }
        }
    }

    let mut sub_genres: Vec<String> = sub_genre_set.into_iter().collect();
    sub_genres.sort_by(|a, b| a.to_lowercase().cmp(&b.to_lowercase()));

    let mut styles: Vec<String> = style_counts.keys().cloned().collect();
    styles.sort_by(|a, b| {
        let count_cmp = style_counts[b].cmp(&style_counts[a]);
        if count_cmp == std::cmp::Ordering::Equal {
            a.to_lowercase().cmp(&b.to_lowercase())
        } else {
            count_cmp
        }
    });

    let mut moods: Vec<String> = mood_counts.keys().cloned().collect();
    moods.sort_by(|a, b| {
        let count_cmp = mood_counts[b].cmp(&mood_counts[a]);
        if count_cmp == std::cmp::Ordering::Equal {
            a.to_lowercase().cmp(&b.to_lowercase())
        } else {
            count_cmp
        }
    });

    let sort_map = |m: HashMap<String, HashSet<String>>| -> HashMap<String, Vec<String>> {
        m.into_iter()
            .map(|(k, v)| {
                let mut list: Vec<String> = v.into_iter().collect();
                list.sort_by(|a, b| a.to_lowercase().cmp(&b.to_lowercase()));
                (k, list)
            })
            .collect()
    };

    let liked_count: i64 = conn
        .query_row(
            &format!("SELECT COUNT(*) FROM tracks WHERE is_liked = 1 {}", scope_and),
            s_params.as_slice(),
            |r| r.get(0),
        )
        .unwrap_or(0);

    Ok(TaxonomiesResponse {
        decades,
        decade_counts,
        parent_genres,
        parent_genre_counts,
        missing_parent_count,
        total_tracks,
        genres,
        sub_genres,
        styles,
        style_counts,
        moods,
        mood_counts,
        standard_moods: STANDARD_MOODS.iter().map(|s| s.to_string()).collect(),
        tempos: vec![
            "Slow".to_string(),
            "Mid-tempo".to_string(),
            "Fast".to_string(),
            "Very Fast".to_string(),
        ],
        tempo_counts,
        liked_count,
        parent_to_genres: sort_map(parent_to_genres),
        parent_to_subgenres: sort_map(parent_to_subgenres),
        genre_to_subgenres: sort_map(genre_to_subgenres),
    })
}

fn load_scoped_tracks(
    conn: &Connection,
    scope_root: Option<&str>,
    order_by: &str,
) -> Result<Vec<Track>, rusqlite::Error> {
    if let Some(root) = scope_root {
        let mut stmt = conn.prepare(&format!(
            "SELECT * FROM tracks WHERE library_root = ? ORDER BY {}",
            order_by
        ))?;
        let tracks = stmt
            .query_map(params![root], row_to_track)?
            .filter_map(|r| r.ok())
            .collect();
        Ok(tracks)
    } else {
        let mut stmt = conn.prepare(&format!("SELECT * FROM tracks ORDER BY {}", order_by))?;
        let tracks = stmt
            .query_map([], row_to_track)?
            .filter_map(|r| r.ok())
            .collect();
        Ok(tracks)
    }
}

pub fn primary_artist_for_track(t: &Track) -> String {
    if let Some(ref aa) = t.album_artist {
        let clean = aa.trim();
        if !clean.is_empty() && !clean.eq_ignore_ascii_case("various artists") {
            return clean.to_string();
        }
    }
    if let Some(ref a) = t.artist {
        let clean = a.trim();
        if !clean.is_empty() {
            // Split common multi-artist delimiters gently
            for sep in [" feat. ", " ft. ", " Feat. ", " Ft. ", " / ", ", "] {
                if let Some((first, _)) = clean.split_once(sep) {
                    let f = first.trim();
                    if !f.is_empty() {
                        return f.to_string();
                    }
                }
            }
            return clean.to_string();
        }
    }
    "Unknown Artist".to_string()
}

fn build_mix_preview_tracks(tracks: &[Track]) -> Vec<MixPreviewTrack> {
    let mut with_cover = Vec::new();
    let mut without_cover = Vec::new();
    let mut seen_albums = HashSet::new();

    for t in tracks {
        if t.has_cover == 1 {
            let alb_key = t
                .album
                .as_deref()
                .unwrap_or(&t.file_name)
                .trim()
                .to_lowercase();
            if seen_albums.insert(alb_key) || with_cover.len() < 4 {
                with_cover.push(t);
            }
        } else {
            without_cover.push(t);
        }
    }

    // Prefer 4 visually distinct covers if available
    let combined: Vec<&Track> = with_cover.into_iter().chain(without_cover).take(4).collect();
    combined
        .into_iter()
        .map(|t| MixPreviewTrack {
            id: t.id,
            title: t.title.clone().unwrap_or_else(|| t.file_name.clone()),
            artist: primary_artist_for_track(t),
            has_cover: t.has_cover,
            cover_v: t.cover_v.clone(),
        })
        .collect()
}

fn sample_artists_phrase(tracks: &[Track], fallback: String) -> String {
    let mut artists = Vec::new();
    for t in tracks {
        let a = primary_artist_for_track(t);
        if a != "Unknown Artist" && !artists.iter().any(|x: &String| x.eq_ignore_ascii_case(&a)) {
            artists.push(a);
            if artists.len() >= 3 {
                break;
            }
        }
    }
    if artists.is_empty() {
        fallback
    } else {
        format!("Featuring {} and more", artists.join(", "))
    }
}

fn tempo_bucket(tempo: Option<&str>) -> &'static str {
    let low = tempo.unwrap_or("").trim().to_lowercase();
    if low.is_empty() {
        return "";
    }
    if low.contains("very fast") {
        "very fast"
    } else if low.contains("fast") {
        "fast"
    } else if low.contains("mid") {
        "mid"
    } else if low.contains("slow") {
        "slow"
    } else {
        ""
    }
}

fn tempo_similarity(a: &str, b: &str) -> f64 {
    let rank = |s: &str| -> Option<i32> {
        match s {
            "slow" => Some(0),
            "mid" => Some(1),
            "fast" => Some(2),
            "very fast" => Some(3),
            _ => None,
        }
    };
    match (rank(a), rank(b)) {
        (Some(ra), Some(rb)) => match (ra - rb).abs() {
            0 => 1.0,
            1 => 0.35,
            2 => -0.15,
            _ => -0.40,
        },
        _ => 0.0,
    }
}

fn track_year_or_mid(t: &Track) -> Option<i32> {
    if let Some(y) = t.release_year {
        if (1900..=2100).contains(&y) {
            return Some(y);
        }
    }
    let dec = t.decade.as_deref()?.trim().to_lowercase();
    let trimmed = dec.strip_suffix('s').unwrap_or(dec.as_str());
    let base: i32 = trimmed.parse().ok()?;
    if (1900..=2090).contains(&base) {
        Some(base + 5)
    } else {
        None
    }
}

/// Extracts ONLY descriptor/texture/context tags, stripping structural tokens already
/// scored via `decade`, `parent_genre`, `genre`, `sub_genre`, `styles`, and `mood`.
fn extract_descriptor_tags(t: &Track) -> HashSet<String> {
    let mut excluded: HashSet<String> = HashSet::new();
    let mut add_ex = |v: &str| {
        let low = v.trim().to_lowercase();
        if !low.is_empty() {
            excluded.insert(low);
        }
    };
    if let Some(ref d) = t.decade {
        add_ex(d);
    }
    if let Some(ref p) = t.parent_genre {
        add_ex(p);
    }
    if let Some(ref g) = t.genre {
        add_ex(g);
    }
    if let Some(ref sg) = t.sub_genre {
        for part in sg.split(&[',', ';', '/'][..]) {
            add_ex(part);
        }
    }
    for s in &t.styles {
        add_ex(s);
    }
    for m in &t.mood {
        add_ex(m);
    }

    t.tags
        .iter()
        .map(|s| s.trim().to_lowercase())
        .filter(|s| !s.is_empty() && !excluded.contains(s))
        .collect()
}

fn track_is_high_confidence(t: &Track) -> bool {
    matches!(t.status.to_lowercase().as_str(), "analyzed" | "saved")
}

fn diversify_and_cap(
    mut scored: Vec<(f64, Track)>,
    cap: usize,
    max_per_artist: usize,
) -> Vec<Track> {
    scored.sort_by(|a, b| {
        b.0.partial_cmp(&a.0)
            .unwrap_or(std::cmp::Ordering::Equal)
            .then_with(|| b.1.is_liked.cmp(&a.1.is_liked))
            .then_with(|| b.1.play_count.cmp(&a.1.play_count))
            .then_with(|| a.1.id.cmp(&b.1.id))
    });

    let mut chosen: Vec<Track> = Vec::with_capacity(cap.min(scored.len()));
    let mut artist_counts: HashMap<String, usize> = HashMap::new();
    let mut last_artist = String::new();

    while chosen.len() < cap && !scored.is_empty() {
        let scan_window = scored.len().min(80);
        // Pass 1: strictly avoid consecutive same artist AND enforce max_per_artist cap
        let mut pick_idx: Option<usize> = None;
        for (i, (_, trk)) in scored.iter().take(scan_window).enumerate() {
            let art = primary_artist_for_track(trk).to_lowercase();
            let cnt = *artist_counts.get(&art).unwrap_or(&0);
            if cnt < max_per_artist && (art != last_artist || last_artist.is_empty()) {
                pick_idx = Some(i);
                break;
            }
        }
        // Pass 2: allow consecutive only if no alternative under cap
        if pick_idx.is_none() {
            for (i, (_, trk)) in scored.iter().take(scan_window).enumerate() {
                let art = primary_artist_for_track(trk).to_lowercase();
                let cnt = *artist_counts.get(&art).unwrap_or(&0);
                if cnt < max_per_artist {
                    pick_idx = Some(i);
                    break;
                }
            }
        }
        // Pass 3: avoid consecutive even if over cap; stop if we're only repeating & already have plenty
        let idx = match pick_idx {
            Some(i) => i,
            None => {
                if chosen.len() >= 15 {
                    break;
                }
                scored
                    .iter()
                    .take(scan_window)
                    .position(|(_, trk)| {
                        primary_artist_for_track(trk).to_lowercase() != last_artist
                    })
                    .unwrap_or(0)
            }
        };

        let (_, trk) = scored.remove(idx);
        let art = primary_artist_for_track(&trk).to_lowercase();
        *artist_counts.entry(art.clone()).or_insert(0) += 1;
        last_artist = art;
        chosen.push(trk);
    }

    chosen
}

fn format_era_cluster_label(parent: &str, decades: &[String], bucket: &str) -> (String, String) {
    let mut decs = decades.to_vec();
    decs.sort();
    decs.dedup();
    let short_span = if decs.len() >= 2 {
        let first = decs.first().unwrap();
        let last = decs.last().unwrap();
        let f_short = first.strip_prefix("19").or_else(|| first.strip_prefix("20")).unwrap_or(first);
        let l_short = last.strip_prefix("19").or_else(|| last.strip_prefix("20")).unwrap_or(last);
        format!("{}–{}", f_short, l_short)
    } else if let Some(only) = decs.first() {
        only.strip_prefix("19").or_else(|| only.strip_prefix("20")).unwrap_or(only).to_string()
    } else {
        String::new()
    };

    match bucket {
        "classic" => (
            format!("{} Classic {}", short_span, parent).trim().to_string(),
            format!("classic-{}", parent.to_lowercase()),
        ),
        "mid" => (
            format!("{} {}", short_span, parent).trim().to_string(),
            format!("mid-{}", parent.to_lowercase()),
        ),
        _ => (
            format!("Modern {}", parent),
            format!("modern-{}", parent.to_lowercase()),
        ),
    }
}

fn build_all_smart_mixes_internal(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<(SmartMixesResponse, HashMap<String, Vec<Track>>), rusqlite::Error> {
    let conn = get_conn(pool)?;
    let all_tracks = load_scoped_tracks(
        &conn,
        scope_root,
        "is_liked DESC, play_count DESC, updated_at DESC, id ASC",
    )?;

    const STYLE_CAP: usize = 40;
    const MOOD_CAP: usize = 40;
    const DECADE_CAP: usize = 50;
    const MAX_PER_ARTIST_MIX: usize = 3;

    let mut style_map: HashMap<String, Vec<(f64, Track)>> = HashMap::new();
    let mut parent_map: HashMap<String, Vec<Track>> = HashMap::new();
    let mut decade_map: HashMap<String, Vec<(f64, Track)>> = HashMap::new();

    for t in &all_tracks {
        let base_quality = (if t.is_liked == 1 { 1.2 } else { 0.0 })
            + (t.play_count.min(20) as f64 * 0.08)
            + (if track_is_high_confidence(t) { 0.4 } else { 0.0 });

        if let Some(ref p) = t.parent_genre {
            if !p.is_empty() {
                parent_map.entry(p.clone()).or_default().push(t.clone());
            }
        }
        let t_styles = if !t.styles.is_empty() {
            t.styles.clone()
        } else if let Some(ref g) = t.genre {
            vec![g.clone()]
        } else {
            Vec::new()
        };

        for (sidx, st) in t_styles.into_iter().enumerate() {
            if !st.is_empty() {
                // Prioritize tracks where this style is primary (styles[0])
                let primacy = if sidx == 0 { 2.0 } else { 0.8 };
                style_map
                    .entry(st)
                    .or_default()
                    .push((primacy + base_quality, t.clone()));
            }
        }

        if let Some(ref dec) = t.decade {
            if !dec.is_empty() {
                decade_map
                    .entry(dec.clone())
                    .or_default()
                    .push((1.0 + base_quality, t.clone()));
            }
        }
    }

    let gradients = [
        vec!["#E5A03C".to_string(), "#9A5B13".to_string()],
        vec!["#E85D75".to_string(), "#8A2440".to_string()],
        vec!["#3B82F6".to_string(), "#1D4ED8".to_string()],
        vec!["#3FB978".to_string(), "#166534".to_string()],
        vec!["#8192F8".to_string(), "#4338CA".to_string()],
        vec!["#F59E0B".to_string(), "#B45309".to_string()],
        vec!["#14B8A6".to_string(), "#0F766E".to_string()],
        vec!["#A855F7".to_string(), "#6B21A8".to_string()],
    ];

    let mut grad_idx = 0;
    let mut style_mixes = Vec::new();
    let mut tracks_by_id: HashMap<String, Vec<Track>> = HashMap::new();

    // 1. Style Mixes (capped 30-50, artist-diversified, primary-style weighted)
    let mut sorted_styles: Vec<(String, Vec<(f64, Track)>)> = style_map.into_iter().collect();
    sorted_styles.sort_by(|a, b| b.1.len().cmp(&a.1.len()).then_with(|| a.0.cmp(&b.0)));

    for (style_name, raw_scored) in sorted_styles.into_iter().take(12) {
        let tracks = diversify_and_cap(raw_scored, STYLE_CAP, MAX_PER_ARTIST_MIX);
        if tracks.is_empty() {
            continue;
        }
        let sample_parent = tracks
            .iter()
            .find_map(|t| t.parent_genre.clone())
            .unwrap_or_else(|| "Style".to_string());
        let description =
            sample_artists_phrase(&tracks, format!("Curated {} tracks from your library", style_name));
        let mix_id = format!("style:{}", style_name);
        let track_ids: Vec<i64> = tracks.iter().map(|t| t.id).collect();

        style_mixes.push(SmartMix {
            id: mix_id.clone(),
            name: format!("{} Mix", style_name),
            subtitle: format!("{} • {} tracks", sample_parent, tracks.len()),
            description,
            category: "style".to_string(),
            filter_type: "style".to_string(),
            filter_value: style_name,
            badge: sample_parent,
            gradient: gradients[grad_idx % gradients.len()].clone(),
            track_count: tracks.len(),
            preview_tracks: build_mix_preview_tracks(&tracks),
            track_ids,
            tracks: None,
        });
        tracks_by_id.insert(mix_id, tracks);
        grad_idx += 1;
    }

    // 2. Parent Genre Mixes with Era-Aware Splitting for era-sensitive families (tau <= 12)
    //    while keeping era-tolerant families (Electronic, EDM, Classical, Jazz) cross-era!
    let existing_vals: HashSet<String> = style_mixes
        .iter()
        .map(|m| m.filter_value.to_lowercase())
        .collect();
    let mut sorted_parents: Vec<(String, Vec<Track>)> = parent_map.into_iter().collect();
    sorted_parents.sort_by(|a, b| b.1.len().cmp(&a.1.len()).then_with(|| a.0.cmp(&b.0)));

    for (parent_name, tracks) in sorted_parents.into_iter().take(10) {
        if existing_vals.contains(&parent_name.to_lowercase()) {
            continue;
        }
        let is_era_sensitive = era_half_life(Some(&parent_name)) <= 12.0;

        // Check whether this era-sensitive family spans >= 3 populated decades
        let mut classic_bucket: Vec<(f64, Track)> = Vec::new();
        let mut classic_decs: Vec<String> = Vec::new();
        let mut mid_bucket: Vec<(f64, Track)> = Vec::new();
        let mut mid_decs: Vec<String> = Vec::new();
        let mut modern_bucket: Vec<(f64, Track)> = Vec::new();
        let mut modern_decs: Vec<String> = Vec::new();
        let mut populated_decades: HashMap<String, usize> = HashMap::new();

        for t in &tracks {
            if let Some(ref d) = t.decade {
                if !d.is_empty() {
                    *populated_decades.entry(d.clone()).or_insert(0) += 1;
                }
            }
            let base_q = (if t.is_liked == 1 { 1.2 } else { 0.0 })
                + (t.play_count.min(20) as f64 * 0.08)
                + (if track_is_high_confidence(t) { 0.4 } else { 0.0 });
            if let Some(y) = track_year_or_mid(t) {
                let dec_label = t
                    .decade
                    .clone()
                    .unwrap_or_else(|| format!("{}s", (y / 10) * 10));
                if y < 1990 {
                    classic_bucket.push((1.0 + base_q, t.clone()));
                    classic_decs.push(dec_label);
                } else if y < 2010 {
                    mid_bucket.push((1.0 + base_q, t.clone()));
                    mid_decs.push(dec_label);
                } else {
                    modern_bucket.push((1.0 + base_q, t.clone()));
                    modern_decs.push(dec_label);
                }
            }
        }

        let major_decade_count = populated_decades.values().filter(|&&c| c >= 10).count();
        let populated_era_buckets = [
            classic_bucket.len() >= 8,
            mid_bucket.len() >= 8,
            modern_bucket.len() >= 8,
        ]
        .into_iter()
        .filter(|&b| b)
        .count();

        if is_era_sensitive && tracks.len() >= 25 && major_decade_count >= 3 && populated_era_buckets >= 2 {
            let era_groups = [
                ("classic", classic_bucket, classic_decs),
                ("mid", mid_bucket, mid_decs),
                ("modern", modern_bucket, modern_decs),
            ];
            for (b_key, b_scored, b_decs) in era_groups {
                if b_scored.len() < 8 {
                    continue;
                }
                let capped = diversify_and_cap(b_scored, STYLE_CAP, MAX_PER_ARTIST_MIX);
                if capped.is_empty() {
                    continue;
                }
                let (mix_name, slug) = format_era_cluster_label(&parent_name, &b_decs, b_key);
                let mix_id = format!("parent_era:{}", slug);
                let description = sample_artists_phrase(
                    &capped,
                    format!("Era-cohesive {} essentials", mix_name),
                );
                let track_ids: Vec<i64> = capped.iter().map(|t| t.id).collect();
                style_mixes.push(SmartMix {
                    id: mix_id.clone(),
                    name: mix_name,
                    subtitle: format!("Era Cluster • {} tracks", capped.len()),
                    description,
                    category: "style".to_string(),
                    filter_type: "parent_genre".to_string(),
                    filter_value: parent_name.clone(),
                    badge: parent_name.clone(),
                    gradient: gradients[grad_idx % gradients.len()].clone(),
                    track_count: capped.len(),
                    preview_tracks: build_mix_preview_tracks(&capped),
                    track_ids,
                    tracks: None,
                });
                tracks_by_id.insert(mix_id, capped);
                grad_idx += 1;
            }
        } else {
            let scored_all: Vec<(f64, Track)> = tracks
                .into_iter()
                .map(|t| {
                    let q = 1.0
                        + (if t.is_liked == 1 { 1.2 } else { 0.0 })
                        + (t.play_count.min(20) as f64 * 0.08)
                        + (if track_is_high_confidence(&t) { 0.4 } else { 0.0 });
                    (q, t)
                })
                .collect();
            let capped = diversify_and_cap(scored_all, STYLE_CAP, MAX_PER_ARTIST_MIX);
            if capped.is_empty() {
                continue;
            }
            let badge_label = if era_half_life(Some(&parent_name)) >= 25.0 && major_decade_count >= 2 {
                "All Eras".to_string()
            } else {
                "Genre".to_string()
            };
            let description = sample_artists_phrase(
                &capped,
                format!("Essential {} selections across your catalog", parent_name),
            );
            let mix_id = format!("parent:{}", parent_name);
            let track_ids: Vec<i64> = capped.iter().map(|t| t.id).collect();

            style_mixes.push(SmartMix {
                id: mix_id.clone(),
                name: format!("{} Essentials", parent_name),
                subtitle: format!("{} • {} tracks", badge_label, capped.len()),
                description,
                category: "style".to_string(),
                filter_type: "parent_genre".to_string(),
                filter_value: parent_name,
                badge: badge_label,
                gradient: gradients[grad_idx % gradients.len()].clone(),
                track_count: capped.len(),
                preview_tracks: build_mix_preview_tracks(&capped),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mix_id, capped);
            grad_idx += 1;
        }
    }

    // 3. Curated Mood Mixes — strict scoring + threshold + cap 40 (NO loose OR tempo traps!)
    let mut mood_mixes = Vec::new();
    let has_mood = |t: &Track, names: &[&str]| -> bool {
        t.mood
            .iter()
            .any(|m| names.iter().any(|n| m.eq_ignore_ascii_case(n)))
    };
    let primary_mood_is = |t: &Track, names: &[&str]| -> bool {
        t.mood
            .first()
            .map(|m| names.iter().any(|n| m.eq_ignore_ascii_case(n)))
            .unwrap_or(false)
    };
    let any_style_matches = |t: &Track, keywords: &[&str]| -> bool {
        let mut hay = t.genre.clone().unwrap_or_default().to_lowercase();
        if let Some(ref sg) = t.sub_genre {
            hay.push(' ');
            hay.push_str(&sg.to_lowercase());
        }
        for s in &t.styles {
            hay.push(' ');
            hay.push_str(&s.to_lowercase());
        }
        keywords.iter().any(|kw| hay.contains(kw))
    };
    let quality_boost = |t: &Track| -> f64 {
        (if t.is_liked == 1 { 0.8 } else { 0.0 })
            + (t.play_count.min(15) as f64 * 0.05)
            + (if track_is_high_confidence(t) { 0.35 } else { 0.0 })
    };

    // 3a. Chill & Unwind
    {
        let scored: Vec<(f64, Track)> = all_tracks
            .iter()
            .filter_map(|t| {
                if has_mood(t, &["Aggressive"]) {
                    return None;
                }
                let tb = tempo_bucket(t.tempo.as_deref());
                if tb == "very fast" {
                    return None;
                }
                let mut s = 0.0;
                if has_mood(t, &["Chill"]) {
                    s += if primary_mood_is(t, &["Chill"]) { 2.4 } else { 1.6 };
                }
                if has_mood(t, &["Dreamy"]) {
                    s += if primary_mood_is(t, &["Dreamy"]) { 1.8 } else { 1.2 };
                }
                if has_mood(t, &["Romantic"]) {
                    s += 1.0;
                }
                if tb == "slow" {
                    s += 1.4;
                } else if tb == "mid" {
                    s += 0.4;
                } else if tb == "fast" {
                    s -= 1.5;
                }
                if any_style_matches(
                    t,
                    &[
                        "ambient", "lo-fi", "downtempo", "acoustic", "bedroom pop", "dream pop",
                        "soft rock", "bossa nova", "neo-soul", "smooth jazz", "indie folk",
                        "chillwave", "vaporwave",
                    ],
                ) {
                    s += 1.3;
                }
                if s >= 2.6 {
                    Some((s + quality_boost(t), t.clone()))
                } else {
                    None
                }
            })
            .collect();
        let matched = diversify_and_cap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX);
        if !matched.is_empty() {
            let mid = "mood:chill-unwind".to_string();
            let track_ids: Vec<i64> = matched.iter().map(|t| t.id).collect();
            mood_mixes.push(SmartMix {
                id: mid.clone(),
                name: "Chill & Unwind".to_string(),
                subtitle: format!("Chill Vibe • {} tracks", matched.len()),
                description: "Laid-back, dreamy, and acoustic cuts to decompress.".to_string(),
                category: "mood".to_string(),
                filter_type: "mood_preset".to_string(),
                filter_value: "Chill & Unwind".to_string(),
                badge: "Chill Vibe".to_string(),
                gradient: vec!["#0EA5E9".to_string(), "#312E81".to_string()],
                track_count: matched.len(),
                preview_tracks: build_mix_preview_tracks(&matched),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mid, matched);
        }
    }

    // 3b. High Energy Boost (requires strong energy + pace, not mere mid-tempo OR)
    {
        let scored: Vec<(f64, Track)> = all_tracks
            .iter()
            .filter_map(|t| {
                let tb = tempo_bucket(t.tempo.as_deref());
                if tb == "slow" {
                    return None;
                }
                let mut s = 0.0;
                if has_mood(t, &["Aggressive"]) {
                    s += 2.2;
                }
                if has_mood(t, &["Energetic"]) {
                    s += if primary_mood_is(t, &["Energetic"]) { 1.9 } else { 1.2 };
                }
                if has_mood(t, &["Party/Groovy"]) {
                    s += 1.3;
                }
                if has_mood(t, &["Chill", "Dreamy", "Melancholic"]) {
                    s -= 1.2;
                }
                if tb == "very fast" {
                    s += 2.6;
                } else if tb == "fast" {
                    s += 2.0;
                } else if tb == "mid" {
                    s += 0.2;
                }
                if s >= 3.2 {
                    Some((s + quality_boost(t), t.clone()))
                } else {
                    None
                }
            })
            .collect();
        let matched = diversify_and_cap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX);
        if !matched.is_empty() {
            let mid = "mood:high-energy".to_string();
            let track_ids: Vec<i64> = matched.iter().map(|t| t.id).collect();
            mood_mixes.push(SmartMix {
                id: mid.clone(),
                name: "High Energy Boost".to_string(),
                subtitle: format!("Energy • {} tracks", matched.len()),
                description: "Fast tempos, heavy bass, and kinetic tracks for momentum.".to_string(),
                category: "mood".to_string(),
                filter_type: "mood_preset".to_string(),
                filter_value: "High Energy Boost".to_string(),
                badge: "Energy".to_string(),
                gradient: vec!["#F97316".to_string(), "#B91C1C".to_string()],
                track_count: matched.len(),
                preview_tracks: build_mix_preview_tracks(&matched),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mid, matched);
        }
    }

    // 3c. Late Night Drive — cohesive nocturnal centroid (prevents $uicideboy$ + beabadoobee + Techno mashup)
    {
        let nocturnal_candidates: Vec<(f64, &Track)> = all_tracks
            .iter()
            .filter_map(|t| {
                let tb = tempo_bucket(t.tempo.as_deref());
                if tb == "very fast" || has_mood(t, &["Party/Groovy", "Uplifting"]) && !has_mood(t, &["Dark", "Melancholic"]) {
                    return None;
                }
                let mut s = 0.0;
                if has_mood(t, &["Dark"]) {
                    s += if primary_mood_is(t, &["Dark"]) { 2.0 } else { 1.3 };
                }
                if has_mood(t, &["Melancholic"]) {
                    s += 1.5;
                }
                if has_mood(t, &["Dreamy"]) {
                    s += 1.2;
                }
                if has_mood(t, &["Focus/Atmospheric"]) {
                    s += 0.9;
                }
                if any_style_matches(
                    t,
                    &[
                        "synthwave", "darkwave", "dark pop", "alternative r&b", "alt r&b",
                        "cloud rap", "dark trap", "trip hop", "post-punk", "dream pop",
                        "downtempo", "deep house", "shoegaze", "ambient", "emo rap",
                        "melodic techno", "chillwave", "vaporwave", "bedroom r&b",
                    ],
                ) {
                    s += 1.8;
                }
                if tb == "slow" || tb == "mid" {
                    s += 0.8;
                }
                if s >= 2.8 {
                    Some((s, t))
                } else {
                    None
                }
            })
            .collect();

        // Pick dominant nocturnal parent-genre centroid (so palette stays sonically cohesive)
        let mut family_counts: HashMap<String, usize> = HashMap::new();
        for (_, t) in &nocturnal_candidates {
            if let Some(ref p) = t.parent_genre {
                if !p.is_empty() {
                    *family_counts.entry(p.clone()).or_insert(0) += 1;
                }
            }
        }
        let centroid_family = family_counts
            .into_iter()
            .max_by(|a, b| a.1.cmp(&b.1).then_with(|| b.0.cmp(&a.0)))
            .map(|(k, _)| k);

        let scored: Vec<(f64, Track)> = nocturnal_candidates
            .into_iter()
            .filter_map(|(base_s, t)| {
                if let Some(ref cf) = centroid_family {
                    let aff = genre_family_affinity(Some(cf.as_str()), t.parent_genre.as_deref());
                    if aff < 0.55 {
                        return None;
                    }
                    Some((base_s + aff * 1.4 + quality_boost(t), t.clone()))
                } else {
                    Some((base_s + quality_boost(t), t.clone()))
                }
            })
            .collect();
        let matched = diversify_and_cap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX);
        if !matched.is_empty() {
            let desc = if let Some(ref cf) = centroid_family {
                format!("Cohesive nocturnal {} textures built for midnight drives.", cf)
            } else {
                "Moody, dark, and melancholic soundscapes after midnight.".to_string()
            };
            let mid = "mood:late-night-drive".to_string();
            let track_ids: Vec<i64> = matched.iter().map(|t| t.id).collect();
            mood_mixes.push(SmartMix {
                id: mid.clone(),
                name: "Late Night Drive".to_string(),
                subtitle: format!("Nocturnal • {} tracks", matched.len()),
                description: desc,
                category: "mood".to_string(),
                filter_type: "mood_preset".to_string(),
                filter_value: "Late Night Drive".to_string(),
                badge: "Nocturnal".to_string(),
                gradient: vec!["#4C1D95".to_string(), "#1E1B4B".to_string()],
                track_count: matched.len(),
                preview_tracks: build_mix_preview_tracks(&matched),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mid, matched);
        }
    }

    // 3d. Deep Focus & Flow — NO `|| tempo.contains("mid")`! Requires explicit focus/atmospheric/calm signal.
    {
        let scored: Vec<(f64, Track)> = all_tracks
            .iter()
            .filter_map(|t| {
                if has_mood(t, &["Aggressive", "Party/Groovy"]) {
                    return None;
                }
                let tb = tempo_bucket(t.tempo.as_deref());
                let is_liquid_focus = any_style_matches(t, &["liquid", "ambient", "downtempo"]);
                if tb == "very fast" || (tb == "fast" && !is_liquid_focus) {
                    return None;
                }
                let focus_mood = has_mood(t, &["Focus/Atmospheric"]);
                let chill_mood = has_mood(t, &["Chill", "Dreamy"]);
                let focus_style = any_style_matches(
                    t,
                    &[
                        "ambient", "lo-fi", "downtempo", "instrumental", "classical", "soundtrack",
                        "film score", "deep house", "synthwave", "minimal", "jazz", "bossa nova",
                        "post-rock", "acoustic", "chamber", "chillwave", "idm", "trip hop",
                        "study", "neo-classical", "piano", "bedroom pop", "boom bap",
                        "conscious hip hop", "smooth jazz", "new age",
                    ],
                );
                // Must have explicit Focus/Atmospheric mood OR (Chill/Dreamy + calm/focus style)
                if !focus_mood && !(chill_mood && focus_style) {
                    return None;
                }
                let mut s = 0.0;
                if focus_mood {
                    s += if primary_mood_is(t, &["Focus/Atmospheric"]) { 3.0 } else { 2.2 };
                }
                if chill_mood {
                    s += 1.0;
                }
                if focus_style {
                    s += 1.8;
                }
                if tb == "slow" || tb == "mid" {
                    s += 0.9;
                }
                if s >= 2.8 {
                    Some((s + quality_boost(t), t.clone()))
                } else {
                    None
                }
            })
            .collect();
        let matched = diversify_and_cap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX);
        if !matched.is_empty() {
            let mid = "mood:deep-focus".to_string();
            let track_ids: Vec<i64> = matched.iter().map(|t| t.id).collect();
            mood_mixes.push(SmartMix {
                id: mid.clone(),
                name: "Deep Focus & Flow".to_string(),
                subtitle: format!("Focus • {} tracks", matched.len()),
                description: "Steady grooves and atmospheric textures built for deep focus."
                    .to_string(),
                category: "mood".to_string(),
                filter_type: "mood_preset".to_string(),
                filter_value: "Deep Focus & Flow".to_string(),
                badge: "Focus".to_string(),
                gradient: vec!["#059669".to_string(), "#0369A1".to_string()],
                track_count: matched.len(),
                preview_tracks: build_mix_preview_tracks(&matched),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mid, matched);
        }
    }

    // 3e. Uplifting & Feel Good
    {
        let scored: Vec<(f64, Track)> = all_tracks
            .iter()
            .filter_map(|t| {
                if has_mood(t, &["Dark", "Aggressive"]) {
                    return None;
                }
                let mut s = 0.0;
                if has_mood(t, &["Uplifting"]) {
                    s += if primary_mood_is(t, &["Uplifting"]) { 2.5 } else { 1.8 };
                }
                if has_mood(t, &["Party/Groovy"]) {
                    s += 1.6;
                }
                if has_mood(t, &["Romantic"]) {
                    s += 0.8;
                }
                if has_mood(t, &["Energetic"]) {
                    s += 0.7;
                }
                if has_mood(t, &["Melancholic"]) {
                    s -= 1.2;
                }
                let tb = tempo_bucket(t.tempo.as_deref());
                if tb == "mid" || tb == "fast" {
                    s += 0.7;
                }
                if s >= 2.8 {
                    Some((s + quality_boost(t), t.clone()))
                } else {
                    None
                }
            })
            .collect();
        let matched = diversify_and_cap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX);
        if !matched.is_empty() {
            let mid = "mood:feel-good".to_string();
            let track_ids: Vec<i64> = matched.iter().map(|t| t.id).collect();
            mood_mixes.push(SmartMix {
                id: mid.clone(),
                name: "Uplifting & Feel Good".to_string(),
                subtitle: format!("Feel Good • {} tracks", matched.len()),
                description: "Bright hooks, groovy rhythms, and upbeat anthems.".to_string(),
                category: "mood".to_string(),
                filter_type: "mood_preset".to_string(),
                filter_value: "Uplifting & Feel Good".to_string(),
                badge: "Feel Good".to_string(),
                gradient: vec!["#EC4899".to_string(), "#D97706".to_string()],
                track_count: matched.len(),
                preview_tracks: build_mix_preview_tracks(&matched),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mid, matched);
        }
    }

    // 4. Individual Standard Mood Mixes (capped at 40, artist-diversified)
    for std_mood in STANDARD_MOODS {
        let scored: Vec<(f64, Track)> = all_tracks
            .iter()
            .filter_map(|t| {
                let pos = t.mood.iter().position(|m| m.eq_ignore_ascii_case(std_mood))?;
                let primacy = if pos == 0 { 2.0 } else { 1.0 };
                Some((primacy + quality_boost(t), t.clone()))
            })
            .collect();
        let matched = diversify_and_cap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX);
        if !matched.is_empty() {
            let mix_id = format!("mood_tag:{}", std_mood);
            let track_ids: Vec<i64> = matched.iter().map(|t| t.id).collect();
            mood_mixes.push(SmartMix {
                id: mix_id.clone(),
                name: format!("{} Vibes", std_mood),
                subtitle: format!("Mood • {} tracks", matched.len()),
                description: sample_artists_phrase(
                    &matched,
                    format!("Tracks with a {} atmosphere", std_mood),
                ),
                category: "mood".to_string(),
                filter_type: "mood".to_string(),
                filter_value: std_mood.to_string(),
                badge: std_mood.to_string(),
                gradient: gradients[grad_idx % gradients.len()].clone(),
                track_count: matched.len(),
                preview_tracks: build_mix_preview_tracks(&matched),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mix_id, matched);
            grad_idx += 1;
        }
    }

    // 5. Decade Mixes (capped at 50, artist-diversified)
    let decade_gradients: HashMap<&str, Vec<String>> = [
        ("2020s", vec!["#E5A03C".to_string(), "#E85D75".to_string()]),
        ("2010s", vec!["#3B82F6".to_string(), "#06B6D4".to_string()]),
        ("2000s", vec!["#F59E0B".to_string(), "#EC4899".to_string()]),
        ("1990s", vec!["#10B981".to_string(), "#3B82F6".to_string()]),
        ("1980s", vec!["#F43F5E".to_string(), "#A855F7".to_string()]),
        ("1970s", vec!["#D97706".to_string(), "#92400E".to_string()]),
    ]
    .into_iter()
    .collect();

    let mut decade_mixes = Vec::new();
    let mut sorted_decades: Vec<(String, Vec<(f64, Track)>)> = decade_map.into_iter().collect();
    sorted_decades.sort_by(|a, b| b.0.cmp(&a.0));

    for (dec, raw_scored) in sorted_decades {
        let tracks = diversify_and_cap(raw_scored, DECADE_CAP, MAX_PER_ARTIST_MIX);
        if tracks.is_empty() {
            continue;
        }
        let mix_id = format!("decade:{}", dec);
        let description =
            sample_artists_phrase(&tracks, format!("Defining sounds of the {}", dec));
        let grad = decade_gradients
            .get(dec.as_str())
            .cloned()
            .unwrap_or_else(|| vec!["#6366F1".to_string(), "#14B8A6".to_string()]);
        let track_ids: Vec<i64> = tracks.iter().map(|t| t.id).collect();

        decade_mixes.push(SmartMix {
            id: mix_id.clone(),
            name: format!("{} Time Machine", dec),
            subtitle: format!("Era • {} tracks", tracks.len()),
            description,
            category: "decade".to_string(),
            filter_type: "decade".to_string(),
            filter_value: dec.clone(),
            badge: dec,
            gradient: grad,
            track_count: tracks.len(),
            preview_tracks: build_mix_preview_tracks(&tracks),
            track_ids,
            tracks: None,
        });
        tracks_by_id.insert(mix_id, tracks);
    }

    // Special Dynamic Mixes
    let mut special_mixes = Vec::new();

    // 1. On Repeat (most played)
    let mut played: Vec<Track> = all_tracks
        .iter()
        .filter(|t| t.play_count > 0)
        .cloned()
        .collect();
    played.sort_by(|a, b| b.play_count.cmp(&a.play_count));
    played.truncate(35);
    if !played.is_empty() {
        let mix_id = "special:on-repeat".to_string();
        let track_ids: Vec<i64> = played.iter().map(|t| t.id).collect();
        special_mixes.push(SmartMix {
            id: mix_id.clone(),
            name: "On Repeat".to_string(),
            subtitle: format!("Heavy Rotation • {} tracks", played.len()),
            description: sample_artists_phrase(
                &played,
                "Songs you keep coming back to".to_string(),
            ),
            category: "special".to_string(),
            filter_type: "special".to_string(),
            filter_value: "on-repeat".to_string(),
            badge: "Rotation".to_string(),
            gradient: vec!["#E5A03C".to_string(), "#78350F".to_string()],
            track_count: played.len(),
            preview_tracks: build_mix_preview_tracks(&played),
            track_ids,
            tracks: None,
        });
        tracks_by_id.insert(mix_id, played);
    }

    // 2. Favorites Mix (liked tracks)
    let liked: Vec<Track> = all_tracks
        .iter()
        .filter(|t| t.is_liked == 1)
        .cloned()
        .collect();
    if !liked.is_empty() {
        let mix_id = "special:favorites".to_string();
        let track_ids: Vec<i64> = liked.iter().map(|t| t.id).collect();
        special_mixes.push(SmartMix {
            id: mix_id.clone(),
            name: "Favorites Mix".to_string(),
            subtitle: format!("Liked • {} tracks", liked.len()),
            description: sample_artists_phrase(&liked, "Your hearted favorites".to_string()),
            category: "special".to_string(),
            filter_type: "special".to_string(),
            filter_value: "favorites".to_string(),
            badge: "Liked".to_string(),
            gradient: vec!["#E85D75".to_string(), "#7F1D1D".to_string()],
            track_count: liked.len(),
            preview_tracks: build_mix_preview_tracks(&liked),
            track_ids,
            tracks: None,
        });
        tracks_by_id.insert(mix_id, liked);
    }

    // 3. Discovery / Diverse Daily Mix (spread across artists & genres)
    if !all_tracks.is_empty() {
        let mut discovery = Vec::new();
        let mut seen_artists = HashSet::new();
        let stride = (all_tracks.len() / 40).max(1);
        for idx in (0..all_tracks.len()).step_by(stride) {
            let t = &all_tracks[idx];
            let artist_key = primary_artist_for_track(t).to_lowercase();
            if seen_artists.insert(artist_key) {
                discovery.push(t.clone());
                if discovery.len() >= 35 {
                    break;
                }
            }
        }
        if !discovery.is_empty() {
            let mix_id = "special:discovery".to_string();
            let track_ids: Vec<i64> = discovery.iter().map(|t| t.id).collect();
            special_mixes.push(SmartMix {
                id: mix_id.clone(),
                name: "SoundScope Discovery".to_string(),
                subtitle: format!("Cross-Genre • {} tracks", discovery.len()),
                description: sample_artists_phrase(
                    &discovery,
                    "A hand-balanced cross-section of your library".to_string(),
                ),
                category: "special".to_string(),
                filter_type: "special".to_string(),
                filter_value: "discovery".to_string(),
                badge: "Curated".to_string(),
                gradient: vec!["#3FB978".to_string(), "#1E3A8A".to_string()],
                track_count: discovery.len(),
                preview_tracks: build_mix_preview_tracks(&discovery),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mix_id, discovery);
        }

        // 4. With Lyrics Showcase (if tracks have lyrics!)
        let with_lyrics: Vec<Track> = all_tracks
            .iter()
            .filter(|t| t.has_lyrics == 1)
            .cloned()
            .collect();
        if !with_lyrics.is_empty() {
            let mix_id = "special:lyrics".to_string();
            let track_ids: Vec<i64> = with_lyrics.iter().map(|t| t.id).collect();
            special_mixes.push(SmartMix {
                id: mix_id.clone(),
                name: "Sing-Along & Lyrics".to_string(),
                subtitle: format!("Lyrics Ready • {} tracks", with_lyrics.len()),
                description: sample_artists_phrase(
                    &with_lyrics,
                    "Tracks ready with embedded or synced lyrics".to_string(),
                ),
                category: "special".to_string(),
                filter_type: "special".to_string(),
                filter_value: "lyrics".to_string(),
                badge: "Lyrics".to_string(),
                gradient: vec!["#8192F8".to_string(), "#312E81".to_string()],
                track_count: with_lyrics.len(),
                preview_tracks: build_mix_preview_tracks(&with_lyrics),
                track_ids,
                tracks: None,
            });
            tracks_by_id.insert(mix_id, with_lyrics);
        }
    }

    Ok((
        SmartMixesResponse {
            style_mixes,
            mood_mixes,
            decade_mixes,
            special_mixes,
        },
        tracks_by_id,
    ))
}

pub fn get_smart_mixes(pool: &DbPool) -> Result<SmartMixesResponse, rusqlite::Error> {
    let scope = resolve_library_scope(pool, None, None)?;
    get_smart_mixes_scoped(pool, scope.as_deref())
}

pub fn get_smart_mixes_scoped(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<SmartMixesResponse, rusqlite::Error> {
    let (resp, _) = build_all_smart_mixes_internal(pool, scope_root)?;
    Ok(resp)
}

pub fn get_smart_mix_detail(
    pool: &DbPool,
    mix_id: &str,
    scope_root: Option<&str>,
) -> Result<Option<SmartMixDetailResponse>, rusqlite::Error> {
    let (resp, mut tracks_map) = build_all_smart_mixes_internal(pool, scope_root)?;
    let all_mixes = resp
        .style_mixes
        .into_iter()
        .chain(resp.mood_mixes)
        .chain(resp.decade_mixes)
        .chain(resp.special_mixes);

    for mix in all_mixes {
        if mix.id == mix_id || mix.id.eq_ignore_ascii_case(mix_id) {
            let tracks = tracks_map.remove(&mix.id).unwrap_or_default();
            return Ok(Some(SmartMixDetailResponse { mix, tracks }));
        }
    }
    Ok(None)
}

#[derive(Debug, Clone)]
pub struct SongRadioOptions {
    pub limit: usize,
    pub exclude_ids: HashSet<i64>,
    pub scope_root: Option<String>,
    pub mode: String, // "cohesive" | "balanced" | "cross-genre"
    pub era: String,  // "auto" | "strict" | "all"
}

impl Default for SongRadioOptions {
    fn default() -> Self {
        Self {
            limit: 30,
            exclude_ids: HashSet::new(),
            scope_root: None,
            mode: "cohesive".to_string(),
            era: "auto".to_string(),
        }
    }
}

pub fn get_song_radio(
    pool: &DbPool,
    seed_track_id: i64,
    limit: usize,
) -> Result<Option<SongRadioResponse>, rusqlite::Error> {
    let scope = resolve_library_scope(pool, None, None)?;
    get_song_radio_scoped(pool, seed_track_id, limit, &HashSet::new(), scope.as_deref())
}

pub fn get_song_radio_scoped(
    pool: &DbPool,
    seed_track_id: i64,
    limit: usize,
    exclude_ids: &HashSet<i64>,
    scope_root: Option<&str>,
) -> Result<Option<SongRadioResponse>, rusqlite::Error> {
    let opts = SongRadioOptions {
        limit,
        exclude_ids: exclude_ids.clone(),
        scope_root: scope_root.map(|s| s.to_string()),
        mode: "cohesive".to_string(),
        era: "auto".to_string(),
    };
    get_song_radio_with_options(pool, seed_track_id, &opts)
}

pub fn get_song_radio_with_options(
    pool: &DbPool,
    seed_track_id: i64,
    opts: &SongRadioOptions,
) -> Result<Option<SongRadioResponse>, rusqlite::Error> {
    let seed = match get_track(pool, seed_track_id)? {
        Some(s) => s,
        None => return Ok(None),
    };

    let mode = normalize_radio_mode(Some(opts.mode.as_str()));
    let era_mode = normalize_era_mode(Some(opts.era.as_str()));
    let limit = opts.limit.clamp(1, 100);
    let effective_scope = opts.scope_root.as_deref().or(seed.library_root.as_deref());
    let conn = get_conn(pool)?;

    let candidates: Vec<Track> = if let Some(root) = effective_scope {
        let mut stmt = conn.prepare("SELECT * FROM tracks WHERE id != ? AND library_root = ?")?;
        let rows = stmt
            .query_map(params![seed_track_id, root], row_to_track)?
            .filter_map(|r| r.ok())
            .filter(|t| !opts.exclude_ids.contains(&t.id))
            .collect();
        rows
    } else {
        let mut stmt = conn.prepare("SELECT * FROM tracks WHERE id != ?")?;
        let rows = stmt
            .query_map(params![seed_track_id], row_to_track)?
            .filter_map(|r| r.ok())
            .filter(|t| !opts.exclude_ids.contains(&t.id))
            .collect();
        rows
    };

    let collect_styles = |t: &Track| -> HashSet<String> {
        let mut set: HashSet<String> = t.styles.iter().map(|s| s.trim().to_lowercase()).collect();
        if let Some(ref g) = t.genre {
            let low = g.trim().to_lowercase();
            if !low.is_empty() {
                set.insert(low);
            }
        }
        if let Some(ref sg) = t.sub_genre {
            for part in sg.split(&[',', ';', '/'][..]) {
                let low = part.trim().to_lowercase();
                if !low.is_empty() {
                    set.insert(low);
                }
            }
        }
        set.remove("");
        set
    };

    let seed_styles = collect_styles(&seed);
    let seed_moods: HashSet<String> = seed.mood.iter().map(|m| m.trim().to_lowercase()).collect();
    let seed_desc_tags = extract_descriptor_tags(&seed);
    let seed_tempo_b = tempo_bucket(seed.tempo.as_deref());
    let seed_artist = primary_artist_for_track(&seed).to_lowercase();
    let seed_high_conf = track_is_high_confidence(&seed);
    let seed_tau = era_half_life(seed.parent_genre.as_deref());

    let era_weight = match era_mode {
        "all" => 0.0,
        "strict" => 3.0,
        _ if seed_tau <= 12.0 => 2.4,
        _ if seed_tau <= 16.0 => 1.5,
        _ => 0.7,
    };

    // Tiered candidate scoring (Stage 1: affinity gate, Stage 2: weighted rank)
    let mut tier0: Vec<(f64, Track)> = Vec::new();
    let mut tier1: Vec<(f64, Track)> = Vec::new();
    let mut tier2: Vec<(f64, Track)> = Vec::new();

    for cand in candidates {
        let affinity = genre_family_affinity(seed.parent_genre.as_deref(), cand.parent_genre.as_deref());
        let cand_styles = collect_styles(&cand);
        let style_hits = cand_styles
            .iter()
            .filter(|s| seed_styles.contains(*s))
            .count()
            .min(3) as f64;
        let mood_hits = cand
            .mood
            .iter()
            .filter(|m| seed_moods.contains(&m.trim().to_lowercase()))
            .count() as f64;
        let cand_desc_tags = extract_descriptor_tags(&cand);
        let tag_hits = cand_desc_tags
            .iter()
            .filter(|tg| seed_desc_tags.contains(*tg))
            .count()
            .min(5) as f64;

        let cand_tempo_b = tempo_bucket(cand.tempo.as_deref());
        let tempo_sim = tempo_similarity(seed_tempo_b, cand_tempo_b);

        let era_score = compute_era_score(
            seed.release_year,
            seed.decade.as_deref(),
            cand.release_year,
            cand.decade.as_deref(),
            seed.parent_genre.as_deref(),
            era_mode,
        );

        let cand_high_conf = track_is_high_confidence(&cand);
        let mood_conf = match (seed_high_conf, cand_high_conf) {
            (true, true) => 1.0,
            (false, false) => 0.35,
            _ => 0.55,
        };

        let same_artist = !seed_artist.is_empty()
            && seed_artist != "unknown artist"
            && primary_artist_for_track(&cand).to_lowercase() == seed_artist;
        let artist_bonus = if same_artist { 1.0 } else { 0.0 };
        let like_play_bonus =
            (if cand.is_liked == 1 { 0.25 } else { 0.0 }) + (if cand.play_count > 0 { 0.15 } else { 0.0 });

        let score = match mode {
            "cross-genre" => {
                // Disable parent gate; boost mood + tempo + descriptor tags to bridge across families
                let xg_mood_conf = match (seed_high_conf, cand_high_conf) {
                    (true, true) => 1.0,
                    _ => 0.65,
                };
                let is_diff_family = seed.parent_genre.is_some()
                    && cand.parent_genre.is_some()
                    && !seed
                        .parent_genre
                        .as_deref()
                        .unwrap_or("")
                        .eq_ignore_ascii_case(cand.parent_genre.as_deref().unwrap_or(""));
                let bridge_bonus = if is_diff_family && mood_hits >= 1.0 && tempo_sim >= 0.35 {
                    1.1
                } else {
                    0.0
                };
                affinity * 0.5
                    + style_hits * 1.2
                    + mood_hits * (3.2 * xg_mood_conf)
                    + tag_hits * 1.6
                    + tempo_sim * 2.0
                    + era_score * (era_weight * 0.7)
                    + bridge_bonus
                    + artist_bonus * 0.4
                    + like_play_bonus
            }
            "balanced" => {
                affinity * 2.4
                    + style_hits * 2.6
                    + mood_hits * (2.0 * mood_conf)
                    + tag_hits * 0.8
                    + tempo_sim * 1.2
                    + era_score * era_weight
                    + artist_bonus * 0.85
                    + like_play_bonus
            }
            _ => {
                // "cohesive" (default)
                affinity * 3.2
                    + style_hits * 3.0
                    + mood_hits * (1.8 * mood_conf)
                    + tag_hits * 0.7
                    + tempo_sim * 1.1
                    + era_score * era_weight
                    + artist_bonus
                    + like_play_bonus
            }
        };

        if score <= 0.0 {
            continue;
        }

        match mode {
            "cohesive" => {
                if affinity >= 0.60 {
                    tier0.push((score, cand));
                } else if affinity >= 0.40 {
                    tier1.push((score, cand));
                } else {
                    tier2.push((score, cand));
                }
            }
            "balanced" => {
                if affinity >= 0.40 {
                    tier0.push((score, cand));
                } else {
                    tier1.push((score, cand));
                }
            }
            _ => {
                tier0.push((score, cand));
            }
        }
    }

    let sort_desc = |v: &mut Vec<(f64, Track)>| {
        v.sort_by(|a, b| {
            b.0.partial_cmp(&a.0)
                .unwrap_or(std::cmp::Ordering::Equal)
                .then_with(|| b.1.is_liked.cmp(&a.1.is_liked))
                .then_with(|| a.1.id.cmp(&b.1.id))
        });
    };
    sort_desc(&mut tier0);
    sort_desc(&mut tier1);
    sort_desc(&mut tier2);

    // Build ordered pool prioritizing gated tiers, only relaxing if under `limit`
    let mut pool_list: Vec<(f64, Track)> = Vec::new();
    pool_list.extend(tier0);
    if pool_list.len() < limit {
        pool_list.extend(tier1);
    }
    if pool_list.len() < limit {
        pool_list.extend(tier2);
    }

    // Artist-diversity spacing: NO consecutive same artist & cap 3 tracks per artist
    let mut chosen: Vec<Track> = Vec::new();
    let mut artist_counts: HashMap<String, usize> = HashMap::new();
    let mut last_artist = seed_artist.clone();
    if !opts.exclude_ids.contains(&seed.id) {
        artist_counts.insert(seed_artist.clone(), 1);
    }

    while chosen.len() < limit && !pool_list.is_empty() {
        let scan_window = pool_list.len().min(80);
        // Priority 1: non-consecutive AND count < 3
        let mut best_idx: Option<usize> = None;
        for (i, (_, trk)) in pool_list.iter().take(scan_window).enumerate() {
            let art = primary_artist_for_track(trk).to_lowercase();
            let count = *artist_counts.get(&art).unwrap_or(&0);
            if count < 3 && art != last_artist {
                best_idx = Some(i);
                break;
            }
        }
        // Priority 2: count < 3 (allow consecutive only if exhausted)
        if best_idx.is_none() {
            for (i, (_, trk)) in pool_list.iter().take(scan_window).enumerate() {
                let art = primary_artist_for_track(trk).to_lowercase();
                let count = *artist_counts.get(&art).unwrap_or(&0);
                if count < 3 {
                    best_idx = Some(i);
                    break;
                }
            }
        }
        // Priority 3: non-consecutive over cap (small catalogs)
        let idx = match best_idx {
            Some(i) => i,
            None => pool_list
                .iter()
                .take(scan_window)
                .position(|(_, trk)| primary_artist_for_track(trk).to_lowercase() != last_artist)
                .unwrap_or(0),
        };

        let (raw_score, mut trk) = pool_list.remove(idx);
        let art = primary_artist_for_track(&trk).to_lowercase();
        *artist_counts.entry(art.clone()).or_insert(0) += 1;
        last_artist = art;
        trk.radio_score = Some((raw_score * 100.0).round() / 100.0);
        chosen.push(trk);
    }

    let mut full_queue = if opts.exclude_ids.contains(&seed.id) {
        Vec::new()
    } else {
        vec![seed.clone()]
    };
    full_queue.extend(chosen);

    let seed_title = seed.title.clone().unwrap_or_else(|| seed.file_name.clone());
    let seed_artist_str = primary_artist_for_track(&seed);
    let mode_label = match mode {
        "balanced" => "Balanced",
        "cross-genre" => "Cross-Genre",
        _ => "Cohesive",
    };

    Ok(Some(SongRadioResponse {
        seed: seed.clone(),
        seed_track: seed,
        name: format!("{} Radio", seed_title),
        subtitle: format!(
            "{} • {} • {} tracks",
            seed_artist_str,
            mode_label,
            full_queue.len()
        ),
        tracks: full_queue.clone(),
        total: full_queue.len(),
        mode: Some(mode.to_string()),
        era: Some(era_mode.to_string()),
    }))
}

// --- Play History, Recent, Listening Stats, Home ---

pub fn record_track_play(
    pool: &DbPool,
    track_id: i64,
    req: &PlayEventRequest,
) -> Result<Option<(i64, String)>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let exists: Option<f64> = conn
        .query_row(
            "SELECT duration FROM tracks WHERE id = ?",
            params![track_id],
            |r| r.get(0),
        )
        .optional()?;
    let track_dur = match exists {
        Some(d) => d,
        None => return Ok(None),
    };

    let now = Utc::now().to_rfc3339();
    let dur_played = req.duration_played.unwrap_or(track_dur).max(0.0);
    let completed = if req.completed.unwrap_or(true) { 1 } else { 0 };
    let source = req.source.as_deref().unwrap_or("");

    conn.execute(
        "INSERT INTO play_history (track_id, played_at, duration_played, completed, source)
         VALUES (?, ?, ?, ?, ?)",
        params![track_id, now, dur_played, completed, source],
    )?;

    conn.execute(
        "UPDATE tracks SET play_count = COALESCE(play_count, 0) + 1, last_played_at = ? WHERE id = ?",
        params![now, track_id],
    )?;

    let new_count: i64 = conn.query_row(
        "SELECT COALESCE(play_count, 0) FROM tracks WHERE id = ?",
        params![track_id],
        |r| r.get(0),
    )?;

    Ok(Some((new_count, now)))
}

pub fn get_recent_history(
    pool: &DbPool,
    scope_root: Option<&str>,
    limit: usize,
) -> Result<Vec<Track>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let lim = limit.clamp(1, 200) as i64;
    if let Some(root) = scope_root {
        let mut stmt = conn.prepare(
            "SELECT t.* FROM tracks t
             WHERE t.library_root = ? AND t.last_played_at IS NOT NULL AND t.last_played_at != ''
             ORDER BY t.last_played_at DESC
             LIMIT ?",
        )?;
        let rows = stmt
            .query_map(params![root, lim], row_to_track)?
            .filter_map(|r| r.ok())
            .collect();
        Ok(rows)
    } else {
        let mut stmt = conn.prepare(
            "SELECT t.* FROM tracks t
             WHERE t.last_played_at IS NOT NULL AND t.last_played_at != ''
             ORDER BY t.last_played_at DESC
             LIMIT ?",
        )?;
        let rows = stmt
            .query_map(params![lim], row_to_track)?
            .filter_map(|r| r.ok())
            .collect();
        Ok(rows)
    }
}

pub fn get_listening_stats(
    pool: &DbPool,
    scope_root: Option<&str>,
    range: &str,
) -> Result<ListeningStatsResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let since_iso: Option<String> = match range {
        "7d" => Some((Utc::now() - ChronoDuration::days(7)).to_rfc3339()),
        "30d" => Some((Utc::now() - ChronoDuration::days(30)).to_rfc3339()),
        _ => None,
    };

    let mut where_parts = Vec::new();
    let mut pvals: Vec<String> = Vec::new();
    if let Some(root) = scope_root {
        where_parts.push("t.library_root = ?".to_string());
        pvals.push(root.to_string());
    }
    if let Some(ref since) = since_iso {
        where_parts.push("ph.played_at >= ?".to_string());
        pvals.push(since.clone());
    }
    let where_sql = if where_parts.is_empty() {
        String::new()
    } else {
        format!("WHERE {}", where_parts.join(" AND "))
    };
    let sql_params: Vec<&dyn rusqlite::ToSql> =
        pvals.iter().map(|s| s as &dyn rusqlite::ToSql).collect();

    let (total_plays, total_listen_seconds): (i64, f64) = conn.query_row(
        &format!(
            "SELECT COUNT(*), COALESCE(SUM(ph.duration_played), 0.0)
             FROM play_history ph
             JOIN tracks t ON t.id = ph.track_id {}",
            where_sql
        ),
        sql_params.as_slice(),
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;

    // Top tracks by play events in range
    let mut stmt = conn.prepare(&format!(
        "SELECT t.*, COUNT(ph.id) as range_plays
         FROM play_history ph
         JOIN tracks t ON t.id = ph.track_id
         {}
         GROUP BY t.id
         ORDER BY range_plays DESC, t.last_played_at DESC
         LIMIT 15",
        where_sql
    ))?;
    let top_tracks: Vec<Track> = stmt
        .query_map(sql_params.as_slice(), row_to_track)?
        .filter_map(|r| r.ok())
        .collect();

    // Aggregate top artists & top genres from play events
    let mut stmt = conn.prepare(&format!(
        "SELECT t.id, t.artist, t.album_artist, t.parent_genre, t.has_cover, ph.duration_played
         FROM play_history ph
         JOIN tracks t ON t.id = ph.track_id {}",
        where_sql
    ))?;

    let mut artist_agg: HashMap<String, (i64, f64, Option<i64>)> = HashMap::new();
    let mut genre_agg: HashMap<String, (i64, f64)> = HashMap::new();

    let ev_rows = stmt.query_map(sql_params.as_slice(), |r| {
        Ok((
            r.get::<_, i64>(0)?,
            r.get::<_, Option<String>>(1)?,
            r.get::<_, Option<String>>(2)?,
            r.get::<_, Option<String>>(3)?,
            r.get::<_, i32>(4)?,
            r.get::<_, f64>(5)?,
        ))
    })?;

    for row in ev_rows.flatten() {
        let (tid, artist, album_artist, pgenre, has_cover, dur) = row;
        let dummy = Track {
            artist,
            album_artist,
            ..Default::default()
        };
        let art = primary_artist_for_track(&dummy);
        let entry = artist_agg.entry(art).or_insert((0, 0.0, None));
        entry.0 += 1;
        entry.1 += dur;
        if entry.2.is_none() && has_cover == 1 {
            entry.2 = Some(tid);
        }
        if let Some(pg) = pgenre.filter(|s| !s.trim().is_empty()) {
            let g_entry = genre_agg.entry(pg).or_insert((0, 0.0));
            g_entry.0 += 1;
            g_entry.1 += dur;
        }
    }

    let mut top_artists: Vec<ArtistPlayCount> = artist_agg
        .into_iter()
        .map(|(name, (plays, seconds, cover_track_id))| ArtistPlayCount {
            name,
            plays,
            seconds: seconds.round(),
            cover_track_id,
        })
        .collect();
    top_artists.sort_by(|a, b| b.plays.cmp(&a.plays));
    top_artists.truncate(12);

    let mut top_genres: Vec<GenrePlayCount> = genre_agg
        .into_iter()
        .map(|(name, (plays, seconds))| GenrePlayCount {
            name,
            plays,
            seconds: seconds.round(),
        })
        .collect();
    top_genres.sort_by(|a, b| b.plays.cmp(&a.plays));
    top_genres.truncate(12);

    Ok(ListeningStatsResponse {
        total_plays,
        total_listen_seconds: total_listen_seconds.round(),
        top_tracks,
        top_artists,
        top_genres,
    })
}

// --- Albums, Artists, Folders, Home, Search ---

pub fn get_albums(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<Vec<AlbumSummary>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let tracks = load_scoped_tracks(&conn, scope_root, "COALESCE(disc_number,1) ASC, COALESCE(track_number,9999) ASC, id ASC")?;

    struct AlbumAcc {
        name: String,
        artist_counts: HashMap<String, usize>,
        year: Option<i32>,
        track_count: usize,
        total_duration: f64,
        cover_track_id: Option<i64>,
        cover_v: Option<String>,
        genre_counts: HashMap<String, usize>,
    }

    let mut map: HashMap<String, AlbumAcc> = HashMap::new();
    for t in tracks {
        let raw_album = t
            .album
            .as_deref()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("Unknown Album");
        let key = raw_album.to_lowercase();
        let art = primary_artist_for_track(&t);

        let entry = map.entry(key).or_insert_with(|| AlbumAcc {
            name: raw_album.to_string(),
            artist_counts: HashMap::new(),
            year: t.release_year,
            track_count: 0,
            total_duration: 0.0,
            cover_track_id: None,
            cover_v: None,
            genre_counts: HashMap::new(),
        });

        *entry.artist_counts.entry(art).or_insert(0) += 1;
        entry.track_count += 1;
        entry.total_duration += t.duration;
        if entry.year.is_none() {
            entry.year = t.release_year;
        }
        if entry.cover_track_id.is_none() && t.has_cover == 1 {
            entry.cover_track_id = Some(t.id);
            entry.cover_v = t.cover_v.clone();
        }
        if let Some(ref g) = t.genre.as_ref().or(t.parent_genre.as_ref()) {
            if !g.is_empty() {
                *entry.genre_counts.entry((*g).clone()).or_insert(0) += 1;
            }
        }
    }

    let mut albums: Vec<AlbumSummary> = map
        .into_values()
        .map(|acc| {
            let artist = acc
                .artist_counts
                .into_iter()
                .max_by_key(|(_, c)| *c)
                .map(|(a, _)| a)
                .unwrap_or_else(|| "Unknown Artist".to_string());
            let mut genres: Vec<(String, usize)> = acc.genre_counts.into_iter().collect();
            genres.sort_by(|a, b| b.1.cmp(&a.1));
            let top_genres = genres.into_iter().take(3).map(|(g, _)| g).collect();
            AlbumSummary {
                name: acc.name,
                artist,
                year: acc.year,
                track_count: acc.track_count,
                total_duration: (acc.total_duration * 10.0).round() / 10.0,
                cover_track_id: acc.cover_track_id,
                cover_v: acc.cover_v,
                genres: top_genres,
            }
        })
        .collect();

    albums.sort_by(|a, b| {
        b.track_count
            .cmp(&a.track_count)
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });
    Ok(albums)
}

pub fn get_artists(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<Vec<ArtistSummary>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let tracks = load_scoped_tracks(&conn, scope_root, "play_count DESC, is_liked DESC, id ASC")?;

    struct ArtistAcc {
        name: String,
        track_count: usize,
        albums: HashSet<String>,
        cover_track_id: Option<i64>,
        cover_v: Option<String>,
        genre_counts: HashMap<String, usize>,
    }

    let mut map: HashMap<String, ArtistAcc> = HashMap::new();
    for t in tracks {
        let art = primary_artist_for_track(&t);
        let key = art.to_lowercase();
        let entry = map.entry(key).or_insert_with(|| ArtistAcc {
            name: art.clone(),
            track_count: 0,
            albums: HashSet::new(),
            cover_track_id: None,
            cover_v: None,
            genre_counts: HashMap::new(),
        });
        entry.track_count += 1;
        if let Some(ref alb) = t.album {
            let trimmed = alb.trim();
            if !trimmed.is_empty() {
                entry.albums.insert(trimmed.to_lowercase());
            }
        }
        if entry.cover_track_id.is_none() && t.has_cover == 1 {
            entry.cover_track_id = Some(t.id);
            entry.cover_v = t.cover_v.clone();
        }
        if let Some(ref g) = t.parent_genre.as_ref().or(t.genre.as_ref()) {
            if !g.is_empty() {
                *entry.genre_counts.entry((*g).clone()).or_insert(0) += 1;
            }
        }
    }

    let mut artists: Vec<ArtistSummary> = map
        .into_values()
        .map(|acc| {
            let mut genres: Vec<(String, usize)> = acc.genre_counts.into_iter().collect();
            genres.sort_by(|a, b| b.1.cmp(&a.1));
            ArtistSummary {
                name: acc.name,
                track_count: acc.track_count,
                album_count: acc.albums.len().max(1),
                cover_track_id: acc.cover_track_id,
                cover_v: acc.cover_v,
                genres: genres.into_iter().take(3).map(|(g, _)| g).collect(),
            }
        })
        .collect();

    artists.sort_by(|a, b| {
        b.track_count
            .cmp(&a.track_count)
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });
    Ok(artists)
}

pub fn get_album_detail(
    pool: &DbPool,
    scope_root: Option<&str>,
    name: &str,
    artist_opt: Option<&str>,
) -> Result<Option<Value>, rusqlite::Error> {
    let target = name.trim().to_lowercase();
    if target.is_empty() {
        return Ok(None);
    }
    let conn = get_conn(pool)?;
    let all = load_scoped_tracks(
        &conn,
        scope_root,
        "COALESCE(disc_number,1) ASC, COALESCE(track_number,9999) ASC, title COLLATE NOCASE ASC, id ASC",
    )?;
    let artist_filter = artist_opt
        .map(|s| s.trim().to_lowercase())
        .filter(|s| !s.is_empty());

    let tracks: Vec<Track> = all
        .into_iter()
        .filter(|t| {
            let alb = t
                .album
                .as_deref()
                .map(|s| s.trim().to_lowercase())
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "unknown album".to_string());
            if alb != target {
                return false;
            }
            if let Some(ref af) = artist_filter {
                let pa = primary_artist_for_track(t).to_lowercase();
                let raw_a = t.artist.as_deref().unwrap_or("").to_lowercase();
                pa == *af || raw_a.contains(af.as_str())
            } else {
                true
            }
        })
        .collect();

    if tracks.is_empty() {
        return Ok(None);
    }

    let first = &tracks[0];
    let display_name = first
        .album
        .clone()
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| "Unknown Album".to_string());
    let display_artist = primary_artist_for_track(first);
    let total_duration: f64 = tracks.iter().map(|t| t.duration).sum();
    let cover_track = tracks.iter().find(|t| t.has_cover == 1);
    let year = tracks.iter().find_map(|t| t.release_year);

    Ok(Some(json!({
        "album": {
            "name": display_name,
            "artist": display_artist,
            "year": year,
            "track_count": tracks.len(),
            "total_duration": (total_duration * 10.0).round() / 10.0,
            "cover_track_id": cover_track.map(|t| t.id),
            "cover_v": cover_track.and_then(|t| t.cover_v.clone())
        },
        "tracks": tracks
    })))
}

pub fn get_artist_detail(
    pool: &DbPool,
    scope_root: Option<&str>,
    name: &str,
) -> Result<Option<Value>, rusqlite::Error> {
    let target = name.trim().to_lowercase();
    if target.is_empty() {
        return Ok(None);
    }
    let conn = get_conn(pool)?;
    let all = load_scoped_tracks(&conn, scope_root, "play_count DESC, is_liked DESC, id ASC")?;

    let mut tracks: Vec<Track> = Vec::new();
    let mut genres_map: HashMap<String, usize> = HashMap::new();
    let mut album_names: HashSet<String> = HashSet::new();
    let mut cover_track_id = None;
    let mut cover_v = None;

    for t in all {
        let pa = primary_artist_for_track(&t).to_lowercase();
        let raw_a = t.artist.as_deref().unwrap_or("").to_lowercase();
        if pa == target || raw_a == target || raw_a.contains(&target) {
            if cover_track_id.is_none() && t.has_cover == 1 {
                cover_track_id = Some(t.id);
                cover_v = t.cover_v.clone();
            }
            if let Some(ref alb) = t.album {
                let tr = alb.trim();
                if !tr.is_empty() {
                    album_names.insert(tr.to_lowercase());
                }
            }
            if let Some(ref g) = t.parent_genre.as_ref().or(t.genre.as_ref()) {
                if !g.is_empty() {
                    *genres_map.entry((*g).clone()).or_insert(0) += 1;
                }
            }
            tracks.push(t);
        }
    }

    if tracks.is_empty() {
        return Ok(None);
    }

    let mut genres: Vec<(String, usize)> = genres_map.into_iter().collect();
    genres.sort_by(|a, b| b.1.cmp(&a.1));
    let top_genres: Vec<String> = genres.into_iter().take(4).map(|(g, _)| g).collect();

    let all_albums = get_albums(pool, scope_root)?;
    let artist_albums: Vec<AlbumSummary> = all_albums
        .into_iter()
        .filter(|a| album_names.contains(&a.name.to_lowercase()))
        .collect();

    Ok(Some(json!({
        "artist": {
            "name": name.trim(),
            "track_count": tracks.len(),
            "album_count": artist_albums.len().max(1),
            "cover_track_id": cover_track_id,
            "cover_v": cover_v,
            "genres": top_genres
        },
        "albums": artist_albums,
        "tracks": tracks
    })))
}

pub fn get_folders(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<FoldersResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let tracks = load_scoped_tracks(&conn, scope_root, "file_path ASC")?;
    let root_str = scope_root.unwrap_or("").to_string();

    struct FolderAcc {
        path: String,
        relative_path: String,
        name: String,
        track_count: usize,
        cover_track_id: Option<i64>,
    }

    let mut map: HashMap<String, FolderAcc> = HashMap::new();
    for t in tracks {
        let parent_dir = Path::new(&t.file_path)
            .parent()
            .map(|p| normalize_root_path(&p.to_string_lossy()))
            .unwrap_or_else(|| root_str.clone());

        let rel = if !root_str.is_empty() {
            Path::new(&parent_dir)
                .strip_prefix(Path::new(&root_str))
                .ok()
                .map(|r| r.to_string_lossy().replace('\\', "/"))
                .unwrap_or_default()
        } else {
            String::new()
        };

        let name = if rel.is_empty() {
            library_name_from_path(&parent_dir)
        } else {
            library_name_from_path(&parent_dir)
        };

        let key = parent_dir.to_lowercase();
        let entry = map.entry(key).or_insert_with(|| FolderAcc {
            path: parent_dir,
            relative_path: if rel.is_empty() {
                ".".to_string()
            } else {
                rel
            },
            name,
            track_count: 0,
            cover_track_id: None,
        });
        entry.track_count += 1;
        if entry.cover_track_id.is_none() && t.has_cover == 1 {
            entry.cover_track_id = Some(t.id);
        }
    }

    let mut folders: Vec<FolderSummary> = map
        .into_values()
        .map(|f| FolderSummary {
            path: f.path,
            relative_path: f.relative_path,
            name: f.name,
            track_count: f.track_count,
            cover_track_id: f.cover_track_id,
        })
        .collect();
    folders.sort_by(|a, b| a.relative_path.cmp(&b.relative_path));

    Ok(FoldersResponse {
        root_path: root_str,
        folders,
    })
}

pub fn get_home_data(
    pool: &DbPool,
    scope_root: Option<&str>,
) -> Result<HomeResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let all_tracks = load_scoped_tracks(&conn, scope_root, "id ASC")?;
    let recent = get_recent_history(pool, scope_root, 12)?;

    let mut top_played: Vec<Track> = all_tracks
        .iter()
        .filter(|t| t.play_count > 0)
        .cloned()
        .collect();
    top_played.sort_by(|a, b| b.play_count.cmp(&a.play_count));
    top_played.truncate(12);

    // Quick Picks: 6 diverse tracks across distinct artists & genres (preferring covers & liked/played)
    let mut quick_picks: Vec<Track> = Vec::new();
    let mut picked_artists = HashSet::new();
    let mut picked_ids = HashSet::new();

    // Seed with up to 2 recent/liked first, then evenly spaced diverse tracks across the library
    for t in recent.iter().take(2) {
        let a = primary_artist_for_track(t).to_lowercase();
        if picked_ids.insert(t.id) {
            picked_artists.insert(a);
            quick_picks.push(t.clone());
        }
    }

    let with_covers: Vec<&Track> = all_tracks.iter().filter(|t| t.has_cover == 1).collect();
    let source_pool: Vec<&Track> = if with_covers.len() >= 6 {
        with_covers
    } else {
        all_tracks.iter().collect()
    };

    if !source_pool.is_empty() && quick_picks.len() < 6 {
        // Daily deterministic rotation offset so Home feels alive & never shows 5 consecutive same-artist rows
        let day_seed = (Utc::now().timestamp() / 86_400) as usize;
        let len = source_pool.len();
        let step = (len / 6).max(1);
        for k in 0..len {
            let idx = (day_seed * 17 + k * step + (k / 6)) % len;
            let t = source_pool[idx];
            let a = primary_artist_for_track(t).to_lowercase();
            if !picked_ids.contains(&t.id) && !picked_artists.contains(&a) {
                picked_ids.insert(t.id);
                picked_artists.insert(a);
                quick_picks.push(t.clone());
                if quick_picks.len() >= 6 {
                    break;
                }
            }
        }
        // Fallback fill if library has < 6 distinct artists
        if quick_picks.len() < 6 {
            for t in source_pool {
                if picked_ids.insert(t.id) {
                    quick_picks.push(t.clone());
                    if quick_picks.len() >= 6 {
                        break;
                    }
                }
            }
        }
    }

    let mut top_artists = get_artists(pool, scope_root)?;
    top_artists.truncate(12);

    let total_tracks = all_tracks.len() as i64;
    let total_duration_sec: f64 = all_tracks.iter().map(|t| t.duration).sum();
    let tagged_count = all_tracks
        .iter()
        .filter(|t| t.parent_genre.as_deref().map(|s| !s.is_empty()).unwrap_or(false))
        .count() as i64;
    let untagged_count = total_tracks - tagged_count;
    let liked_count = all_tracks.iter().filter(|t| t.is_liked == 1).count() as i64;
    let active_library_name = match scope_root {
        Some(r) => library_name_from_path(r),
        None => "All Libraries".to_string(),
    };

    Ok(HomeResponse {
        recent,
        top_played,
        quick_picks,
        top_artists,
        library_pulse: LibraryPulse {
            total_tracks,
            total_duration_sec: total_duration_sec.round(),
            tagged_count,
            untagged_count,
            liked_count,
            active_library_name,
        },
    })
}

pub fn search_catalog(
    pool: &DbPool,
    scope_root: Option<&str>,
    query: &str,
    limit: usize,
) -> Result<SearchResponse, rusqlite::Error> {
    let q = query.trim().to_lowercase();
    let lim = limit.clamp(1, 50);

    if q.is_empty() {
        return Ok(SearchResponse {
            tracks: Vec::new(),
            artists: Vec::new(),
            albums: Vec::new(),
            playlists: Vec::new(),
        });
    }

    let conn = get_conn(pool)?;
    let all_tracks = load_scoped_tracks(&conn, scope_root, "play_count DESC, is_liked DESC, id ASC")?;

    let score_str = |s: &str, weight: i32| -> i32 {
        let low = s.to_lowercase();
        if low == q {
            weight * 4
        } else if low.starts_with(&q) {
            weight * 3
        } else if low.contains(&format!(" {}", q)) {
            weight * 2
        } else if low.contains(&q) {
            weight
        } else {
            0
        }
    };

    let mut scored_tracks: Vec<(i32, Track)> = Vec::new();
    for t in all_tracks {
        let mut s = 0;
        if let Some(ref title) = t.title {
            s += score_str(title, 10);
        }
        if let Some(ref artist) = t.artist {
            s += score_str(artist, 8);
        }
        if let Some(ref aa) = t.album_artist {
            s += score_str(aa, 7);
        }
        if let Some(ref alb) = t.album {
            s += score_str(alb, 6);
        }
        if let Some(ref g) = t.genre {
            s += score_str(g, 4);
        }
        if let Some(ref pg) = t.parent_genre {
            s += score_str(pg, 3);
        }
        for st in &t.styles {
            s += score_str(st, 3);
        }
        for m in &t.mood {
            s += score_str(m, 3);
        }
        for tg in &t.tags {
            s += score_str(tg, 2);
        }
        if s == 0 {
            s += score_str(&t.file_name, 2);
        }
        if s > 0 {
            scored_tracks.push((s, t));
        }
    }
    scored_tracks.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| b.1.play_count.cmp(&a.1.play_count)));
    let tracks: Vec<Track> = scored_tracks.into_iter().take(lim).map(|(_, t)| t).collect();

    let mut artists: Vec<(i32, ArtistSummary)> = get_artists(pool, scope_root)?
        .into_iter()
        .filter_map(|a| {
            let s = score_str(&a.name, 10);
            if s > 0 {
                Some((s, a))
            } else {
                None
            }
        })
        .collect();
    artists.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| b.1.track_count.cmp(&a.1.track_count)));
    let matched_artists = artists.into_iter().take(lim).map(|(_, a)| a).collect();

    let mut albums: Vec<(i32, AlbumSummary)> = get_albums(pool, scope_root)?
        .into_iter()
        .filter_map(|alb| {
            let s = score_str(&alb.name, 10) + score_str(&alb.artist, 5);
            if s > 0 {
                Some((s, alb))
            } else {
                None
            }
        })
        .collect();
    albums.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| b.1.track_count.cmp(&a.1.track_count)));
    let matched_albums = albums.into_iter().take(lim).map(|(_, a)| a).collect();

    let playlists: Vec<Playlist> = get_playlists(pool)?
        .into_iter()
        .filter(|p| {
            p.name.to_lowercase().contains(&q) || p.description.to_lowercase().contains(&q)
        })
        .take(lim)
        .collect();

    Ok(SearchResponse {
        tracks,
        artists: matched_artists,
        albums: matched_albums,
        playlists,
    })
}

// --- Lyrics DB + File Resolution ---

pub fn get_track_lyrics(pool: &DbPool, track: &Track) -> Result<LyricsResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let db_override: Option<(String, String, Option<String>, i32)> = conn
        .query_row(
            "SELECT plain, lrc, source_provider, COALESCE(offset_ms, 0) FROM track_lyrics WHERE track_id = ?",
            params![track.id],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)),
        )
        .optional()?;

    if let Some((plain, lrc, source_provider, offset_ms)) = db_override {
        let is_lrc = !lrc.trim().is_empty();
        let raw_owned = if is_lrc { lrc } else { plain.clone() };
        if !raw_owned.trim().is_empty() {
            let effective = if offset_ms != 0 && is_lrc {
                apply_lrc_offset(&raw_owned, offset_ms)
            } else {
                raw_owned.clone()
            };
            let (synced, lines, parsed_plain) = parse_lrc(&effective);
            return Ok(LyricsResponse {
                track_id: track.id,
                has_lyrics: true,
                synced,
                source: if synced || is_lrc {
                    "lrc".to_string()
                } else {
                    "uslt".to_string()
                },
                lines,
                plain: if parsed_plain.is_empty() {
                    plain
                } else {
                    parsed_plain
                },
                offset_ms,
                source_provider,
                raw_lrc: Some(raw_owned),
            });
        }
    }

    Ok(extract_lyrics_for_file(track.id, &track.file_path))
}

pub fn save_track_lyrics(
    pool: &DbPool,
    track: &Track,
    req: &LyricsUpdateRequest,
) -> Result<LyricsResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let lrc_text = req.lrc.as_deref().unwrap_or("").trim().to_string();
    let plain_in = req.plain.as_deref().unwrap_or("").trim().to_string();
    let raw = if !lrc_text.is_empty() {
        lrc_text.clone()
    } else {
        plain_in.clone()
    };

    let now = Utc::now().to_rfc3339();
    if raw.is_empty() {
        conn.execute(
            "DELETE FROM track_lyrics WHERE track_id = ?",
            params![track.id],
        )?;
        // Fix: remove any previously written sidecar .lrc so clearing truly clears it
        let _ = delete_sidecar_lrc(&track.file_path);
        let fallback = extract_lyrics_for_file(track.id, &track.file_path);
        let has_l = if fallback.has_lyrics { 1 } else { 0 };
        conn.execute(
            "UPDATE tracks SET has_lyrics = ? WHERE id = ?",
            params![has_l, track.id],
        )?;
        return Ok(fallback);
    }

    let offset_ms = req.offset_ms.unwrap_or(0).clamp(-30_000, 30_000);
    let source_provider = req
        .source_provider
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string());

    let effective = if offset_ms != 0 && !lrc_text.is_empty() {
        apply_lrc_offset(&raw, offset_ms)
    } else {
        raw.clone()
    };
    let (synced, lines, parsed_plain) = parse_lrc(&effective);
    let final_plain = if !plain_in.is_empty() {
        plain_in
    } else {
        parsed_plain.clone()
    };

    conn.execute(
        "INSERT OR REPLACE INTO track_lyrics (track_id, plain, lrc, updated_at, source_provider, offset_ms) VALUES (?, ?, ?, ?, ?, ?)",
        params![track.id, final_plain, lrc_text, now, source_provider, offset_ms],
    )?;
    conn.execute(
        "UPDATE tracks SET has_lyrics = 1, updated_at = ? WHERE id = ?",
        params![now, track.id],
    )?;

    // Also persist sidecar .lrc next to file if audio directory is writable & LRC provided
    if !lrc_text.is_empty() {
        let sidecar_content = if offset_ms != 0 {
            apply_lrc_offset(&lrc_text, offset_ms)
        } else {
            lrc_text.clone()
        };
        let _ = save_sidecar_lrc(&track.file_path, &sidecar_content);
    }

    Ok(LyricsResponse {
        track_id: track.id,
        has_lyrics: true,
        synced,
        source: if synced || !lrc_text.is_empty() {
            "lrc".to_string()
        } else {
            "uslt".to_string()
        },
        lines,
        plain: final_plain,
        offset_ms,
        source_provider,
        raw_lrc: Some(raw),
    })
}

// --- Playback State Persistence ---

pub fn get_player_state(pool: &DbPool) -> Result<PlayerState, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let raw: Option<String> = conn
        .query_row(
            "SELECT state_json FROM playback_state WHERE id = 1",
            [],
            |r| r.get(0),
        )
        .optional()?;
    match raw {
        Some(json_str) => Ok(serde_json::from_str::<PlayerState>(&json_str).unwrap_or_default()),
        None => Ok(PlayerState::default()),
    }
}

pub fn save_player_state(pool: &DbPool, state: &PlayerState) -> Result<(), rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();
    let json_str = serde_json::to_string(state).unwrap_or_else(|_| "{}".to_string());
    conn.execute(
        "INSERT OR REPLACE INTO playback_state (id, state_json, updated_at) VALUES (1, ?, ?)",
        params![json_str, now],
    )?;
    Ok(())
}

// --- Export / Import ---

pub fn export_all_metadata(
    pool: &DbPool,
    base_folder: Option<&str>,
) -> Result<ExportMetadataResponse, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let mut stmt = conn.prepare("SELECT * FROM tracks ORDER BY id ASC")?;
    let rows: Vec<Track> = stmt
        .query_map([], row_to_track)?
        .filter_map(|r| r.ok())
        .collect();

    let mut exported_tracks = Vec::new();
    let mut tagged_count = 0;
    let mut unprocessed_count = 0;

    for t in rows {
        let mut rel_path = t.file_name.clone();
        if let Some(base) = base_folder {
            if !path_starts_with_root(&t.file_path, base) {
                continue;
            }
            if let Ok(rel) = Path::new(&t.file_path).strip_prefix(Path::new(base)) {
                let p_str = rel.to_string_lossy().replace('\\', "/");
                if !p_str.starts_with("..") && !p_str.is_empty() {
                    rel_path = p_str;
                }
            }
        }

        let is_tagged = t
            .parent_genre
            .as_ref()
            .map(|p| !p.is_empty())
            .unwrap_or(false)
            && (t.genre.as_ref().map(|g| !g.is_empty()).unwrap_or(false) || !t.styles.is_empty());

        if is_tagged {
            tagged_count += 1;
        } else {
            unprocessed_count += 1;
        }

        let title = t.title.unwrap_or_else(|| {
            Path::new(&t.file_name)
                .file_stem()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_else(|| t.file_name.clone())
        });

        exported_tracks.push(ExportTrackMetadata {
            relative_path: rel_path,
            file_name: t.file_name,
            file_size: t.file_size,
            title,
            artist: t.artist.unwrap_or_else(|| "Unknown Artist".to_string()),
            album: t.album.unwrap_or_default(),
            release_year: t.release_year,
            decade: t.decade,
            parent_genre: t.parent_genre,
            genre: t.genre,
            sub_genre: t.sub_genre,
            styles: t.styles,
            mood: t.mood,
            tags: t.tags,
            tempo: t.tempo,
            duration_ms: (t.duration * 1000.0).round() as i64,
            has_cover: t.has_cover == 1,
            ai_tagged: t.status == "analyzed" || t.status == "saved",
            is_liked: t.is_liked == 1,
        });
    }

    let root_name = base_folder
        .and_then(|b| Path::new(b).file_name())
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| "Library".to_string());

    Ok(ExportMetadataResponse {
        version: "2.0".to_string(),
        generated_at: Utc::now().to_rfc3339(),
        library_root_name: root_name,
        total_tracks: exported_tracks.len(),
        tagged_tracks: tagged_count,
        unprocessed_count,
        tracks: exported_tracks,
    })
}

pub fn export_liked_tracks(
    pool: &DbPool,
    base_folder: Option<&str>,
) -> Result<Value, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let mut stmt = conn.prepare(
        "SELECT file_path, file_name, duration, title, artist, album FROM tracks WHERE is_liked = 1 ORDER BY title ASC",
    )?;

    let mut likes = Vec::new();
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, f64>(2)?,
            r.get::<_, Option<String>>(3)?,
            r.get::<_, Option<String>>(4)?,
            r.get::<_, Option<String>>(5)?,
        ))
    })?;

    for r_res in rows {
        let (file_path, file_name, duration, title, artist, album) = r_res?;
        if let Some(base) = base_folder {
            if !path_starts_with_root(&file_path, base) {
                continue;
            }
        }
        let mut rel_path = file_name.clone();
        if let Some(base) = base_folder {
            if let Ok(rel) = Path::new(&file_path).strip_prefix(Path::new(base)) {
                let p_str = rel.to_string_lossy().replace('\\', "/");
                if !p_str.starts_with("..") && !p_str.is_empty() {
                    rel_path = p_str;
                }
            }
        }

        likes.push(json!({
            "file_path": file_path,
            "file_name": file_name,
            "title": title,
            "artist": artist,
            "album": album,
            "relative_path": rel_path,
            "duration_ms": (duration * 1000.0).round() as i64,
            "is_liked": 1
        }));
    }

    Ok(json!({
        "version": "1.0",
        "exported_at": Utc::now().to_rfc3339(),
        "count": likes.len(),
        "likes": likes
    }))
}

pub fn import_liked_tracks(pool: &DbPool, items: Vec<Value>) -> Result<Value, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let mut stmt =
        conn.prepare("SELECT id, file_path, file_name, title, artist, duration, is_liked FROM tracks")?;

    struct TrackEntry {
        id: i64,
        file_path: String,
        file_name: String,
        title: Option<String>,
        artist: Option<String>,
        duration: f64,
        is_liked: i32,
    }

    let mut all_rows: Vec<TrackEntry> = stmt
        .query_map([], |r| {
            Ok(TrackEntry {
                id: r.get(0)?,
                file_path: r.get(1)?,
                file_name: r.get(2)?,
                title: r.get(3)?,
                artist: r.get(4)?,
                duration: r.get(5)?,
                is_liked: r.get(6)?,
            })
        })?
        .filter_map(|r| r.ok())
        .collect();

    let normalize_text = |s: &str| -> String {
        RE_NORM_TEXT
            .replace_all(&s.to_lowercase(), "")
            .to_string()
    };

    let normalize_filename = |s: &str| -> String {
        let stem = Path::new(s)
            .file_stem()
            .map(|x| x.to_string_lossy())
            .unwrap_or_default();
        let cleaned = RE_NORM_NUM.replace(&stem, "");
        RE_NON_ALNUM
            .replace_all(&cleaned.to_lowercase(), "")
            .to_string()
    };

    let mut matched = 0;
    let mut updated = 0;
    let mut matched_ids = HashSet::new();
    let now = Utc::now().to_rfc3339();

    for item in &items {
        let obj = match item.as_object() {
            Some(o) => o,
            None => continue,
        };

        let item_path = obj
            .get("file_path")
            .or_else(|| obj.get("relative_path"))
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .replace('\\', "/")
            .to_lowercase();

        let item_file_name = obj
            .get("file_name")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_lowercase();

        let item_title = obj
            .get("title")
            .and_then(|v| v.as_str())
            .map(normalize_text)
            .unwrap_or_default();
        let item_artist = obj
            .get("artist")
            .and_then(|v| v.as_str())
            .map(normalize_text)
            .unwrap_or_default();

        let item_dur = obj
            .get("duration_ms")
            .and_then(|v| v.as_f64())
            .map(|d| d / 1000.0)
            .or_else(|| obj.get("duration").and_then(|v| v.as_f64()))
            .unwrap_or(0.0);

        let desired_like = if obj.get("is_liked").and_then(|v| v.as_i64()) == Some(0)
            || obj.get("is_liked").and_then(|v| v.as_bool()) == Some(false)
        {
            0
        } else {
            1
        };

        let mut target_idx = None;

        if !item_path.is_empty() {
            let norm_item_path = item_path.trim_start_matches('/');
            for (idx, r) in all_rows.iter().enumerate() {
                if matched_ids.contains(&r.id) {
                    continue;
                }
                let fp = r.file_path.replace('\\', "/").to_lowercase();
                let fn_str = r.file_name.to_lowercase();
                if fp == norm_item_path
                    || fp.ends_with(&format!("/{}", norm_item_path))
                    || fn_str == norm_item_path
                {
                    target_idx = Some(idx);
                    break;
                }
            }
        }

        if target_idx.is_none() && !item_file_name.is_empty() {
            let norm_item_file = normalize_filename(&item_file_name);
            if !norm_item_file.is_empty() {
                for (idx, r) in all_rows.iter().enumerate() {
                    if matched_ids.contains(&r.id) {
                        continue;
                    }
                    let norm_file = normalize_filename(&r.file_name);
                    if norm_file == norm_item_file {
                        if item_dur > 0.0 && r.duration > 0.0 {
                            if (r.duration - item_dur).abs() <= 3.0 {
                                target_idx = Some(idx);
                                break;
                            }
                        } else {
                            target_idx = Some(idx);
                            break;
                        }
                    }
                }
            }
        }

        if target_idx.is_none() && !item_title.is_empty() && !item_artist.is_empty() {
            for (idx, r) in all_rows.iter().enumerate() {
                if matched_ids.contains(&r.id) {
                    continue;
                }
                let r_title = r
                    .title
                    .as_deref()
                    .map(normalize_text)
                    .unwrap_or_default();
                let r_artist = r
                    .artist
                    .as_deref()
                    .map(normalize_text)
                    .unwrap_or_default();
                if r_title == item_title && r_artist == item_artist {
                    target_idx = Some(idx);
                    break;
                }
            }
        }

        if let Some(idx) = target_idx {
            let r = &mut all_rows[idx];
            matched_ids.insert(r.id);
            matched += 1;
            if r.is_liked != desired_like {
                conn.execute(
                    "UPDATE tracks SET is_liked = ?, updated_at = ? WHERE id = ?",
                    params![desired_like, &now, r.id],
                )?;
                r.is_liked = desired_like;
                updated += 1;
            }
        }
    }

    Ok(json!({
        "total": items.len(),
        "matched": matched,
        "updated": updated
    }))
}

// --- Playlists Operations ---

pub fn create_playlist(
    pool: &DbPool,
    name: &str,
    description: &str,
) -> Result<i64, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();
    conn.execute(
        "INSERT INTO playlists (name, description, created_at, updated_at) VALUES (?, ?, ?, ?)",
        params![name.trim(), description.trim(), now, now],
    )?;
    Ok(conn.last_insert_rowid())
}

pub fn get_playlists(pool: &DbPool) -> Result<Vec<Playlist>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let mut stmt = conn.prepare(
        "SELECT p.id, p.name, p.description, p.cover_url, p.created_at, p.updated_at,
                COUNT(pt.track_id) as track_count,
                (SELECT t.has_cover FROM playlist_tracks pt2
                 JOIN tracks t ON pt2.track_id = t.id
                 WHERE pt2.playlist_id = p.id AND t.has_cover = 1
                 ORDER BY pt2.position ASC
                 LIMIT 1) as has_cover_preview,
                (SELECT pt2.track_id FROM playlist_tracks pt2
                 JOIN tracks t ON pt2.track_id = t.id
                 WHERE pt2.playlist_id = p.id AND t.has_cover = 1
                 ORDER BY pt2.position ASC
                 LIMIT 1) as preview_track_id
         FROM playlists p
         LEFT JOIN playlist_tracks pt ON p.id = pt.playlist_id
         GROUP BY p.id
         ORDER BY p.updated_at DESC",
    )?;

    let rows = stmt.query_map([], |r| {
        Ok(Playlist {
            id: r.get(0)?,
            name: r.get(1)?,
            description: r.get(2)?,
            cover_url: r.get(3)?,
            created_at: r.get(4)?,
            updated_at: r.get(5)?,
            track_count: r.get(6)?,
            has_cover_preview: r.get(7)?,
            preview_track_id: r.get(8)?,
            tracks: None,
        })
    })?;

    let mut list = Vec::new();
    for item in rows {
        list.push(item?);
    }
    Ok(list)
}

pub fn get_playlist(
    pool: &DbPool,
    playlist_id: i64,
) -> Result<Option<Playlist>, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let playlist_opt = conn
        .query_row(
            "SELECT id, name, description, cover_url, created_at, updated_at FROM playlists WHERE id = ?",
            params![playlist_id],
            |r| {
                Ok(Playlist {
                    id: r.get(0)?,
                    name: r.get(1)?,
                    description: r.get(2)?,
                    cover_url: r.get(3)?,
                    created_at: r.get(4)?,
                    updated_at: r.get(5)?,
                    track_count: 0,
                    has_cover_preview: None,
                    preview_track_id: None,
                    tracks: None,
                })
            },
        )
        .optional()?;

    let mut playlist = match playlist_opt {
        Some(p) => p,
        None => return Ok(None),
    };

    let mut stmt = conn.prepare(
        "SELECT t.*, pt.position, pt.added_at as playlist_added_at
         FROM playlist_tracks pt
         JOIN tracks t ON pt.track_id = t.id
         WHERE pt.playlist_id = ?
         ORDER BY pt.position ASC, pt.added_at ASC",
    )?;

    let track_rows = stmt.query_map(params![playlist_id], row_to_track)?;
    let mut tracks = Vec::new();
    for t in track_rows {
        tracks.push(t?);
    }

    if let Some(first_cov) = tracks.iter().find(|t| t.has_cover == 1) {
        playlist.has_cover_preview = Some(1);
        playlist.preview_track_id = Some(first_cov.id);
    }
    playlist.track_count = tracks.len() as i64;
    playlist.tracks = Some(tracks);

    Ok(Some(playlist))
}

pub fn update_playlist(
    pool: &DbPool,
    playlist_id: i64,
    name: &str,
    description: &str,
) -> Result<bool, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();
    conn.execute(
        "UPDATE playlists SET name = ?, description = ?, updated_at = ? WHERE id = ?",
        params![name.trim(), description.trim(), now, playlist_id],
    )?;
    Ok(true)
}

pub fn delete_playlist(pool: &DbPool, playlist_id: i64) -> Result<bool, rusqlite::Error> {
    let conn = get_conn(pool)?;
    conn.execute(
        "DELETE FROM playlist_tracks WHERE playlist_id = ?",
        params![playlist_id],
    )?;
    conn.execute("DELETE FROM playlists WHERE id = ?", params![playlist_id])?;
    Ok(true)
}

pub fn add_tracks_to_playlist(
    pool: &DbPool,
    playlist_id: i64,
    track_ids: &[i64],
) -> Result<usize, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();

    let mut max_pos: i64 = conn
        .query_row(
            "SELECT COALESCE(MAX(position), 0) FROM playlist_tracks WHERE playlist_id = ?",
            params![playlist_id],
            |r| r.get(0),
        )
        .unwrap_or(0);

    let mut added_count = 0;
    for &tid in track_ids {
        max_pos += 1;
        let inserted = conn
            .execute(
                "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position, added_at) VALUES (?, ?, ?, ?)",
                params![playlist_id, tid, max_pos, now],
            )
            .unwrap_or(0);

        if inserted > 0 {
            added_count += 1;
        }
    }

    conn.execute(
        "UPDATE playlists SET updated_at = ? WHERE id = ?",
        params![now, playlist_id],
    )?;

    Ok(added_count)
}

pub fn reorder_playlist_tracks(
    pool: &DbPool,
    playlist_id: i64,
    track_ids: &[i64],
) -> Result<(), rusqlite::Error> {
    let mut conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();
    let tx = conn.transaction()?;
    {
        let mut upd = tx.prepare(
            "UPDATE playlist_tracks SET position = ? WHERE playlist_id = ? AND track_id = ?",
        )?;
        for (idx, &tid) in track_ids.iter().enumerate() {
            upd.execute(params![(idx as i64) + 1, playlist_id, tid])?;
        }
        tx.execute(
            "UPDATE playlists SET updated_at = ? WHERE id = ?",
            params![now, playlist_id],
        )?;
    }
    tx.commit()?;
    Ok(())
}

pub fn remove_track_from_playlist(
    pool: &DbPool,
    playlist_id: i64,
    track_id: i64,
) -> Result<bool, rusqlite::Error> {
    let conn = get_conn(pool)?;
    let now = Utc::now().to_rfc3339();
    conn.execute(
        "DELETE FROM playlist_tracks WHERE playlist_id = ? AND track_id = ?",
        params![playlist_id, track_id],
    )?;
    conn.execute(
        "UPDATE playlists SET updated_at = ? WHERE id = ?",
        params![now, playlist_id],
    )?;
    Ok(true)
}

pub fn export_playlist_m3u(pool: &DbPool, playlist_id: i64) -> Result<String, rusqlite::Error> {
    let playlist = match get_playlist(pool, playlist_id)? {
        Some(p) => p,
        None => return Ok(String::new()),
    };

    let mut lines = vec![
        "#EXTM3U".to_string(),
        format!("#PLAYLIST:{}", playlist.name),
    ];
    if let Some(tracks) = playlist.tracks {
        for t in tracks {
            let dur = t.duration as i64;
            let artist = t.artist.unwrap_or_else(|| "Unknown".to_string());
            let title = t.title.unwrap_or_else(|| t.file_name.clone());
            lines.push(format!("#EXTINF:{},{} - {}", dur, artist, title));
            lines.push(t.file_path);
        }
    }

    Ok(lines.join("\n"))
}

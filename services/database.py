import sqlite3
import json
from pathlib import Path
from datetime import datetime
from typing import Optional, List, Dict, Any
from config import DATA_DIR
from services.taxonomy import infer_parent_from_genre, resolve_full_taxonomy, STANDARD_MOODS

DB_PATH = DATA_DIR / "music_catalog.db"

def get_connection():
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn

def init_db():
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("""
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
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
    """)
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_file_path ON tracks(file_path)")
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_decade ON tracks(decade)")
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_parent_genre ON tracks(parent_genre)")
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_status ON tracks(status)")
    
    # Auto-migration for tempo column if table already existed
    try:
        cursor.execute("ALTER TABLE tracks ADD COLUMN tempo TEXT")
    except Exception:
        pass

    # Auto-migration for is_liked column
    try:
        cursor.execute("ALTER TABLE tracks ADD COLUMN is_liked INTEGER DEFAULT 0")
    except Exception:
        pass
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_is_liked ON tracks(is_liked)")

    # Auto-migration for styles and mood columns
    try:
        cursor.execute("ALTER TABLE tracks ADD COLUMN styles TEXT DEFAULT '[]'")
    except Exception:
        pass
    try:
        cursor.execute("ALTER TABLE tracks ADD COLUMN mood TEXT DEFAULT '[]'")
    except Exception:
        pass

    # Backfill styles array from existing genre / sub_genre for legacy rows
    try:
        cursor.execute("""
            SELECT id, parent_genre, genre, sub_genre, styles, mood, decade, tags
            FROM tracks
            WHERE (styles IS NULL OR styles = '' OR styles = '[]')
              AND ((genre IS NOT NULL AND genre != '') OR (sub_genre IS NOT NULL AND sub_genre != ''))
        """)
        legacy_rows = cursor.fetchall()
        for r in legacy_rows:
            try:
                existing_tags = json.loads(r["tags"] or "[]")
            except Exception:
                existing_tags = []
            resolved = resolve_full_taxonomy({
                "parent_genre": r["parent_genre"],
                "genre": r["genre"],
                "sub_genre": r["sub_genre"],
                "styles": [],
                "mood": [],
                "decade": r["decade"],
                "tags": existing_tags,
            })
            cursor.execute(
                "UPDATE tracks SET parent_genre = COALESCE(parent_genre, ?), styles = ?, tags = ? WHERE id = ?",
                (resolved["parent_genre"], json.dumps(resolved["styles"]), json.dumps(resolved["tags"]), r["id"])
            )
    except Exception:
        pass

    cursor.execute("""
        CREATE TABLE IF NOT EXISTS playlists (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            description TEXT DEFAULT '',
            cover_url TEXT DEFAULT '',
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
    """)
    cursor.execute("""
        CREATE TABLE IF NOT EXISTS playlist_tracks (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            playlist_id INTEGER NOT NULL,
            track_id INTEGER NOT NULL,
            position INTEGER DEFAULT 0,
            added_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE,
            FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE CASCADE,
            UNIQUE(playlist_id, track_id)
        )
    """)
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_playlist_tracks ON playlist_tracks(playlist_id, position)")
        
    conn.commit()
    conn.close()

def backfill_missing_parent_genres() -> int:
    """
    Optional utility: Finds any tracks in the database that have missing or empty parent_genre
    and resolves parent_genre from existing genre/sub_genre/tags.
    Returns count of updated tracks.
    """
    from services.taxonomy import resolve_genre_hierarchy, format_track_tags
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT id, release_year, decade, parent_genre, genre, sub_genre, tags FROM tracks WHERE parent_genre IS NULL OR parent_genre = ''")
    rows = cursor.fetchall()
    updated_count = 0
    now = datetime.utcnow().isoformat()
    
    for r in rows:
        tid = r["id"]
        p, g, s = resolve_genre_hierarchy(r["parent_genre"], r["genre"], r["sub_genre"])
        if p:
            current_tags = json.loads(r["tags"] or "[]")
            clean_tags = format_track_tags(p, g, s, r["decade"], current_tags)
            cursor.execute("""
                UPDATE tracks SET
                    parent_genre = ?,
                    genre = ?,
                    sub_genre = ?,
                    tags = ?,
                    updated_at = ?
                WHERE id = ?
            """, (p, g, s, json.dumps(clean_tags), now, tid))
            updated_count += 1
            
    conn.commit()
    conn.close()
    if updated_count > 0:
        print(f"[Database] Backfilled missing parent genres for {updated_count} tracks.")
    return updated_count

def upsert_scanned_track(track_dict: dict):
    """
    Inserts a newly scanned track or updates existing basic file/tag metadata
    while preserving AI analyzed suggestions if already present.
    Does NOT fabricate parent_genre so Gemini AI remains the decider.
    """
    from services.taxonomy import format_track_tags
    conn = get_connection()
    cursor = conn.cursor()
    
    # Check if exists
    cursor.execute("SELECT id, status, release_year, decade, parent_genre, genre, sub_genre, tags, tempo FROM tracks WHERE file_path = ?", (track_dict["file_path"],))
    row = cursor.fetchone()
    
    now = datetime.utcnow().isoformat()
    if row:
        track_id = row["id"]
        status = row["status"]
        # If it's already analyzed or saved, keep the current AI tags unless empty
        year = row["release_year"] if row["release_year"] else track_dict.get("release_year")
        decade = row["decade"] if row["decade"] else track_dict.get("decade")
        parent_genre = row["parent_genre"] if row["parent_genre"] else track_dict.get("parent_genre")
        genre = row["genre"] if row["genre"] else track_dict.get("genre")
        sub_genre = row["sub_genre"] if row["sub_genre"] else track_dict.get("sub_genre")
        
        current_tags = json.loads(row["tags"]) if row["tags"] and row["tags"] != '[]' else track_dict.get("tags", [])
        tags = json.dumps(format_track_tags(parent_genre, genre, sub_genre, decade, current_tags))
        tempo = row["tempo"] if row["tempo"] else track_dict.get("tempo")
        
        cursor.execute("""
            UPDATE tracks SET
                file_name = ?,
                file_size = ?,
                duration = ?,
                title = COALESCE(?, title),
                artist = COALESCE(?, artist),
                album = COALESCE(?, album),
                has_cover = ?,
                release_year = ?,
                decade = ?,
                parent_genre = ?,
                genre = ?,
                sub_genre = ?,
                tags = ?,
                tempo = ?,
                updated_at = ?
            WHERE id = ?
        """, (
            track_dict["file_name"],
            track_dict.get("file_size", 0),
            track_dict.get("duration", 0),
            track_dict.get("title"),
            track_dict.get("artist"),
            track_dict.get("album"),
            track_dict.get("has_cover", 0),
            year,
            decade,
            parent_genre,
            genre,
            sub_genre,
            tags,
            tempo,
            now,
            track_id
        ))
    else:
        parent_genre = track_dict.get("parent_genre")
        genre = track_dict.get("genre")
        sub_genre = track_dict.get("sub_genre")
        decade = track_dict.get("decade")
        tags_list = format_track_tags(parent_genre, genre, sub_genre, decade, track_dict.get("tags", []))
        
        cursor.execute("""
            INSERT INTO tracks (
                file_path, file_name, file_size, duration,
                title, artist, album, release_year, decade,
                parent_genre, genre, sub_genre, tags, tempo,
                status, has_cover, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, (
            track_dict["file_path"],
            track_dict["file_name"],
            track_dict.get("file_size", 0),
            track_dict.get("duration", 0),
            track_dict.get("title"),
            track_dict.get("artist"),
            track_dict.get("album"),
            track_dict.get("release_year"),
            decade,
            parent_genre,
            genre,
            sub_genre,
            json.dumps(tags_list),
            track_dict.get("tempo"),
            track_dict.get("status", "unprocessed"),
            track_dict.get("has_cover", 0),
            now
        ))
        track_id = cursor.lastrowid
        
    conn.commit()
    conn.close()
    return track_id

def _format_track_row(row) -> Optional[dict]:
    if not row:
        return None
    item = dict(row)
    try:
        item["tags"] = json.loads(item.get("tags") or "[]") if isinstance(item.get("tags"), str) else (item.get("tags") or [])
    except Exception:
        item["tags"] = []
    try:
        item["styles"] = json.loads(item.get("styles") or "[]") if isinstance(item.get("styles"), str) else (item.get("styles") or [])
    except Exception:
        item["styles"] = []
    if not item["styles"]:
        fallback = []
        if item.get("genre") and str(item["genre"]).strip():
            fallback.append(str(item["genre"]).strip())
        if item.get("sub_genre") and str(item["sub_genre"]).strip():
            for part in str(item["sub_genre"]).split(","):
                clean = part.strip()
                if clean and clean.lower() not in [s.lower() for s in fallback]:
                    fallback.append(clean)
        item["styles"] = fallback
    try:
        item["mood"] = json.loads(item.get("mood") or "[]") if isinstance(item.get("mood"), str) else (item.get("mood") or [])
    except Exception:
        item["mood"] = []
    return item


def get_track(track_id: int):
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT * FROM tracks WHERE id = ?", (track_id,))
    row = cursor.fetchone()
    conn.close()
    return _format_track_row(row)


def update_track_ai_tags(track_id: int, tags_data: dict, status: str = "analyzed"):
    conn = get_connection()
    cursor = conn.cursor()
    now = datetime.utcnow().isoformat()

    resolved = resolve_full_taxonomy({
        "parent_genre": tags_data.get("parent_genre"),
        "genre": tags_data.get("genre"),
        "sub_genre": tags_data.get("sub_genre"),
        "styles": tags_data.get("styles"),
        "mood": tags_data.get("mood"),
        "decade": tags_data.get("decade"),
        "tags": tags_data.get("tags", []),
    })

    tags_json = json.dumps(resolved.get("tags", []))
    styles_json = json.dumps(resolved.get("styles", []))
    mood_json = json.dumps(resolved.get("mood", []))

    cursor.execute("""
        UPDATE tracks SET
            title = COALESCE(?, title),
            artist = COALESCE(?, artist),
            release_year = ?,
            decade = ?,
            parent_genre = ?,
            genre = ?,
            sub_genre = ?,
            styles = ?,
            mood = ?,
            tags = ?,
            tempo = COALESCE(?, tempo),
            status = ?,
            ai_notes = ?,
            updated_at = ?
        WHERE id = ?
    """, (
        tags_data.get("title"),
        tags_data.get("artist"),
        tags_data.get("release_year"),
        tags_data.get("decade"),
        resolved.get("parent_genre"),
        resolved.get("genre"),
        resolved.get("sub_genre"),
        styles_json,
        mood_json,
        tags_json,
        tags_data.get("tempo"),
        status,
        tags_data.get("ai_notes", ""),
        now,
        track_id
    ))
    conn.commit()
    conn.close()

def mark_track_saved(track_id: int):
    conn = get_connection()
    cursor = conn.cursor()
    now = datetime.utcnow().isoformat()
    cursor.execute("UPDATE tracks SET status = 'saved', updated_at = ? WHERE id = ?", (now, track_id))
    conn.commit()
    conn.close()

def toggle_track_like(track_id: int, is_liked: Optional[int] = None) -> int:
    """Toggles or sets the is_liked status of a track. Returns new is_liked value (0 or 1)."""
    conn = get_connection()
    cursor = conn.cursor()
    if is_liked is None:
        cursor.execute("SELECT is_liked FROM tracks WHERE id = ?", (track_id,))
        row = cursor.fetchone()
        current = row[0] if row and row[0] is not None else 0
        new_val = 0 if current == 1 else 1
    else:
        new_val = 1 if is_liked else 0
    now = datetime.utcnow().isoformat()
    cursor.execute("UPDATE tracks SET is_liked = ?, updated_at = ? WHERE id = ?", (new_val, now, track_id))
    conn.commit()
    conn.close()
    return new_val

def query_tracks(search: str = None, decade: str = None, parent_genre: str = None, genre: str = None, sub_genre: str = None, style: str = None, mood: str = None, tempo: str = None, is_liked: str = None, status: str = None, sort_by: str = "id", sort_order: str = "ASC"):
    conn = get_connection()
    cursor = conn.cursor()
    
    conditions = []
    params = []
    
    if search and search.strip():
        term = f"%{search.strip()}%"
        conditions.append("(title LIKE ? OR artist LIKE ? OR album LIKE ? OR file_name LIKE ? OR tags LIKE ? OR parent_genre LIKE ? OR genre LIKE ? OR sub_genre LIKE ? OR styles LIKE ? OR mood LIKE ?)")
        params.extend([term] * 10)
        
    if decade and decade != "All":
        conditions.append("decade = ?")
        params.append(decade)
        
    if parent_genre and parent_genre != "All":
        if parent_genre == "__missing__":
            conditions.append("(parent_genre IS NULL OR parent_genre = '')")
        else:
            conditions.append("parent_genre = ?")
            params.append(parent_genre)
        
    if genre and genre != "All":
        conditions.append("(genre = ? OR styles LIKE ?)")
        params.extend([genre, f'%"{genre}"%'])
        
    target_style = style if (style and style != "All") else (sub_genre if (sub_genre and sub_genre != "All") else None)
    if target_style:
        conditions.append("(sub_genre = ? OR genre = ? OR styles LIKE ?)")
        params.extend([target_style, target_style, f'%"{target_style}"%'])

    if mood and mood != "All":
        conditions.append("(mood LIKE ? OR tags LIKE ?)")
        params.extend([f'%"{mood}"%', f'%{mood.lower()}%'])

    if tempo and tempo != "All":
        if tempo == "Slow":
            conditions.append("(tempo LIKE '%Slow%' OR tempo LIKE '%slow%')")
        elif tempo == "Mid-tempo":
            conditions.append("(tempo LIKE '%Mid-tempo%' OR tempo LIKE '%Mid tempo%' OR tempo LIKE '%Mid%')")
        elif tempo == "Fast":
            conditions.append("((tempo LIKE '%Fast%' OR tempo LIKE '%fast%') AND tempo NOT LIKE '%Very Fast%' AND tempo NOT LIKE '%very fast%')")
        elif tempo == "Very Fast":
            conditions.append("(tempo LIKE '%Very Fast%' OR tempo LIKE '%very fast%')")
        else:
            conditions.append("tempo LIKE ?")
            params.append(f"%{tempo}%")

    if is_liked is not None and is_liked != "" and is_liked != "All":
        if is_liked in ("1", "true", "True", True, 1):
            conditions.append("is_liked = 1")
        elif is_liked in ("0", "false", "False", False, 0):
            conditions.append("(is_liked IS NULL OR is_liked = 0)")
        
    if status and status != "All":
        conditions.append("status = ?")
        params.append(status)
        
    where_clause = f"WHERE {' AND '.join(conditions)}" if conditions else ""
    
    allowed_sort = ["id", "title", "artist", "release_year", "decade", "parent_genre", "genre", "sub_genre", "tempo", "is_liked", "status"]
    if sort_by not in allowed_sort:
        sort_by = "id"
    sort_dir = "DESC" if sort_order.upper() == "DESC" else "ASC"
    
    text_sort_fields = ["title", "artist", "parent_genre", "genre", "sub_genre", "tempo", "status", "decade"]
    if sort_by in text_sort_fields:
        nulls_clause = f"CASE WHEN ({sort_by} IS NULL OR {sort_by} = '') THEN 1 ELSE 0 END"
        order_clause = f"{nulls_clause} ASC, {sort_by} COLLATE NOCASE {sort_dir}, id ASC"
    else:
        order_clause = f"{sort_by} {sort_dir}, id ASC"
    
    query = f"SELECT * FROM tracks {where_clause} ORDER BY {order_clause}"
    cursor.execute(query, params)
    rows = cursor.fetchall()
    conn.close()
    
    return [_format_track_row(r) for r in rows]

def get_taxonomies():
    """
    Returns distinct values and global catalog counts for filters: decades, parent_genres, genres, sub_genres, styles, moods, tempos.
    """
    conn = get_connection()
    cursor = conn.cursor()
    
    cursor.execute("SELECT decade, COUNT(*) FROM tracks WHERE decade IS NOT NULL AND decade != '' GROUP BY decade ORDER BY decade DESC")
    decade_rows = cursor.fetchall()
    decades = [r[0] for r in decade_rows]
    decade_counts = {r[0]: r[1] for r in decade_rows}
    
    cursor.execute("SELECT parent_genre, COUNT(*) FROM tracks WHERE parent_genre IS NOT NULL AND parent_genre != '' GROUP BY parent_genre ORDER BY parent_genre ASC")
    parent_rows = cursor.fetchall()
    parent_genres = [r[0] for r in parent_rows]
    parent_genre_counts = {r[0]: r[1] for r in parent_rows}
    
    cursor.execute("SELECT COUNT(*) FROM tracks WHERE parent_genre IS NULL OR parent_genre = ''")
    missing_parent_count = cursor.fetchone()[0]

    cursor.execute("SELECT COUNT(*) FROM tracks")
    total_tracks = cursor.fetchone()[0]
    
    cursor.execute("SELECT DISTINCT genre FROM tracks WHERE genre IS NOT NULL AND genre != '' ORDER BY genre ASC")
    genres = [r[0] for r in cursor.fetchall()]

    # Tempo / Pace counts
    cursor.execute("SELECT tempo FROM tracks WHERE tempo IS NOT NULL AND tempo != ''")
    tempo_rows = cursor.fetchall()
    tempo_counts = {"Slow": 0, "Mid-tempo": 0, "Fast": 0, "Very Fast": 0}
    for (t_val,) in tempo_rows:
        t_lower = t_val.lower()
        if "very fast" in t_lower:
            tempo_counts["Very Fast"] += 1
        elif "mid" in t_lower:
            tempo_counts["Mid-tempo"] += 1
        elif "slow" in t_lower:
            tempo_counts["Slow"] += 1
        elif "fast" in t_lower:
            tempo_counts["Fast"] += 1

    cursor.execute("""
        SELECT parent_genre, genre, sub_genre, styles, mood 
        FROM tracks 
        WHERE (parent_genre IS NOT NULL AND parent_genre != '') 
           OR (genre IS NOT NULL AND genre != '') 
           OR (sub_genre IS NOT NULL AND sub_genre != '')
           OR (styles IS NOT NULL AND styles != '' AND styles != '[]')
           OR (mood IS NOT NULL AND mood != '' AND mood != '[]')
    """)
    tax_rows = cursor.fetchall()

    parent_to_genres = {}
    parent_to_subgenres = {}
    genre_to_subgenres = {}
    style_counts = {}
    mood_counts = {}
    sub_genre_set = set()

    for r in tax_rows:
        p = r[0]
        g = r[1]
        sg = r[2]
        try:
            row_styles = json.loads(r[3] or "[]")
        except Exception:
            row_styles = []
        if not row_styles:
            if g:
                row_styles.append(g)
            if sg:
                for part in sg.split(","):
                    clean = part.strip()
                    if clean and clean not in row_styles:
                        row_styles.append(clean)

        try:
            row_moods = json.loads(r[4] or "[]")
        except Exception:
            row_moods = []
        for m in row_moods:
            if m:
                mood_counts[m] = mood_counts.get(m, 0) + 1

        for st in row_styles:
            if st:
                style_counts[st] = style_counts.get(st, 0) + 1
                sub_genre_set.add(st)

        if not p and (g or row_styles):
            inferred = infer_parent_from_genre(g or row_styles[0])
            if inferred:
                p = inferred

        if p:
            if g:
                parent_to_genres.setdefault(p, set()).add(g)
            for st in row_styles:
                parent_to_genres.setdefault(p, set()).add(st)
                parent_to_subgenres.setdefault(p, set()).add(st)
        if g and len(row_styles) > 1:
            for st in row_styles[1:]:
                genre_to_subgenres.setdefault(g, set()).add(st)

    sub_genres = sorted(list(sub_genre_set), key=lambda x: x.lower())
    styles = sorted(list(style_counts.keys()), key=lambda x: (-style_counts[x], x.lower()))
    moods = sorted(list(mood_counts.keys()), key=lambda x: (-mood_counts[x], x.lower()))

    parent_to_genres_clean = {k: sorted(list(v), key=lambda x: x.lower()) for k, v in parent_to_genres.items()}
    parent_to_subgenres_clean = {k: sorted(list(v), key=lambda x: x.lower()) for k, v in parent_to_subgenres.items()}
    genre_to_subgenres_clean = {k: sorted(list(v), key=lambda x: x.lower()) for k, v in genre_to_subgenres.items()}
    
    cursor.execute("SELECT COUNT(*) FROM tracks WHERE is_liked = 1")
    liked_count = cursor.fetchone()[0]

    conn.close()
    return {
        "decades": decades,
        "decade_counts": decade_counts,
        "parent_genres": parent_genres,
        "parent_genre_counts": parent_genre_counts,
        "missing_parent_count": missing_parent_count,
        "total_tracks": total_tracks,
        "genres": genres,
        "sub_genres": sub_genres,
        "styles": styles,
        "style_counts": style_counts,
        "moods": moods,
        "mood_counts": mood_counts,
        "standard_moods": STANDARD_MOODS,
        "tempos": ["Slow", "Mid-tempo", "Fast", "Very Fast"],
        "tempo_counts": tempo_counts,
        "liked_count": liked_count,
        "parent_to_genres": parent_to_genres_clean,
        "parent_to_subgenres": parent_to_subgenres_clean,
        "genre_to_subgenres": genre_to_subgenres_clean
    }

def get_stats():
    conn = get_connection()
    cursor = conn.cursor()
    
    cursor.execute("SELECT COUNT(*) FROM tracks")
    total = cursor.fetchone()[0]
    
    cursor.execute("SELECT COUNT(*) FROM tracks WHERE status = 'unprocessed'")
    unprocessed = cursor.fetchone()[0]
    
    cursor.execute("SELECT COUNT(*) FROM tracks WHERE status = 'analyzed'")
    analyzed = cursor.fetchone()[0]
    
    cursor.execute("SELECT COUNT(*) FROM tracks WHERE status = 'saved'")
    saved = cursor.fetchone()[0]
    
    conn.close()
    return {
        "total": total,
        "unprocessed": unprocessed,
        "analyzed": analyzed,
        "saved": saved
    }

def clear_all_tracks():
    """
    Clears all tracks from the catalog database.
    Does NOT touch audio files on disk.
    """
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("DELETE FROM tracks")
    try:
        cursor.execute("DELETE FROM sqlite_sequence WHERE name = 'tracks'")
    except Exception:
        pass
    conn.commit()
    conn.close()

# --- Playlists & Queue Operations ---

def create_playlist(name: str, description: str = ""):
    conn = get_connection()
    cursor = conn.cursor()
    now = datetime.utcnow().isoformat()
    cursor.execute("INSERT INTO playlists (name, description, created_at, updated_at) VALUES (?, ?, ?, ?)",
                   (name.strip(), description.strip(), now, now))
    pid = cursor.lastrowid
    conn.commit()
    conn.close()
    return pid

def get_playlists():
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("""
        SELECT p.*, COUNT(pt.track_id) as track_count,
               (SELECT t.has_cover FROM playlist_tracks pt2 
                JOIN tracks t ON pt2.track_id = t.id 
                WHERE pt2.playlist_id = p.id AND t.has_cover = 1 
                LIMIT 1) as has_cover_preview,
               (SELECT pt2.track_id FROM playlist_tracks pt2 
                JOIN tracks t ON pt2.track_id = t.id 
                WHERE pt2.playlist_id = p.id AND t.has_cover = 1 
                LIMIT 1) as preview_track_id
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON p.id = pt.playlist_id
        GROUP BY p.id
        ORDER BY p.updated_at DESC
    """)
    rows = cursor.fetchall()
    conn.close()
    return [dict(r) for r in rows]

def get_playlist(playlist_id: int):
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT * FROM playlists WHERE id = ?", (playlist_id,))
    p_row = cursor.fetchone()
    if not p_row:
        conn.close()
        return None
    playlist = dict(p_row)

    cursor.execute("""
        SELECT t.*, pt.position, pt.added_at as playlist_added_at
        FROM playlist_tracks pt
        JOIN tracks t ON pt.track_id = t.id
        WHERE pt.playlist_id = ?
        ORDER BY pt.position ASC, pt.added_at ASC
    """, (playlist_id,))
    track_rows = cursor.fetchall()
    conn.close()

    tracks = [_format_track_row(r) for r in track_rows]
    playlist["tracks"] = tracks
    playlist["track_count"] = len(tracks)
    return playlist

def update_playlist(playlist_id: int, name: str, description: str = ""):
    conn = get_connection()
    cursor = conn.cursor()
    now = datetime.utcnow().isoformat()
    cursor.execute("UPDATE playlists SET name = ?, description = ?, updated_at = ? WHERE id = ?",
                   (name.strip(), description.strip(), now, playlist_id))
    conn.commit()
    conn.close()
    return True

def delete_playlist(playlist_id: int):
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("DELETE FROM playlist_tracks WHERE playlist_id = ?", (playlist_id,))
    cursor.execute("DELETE FROM playlists WHERE id = ?", (playlist_id,))
    conn.commit()
    conn.close()
    return True

def add_tracks_to_playlist(playlist_id: int, track_ids: list):
    conn = get_connection()
    cursor = conn.cursor()
    now = datetime.utcnow().isoformat()
    
    # Get current max position
    cursor.execute("SELECT COALESCE(MAX(position), 0) FROM playlist_tracks WHERE playlist_id = ?", (playlist_id,))
    max_pos = cursor.fetchone()[0]
    
    added_count = 0
    for tid in track_ids:
        try:
            max_pos += 1
            cursor.execute("""
                INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position, added_at)
                VALUES (?, ?, ?, ?)
            """, (playlist_id, tid, max_pos, now))
            if cursor.rowcount > 0:
                added_count += 1
        except Exception:
            pass
            
    cursor.execute("UPDATE playlists SET updated_at = ? WHERE id = ?", (now, playlist_id))
    conn.commit()
    conn.close()
    return added_count

def remove_track_from_playlist(playlist_id: int, track_id: int):
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("DELETE FROM playlist_tracks WHERE playlist_id = ? AND track_id = ?", (playlist_id, track_id))
    now = datetime.utcnow().isoformat()
    cursor.execute("UPDATE playlists SET updated_at = ? WHERE id = ?", (now, playlist_id))
    conn.commit()
    conn.close()
    return True

def export_playlist_m3u(playlist_id: int) -> str:
    playlist = get_playlist(playlist_id)
    if not playlist:
        return ""
    lines = ["#EXTM3U", f"#PLAYLIST:{playlist['name']}"]
    for t in playlist.get("tracks", []):
        dur = int(t.get("duration") or 0)
        artist = t.get("artist") or "Unknown"
        title = t.get("title") or t.get("file_name")
        fp = t.get("file_path") or ""
        lines.append(f"#EXTINF:{dur},{artist} - {title}")
        lines.append(fp)
    return "\n".join(lines)


def export_all_metadata(base_folder: Optional[str] = None) -> dict:
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("""
        SELECT id, file_path, file_name, file_size, duration, title, artist, album,
               release_year, decade, parent_genre, genre, sub_genre, styles, mood, tags,
               tempo, has_cover, is_liked, status, updated_at
        FROM tracks ORDER BY id ASC
    """)
    rows = cursor.fetchall()
    conn.close()

    exported_tracks = []
    for r in rows:
        formatted = _format_track_row(r)
        rel_path = formatted["file_name"]
        if formatted.get("file_path") and base_folder:
            try:
                rel = Path(formatted["file_path"]).relative_to(Path(base_folder)).as_posix()
                if not rel.startswith(".."):
                    rel_path = rel
            except Exception:
                pass
        exported_tracks.append({
            "relative_path": rel_path,
            "file_name": formatted["file_name"],
            "file_size": formatted.get("file_size") or 0,
            "title": formatted.get("title") or Path(formatted["file_name"]).stem,
            "artist": formatted.get("artist") or "Unknown Artist",
            "album": formatted.get("album") or "",
            "release_year": formatted.get("release_year"),
            "decade": formatted.get("decade"),
            "parent_genre": formatted.get("parent_genre"),
            "genre": formatted.get("genre"),
            "sub_genre": formatted.get("sub_genre"),
            "styles": formatted.get("styles") or [],
            "mood": formatted.get("mood") or [],
            "tags": formatted.get("tags") or [],
            "tempo": formatted.get("tempo"),
            "duration_ms": int(round((formatted.get("duration") or 0) * 1000)),
            "has_cover": bool(formatted.get("has_cover")),
            "ai_tagged": formatted.get("status") in ("analyzed", "saved"),
            "is_liked": bool(formatted.get("is_liked")),
        })

    return {
        "version": "2.0",
        "generated_at": datetime.utcnow().isoformat(),
        "library_root_name": Path(base_folder).name if base_folder else "Library",
        "total_tracks": len(exported_tracks),
        "tagged_tracks": sum(1 for t in exported_tracks if t["parent_genre"] and (t["genre"] or t["styles"])),
        "unprocessed_count": sum(1 for t in exported_tracks if not t["parent_genre"] or (not t["genre"] and not t["styles"])),
        "tracks": exported_tracks,
    }


def _build_mix_preview_tracks(tracks: list) -> list:
    with_cover = [t for t in tracks if t.get("has_cover")]
    without_cover = [t for t in tracks if not t.get("has_cover")]
    combined = (with_cover + without_cover)[:4]
    return [{
        "id": t["id"],
        "title": t.get("title") or t.get("file_name"),
        "artist": t.get("artist") or "Unknown Artist",
        "has_cover": t.get("has_cover"),
    } for t in combined]


def get_smart_mixes() -> dict:
    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT * FROM tracks ORDER BY is_liked DESC, updated_at DESC, id ASC")
    rows = cursor.fetchall()
    conn.close()
    all_tracks = [_format_track_row(r) for r in rows]

    style_map: Dict[str, list] = {}
    parent_map: Dict[str, list] = {}
    decade_map: Dict[str, list] = {}

    for t in all_tracks:
        if t.get("parent_genre"):
            parent_map.setdefault(t["parent_genre"], []).append(t)
        t_styles = t.get("styles") or ([t["genre"]] if t.get("genre") else [])
        for st in t_styles:
            if st:
                style_map.setdefault(st, []).append(t)
        if t.get("decade"):
            decade_map.setdefault(t["decade"], []).append(t)

    style_gradients = [
        ["#6366f1", "#a855f7"],
        ["#ec4899", "#f43f5e"],
        ["#06b6d4", "#3b82f6"],
        ["#10b981", "#059669"],
        ["#f59e0b", "#ef4444"],
        ["#8b5cf6", "#ec4899"],
        ["#14b8a6", "#6366f1"],
        ["#3b82f6", "#1d4ed8"],
    ]
    grad_idx = 0
    style_mixes = []

    sorted_styles = sorted(style_map.items(), key=lambda kv: -len(kv[1]))
    for style_name, tracks in sorted_styles[:14]:
        sample_parent = next((t["parent_genre"] for t in tracks if t.get("parent_genre")), "Mix")
        sample_artists = ", ".join(list(dict.fromkeys([t["artist"] for t in tracks if t.get("artist")]))[:3])
        style_mixes.append({
            "id": f"style:{style_name}",
            "name": f"{style_name} Mix",
            "subtitle": f"{sample_parent} • {len(tracks)} lagu",
            "description": f"Menampilkan {sample_artists} dan lainnya" if sample_artists else f"Koleksi {style_name} pilihan dari katalog lokalmu",
            "category": "style",
            "filter_type": "style",
            "filter_value": style_name,
            "badge": sample_parent,
            "gradient": style_gradients[grad_idx % len(style_gradients)],
            "track_count": len(tracks),
            "preview_tracks": _build_mix_preview_tracks(tracks),
            "tracks": tracks,
        })
        grad_idx += 1

    existing_vals = {m["filter_value"].lower() for m in style_mixes}
    for parent_name, tracks in sorted(parent_map.items(), key=lambda kv: -len(kv[1])):
        if parent_name.lower() in existing_vals:
            continue
        sample_artists = ", ".join(list(dict.fromkeys([t["artist"] for t in tracks if t.get("artist")]))[:3])
        style_mixes.append({
            "id": f"parent:{parent_name}",
            "name": f"{parent_name} Essentials",
            "subtitle": f"Genre Induk • {len(tracks)} lagu",
            "description": f"Menampilkan {sample_artists} dan lainnya" if sample_artists else f"Semua lagu {parent_name} terbaik di perpustakaanmu",
            "category": "style",
            "filter_type": "parent_genre",
            "filter_value": parent_name,
            "badge": "Macro Genre",
            "gradient": style_gradients[grad_idx % len(style_gradients)],
            "track_count": len(tracks),
            "preview_tracks": _build_mix_preview_tracks(tracks),
            "tracks": tracks,
        })
        grad_idx += 1

    mood_defs = [
        ("mood:Chill & Relax", "Chill & Relax Mix", "Chill Vibe", ["#0ea5e9", "#6366f1"],
         "Lagu santai, akustik, dreamy, dan menenangkan untuk bersantai",
         lambda t: any(m.lower() in ("chill", "dreamy", "romantic") for m in (t.get("mood") or []))
                   or any(tg.lower() in ("chill", "relax", "acoustic", "lo-fi", "ambient", "warm", "sunset") for tg in (t.get("tags") or []))
                   or "slow" in (t.get("tempo") or "").lower()),
        ("mood:High Energy Booster", "High Energy & Workout", "Energy", ["#f97316", "#ef4444"],
         "Beat cepat, bass kuat, dan lagu penuh energi untuk olahraga atau semangat",
         lambda t: any(m.lower() in ("energetic", "aggressive", "party/groovy") for m in (t.get("mood") or []))
                   or any(tg.lower() in ("energetic", "workout", "gym", "festival", "club", "high-energy", "heavy-bass", "dance") for tg in (t.get("tags") or []))
                   or "fast" in (t.get("tempo") or "").lower()),
        ("mood:Late Night Drive", "Late Night & Melancholic", "Late Night", ["#312e81", "#7e22ce"],
         "Nuansa malam, emosional, gelap, dan reflektif untuk perjalanan malam",
         lambda t: any(m.lower() in ("melancholic", "dark", "dreamy") for m in (t.get("mood") or []))
                   or any(tg.lower() in ("late-night-drive", "melancholic", "dark", "night", "sad", "emotional") for tg in (t.get("tags") or []))),
        ("mood:Focus & Flow", "Focus & Atmospheric", "Deep Focus", ["#059669", "#0284c7"],
         "Atmosferik, mengalir, dan cocok untuk kerja, coding, atau belajar",
         lambda t: any(m.lower() in ("focus/atmospheric", "chill", "dreamy") for m in (t.get("mood") or []))
                   or any(tg.lower() in ("focus", "focus/atmospheric", "study", "coding", "atmospheric", "instrumental") for tg in (t.get("tags") or []))
                   or "mid" in (t.get("tempo") or "").lower()),
        ("mood:Uplifting & Feel Good", "Uplifting & Feel Good", "Feel Good", ["#ec4899", "#f59e0b"],
         "Melodi ceria, euforia, dan groovy yang menaikkan mood seharian",
         lambda t: any(m.lower() in ("uplifting", "party/groovy", "romantic") for m in (t.get("mood") or []))
                   or any(tg.lower() in ("uplifting", "party/groovy", "party", "groovy", "summer", "feel-good", "euphoric") for tg in (t.get("tags") or []))),
    ]

    mood_mixes = []
    for mid, mname, badge, grad, desc, matcher in mood_defs:
        matched = [t for t in all_tracks if matcher(t)]
        if matched:
            mood_mixes.append({
                "id": mid,
                "name": mname,
                "subtitle": f"{badge} • {len(matched)} lagu",
                "description": desc,
                "category": "mood",
                "filter_type": "mood_preset",
                "filter_value": mname,
                "badge": badge,
                "gradient": grad,
                "track_count": len(matched),
                "preview_tracks": _build_mix_preview_tracks(matched),
                "tracks": matched,
            })

    for std_mood in STANDARD_MOODS:
        matched = [t for t in all_tracks if any(m.lower() == std_mood.lower() for m in (t.get("mood") or []))]
        if matched:
            mood_mixes.append({
                "id": f"mood_tag:{std_mood}",
                "name": f"{std_mood} Vibes",
                "subtitle": f"Mood • {len(matched)} lagu",
                "description": f"Lagu-lagu dengan nuansa {std_mood} di katalogmu",
                "category": "mood",
                "filter_type": "mood",
                "filter_value": std_mood,
                "badge": std_mood,
                "gradient": style_gradients[grad_idx % len(style_gradients)],
                "track_count": len(matched),
                "preview_tracks": _build_mix_preview_tracks(matched),
                "tracks": matched,
            })
            grad_idx += 1

    decade_gradients = {
        "2020s": ["#ec4899", "#8b5cf6"],
        "2010s": ["#3b82f6", "#06b6d4"],
        "2000s": ["#f59e0b", "#ec4899"],
        "1990s": ["#10b981", "#3b82f6"],
        "1980s": ["#f43f5e", "#a855f7"],
        "1970s": ["#d97706", "#b45309"],
    }
    decade_mixes = []
    for dec, tracks in sorted(decade_map.items(), key=lambda kv: kv[0], reverse=True):
        if not tracks:
            continue
        sample_artists = ", ".join(list(dict.fromkeys([t["artist"] for t in tracks if t.get("artist")]))[:3])
        decade_mixes.append({
            "id": f"decade:{dec}",
            "name": f"{dec} Time Machine",
            "subtitle": f"Era {dec} • {len(tracks)} lagu",
            "description": f"Hits {dec} dari {sample_artists} dan lainnya" if sample_artists else f"Koleksi musik terbaik dari era {dec}",
            "category": "decade",
            "filter_type": "decade",
            "filter_value": dec,
            "badge": dec,
            "gradient": decade_gradients.get(dec, ["#6366f1", "#14b8a6"]),
            "track_count": len(tracks),
            "preview_tracks": _build_mix_preview_tracks(tracks),
            "tracks": tracks,
        })

    return {
        "style_mixes": style_mixes,
        "mood_mixes": mood_mixes,
        "decade_mixes": decade_mixes,
        "all_mixes": style_mixes + mood_mixes + decade_mixes,
    }


def get_song_radio(seed_track_id: int, limit: int = 30) -> Optional[dict]:
    seed = get_track(seed_track_id)
    if not seed:
        return None

    conn = get_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT * FROM tracks WHERE id != ?", (seed_track_id,))
    rows = cursor.fetchall()
    conn.close()
    candidates = [_format_track_row(r) for r in rows]

    seed_styles = {s.lower() for s in (seed.get("styles") or [])}
    if seed.get("genre"):
        seed_styles.add(seed["genre"].lower())
    seed_moods = {m.lower() for m in (seed.get("mood") or [])}
    seed_tags = {t.lower() for t in (seed.get("tags") or [])}
    seed_parent = (seed.get("parent_genre") or "").lower()
    seed_decade = (seed.get("decade") or "").lower()
    seed_tempo = (seed.get("tempo") or "").lower()
    seed_artist = (seed.get("artist") or "").lower()

    scored = []
    for cand in candidates:
        score = 0.0
        cand_styles = [s.lower() for s in (cand.get("styles") or [])]
        if cand.get("genre") and cand["genre"].lower() not in cand_styles:
            cand_styles.append(cand["genre"].lower())
        for st in cand_styles:
            if st in seed_styles:
                score += 3.0
        for m in (cand.get("mood") or []):
            if m.lower() in seed_moods:
                score += 2.0
        if seed_parent and (cand.get("parent_genre") or "").lower() == seed_parent:
            score += 1.5
        for tg in (cand.get("tags") or []):
            if tg.lower() in seed_tags:
                score += 0.5
        if seed_decade and (cand.get("decade") or "").lower() == seed_decade:
            score += 1.0
        if seed_tempo and cand.get("tempo"):
            c_tempo = cand["tempo"].lower()
            if c_tempo == seed_tempo or ("fast" in seed_tempo and "fast" in c_tempo) or ("slow" in seed_tempo and "slow" in c_tempo) or ("mid" in seed_tempo and "mid" in c_tempo):
                score += 1.0
        if seed_artist and seed_artist != "unknown artist" and (cand.get("artist") or "").lower() == seed_artist:
            score += 1.2
        if cand.get("is_liked"):
            score += 0.25
        scored.append((round(score, 2), cand))

    scored.sort(key=lambda x: (x[0], x[1].get("is_liked") or 0), reverse=True)
    positive = [x for x in scored if x[0] > 0]
    pool = positive if len(positive) >= 5 else scored
    chosen = []
    for sc, trk in pool[:limit]:
        t_copy = dict(trk)
        t_copy["radio_score"] = sc
        chosen.append(t_copy)

    full_queue = [seed] + chosen
    return {
        "seed": seed,
        "seed_track": seed,
        "name": f"{seed.get('title') or seed.get('file_name')} Radio",
        "subtitle": f"Radio berdasarkan {seed.get('artist') or 'lagu pilihanmu'} • {len(full_queue)} lagu",
        "tracks": full_queue,
        "total": len(full_queue),
    }




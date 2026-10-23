const sqlite3 = require('sqlite3').verbose();
const path = require('path');
const { DATA_DIR } = require('./config');
const { inferParentFromGenre, formatTrackTags, resolveGenreHierarchy, resolveFullTaxonomy, STANDARD_MOODS } = require('./taxonomy');

const DB_PATH = path.join(DATA_DIR, 'music_catalog.db');

let dbInstance = null;

function getDb() {
  if (!dbInstance) {
    dbInstance = new sqlite3.Database(DB_PATH);
    dbInstance.configure('busyTimeout', 10000);
  }
  return dbInstance;
}

// Promise-based query helpers
function run(sql, params = []) {
  const db = getDb();
  return new Promise((resolve, reject) => {
    db.run(sql, params, function (err) {
      if (err) reject(err);
      else resolve({ lastID: this.lastID, changes: this.changes });
    });
  });
}

function get(sql, params = []) {
  const db = getDb();
  return new Promise((resolve, reject) => {
    db.get(sql, params, (err, row) => {
      if (err) reject(err);
      else resolve(row || null);
    });
  });
}

function all(sql, params = []) {
  const db = getDb();
  return new Promise((resolve, reject) => {
    db.all(sql, params, (err, rows) => {
      if (err) reject(err);
      else resolve(rows || []);
    });
  });
}

function exec(sql) {
  const db = getDb();
  return new Promise((resolve, reject) => {
    db.exec(sql, (err) => {
      if (err) reject(err);
      else resolve();
    });
  });
}

async function initDb() {
  await exec(`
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
    );
    CREATE INDEX IF NOT EXISTS idx_file_path ON tracks(file_path);
    CREATE INDEX IF NOT EXISTS idx_decade ON tracks(decade);
    CREATE INDEX IF NOT EXISTS idx_parent_genre ON tracks(parent_genre);
    CREATE INDEX IF NOT EXISTS idx_status ON tracks(status);
  `);

  try {
    await exec("ALTER TABLE tracks ADD COLUMN tempo TEXT;");
  } catch (_) {}

  try {
    await exec("ALTER TABLE tracks ADD COLUMN is_liked INTEGER DEFAULT 0;");
  } catch (_) {}

  try {
    await exec("ALTER TABLE tracks ADD COLUMN styles TEXT DEFAULT '[]';");
  } catch (_) {}

  try {
    await exec("ALTER TABLE tracks ADD COLUMN mood TEXT DEFAULT '[]';");
  } catch (_) {}

  await exec("CREATE INDEX IF NOT EXISTS idx_is_liked ON tracks(is_liked);");

  // Backfill styles array from existing genre / sub_genre for legacy rows
  try {
    const legacyRows = await all(`
      SELECT id, parent_genre, genre, sub_genre, styles, mood, decade, tags
      FROM tracks
      WHERE (styles IS NULL OR styles = '' OR styles = '[]')
        AND ((genre IS NOT NULL AND genre != '') OR (sub_genre IS NOT NULL AND sub_genre != ''))
    `);
    for (const r of legacyRows) {
      let existingTags = [];
      try { existingTags = JSON.parse(r.tags || '[]'); } catch (_) {}
      const resolved = resolveFullTaxonomy({
        parent_genre: r.parent_genre,
        genre: r.genre,
        sub_genre: r.sub_genre,
        styles: [],
        mood: [],
        decade: r.decade,
        tags: existingTags
      });
      await run(
        "UPDATE tracks SET parent_genre = COALESCE(parent_genre, ?), styles = ?, tags = ? WHERE id = ?",
        [resolved.parent_genre, JSON.stringify(resolved.styles), JSON.stringify(resolved.tags), r.id]
      );
    }
  } catch (_) {}

  await exec(`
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
  `);
}

async function backfillMissingParentGenres() {
  const rows = await all("SELECT id, release_year, decade, parent_genre, genre, sub_genre, tags FROM tracks WHERE parent_genre IS NULL OR parent_genre = ''");
  let updatedCount = 0;
  const now = new Date().toISOString();

  for (const r of rows) {
    let p = null;
    if (r.genre) {
      p = inferParentFromGenre(r.genre);
    }
    if (!p && r.sub_genre) {
      p = inferParentFromGenre(r.sub_genre);
    }

    if (p) {
      let currentTags = [];
      try {
        currentTags = JSON.parse(r.tags || "[]");
      } catch (_) {}
      const tagsList = formatTrackTags(p, r.genre, r.sub_genre, r.decade, currentTags);
      await run("UPDATE tracks SET parent_genre = ?, tags = ?, updated_at = ? WHERE id = ?", [
        p,
        JSON.stringify(tagsList),
        now,
        r.id
      ]);
      updatedCount++;
    }
  }
  return updatedCount;
}

async function upsertScannedTrack(trackDict) {
  const row = await get("SELECT id, status, release_year, decade, parent_genre, genre, sub_genre, tags, tempo FROM tracks WHERE file_path = ?", [trackDict.file_path]);
  const now = new Date().toISOString();

  if (row) {
    const trackId = row.id;
    const year = row.release_year || trackDict.release_year;
    const decade = row.decade || trackDict.decade;
    const parentGenre = row.parent_genre || trackDict.parent_genre;
    const genre = row.genre || trackDict.genre;
    const subGenre = row.sub_genre || trackDict.sub_genre;

    let currentTags = [];
    try {
      currentTags = row.tags && row.tags !== '[]' ? JSON.parse(row.tags) : (trackDict.tags || []);
    } catch (_) {
      currentTags = trackDict.tags || [];
    }
    const tags = JSON.stringify(formatTrackTags(parentGenre, genre, subGenre, decade, currentTags));
    const tempo = row.tempo || trackDict.tempo;

    await run(`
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
    `, [
      trackDict.file_name,
      trackDict.file_size || 0,
      trackDict.duration || 0,
      trackDict.title || null,
      trackDict.artist || null,
      trackDict.album || null,
      trackDict.has_cover || 0,
      year,
      decade,
      parentGenre,
      genre,
      subGenre,
      tags,
      tempo,
      now,
      trackId
    ]);
    return trackId;
  } else {
    const parentGenre = trackDict.parent_genre || null;
    const genre = trackDict.genre || null;
    const subGenre = trackDict.sub_genre || null;
    const decade = trackDict.decade || null;
    const tagsList = formatTrackTags(parentGenre, genre, subGenre, decade, trackDict.tags || []);

    const res = await run(`
      INSERT INTO tracks (
        file_path, file_name, file_size, duration,
        title, artist, album, release_year, decade,
        parent_genre, genre, sub_genre, tags, tempo,
        status, has_cover, updated_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `, [
      trackDict.file_path,
      trackDict.file_name,
      trackDict.file_size || 0,
      trackDict.duration || 0,
      trackDict.title || null,
      trackDict.artist || null,
      trackDict.album || null,
      trackDict.release_year || null,
      decade,
      parentGenre,
      genre,
      subGenre,
      JSON.stringify(tagsList),
      trackDict.tempo || null,
      trackDict.status || "unprocessed",
      trackDict.has_cover || 0,
      now
    ]);
    return res.lastID;
  }
}

function formatTrack(row) {
  if (!row) return null;
  try {
    row.tags = typeof row.tags === 'string' ? JSON.parse(row.tags || "[]") : (row.tags || []);
  } catch (_) {
    row.tags = [];
  }
  try {
    row.styles = typeof row.styles === 'string' ? JSON.parse(row.styles || "[]") : (row.styles || []);
  } catch (_) {
    row.styles = [];
  }
  if (!Array.isArray(row.styles) || row.styles.length === 0) {
    const fallbackStyles = [];
    if (row.genre && String(row.genre).trim()) fallbackStyles.push(String(row.genre).trim());
    if (row.sub_genre && String(row.sub_genre).trim()) {
      String(row.sub_genre).split(',').forEach(part => {
        const clean = part.trim();
        if (clean && !fallbackStyles.some(s => s.toLowerCase() === clean.toLowerCase())) {
          fallbackStyles.push(clean);
        }
      });
    }
    row.styles = fallbackStyles;
  }
  try {
    row.mood = typeof row.mood === 'string' ? JSON.parse(row.mood || "[]") : (row.mood || []);
  } catch (_) {
    row.mood = [];
  }
  if (!Array.isArray(row.mood)) row.mood = [];

  if (row.has_cover) {
    const rawKey = `${row.file_path || ''}_${row.file_size || 0}_${row.updated_at || ''}`;
    let hash = 0;
    for (let i = 0; i < rawKey.length; i++) {
      hash = ((hash << 5) - hash) + rawKey.charCodeAt(i);
      hash |= 0;
    }
    row.cover_v = Math.abs(hash).toString(36);
  } else {
    row.cover_v = null;
  }
  return row;
}

async function getTrack(trackId) {
  const row = await get("SELECT * FROM tracks WHERE id = ?", [trackId]);
  return formatTrack(row);
}

async function updateTrackAiTags(trackId, tagsData, status = "analyzed") {
  const now = new Date().toISOString();
  const resolved = resolveFullTaxonomy({
    parent_genre: tagsData.parent_genre,
    genre: tagsData.genre,
    sub_genre: tagsData.sub_genre,
    styles: tagsData.styles,
    mood: tagsData.mood,
    decade: tagsData.decade,
    tags: tagsData.tags || []
  });

  const tagsJson = JSON.stringify(resolved.tags || []);
  const stylesJson = JSON.stringify(resolved.styles || []);
  const moodJson = JSON.stringify(resolved.mood || []);

  await run(`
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
  `, [
    tagsData.title || null,
    tagsData.artist || null,
    tagsData.release_year !== undefined ? tagsData.release_year : null,
    tagsData.decade || null,
    resolved.parent_genre || null,
    resolved.genre || null,
    resolved.sub_genre || null,
    stylesJson,
    moodJson,
    tagsJson,
    tagsData.tempo || null,
    status,
    tagsData.ai_notes || "",
    now,
    trackId
  ]);
}

async function markTrackSaved(trackId) {
  const now = new Date().toISOString();
  await run("UPDATE tracks SET status = 'saved', updated_at = ? WHERE id = ?", [now, trackId]);
}

async function toggleTrackLike(trackId, isLiked = null) {
  let newVal = 0;
  if (isLiked === null || isLiked === undefined) {
    const row = await get("SELECT is_liked FROM tracks WHERE id = ?", [trackId]);
    const current = row && row.is_liked ? 1 : 0;
    newVal = current === 1 ? 0 : 1;
  } else {
    newVal = isLiked ? 1 : 0;
  }
  const now = new Date().toISOString();
  await run("UPDATE tracks SET is_liked = ?, updated_at = ? WHERE id = ?", [newVal, now, trackId]);
  return newVal;
}

async function queryTracks({
  search = null,
  decade = null,
  parent_genre = null,
  genre = null,
  sub_genre = null,
  style = null,
  mood = null,
  tempo = null,
  is_liked = null,
  status = null,
  sort_by = "id",
  sort_order = "ASC"
} = {}) {
  const conditions = [];
  const params = [];

  if (search && search.trim()) {
    const term = `%${search.trim()}%`;
    conditions.push("(title LIKE ? OR artist LIKE ? OR album LIKE ? OR file_name LIKE ? OR tags LIKE ? OR parent_genre LIKE ? OR genre LIKE ? OR sub_genre LIKE ? OR styles LIKE ? OR mood LIKE ?)");
    for (let i = 0; i < 10; i++) params.push(term);
  }

  if (decade && decade !== "All") {
    conditions.push("decade = ?");
    params.push(decade);
  }

  if (parent_genre && parent_genre !== "All") {
    if (parent_genre === "__missing__") {
      conditions.push("(parent_genre IS NULL OR parent_genre = '')");
    } else {
      conditions.push("parent_genre = ?");
      params.push(parent_genre);
    }
  }

  if (genre && genre !== "All") {
    conditions.push("(genre = ? OR styles LIKE ?)");
    params.push(genre, `%"${genre}"%`);
  }

  const targetStyle = style && style !== "All" ? style : (sub_genre && sub_genre !== "All" ? sub_genre : null);
  if (targetStyle) {
    conditions.push("(sub_genre = ? OR genre = ? OR styles LIKE ?)");
    params.push(targetStyle, targetStyle, `%"${targetStyle}"%`);
  }

  if (mood && mood !== "All") {
    conditions.push("(mood LIKE ? OR tags LIKE ?)");
    params.push(`%"${mood}"%`, `%${mood.toLowerCase()}%`);
  }

  if (tempo && tempo !== "All") {
    if (tempo === "Slow") {
      conditions.push("(tempo LIKE '%Slow%' OR tempo LIKE '%slow%')");
    } else if (tempo === "Mid-tempo") {
      conditions.push("(tempo LIKE '%Mid-tempo%' OR tempo LIKE '%Mid tempo%' OR tempo LIKE '%Mid%')");
    } else if (tempo === "Fast") {
      conditions.push("((tempo LIKE '%Fast%' OR tempo LIKE '%fast%') AND tempo NOT LIKE '%Very Fast%' AND tempo NOT LIKE '%very fast%')");
    } else if (tempo === "Very Fast") {
      conditions.push("(tempo LIKE '%Very Fast%' OR tempo LIKE '%very fast%')");
    } else {
      conditions.push("tempo LIKE ?");
      params.push(`%${tempo}%`);
    }
  }

  if (is_liked !== null && is_liked !== "" && is_liked !== "All" && is_liked !== undefined) {
    if (["1", "true", "True", true, 1].includes(is_liked)) {
      conditions.push("is_liked = 1");
    } else if (["0", "false", "False", false, 0].includes(is_liked)) {
      conditions.push("(is_liked IS NULL OR is_liked = 0)");
    }
  }

  if (status && status !== "All") {
    conditions.push("status = ?");
    params.push(status);
  }

  const whereClause = conditions.length > 0 ? `WHERE ${conditions.join(" AND ")}` : "";

  const allowedSort = ["id", "title", "artist", "release_year", "decade", "parent_genre", "genre", "sub_genre", "tempo", "is_liked", "status"];
  const sortByCol = allowedSort.includes(sort_by) ? sort_by : "id";
  const sortDir = String(sort_order).toUpperCase() === "DESC" ? "DESC" : "ASC";

  const textSortFields = ["title", "artist", "parent_genre", "genre", "sub_genre", "tempo", "status", "decade"];
  let orderClause = "";
  if (textSortFields.includes(sortByCol)) {
    const nullsClause = `CASE WHEN (${sortByCol} IS NULL OR ${sortByCol} = '') THEN 1 ELSE 0 END`;
    orderClause = `${nullsClause} ASC, ${sortByCol} COLLATE NOCASE ${sortDir}, id ASC`;
  } else {
    orderClause = `${sortByCol} ${sortDir}, id ASC`;
  }

  const sql = `SELECT * FROM tracks ${whereClause} ORDER BY ${orderClause}`;
  const rows = await all(sql, params);

  return rows.map(r => formatTrack(r));
}

async function getTaxonomies() {
  const decadeRows = await all("SELECT decade, COUNT(*) as count FROM tracks WHERE decade IS NOT NULL AND decade != '' GROUP BY decade ORDER BY decade DESC");
  const decades = decadeRows.map(r => r.decade);
  const decade_counts = {};
  decadeRows.forEach(r => { decade_counts[r.decade] = r.count; });

  const parentRows = await all("SELECT parent_genre, COUNT(*) as count FROM tracks WHERE parent_genre IS NOT NULL AND parent_genre != '' GROUP BY parent_genre ORDER BY parent_genre ASC");
  const parent_genres = parentRows.map(r => r.parent_genre);
  const parent_genre_counts = {};
  parentRows.forEach(r => { parent_genre_counts[r.parent_genre] = r.count; });

  const missingParentRow = await get("SELECT COUNT(*) as count FROM tracks WHERE parent_genre IS NULL OR parent_genre = ''");
  const missing_parent_count = missingParentRow ? missingParentRow.count : 0;

  const totalRow = await get("SELECT COUNT(*) as count FROM tracks");
  const total_tracks = totalRow ? totalRow.count : 0;

  const genreRows = await all("SELECT DISTINCT genre FROM tracks WHERE genre IS NOT NULL AND genre != '' ORDER BY genre ASC");
  const genres = genreRows.map(r => r.genre);

  const tempoRows = await all("SELECT tempo FROM tracks WHERE tempo IS NOT NULL AND tempo != ''");
  const tempo_counts = { "Slow": 0, "Mid-tempo": 0, "Fast": 0, "Very Fast": 0 };
  tempoRows.forEach(({ tempo }) => {
    const tLower = (tempo || "").toLowerCase();
    if (tLower.includes("very fast")) {
      tempo_counts["Very Fast"]++;
    } else if (tLower.includes("mid")) {
      tempo_counts["Mid-tempo"]++;
    } else if (tLower.includes("slow")) {
      tempo_counts["Slow"]++;
    } else if (tLower.includes("fast")) {
      tempo_counts["Fast"]++;
    }
  });

  const taxRows = await all(`
    SELECT parent_genre, genre, sub_genre, styles, mood
    FROM tracks
    WHERE (parent_genre IS NOT NULL AND parent_genre != '')
       OR (genre IS NOT NULL AND genre != '')
       OR (sub_genre IS NOT NULL AND sub_genre != '')
       OR (styles IS NOT NULL AND styles != '' AND styles != '[]')
       OR (mood IS NOT NULL AND mood != '' AND mood != '[]')
  `);

  const parent_to_genres = {};
  const parent_to_subgenres = {};
  const genre_to_subgenres = {};
  const style_counts = {};
  const mood_counts = {};
  const subGenreSet = new Set();

  taxRows.forEach(r => {
    let p = r.parent_genre;
    const g = r.genre;
    const sg = r.sub_genre;

    let rowStyles = [];
    try {
      rowStyles = JSON.parse(r.styles || "[]");
    } catch (_) {}
    if (!Array.isArray(rowStyles) || rowStyles.length === 0) {
      if (g) rowStyles.push(g);
      if (sg) {
        sg.split(',').forEach(part => {
          const clean = part.trim();
          if (clean && !rowStyles.includes(clean)) rowStyles.push(clean);
        });
      }
    }

    let rowMoods = [];
    try {
      rowMoods = JSON.parse(r.mood || "[]");
    } catch (_) {}
    if (Array.isArray(rowMoods)) {
      rowMoods.forEach(m => {
        if (m) mood_counts[m] = (mood_counts[m] || 0) + 1;
      });
    }

    rowStyles.forEach(st => {
      if (st) {
        style_counts[st] = (style_counts[st] || 0) + 1;
        subGenreSet.add(st);
      }
    });

    if (!p && (g || rowStyles[0])) {
      const inferred = inferParentFromGenre(g || rowStyles[0]);
      if (inferred) p = inferred;
    }

    if (p) {
      if (g) {
        if (!parent_to_genres[p]) parent_to_genres[p] = new Set();
        parent_to_genres[p].add(g);
      }
      rowStyles.forEach(st => {
        if (!parent_to_genres[p]) parent_to_genres[p] = new Set();
        parent_to_genres[p].add(st);
        if (!parent_to_subgenres[p]) parent_to_subgenres[p] = new Set();
        parent_to_subgenres[p].add(st);
      });
    }
    if (g && rowStyles.length > 1) {
      rowStyles.slice(1).forEach(st => {
        if (!genre_to_subgenres[g]) genre_to_subgenres[g] = new Set();
        genre_to_subgenres[g].add(st);
      });
    }
  });

  const sub_genres = Array.from(subGenreSet).sort((a, b) => a.toLowerCase().localeCompare(b.toLowerCase()));
  const styles = Object.keys(style_counts).sort((a, b) => (style_counts[b] - style_counts[a]) || a.localeCompare(b));
  const moods = Object.keys(mood_counts).sort((a, b) => (mood_counts[b] - mood_counts[a]) || a.localeCompare(b));

  const parent_to_genres_clean = {};
  Object.keys(parent_to_genres).forEach(k => {
    parent_to_genres_clean[k] = Array.from(parent_to_genres[k]).sort((a, b) => a.toLowerCase().localeCompare(b.toLowerCase()));
  });

  const parent_to_subgenres_clean = {};
  Object.keys(parent_to_subgenres).forEach(k => {
    parent_to_subgenres_clean[k] = Array.from(parent_to_subgenres[k]).sort((a, b) => a.toLowerCase().localeCompare(b.toLowerCase()));
  });

  const genre_to_subgenres_clean = {};
  Object.keys(genre_to_subgenres).forEach(k => {
    genre_to_subgenres_clean[k] = Array.from(genre_to_subgenres[k]).sort((a, b) => a.toLowerCase().localeCompare(b.toLowerCase()));
  });

  const likedRow = await get("SELECT COUNT(*) as count FROM tracks WHERE is_liked = 1");
  const liked_count = likedRow ? likedRow.count : 0;

  return {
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
    standard_moods: STANDARD_MOODS,
    tempos: ["Slow", "Mid-tempo", "Fast", "Very Fast"],
    tempo_counts,
    liked_count,
    parent_to_genres: parent_to_genres_clean,
    parent_to_subgenres: parent_to_subgenres_clean,
    genre_to_subgenres: genre_to_subgenres_clean
  };
}

async function getStats() {
  const totalRow = await get("SELECT COUNT(*) as count FROM tracks");
  const unprocRow = await get("SELECT COUNT(*) as count FROM tracks WHERE status = 'unprocessed'");
  const anaRow = await get("SELECT COUNT(*) as count FROM tracks WHERE status = 'analyzed'");
  const savedRow = await get("SELECT COUNT(*) as count FROM tracks WHERE status = 'saved'");

  return {
    total: totalRow ? totalRow.count : 0,
    unprocessed: unprocRow ? unprocRow.count : 0,
    analyzed: anaRow ? anaRow.count : 0,
    saved: savedRow ? savedRow.count : 0
  };
}

async function clearAllTracks() {
  await run("DELETE FROM tracks;");
  try {
    await run("DELETE FROM sqlite_sequence WHERE name = 'tracks';");
  } catch (_) {}
}

async function createPlaylist(name, description = "") {
  const now = new Date().toISOString();
  const res = await run("INSERT INTO playlists (name, description, created_at, updated_at) VALUES (?, ?, ?, ?)", [
    name.trim(),
    (description || "").trim(),
    now,
    now
  ]);
  return res.lastID;
}

async function getPlaylists() {
  const rows = await all(`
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
  `);
  return rows;
}

async function getPlaylist(playlistId) {
  const pRow = await get("SELECT * FROM playlists WHERE id = ?", [playlistId]);
  if (!pRow) return null;

  const trackRows = await all(`
    SELECT t.*, pt.position, pt.added_at as playlist_added_at
    FROM playlist_tracks pt
    JOIN tracks t ON pt.track_id = t.id
    WHERE pt.playlist_id = ?
    ORDER BY pt.position ASC, pt.added_at ASC
  `, [playlistId]);

  const tracks = trackRows.map(r => formatTrack(r));

  return {
    ...pRow,
    tracks,
    track_count: tracks.length
  };
}

async function updatePlaylist(playlistId, name, description = "") {
  const now = new Date().toISOString();
  await run("UPDATE playlists SET name = ?, description = ?, updated_at = ? WHERE id = ?", [
    name.trim(),
    (description || "").trim(),
    now,
    playlistId
  ]);
  return true;
}

async function deletePlaylist(playlistId) {
  await run("DELETE FROM playlist_tracks WHERE playlist_id = ?", [playlistId]);
  await run("DELETE FROM playlists WHERE id = ?", [playlistId]);
  return true;
}

async function addTracksToPlaylist(playlistId, trackIds) {
  const now = new Date().toISOString();
  const maxPosRow = await get("SELECT COALESCE(MAX(position), 0) as max_pos FROM playlist_tracks WHERE playlist_id = ?", [playlistId]);
  let maxPos = maxPosRow ? maxPosRow.max_pos : 0;

  let addedCount = 0;
  for (const tid of trackIds) {
    try {
      maxPos++;
      const res = await run(`
        INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position, added_at)
        VALUES (?, ?, ?, ?)
      `, [playlistId, tid, maxPos, now]);
      if (res.changes > 0) addedCount++;
    } catch (_) {}
  }

  await run("UPDATE playlists SET updated_at = ? WHERE id = ?", [now, playlistId]);
  return addedCount;
}

async function removeTrackFromPlaylist(playlistId, trackId) {
  await run("DELETE FROM playlist_tracks WHERE playlist_id = ? AND track_id = ?", [playlistId, trackId]);
  const now = new Date().toISOString();
  await run("UPDATE playlists SET updated_at = ? WHERE id = ?", [now, playlistId]);
  return true;
}

async function exportPlaylistM3u(playlistId) {
  const playlist = await getPlaylist(playlistId);
  if (!playlist) return "";

  const lines = ["#EXTM3U", `#PLAYLIST:${playlist.name}`];
  for (const t of playlist.tracks || []) {
    const dur = Math.floor(t.duration || 0);
    const artist = t.artist || "Unknown";
    const title = t.title || t.file_name;
    const fp = t.file_path || "";
    lines.push(`#EXTINF:${dur},${artist} - ${title}`);
    lines.push(fp);
  }
  return lines.join("\n");
}

async function exportAllMetadata(baseFolder = null) {
  const rows = await all("SELECT file_path, file_name, file_size, duration, title, artist, album, release_year, decade, parent_genre, genre, sub_genre, styles, mood, tags, tempo, has_cover, is_liked, status FROM tracks ORDER BY id ASC");

  const exportedTracks = rows.map(r => {
    const formatted = formatTrack({ ...r });
    let relPath = r.file_name;
    if (r.file_path && baseFolder) {
      try {
        const rel = path.relative(baseFolder, r.file_path).replace(/\\/g, '/');
        if (!rel.startsWith('..')) {
          relPath = rel;
        }
      } catch (_) {}
    }

    return {
      relative_path: relPath,
      file_name: r.file_name,
      file_size: r.file_size || 0,
      title: r.title || path.parse(r.file_name).name,
      artist: r.artist || "Unknown Artist",
      album: r.album || "",
      release_year: r.release_year || null,
      decade: r.decade || null,
      parent_genre: r.parent_genre || null,
      genre: r.genre || null,
      sub_genre: r.sub_genre || null,
      styles: formatted.styles || [],
      mood: formatted.mood || [],
      tags: formatted.tags || [],
      tempo: r.tempo || null,
      duration_ms: r.duration ? Math.round(r.duration * 1000) : 0,
      has_cover: Boolean(r.has_cover),
      ai_tagged: r.status === 'analyzed' || r.status === 'saved',
      is_liked: Boolean(r.is_liked)
    };
  });

  return {
    version: "2.0",
    generated_at: new Date().toISOString(),
    library_root_name: baseFolder ? path.basename(baseFolder) : "Library",
    total_tracks: exportedTracks.length,
    tagged_tracks: exportedTracks.filter(t => t.parent_genre && (t.genre || (t.styles && t.styles.length > 0))).length,
    unprocessed_count: exportedTracks.filter(t => !t.parent_genre || (!t.genre && (!t.styles || t.styles.length === 0))).length,
    tracks: exportedTracks
  };
}

async function exportLikedTracks(baseFolder = null) {
  const rows = await all("SELECT file_path, file_name, duration, title, artist, album, release_year, decade, parent_genre, genre, sub_genre, tempo, is_liked FROM tracks WHERE is_liked = 1 ORDER BY title ASC");

  const likes = rows.map(r => {
    let relPath = r.file_name;
    if (r.file_path && baseFolder) {
      try {
        const rel = path.relative(baseFolder, r.file_path).replace(/\\/g, '/');
        if (!rel.startsWith('..')) {
          relPath = rel;
        }
      } catch (_) {}
    }
    return {
      file_path: r.file_path,
      file_name: r.file_name,
      title: r.title,
      artist: r.artist,
      album: r.album,
      relative_path: relPath,
      duration_ms: r.duration ? Math.round(r.duration * 1000) : 0,
      is_liked: 1
    };
  });

  return {
    version: "1.0",
    exported_at: new Date().toISOString(),
    count: likes.length,
    likes: likes
  };
}

async function importLikedTracks(items) {
  if (!Array.isArray(items)) return { total: 0, matched: 0, updated: 0 };
  const allRows = await all("SELECT id, file_path, file_name, title, artist, duration, is_liked FROM tracks");
  const now = new Date().toISOString();

  const normalizeFilename = (s) => {
    if (!s) return "";
    const nameWithoutExt = path.parse(s).name.toLowerCase();
    return nameWithoutExt
      .replace(/^[0-9]+[\s.\-_]+/, "") // Remove track numbers
      .replace(/[^a-z0-9]/g, "")
      .trim();
  };

  const normalizeText = (s) => {
    if (!s) return "";
    return s.toLowerCase()
      .replace(/\[.*?\]|\(.*?\)/g, "") // Remove bracketed tags like (Official Audio)
      .replace(/[^a-z0-9]/g, "")
      .trim();
  };

  let matched = 0;
  let updated = 0;
  const matchedTrackIds = new Set();

  for (const item of items) {
    const itemPath = (item.file_path || item.relative_path || "").replace(/\\/g, '/').toLowerCase();
    const itemFileName = (item.file_name || "").toLowerCase();
    const itemTitle = normalizeText(item.title);
    const itemArtist = normalizeText(item.artist);
    const itemDuration = item.duration_ms ? item.duration_ms / 1000 : (item.duration || 0);
    const desiredLike = item.is_liked === false || item.is_liked === 0 ? 0 : 1;

    const availableRows = allRows.filter(r => !matchedTrackIds.has(r.id));
    let targetTrack = null;

    // Tier 1: exact or suffix file path match with path segment boundary
    if (itemPath) {
      const normItemPath = itemPath.replace(/^\/+/, '');
      targetTrack = availableRows.find(r => {
        const fp = (r.file_path || "").replace(/\\/g, '/').toLowerCase();
        const fn = (r.file_name || "").toLowerCase();
        return fp === normItemPath ||
               fp.endsWith('/' + normItemPath) ||
               fn === normItemPath;
      });
    }

    // Tier 2: Normalized filename + duration match (within 3 seconds)
    if (!targetTrack && itemFileName) {
      const normItemFile = normalizeFilename(itemFileName);
      if (normItemFile) {
        targetTrack = availableRows.find(r => {
          const normFile = normalizeFilename(r.file_name);
          if (normFile === normItemFile) {
            if (itemDuration > 0 && r.duration > 0) {
              return Math.abs(r.duration - itemDuration) <= 3;
            }
            return true;
          }
          return false;
        });
      }
    }

    // Tier 3: Title + Artist match
    if (!targetTrack && itemTitle && itemArtist) {
      targetTrack = availableRows.find(r => {
        return normalizeText(r.title) === itemTitle && normalizeText(r.artist) === itemArtist;
      });
    }

    if (targetTrack) {
      matchedTrackIds.add(targetTrack.id);
      matched++;
      if (targetTrack.is_liked !== desiredLike) {
        await run("UPDATE tracks SET is_liked = ?, updated_at = ? WHERE id = ?", [desiredLike, now, targetTrack.id]);
        targetTrack.is_liked = desiredLike;
        updated++;
      }
    }
  }

  return { total: items.length, matched, updated };
}

function buildMixPreviewTracks(tracks) {
  const withCover = tracks.filter(t => t.has_cover);
  const withoutCover = tracks.filter(t => !t.has_cover);
  return [...withCover, ...withoutCover].slice(0, 4).map(t => ({
    id: t.id,
    title: t.title || t.file_name,
    artist: t.artist || "Unknown Artist",
    has_cover: t.has_cover,
    cover_v: t.cover_v
  }));
}

async function getSmartMixes() {
  const rawRows = await all("SELECT * FROM tracks ORDER BY is_liked DESC, updated_at DESC, id ASC");
  const allTracks = rawRows.map(r => formatTrack(r));

  const styleMap = new Map();
  const parentMap = new Map();
  const decadeMap = new Map();

  for (const t of allTracks) {
    if (t.parent_genre) {
      if (!parentMap.has(t.parent_genre)) parentMap.set(t.parent_genre, []);
      parentMap.get(t.parent_genre).push(t);
    }
    const trackStyles = Array.isArray(t.styles) && t.styles.length > 0 ? t.styles : (t.genre ? [t.genre] : []);
    for (const st of trackStyles) {
      if (!st) continue;
      if (!styleMap.has(st)) styleMap.set(st, []);
      styleMap.get(st).push(t);
    }
    if (t.decade) {
      if (!decadeMap.has(t.decade)) decadeMap.set(t.decade, []);
      decadeMap.get(t.decade).push(t);
    }
  }

  const styleGradients = [
    ["#6366f1", "#a855f7"],
    ["#ec4899", "#f43f5e"],
    ["#06b6d4", "#3b82f6"],
    ["#10b981", "#059669"],
    ["#f59e0b", "#ef4444"],
    ["#8b5cf6", "#ec4899"],
    ["#14b8a6", "#6366f1"],
    ["#3b82f6", "#1d4ed8"]
  ];

  const style_mixes = [];
  let gradIdx = 0;

  // Top Subgenre / Style Mixes (prioritize multi-style specific mixes first)
  const sortedStyles = Array.from(styleMap.entries())
    .filter(([_, list]) => list.length >= 1)
    .sort((a, b) => b[1].length - a[1].length);

  for (const [styleName, tracks] of sortedStyles.slice(0, 14)) {
    const sampleParent = tracks.find(t => t.parent_genre)?.parent_genre || "Mix";
    const sampleArtists = Array.from(new Set(tracks.map(t => t.artist).filter(Boolean))).slice(0, 3).join(", ");
    style_mixes.push({
      id: `style:${styleName}`,
      name: `${styleName} Mix`,
      subtitle: `${sampleParent} • ${tracks.length} lagu`,
      description: sampleArtists ? `Menampilkan ${sampleArtists} dan lainnya` : `Koleksi ${styleName} pilihan dari katalog lokalmu`,
      category: "style",
      filter_type: "style",
      filter_value: styleName,
      badge: sampleParent,
      gradient: styleGradients[gradIdx++ % styleGradients.length],
      track_count: tracks.length,
      preview_tracks: buildMixPreviewTracks(tracks),
      tracks
    });
  }

  // Also add Macro Parent Genre Mixes if not already identically named
  const sortedParents = Array.from(parentMap.entries())
    .filter(([pName, list]) => list.length >= 1 && !style_mixes.some(m => m.filter_value.toLowerCase() === pName.toLowerCase()))
    .sort((a, b) => b[1].length - a[1].length);

  for (const [parentName, tracks] of sortedParents) {
    const sampleArtists = Array.from(new Set(tracks.map(t => t.artist).filter(Boolean))).slice(0, 3).join(", ");
    style_mixes.push({
      id: `parent:${parentName}`,
      name: `${parentName} Essentials`,
      subtitle: `Genre Induk • ${tracks.length} lagu`,
      description: sampleArtists ? `Menampilkan ${sampleArtists} dan lainnya` : `Semua lagu ${parentName} terbaik di perpustakaanmu`,
      category: "style",
      filter_type: "parent_genre",
      filter_value: parentName,
      badge: "Macro Genre",
      gradient: styleGradients[gradIdx++ % styleGradients.length],
      track_count: tracks.length,
      preview_tracks: buildMixPreviewTracks(tracks),
      tracks
    });
  }

  // Curated Mood & Vibe Mixes
  const moodDefinitions = [
    {
      id: "mood:Chill & Relax",
      name: "Chill & Relax Mix",
      badge: "Chill Vibe",
      gradient: ["#0ea5e9", "#6366f1"],
      description: "Lagu santai, akustik, dreamy, dan menenangkan untuk bersantai",
      matcher: (t) => {
        const moods = (t.mood || []).map(m => m.toLowerCase());
        const tags = (t.tags || []).map(tg => tg.toLowerCase());
        const tempo = (t.tempo || "").toLowerCase();
        return moods.some(m => ["chill", "dreamy", "romantic"].includes(m)) ||
          tags.some(tg => ["chill", "relax", "acoustic", "lo-fi", "ambient", "warm", "sunset", "coffee-shop"].includes(tg)) ||
          tempo.includes("slow");
      }
    },
    {
      id: "mood:High Energy Booster",
      name: "High Energy & Workout",
      badge: "Energy",
      gradient: ["#f97316", "#ef4444"],
      description: "Beat cepat, bass kuat, dan lagu penuh energi untuk olahraga atau semangat",
      matcher: (t) => {
        const moods = (t.mood || []).map(m => m.toLowerCase());
        const tags = (t.tags || []).map(tg => tg.toLowerCase());
        const tempo = (t.tempo || "").toLowerCase();
        return moods.some(m => ["energetic", "aggressive", "party/groovy"].includes(m)) ||
          tags.some(tg => ["energetic", "workout", "gym", "festival", "club", "high-energy", "heavy-bass", "dance", "running"].includes(tg)) ||
          tempo.includes("fast");
      }
    },
    {
      id: "mood:Late Night Drive",
      name: "Late Night & Melancholic",
      badge: "Late Night",
      gradient: ["#312e81", "#7e22ce"],
      description: "Nuansa malam, emosional, gelap, dan reflektif untuk perjalanan malam",
      matcher: (t) => {
        const moods = (t.mood || []).map(m => m.toLowerCase());
        const tags = (t.tags || []).map(tg => tg.toLowerCase());
        return moods.some(m => ["melancholic", "dark", "dreamy"].includes(m)) ||
          tags.some(tg => ["late-night-drive", "melancholic", "dark", "night", "sad", "emotional", "synthwave", "rainy-day"].includes(tg));
      }
    },
    {
      id: "mood:Focus & Flow",
      name: "Focus & Atmospheric",
      badge: "Deep Focus",
      gradient: ["#059669", "#0284c7"],
      description: "Atmosferik, mengalir, dan cocok untuk kerja, coding, atau belajar",
      matcher: (t) => {
        const moods = (t.mood || []).map(m => m.toLowerCase());
        const tags = (t.tags || []).map(tg => tg.toLowerCase());
        const tempo = (t.tempo || "").toLowerCase();
        return moods.some(m => ["focus/atmospheric", "chill", "dreamy"].includes(m)) ||
          tags.some(tg => ["focus", "focus/atmospheric", "study", "coding", "atmospheric", "instrumental", "progressive", "deep"].includes(tg)) ||
          tempo.includes("mid");
      }
    },
    {
      id: "mood:Uplifting & Feel Good",
      name: "Uplifting & Feel Good",
      badge: "Feel Good",
      gradient: ["#ec4899", "#f59e0b"],
      description: "Melodi ceria, euforia, dan groovy yang menaikkan mood seharian",
      matcher: (t) => {
        const moods = (t.mood || []).map(m => m.toLowerCase());
        const tags = (t.tags || []).map(tg => tg.toLowerCase());
        return moods.some(m => ["uplifting", "party/groovy", "romantic"].includes(m)) ||
          tags.some(tg => ["uplifting", "party/groovy", "party", "groovy", "summer", "feel-good", "euphoric", "road-trip", "happy"].includes(tg));
      }
    }
  ];

  const mood_mixes = [];
  for (const def of moodDefinitions) {
    const matched = allTracks.filter(def.matcher);
    if (matched.length > 0) {
      mood_mixes.push({
        id: def.id,
        name: def.name,
        subtitle: `${def.badge} • ${matched.length} lagu`,
        description: def.description,
        category: "mood",
        filter_type: "mood_preset",
        filter_value: def.name,
        badge: def.badge,
        gradient: def.gradient,
        track_count: matched.length,
        preview_tracks: buildMixPreviewTracks(matched),
        tracks: matched
      });
    }
  }

  // Also add individual Standard Moods that have tracks
  for (const stdMood of STANDARD_MOODS) {
    const matched = allTracks.filter(t => (t.mood || []).some(m => m.toLowerCase() === stdMood.toLowerCase()));
    if (matched.length > 0) {
      mood_mixes.push({
        id: `mood_tag:${stdMood}`,
        name: `${stdMood} Vibes`,
        subtitle: `Mood • ${matched.length} lagu`,
        description: `Lagu-lagu dengan nuansa ${stdMood} di katalogmu`,
        category: "mood",
        filter_type: "mood",
        filter_value: stdMood,
        badge: stdMood,
        gradient: styleGradients[gradIdx++ % styleGradients.length],
        track_count: matched.length,
        preview_tracks: buildMixPreviewTracks(matched),
        tracks: matched
      });
    }
  }

  // Decade Time Machine Mixes
  const decadeGradients = {
    "2020s": ["#ec4899", "#8b5cf6"],
    "2010s": ["#3b82f6", "#06b6d4"],
    "2000s": ["#f59e0b", "#ec4899"],
    "1990s": ["#10b981", "#3b82f6"],
    "1980s": ["#f43f5e", "#a855f7"],
    "1970s": ["#d97706", "#b45309"]
  };

  const decade_mixes = [];
  const sortedDecades = Array.from(decadeMap.entries()).sort((a, b) => b[0].localeCompare(a[0]));
  for (const [dec, tracks] of sortedDecades) {
    if (tracks.length === 0) continue;
    const sampleArtists = Array.from(new Set(tracks.map(t => t.artist).filter(Boolean))).slice(0, 3).join(", ");
    decade_mixes.push({
      id: `decade:${dec}`,
      name: `${dec} Time Machine`,
      subtitle: `Era ${dec} • ${tracks.length} lagu`,
      description: sampleArtists ? `Hits ${dec} dari ${sampleArtists} dan lainnya` : `Koleksi musik terbaik dari era ${dec}`,
      category: "decade",
      filter_type: "decade",
      filter_value: dec,
      badge: dec,
      gradient: decadeGradients[dec] || ["#6366f1", "#14b8a6"],
      track_count: tracks.length,
      preview_tracks: buildMixPreviewTracks(tracks),
      tracks
    });
  }

  return {
    style_mixes,
    mood_mixes,
    decade_mixes,
    all_mixes: [...style_mixes, ...mood_mixes, ...decade_mixes]
  };
}

async function getSongRadio(seedTrackId, limit = 30) {
  const seed = await getTrack(seedTrackId);
  if (!seed) return null;

  const rawRows = await all("SELECT * FROM tracks WHERE id != ?", [seedTrackId]);
  const candidates = rawRows.map(r => formatTrack(r));

  const seedStyles = new Set((seed.styles || []).map(s => s.toLowerCase()));
  if (seed.genre) seedStyles.add(seed.genre.toLowerCase());
  const seedMoods = new Set((seed.mood || []).map(m => m.toLowerCase()));
  const seedTags = new Set((seed.tags || []).map(t => t.toLowerCase()));
  const seedParent = (seed.parent_genre || "").toLowerCase();
  const seedDecade = (seed.decade || "").toLowerCase();
  const seedTempo = (seed.tempo || "").toLowerCase();
  const seedArtist = (seed.artist || "").toLowerCase();

  const scored = candidates.map(cand => {
    let score = 0;
    const candStyles = (cand.styles || []).map(s => s.toLowerCase());
    if (cand.genre && !candStyles.includes(cand.genre.toLowerCase())) candStyles.push(cand.genre.toLowerCase());

    for (const st of candStyles) {
      if (seedStyles.has(st)) score += 3.0;
    }

    const candMoods = (cand.mood || []).map(m => m.toLowerCase());
    for (const m of candMoods) {
      if (seedMoods.has(m)) score += 2.0;
    }

    if (seedParent && (cand.parent_genre || "").toLowerCase() === seedParent) {
      score += 1.5;
    }

    const candTags = (cand.tags || []).map(t => t.toLowerCase());
    for (const tg of candTags) {
      if (seedTags.has(tg)) score += 0.5;
    }

    if (seedDecade && (cand.decade || "").toLowerCase() === seedDecade) {
      score += 1.0;
    }

    if (seedTempo && cand.tempo) {
      const cTempo = cand.tempo.toLowerCase();
      if (cTempo === seedTempo || (seedTempo.includes("fast") && cTempo.includes("fast")) || (seedTempo.includes("slow") && cTempo.includes("slow")) || (seedTempo.includes("mid") && cTempo.includes("mid"))) {
        score += 1.0;
      }
    }

    if (seedArtist && seedArtist !== "unknown artist" && (cand.artist || "").toLowerCase() === seedArtist) {
      score += 1.2;
    }

    if (cand.is_liked) score += 0.25;

    return { track: cand, score: Math.round(score * 100) / 100 };
  });

  scored.sort((a, b) => b.score - a.score || (b.track.is_liked - a.track.is_liked));

  // Take top matching tracks (if some have score > 0, prioritize them; otherwise fallback to catalog)
  const positiveMatches = scored.filter(item => item.score > 0);
  const chosen = (positiveMatches.length >= 5 ? positiveMatches : scored).slice(0, limit).map(item => ({
    ...item.track,
    radio_score: item.score
  }));

  const fullQueue = [seed, ...chosen];
  return {
    seed: seed,
    seed_track: seed,
    name: `${seed.title || seed.file_name} Radio`,
    subtitle: `Radio berdasarkan ${seed.artist || "lagu pilihanmu"} • ${fullQueue.length} lagu`,
    tracks: fullQueue,
    total: fullQueue.length
  };
}

module.exports = {
  getDb,
  initDb,
  backfillMissingParentGenres,
  upsertScannedTrack,
  getTrack,
  updateTrackAiTags,
  markTrackSaved,
  toggleTrackLike,
  queryTracks,
  getTaxonomies,
  getStats,
  clearAllTracks,
  createPlaylist,
  getPlaylists,
  getPlaylist,
  updatePlaylist,
  deletePlaylist,
  addTracksToPlaylist,
  removeTrackFromPlaylist,
  exportPlaylistM3u,
  exportAllMetadata,
  exportLikedTracks,
  importLikedTracks,
  getSmartMixes,
  getSongRadio
};

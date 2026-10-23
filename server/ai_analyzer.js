const fs = require('fs');
const path = require('path');
const os = require('os');
const { spawn } = require('child_process');
const { loadSettings, MODEL_CASCADE } = require('./config');
const { resolveGenreHierarchy, resolveFullTaxonomy, formatTrackTags } = require('./taxonomy');

class RateLimitError extends Error {
  constructor(message = "Gemini API rate limit reached. Please wait before retrying.", retryAfter = 15, isDailyLimit = false) {
    super(message);
    this.name = "RateLimitError";
    this.retryAfter = retryAfter;
    this.isDailyLimit = isDailyLimit;
  }
}

const EXHAUSTED_DAILY_MODELS = new Set();
let _LAST_CONFIGURED_API_KEY = "";

function isRateLimitError(err) {
  const s = String(err && err.message ? err.message : err).toLowerCase();
  return ["429", "resourceexhausted", "quota", "rate limit", "ratelimit"].some(k => s.includes(k));
}

function isDailyQuotaError(err) {
  const s = String(err && err.message ? err.message : err).toLowerCase();
  return [
    "generaterequestsperday",
    "perdayperprojectpermodel",
    "limit: 500",
    "free_tier_requests",
    "daily quota"
  ].some(k => s.includes(k));
}

function getSystemInstruction(includeTempo = true, focusTempoOnly = false) {
  const tempoInstruction = includeTempo
    ? "9. tempo: The tempo/pace of the track. MUST be one of: 'Slow', 'Mid-tempo', 'Fast', 'Very Fast'. Optionally include estimated BPM if recognized (e.g. 'Slow (~75 BPM)', 'Mid-tempo (~108 BPM)', 'Fast (~128 BPM)', 'Very Fast (~150+ BPM)').\n"
    : "";

  if (focusTempoOnly) {
    return `You are a music metadata quality assistant. Preserve the existing genre hierarchy, styles, and mood exactly as provided and do NOT reclassify them.

Your task is only to determine the track tempo/pace for a song that already has valid 3D music metadata.

Rules:
1. Keep parent_genre, styles, mood, genre, and sub_genre unchanged from the provided values.
2. Only update the tempo field.
3. If tempo is uncertain, choose the closest valid value: Slow, Mid-tempo, Fast, or Very Fast.
4. notes should be brief and mention that the hierarchy was preserved while tempo was refreshed.
${tempoInstruction}`;
  }

  return `You are an expert musicologist, Spotify playlist curator, and audio archivist. Your job is to classify music tracks using the "3-Dimensional Music Matrix" (Styles + Mood + Context/Era) so they can power an intelligent offline Spotify-style recommendation and smart mix engine.

CRITICAL PRIORITY RULES:
1. parent_genre (ABSOLUTE HIGHEST PRIORITY): Broad macro-category. MUST be non-null and strictly chosen from one of these 14 categories:
   ["EDM", "Pop", "Rock", "Metal", "Hip Hop", "R&B", "Electronic", "Latin", "Country", "Jazz", "Classical", "Folk", "Reggae", "Blues"].
   Never leave parent_genre empty or null under any circumstance.
2. styles (MULTI-SUBGENRE DNA — 1 TO 4 ITEMS): An array of 1 to 4 specific musical styles/subgenres ordered by dominance:
   - Minimum 1 item for purist tracks (e.g. ["Hard Rock"] or ["Baroque"]).
   - Typically 2 to 3 items for most modern/hybrid tracks (e.g. ["Synth-Pop", "Electropop", "Dream Pop"] or ["Alternative Rock", "Nu Metal", "Rap Rock"]).
   - Hard maximum of 4 items only for heavily crossover tracks.
   - Do NOT repeat parent_genre inside styles if more specific subgenres exist.
3. mood (EMOTIONAL VIBE — 1 TO 2 ITEMS): An array of 1 to 2 emotional descriptors strictly chosen from this standardized vocabulary:
   ["Chill", "Energetic", "Melancholic", "Dark", "Dreamy", "Uplifting", "Romantic", "Focus/Atmospheric", "Aggressive", "Party/Groovy"].
4. release_year: Integer representing the official first release year of the song/single/album (e.g. 2000).
5. decade: Formatted string representing the decade (e.g. "2000s", "2010s", "2020s", "1990s", "1980s", "1970s").
6. tags (RICH DISCOVERY INDEX — 8 TO 15+ ITEMS): A rich array of 8 to 15+ lowercase/concise search & discovery tags covering:
   - The track's styles, subgenres, mood, and decade
   - Listening activities & contexts (e.g. "workout", "gym", "late-night-drive", "study", "focus", "party", "road-trip", "gaming", "rainy-day")
   - Musical textures, production & instruments (e.g. "heavy-bass", "synth-heavy", "distorted-guitar", "piano-riff", "acoustic", "female-vocals", "male-vocals", "808-drums", "anthemic-chorus")
   - Cultural/aesthetic vibes (e.g. "y2k", "nostalgic", "retro", "cyberpunk", "underground", "summer-vibes")
7. title: Cleaned canonical track title (without rip artifacts like 'Official Audio' or 'MP3').
8. artist: Cleaned canonical primary artist name.
9. notes: A concise 1-sentence explanation of why this classification and mood were chosen.
${tempoInstruction}`;
}

function shouldFocusTempoOnly(trackInfo) {
  if (!trackInfo) return false;
  const settings = loadSettings();
  if (!settings.analyze_tempo) return false;
  const hasParent = Boolean((trackInfo.parent_genre || "").trim());
  const hasStyles = Array.isArray(trackInfo.styles) && trackInfo.styles.length > 0;
  const hasMood = Array.isArray(trackInfo.mood) && trackInfo.mood.length > 0;
  const tempoMissing = !(trackInfo.tempo || "").trim();
  return hasParent && hasStyles && hasMood && tempoMissing;
}

function finalizeTempoOnlyResult(trackInfo, data) {
  const existingParent = trackInfo.parent_genre || data.parent_genre;
  const existingGenre = trackInfo.genre || data.genre;
  const existingSub = trackInfo.sub_genre || data.sub_genre;
  const existingStyles = trackInfo.styles || data.styles;
  const existingMood = trackInfo.mood || data.mood;
  const existingDecade = trackInfo.decade || data.decade;
  const finalTags = data.tags || trackInfo.tags || [];
  const resolved = resolveFullTaxonomy({
    parent_genre: existingParent,
    genre: existingGenre,
    sub_genre: existingSub,
    styles: existingStyles,
    mood: existingMood
  });

  const merged = {
    title: data.title || trackInfo.title,
    artist: data.artist || trackInfo.artist,
    release_year: data.release_year !== undefined ? data.release_year : trackInfo.release_year,
    decade: existingDecade,
    parent_genre: resolved.parent_genre,
    genre: resolved.genre,
    sub_genre: resolved.sub_genre,
    styles: resolved.styles,
    mood: resolved.mood,
    tempo: data.tempo || trackInfo.tempo,
    tags: formatTrackTags(resolved.parent_genre, resolved.genre, resolved.sub_genre, existingDecade, finalTags, resolved.styles, resolved.mood),
    notes: data.notes || "",
    confidence: data.confidence || "medium"
  };

  if (data.used_model) {
    merged.used_model = data.used_model;
  }
  return merged;
}

async function callGeminiApi(modelName, apiKey, systemInstruction, parts, timeoutMs = 25000) {
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(modelName)}:generateContent?key=${encodeURIComponent(apiKey)}`;

  const body = {
    contents: [{ parts }],
    generationConfig: {
      responseMimeType: "application/json"
    }
  };

  if (systemInstruction) {
    body.system_instruction = {
      parts: [{ text: systemInstruction }]
    };
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);

  try {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
      signal: controller.signal
    });

    const json = await res.json();
    if (!res.ok) {
      const errMsg = json.error ? json.error.message : `HTTP ${res.status}`;
      const err = new Error(errMsg);
      err.status = res.status;
      err.code = json.error ? json.error.code : res.status;
      throw err;
    }

    if (!json.candidates || json.candidates.length === 0 || !json.candidates[0].content) {
      throw new Error("Gemini returned empty candidate content.");
    }

    const text = json.candidates[0].content.parts.map(p => p.text || "").join("");
    return JSON.parse(text);
  } finally {
    clearTimeout(timer);
  }
}

async function analyzeTrackMetadata(trackInfo) {
  const settings = loadSettings();
  const apiKey = settings.gemini_api_key || process.env.GEMINI_API_KEY || "";
  if (!apiKey) {
    throw new Error("Gemini API Key is not set. Please click 🔑 API Key in the top navigation or Settings (⚙️) to provide your key.");
  }

  if (apiKey !== _LAST_CONFIGURED_API_KEY) {
    _LAST_CONFIGURED_API_KEY = apiKey;
    EXHAUSTED_DAILY_MODELS.clear();
  }

  const modelCascade = settings.model_cascade || MODEL_CASCADE;
  const includeTempo = settings.analyze_tempo !== false;
  const focusTempoOnly = shouldFocusTempoOnly(trackInfo);

  const title = trackInfo.title || "";
  const artist = trackInfo.artist || "";
  const album = trackInfo.album || "";
  const filename = trackInfo.file_name || "";
  const existingGenre = trackInfo.genre || "";
  const existingYear = trackInfo.release_year || "";
  const existingHierarchy = {
    parent_genre: trackInfo.parent_genre || "",
    genre: trackInfo.genre || "",
    sub_genre: trackInfo.sub_genre || ""
  };

  const tempoFieldSchema = includeTempo ? ',\n  "tempo": "Fast (~128 BPM)"' : "";

  let prompt = "";
  if (focusTempoOnly) {
    prompt = `Refresh tempo only for this track while preserving the existing genre hierarchy.
- Filename: "${filename}"
- Artist: "${artist}"
- Title: "${title}"
- Album: "${album}"
- Existing hierarchy: ${JSON.stringify(existingHierarchy)}
- Existing Year hint: "${existingYear}"

Return strictly a JSON object with only the tempo/pace fields needed for this update:
{
  "tempo": "Fast (~128 BPM)",
  "notes": "Tempo refreshed while preserving the existing genre hierarchy.",
  "confidence": "medium"
}`;
  } else {
    prompt = `Analyze this track using the 3-Dimensional Music Matrix:
- Filename: "${filename}"
- Artist: "${artist}"
- Title: "${title}"
- Album: "${album}"
- Existing Genre hint: "${existingGenre}"
- Existing Year hint: "${existingYear}"

Return strictly a JSON object conforming to this schema (parent_genre is strictly mandatory, styles has 1-4 items, mood has 1-2 items, tags has 8-15+ rich items):
{
  "title": "In the End",
  "artist": "Linkin Park",
  "release_year": 2000,
  "decade": "2000s",
  "parent_genre": "Rock",
  "styles": ["Alternative Rock", "Nu Metal", "Rap Rock"],
  "mood": ["Aggressive", "Melancholic"]${tempoFieldSchema},
  "tags": ["2000s", "Rock", "Alternative Rock", "Nu Metal", "Rap Rock", "Aggressive", "Melancholic", "workout", "gym hype", "angst", "nostalgic", "y2k", "piano riff", "distorted guitar", "rap verses"],
  "notes": "Iconic 2000 nu metal crossover blending melancholic piano hooks, rap verses, and heavy alternative rock choruses.",
  "confidence": "high"
}`;
  }

  let activeCascade = modelCascade.filter(m => !EXHAUSTED_DAILY_MODELS.has(m));
  if (activeCascade.length === 0) activeCascade = modelCascade;

  let lastError = null;
  const attemptedModels = [];
  let hasRateLimit = false;
  let hasDailyLimit = false;
  const systemInstruction = getSystemInstruction(includeTempo, focusTempoOnly);

  for (let idx = 0; idx < activeCascade.length; idx++) {
    const modelName = activeCascade[idx];
    attemptedModels.push(modelName);

    try {
      console.log(`[${trackInfo.file_name || ""}] Attempting AI analysis (tempo=${includeTempo}) with model: ${modelName}...`);
      const data = await callGeminiApi(modelName, apiKey, systemInstruction, [{ text: prompt }]);

      data.used_model = modelName;
      if (idx > 0 || modelName !== modelCascade[0]) {
        const fallbackNote = `[Model: ${modelName} (Fell back from ${modelCascade[0]} due to quota/rate limit)] `;
        data.notes = fallbackNote + (data.notes || "");
      } else {
        data.notes = `[Model: ${modelName}] ` + (data.notes || "");
      }

      if (data.release_year) {
        const yr = parseInt(data.release_year, 10);
        if (!isNaN(yr)) {
          data.release_year = yr;
          data.decade = `${Math.floor(yr / 10) * 10}s`;
        }
      }

      if (focusTempoOnly) {
        const merged = finalizeTempoOnlyResult(trackInfo, data);
        console.log(`[${trackInfo.file_name || ""}] Successfully refreshed tempo only using ${modelName}.`);
        return merged;
      }

      const resolved = resolveFullTaxonomy({
        parent_genre: data.parent_genre,
        genre: data.genre,
        sub_genre: data.sub_genre,
        styles: data.styles,
        mood: data.mood
      });
      data.parent_genre = resolved.parent_genre;
      data.genre = resolved.genre;
      data.sub_genre = resolved.sub_genre;
      data.styles = resolved.styles;
      data.mood = resolved.mood;
      data.tags = formatTrackTags(
        resolved.parent_genre,
        resolved.genre,
        resolved.sub_genre,
        data.decade,
        data.tags,
        resolved.styles,
        resolved.mood
      );

      console.log(`[${trackInfo.file_name || ""}] Successfully analyzed using ${modelName} (${resolved.parent_genre} -> [${resolved.styles.join(", ")}])!`);
      return data;
    } catch (err) {
      lastError = err;
      if (isDailyQuotaError(err)) {
        hasDailyLimit = true;
        EXHAUSTED_DAILY_MODELS.add(modelName);
        console.log(`[Model Cascade] Daily quota reached for ${modelName}. Added to daily-exhausted list. Falling back to next model...`);
      } else if (isRateLimitError(err)) {
        hasRateLimit = true;
      }
      console.log(`Model ${modelName} failed: ${err.message}. Falling back to next model...`);
      continue;
    }
  }

  if (hasDailyLimit || modelCascade.every(m => EXHAUSTED_DAILY_MODELS.has(m))) {
    throw new RateLimitError(
      `Gemini daily free-tier quota exceeded across models (${attemptedModels.join(", ")}). Last error: ${lastError}`,
      0,
      true
    );
  }
  if (hasRateLimit) {
    throw new RateLimitError(
      `Gemini free-tier rate limit (15 RPM) exceeded across models (${attemptedModels.join(", ")}). Last error: ${lastError}`,
      15,
      false
    );
  }
  throw new Error(
    `All Gemini models (${attemptedModels.join(", ")}) failed. Last error: ${lastError}. You can change or update your Gemini API key in the top right (🔑/⚙️).`
  );
}

// Fallback for audio snippet analysis
async function analyzeTrackAudio(trackInfo) {
  // If no ffmpeg or multimodal fails, transparently fall back to metadata analysis
  return analyzeTrackMetadata(trackInfo);
}

module.exports = {
  RateLimitError,
  analyzeTrackMetadata,
  analyzeTrackAudio
};

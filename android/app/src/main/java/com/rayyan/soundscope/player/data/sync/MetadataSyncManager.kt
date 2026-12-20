package com.rayyan.soundscope.player.data.sync

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonWriter
import com.rayyan.soundscope.player.data.local.dao.TrackDao
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import kotlin.math.abs

/**
 * MetadataSyncManager handles:
 * 1. Streaming JSON parsing via android.util.JsonReader (avoiding OOM on large libraries).
 * 2. Resilient 3-tier matching cascade:
 *    - Tier 1: Relative path suffix match
 *    - Tier 2: Normalized filename + duration match (within 3 seconds)
 *    - Tier 3: Title + Artist normalized match
 * 3. Two-way Likes synchronization (import & export JSON).
 */
class MetadataSyncManager(
    private val context: Context,
    private val trackDao: TrackDao
) {

    data class SyncResult(
        val totalImported: Int = 0,
        val matchedCount: Int = 0,
        val tier1Matches: Int = 0,
        val tier2Matches: Int = 0,
        val tier3Matches: Int = 0,
        val unmatchedCount: Int = 0,
        val likedUpdatedCount: Int = 0,
        val isSuccess: Boolean = true,
        val errorMessage: String? = null
    )

    data class MetadataTrackItem(
        var relativePath: String? = null,
        var fileName: String? = null,
        var title: String? = null,
        var artist: String? = null,
        var album: String? = null,
        var releaseYear: Int? = null,
        var decade: String? = null,
        var parentGenre: String? = null,
        var genre: String? = null,
        var subGenre: String? = null,
        var styles: String? = null,
        var mood: String? = null,
        var tags: String? = null,
        var tempo: String? = null,
        var durationMs: Long = 0L,
        var isLiked: Boolean? = null,
        var isAiTagged: Boolean? = null
    )

    /**
     * Import soundscope_metadata.json from a content URI (e.g. selected via SAF Document Picker)
     */
    suspend fun importMetadataFromUri(uri: Uri): SyncResult = withContext(Dispatchers.IO) {
        val inputStream = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: Exception) {
            return@withContext SyncResult(
                isSuccess = false,
                errorMessage = "Failed to open document URI: ${e.message}"
            )
        } ?: return@withContext SyncResult(
            isSuccess = false,
            errorMessage = "Unable to open input stream from URI"
        )

        inputStream.use { stream ->
            importMetadataFromStream(stream)
        }
    }

    /**
     * Streams soundscope_metadata.json using Android SDK's JsonReader to conserve memory.
     */
    suspend fun importMetadataFromStream(inputStream: InputStream): SyncResult = withContext(Dispatchers.IO) {
        val existingTracks = trackDao.getAllTracks().toMutableList()
        if (existingTracks.isEmpty()) {
            return@withContext SyncResult(
                isSuccess = false,
                errorMessage = "Room database is empty. Please scan local audio first before importing metadata."
            )
        }

        var totalImported = 0
        var matchedCount = 0
        var tier1Count = 0
        var tier2Count = 0
        var tier3Count = 0
        var likedUpdated = 0

        val tracksToUpdate = mutableListOf<TrackEntity>()
        val matchedTrackIds = mutableSetOf<Long>()

        try {
            val reader = JsonReader(InputStreamReader(inputStream, "UTF-8"))
            reader.beginObject()

            while (reader.hasNext()) {
                val name = reader.nextName()
                if (name == "tracks") {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val item = readTrackItem(reader)
                        totalImported++

                        val matchResult = matchTrackCascade(item, existingTracks, matchedTrackIds)
                        if (matchResult != null) {
                            matchedCount++
                            when (matchResult.tier) {
                                1 -> tier1Count++
                                2 -> tier2Count++
                                3 -> tier3Count++
                            }

                            val matchedTrack = matchResult.track
                            matchedTrackIds.add(matchedTrack.id)

                            val updatedLiked = matchedTrack.isLiked || (item.isLiked == true)
                            if (!matchedTrack.isLiked && updatedLiked) {
                                likedUpdated++
                            }

                            val resolvedStyles = item.styles ?: buildList {
                                if (!item.genre.isNullOrBlank()) add(item.genre!!)
                                if (!item.subGenre.isNullOrBlank()) add(item.subGenre!!)
                            }.takeIf { it.isNotEmpty() }?.joinToString(", ")

                            val updatedTrack = matchedTrack.copy(
                                parentGenre = item.parentGenre?.takeIf { it.isNotBlank() } ?: matchedTrack.parentGenre,
                                genre = item.genre?.takeIf { it.isNotBlank() } ?: matchedTrack.genre,
                                subGenre = item.subGenre?.takeIf { it.isNotBlank() } ?: matchedTrack.subGenre,
                                styles = resolvedStyles?.takeIf { it.isNotBlank() } ?: matchedTrack.styles,
                                mood = item.mood?.takeIf { it.isNotBlank() } ?: matchedTrack.mood,
                                tags = item.tags?.takeIf { it.isNotBlank() } ?: matchedTrack.tags,
                                decade = item.decade?.takeIf { it.isNotBlank() } ?: matchedTrack.decade,
                                releaseYear = item.releaseYear?.takeIf { it in 1900..2100 } ?: matchedTrack.releaseYear,
                                tempo = item.tempo?.takeIf { it.isNotBlank() } ?: matchedTrack.tempo,
                                isLiked = updatedLiked,
                                isAiTagged = item.isAiTagged ?: matchedTrack.isAiTagged
                            )

                            tracksToUpdate.add(updatedTrack)

                            val idx = existingTracks.indexOfFirst { it.id == matchedTrack.id }
                            if (idx != -1) {
                                existingTracks[idx] = updatedTrack
                            }
                        }
                    }
                    reader.endArray()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()

            // Safe batch update to Room database (no DELETE CASCADE on playlists)
            if (tracksToUpdate.isNotEmpty()) {
                trackDao.updateAll(tracksToUpdate)
            }

            SyncResult(
                totalImported = totalImported,
                matchedCount = matchedCount,
                tier1Matches = tier1Count,
                tier2Matches = tier2Count,
                tier3Matches = tier3Count,
                unmatchedCount = totalImported - matchedCount,
                likedUpdatedCount = likedUpdated,
                isSuccess = true
            )
        } catch (e: Exception) {
            SyncResult(
                totalImported = totalImported,
                matchedCount = matchedCount,
                tier1Matches = tier1Count,
                tier2Matches = tier2Count,
                tier3Matches = tier3Count,
                unmatchedCount = totalImported - matchedCount,
                likedUpdatedCount = likedUpdated,
                isSuccess = false,
                errorMessage = e.message
            )
        }
    }

    private data class MatchCascadeResult(
        val track: TrackEntity,
        val tier: Int
    )

    /**
     * Resilient 3-tier matching cascade:
     * Tier 1: Relative path suffix match (strict path boundaries)
     * Tier 2: Normalized filename + duration match within 3 seconds
     * Tier 3: Title + Artist normalized match
     */
    private fun matchTrackCascade(
        item: MetadataTrackItem,
        existingTracks: List<TrackEntity>,
        matchedTrackIds: Set<Long> = emptySet()
    ): MatchCascadeResult? {
        val relPath = item.relativePath?.replace('\\', '/') ?: ""
        val itemFileName = item.fileName ?: relPath.substringAfterLast('/')

        val availableTracks = existingTracks.filter { it.id !in matchedTrackIds }

        // Tier 1: Relative path suffix match with proper path boundary verification
        if (relPath.isNotBlank()) {
            val normalizedRel = relPath.lowercase().trim().trimStart('/')
            val match = availableTracks.find { track ->
                val trackPath = track.filePath.replace('\\', '/').lowercase().trim()
                trackPath == normalizedRel ||
                        trackPath.endsWith("/$normalizedRel") ||
                        track.fileName.equals(normalizedRel, ignoreCase = true)
            }
            if (match != null) {
                return MatchCascadeResult(match, 1)
            }
        }

        // Tier 2: Normalized filename + duration match within 3s
        val normItemName = normalizeFilename(itemFileName)
        if (normItemName.isNotBlank()) {
            val match = availableTracks.find { track ->
                val normTrackName = normalizeFilename(track.fileName)
                val nameMatch = normTrackName == normItemName
                if (nameMatch) {
                    if (item.durationMs > 0 && track.durationMs > 0) {
                        abs(track.durationMs - item.durationMs) <= 3000
                    } else {
                        true
                    }
                } else {
                    false
                }
            }
            if (match != null) {
                return MatchCascadeResult(match, 2)
            }
        }

        // Tier 3: Title + Artist match
        val normTitle = normalizeText(item.title)
        val normArtist = normalizeText(item.artist)
        if (normTitle.isNotBlank() && normArtist.isNotBlank()) {
            val match = availableTracks.find { track ->
                normalizeText(track.title) == normTitle &&
                        normalizeText(track.artist) == normArtist
            }
            if (match != null) {
                return MatchCascadeResult(match, 3)
            }
        }

        return null
    }

    private fun normalizeFilename(name: String?): String {
        if (name.isNullOrBlank()) return ""
        val withoutExt = name.substringBeforeLast('.')
        return withoutExt.lowercase()
            .replace(Regex("^[0-9]+[\\s.\\-_]+"), "") // Remove track numbers
            .replace(Regex("[^a-z0-9]"), "")
            .trim()
    }

    private fun normalizeText(text: String?): String {
        if (text.isNullOrBlank()) return ""
        return text.lowercase()
            .replace(Regex("\\[.*?\\]|\\(.*?\\)"), "") // Remove bracketed tags e.g. (Official Audio)
            .replace(Regex("[^a-z0-9]"), "")
            .trim()
    }

    private fun readTrackItem(reader: JsonReader): MetadataTrackItem {
        val item = MetadataTrackItem()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "relative_path", "relativePath" -> item.relativePath = readStringSafe(reader)
                "file_name", "fileName" -> item.fileName = readStringSafe(reader)
                "title" -> item.title = readStringSafe(reader)
                "artist" -> item.artist = readStringSafe(reader)
                "album" -> item.album = readStringSafe(reader)
                "release_year", "releaseYear" -> item.releaseYear = readIntSafe(reader)
                "decade" -> item.decade = readStringSafe(reader)
                "parent_genre", "parentGenre" -> item.parentGenre = readStringSafe(reader)
                "genre" -> item.genre = readStringSafe(reader)
                "sub_genre", "subGenre" -> item.subGenre = readStringSafe(reader)
                "styles" -> item.styles = readStringOrArraySafe(reader)
                "mood" -> item.mood = readStringOrArraySafe(reader)
                "tags" -> item.tags = readStringOrArraySafe(reader)
                "tempo" -> item.tempo = readStringSafe(reader)
                "duration_ms", "durationMs" -> item.durationMs = readLongSafe(reader)
                "is_liked", "isLiked", "liked" -> item.isLiked = readBooleanSafe(reader)
                "ai_tagged", "aiTagged", "is_ai_tagged", "isAiTagged" -> item.isAiTagged = readBooleanSafe(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return item
    }

    private fun readStringOrArraySafe(reader: JsonReader): String? {
        return try {
            when (reader.peek()) {
                android.util.JsonToken.NULL -> {
                    reader.nextNull()
                    null
                }
                android.util.JsonToken.BEGIN_ARRAY -> {
                    val items = mutableListOf<String>()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val s = readStringSafe(reader)?.trim()
                        if (!s.isNullOrEmpty()) items.add(s)
                    }
                    reader.endArray()
                    items.takeIf { it.isNotEmpty() }?.joinToString(", ")
                }
                else -> readStringSafe(reader)
            }
        } catch (_: Exception) {
            try { reader.skipValue() } catch (_: Exception) {}
            null
        }
    }

    private fun readStringSafe(reader: JsonReader): String? {
        return try {
            val token = reader.peek()
            if (token == android.util.JsonToken.NULL) {
                reader.nextNull()
                null
            } else {
                reader.nextString()
            }
        } catch (_: Exception) {
            reader.skipValue()
            null
        }
    }

    private fun readIntSafe(reader: JsonReader): Int? {
        return try {
            val token = reader.peek()
            if (token == android.util.JsonToken.NULL) {
                reader.nextNull()
                null
            } else {
                reader.nextInt()
            }
        } catch (_: Exception) {
            reader.skipValue()
            null
        }
    }

    private fun readLongSafe(reader: JsonReader): Long {
        return try {
            val token = reader.peek()
            if (token == android.util.JsonToken.NULL) {
                reader.nextNull()
                0L
            } else {
                reader.nextLong()
            }
        } catch (_: Exception) {
            reader.skipValue()
            0L
        }
    }

    private fun readBooleanSafe(reader: JsonReader): Boolean? {
        return try {
            val token = reader.peek()
            when (token) {
                android.util.JsonToken.BOOLEAN -> reader.nextBoolean()
                android.util.JsonToken.NUMBER -> reader.nextInt() != 0
                android.util.JsonToken.NULL -> {
                    reader.nextNull()
                    null
                }
                else -> {
                    val s = reader.nextString()
                    s.equals("true", ignoreCase = true) || s == "1"
                }
            }
        } catch (_: Exception) {
            reader.skipValue()
            null
        }
    }

    /**
     * Exports all liked tracks to an OutputStream formatted as JSON.
     */
    suspend fun exportLikesToStream(outputStream: OutputStream): Int = withContext(Dispatchers.IO) {
        val likedTracks = trackDao.getLikedTracks()
        val writer = JsonWriter(OutputStreamWriter(outputStream, "UTF-8"))
        writer.setIndent("  ")

        writer.beginObject()
        writer.name("version").value("1.0")
        writer.name("exported_at").value(java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date()))
        writer.name("count").value(likedTracks.size.toLong())
        writer.name("likes")

        writer.beginArray()
        for (track in likedTracks) {
            writer.beginObject()
            writer.name("file_name").value(track.fileName)
            writer.name("title").value(track.title)
            writer.name("artist").value(track.artist)
            writer.name("album").value(track.album)
            writer.name("relative_path").value(track.fileName)
            writer.name("duration_ms").value(track.durationMs)
            writer.name("is_liked").value(true)
            writer.endObject()
        }
        writer.endArray()

        writer.endObject()
        writer.flush()

        likedTracks.size
    }

    /**
     * Imports likes from JSON into Room DB, using the 3-tier cascade to find matching tracks.
     */
    suspend fun importLikesFromStream(inputStream: InputStream): SyncResult = withContext(Dispatchers.IO) {
        val existingTracks = trackDao.getAllTracks().toMutableList()
        if (existingTracks.isEmpty()) {
            return@withContext SyncResult(
                isSuccess = false,
                errorMessage = "Room database is empty. Please scan audio first."
            )
        }

        var totalLikes = 0
        var matchedLikes = 0
        val tracksToUpdate = mutableListOf<TrackEntity>()
        val matchedTrackIds = mutableSetOf<Long>()

        try {
            val reader = JsonReader(InputStreamReader(inputStream, "UTF-8"))
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                if (name == "likes" || name == "tracks") {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val item = readTrackItem(reader)
                        totalLikes++
                        val match = matchTrackCascade(item, existingTracks, matchedTrackIds)
                        if (match != null) {
                            matchedLikes++
                            val target = match.track
                            matchedTrackIds.add(target.id)
                            val desiredLike = item.isLiked ?: true
                            if (target.isLiked != desiredLike) {
                                val updated = target.copy(isLiked = desiredLike)
                                tracksToUpdate.add(updated)
                                val idx = existingTracks.indexOfFirst { it.id == target.id }
                                if (idx != -1) {
                                    existingTracks[idx] = updated
                                }
                            }
                        }
                    }
                    reader.endArray()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()

            if (tracksToUpdate.isNotEmpty()) {
                trackDao.updateAll(tracksToUpdate)
            }

            SyncResult(
                totalImported = totalLikes,
                matchedCount = matchedLikes,
                likedUpdatedCount = tracksToUpdate.size,
                isSuccess = true
            )
        } catch (e: Exception) {
            SyncResult(
                totalImported = totalLikes,
                matchedCount = matchedLikes,
                likedUpdatedCount = tracksToUpdate.size,
                isSuccess = false,
                errorMessage = e.message
            )
        }
    }
}

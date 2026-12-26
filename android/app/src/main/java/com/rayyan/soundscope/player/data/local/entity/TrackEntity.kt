package com.rayyan.soundscope.player.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["filePath"], unique = true),
        Index(value = ["mediaStoreId"]),
        Index(value = ["parentGenre"]),
        Index(value = ["genre"]),
        Index(value = ["decade"]),
        Index(value = ["isLiked"]),
        Index(value = ["title"]),
        Index(value = ["artist"])
    ]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val mediaStoreId: Long,
    val filePath: String,
    val contentUriString: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val releaseYear: Int? = null,
    val decade: String? = null,
    val parentGenre: String? = null,
    val genre: String? = null,
    val subGenre: String? = null,
    val styles: String? = null,
    val mood: String? = null,
    val tags: String? = null,
    val tempo: String? = null,
    val durationMs: Long = 0L,
    val bitrate: Int = 0,
    val hasCover: Boolean = false,
    val coverUriString: String? = null,
    val isLiked: Boolean = false,
    val isAiTagged: Boolean = false,
    val hasLyrics: Boolean = false,
    val lyricsOffsetMs: Int = 0,
    val playCount: Int = 0,
    val lastPlayedAt: Long? = null,
    val dateAdded: Long = System.currentTimeMillis()
) {
    fun stylesList(): List<String> {
        val raw = if (!styles.isNullOrBlank()) {
            styles.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            buildList {
                if (!genre.isNullOrBlank()) add(genre.trim())
                if (!subGenre.isNullOrBlank()) {
                    subGenre.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
                }
            }
        }
        return raw.distinctBy { it.lowercase() }
    }

    fun moodList(): List<String> {
        if (mood.isNullOrBlank()) return emptyList()
        return mood.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    }

    fun tagsList(): List<String> {
        if (tags.isNullOrBlank()) return emptyList()
        return tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    }

    /** Uppercase audio container/codec extension (e.g. "FLAC", "MP3", "M4A"), or empty string if unknown. */
    fun fileExtensionLabel(): String {
        val source = fileName.ifBlank { filePath }
        val dot = source.lastIndexOf('.')
        if (dot <= 0 || dot >= source.lastIndex) return ""
        val ext = source.substring(dot + 1).trim()
        return if (ext.length in 2..6 && ext.all { it.isLetterOrDigit() }) ext.uppercase() else ""
    }

    /** Human-readable bitrate label (e.g. "320 kbps"), or null when unavailable. */
    fun formattedBitrate(): String? = if (bitrate > 0) "$bitrate kbps" else null

    /** Compact audio spec label for Now Playing & Track Inspector (e.g. "FLAC · 940 kbps" or "320 kbps"). */
    fun audioSpecBadge(): String? {
        val ext = fileExtensionLabel()
        val br = formattedBitrate()
        return when {
            ext.isNotEmpty() && br != null -> "$ext · $br"
            br != null -> br
            ext.isNotEmpty() -> ext
            else -> null
        }
    }
}

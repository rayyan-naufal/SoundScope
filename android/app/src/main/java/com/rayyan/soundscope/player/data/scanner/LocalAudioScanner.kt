package com.rayyan.soundscope.player.data.scanner

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.taxonomy.GenreTaxonomy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

data class ScanProgress(
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val currentFileName: String = "",
    val isCompleted: Boolean = false
)

data class DeviceAudioFolder(
    val folderPath: String,
    val folderName: String,
    val trackCount: Int
)

class LocalAudioScanner(val context: Context) {

    fun discoverAudioFolders(): List<DeviceAudioFolder> {
        val contentResolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(MediaStore.Audio.Media.DATA)
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 10000"

        val counts = mutableMapOf<String, Int>()
        contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            if (dataCol != -1) {
                while (c.moveToNext()) {
                    val path = c.getString(dataCol) ?: continue
                    val parentPath = normalizeFolderPath(File(path).parent)
                    if (parentPath.isNotEmpty()) {
                        counts[parentPath] = (counts[parentPath] ?: 0) + 1
                    }
                }
            }
        }

        return counts.entries
            .map { (folderPath, trackCount) ->
                DeviceAudioFolder(
                    folderPath = folderPath,
                    folderName = File(folderPath).name.ifBlank { folderPath },
                    trackCount = trackCount
                )
            }
            .sortedWith(
                compareByDescending<DeviceAudioFolder> { it.trackCount }
                    .thenBy { it.folderName.lowercase() }
            )
    }

    fun scanDeviceAudio(
        includedFolders: Set<String> = emptySet(),
        existingPaths: Set<String> = emptySet(),
        onBatchReady: (suspend (List<TrackEntity>) -> Unit)? = null,
        onScanSeenPaths: (suspend (Set<String>) -> Unit)? = null
    ): Flow<ScanProgress> = flow {
        val tracksToInsert = mutableListOf<TrackEntity>()
        val contentResolver = context.contentResolver
        val normalizedIncluded = if (includedFolders.isNotEmpty()) {
            includedFolders.map { normalizeFolderPath(it) }.filter { it.isNotEmpty() }.toSet()
        } else {
            emptySet()
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED
        )

        // Only scan actual music files, duration > 10 seconds to exclude ringtones/UI sounds
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 10000"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        val cursor = contentResolver.query(
            collection,
            projection,
            selection,
            null,
            sortOrder
        )

        var total = cursor?.count ?: 0
        emit(ScanProgress(scannedCount = 0, totalCount = total, isCompleted = false))

        var count = 0
        val allSeenPaths = if (onScanSeenPaths != null) HashSet<String>(total.coerceAtLeast(16)) else null
        val mmr = MediaMetadataRetriever()

        try {
            cursor?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Audio.Media._ID)
                val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                val nameCol = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val yearCol = c.getColumnIndex(MediaStore.Audio.Media.YEAR)
                val dateAddedCol = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)

                if (idCol == -1 || dataCol == -1) return@use

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val path = c.getString(dataCol) ?: ""
                    if (path.isNotEmpty()) {
                        allSeenPaths?.add(path)
                    }
                    val file = File(path)

                    if (normalizedIncluded.isNotEmpty()) {
                        val parentFolder = normalizeFolderPath(file.parent)
                        if (parentFolder !in normalizedIncluded) {
                            total = (total - 1).coerceAtLeast(count)
                            continue
                        }
                    }

                    val fileName = (if (nameCol != -1) c.getString(nameCol) else null) ?: file.name

                    if (existingPaths.isNotEmpty() && path in existingPaths) {
                        count++
                        if (count % 50 == 0 || count == total) {
                            emit(
                                ScanProgress(
                                    scannedCount = count,
                                    totalCount = total,
                                    currentFileName = fileName,
                                    isCompleted = false
                                )
                            )
                        }
                        continue
                    }

                    var title = (if (titleCol != -1) c.getString(titleCol) else null) ?: ""
                    var artist = (if (artistCol != -1) c.getString(artistCol) else null) ?: ""
                    val rawAlbum = (if (albumCol != -1) c.getString(albumCol) else null) ?: ""
                    val album = if (rawAlbum.isBlank() || rawAlbum.equals("<unknown>", ignoreCase = true)) {
                        "Unknown Album"
                    } else {
                        rawAlbum
                    }
                    val albumId = if (albumIdCol != -1) c.getLong(albumIdCol) else 0L
                    val duration = if (durationCol != -1) c.getLong(durationCol).coerceAtLeast(0L) else 0L
                    var year = if (yearCol != -1) c.getInt(yearCol) else 0
                    val dateAddedSec = if (dateAddedCol != -1) c.getLong(dateAddedCol) else 0L
                    val dateAddedMs = if (dateAddedSec > 0L) dateAddedSec * 1000L else System.currentTimeMillis()

                    // Fallback clean parsing if title/artist are missing or unknown
                    if (title.isBlank() || title.equals("<unknown>", ignoreCase = true)) {
                        val parsed = parseFilenameFallback(fileName)
                        title = parsed.first
                        if (artist.isBlank() || artist.equals("<unknown>", ignoreCase = true)) {
                            artist = parsed.second
                        }
                    }
                    if (artist.isBlank() || artist.equals("<unknown>", ignoreCase = true)) {
                        artist = "Unknown Artist"
                    }

                    // Audio URI
                    val contentUri = ContentUris.withAppendedId(collection, id)

                    // Album Art URI (only when albumId is valid > 0)
                    val hasEmbeddedCover = albumId > 0L
                    val artworkUriString = if (hasEmbeddedCover) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"),
                            albumId
                        ).toString()
                    } else {
                        null
                    }

                    // Deep tag extraction via MediaMetadataRetriever
                    var rawGenre: String? = null
                    var bitrateKbps = 0

                    try {
                        mmr.setDataSource(context, contentUri)
                        rawGenre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)

                        val rawBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
                        if (rawBps != null && rawBps > 0) {
                            bitrateKbps = rawBps / 1000
                        }

                        if (year <= 0) {
                            val yearStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                                ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                            year = parseYear(yearStr)
                        }
                    } catch (_: Exception) {
                        // Ignore unreadable audio header
                    }

                    // Parse extra ID3 tags (TBPM, TXXX:TEMPO, TXXX:SUBGENRE, TXXX:PARENT_GENRE) if available
                    val extraTags = parseExtraAudioTags(contentUri, file)

                    // Resolve Genre Hierarchy
                    val genreSource = extraTags.genre ?: rawGenre
                    val (resolvedParent, resolvedGenre, resolvedSub) = GenreTaxonomy.resolveHierarchy(genreSource)

                    val finalParentGenre = extraTags.parentGenre ?: resolvedParent
                    val finalGenre = resolvedGenre
                    val finalSubGenre = extraTags.subGenre ?: resolvedSub
                    val finalTempo = extraTags.tempo
                    val decade = GenreTaxonomy.computeDecade(if (year > 0) year else null)
                    val hasSidecarLrc = try {
                        val parentDir = file.parentFile
                        parentDir != null && (
                            File(parentDir, "${file.nameWithoutExtension}.lrc").isFile ||
                                File(parentDir, "${file.nameWithoutExtension}.LRC").isFile
                            )
                    } catch (_: Exception) {
                        false
                    }

                    val track = TrackEntity(
                        mediaStoreId = id,
                        filePath = path,
                        contentUriString = contentUri.toString(),
                        fileName = fileName,
                        title = title.trim(),
                        artist = artist.trim(),
                        album = album.trim(),
                        albumId = albumId,
                        releaseYear = if (year > 0) year else null,
                        decade = decade,
                        parentGenre = finalParentGenre,
                        genre = finalGenre?.trim(),
                        subGenre = finalSubGenre?.trim(),
                        tempo = finalTempo,
                        durationMs = duration,
                        bitrate = bitrateKbps,
                        hasCover = hasEmbeddedCover,
                        coverUriString = artworkUriString,
                        hasLyrics = extraTags.hasLyrics || hasSidecarLrc,
                        dateAdded = dateAddedMs
                    )

                    tracksToInsert.add(track)
                    count++

                    // Batch dispatch to Room
                    if (tracksToInsert.size >= 250) {
                        onBatchReady?.invoke(tracksToInsert.toList())
                        tracksToInsert.clear()
                    }

                    if (count % 50 == 0 || count == total) {
                        emit(
                            ScanProgress(
                                scannedCount = count,
                                totalCount = total,
                                currentFileName = fileName,
                                isCompleted = false
                            )
                        )
                    }
                }
            }

            // Flush remaining tracks
            if (tracksToInsert.isNotEmpty()) {
                onBatchReady?.invoke(tracksToInsert.toList())
                tracksToInsert.clear()
            }

            if (cursor != null && allSeenPaths != null) {
                onScanSeenPaths?.invoke(allSeenPaths)
            }
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {}
        }

        emit(
            ScanProgress(
                scannedCount = count,
                totalCount = total,
                currentFileName = "",
                isCompleted = true
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun parseFilenameFallback(fileName: String): Pair<String, String> {
        val nameWithoutExt = fileName.substringBeforeLast(".")
        val cleanName = nameWithoutExt.replace(Regex("^\\d{1,3}[\\s.\\-_]+"), "").trim()

        return if (cleanName.contains(" - ")) {
            val parts = cleanName.split(" - ", limit = 2)
            val artistPart = parts[0].trim()
            val titlePart = parts[1].trim()
            Pair(titlePart, artistPart)
        } else {
            Pair(cleanName, "Unknown Artist")
        }
    }

    private fun parseYear(yearStr: String?): Int {
        if (yearStr.isNullOrBlank()) return 0
        val match = Regex("\\b(19\\d{2}|20\\d{2})\\b").find(yearStr)
        return match?.value?.toIntOrNull() ?: 0
    }

    internal data class ExtraTags(
        val tempo: String? = null,
        val subGenre: String? = null,
        val parentGenre: String? = null,
        val genre: String? = null,
        val hasLyrics: Boolean = false
    )

    private fun parseExtraAudioTags(contentUri: Uri, file: File? = null): ExtraTags {
        return try {
            val inputStream = try {
                context.contentResolver.openInputStream(contentUri)
            } catch (_: Exception) {
                null
            } ?: if (file != null && file.exists() && file.canRead() && file.length() >= 128) {
                try {
                    java.io.FileInputStream(file)
                } catch (_: Exception) {
                    null
                }
            } else null

            inputStream?.use { fis -> parseId3v2Stream(fis) } ?: ExtraTags()
        } catch (_: Exception) {
            ExtraTags()
        }
    }

    companion object {
        private const val MAX_TEXT_FRAME_BYTES = 262_144 // 256 KB guard for text/USLT frames
        private const val SKIP_BUFFER_BYTES = 8192

        internal fun normalizeFolderPath(path: String?): String {
            if (path.isNullOrBlank()) return ""
            val trimmed = path.trimEnd('/', '\\')
            return if (trimmed.isEmpty() && path.isNotEmpty()) path.substring(0, 1) else trimmed
        }

        private fun readFully(input: java.io.InputStream, dest: ByteArray, count: Int): Boolean {
            var offset = 0
            while (offset < count) {
                val read = input.read(dest, offset, count - offset)
                if (read <= 0) return false
                offset += read
            }
            return true
        }

        private fun skipFully(input: java.io.InputStream, count: Long): Boolean {
            var remaining = count
            val scratch = ByteArray(SKIP_BUFFER_BYTES)
            while (remaining > 0L) {
                val skipped = input.skip(remaining)
                if (skipped > 0L) {
                    remaining -= skipped
                } else {
                    val toRead = minOf(remaining, SKIP_BUFFER_BYTES.toLong()).toInt()
                    val read = input.read(scratch, 0, toRead)
                    if (read <= 0) return false
                    remaining -= read.toLong()
                }
            }
            return true
        }

        private fun decodeSynchsafe(b0: Byte, b1: Byte, b2: Byte, b3: Byte): Int {
            return ((b0.toInt() and 0x7F) shl 21) or
                ((b1.toInt() and 0x7F) shl 14) or
                ((b2.toInt() and 0x7F) shl 7) or
                (b3.toInt() and 0x7F)
        }

        private fun decodeBigEndian32(b0: Byte, b1: Byte, b2: Byte, b3: Byte): Int {
            return ((b0.toInt() and 0xFF) shl 24) or
                ((b1.toInt() and 0xFF) shl 16) or
                ((b2.toInt() and 0xFF) shl 8) or
                (b3.toInt() and 0xFF)
        }

        /**
         * Streaming ID3v2.3/v2.4 parser with no 64 KB cap.
         * Safely skips APIC and other binary frame payloads without loading images into RAM
         * so TBPM, TXXX, TCON, and USLT frames placed after large cover art are still read.
         */
        internal fun parseId3v2Stream(fis: java.io.InputStream): ExtraTags {
            var rawTempo: String? = null
            var parsedBpm: Double? = null
            var subGenre: String? = null
            var parentGenre: String? = null
            var genre: String? = null
            var hasLyrics = false

            val header = ByteArray(10)
            if (!readFully(fis, header, 10)) return ExtraTags()
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                return ExtraTags()
            }

            val majorVersion = header[3].toInt() and 0xFF
            if (majorVersion !in 3..4) return ExtraTags()
            val flags = header[5].toInt() and 0xFF
            var remaining = decodeSynchsafe(header[6], header[7], header[8], header[9]).toLong()
            if (remaining <= 0L) return ExtraTags()

            // Skip ID3v2 extended header if flag bit 6 (0x40) is set
            if ((flags and 0x40) != 0 && remaining >= 4L) {
                val extBuf = ByteArray(4)
                if (!readFully(fis, extBuf, 4)) return ExtraTags()
                remaining -= 4L
                val extSize = if (majorVersion >= 4) {
                    (decodeSynchsafe(extBuf[0], extBuf[1], extBuf[2], extBuf[3]) - 4).coerceAtLeast(0)
                } else {
                    decodeBigEndian32(extBuf[0], extBuf[1], extBuf[2], extBuf[3]).coerceAtLeast(0)
                }.toLong()
                if (extSize > remaining || !skipFully(fis, extSize)) return ExtraTags()
                remaining -= extSize
            }

            val frameHeader = ByteArray(10)
            while (remaining >= 10L) {
                if (!readFully(fis, frameHeader, 10)) break
                remaining -= 10L

                if (frameHeader[0].toInt() == 0) {
                    // Reached ID3 padding
                    break
                }

                val frameId = String(frameHeader, 0, 4, Charsets.US_ASCII)
                if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

                val frameSize = if (majorVersion >= 4) {
                    decodeSynchsafe(frameHeader[4], frameHeader[5], frameHeader[6], frameHeader[7])
                } else {
                    decodeBigEndian32(frameHeader[4], frameHeader[5], frameHeader[6], frameHeader[7])
                }
                if (frameSize <= 0 || frameSize.toLong() > remaining) break
                remaining -= frameSize.toLong()

                val wantsFrame = frameId == "TBPM" || frameId == "TXXX" || frameId == "TCON" || frameId == "USLT"
                if (!wantsFrame || frameSize > MAX_TEXT_FRAME_BYTES) {
                    // Stream-skip APIC cover art and irrelevant/oversized payloads without RAM allocation
                    if (!skipFully(fis, frameSize.toLong())) break
                    continue
                }

                val payload = ByteArray(frameSize)
                if (!readFully(fis, payload, frameSize)) break

                // ID3v2.4 Data Length Indicator flag (frameHeader[9] bit 0): skip 4-byte length prefix
                val hasDli = majorVersion >= 4 && ((frameHeader[9].toInt() and 0x01) != 0) && frameSize > 4
                val pOffset = if (hasDli) 4 else 0
                val pLen = frameSize - pOffset

                when (frameId) {
                    "TBPM" -> {
                        val text = readId3StringStatic(payload, pOffset, pLen)
                        val bpm = RE_TBPM_NUMBER.find(text)?.groupValues?.get(1)?.toDoubleOrNull()
                        if (bpm != null && bpm.isFinite() && bpm > 0.0 && bpm < 300.0) {
                            parsedBpm = bpm
                        }
                    }
                    "TXXX" -> {
                        val pair = readTxxxFrameStatic(payload, pOffset, pLen)
                        if (pair != null) {
                            val (desc, value) = pair
                            when (desc.uppercase()) {
                                "TEMPO", "PACE" -> if (rawTempo == null && value.isNotBlank()) rawTempo = value
                                "SUBGENRE", "SUB_GENRE" -> if (subGenre == null && value.isNotBlank()) subGenre = value
                                "PARENT_GENRE" -> if (parentGenre == null && value.isNotBlank()) parentGenre = value
                                "GENRE" -> if (genre == null && value.isNotBlank()) genre = value
                            }
                        }
                    }
                    "TCON" -> {
                        if (genre == null) {
                            genre = GenreTaxonomy.cleanGenre(readId3StringStatic(payload, pOffset, pLen))
                        }
                    }
                    "USLT" -> {
                        if (!hasLyrics && hasUsltTextStatic(payload, pOffset, pLen)) {
                            hasLyrics = true
                        }
                    }
                }
            }

            // Validate TXXX:TEMPO against TBPM and taxonomy rules (e.g. Doom Metal, BPM bucket mismatch)
            val validatedTempo = if (rawTempo != null || parsedBpm != null) {
                val effectiveExisting = if (parsedBpm != null && rawTempo != null && !rawTempo.contains("bpm", ignoreCase = true)) {
                    null
                } else {
                    rawTempo
                }
                GenreTaxonomy.inferTempo(
                    genreStr = listOfNotNull(genre, subGenre).joinToString(" ").ifBlank { null },
                    parentGenreStr = parentGenre,
                    bpm = parsedBpm,
                    existingTempo = effectiveExisting
                )
            } else {
                null
            }

            return ExtraTags(
                tempo = validatedTempo,
                subGenre = subGenre,
                parentGenre = parentGenre,
                genre = genre,
                hasLyrics = hasLyrics
            )
        }

        private val RE_TBPM_NUMBER = Regex("(\\d+(?:\\.\\d+)?)")

        private fun cleanId3Text(raw: String): String {
            return raw.trim { it.isWhitespace() || it == '\u0000' || it == '\uFEFF' }
        }

        private fun readId3StringStatic(buffer: ByteArray, offset: Int, length: Int): String {
            if (length <= 1) return ""
            val encoding = buffer[offset].toInt() and 0xFF
            val textBytes = buffer.copyOfRange(offset + 1, offset + length)
            val charset = when (encoding) {
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> Charsets.ISO_8859_1
            }
            return cleanId3Text(String(textBytes, charset))
        }

        private fun readTxxxFrameStatic(buffer: ByteArray, offset: Int, length: Int): Pair<String, String>? {
            if (length <= 2) return null
            val encoding = buffer[offset].toInt() and 0xFF
            val textBytes = buffer.copyOfRange(offset + 1, offset + length)
            val charset = when (encoding) {
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> Charsets.ISO_8859_1
            }
            val fullText = String(textBytes, charset)
            val sepIdx = fullText.indexOf('\u0000')
            if (sepIdx < 0) return null
            // Clean UTF-16 secondary BOM (\uFEFF) that Java's UTF_16 decoder leaves after null separator
            val desc = cleanId3Text(fullText.substring(0, sepIdx))
            val value = cleanId3Text(fullText.substring(sepIdx + 1))
            return Pair(desc, value)
        }

        private fun hasUsltTextStatic(buffer: ByteArray, offset: Int, length: Int): Boolean {
            if (length <= 5) return false
            val encoding = buffer[offset].toInt() and 0xFF
            val start = offset + 4
            val end = offset + length
            val isUtf16 = encoding == 1 || encoding == 2
            val textStart = if (isUtf16) {
                var idx = start
                while (idx + 1 < end) {
                    if (buffer[idx].toInt() == 0 && buffer[idx + 1].toInt() == 0) {
                        idx += 2
                        break
                    }
                    idx += 2
                }
                idx
            } else {
                var idx = start
                while (idx < end) {
                    if (buffer[idx].toInt() == 0) {
                        idx += 1
                        break
                    }
                    idx++
                }
                idx
            }
            if (textStart >= end) return false
            val charset = when (encoding) {
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> Charsets.ISO_8859_1
            }
            return cleanId3Text(String(buffer, textStart, end - textStart, charset)).isNotEmpty()
        }
    }
}

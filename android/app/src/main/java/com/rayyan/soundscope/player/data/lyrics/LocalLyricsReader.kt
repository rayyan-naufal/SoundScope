package com.rayyan.soundscope.player.data.lyrics

import android.content.Context
import android.net.Uri
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * Reads local lyrics directly from disk:
 * 1. Sidecar `.lrc` file next to the audio file.
 * 2. Embedded ID3v2.3 / ID3v2.4 `USLT` frame inside the audio file.
 */
class LocalLyricsReader(private val context: Context) {

    suspend fun readLocalLyrics(track: TrackEntity): OnlineLyricsResult? = withContext(Dispatchers.IO) {
        val rawText = readSidecarLrc(track.filePath) ?: readEmbeddedUslt(track) ?: return@withContext null
        val cleaned = LrcParser.stripBom(rawText)
        if (cleaned.isBlank()) return@withContext null

        val parsed = LrcParser.parse(cleaned)
        return@withContext if (parsed.synced && parsed.baseLines.isNotEmpty()) {
            OnlineLyricsResult(
                provider = LyricsProvider.LOCAL,
                candidateId = "local",
                hasLyrics = true,
                synced = true,
                baseOffsetMs = parsed.baseOffsetMs,
                cleanRawLrc = parsed.cleanRawLrc,
                baseLines = parsed.baseLines,
                plain = parsed.baseLines.joinToString("\n") { it.text }
            )
        } else {
            val plain = cleaned.trim()
            if (plain.isNotEmpty()) {
                OnlineLyricsResult(
                    provider = LyricsProvider.LOCAL,
                    candidateId = "local",
                    hasLyrics = true,
                    synced = false,
                    baseOffsetMs = 0,
                    cleanRawLrc = "",
                    baseLines = emptyList(),
                    plain = plain
                )
            } else {
                null
            }
        }
    }

    private fun readSidecarLrc(filePath: String): String? {
        if (filePath.isBlank()) return null
        return try {
            val audioFile = File(filePath)
            val parent = audioFile.parentFile ?: return null
            val lrcFile = File(parent, "${audioFile.nameWithoutExtension}.lrc").takeIf { it.isFile && it.canRead() }
                ?: File(parent, "${audioFile.nameWithoutExtension}.LRC").takeIf { it.isFile && it.canRead() }
                ?: return null
            val len = lrcFile.length()
            if (len <= 0L || len > MAX_USLT_FRAME_BYTES) return null
            val text = lrcFile.readText(Charsets.UTF_8)
            LrcParser.stripBom(text).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun readEmbeddedUslt(track: TrackEntity): String? {
        val stream: InputStream? = try {
            if (track.contentUriString.isNotBlank()) {
                context.contentResolver.openInputStream(Uri.parse(track.contentUriString))
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } ?: try {
            val file = File(track.filePath)
            if (file.isFile && file.canRead()) FileInputStream(file) else null
        } catch (_: Exception) {
            null
        }

        return stream?.use { extractUsltTextFromStream(it) }
    }

    companion object {
        private const val MAX_USLT_FRAME_BYTES = 524_288 // 512 KB guard
        private const val SKIP_BUFFER_BYTES = 8192

        fun extractUsltTextFromStream(stream: InputStream): String? {
            val header = ByteArray(10)
            if (!readFully(stream, header, 10)) return null
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                return null
            }

            val majorVersion = header[3].toInt() and 0xFF
            if (majorVersion !in 3..4) return null
            val flags = header[5].toInt() and 0xFF
            var remaining = decodeSynchsafe(header[6], header[7], header[8], header[9]).toLong()
            if (remaining <= 0L) return null

            // Skip ID3v2 extended header if present
            if ((flags and 0x40) != 0 && remaining >= 4L) {
                val extBuf = ByteArray(4)
                if (!readFully(stream, extBuf, 4)) return null
                remaining -= 4L
                val extSize = if (majorVersion >= 4) {
                    (decodeSynchsafe(extBuf[0], extBuf[1], extBuf[2], extBuf[3]) - 4).coerceAtLeast(0)
                } else {
                    decodeBigEndian32(extBuf[0], extBuf[1], extBuf[2], extBuf[3]).coerceAtLeast(0)
                }.toLong()
                if (extSize > remaining || !skipFully(stream, extSize)) return null
                remaining -= extSize
            }

            val frameHeader = ByteArray(10)
            while (remaining >= 10L) {
                if (!readFully(stream, frameHeader, 10)) break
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

                if (frameId != "USLT" || frameSize > MAX_USLT_FRAME_BYTES) {
                    if (!skipFully(stream, frameSize.toLong())) break
                    continue
                }

                val payload = ByteArray(frameSize)
                if (!readFully(stream, payload, frameSize)) break

                // ID3v2.4 Data Length Indicator flag (frameHeader[9] bit 0): skip leading 4-byte length
                val hasDataLenIndicator = majorVersion >= 4 && ((frameHeader[9].toInt() and 0x01) != 0)
                val effectivePayload = if (hasDataLenIndicator && payload.size > 4) {
                    payload.copyOfRange(4, payload.size)
                } else {
                    payload
                }

                val decoded = decodeUsltPayload(effectivePayload)
                if (!decoded.isNullOrBlank()) {
                    return decoded
                }
            }
            return null
        }

        private fun decodeUsltPayload(buffer: ByteArray): String? {
            if (buffer.size <= 5) return null
            val encoding = buffer[0].toInt() and 0xFF
            // Skip 1-byte encoding + 3-byte language code
            val start = 4
            val end = buffer.size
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
            if (textStart >= end) return null

            val charset = when (encoding) {
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> Charsets.ISO_8859_1
            }
            return String(buffer, textStart, end - textStart, charset)
                .trim { it.isWhitespace() || it == '\u0000' || it == '\uFEFF' }
                .takeIf { it.isNotEmpty() }
        }

        private fun readFully(input: InputStream, dest: ByteArray, count: Int): Boolean {
            var offset = 0
            while (offset < count) {
                val read = input.read(dest, offset, count - offset)
                if (read <= 0) return false
                offset += read
            }
            return true
        }

        private fun skipFully(input: InputStream, count: Long): Boolean {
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
    }
}

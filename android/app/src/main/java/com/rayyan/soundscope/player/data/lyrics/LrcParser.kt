package com.rayyan.soundscope.player.data.lyrics

import java.util.Locale
import kotlin.math.roundToLong

data class LyricsLine(
    val timeMs: Long?,
    val text: String
)

data class ParsedLyrics(
    val synced: Boolean,
    val baseOffsetMs: Int,
    val cleanRawLrc: String,
    val baseLines: List<LyricsLine>,
    val plain: String
)

/**
 * Pure Kotlin LRC parser matching `src/lyrics.rs` + `static/js/ui/lyrics-helpers.js`.
 *
 * Key properties:
 * - Strips leading UTF-8 BOM (`\uFEFF`) and mojibake BOM (`ï»¿`).
 * - Lifts embedded `[offset:±ms]` cleanly into `baseOffsetMs` (last tag wins).
 * - Keeps `baseLines` unshifted so nudging offset is lossless and immune to 0.0s clamping.
 * - Supports multi-timestamp lines (`[00:10.00][01:02.25]Chorus`).
 * - Falls back cleanly to plain lines when no timestamps are present.
 */
object LrcParser {

    const val MIN_OFFSET_MS = -30_000
    const val MAX_OFFSET_MS = 30_000

    private val RE_LRC_TS = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val RE_INLINE_WORD_TS = Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>")
    private val RE_LRC_META = Regex(
        "^\\s*\\[(ar|ti|al|by|re|ve|length|tool|au|id|total|sign|hash):.*\\]\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val RE_LRC_OFFSET = Regex(
        "^\\s*\\[offset:\\s*([+-]?\\d+)\\s*\\]\\s*$",
        RegexOption.IGNORE_CASE
    )

    fun stripBom(raw: String): String {
        var s = raw.trimStart()
        while (true) {
            s = when {
                s.startsWith('\uFEFF') -> s.substring(1).trimStart()
                s.startsWith("ï»¿") -> s.substring(3).trimStart()
                else -> return s
            }
        }
    }

    fun stripBomAndTrim(raw: String): String {
        return stripBom(raw).trim()
    }

    fun extractAndStripOffset(raw: String): Pair<Int, String> {
        val normalized = stripBom(raw)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        var existingMs = 0
        val kept = mutableListOf<String>()
        for (line in normalized.split('\n')) {
            val match = RE_LRC_OFFSET.matchEntire(line)
            if (match != null) {
                match.groupValues[1].toIntOrNull()?.let { existingMs = it }
                continue
            }
            kept.add(line)
        }
        return existingMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS) to kept.joinToString("\n").trim()
    }

    fun parse(raw: String): ParsedLyrics {
        val (baseOffsetMs, cleanRaw) = extractAndStripOffset(raw)
        if (cleanRaw.isEmpty()) {
            return ParsedLyrics(
                synced = false,
                baseOffsetMs = 0,
                cleanRawLrc = "",
                baseLines = emptyList(),
                plain = ""
            )
        }

        val syncedLines = mutableListOf<LyricsLine>()
        for (rawLine in cleanRaw.split('\n')) {
            if (RE_LRC_META.matches(rawLine)) {
                continue
            }
            val matches = RE_LRC_TS.findAll(rawLine).toList()
            if (matches.isEmpty()) {
                continue
            }
            val textOnly = RE_INLINE_WORD_TS.replace(RE_LRC_TS.replace(rawLine, ""), "").trim()
            for (m in matches) {
                val mins = m.groupValues[1].toLongOrNull() ?: 0L
                val secs = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val fracMs = when (fracStr.length) {
                    0 -> 0L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    else -> {
                        val n = fracStr.take(3).toDoubleOrNull() ?: 0.0
                        n.roundToLong()
                    }
                }
                val timeMs = (mins * 60_000L + secs * 1_000L + fracMs).coerceAtLeast(0L)
                syncedLines.add(LyricsLine(timeMs = timeMs, text = textOnly))
            }
        }

        if (syncedLines.isNotEmpty()) {
            syncedLines.sortBy { it.timeMs ?: 0L }
            val plain = syncedLines
                .map { it.text }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            return ParsedLyrics(
                synced = true,
                baseOffsetMs = baseOffsetMs,
                cleanRawLrc = cleanRaw,
                baseLines = syncedLines,
                plain = plain
            )
        }

        val plainLines = cleanRaw.split('\n').map { LyricsLine(timeMs = null, text = it.trimEnd()) }
        return ParsedLyrics(
            synced = false,
            baseOffsetMs = 0,
            cleanRawLrc = cleanRaw,
            baseLines = plainLines,
            plain = cleanRaw
        )
    }

    /**
     * Applies `offsetMs` losslessly against `baseLines` (clamped to `[-30s, +30s]` and `>= 0ms`).
     */
    fun applyOffset(baseLines: List<LyricsLine>, offsetMs: Int): List<LyricsLine> {
        val clamped = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS).toLong()
        return baseLines.map { line ->
            val t = line.timeMs
            if (t == null) {
                line
            } else {
                line.copy(timeMs = (t + clamped).coerceAtLeast(0L))
            }
        }
    }

    fun findActiveLineIndex(lines: List<LyricsLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var active = -1
        for (i in lines.indices) {
            val t = lines[i].timeMs ?: continue
            if (t <= positionMs) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    fun formatDeltaSec(deltaSec: Double?): String {
        if (deltaSec == null || !deltaSec.isFinite()) return "Δ —"
        val sign = if (deltaSec > 0.0) "+" else ""
        return String.format(Locale.US, "Δ %s%.1fs", sign, deltaSec)
    }

    fun formatOffsetLabel(offsetMs: Int): String {
        if (offsetMs == 0) return "0.0s"
        val sec = offsetMs / 1000.0
        val sign = if (sec > 0.0) "+" else ""
        return String.format(Locale.US, "%s%.1fs", sign, sec)
    }
}

package com.rayyan.soundscope.player.data.lyrics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.roundToLong

enum class LyricsProvider(val id: String, val label: String, val supportsSync: Boolean) {
    LRCLIB("lrclib", "LRCLIB", true),
    NETEASE("netease", "NetEase", true),
    KUGOU("kugou", "KuGou", true),
    LYRICS_OVH("lyrics_ovh", "Lyrics.ovh", false),
    LOCAL("local", "Local", true);

    companion object {
        fun fromId(raw: String?): LyricsProvider {
            return when (raw?.trim()?.lowercase()?.replace('-', '_')) {
                "local" -> LOCAL
                "netease", "netease_cloud", "163" -> NETEASE
                "kugou" -> KUGOU
                "lyrics_ovh", "lyricsovh", "ovh" -> LYRICS_OVH
                else -> LRCLIB
            }
        }
    }
}

data class LyricsCandidate(
    val provider: LyricsProvider,
    val candidateId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationSec: Double? = null,
    val durationDeltaSec: Double? = null,
    val synced: Boolean,
    val preview: String
)

data class OnlineLyricsResult(
    val provider: LyricsProvider,
    val candidateId: String = "",
    val hasLyrics: Boolean = false,
    val synced: Boolean = false,
    val baseOffsetMs: Int = 0,
    val cleanRawLrc: String = "",
    val baseLines: List<LyricsLine> = emptyList(),
    val plain: String = "",
    val errorMessage: String? = null
)

data class LyricsSearchResult(
    val query: String,
    val provider: LyricsProvider,
    val candidates: List<LyricsCandidate>,
    val errorMessage: String? = null
)

/**
 * Multi-provider online synced lyrics client using only Android/JDK stdlib
 * (`HttpURLConnection` + `org.json` + `android.util.Base64`).
 *
 * Strictly HTTPS-only (no cleartext HTTP allowed).
 */
class OnlineLyricsClient(
    private val base64Decoder: (String) -> ByteArray = {
        android.util.Base64.decode(it, android.util.Base64.DEFAULT)
    }
) {

    suspend fun searchCandidates(
        provider: LyricsProvider,
        artist: String,
        title: String,
        trackDurationSec: Double?,
        customQuery: String? = null
    ): LyricsSearchResult = withContext(Dispatchers.IO) {
        val (cleanArtist, cleanTitle) = normalizeSearchQuery(artist, title)
        val defaultQuery = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
        val query = customQuery?.trim()?.takeIf { it.isNotEmpty() } ?: defaultQuery

        if (provider == LyricsProvider.LOCAL) {
            return@withContext LyricsSearchResult(
                query = query,
                provider = LyricsProvider.LOCAL,
                candidates = emptyList(),
                errorMessage = "Local lyrics do not support online search"
            )
        }

        try {
            val rawCandidates = when (provider) {
                LyricsProvider.LOCAL -> emptyList()
                LyricsProvider.LRCLIB -> searchLrclib(query, trackDurationSec)
                LyricsProvider.NETEASE -> searchNetease(query, trackDurationSec)
                LyricsProvider.KUGOU -> searchKugou(cleanArtist, cleanTitle, customQuery, trackDurationSec)
                LyricsProvider.LYRICS_OVH -> {
                    val (ovhArtist, ovhTitle) = parseOvhQuery(cleanArtist, cleanTitle, customQuery)
                    searchLyricsOvh(ovhArtist, ovhTitle)
                }
            }
            val ranked = rankCandidates(rawCandidates, trackDurationSec, cleanTitle)
            LyricsSearchResult(
                query = query,
                provider = provider,
                candidates = ranked,
                errorMessage = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LyricsSearchResult(
                query = query,
                provider = provider,
                candidates = emptyList(),
                errorMessage = e.message ?: "Failed to search ${provider.label}"
            )
        }
    }

    suspend fun fetchLyrics(
        provider: LyricsProvider,
        artist: String,
        title: String,
        trackDurationSec: Double?,
        candidateId: String? = null
    ): OnlineLyricsResult = withContext(Dispatchers.IO) {
        val (cleanArtist, cleanTitle) = normalizeSearchQuery(artist, title)
        val cid = candidateId?.trim()?.takeIf { it.isNotEmpty() }

        if (provider == LyricsProvider.LOCAL) {
            return@withContext OnlineLyricsResult(
                provider = LyricsProvider.LOCAL,
                errorMessage = "Local lyrics do not support online search"
            )
        }

        try {
            val (rawText, resolvedId) = when (provider) {
                LyricsProvider.LOCAL -> "" to ""
                LyricsProvider.LRCLIB -> fetchLrclib(cid, cleanArtist, cleanTitle, trackDurationSec)
                LyricsProvider.NETEASE -> fetchNetease(cid, cleanArtist, cleanTitle, trackDurationSec)
                LyricsProvider.KUGOU -> fetchKugou(cid, cleanArtist, cleanTitle, trackDurationSec)
                LyricsProvider.LYRICS_OVH -> fetchLyricsOvh(cid, cleanArtist, cleanTitle)
            }

            if (rawText.isBlank()) {
                return@withContext OnlineLyricsResult(
                    provider = provider,
                    candidateId = resolvedId,
                    hasLyrics = false,
                    synced = false
                )
            }

            val parsed = LrcParser.parse(rawText)
            val isSynced = parsed.synced && provider.supportsSync
            OnlineLyricsResult(
                provider = provider,
                candidateId = resolvedId,
                hasLyrics = parsed.baseLines.isNotEmpty() || parsed.plain.isNotEmpty(),
                synced = isSynced,
                baseOffsetMs = parsed.baseOffsetMs,
                cleanRawLrc = parsed.cleanRawLrc,
                baseLines = parsed.baseLines,
                plain = parsed.plain,
                errorMessage = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OnlineLyricsResult(
                provider = provider,
                errorMessage = e.message ?: "Failed to fetch lyrics from ${provider.label}"
            )
        }
    }

    private fun searchLrclib(query: String, trackDurationSec: Double?): List<LyricsCandidate> {
        if (query.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = executeHttpGet(
            urlStr = "https://lrclib.net/api/search?q=$encoded",
            headers = mapOf("User-Agent" to SOUND_SCOPE_UA),
            providerLabel = "LRCLIB"
        )
        return parseLrclibSearchJson(body, trackDurationSec)
    }

    private fun fetchLrclib(
        candidateId: String?,
        cleanArtist: String,
        cleanTitle: String,
        trackDurationSec: Double?
    ): Pair<String, String> {
        val targetId = candidateId ?: run {
            val q = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
            if (q.isEmpty()) return "" to ""
            val ranked = rankCandidates(searchLrclib(q, trackDurationSec), trackDurationSec, cleanTitle)
            ranked.firstOrNull()?.candidateId ?: return "" to ""
        }
        val body = executeHttpGet(
            urlStr = "https://lrclib.net/api/get/${urlEncodeSegment(targetId)}",
            headers = mapOf("User-Agent" to SOUND_SCOPE_UA),
            providerLabel = "LRCLIB"
        )
        val obj = JSONObject(body)
        val synced = obj.optNonNullString("syncedLyrics").trim()
        val plain = obj.optNonNullString("plainLyrics").trim()
        val text = if (synced.isNotEmpty()) synced else plain
        return text to targetId
    }

    private fun searchNetease(query: String, trackDurationSec: Double?): List<LyricsCandidate> {
        if (query.isBlank()) return emptyList()
        val form = "s=${URLEncoder.encode(query, "UTF-8")}&type=1&limit=10"
        val body = executeHttpPostForm(
            urlStr = "https://music.163.com/api/cloudsearch/pc",
            formBody = form,
            headers = mapOf(
                "Referer" to "https://music.163.com",
                "User-Agent" to BROWSER_UA
            ),
            providerLabel = "NetEase"
        )
        val obj = JSONObject(body)
        if (obj.has("code")) {
            val code = obj.optInt("code", 200)
            if (code != 200) {
                throw IllegalStateException("NetEase returned code $code")
            }
        }
        return parseNeteaseSearchJson(body, trackDurationSec)
    }

    private fun fetchNetease(
        candidateId: String?,
        cleanArtist: String,
        cleanTitle: String,
        trackDurationSec: Double?
    ): Pair<String, String> {
        val targetId = candidateId ?: run {
            val q = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
            if (q.isEmpty()) return "" to ""
            val ranked = rankCandidates(searchNetease(q, trackDurationSec), trackDurationSec, cleanTitle)
            ranked.firstOrNull()?.candidateId ?: return "" to ""
        }
        val url = "https://music.163.com/api/song/lyric?os=pc&id=${urlEncodeSegment(targetId)}&lv=-1&kv=-1&tv=-1"
        val body = executeHttpGet(
            urlStr = url,
            headers = mapOf(
                "Referer" to "https://music.163.com",
                "User-Agent" to BROWSER_UA
            ),
            providerLabel = "NetEase"
        )
        val obj = JSONObject(body)
        if (obj.has("code")) {
            val code = obj.optInt("code", 200)
            if (code != 200) {
                throw IllegalStateException("NetEase lyric endpoint returned code $code")
            }
        }
        return (parseNeteaseLyricJson(body) ?: "") to targetId
    }

    private fun searchKugou(
        artist: String,
        title: String,
        customQuery: String?,
        trackDurationSec: Double?
    ): List<LyricsCandidate> {
        val keyword = customQuery?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (artist.isNotEmpty() && title.isNotEmpty()) "$artist - $title" else "$artist$title"
        if (keyword.isBlank()) return emptyList()
        val durMs = trackDurationSec
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { (it * 1000.0).roundToLong() }
            ?: 0L
        val url = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc" +
            "&keyword=${URLEncoder.encode(keyword, "UTF-8")}&duration=$durMs&hash="
        val body = executeHttpGet(
            urlStr = url,
            headers = mapOf("User-Agent" to BROWSER_UA),
            providerLabel = "KuGou"
        )
        val obj = JSONObject(body)
        if (obj.has("status")) {
            val status = obj.optInt("status", 200)
            if (status != 200) {
                throw IllegalStateException("KuGou returned status $status")
            }
        }
        return parseKugouSearchJson(body, trackDurationSec)
    }

    private fun fetchKugou(
        candidateId: String?,
        cleanArtist: String,
        cleanTitle: String,
        trackDurationSec: Double?
    ): Pair<String, String> {
        val targetCid = candidateId ?: run {
            if (cleanArtist.isBlank() && cleanTitle.isBlank()) return "" to ""
            val ranked = rankCandidates(
                searchKugou(cleanArtist, cleanTitle, null, trackDurationSec),
                trackDurationSec,
                cleanTitle
            )
            ranked.firstOrNull()?.candidateId ?: return "" to ""
        }
        val sepIdx = targetCid.indexOf(':')
        if (sepIdx <= 0 || sepIdx >= targetCid.lastIndex) {
            throw IllegalArgumentException("Invalid KuGou candidate ID")
        }
        val id = targetCid.substring(0, sepIdx)
        val accesskey = targetCid.substring(sepIdx + 1)
        val url = "https://lyrics.kugou.com/download?ver=1&client=pc" +
            "&id=${URLEncoder.encode(id, "UTF-8")}" +
            "&accesskey=${URLEncoder.encode(accesskey, "UTF-8")}&fmt=lrc&charset=utf8"
        val body = executeHttpGet(
            urlStr = url,
            headers = mapOf("User-Agent" to BROWSER_UA),
            providerLabel = "KuGou"
        )
        val obj = JSONObject(body)
        if (obj.has("status") && !obj.isNull("status")) {
            val status = obj.optInt("status", 200)
            if (status != 200) {
                throw IllegalStateException("KuGou download returned status $status")
            }
        }
        val decoded = parseKugouDownloadJson(body, base64Decoder)
        return decoded to targetCid
    }

    private fun searchLyricsOvh(artist: String, title: String): List<LyricsCandidate> {
        if (artist.isBlank() || title.isBlank()) return emptyList()
        val url = "https://api.lyrics.ovh/v1/${urlEncodeSegment(artist)}/${urlEncodeSegment(title)}"
        val body = executeHttpGetNullable(
            urlStr = url,
            headers = mapOf("User-Agent" to SOUND_SCOPE_UA),
            providerLabel = "Lyrics.ovh",
            allow404 = true
        ) ?: return emptyList()
        val lyrics = parseLyricsOvhJson(body) ?: return emptyList()
        return listOf(
            LyricsCandidate(
                provider = LyricsProvider.LYRICS_OVH,
                candidateId = "$artist|||$title",
                title = LrcParser.stripBomAndTrim(title),
                artist = LrcParser.stripBomAndTrim(artist),
                album = null,
                durationSec = null,
                durationDeltaSec = null,
                synced = false,
                preview = truncatePreview(lyrics, 140)
            )
        )
    }

    private fun fetchLyricsOvh(
        candidateId: String?,
        cleanArtist: String,
        cleanTitle: String
    ): Pair<String, String> {
        val (art, ttl) = if (candidateId != null && candidateId.contains("|||")) {
            val parts = candidateId.split("|||", limit = 2)
            parts[0] to parts[1]
        } else {
            cleanArtist to cleanTitle
        }
        if (art.isBlank() || ttl.isBlank()) return "" to ""
        val url = "https://api.lyrics.ovh/v1/${urlEncodeSegment(art)}/${urlEncodeSegment(ttl)}"
        val body = executeHttpGetNullable(
            urlStr = url,
            headers = mapOf("User-Agent" to SOUND_SCOPE_UA),
            providerLabel = "Lyrics.ovh",
            allow404 = true
        ) ?: return "" to "$art|||$ttl"
        return (parseLyricsOvhJson(body) ?: "") to "$art|||$ttl"
    }

    private fun parseOvhQuery(cleanArtist: String, cleanTitle: String, customQuery: String?): Pair<String, String> {
        val cq = customQuery?.trim()?.takeIf { it.isNotEmpty() } ?: return cleanArtist to cleanTitle
        val sep = cq.indexOf(" - ")
        return if (sep > 0) {
            cq.substring(0, sep).trim() to cq.substring(sep + 3).trim()
        } else {
            cleanArtist to cq
        }
    }

    private fun executeHttpGet(
        urlStr: String,
        headers: Map<String, String>,
        providerLabel: String
    ): String {
        return executeHttpGetNullable(urlStr, headers, providerLabel, false) ?: ""
    }

    private fun executeHttpGetNullable(
        urlStr: String,
        headers: Map<String, String>,
        providerLabel: String,
        allow404: Boolean
    ): String? {
        require(urlStr.startsWith("https://")) { "Cleartext HTTP blocked: $urlStr" }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val code = conn.responseCode
            if (allow404 && code == 404) return null
            if (code !in 200..299) {
                throw IllegalStateException(formatHttpError(providerLabel, code, conn.getHeaderField("Retry-After")))
            }
            return readStream(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun executeHttpPostForm(
        urlStr: String,
        formBody: String,
        headers: Map<String, String>,
        providerLabel: String
    ): String {
        require(urlStr.startsWith("https://")) { "Cleartext HTTP blocked: $urlStr" }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(formBody)
                writer.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException(formatHttpError(providerLabel, code, conn.getHeaderField("Retry-After")))
            }
            return readStream(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun readStream(conn: HttpURLConnection): String {
        val stream = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream) ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(4096)
            var total = 0
            while (true) {
                val read = reader.read(buf)
                if (read <= 0) break
                val allowed = minOf(read, MAX_RESPONSE_CHARS - total)
                if (allowed > 0) {
                    sb.append(buf, 0, allowed)
                    total += allowed
                }
                if (total >= MAX_RESPONSE_CHARS) break
            }
            sb.toString()
        }
    }

    private fun formatHttpError(provider: String, statusCode: Int, retryAfter: String?): String {
        return if (statusCode == 429) {
            val sec = retryAfter?.trim()?.toIntOrNull()
            if (sec != null) "$provider rate limited (429). Retry after ${sec}s."
            else "$provider rate limited (429). Try again shortly."
        } else {
            "$provider HTTP $statusCode"
        }
    }

    companion object {
        const val SOUND_SCOPE_UA = "SoundScope v1.4.0 (https://github.com/rayyan-naufal/SoundScope)"
        const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_RESPONSE_CHARS = 1_048_576 // 1M chars (~2 MB) safety cap

        private val RE_TITLE_NOISE = Regex(
            "\\s*[\\(\\[]\\s*(?:official(?:\\s+music)?\\s+(?:video|audio)|lyric(?:s)?(?:\\s+video)?|visualizer|audio|video|hd|4k|hq|explicit|clean|remaster(?:ed)?(?:\\s+\\d{4})?|mono|stereo|radio\\s+edit|album\\s+version|single\\s+version)\\s*[\\)\\]]",
            RegexOption.IGNORE_CASE
        )
        private val RE_FEAT_PAREN = Regex(
            "\\s*[\\(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\s+[^\\)\\]]+[\\)\\]]",
            RegexOption.IGNORE_CASE
        )
        private val RE_FEAT_INLINE = Regex(
            "\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$",
            RegexOption.IGNORE_CASE
        )
        private val RE_MULTI_SPACE = Regex("\\s+")
        private val RE_VARIANT_NOISE = Regex(
            "[\\(\\[]\\s*(?:paused|slowed|sped\\s*up|speed\\s*up|nightcore|karaoke|instrumental|8d|reverb|bass\\s*boosted)\\b",
            RegexOption.IGNORE_CASE
        )

        fun normalizeSearchQuery(artist: String, title: String): Pair<String, String> {
            var cleanTitle = RE_TITLE_NOISE.replace(title, " ")
            cleanTitle = RE_FEAT_PAREN.replace(cleanTitle, " ")
            cleanTitle = RE_FEAT_INLINE.replace(cleanTitle, " ")
            cleanTitle = RE_MULTI_SPACE.replace(cleanTitle.trim(), " ")

            var cleanArtist = RE_FEAT_PAREN.replace(artist, " ")
            cleanArtist = RE_FEAT_INLINE.replace(cleanArtist, " ")
            if (!cleanArtist.lowercase().contains("tyler, the creator")) {
                val first = cleanArtist.split(';', ',')
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() }
                if (first != null) cleanArtist = first
            }
            cleanArtist = RE_MULTI_SPACE.replace(cleanArtist.trim(), " ")
            return cleanArtist to cleanTitle
        }

        private fun urlEncodeSegment(value: String): String {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                val c = b.toInt() and 0xFF
                val ch = c.toChar()
                val safe = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                    ch == '-' || ch == '_' || ch == '.' || ch == '~'
                if (safe) {
                    sb.append(ch)
                } else {
                    sb.append(String.format("%%%02X", c))
                }
            }
            return sb.toString()
        }

        private fun signedDelta(candidateDur: Double?, trackDur: Double?): Double? {
            if (candidateDur == null || trackDur == null) return null
            if (!candidateDur.isFinite() || !trackDur.isFinite() || trackDur <= 0.0) return null
            return ((candidateDur - trackDur) * 10.0).roundToLong() / 10.0
        }

        private fun truncatePreview(text: String, maxChars: Int): String {
            val nonTag = text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith('[') }
                .take(3)
                .joinToString(" / ")
            val src = nonTag.ifEmpty {
                text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(2).joinToString(" / ")
            }
            return if (src.length > maxChars) "${src.take(maxChars).trimEnd()}..." else src
        }

        private fun providerPriority(provider: LyricsProvider): Int = when (provider) {
            LyricsProvider.LOCAL -> -1
            LyricsProvider.LRCLIB -> 0
            LyricsProvider.NETEASE -> 1
            LyricsProvider.KUGOU -> 2
            LyricsProvider.LYRICS_OVH -> 3
        }

        fun rankCandidates(
            candidates: List<LyricsCandidate>,
            trackDurationSec: Double?,
            targetTitle: String = ""
        ): List<LyricsCandidate> {
            val targetHasVariant = RE_VARIANT_NOISE.containsMatchIn(targetTitle)
            return candidates
                .distinctBy { "${it.provider.id}:${it.candidateId}" }
                .map { c -> c.copy(durationDeltaSec = signedDelta(c.durationSec, trackDurationSec)) }
                .sortedWith(
                    compareBy<LyricsCandidate>(
                        { c ->
                            when {
                                c.synced && c.durationDeltaSec != null && abs(c.durationDeltaSec) <= 2.0 -> 0
                                c.synced -> 1
                                else -> 2
                            }
                        },
                        { c ->
                            if (!targetHasVariant && RE_VARIANT_NOISE.containsMatchIn(c.title)) 1 else 0
                        },
                        { c -> c.durationDeltaSec?.let { abs(it) } ?: 9999.0 },
                        { c -> providerPriority(c.provider) }
                    )
                )
        }

        /**
         * Null-safe string lookup that avoids AOSP `org.json.JSONObject.optString`
         * returning the literal 4-character string `"null"` for JSON `null` values.
         */
        private fun JSONObject.optNonNullString(key: String): String {
            return if (!has(key) || isNull(key)) "" else optString(key, "")
        }

        fun parseLrclibSearchJson(jsonStr: String, trackDurationSec: Double?): List<LyricsCandidate> {
            val arr = JSONArray(jsonStr)
            val out = mutableListOf<LyricsCandidate>()
            val maxItems = minOf(arr.length(), 20)
            for (i in 0 until maxItems) {
                val item = arr.optJSONObject(i) ?: continue
                if (!item.has("id") || item.isNull("id")) continue
                val idLong = item.optLong("id", Long.MIN_VALUE)
                if (idLong == Long.MIN_VALUE) continue
                val id = idLong.toString()
                val syncedRaw = item.optNonNullString("syncedLyrics").trim()
                val plainRaw = item.optNonNullString("plainLyrics").trim()
                if (syncedRaw.isEmpty() && plainRaw.isEmpty()) continue
                val synced = syncedRaw.isNotEmpty()
                val dur = if (item.has("duration") && !item.isNull("duration")) item.optDouble("duration") else null
                val title = LrcParser.stripBomAndTrim(
                    item.optNonNullString("trackName").ifBlank { item.optNonNullString("name") }
                )
                val artist = LrcParser.stripBomAndTrim(item.optNonNullString("artistName"))
                val album = LrcParser.stripBomAndTrim(item.optNonNullString("albumName")).takeIf { it.isNotEmpty() }
                val preview = if (synced) {
                    truncatePreview(LrcParser.parse(syncedRaw).plain, 140)
                } else {
                    truncatePreview(plainRaw, 140)
                }
                out.add(
                    LyricsCandidate(
                        provider = LyricsProvider.LRCLIB,
                        candidateId = id,
                        title = title,
                        artist = artist,
                        album = album,
                        durationSec = dur?.takeIf { it.isFinite() },
                        durationDeltaSec = signedDelta(dur, trackDurationSec),
                        synced = synced,
                        preview = preview
                    )
                )
            }
            return out
        }

        fun parseNeteaseSearchJson(jsonStr: String, trackDurationSec: Double?): List<LyricsCandidate> {
            val root = JSONObject(jsonStr)
            val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
            val out = mutableListOf<LyricsCandidate>()
            val maxItems = minOf(songs.length(), 12)
            for (i in 0 until maxItems) {
                val s = songs.optJSONObject(i) ?: continue
                if (!s.has("id") || s.isNull("id")) continue
                val idLong = s.optLong("id", Long.MIN_VALUE)
                if (idLong == Long.MIN_VALUE) continue
                val id = idLong.toString()
                val title = LrcParser.stripBomAndTrim(s.optNonNullString("name"))
                val arArr = s.optJSONArray("ar") ?: s.optJSONArray("artists")
                val artistRaw = if (arArr != null) {
                    (0 until arArr.length())
                        .mapNotNull { arArr.optJSONObject(it)?.optNonNullString("name")?.takeIf { n -> n.isNotBlank() } }
                        .joinToString(", ")
                } else ""
                val artist = LrcParser.stripBomAndTrim(artistRaw)
                val alObj = s.optJSONObject("al") ?: s.optJSONObject("album")
                val album = alObj?.let { LrcParser.stripBomAndTrim(it.optNonNullString("name")).takeIf { n -> n.isNotEmpty() } }
                val durMs = when {
                    s.has("dt") && !s.isNull("dt") -> s.optDouble("dt")
                    s.has("duration") && !s.isNull("duration") -> s.optDouble("duration")
                    else -> null
                }
                val durSec = durMs?.takeIf { it.isFinite() }?.let { (it / 100.0).roundToLong() / 10.0 }
                out.add(
                    LyricsCandidate(
                        provider = LyricsProvider.NETEASE,
                        candidateId = id,
                        title = title,
                        artist = artist,
                        album = album,
                        durationSec = durSec,
                        durationDeltaSec = signedDelta(durSec, trackDurationSec),
                        synced = true,
                        preview = "Tap to load NetEase synced lyrics"
                    )
                )
            }
            return out
        }

        fun parseNeteaseLyricJson(jsonStr: String): String? {
            val root = JSONObject(jsonStr)
            return root.optJSONObject("lrc")
                ?.optNonNullString("lyric")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

        fun parseKugouSearchJson(jsonStr: String, trackDurationSec: Double?): List<LyricsCandidate> {
            val root = JSONObject(jsonStr)
            val cands = root.optJSONArray("candidates") ?: return emptyList()
            val out = mutableListOf<LyricsCandidate>()
            val maxItems = minOf(cands.length(), 12)
            for (i in 0 until maxItems) {
                val c = cands.optJSONObject(i) ?: continue
                val id = c.optNonNullString("id").trim()
                val accesskey = c.optNonNullString("accesskey").trim()
                if (id.isEmpty() || accesskey.isEmpty()) continue
                val title = LrcParser.stripBomAndTrim(c.optNonNullString("song"))
                val artist = LrcParser.stripBomAndTrim(c.optNonNullString("singer"))
                val durMs = if (c.has("duration") && !c.isNull("duration")) c.optDouble("duration") else null
                val durSec = durMs?.takeIf { it.isFinite() }?.let { (it / 100.0).roundToLong() / 10.0 }
                out.add(
                    LyricsCandidate(
                        provider = LyricsProvider.KUGOU,
                        candidateId = "$id:$accesskey",
                        title = title,
                        artist = artist,
                        album = null,
                        durationSec = durSec,
                        durationDeltaSec = signedDelta(durSec, trackDurationSec),
                        synced = true,
                        preview = "Tap to load KuGou synced lyrics"
                    )
                )
            }
            return out
        }

        fun parseKugouDownloadJson(
            jsonStr: String,
            base64Decoder: (String) -> ByteArray
        ): String {
            val root = JSONObject(jsonStr)
            val encoded = root.optNonNullString("content").trim()
            if (encoded.isEmpty()) {
                throw IllegalStateException("KuGou response contained no lyric content")
            }
            val cleaned = encoded.replace("\r", "").replace("\n", "").replace(" ", "")
            val bytes = base64Decoder(cleaned)
            val text = String(bytes, Charsets.UTF_8).trim()
            if (text.isEmpty()) {
                throw IllegalStateException("Decoded KuGou lyrics were empty")
            }
            return text
        }

        fun parseLyricsOvhJson(jsonStr: String): String? {
            val root = JSONObject(jsonStr)
            val raw = root.optNonNullString("lyrics")
            if (raw.isBlank()) return null
            return raw.replace("\r\n", "\n").replace('\r', '\n').trim().takeIf { it.isNotEmpty() }
        }
    }
}

package com.rayyan.soundscope.player

import com.rayyan.soundscope.player.data.lyrics.LrcParser
import com.rayyan.soundscope.player.data.lyrics.LyricsCandidate
import com.rayyan.soundscope.player.data.lyrics.LyricsProvider
import com.rayyan.soundscope.player.data.lyrics.OnlineLyricsClient
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class LrcParserAndLyricsClientTest {

    @Test
    fun lrcParser_stripsBomLiftsOffsetAndParsesMultiTimestamps() {
        val raw = "\uFEFF[ti:Echoes]\r\n[offset:+500]\r\n[00:10.00][01:02.25]Chorus\r\n[00:00.200]Opening\r\n[00:04.5]Verse"
        val parsed = LrcParser.parse(raw)
        assertTrue(parsed.synced)
        assertEquals(500, parsed.baseOffsetMs)
        assertFalse(parsed.cleanRawLrc.startsWith('\uFEFF'))
        assertFalse(parsed.cleanRawLrc.contains("[offset:"))
        assertEquals(4, parsed.baseLines.size)
        // Base lines remain unshifted for lossless nudging
        assertEquals(200L, parsed.baseLines[0].timeMs)
        assertEquals("Opening", parsed.baseLines[0].text)
        assertEquals(4500L, parsed.baseLines[1].timeMs)
        assertEquals(10000L, parsed.baseLines[2].timeMs)
        assertEquals(62250L, parsed.baseLines[3].timeMs)

        // Lossless offset shifting even through 0ms clamping!
        val clamped = LrcParser.applyOffset(parsed.baseLines, -1000)
        assertEquals(0L, clamped[0].timeMs)
        val nudgedBack = LrcParser.applyOffset(parsed.baseLines, 500)
        assertEquals(700L, nudgedBack[0].timeMs)
        assertEquals(62750L, nudgedBack[3].timeMs)

        assertEquals(0, LrcParser.findActiveLineIndex(nudgedBack, 700L))
        assertEquals(-1, LrcParser.findActiveLineIndex(nudgedBack, 100L))
        assertEquals(2, LrcParser.findActiveLineIndex(nudgedBack, 15000L))
    }

    @Test
    fun lrcParser_plainFallbackAndMojibakeBom() {
        val mojibakePlain = "ï»¿Line one\nLine two"
        val parsed = LrcParser.parse(mojibakePlain)
        assertFalse(parsed.synced)
        assertEquals(2, parsed.baseLines.size)
        assertEquals("Line one", parsed.baseLines[0].text)
        assertEquals("Line one\nLine two", parsed.plain)

        assertEquals("Δ +0.4s", LrcParser.formatDeltaSec(0.4))
        assertEquals("Δ -1.2s", LrcParser.formatDeltaSec(-1.2))
        assertEquals("Δ —", LrcParser.formatDeltaSec(null))
        assertEquals("0.0s", LrcParser.formatOffsetLabel(0))
        assertEquals("+0.5s", LrcParser.formatOffsetLabel(500))
        assertEquals("-0.1s", LrcParser.formatOffsetLabel(-100))
    }

    @Test
    fun onlineLyricsClient_normalizesQueryAndStripsBomOnCandidates() {
        val (art, ttl) = OnlineLyricsClient.normalizeSearchQuery(
            "The Weeknd, Ariana Grande",
            "Save Your Tears (Official Music Video) [feat. Ariana Grande]"
        )
        assertEquals("The Weeknd", art)
        assertEquals("Save Your Tears", ttl)

        val (tyler, song) = OnlineLyricsClient.normalizeSearchQuery(
            "Tyler, The Creator",
            "EARFQUAKE (Remastered 2020)"
        )
        assertEquals("Tyler, The Creator", tyler)
        assertEquals("EARFQUAKE", song)

        val lrclibJson = """
            [
              {"id": 1, "trackName": "\uFEFFBOM Title", "artistName": "ï»¿BOM Artist", "albumName": "\uFEFFAlbum", "duration": 200.0, "syncedLyrics": "[00:01.00]Hi"},
              {"id": 2, "trackName": "ï»¿Mojibake Title", "artistName": "Artist", "duration": 200.0, "plainLyrics": "Plain"}
            ]
        """.trimIndent()
        val parsed = OnlineLyricsClient.parseLrclibSearchJson(lrclibJson, 200.0)
        assertEquals(2, parsed.size)
        assertEquals("BOM Title", parsed[0].title)
        assertEquals("BOM Artist", parsed[0].artist)
        assertEquals("Album", parsed[0].album)
        assertEquals("Mojibake Title", parsed[1].title)
        assertFalse(parsed[1].synced)
    }

    @Test
    fun onlineLyricsClient_kugouDecoderNeteaseAndOvhParsers() {
        val sampleLrc = "[00:05.00]Look at the stars"
        val encoded = Base64.getEncoder().encodeToString(sampleLrc.toByteArray(Charsets.UTF_8))
        val withBreaks = encoded.chunked(10).joinToString("\\n ")
        val decoded = OnlineLyricsClient.parseKugouDownloadJson(
            """{"content": "$withBreaks"}""",
            base64Decoder = { Base64.getDecoder().decode(it) }
        )
        assertEquals(sampleLrc, decoded)

        val neJson = """{"result":{"songs":[{"id":123,"name":"ï»¿Yellow","dt":269000,"ar":[{"name":"\uFEFFColdplay"}],"al":{"name":"Parachutes"}}]}}"""
        val neCands = OnlineLyricsClient.parseNeteaseSearchJson(neJson, 269.0)
        assertEquals(1, neCands.size)
        assertEquals("Yellow", neCands[0].title)
        assertEquals("Coldplay", neCands[0].artist)
        assertEquals("Parachutes", neCands[0].album)
        assertEquals(0.0, neCands[0].durationDeltaSec!!, 1e-6)

        val kgJson = """{"candidates":[{"id":"99","accesskey":"KEY","song":"ï»¿Song","singer":"\uFEFFSinger","duration":200400}]}"""
        val kgCands = OnlineLyricsClient.parseKugouSearchJson(kgJson, 200.0)
        assertEquals("99:KEY", kgCands[0].candidateId)
        assertEquals("Song", kgCands[0].title)
        assertEquals("Singer", kgCands[0].artist)
        assertEquals(0.4, kgCands[0].durationDeltaSec!!, 1e-6)

        val ovh = OnlineLyricsClient.parseLyricsOvhJson("""{"lyrics":"Line A\r\nLine B\rLine C\r\n"}""")
        assertEquals("Line A\nLine B\nLine C", ovh)
    }

    @Test
    fun onlineLyricsClient_rankCandidatesDeduplicatesIds() {
        val cands = listOf(
            LyricsCandidate(LyricsProvider.KUGOU, "99:KEY", "Song", "Artist", null, 200.0, null, true, "first"),
            LyricsCandidate(LyricsProvider.KUGOU, "99:KEY", "Song (Dup)", "Artist", null, 205.0, null, true, "dup"),
            LyricsCandidate(LyricsProvider.KUGOU, "100:KEY", "Song 2", "Artist", null, 200.0, null, true, "second")
        )
        val ranked = OnlineLyricsClient.rankCandidates(cands, 200.0, "Song")
        assertEquals(listOf("99:KEY", "100:KEY"), ranked.map { it.candidateId })
        assertEquals("first", ranked.first().preview)
    }

    @Test
    fun onlineLyricsClient_rankCandidatesDurationAndVariantPenalty() {
        val cands = listOf(
            LyricsCandidate(LyricsProvider.LRCLIB, "plain", "My Song", "Artist", null, 200.0, null, false, ""),
            LyricsCandidate(LyricsProvider.LRCLIB, "far", "My Song (Live)", "Artist", null, 240.0, null, true, ""),
            LyricsCandidate(LyricsProvider.LRCLIB, "paused", "My Song (Paused)", "Artist", null, 200.0, null, true, ""),
            LyricsCandidate(LyricsProvider.LRCLIB, "clean", "My Song", "Artist", null, 200.5, null, true, "")
        )
        val ranked = OnlineLyricsClient.rankCandidates(cands, 200.0, "My Song")
        assertEquals(listOf("clean", "paused", "far", "plain"), ranked.map { it.candidateId })

        // If target itself requests (Slowed), do NOT penalize (Slowed) below plain match
        val slowed = listOf(
            LyricsCandidate(LyricsProvider.LRCLIB, "slow", "Track (Slowed)", "Artist", null, 220.0, null, true, ""),
            LyricsCandidate(LyricsProvider.LRCLIB, "orig", "Track", "Artist", null, 220.0, null, true, "")
        )
        val rankedSlowed = OnlineLyricsClient.rankCandidates(slowed, 220.0, "Track (Slowed)")
        assertEquals("slow", rankedSlowed.first().candidateId)
    }

    @Test
    fun onlineLyricsClient_jsonNullFieldsDoNotBecomeLiteralNullString() {
        val lrclibJson = """
            [
              {"id": 1, "trackName": null, "name": "Fallback Name", "artistName": "Artist", "albumName": null, "duration": 200.0, "syncedLyrics": null, "plainLyrics": "Only plain text"},
              {"id": 2, "trackName": "Instrumental", "artistName": "Artist", "duration": 180.0, "syncedLyrics": null, "plainLyrics": null},
              {"id": "abc", "trackName": "Bad ID", "artistName": "Artist", "duration": 180.0, "plainLyrics": "Text"}
            ]
        """.trimIndent()
        val lrcCands = OnlineLyricsClient.parseLrclibSearchJson(lrclibJson, 200.0)
        assertEquals("Instrumental and non-numeric ID entries must be skipped", 1, lrcCands.size)
        assertEquals("1", lrcCands[0].candidateId)
        assertEquals("Fallback Name", lrcCands[0].title)
        assertEquals(null, lrcCands[0].album)
        assertFalse("JSON null syncedLyrics must NOT mark candidate as synced", lrcCands[0].synced)
        assertEquals("Only plain text", lrcCands[0].preview)

        val neJson = """{"result":{"songs":[{"id":"bad","name":"SkipMe","dt":200000},{"id":42,"name":"Real","dt":200000,"ar":[{"name":null},{"name":"Singer"}],"al":{"name":null}}]}}"""
        val neCands = OnlineLyricsClient.parseNeteaseSearchJson(neJson, 200.0)
        assertEquals(1, neCands.size)
        assertEquals("42", neCands[0].candidateId)
        assertEquals("Singer", neCands[0].artist)
        assertEquals(null, neCands[0].album)

        val kgJson = """{"candidates":[{"id":null,"accesskey":"KEY","song":"Skip","singer":"A","duration":200000},{"id":"5","accesskey":null,"song":"Skip2","singer":"A","duration":200000}]}"""
        assertTrue(OnlineLyricsClient.parseKugouSearchJson(kgJson, 200.0).isEmpty())

        assertEquals(0, PlayerViewModel.resolveEffectiveOffsetMs(500, -500))
        assertEquals(500, PlayerViewModel.resolveEffectiveOffsetMs(500, 0))
        assertEquals(-30_000, PlayerViewModel.resolveEffectiveOffsetMs(-20_000, -20_000))
        assertEquals(30_000, PlayerViewModel.resolveEffectiveOffsetMs(20_000, 20_000))
    }

    @Test
    fun lrcParser_stripsEnhancedInlineWordTimestampsAndComputesEffectiveLines() {
        val enhanced = "[00:10.00]<00:10.00>Hello <00:10.45>world <00:10.90>again\n[00:15.50]Plain <tag> kept"
        val parsed = LrcParser.parse(enhanced)
        assertTrue(parsed.synced)
        assertEquals(2, parsed.baseLines.size)
        assertEquals("Hello world again", parsed.baseLines[0].text)
        assertEquals("Plain <tag> kept", parsed.baseLines[1].text)

        val result = com.rayyan.soundscope.player.data.lyrics.OnlineLyricsResult(
            provider = LyricsProvider.LRCLIB,
            hasLyrics = true,
            synced = true,
            baseLines = parsed.baseLines,
            plain = parsed.plain
        )
        val shifted = PlayerViewModel.computeEffectiveLines(result, 500)
        assertEquals(10_500L, shifted[0].timeMs)
        assertEquals(16_000L, shifted[1].timeMs)
    }
}

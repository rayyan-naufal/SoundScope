package com.rayyan.soundscope.player

import androidx.sqlite.db.SupportSQLiteDatabase
import com.rayyan.soundscope.player.data.local.SoundScopeDatabase
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.lyrics.LocalLyricsReader
import com.rayyan.soundscope.player.data.repository.MusicRepository
import com.rayyan.soundscope.player.data.scanner.LocalAudioScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy

class MigrationAndScannerTest {

    @Test
    fun migration2To3_addsExpectedColumnsWithoutDestructiveSql() {
        val executedSql = mutableListOf<String>()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        assertEquals(2, SoundScopeDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, SoundScopeDatabase.MIGRATION_2_3.endVersion)
        SoundScopeDatabase.MIGRATION_2_3.migrate(dbProxy)

        assertEquals(3, executedSql.size)
        assertTrue(executedSql.contains("ALTER TABLE tracks ADD COLUMN isAiTagged INTEGER NOT NULL DEFAULT 0"))
        assertTrue(executedSql.contains("ALTER TABLE tracks ADD COLUMN hasLyrics INTEGER NOT NULL DEFAULT 0"))
        assertTrue(executedSql.contains("ALTER TABLE tracks ADD COLUMN lyricsOffsetMs INTEGER NOT NULL DEFAULT 0"))
        assertTrue(executedSql.none { it.contains("DROP", ignoreCase = true) || it.contains("DELETE", ignoreCase = true) })
    }

    @Test
    fun migration3To4_addsPlayCountAndLastPlayedAtColumnsWithoutDestructiveSql() {
        val executedSql = mutableListOf<String>()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        assertEquals(3, SoundScopeDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, SoundScopeDatabase.MIGRATION_3_4.endVersion)
        SoundScopeDatabase.MIGRATION_3_4.migrate(dbProxy)

        assertEquals(2, executedSql.size)
        assertTrue(executedSql.contains("ALTER TABLE tracks ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0"))
        assertTrue(executedSql.contains("ALTER TABLE tracks ADD COLUMN lastPlayedAt INTEGER"))
        assertTrue(executedSql.none { it.contains("DROP", ignoreCase = true) || it.contains("DELETE", ignoreCase = true) })
    }

    @Test
    fun mergeScannedWithExisting_preservesImportedAiAndLyricsMetadata() {
        val existing = TrackEntity(
            id = 42L,
            mediaStoreId = 100L,
            filePath = "/music/track.mp3",
            contentUriString = "content://media/100",
            fileName = "track.mp3",
            title = "Old Title",
            artist = "Old Artist",
            album = "Old Album",
            albumId = 10L,
            releaseYear = 2020,
            decade = "2020s",
            parentGenre = "Hip Hop",
            genre = "Cloud Rap",
            subGenre = "Horrorcore",
            styles = "Cloud Rap, Horrorcore",
            mood = "Dark, Aggressive",
            tags = "nocturnal, 808",
            tempo = "Slow (~78 BPM)",
            durationMs = 180_000L,
            bitrate = 320,
            isLiked = true,
            isAiTagged = true,
            hasLyrics = true,
            lyricsOffsetMs = -300,
            playCount = 7,
            lastPlayedAt = 555_000L,
            dateAdded = 123456L
        )
        val scanned = TrackEntity(
            id = 0L,
            mediaStoreId = 101L,
            filePath = "/music/track.mp3",
            contentUriString = "content://media/101",
            fileName = "track.mp3",
            title = "Fresh Title",
            artist = "Fresh Artist",
            album = "Fresh Album",
            albumId = 11L,
            releaseYear = null,
            decade = null,
            parentGenre = "Pop",
            genre = "Pop",
            subGenre = null,
            styles = null,
            mood = null,
            tags = null,
            tempo = null,
            durationMs = 181_000L,
            bitrate = 0,
            isLiked = false,
            isAiTagged = false,
            hasLyrics = false,
            lyricsOffsetMs = 0,
            playCount = 0,
            lastPlayedAt = null,
            dateAdded = 999999L
        )

        val merged = MusicRepository.mergeScannedWithExisting(scanned, existing)
        assertEquals(42L, merged.id)
        assertEquals(101L, merged.mediaStoreId)
        assertEquals("Fresh Title", merged.title)
        assertEquals(181_000L, merged.durationMs)
        assertEquals("Hip Hop", merged.parentGenre)
        assertEquals("Cloud Rap", merged.genre)
        assertEquals("Horrorcore", merged.subGenre)
        assertEquals("Cloud Rap, Horrorcore", merged.styles)
        assertEquals("Dark, Aggressive", merged.mood)
        assertEquals("nocturnal, 808", merged.tags)
        assertEquals("Slow (~78 BPM)", merged.tempo)
        assertEquals(2020, merged.releaseYear)
        assertEquals("2020s", merged.decade)
        assertTrue(merged.isLiked)
        assertTrue(merged.isAiTagged)
        assertTrue(merged.hasLyrics)
        assertEquals(-300, merged.lyricsOffsetMs)
        assertEquals(320, merged.bitrate)
        assertEquals(7, merged.playCount)
        assertEquals(555_000L, merged.lastPlayedAt)
        assertEquals(123456L, merged.dateAdded)
    }

    private fun writeSynchsafe(out: ByteArrayOutputStream, size: Int) {
        out.write((size ushr 21) and 0x7F)
        out.write((size ushr 14) and 0x7F)
        out.write((size ushr 7) and 0x7F)
        out.write(size and 0x7F)
    }

    private fun writeFrameV23(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
        out.write(id.toByteArray(Charsets.US_ASCII))
        val size = payload.size
        out.write((size ushr 24) and 0xFF)
        out.write((size ushr 16) and 0xFF)
        out.write((size ushr 8) and 0xFF)
        out.write(size and 0xFF)
        out.write(0) // flags
        out.write(0)
        out.write(payload)
    }

    @Test
    fun parseId3v2Stream_skipsLargeApicOver64KbAndReadsTrailingFrames() {
        val frames = ByteArrayOutputStream()
        // 120 KB APIC frame (exceeds legacy 65536-byte cap!)
        val bigCover = ByteArray(120_000) { 0x42 }
        writeFrameV23(frames, "APIC", bigCover)
        // TBPM = 174
        writeFrameV23(frames, "TBPM", byteArrayOf(3) + "174".toByteArray(Charsets.UTF_8))
        // TXXX:TEMPO = stale label "Mid-tempo (~174 BPM)" — must be re-validated to Very Fast
        writeFrameV23(frames, "TXXX", byteArrayOf(3) + "TEMPO\u0000Mid-tempo (~174 BPM)".toByteArray(Charsets.UTF_8))
        // TCON = Metal
        writeFrameV23(frames, "TCON", byteArrayOf(3) + "Metal".toByteArray(Charsets.UTF_8))
        // USLT with non-empty lyrics
        writeFrameV23(frames, "USLT", byteArrayOf(3) + "eng\u0000Hello lyrics".toByteArray(Charsets.UTF_8))

        val bodyBytes = frames.toByteArray()
        val id3 = ByteArrayOutputStream()
        id3.write("ID3".toByteArray(Charsets.US_ASCII))
        id3.write(3) // v2.3
        id3.write(0)
        id3.write(0) // flags
        writeSynchsafe(id3, bodyBytes.size)
        id3.write(bodyBytes)

        val tags = LocalAudioScanner.parseId3v2Stream(ByteArrayInputStream(id3.toByteArray()))
        assertEquals("Very Fast (~174 BPM)", tags.tempo)
        assertEquals("Metal", tags.genre)
        assertTrue(tags.hasLyrics)
    }

    @Test
    fun parseId3v2Stream_doomMetalWithoutBpmValidatesToSlow() {
        val frames = ByteArrayOutputStream()
        writeFrameV23(frames, "TCON", byteArrayOf(3) + "Doom Metal".toByteArray(Charsets.UTF_8))
        writeFrameV23(frames, "TXXX", byteArrayOf(3) + "PARENT_GENRE\u0000Metal".toByteArray(Charsets.UTF_8))
        writeFrameV23(frames, "TXXX", byteArrayOf(3) + "TEMPO\u0000bogus".toByteArray(Charsets.UTF_8))
        val bodyBytes = frames.toByteArray()
        val id3 = ByteArrayOutputStream()
        id3.write("ID3".toByteArray(Charsets.US_ASCII))
        id3.write(3)
        id3.write(0)
        id3.write(0)
        writeSynchsafe(id3, bodyBytes.size)
        id3.write(bodyBytes)

        val tags = LocalAudioScanner.parseId3v2Stream(ByteArrayInputStream(id3.toByteArray()))
        assertEquals("Slow", tags.tempo)
        assertFalse(tags.hasLyrics)
    }

    @Test
    fun parseId3v2Stream_utf16DoubleBomTxxxAndTbpmExtractionAndEmptyBomUslt() {
        fun utf16LeWithBom(s: String): ByteArray =
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)

        val frames = ByteArrayOutputStream()
        // TXXX (encoding 1, UTF-16LE with double BOM): [BOM]TEMPO\0\0[BOM]Fast
        val txxxPayload = byteArrayOf(1) + utf16LeWithBom("TEMPO") + byteArrayOf(0, 0) + utf16LeWithBom("Fast")
        writeFrameV23(frames, "TXXX", txxxPayload)
        // TBPM with "128.0 BPM" (also check non-numeric junk after slash won't concatenate)
        writeFrameV23(frames, "TBPM", byteArrayOf(3) + "128.0/130".toByteArray(Charsets.UTF_8))
        // USLT with UTF-16LE BOM-only empty lyrics
        val usltPayload = byteArrayOf(1) + "eng".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0) + byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        writeFrameV23(frames, "USLT", usltPayload)

        val bodyBytes = frames.toByteArray()
        val id3 = ByteArrayOutputStream()
        id3.write("ID3".toByteArray(Charsets.US_ASCII))
        id3.write(3)
        id3.write(0)
        id3.write(0)
        writeSynchsafe(id3, bodyBytes.size)
        id3.write(bodyBytes)

        val tags = LocalAudioScanner.parseId3v2Stream(ByteArrayInputStream(id3.toByteArray()))
        assertEquals("Fast (~128 BPM)", tags.tempo)
        assertFalse("BOM-only USLT must report hasLyrics = false", tags.hasLyrics)

        // Also test UTF-16LE TXXX:TEMPO = "Fast" WITHOUT TBPM (BOM must be stripped so startsWith("Fast") works)
        val frames2 = ByteArrayOutputStream()
        writeFrameV23(frames2, "TXXX", txxxPayload)
        val body2 = frames2.toByteArray()
        val id3NoBpm = ByteArrayOutputStream()
        id3NoBpm.write("ID3".toByteArray(Charsets.US_ASCII))
        id3NoBpm.write(3)
        id3NoBpm.write(0)
        id3NoBpm.write(0)
        writeSynchsafe(id3NoBpm, body2.size)
        id3NoBpm.write(body2)
        assertEquals("Fast", LocalAudioScanner.parseId3v2Stream(ByteArrayInputStream(id3NoBpm.toByteArray())).tempo)
    }

    @Test
    fun extractUsltTextFromStream_readsUtf8AndUtf16AndReturnsNullWhenMissing() {
        // UTF-8 USLT
        val framesUtf8 = ByteArrayOutputStream()
        writeFrameV23(framesUtf8, "USLT", byteArrayOf(3) + "eng\u0000[00:01.00]Hello world".toByteArray(Charsets.UTF_8))
        val bodyUtf8 = framesUtf8.toByteArray()
        val id3Utf8 = ByteArrayOutputStream()
        id3Utf8.write("ID3".toByteArray(Charsets.US_ASCII))
        id3Utf8.write(3)
        id3Utf8.write(0)
        id3Utf8.write(0)
        writeSynchsafe(id3Utf8, bodyUtf8.size)
        id3Utf8.write(bodyUtf8)
        assertEquals("[00:01.00]Hello world", LocalLyricsReader.extractUsltTextFromStream(ByteArrayInputStream(id3Utf8.toByteArray())))

        // UTF-16 with BOM
        fun utf16LeWithBom(s: String): ByteArray =
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)
        val framesUtf16 = ByteArrayOutputStream()
        writeFrameV23(
            framesUtf16,
            "USLT",
            byteArrayOf(1) + "eng".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0) + utf16LeWithBom("Line one\nLine two")
        )
        val bodyUtf16 = framesUtf16.toByteArray()
        val id3Utf16 = ByteArrayOutputStream()
        id3Utf16.write("ID3".toByteArray(Charsets.US_ASCII))
        id3Utf16.write(3)
        id3Utf16.write(0)
        id3Utf16.write(0)
        writeSynchsafe(id3Utf16, bodyUtf16.size)
        id3Utf16.write(bodyUtf16)
        assertEquals("Line one\nLine two", LocalLyricsReader.extractUsltTextFromStream(ByteArrayInputStream(id3Utf16.toByteArray())))

        // No USLT frame
        val framesNone = ByteArrayOutputStream()
        writeFrameV23(framesNone, "TCON", byteArrayOf(3) + "Rock".toByteArray(Charsets.UTF_8))
        val bodyNone = framesNone.toByteArray()
        val id3None = ByteArrayOutputStream()
        id3None.write("ID3".toByteArray(Charsets.US_ASCII))
        id3None.write(3)
        id3None.write(0)
        id3None.write(0)
        writeSynchsafe(id3None, bodyNone.size)
        id3None.write(bodyNone)
        assertEquals(null, LocalLyricsReader.extractUsltTextFromStream(ByteArrayInputStream(id3None.toByteArray())))
    }

    @Test
    fun id3v24_dataLengthIndicatorFlagSkippedInScannerAndLyricsReader() {
        fun writeFrameV24WithDli(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
            out.write(id.toByteArray(Charsets.US_ASCII))
            val totalSize = payload.size + 4 // +4 bytes for synchsafe data length indicator
            writeSynchsafe(out, totalSize)
            out.write(0) // flags byte 0
            out.write(0x01) // flags byte 1: Data Length Indicator present
            writeSynchsafe(out, payload.size)
            out.write(payload)
        }

        val frames = ByteArrayOutputStream()
        writeFrameV24WithDli(frames, "TBPM", byteArrayOf(3) + "128".toByteArray(Charsets.UTF_8))
        writeFrameV24WithDli(frames, "TCON", byteArrayOf(3) + "House".toByteArray(Charsets.UTF_8))
        writeFrameV24WithDli(frames, "USLT", byteArrayOf(3) + "eng\u0000[00:02.00]DLI Lyric".toByteArray(Charsets.UTF_8))

        val bodyBytes = frames.toByteArray()
        val id3 = ByteArrayOutputStream()
        id3.write("ID3".toByteArray(Charsets.US_ASCII))
        id3.write(4) // v2.4
        id3.write(0)
        id3.write(0)
        writeSynchsafe(id3, bodyBytes.size)
        id3.write(bodyBytes)

        val bytes = id3.toByteArray()
        val tags = LocalAudioScanner.parseId3v2Stream(ByteArrayInputStream(bytes))
        assertEquals("Fast (~128 BPM)", tags.tempo)
        assertEquals("House", tags.genre)
        assertTrue(tags.hasLyrics)

        val uslt = LocalLyricsReader.extractUsltTextFromStream(ByteArrayInputStream(bytes))
        assertEquals("[00:02.00]DLI Lyric", uslt)
    }
}

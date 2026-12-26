package com.rayyan.soundscope.player

import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SortOrder
import com.rayyan.soundscope.player.ui.viewmodel.TrackSortBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryEngineTest {

    private fun track(
        id: Long,
        title: String = "Track $id",
        artist: String = "Artist $id",
        parentGenre: String? = "Pop",
        genre: String? = "Pop",
        styles: String? = genre,
        mood: String? = "Uplifting",
        tags: String? = null,
        tempo: String? = "Mid-tempo (~105 BPM)",
        year: Int? = 2022,
        decade: String? = "2020s",
        aiTagged: Boolean = true,
        liked: Boolean = false
    ) = TrackEntity(
        id = id,
        mediaStoreId = id,
        filePath = "/music/$id.mp3",
        contentUriString = "content://media/$id",
        fileName = "$id.mp3",
        title = title,
        artist = artist,
        album = "Album $id",
        albumId = id,
        releaseYear = year,
        decade = decade,
        parentGenre = parentGenre,
        genre = genre,
        styles = styles,
        mood = mood,
        tags = tags,
        tempo = tempo,
        durationMs = 200_000L,
        isAiTagged = aiTagged,
        isLiked = liked
    )

    @Test
    fun smartMixes_focusAtmosphericCaseInsensitiveAndNoLooseMidTempo() {
        val library = listOf(
            track(1, parentGenre = "Electronic", genre = "Ambient", styles = "Ambient", mood = "focus/atmospheric", tempo = "Slow (~70 BPM)"),
            track(2, parentGenre = "Classical", genre = "Film Score", styles = "Film Score", mood = "Focus/Atmospheric, Dreamy", tempo = "Mid-tempo (~92 BPM)"),
            track(3, parentGenre = "Pop", genre = "Dance Pop", styles = "Dance Pop", mood = "Uplifting, Energetic", tempo = "Mid-tempo (~110 BPM)")
        )
        val mixes = LibraryViewModel.computeSmartMixes(library)
        val deepFocus = mixes.first { it.id == "mood_deep_focus" }
        val focusIds = deepFocus.tracks.map { it.id }.toSet()
        assertTrue(1L in focusIds)
        assertTrue(2L in focusIds)
        assertFalse("Plain Mid-tempo Pop must NOT enter Deep Focus & Flow", 3L in focusIds)

        val focusVibes = mixes.first { it.name == "Focus/Atmospheric Vibes" }
        assertEquals(setOf(1L, 2L), focusVibes.tracks.map { it.id }.toSet())
    }

    @Test
    fun smartMixes_capsAt40SeparatesParentFromStylesAndSplitsEraSensitiveRock() {
        val tracks = mutableListOf<TrackEntity>()
        var id = 1L
        // 12 Classic 1980s Rock, 12 1990s Rock, 12 2020s Rock (3 major decades >= 10 each)
        for (i in 1..12) {
            tracks.add(track(id++, artist = "ClassicRock$i", parentGenre = "Rock", genre = "Classic Rock", year = 1980 + (i % 9), decade = "1980s", mood = "Energetic"))
        }
        for (i in 1..12) {
            tracks.add(track(id++, artist = "NinetyRock$i", parentGenre = "Rock", genre = "Grunge", year = 1993 + (i % 5), decade = "1990s", mood = "Dark"))
        }
        for (i in 1..12) {
            tracks.add(track(id++, artist = "ModernRock$i", parentGenre = "Rock", genre = "Indie Rock", year = 2021 + (i % 4), decade = "2020s", mood = "Melancholic"))
        }
        // Electronic across 1990s & 2020s — must NOT split by era
        for (i in 1..12) {
            tracks.add(track(id++, artist = "OldElec$i", parentGenre = "Electronic", genre = "Synthwave", year = 1995, decade = "1990s", mood = "Dreamy"))
            tracks.add(track(id++, artist = "NewElec$i", parentGenre = "Electronic", genre = "Synthwave", year = 2023, decade = "2020s", mood = "Dreamy"))
        }
        // 55 Pop tracks to verify style/mood/decade caps
        for (i in 1..55) {
            tracks.add(track(id++, artist = "PopArt$i", parentGenre = "Pop", genre = "Synthpop", year = 2022, decade = "2020s", mood = "Uplifting", tempo = "Fast (~126 BPM)"))
        }

        val mixes = LibraryViewModel.computeSmartMixes(tracks)
        assertTrue("Expected era-split Rock mixes", mixes.any { it.id.startsWith("parent_era_") && it.badge == "Rock" })
        assertTrue("Electronic must stay unified cross-era", mixes.any { it.id == "parent_electronic" && it.badge == "All Eras" })
        assertFalse("Style mixes must not duplicate parentGenre", mixes.any { it.id == "style_rock" })

        val synthpopMix = mixes.first { it.id == "style_synthpop" }
        assertTrue("Style mix must cap <= 40, got ${synthpopMix.tracks.size}", synthpopMix.tracks.size <= 40)
        val decMix = mixes.first { it.id == "decade_2020s" }
        assertTrue("Decade mix must cap <= 50, got ${decMix.tracks.size}", decMix.tracks.size <= 50)
    }

    @Test
    fun songRadio_affinityEraConfidenceAntiDoubleCountAndArtistSpacing() {
        val seed = track(
            id = 633,
            title = "...And to Those I Love",
            artist = "\$uicideboy\$",
            parentGenre = "Hip Hop",
            genre = "Cloud Rap",
            styles = "Cloud Rap, Horrorcore",
            mood = "Dark, Dreamy",
            tags = "2020s, Hip Hop, Cloud Rap, Dark, nocturnal, 808",
            tempo = "Slow (~78 BPM)",
            year = 2020,
            decade = "2020s"
        )
        // Descriptor tags must strip structural tokens (decade/parent/genre/styles/mood)
        assertEquals(setOf("nocturnal", "808"), LibraryViewModel.extractDescriptorTags(seed))

        val hipHopMatch = track(2, artist = "Ghostemane", parentGenre = "Hip Hop", genre = "Horrorcore", styles = "Horrorcore, Dark Trap", mood = "Dark, Aggressive", tags = "nocturnal, 808", tempo = "Slow (~82 BPM)")
        val popTrap = track(3, artist = "PopStar", parentGenre = "Pop", genre = "Bedroom Pop", styles = "Bedroom Pop", mood = "Dark, Dreamy", tags = "2020s, Dark", tempo = "Mid-tempo (~100 BPM)")

        val cohesive = LibraryViewModel.computeSongRadio(seed, listOf(seed, popTrap, hipHopMatch), limit = 10, mode = "cohesive", eraMode = "auto")
        assertEquals(633L, cohesive[0].id)
        assertEquals("Cohesive must rank Hip Hop match above Pop", 2L, cohesive[1].id)

        // Cross-genre boosts different family on shared mood + tempo
        val crossMood = track(4, artist = "DarkSynth", parentGenre = "Electronic", genre = "Darkwave", styles = "Darkwave", mood = "Dark, Dreamy", tags = "nocturnal", tempo = "Slow (~80 BPM)")
        val xg = LibraryViewModel.computeSongRadio(seed, listOf(seed, hipHopMatch, crossMood), limit = 10, mode = "cross-genre", eraMode = "auto")
        assertTrue(xg.any { it.id == 4L })

        // Rock era decay: 1980s seed prefers 1980s over 2020s on auto/strict
        val rockSeed = track(10, artist = "Queen", parentGenre = "Rock", genre = "Classic Rock", year = 1980, decade = "1980s", mood = "Energetic")
        val rock80 = track(11, artist = "Journey", parentGenre = "Rock", genre = "Classic Rock", year = 1981, decade = "1980s", mood = "Energetic")
        val rock20 = track(12, artist = "NewBand", parentGenre = "Rock", genre = "Classic Rock", year = 2023, decade = "2020s", mood = "Energetic")
        val rockAuto = LibraryViewModel.computeSongRadio(rockSeed, listOf(rockSeed, rock20, rock80), limit = 10, mode = "cohesive", eraMode = "auto")
        assertEquals(11L, rockAuto[1].id)

        // Artist diversity: max 3 per artist & no consecutive same artist when alternatives exist
        val repeated = buildList {
            add(seed)
            for (i in 1..6) add(track(100L + i, artist = "SameGuy", parentGenre = "Hip Hop", genre = "Cloud Rap", mood = "Dark"))
            for (i in 1..8) add(track(200L + i, artist = "AltArtist$i", parentGenre = "Hip Hop", genre = "Cloud Rap", mood = "Dark"))
        }
        val diversified = LibraryViewModel.computeSongRadio(seed, repeated, limit = 10, mode = "cohesive", eraMode = "auto")
        val sameGuyCount = diversified.count { it.artist == "SameGuy" }
        assertTrue("Expected <= 3 tracks by SameGuy, got $sameGuyCount", sameGuyCount <= 3)
        for (i in 1 until diversified.size) {
            assertNotEquals("Consecutive same artist at index $i", diversified[i - 1].artist, diversified[i].artist)
        }

        // Confidence weighting: unprocessed (isAiTagged=false) mood match must NOT outrank same-family style match
        val confSeed = track(300, artist = "SeedX", parentGenre = "Hip Hop", genre = "Trap", mood = "Dark", aiTagged = false, tempo = "Fast (~130 BPM)")
        val sameFamilyUnproc = track(301, artist = "SameFam", parentGenre = "Hip Hop", genre = "Trap", mood = "Energetic", aiTagged = false, tempo = "Fast (~132 BPM)")
        val diffFamilyMoodUnproc = track(302, artist = "DiffFam", parentGenre = "Jazz", genre = "Bebop", mood = "Dark", aiTagged = false, tempo = "Mid-tempo (~100 BPM)")
        val confRadio = LibraryViewModel.computeSongRadio(confSeed, listOf(confSeed, diffFamilyMoodUnproc, sameFamilyUnproc), limit = 10, mode = "balanced", eraMode = "auto")
        assertEquals(301L, confRadio[1].id)
    }

    @Test
    fun smartMixes_uniqueIdsOnStyleCollisionsAndParentGenreNeverSuppressesEraSplit() {
        val tracks = mutableListOf<TrackEntity>()
        var id = 1L
        // Case-insensitive duplicates ("House"/"house") & punctuation slug collision ("Synth-pop"/"Synth pop")
        tracks.add(track(id++, artist = "A1", parentGenre = "EDM", genre = "House", styles = "House"))
        tracks.add(track(id++, artist = "A2", parentGenre = "edm", genre = "house", styles = "house"))
        tracks.add(track(id++, artist = "A3", parentGenre = "Pop", genre = "Synth-pop", styles = "Synth-pop"))
        tracks.add(track(id++, artist = "A4", parentGenre = "Pop", genre = "Synth pop", styles = "Synth pop"))
        // Raw scanned Rock tracks with parentGenre == genre == "Rock" MUST NOT suppress era-split Rock mixes
        for (i in 1..15) {
            tracks.add(track(id++, artist = "RawRock$i", parentGenre = "Rock", genre = "Rock", styles = "Rock", year = 1982, decade = "1980s"))
        }
        for (i in 1..12) {
            tracks.add(track(id++, artist = "AltRock$i", parentGenre = "Rock", genre = "Grunge", styles = "Grunge", year = 1994, decade = "1990s"))
        }
        for (i in 1..12) {
            tracks.add(track(id++, artist = "IndRock$i", parentGenre = "Rock", genre = "Indie Rock", styles = "Indie Rock", year = 2022, decade = "2020s"))
        }

        val mixes = LibraryViewModel.computeSmartMixes(tracks)
        val ids = mixes.map { it.id }
        assertEquals("SmartMix IDs must be strictly unique for Compose LazyRow keys: $ids", ids.size, ids.toSet().size)
        assertEquals("House and house must merge into one style mix", 1, mixes.count { it.name.equals("House Mix", ignoreCase = true) })
        assertEquals("edm and EDM must merge into one parent mix", 1, mixes.count { it.name.equals("EDM Essentials", ignoreCase = true) })
        assertFalse("Plain parent Rock must be excluded from styleMap", mixes.any { it.id == "style_rock" })
        assertTrue("Era-split Rock mixes must survive raw-scanned Rock tracks", mixes.any { it.id.startsWith("parent_era_") && it.badge == "Rock" })
    }

    @Test
    fun computePlayerFilterOptions_filtersByMoodCaseInsensitively() {
        val library = listOf(
            track(1, title = "Rain", mood = "Melancholic, Dreamy", tempo = "Slow (~76 BPM)"),
            track(2, title = "Sunrise", mood = "Uplifting, Energetic", tempo = "Fast (~124 BPM)"),
            track(3, title = "Nocturne", mood = "dreamy, Dark", tempo = "Mid-tempo (~96 BPM)")
        )
        val (optsAll, filteredAll) = LibraryViewModel.computePlayerFilterOptions(
            all = library,
            query = "",
            decade = null,
            parentGenre = null,
            genre = null,
            subGenre = null,
            tempo = null,
            likedOnly = false
        )
        assertEquals(3, filteredAll.size)
        assertEquals(2, optsAll.moodCounts["Dreamy"])
        assertTrue("Dreamy" in optsAll.availableMoods)
        assertEquals(0, optsAll.activeFilterCount)

        val (optsMood, filteredMood) = LibraryViewModel.computePlayerFilterOptions(
            all = library,
            query = "",
            decade = null,
            parentGenre = null,
            genre = null,
            subGenre = null,
            tempo = null,
            likedOnly = false,
            mood = "dreamy"
        )
        assertEquals(setOf(1L, 3L), filteredMood.map { it.id }.toSet())
        assertEquals(1, optsMood.activeFilterCount)
        assertEquals(listOf("Slow", "Mid-tempo"), optsMood.availableTempos)
    }

    @Test
    fun sortTracks_sortsByTitleYearPlayCountAndOrder() {
        val library = listOf(
            track(1, title = "Zebra", year = 2010).copy(playCount = 2),
            track(2, title = "Alpha", year = 2024).copy(playCount = 15),
            track(3, title = "Middle", year = 1998).copy(playCount = 7)
        )
        assertEquals(
            listOf(2L, 3L, 1L),
            LibraryViewModel.sortTracks(library, TrackSortBy.TITLE, SortOrder.ASC).map { it.id }
        )
        assertEquals(
            listOf(1L, 3L, 2L),
            LibraryViewModel.sortTracks(library, TrackSortBy.TITLE, SortOrder.DESC).map { it.id }
        )
        assertEquals(
            listOf(3L, 1L, 2L),
            LibraryViewModel.sortTracks(library, TrackSortBy.YEAR, SortOrder.ASC).map { it.id }
        )
        assertEquals(
            listOf(2L, 3L, 1L),
            LibraryViewModel.sortTracks(library, TrackSortBy.PLAY_COUNT, SortOrder.DESC).map { it.id }
        )
    }

    @Test
    fun collageCovers_bucketsDurationAndAudioSpecHelpers() {
        val t1 = track(1, parentGenre = "Pop", decade = "2020s").copy(
            albumId = 10L,
            coverUriString = "content://cover/10",
            fileName = "song.flac",
            bitrate = 940
        )
        val t2 = track(2, parentGenre = "Pop", decade = "2020s").copy(
            albumId = 10L, // duplicate albumId must be deduplicated
            coverUriString = "content://cover/10",
            fileName = "song2.mp3",
            bitrate = 320
        )
        val t3 = track(3, parentGenre = "Rock", decade = "1990s").copy(
            albumId = 20L,
            coverUriString = "content://cover/20",
            fileName = "song3.m4a",
            bitrate = 0
        )
        val t4 = track(4, parentGenre = "Rock", decade = "1990s").copy(
            albumId = 30L,
            coverUriString = "content://cover/30",
            fileName = "noext",
            bitrate = 256
        )
        val t5 = track(5, parentGenre = "Jazz", decade = "1980s").copy(
            albumId = 40L,
            coverUriString = "content://cover/40"
        )
        val t6 = track(6, parentGenre = "Jazz", decade = "1980s").copy(
            albumId = 50L,
            coverUriString = "content://cover/50"
        )
        val tNull = track(7).copy(albumId = 0L, coverUriString = null)

        val covers = LibraryViewModel.extractCollageCovers(listOf(tNull, t1, t2, t3, t4, t5, t6))
        assertEquals(
            listOf("content://cover/10", "content://cover/20", "content://cover/30", "content://cover/40"),
            covers
        )

        val mixes = LibraryViewModel.computeSmartMixes(listOf(t1, t2, t3, t4, t5, t6))
        assertTrue(mixes.isNotEmpty())
        assertTrue(mixes.all { it.coverUris.size <= 4 && it.coverUris.all(String::isNotBlank) })

        val genreBuckets = LibraryViewModel.computeParentGenreBuckets(listOf(t1, t2, t3, t4, t5))
        assertEquals("Pop", genreBuckets[0].name)
        assertEquals(2, genreBuckets[0].trackCount)
        assertEquals("content://cover/10", genreBuckets[0].coverUri)

        val decadeBuckets = LibraryViewModel.computeDecadeBuckets(listOf(t1, t3, t5))
        assertEquals(listOf("2020s", "1990s", "1980s"), decadeBuckets.map { it.name })

        assertEquals("366h 35m", LibraryViewModel.formatTotalDuration((366L * 60 + 35) * 60_000L))
        assertEquals("42m", LibraryViewModel.formatTotalDuration(42L * 60_000L))
        assertEquals("2h", LibraryViewModel.formatTotalDuration(2L * 3_600_000L))

        assertEquals("FLAC", t1.fileExtensionLabel())
        assertEquals("940 kbps", t1.formattedBitrate())
        assertEquals("FLAC · 940 kbps", t1.audioSpecBadge())
        assertEquals("M4A", t3.audioSpecBadge())
        assertEquals("256 kbps", t4.audioSpecBadge())
    }
}

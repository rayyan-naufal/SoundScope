package com.rayyan.soundscope.player

import com.rayyan.soundscope.player.data.taxonomy.GenreTaxonomy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenreTaxonomyTest {

    @Test
    fun resolveParentGenre_compoundAndBoundaryFixes() {
        assertEquals("EDM", GenreTaxonomy.resolveParentGenre("uk garage"))
        assertEquals("EDM", GenreTaxonomy.resolveParentGenre("uk garage-pop"))
        assertEquals("EDM", GenreTaxonomy.resolveParentGenre("liquid funk"))
        assertEquals("Latin", GenreTaxonomy.resolveParentGenre("merengue electronico"))
        assertEquals("Hip Hop", GenreTaxonomy.resolveParentGenre("soundcloud rap"))
        assertEquals("Hip Hop", GenreTaxonomy.resolveParentGenre("pop rap"))
        assertEquals("Hip Hop", GenreTaxonomy.resolveParentGenre("emo rap"))
        assertEquals("Hip Hop", GenreTaxonomy.resolveParentGenre("90s emo rap"))
        assertEquals("Folk", GenreTaxonomy.resolveParentGenre("folk-pop"))
        assertEquals("Folk", GenreTaxonomy.resolveParentGenre("indie folk"))
        assertEquals("R&B", GenreTaxonomy.resolveParentGenre("trap-soul"))
        assertEquals("R&B", GenreTaxonomy.resolveParentGenre("pop r&b"))
        assertEquals("Pop", GenreTaxonomy.resolveParentGenre("ukulele pop"))
        assertEquals("Reggae", GenreTaxonomy.resolveParentGenre("rocksteady"))
        assertEquals("Blues", GenreTaxonomy.resolveParentGenre("blues"))
        assertEquals("Blues", GenreTaxonomy.resolveParentGenre("Delta Blues"))
        assertEquals("Country", GenreTaxonomy.resolveParentGenre("bluegrass"))

        // Broad "bass" / "dance" must NOT misclassify unrelated genres
        assertEquals(null, GenreTaxonomy.resolveParentGenre("double bass solo"))
        assertEquals(null, GenreTaxonomy.resolveParentGenre("modern dance score"))
    }

    @Test
    fun lookupGenreMoods_wordBoundaryAndNoReverseCollision() {
        // Plain "Pop" must NOT collide with "bedroom pop" (["Chill", "Dreamy"])
        assertEquals(listOf("Uplifting", "Energetic"), GenreTaxonomy.inferMoodFromGenre("Pop", "Pop"))
        // "garage" must NOT collide with "rage"
        assertEquals(listOf("Party/Groovy", "Energetic"), GenreTaxonomy.lookupGenreMoods("uk garage"))
        assertEquals(listOf("Party/Groovy", "Energetic"), GenreTaxonomy.lookupGenreMoods("uk garage-pop"))
        // "folk-pop" must NOT collide with "k-pop"
        assertEquals(listOf("Chill", "Uplifting"), GenreTaxonomy.lookupGenreMoods("folk-pop"))
        assertEquals(listOf("Dark", "Energetic"), GenreTaxonomy.lookupGenreMoods("soundcloud rap"))
        assertEquals(listOf("Focus/Atmospheric", "Energetic"), GenreTaxonomy.lookupGenreMoods("liquid funk"))
        assertEquals(listOf("Dark", "Romantic"), GenreTaxonomy.lookupGenreMoods("trap-soul"))
    }

    @Test
    fun inferMoodFromStyles_multiStyleAndGenericParentIgnored() {
        val suicideboys = GenreTaxonomy.inferMoodFromStyles(listOf("Cloud Rap", "Horrorcore"), "Hip Hop")
        assertTrue("Expected Dark in $suicideboys", "Dark" in suicideboys || "Aggressive" in suicideboys)
        assertTrue("Expected Dreamy or Aggressive in $suicideboys", "Dreamy" in suicideboys || "Aggressive" in suicideboys)

        // Generic "Pop" ignored when a specific style matches
        val darkPop = GenreTaxonomy.inferMoodFromStyles(listOf("Pop", "Dark Pop"), "Pop")
        assertEquals(listOf("Dark", "Melancholic"), darkPop)
    }

    @Test
    fun normalizeStyles_canonicalizesCasingAndDeduplicates() {
        val norm = GenreTaxonomy.normalizeStyles(
            stylesInput = listOf("Edm", "house", "HOUSE", "rnb"),
            parentGenre = "EDM"
        )
        // Parent "EDM" dropped when >1 styles remain; "rnb" canonicalized to "R&B"
        assertEquals(listOf("house", "R&B"), norm)

        val singleEdm = GenreTaxonomy.normalizeStyles(stylesInput = listOf("Edm"), parentGenre = "EDM")
        assertEquals(listOf("EDM"), singleEdm)
    }

    @Test
    fun bpmToTempo_roundingAndBounds() {
        assertEquals("Slow (~84 BPM)", GenreTaxonomy.bpmToTempo(84.4))
        assertEquals("Mid-tempo (~85 BPM)", GenreTaxonomy.bpmToTempo(84.5))
        assertEquals("Mid-tempo (~118 BPM)", GenreTaxonomy.bpmToTempo(118.4))
        assertEquals("Fast (~119 BPM)", GenreTaxonomy.bpmToTempo(118.5))
        assertEquals("Fast (~145 BPM)", GenreTaxonomy.bpmToTempo(145.4))
        assertEquals("Very Fast (~146 BPM)", GenreTaxonomy.bpmToTempo(145.5))
        assertEquals("Very Fast (~150+ BPM)", GenreTaxonomy.bpmToTempo(150.0, hasPlus = true))
    }

    @Test
    fun inferTempo_bpmValidationRangeGuardAndDoomMetal() {
        assertEquals(
            "Very Fast (~174 BPM)",
            GenreTaxonomy.inferTempo("Drum and Bass", "EDM", existingTempo = "Mid-tempo (~174 BPM)")
        )
        assertEquals(
            "Very Fast (~150+ BPM)",
            GenreTaxonomy.inferTempo("Hyperpop", "Pop", existingTempo = "Fast (~150+ BPM)")
        )
        assertEquals(
            "Fast (~128 BPM)",
            GenreTaxonomy.inferTempo("House", "EDM", existingTempo = "Mid-tempo (~128)")
        )
        // Range strings preserved verbatim
        assertEquals(
            "Fast (~150-160 BPM)",
            GenreTaxonomy.inferTempo("Techno", "EDM", existingTempo = "Fast (~150-160 BPM)")
        )
        // Out-of-bounds BPM ignored
        assertEquals(
            "Mid-tempo",
            GenreTaxonomy.inferTempo("Pop", "Pop", bpm = 450.0, existingTempo = null)
        )
        // Doom Metal MUST resolve to Slow before broad metal/edm rule
        assertEquals("Slow", GenreTaxonomy.inferTempo("Doom Metal", "Metal"))
        assertEquals("Slow", GenreTaxonomy.inferTempoFromStyles(listOf("Proto-Doom Metal"), parentGenreStr = "Metal"))
    }

    @Test
    fun affinityAndEraDecay_symmetryAndSensitivity() {
        assertEquals(1.0, GenreTaxonomy.genreFamilyAffinity("Rock", "rock"), 1e-9)
        assertEquals(0.85, GenreTaxonomy.genreFamilyAffinity("EDM", "Electronic"), 1e-9)
        assertEquals(0.85, GenreTaxonomy.genreFamilyAffinity("Electronic", "EDM"), 1e-9)
        assertEquals(0.70, GenreTaxonomy.genreFamilyAffinity("Rock", "Metal"), 1e-9)
        assertEquals(0.10, GenreTaxonomy.genreFamilyAffinity("Metal", "Jazz"), 1e-9)
        assertEquals(0.0, GenreTaxonomy.genreFamilyAffinity(null, "Rock"), 1e-9)

        assertEquals(11.0, GenreTaxonomy.eraHalfLife("Rock"), 1e-9)
        assertEquals(28.0, GenreTaxonomy.eraHalfLife("Electronic"), 1e-9)

        val rockDecay = GenreTaxonomy.computeEraScore(1980, null, 2020, null, "Rock", "auto")
        val elecDecay = GenreTaxonomy.computeEraScore(1980, null, 2020, null, "Electronic", "auto")
        val allEras = GenreTaxonomy.computeEraScore(1980, null, 2020, null, "Rock", "all")
        val strictDecay = GenreTaxonomy.computeEraScore(1980, null, 2020, null, "Rock", "strict")

        assertTrue("Electronic must decay slower than Rock", elecDecay > rockDecay)
        assertTrue("Strict must decay faster than Auto", strictDecay < rockDecay)
        assertEquals(1.0, allEras, 1e-9)

        // Decade midpoint fallback
        val decScore = GenreTaxonomy.computeEraScore(null, "1980s", null, "1980s", "Rock", "auto")
        assertEquals(1.0, decScore, 1e-9)

        // Mode & era normalizers
        assertEquals("cohesive", GenreTaxonomy.normalizeRadioMode(null))
        assertEquals("balanced", GenreTaxonomy.normalizeRadioMode("BALANCED"))
        assertEquals("cross-genre", GenreTaxonomy.normalizeRadioMode("cross_genre"))
        assertEquals("auto", GenreTaxonomy.normalizeEraMode(null))
        assertEquals("strict", GenreTaxonomy.normalizeEraMode("Strict"))
        assertEquals("all", GenreTaxonomy.normalizeEraMode("all-eras"))
    }
}

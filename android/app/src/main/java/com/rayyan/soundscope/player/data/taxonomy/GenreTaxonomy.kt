package com.rayyan.soundscope.player.data.taxonomy

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * SoundScope canonical 14 parent genres, mood inference, tempo validation,
 * genre affinity matrix, and continuous era decay.
 *
 * Parity source of truth: `src/taxonomy.rs`.
 */
object GenreTaxonomy {

    val CANONICAL_PARENT_GENRES = listOf(
        "EDM",
        "Pop",
        "Rock",
        "Metal",
        "Hip Hop",
        "R&B",
        "Electronic",
        "Latin",
        "Country",
        "Jazz",
        "Classical",
        "Folk",
        "Reggae",
        "Blues"
    )

    val STANDARD_MOODS = listOf(
        "Chill",
        "Energetic",
        "Melancholic",
        "Dark",
        "Dreamy",
        "Uplifting",
        "Romantic",
        "Focus/Atmospheric",
        "Aggressive",
        "Party/Groovy"
    )

    private val PARENT_GENRES_LOOKUP = mapOf(
        "edm" to "EDM",
        "pop" to "Pop",
        "rock" to "Rock",
        "metal" to "Metal",
        "hip hop" to "Hip Hop",
        "hip-hop" to "Hip Hop",
        "hiphop" to "Hip Hop",
        "rap" to "Hip Hop",
        "r&b" to "R&B",
        "rnb" to "R&B",
        "r & b" to "R&B",
        "r and b" to "R&B",
        "rhythm and blues" to "R&B",
        "electronic" to "Electronic",
        "electronic dance music" to "EDM",
        "dance" to "EDM",
        "techno" to "EDM",
        "house" to "EDM",
        "latin" to "Latin",
        "country" to "Country",
        "jazz" to "Jazz",
        "classical" to "Classical",
        "folk" to "Folk",
        "reggae" to "Reggae",
        "blues" to "Blues"
    )

    private val GENRE_TO_PARENT_MAP = mapOf(
        // Rock & subgenres
        "rock" to "Rock",
        "alternative rock" to "Rock",
        "alt rock" to "Rock",
        "indie rock" to "Rock",
        "hard rock" to "Rock",
        "classic rock" to "Rock",
        "album rock" to "Rock",
        "soft rock" to "Rock",
        "pop rock" to "Rock",
        "punk" to "Rock",
        "punk rock" to "Rock",
        "pop punk" to "Rock",
        "post-punk" to "Rock",
        "grunge" to "Rock",
        "post-grunge" to "Rock",
        "britpop" to "Rock",
        "beatlesque" to "Rock",
        "psychedelic rock" to "Rock",
        "progressive rock" to "Rock",
        "prog rock" to "Rock",
        "garage rock" to "Rock",
        "glam rock" to "Rock",
        "new wave" to "Rock",
        "surf rock" to "Rock",
        "southern rock" to "Rock",
        "folk rock" to "Rock",
        "blues rock" to "Rock",
        "roots rock" to "Rock",
        "modern rock" to "Rock",
        "emo" to "Rock",
        "midwest emo" to "Rock",
        "screamo" to "Rock",
        "shoegaze" to "Rock",
        "art rock" to "Rock",
        "math rock" to "Rock",
        "noise rock" to "Rock",
        "gothic rock" to "Rock",
        "goth rock" to "Rock",
        "indie" to "Rock",
        "rap rock" to "Rock",
        "lilith" to "Rock",
        "darkwave" to "Rock",

        // Metal
        "metal" to "Metal",
        "heavy metal" to "Metal",
        "thrash metal" to "Metal",
        "death metal" to "Metal",
        "black metal" to "Metal",
        "power metal" to "Metal",
        "doom metal" to "Metal",
        "nu metal" to "Metal",
        "nu-metal" to "Metal",
        "alternative metal" to "Metal",
        "alt metal" to "Metal",
        "groove metal" to "Metal",
        "metalcore" to "Metal",
        "deathcore" to "Metal",
        "grindcore" to "Metal",
        "glam metal" to "Metal",
        "hair metal" to "Metal",
        "symphonic metal" to "Metal",
        "folk metal" to "Metal",
        "progressive metal" to "Metal",
        "industrial metal" to "Metal",
        "sludge metal" to "Metal",
        "speed metal" to "Metal",
        "djent" to "Metal",

        // Pop
        "pop" to "Pop",
        "dance pop" to "Pop",
        "dance-pop" to "Pop",
        "synth-pop" to "Pop",
        "synthpop" to "Pop",
        "electropop" to "Pop",
        "electro-pop" to "Pop",
        "teen pop" to "Pop",
        "boy band" to "Pop",
        "k-pop" to "Pop",
        "kpop" to "Pop",
        "j-pop" to "Pop",
        "jpop" to "Pop",
        "indie pop" to "Pop",
        "dream pop" to "Pop",
        "chamber pop" to "Pop",
        "art pop" to "Pop",
        "bubblegum pop" to "Pop",
        "sunshine pop" to "Pop",
        "new wave pop" to "Pop",
        "hyperpop" to "Pop",
        "acoustic pop" to "Pop",
        "bedroom pop" to "Pop",
        "dark pop" to "Pop",
        "alt-pop" to "Pop",
        "alt z" to "Pop",
        "sad lo-fi" to "Pop",
        "sped up" to "Pop",
        "slowed" to "Pop",
        "slowed and reverb" to "Pop",
        "ccm" to "Pop",
        "girl group" to "Pop",

        // EDM / Dance
        "edm" to "EDM",
        "dance" to "EDM",
        "club" to "EDM",
        "euro-dance" to "EDM",
        "jungle" to "EDM",
        "house" to "EDM",
        "deep house" to "EDM",
        "tech house" to "EDM",
        "afro house" to "EDM",
        "electro house" to "EDM",
        "progressive house" to "EDM",
        "future house" to "EDM",
        "bass house" to "EDM",
        "diva house" to "EDM",
        "tropical house" to "EDM",
        "acid house" to "EDM",
        "slap house" to "EDM",
        "big room" to "EDM",
        "techno" to "EDM",
        "acid techno" to "EDM",
        "peak time techno" to "EDM",
        "melodic techno" to "EDM",
        "minimal techno" to "EDM",
        "hard techno" to "EDM",
        "industrial techno" to "EDM",
        "trance" to "EDM",
        "psytrance" to "EDM",
        "progressive trance" to "EDM",
        "uplifting trance" to "EDM",
        "vocal trance" to "EDM",
        "dubstep" to "EDM",
        "brostep" to "EDM",
        "melodic dubstep" to "EDM",
        "drum and bass" to "EDM",
        "drum & bass" to "EDM",
        "dnb" to "EDM",
        "liquid dnb" to "EDM",
        "liquid funk" to "EDM",
        "neurofunk" to "EDM",
        "hardstyle" to "EDM",
        "rawstyle" to "EDM",
        "hardcore" to "EDM",
        "happy hardcore" to "EDM",
        "gabber" to "EDM",
        "frenchcore" to "EDM",
        "uptempo" to "EDM",
        "eurodance" to "EDM",
        "hands up" to "EDM",
        "future bass" to "EDM",
        "trap edm" to "EDM",
        "bass music" to "EDM",
        "garage" to "EDM",
        "uk garage" to "EDM",
        "uk garage-pop" to "EDM",
        "speed garage" to "EDM",
        "bassline" to "EDM",
        "breakbeat" to "EDM",
        "big beat" to "EDM",
        "freestyle" to "EDM",
        "amapiano" to "EDM",

        // Hip Hop
        "hip hop" to "Hip Hop",
        "hip-hop" to "Hip Hop",
        "hiphop" to "Hip Hop",
        "jazz rap" to "Hip Hop",
        "midwest hip hop" to "Hip Hop",
        "detroit hip hop" to "Hip Hop",
        "west coast hip hop" to "Hip Hop",
        "atl hip hop" to "Hip Hop",
        "rap" to "Hip Hop",
        "trap" to "Hip Hop",
        "dark trap" to "Hip Hop",
        "trap metal" to "Hip Hop",
        "boom bap" to "Hip Hop",
        "drill" to "Hip Hop",
        "uk drill" to "Hip Hop",
        "gangsta rap" to "Hip Hop",
        "conscious hip hop" to "Hip Hop",
        "cloud rap" to "Hip Hop",
        "soundcloud rap" to "Hip Hop",
        "horrorcore" to "Hip Hop",
        "phonk" to "Hip Hop",
        "drift phonk" to "Hip Hop",
        "crunk" to "Hip Hop",
        "east coast hip hop" to "Hip Hop",
        "west coast rap" to "Hip Hop",
        "southern hip hop" to "Hip Hop",
        "g-funk" to "Hip Hop",
        "grime" to "Hip Hop",
        "emo rap" to "Hip Hop",
        "melodic rap" to "Hip Hop",
        "pop rap" to "Hip Hop",
        "pluggnb" to "Hip Hop",
        "rage" to "Hip Hop",
        "lo-fi hip hop" to "Hip Hop",
        "hardcore hip hop" to "Hip Hop",
        "bboy" to "Hip Hop",

        // R&B / Soul / Funk
        "r&b" to "R&B",
        "contemporary r&b" to "R&B",
        "alternative r&b" to "R&B",
        "alt r&b" to "R&B",
        "bedroom r&b" to "R&B",
        "pop r&b" to "R&B",
        "r&b pop" to "R&B",
        "trap-soul" to "R&B",
        "trap soul" to "R&B",
        "neo soul" to "R&B",
        "neo-soul" to "R&B",
        "soul" to "R&B",
        "classic soul" to "R&B",
        "motown" to "R&B",
        "funk" to "R&B",
        "p-funk" to "R&B",
        "disco" to "R&B",
        "nu-disco" to "R&B",
        "quiet storm" to "R&B",
        "doo-wop" to "R&B",
        "british soul" to "R&B",
        "blue-eyed soul" to "R&B",
        "afrobeats" to "R&B",
        "afropop" to "R&B",
        "afrofusion" to "R&B",
        "afrofuturism" to "R&B",

        // Electronic / Ambient
        "electronic" to "Electronic",
        "electronica" to "Electronic",
        "electroclash" to "Electronic",
        "lo-fi" to "Electronic",
        "ambient" to "Electronic",
        "downtempo" to "Electronic",
        "trip hop" to "Electronic",
        "trip-hop" to "Electronic",
        "chillout" to "Electronic",
        "idm" to "Electronic",
        "synthwave" to "Electronic",
        "chillwave" to "Electronic",
        "vaporwave" to "Electronic",
        "glitch" to "Electronic",
        "industrial" to "Electronic",
        "ebm" to "Electronic",
        "new age" to "Electronic",

        // Latin
        "latin" to "Latin",
        "reggaeton" to "Latin",
        "salsa" to "Latin",
        "bachata" to "Latin",
        "merengue" to "Latin",
        "merengue electronico" to "Latin",
        "cumbia" to "Latin",
        "latin pop" to "Latin",
        "bossa nova" to "Latin",
        "samba" to "Latin",
        "tango" to "Latin",
        "latin rock" to "Latin",
        "mariachi" to "Latin",
        "norteño" to "Latin",
        "flamenco" to "Latin",
        "urbano latino" to "Latin",
        "corridos tumbados" to "Latin",

        // Country
        "country" to "Country",
        "contemporary country" to "Country",
        "country pop" to "Country",
        "country rock" to "Country",
        "outlaw country" to "Country",
        "bluegrass" to "Country",
        "honky tonk" to "Country",
        "americana" to "Country",
        "traditional country" to "Country",
        "alt-country" to "Country",

        // Jazz
        "jazz" to "Jazz",
        "smooth jazz" to "Jazz",
        "vocal jazz" to "Jazz",
        "bebop" to "Jazz",
        "hard bop" to "Jazz",
        "cool jazz" to "Jazz",
        "fusion" to "Jazz",
        "jazz fusion" to "Jazz",
        "swing" to "Jazz",
        "big band" to "Jazz",
        "free jazz" to "Jazz",
        "modal jazz" to "Jazz",
        "acid jazz" to "Jazz",
        "latin jazz" to "Jazz",

        // Classical
        "classical" to "Classical",
        "orchestral" to "Classical",
        "symphony" to "Classical",
        "baroque" to "Classical",
        "romantic classical" to "Classical",
        "opera" to "Classical",
        "chamber music" to "Classical",
        "film score" to "Classical",
        "soundtrack" to "Classical",
        "choral" to "Classical",
        "minimalism" to "Classical",

        // Folk
        "folk" to "Folk",
        "traditional folk" to "Folk",
        "contemporary folk" to "Folk",
        "indie folk" to "Folk",
        "folk-pop" to "Folk",
        "ukulele pop" to "Pop",
        "singer-songwriter" to "Folk",
        "singer/songwriter" to "Folk",
        "celtic" to "Folk",
        "acoustic" to "Folk",
        "hawaiian" to "Folk",

        // Reggae
        "reggae" to "Reggae",
        "roots reggae" to "Reggae",
        "dancehall" to "Reggae",
        "dub" to "Reggae",
        "ska" to "Reggae",
        "rocksteady" to "Reggae",
        "ragga" to "Reggae",

        // Blues
        "blues" to "Blues",
        "delta blues" to "Blues",
        "chicago blues" to "Blues",
        "electric blues" to "Blues",
        "acoustic blues" to "Blues",
        "contemporary blues" to "Blues"
    )

    private val KEYWORD_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("\\bmetal\\b|metalcore|deathcore|grindcore|djent", RegexOption.IGNORE_CASE) to "Metal",
        // Specific compound families before broader single-word rules
        Regex("\\bemo\\s+rap\\b|\\bhip[\\s-]hop\\b|\\brap\\b|\\btrap\\b|\\bdrill\\b|boom bap|crunk|grime|phonk", RegexOption.IGNORE_CASE) to "Hip Hop",
        Regex("\\bindie\\s+folk\\b|\\bfolk\\b|acoustic|singer[\\-\\s]songwriter|celtic", RegexOption.IGNORE_CASE) to "Folk",
        Regex("\\brock\\b|punk|grunge|beatlesque|\\bemo\\b|shoegaze|darkwave", RegexOption.IGNORE_CASE) to "Rock",
        Regex("\\bhouse\\b|\\btechno\\b|\\btrance\\b|\\bedm\\b|eurodance|hardstyle|dubstep|\\bdnb\\b|drum and bass|drum & bass|amapiano", RegexOption.IGNORE_CASE) to "EDM",
        Regex("\\br&b\\b|\\brnb\\b|\\bsoul\\b|\\bfunk\\b|afrobeats|motown", RegexOption.IGNORE_CASE) to "R&B",
        Regex("\\bpop\\b|boy band|k-pop|j-pop", RegexOption.IGNORE_CASE) to "Pop",
        Regex("\\bjazz\\b|bebop|swing\\b", RegexOption.IGNORE_CASE) to "Jazz",
        Regex("\\bcountry\\b|bluegrass|honky tonk|americana", RegexOption.IGNORE_CASE) to "Country",
        Regex("\\bblues\\b", RegexOption.IGNORE_CASE) to "Blues",
        Regex("\\bclassical\\b|orchestral|symphon|baroque|opera", RegexOption.IGNORE_CASE) to "Classical",
        Regex("\\breggae\\b|dancehall|\\bdub\\b|\\bska\\b|rocksteady", RegexOption.IGNORE_CASE) to "Reggae",
        Regex("\\blatin\\b|reggaeton|salsa|bachata|merengue|cumbia|bossa nova|urbano", RegexOption.IGNORE_CASE) to "Latin",
        Regex("\\belectronic\\b|ambient|synthwave|downtempo|vaporwave|industrial|lo-fi", RegexOption.IGNORE_CASE) to "Electronic"
    )

    private val MOOD_SYNONYMS = mapOf(
        "chill" to "Chill",
        "relaxed" to "Chill",
        "calm" to "Chill",
        "laid-back" to "Chill",
        "lo-fi" to "Chill",
        "energetic" to "Energetic",
        "upbeat" to "Energetic",
        "hype" to "Energetic",
        "high energy" to "Energetic",
        "driving" to "Energetic",
        "melancholic" to "Melancholic",
        "sad" to "Melancholic",
        "emotional" to "Melancholic",
        "nostalgic" to "Melancholic",
        "bittersweet" to "Melancholic",
        "dark" to "Dark",
        "moody" to "Dark",
        "brooding" to "Dark",
        "intense" to "Dark",
        "dreamy" to "Dreamy",
        "ethereal" to "Dreamy",
        "hypnotic" to "Dreamy",
        "floating" to "Dreamy",
        "uplifting" to "Uplifting",
        "happy" to "Uplifting",
        "euphoric" to "Uplifting",
        "feel-good" to "Uplifting",
        "inspiring" to "Uplifting",
        "romantic" to "Romantic",
        "sensual" to "Romantic",
        "intimate" to "Romantic",
        "warm" to "Romantic",
        "focus/atmospheric" to "Focus/Atmospheric",
        "focus" to "Focus/Atmospheric",
        "atmospheric" to "Focus/Atmospheric",
        "ambient" to "Focus/Atmospheric",
        "cinematic" to "Focus/Atmospheric",
        "instrumental" to "Focus/Atmospheric",
        "aggressive" to "Aggressive",
        "heavy" to "Aggressive",
        "angry" to "Aggressive",
        "raw" to "Aggressive",
        "cathartic" to "Aggressive",
        "party/groovy" to "Party/Groovy",
        "party" to "Party/Groovy",
        "groovy" to "Party/Groovy",
        "funky" to "Party/Groovy",
        "danceable" to "Party/Groovy",
        "club" to "Party/Groovy"
    )

    private val GENRE_MOOD_MAP: Map<String, List<String>> = mapOf(
        // Metal
        "groove metal" to listOf("Aggressive", "Energetic"),
        "thrash metal" to listOf("Aggressive", "Energetic"),
        "death metal" to listOf("Aggressive", "Dark"),
        "black metal" to listOf("Dark", "Aggressive"),
        "nu metal" to listOf("Aggressive", "Dark"),
        "metalcore" to listOf("Aggressive", "Energetic"),
        "heavy metal" to listOf("Aggressive", "Energetic"),
        "doom metal" to listOf("Dark", "Melancholic"),
        "gothic metal" to listOf("Dark", "Melancholic"),
        "symphonic metal" to listOf("Focus/Atmospheric", "Energetic"),
        "power metal" to listOf("Energetic", "Uplifting"),
        "alternative metal" to listOf("Aggressive", "Dark"),
        "deathcore" to listOf("Aggressive", "Dark"),
        "grindcore" to listOf("Aggressive", "Dark"),
        "industrial metal" to listOf("Aggressive", "Dark"),
        "speed metal" to listOf("Aggressive", "Energetic"),

        // Rock
        "grunge" to listOf("Dark", "Melancholic"),
        "post-grunge" to listOf("Energetic", "Melancholic"),
        "alternative rock" to listOf("Energetic", "Melancholic"),
        "hard rock" to listOf("Energetic", "Aggressive"),
        "classic rock" to listOf("Energetic", "Party/Groovy"),
        "album rock" to listOf("Energetic", "Focus/Atmospheric"),
        "punk rock" to listOf("Aggressive", "Energetic"),
        "punk" to listOf("Aggressive", "Energetic"),
        "pop punk" to listOf("Energetic", "Uplifting"),
        "indie rock" to listOf("Chill", "Melancholic"),
        "post-punk" to listOf("Dark", "Focus/Atmospheric"),
        "darkwave" to listOf("Dark", "Dreamy"),
        "psychedelic rock" to listOf("Dreamy", "Focus/Atmospheric"),
        "progressive rock" to listOf("Focus/Atmospheric", "Energetic"),
        "shoegaze" to listOf("Dreamy", "Focus/Atmospheric"),
        "emo" to listOf("Melancholic", "Aggressive"),
        "screamo" to listOf("Aggressive", "Melancholic"),
        "soft rock" to listOf("Chill", "Romantic"),
        "blues rock" to listOf("Party/Groovy", "Energetic"),
        "southern rock" to listOf("Energetic", "Party/Groovy"),
        "folk rock" to listOf("Chill", "Melancholic"),
        "garage rock" to listOf("Energetic", "Aggressive"),
        "glam rock" to listOf("Party/Groovy", "Energetic"),
        "new wave" to listOf("Energetic", "Dreamy"),
        "surf rock" to listOf("Uplifting", "Party/Groovy"),
        "arena rock" to listOf("Energetic", "Uplifting"),
        "dance rock" to listOf("Party/Groovy", "Energetic"),

        // Pop
        "dance-pop" to listOf("Energetic", "Party/Groovy"),
        "dance pop" to listOf("Energetic", "Party/Groovy"),
        "synth-pop" to listOf("Energetic", "Uplifting"),
        "synthpop" to listOf("Energetic", "Uplifting"),
        "electropop" to listOf("Energetic", "Party/Groovy"),
        "hyperpop" to listOf("Energetic", "Party/Groovy"),
        "teen pop" to listOf("Uplifting", "Energetic"),
        "indie pop" to listOf("Dreamy", "Chill"),
        "dream pop" to listOf("Dreamy", "Melancholic"),
        "bedroom pop" to listOf("Chill", "Dreamy"),
        "dark pop" to listOf("Dark", "Melancholic"),
        "alt-pop" to listOf("Melancholic", "Dreamy"),
        "bubblegum pop" to listOf("Uplifting", "Energetic"),
        "art pop" to listOf("Dreamy", "Focus/Atmospheric"),
        "k-pop" to listOf("Energetic", "Party/Groovy"),
        "j-pop" to listOf("Energetic", "Uplifting"),
        "ballad" to listOf("Melancholic", "Romantic"),
        "adult contemporary" to listOf("Chill", "Romantic"),
        "pop rock" to listOf("Energetic", "Uplifting"),
        "baroque pop" to listOf("Dreamy", "Melancholic"),
        "europop" to listOf("Party/Groovy", "Energetic"),

        // Hip Hop
        "trap" to listOf("Energetic", "Dark"),
        "dark trap" to listOf("Dark", "Aggressive"),
        "trap metal" to listOf("Aggressive", "Dark"),
        "drill" to listOf("Dark", "Aggressive"),
        "uk drill" to listOf("Dark", "Aggressive"),
        "gangsta rap" to listOf("Aggressive", "Dark"),
        "boom bap" to listOf("Chill", "Focus/Atmospheric"),
        "conscious hip hop" to listOf("Focus/Atmospheric", "Chill"),
        "cloud rap" to listOf("Dreamy", "Chill"),
        "ethereal rap" to listOf("Dreamy", "Chill"),
        "emo rap" to listOf("Melancholic", "Dark"),
        "melodic rap" to listOf("Melancholic", "Chill"),
        "horrorcore" to listOf("Dark", "Aggressive"),
        "pluggnb" to listOf("Dreamy", "Chill"),
        "rage" to listOf("Aggressive", "Energetic"),
        "crunk" to listOf("Energetic", "Party/Groovy"),
        "hardcore hip hop" to listOf("Aggressive", "Energetic"),
        "east coast hip hop" to listOf("Focus/Atmospheric", "Energetic"),
        "west coast hip hop" to listOf("Chill", "Party/Groovy"),
        "southern hip hop" to listOf("Energetic", "Party/Groovy"),
        "hip hop" to listOf("Energetic", "Party/Groovy"),
        "rap" to listOf("Energetic", "Dark"),
        "phonk" to listOf("Dark", "Energetic"),

        // R&B
        "contemporary r&b" to listOf("Romantic", "Chill"),
        "alternative r&b" to listOf("Dreamy", "Romantic"),
        "r&b" to listOf("Romantic", "Chill"),
        "neo-soul" to listOf("Chill", "Romantic"),
        "soul" to listOf("Romantic", "Uplifting"),
        "funk" to listOf("Party/Groovy", "Energetic"),
        "disco" to listOf("Party/Groovy", "Energetic"),
        "nu-disco" to listOf("Party/Groovy", "Energetic"),
        "afrobeats" to listOf("Party/Groovy", "Uplifting"),
        "afropop" to listOf("Party/Groovy", "Uplifting"),
        "motown" to listOf("Party/Groovy", "Uplifting"),
        "quiet storm" to listOf("Romantic", "Chill"),
        "doo-wop" to listOf("Romantic", "Uplifting"),

        // EDM
        "house" to listOf("Party/Groovy", "Energetic"),
        "afro house" to listOf("Party/Groovy", "Chill"),
        "electro house" to listOf("Energetic", "Party/Groovy"),
        "deep house" to listOf("Chill", "Focus/Atmospheric"),
        "tech house" to listOf("Party/Groovy", "Focus/Atmospheric"),
        "slap house" to listOf("Energetic", "Party/Groovy"),
        "progressive house" to listOf("Uplifting", "Energetic"),
        "techno" to listOf("Dark", "Energetic"),
        "trance" to listOf("Uplifting", "Energetic"),
        "psytrance" to listOf("Energetic", "Focus/Atmospheric"),
        "eurodance" to listOf("Energetic", "Party/Groovy"),
        "dubstep" to listOf("Aggressive", "Energetic"),
        "drum and bass" to listOf("Energetic", "Focus/Atmospheric"),
        "drum & bass" to listOf("Energetic", "Focus/Atmospheric"),
        "dnb" to listOf("Energetic", "Focus/Atmospheric"),
        "future bass" to listOf("Uplifting", "Energetic"),
        "hardstyle" to listOf("Aggressive", "Energetic"),
        "big room" to listOf("Energetic", "Party/Groovy"),
        "tropical house" to listOf("Chill", "Uplifting"),
        "amapiano" to listOf("Party/Groovy", "Chill"),

        // Electronic
        "ambient" to listOf("Focus/Atmospheric", "Chill"),
        "downtempo" to listOf("Chill", "Focus/Atmospheric"),
        "trip hop" to listOf("Dark", "Chill"),
        "synthwave" to listOf("Dreamy", "Focus/Atmospheric"),
        "chillwave" to listOf("Chill", "Dreamy"),
        "vaporwave" to listOf("Dreamy", "Chill"),
        "industrial" to listOf("Dark", "Aggressive"),
        "idm" to listOf("Focus/Atmospheric", "Chill"),

        // Latin
        "reggaeton" to listOf("Party/Groovy", "Energetic"),
        "salsa" to listOf("Party/Groovy", "Energetic"),
        "bachata" to listOf("Romantic", "Party/Groovy"),
        "cumbia" to listOf("Party/Groovy", "Energetic"),
        "bossa nova" to listOf("Chill", "Romantic"),
        "latin pop" to listOf("Party/Groovy", "Uplifting"),
        "latin rock" to listOf("Energetic", "Party/Groovy"),

        // Country
        "country" to listOf("Chill", "Uplifting"),
        "country pop" to listOf("Uplifting", "Romantic"),
        "country rock" to listOf("Energetic", "Party/Groovy"),
        "bluegrass" to listOf("Energetic", "Uplifting"),
        "americana" to listOf("Chill", "Melancholic"),

        // Jazz
        "jazz" to listOf("Chill", "Focus/Atmospheric"),
        "smooth jazz" to listOf("Chill", "Romantic"),
        "vocal jazz" to listOf("Romantic", "Chill"),
        "bebop" to listOf("Focus/Atmospheric", "Energetic"),
        "swing" to listOf("Party/Groovy", "Energetic"),
        "jazz fusion" to listOf("Focus/Atmospheric", "Energetic"),

        // Classical
        "classical" to listOf("Focus/Atmospheric", "Dreamy"),
        "baroque" to listOf("Focus/Atmospheric", "Uplifting"),
        "romantic classical" to listOf("Melancholic", "Romantic"),
        "film score" to listOf("Focus/Atmospheric", "Dreamy"),
        "soundtrack" to listOf("Focus/Atmospheric", "Dreamy"),
        "orchestral" to listOf("Focus/Atmospheric", "Dreamy"),

        // Folk
        "folk" to listOf("Chill", "Melancholic"),
        "indie folk" to listOf("Melancholic", "Chill"),
        "singer-songwriter" to listOf("Melancholic", "Romantic"),
        "acoustic" to listOf("Chill", "Romantic"),
        "celtic" to listOf("Chill", "Dreamy"),

        // Reggae
        "reggae" to listOf("Chill", "Uplifting"),
        "roots reggae" to listOf("Chill", "Uplifting"),
        "dancehall" to listOf("Party/Groovy", "Energetic"),
        "dub" to listOf("Chill", "Focus/Atmospheric"),
        "ska" to listOf("Energetic", "Party/Groovy"),

        // Blues
        "blues" to listOf("Melancholic", "Chill"),
        "delta blues" to listOf("Melancholic", "Dark"),
        "chicago blues" to listOf("Party/Groovy", "Melancholic"),
        "electric blues" to listOf("Party/Groovy", "Energetic"),

        // Plain parent fallbacks (prevent reversed substring collisions like "pop" -> "bedroom pop")
        "pop" to listOf("Uplifting", "Energetic"),
        "rock" to listOf("Energetic", "Melancholic"),
        "metal" to listOf("Aggressive", "Energetic"),
        "edm" to listOf("Energetic", "Party/Groovy"),
        "electronic" to listOf("Chill", "Focus/Atmospheric"),
        "latin" to listOf("Party/Groovy", "Energetic"),
        "psychedelic doom" to listOf("Dark", "Melancholic"),
        "proto-doom metal" to listOf("Dark", "Aggressive"),
        "funk-pop" to listOf("Party/Groovy", "Uplifting"),
        "soul-pop" to listOf("Romantic", "Uplifting"),
        "piano pop" to listOf("Melancholic", "Romantic"),

        // Compound / sub-genre entries preventing substring or generic-parent collisions
        "uk garage" to listOf("Party/Groovy", "Energetic"),
        "uk garage-pop" to listOf("Party/Groovy", "Energetic"),
        "merengue" to listOf("Party/Groovy", "Energetic"),
        "merengue electronico" to listOf("Party/Groovy", "Energetic"),
        "soundcloud rap" to listOf("Dark", "Energetic"),
        "folk-pop" to listOf("Chill", "Uplifting"),
        "liquid funk" to listOf("Focus/Atmospheric", "Energetic"),
        "trap-soul" to listOf("Dark", "Romantic"),
        "trap soul" to listOf("Dark", "Romantic"),
        "pop rap" to listOf("Energetic", "Party/Groovy"),
        "pop r&b" to listOf("Romantic", "Uplifting"),
        "r&b pop" to listOf("Romantic", "Uplifting"),
        "ukulele pop" to listOf("Chill", "Uplifting"),
        "rocksteady" to listOf("Chill", "Party/Groovy"),
        "alternative pop" to listOf("Melancholic", "Dreamy"),
        "chamber pop" to listOf("Dreamy", "Melancholic"),
        "experimental pop" to listOf("Focus/Atmospheric", "Dreamy"),
        "psychedelic pop" to listOf("Dreamy", "Uplifting"),
        "jangle pop" to listOf("Uplifting", "Chill"),
        "noise pop" to listOf("Energetic", "Dreamy"),
        "hip-pop" to listOf("Party/Groovy", "Energetic"),
        "pop-edm" to listOf("Energetic", "Party/Groovy"),
        "pop-house" to listOf("Party/Groovy", "Uplifting"),
        "pbr&b" to listOf("Dreamy", "Dark"),
        "scandipop" to listOf("Energetic", "Uplifting"),
        "britpop" to listOf("Energetic", "Melancholic"),
        "rockabilly" to listOf("Energetic", "Party/Groovy"),
        "g-funk" to listOf("Chill", "Party/Groovy"),
        "power ballad" to listOf("Melancholic", "Romantic"),
        "piano rock" to listOf("Energetic", "Melancholic"),
        "garage rock revival" to listOf("Energetic", "Aggressive"),
        "indie electronic" to listOf("Chill", "Focus/Atmospheric"),
        "melodic house" to listOf("Uplifting", "Focus/Atmospheric"),
        "ambient hip hop" to listOf("Focus/Atmospheric", "Chill"),
        "experimental hip hop" to listOf("Focus/Atmospheric", "Dark"),
        "soulful hip hop" to listOf("Chill", "Focus/Atmospheric"),
        "rage rap" to listOf("Aggressive", "Energetic"),
        "chicago rap" to listOf("Dark", "Energetic"),
        "trap rap" to listOf("Dark", "Energetic"),
        "dance-rap" to listOf("Party/Groovy", "Energetic"),
        "bubblegum rap" to listOf("Party/Groovy", "Uplifting"),
        "industrial pop" to listOf("Dark", "Energetic"),
        "emo pop" to listOf("Melancholic", "Energetic"),
        "afrobeats fusion" to listOf("Party/Groovy", "Uplifting"),
        "island pop" to listOf("Chill", "Uplifting"),
        "bossa nova pop" to listOf("Chill", "Romantic"),
        "acoustic pop" to listOf("Chill", "Romantic"),
        "new wave revival" to listOf("Energetic", "Dreamy"),
        "trap-pop" to listOf("Dark", "Energetic"),
        "disco-pop" to listOf("Party/Groovy", "Uplifting"),
        "soulful r&b" to listOf("Romantic", "Chill"),
        "retropop" to listOf("Uplifting", "Party/Groovy"),
        "nederpop" to listOf("Uplifting", "Energetic"),
        "countrypolitan" to listOf("Chill", "Romantic"),
        "ectofolk" to listOf("Melancholic", "Chill"),
        "hypertechno" to listOf("Energetic", "Dark"),
        "reggaefied rock" to listOf("Party/Groovy", "Chill")
    )

    private val GENRE_MOOD_SORTED_KEYS: List<Pair<String, List<String>>> =
        GENRE_MOOD_MAP.entries
            .map { it.key to it.value }
            .sortedWith(compareByDescending<Pair<String, List<String>>> { it.first.length }.thenBy { it.first })

    private val PARENT_DEFAULT_MOODS: Map<String, List<String>> = mapOf(
        "EDM" to listOf("Energetic", "Party/Groovy"),
        "Pop" to listOf("Uplifting", "Energetic"),
        "Rock" to listOf("Energetic", "Melancholic"),
        "Metal" to listOf("Aggressive", "Energetic"),
        "Hip Hop" to listOf("Energetic", "Dark"),
        "R&B" to listOf("Romantic", "Chill"),
        "Electronic" to listOf("Chill", "Focus/Atmospheric"),
        "Latin" to listOf("Party/Groovy", "Energetic"),
        "Country" to listOf("Chill", "Uplifting"),
        "Jazz" to listOf("Chill", "Focus/Atmospheric"),
        "Classical" to listOf("Focus/Atmospheric", "Dreamy"),
        "Folk" to listOf("Chill", "Melancholic"),
        "Reggae" to listOf("Chill", "Uplifting"),
        "Blues" to listOf("Melancholic", "Chill")
    )

    private val ID3V1_GENRES = arrayOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
        "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae",
        "Rock", "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks",
        "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion",
        "Trance", "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip",
        "Gospel", "Noise", "Alternative Rock", "Bass", "Soul", "Punk", "Space", "Meditative",
        "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic", "Darkwave",
        "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock",
        "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk", "Jungle",
        "Native American", "Cabaret", "New Wave", "Psychadelic", "Rave", "Showtunes", "Trailer",
        "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll",
        "Hard Rock"
    )

    private val RE_BPM_EXTRACT = Regex("(\\d+(?:\\.\\d+)?)(\\+?)\\s*bpm", RegexOption.IGNORE_CASE)
    private val RE_BPM_PAREN_TILDE = Regex("(?:~\\s*|\\(\\s*~?\\s*)(\\d+(?:\\.\\d+)?)(\\+?)(?:\\s*\\)|\\s*$)")
    private val RE_BPM_RANGE = Regex("\\d+(?:\\.\\d+)?\\s*[-–]\\s*\\d+(?:\\.\\d+)?\\s*bpm", RegexOption.IGNORE_CASE)
    private val RE_TEMPO_VERY_FAST = Regex(
        "\\b(thrash|deathcore|grindcore|breakcore|speed metal|hardstyle|drum and bass|dnb|fast punk|hyperpop|jungle)\\b",
        RegexOption.IGNORE_CASE
    )
    private val RE_TEMPO_FAST = Regex(
        "\\b(house|techno|trance|eurodance|punk|hard rock|dance-pop|dance pop|synth-pop|synthpop|electropop|power metal|dubstep|club|drill|rage|phonk|trap metal)\\b",
        RegexOption.IGNORE_CASE
    )
    private val RE_TEMPO_SLOW = Regex(
        "\\b(ballad|ambient|downtempo|lo-fi|chillout|neo-soul|doom metal|proto-doom|psychedelic doom|doom|slow blues|acoustic|adagio|lullaby|bedroom pop|dream pop|bossa nova|vocal jazz|slowed|cloud rap|shoegaze)\\b",
        RegexOption.IGNORE_CASE
    )

    private val PLAIN_PARENT_TOKENS_LOWER: Set<String> =
        CANONICAL_PARENT_GENRES.map { it.lowercase() }.toSet()

    fun cleanGenre(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val numericMatch = Regex("^\\(?(\\d+)\\)?$").find(trimmed)
        if (numericMatch != null) {
            val idx = numericMatch.groupValues[1].toIntOrNull()
            if (idx != null && idx in ID3V1_GENRES.indices) {
                return ID3V1_GENRES[idx]
            }
        }
        return canonicalizeStyleCasing(trimmed)
    }

    fun canonicalizeParentGenre(value: String?): String? {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) return null
        return PARENT_GENRES_LOOKUP[v.lowercase()]
    }

    fun canonicalizeStyleCasing(value: String): String {
        val trimmed = value.trim()
        return when {
            trimmed.equals("edm", ignoreCase = true) -> "EDM"
            trimmed.equals("r&b", ignoreCase = true) || trimmed.equals("rnb", ignoreCase = true) -> "R&B"
            else -> trimmed
        }
    }

    private fun isPlainParentToken(raw: String): Boolean =
        raw.trim().lowercase() in PLAIN_PARENT_TOKENS_LOWER

    private fun isWordChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '&'

    internal fun containsWordBoundary(haystack: String, needle: String): Boolean {
        if (needle.isEmpty() || haystack.length < needle.length) return false
        var start = 0
        while (start <= haystack.length - needle.length) {
            val idx = haystack.indexOf(needle, startIndex = start)
            if (idx < 0) return false
            val end = idx + needle.length
            val leftOk = idx == 0 || !isWordChar(haystack[idx - 1])
            val rightOk = end == haystack.length || !isWordChar(haystack[end])
            if (leftOk && rightOk) return true
            start = idx + 1
        }
        return false
    }

    /**
     * Resolves Parent Genre, Core Genre, and Subgenre from a raw genre string.
     * Supports composite strings like "Rock; Alternative Rock; Grunge".
     */
    fun resolveHierarchy(rawGenre: String?): Triple<String?, String?, String?> {
        val cleaned = cleanGenre(rawGenre) ?: return Triple(null, null, null)

        if (cleaned.contains(";") || cleaned.contains("/") || cleaned.contains("|")) {
            val parts = cleaned.split(Regex("[;/|]"))
                .map { canonicalizeStyleCasing(it) }
                .filter { it.isNotEmpty() }
            if (parts.size >= 3) {
                val p = parts.firstNotNullOfOrNull { resolveParentGenre(it) } ?: parts[0]
                return Triple(p, parts[1], parts[2])
            } else if (parts.size == 2) {
                val p = resolveParentGenre(parts[0]) ?: resolveParentGenre(parts[1]) ?: parts[0]
                return Triple(p, parts[1], null)
            }
        }

        val parent = resolveParentGenre(cleaned)
        return Triple(parent, cleaned, null)
    }

    fun resolveParentGenre(rawGenre: String?): String? {
        val cleaned = cleanGenre(rawGenre) ?: return null
        val lower = cleaned.lowercase()

        PARENT_GENRES_LOOKUP[lower]?.let { return it }
        GENRE_TO_PARENT_MAP[lower]?.let { return it }

        for ((regex, parent) in KEYWORD_PATTERNS) {
            if (regex.containsMatchIn(lower)) {
                return parent
            }
        }
        return null
    }

    fun lookupGenreMoods(raw: String): List<String>? {
        val g = raw.trim().lowercase()
        if (g.isEmpty()) return null
        GENRE_MOOD_MAP[g]?.let { return it }

        val gNorm = g.replace('-', ' ')
        if (gNorm != g) {
            GENRE_MOOD_MAP[gNorm]?.let { return it }
        }

        // Pass 1: specific sub-genre keys (longest-first word-boundary, excluding plain parent tokens)
        for ((key, moods) in GENRE_MOOD_SORTED_KEYS) {
            if (isPlainParentToken(key)) continue
            val keyNorm = key.replace('-', ' ')
            if (containsWordBoundary(g, key) || containsWordBoundary(gNorm, keyNorm)) {
                return moods
            }
        }
        // Pass 2: plain parent tokens with word boundary (e.g. "90s R&B", "Acid Rock")
        for ((key, moods) in GENRE_MOOD_SORTED_KEYS) {
            if (!isPlainParentToken(key)) continue
            if (containsWordBoundary(g, key) || containsWordBoundary(gNorm, key)) {
                return moods
            }
        }
        return null
    }

    fun inferMoodFromGenre(genreStr: String?, parentGenreStr: String?): List<String> {
        if (!genreStr.isNullOrBlank()) {
            lookupGenreMoods(genreStr)?.let { return it }
        }
        val parentCanon = canonicalizeParentGenre(parentGenreStr)
            ?: resolveParentGenre(genreStr)
            ?: "Pop"
        return PARENT_DEFAULT_MOODS[parentCanon] ?: listOf("Chill")
    }

    /**
     * Combines and ranks mood signals across ALL styles/sub-genres of a track.
     * Generic plain parent tokens (e.g. "Pop") are ignored whenever a more specific style matches.
     */
    fun inferMoodFromStyles(styles: List<String>, parentGenreStr: String?): List<String> {
        val seenStyles = mutableSetOf<String>()
        val specificMatches = mutableListOf<List<String>>()
        val genericMatches = mutableListOf<List<String>>()

        for (raw in styles) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val low = trimmed.lowercase()
            if (!seenStyles.add(low)) continue
            val moods = lookupGenreMoods(trimmed) ?: continue
            if (isPlainParentToken(trimmed)) {
                genericMatches.add(moods)
            } else {
                specificMatches.add(moods)
            }
        }

        val chosenMatches = if (specificMatches.isNotEmpty()) specificMatches else genericMatches
        if (chosenMatches.isEmpty()) {
            val inferredParent = canonicalizeParentGenre(parentGenreStr)
                ?: styles.firstNotNullOfOrNull { resolveParentGenre(it) }
                ?: "Pop"
            return PARENT_DEFAULT_MOODS[inferredParent] ?: listOf("Chill")
        }

        if (chosenMatches.size == 1) {
            return chosenMatches[0]
        }

        val scores = mutableMapOf<String, Int>()
        for (moods in chosenMatches) {
            moods.forEachIndexed { idx, mood ->
                val weight = if (idx == 0) 2 else 1
                scores[mood] = (scores[mood] ?: 0) + weight
            }
        }

        return scores.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(2)
            .map { it.key }
    }

    fun normalizeStyles(
        stylesInput: List<String>? = null,
        fallbackGenre: String? = null,
        fallbackSubGenre: String? = null,
        parentGenre: String? = null
    ): List<String> {
        val rawList = mutableListOf<String>()
        stylesInput?.forEach { s ->
            if (s.isNotBlank()) rawList.add(s.trim())
        }
        fallbackGenre?.split(',', ';', '/')?.forEach { part ->
            val clean = part.trim()
            if (clean.isNotEmpty()) rawList.add(clean)
        }
        fallbackSubGenre?.split(',', ';', '/')?.forEach { part ->
            val clean = part.trim()
            if (clean.isNotEmpty()) rawList.add(clean)
        }

        val parentLower = parentGenre?.trim()?.lowercase().orEmpty()
        val seen = mutableSetOf<String>()
        val cleaned = mutableListOf<String>()
        for (item in rawList) {
            val canon = canonicalizeStyleCasing(item)
            val low = canon.lowercase()
            if (low.isNotEmpty() && seen.add(low)) {
                cleaned.add(canon)
            }
        }

        val filtered = if (cleaned.size > 1 && parentLower.isNotEmpty()) {
            cleaned.filter { it.lowercase() != parentLower }
        } else {
            cleaned
        }
        return filtered.take(4)
    }

    fun normalizeMoods(moodInput: List<String>?): List<String> {
        if (moodInput.isNullOrEmpty()) return emptyList()
        val result = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        for (item in moodInput) {
            for (part in item.split(',', ';')) {
                val clean = part.trim()
                if (clean.isEmpty()) continue
                val low = clean.lowercase()
                val mapped = MOOD_SYNONYMS[low]
                    ?: STANDARD_MOODS.firstOrNull { it.equals(clean, ignoreCase = true) }
                    ?: clean
                val mappedLow = mapped.lowercase()
                if (seen.add(mappedLow)) {
                    result.add(mapped)
                }
                if (result.size >= 2) return result
            }
        }
        return result
    }

    fun computeDecade(year: Int?): String? {
        if (year == null || year < 1900 || year > 2099) return null
        val decadeStart = (year / 10) * 10
        return "${decadeStart}s"
    }

    /**
     * Exact tempo bucket matching aligned with `static/js/utils.js` `matchTempo`.
     */
    fun matchTempo(trackTempo: String?, targetTempo: String): Boolean {
        if (trackTempo.isNullOrBlank()) return false
        val lower = trackTempo.lowercase()
        return when (targetTempo) {
            "Very Fast" -> lower.contains("very fast")
            "Fast" -> lower.contains("fast") && !lower.contains("very fast")
            "Mid-tempo" -> lower.contains("mid")
            "Slow" -> lower.contains("slow")
            else -> false
        }
    }

    fun bpmToTempo(bpm: Double, hasPlus: Boolean = false): String {
        val roundBpm = bpm.roundToInt()
        val bucket = when {
            roundBpm < 85 -> "Slow"
            roundBpm <= 118 -> "Mid-tempo"
            roundBpm <= 145 -> "Fast"
            else -> "Very Fast"
        }
        val plus = if (hasPlus) "+" else ""
        return "$bucket (~$roundBpm$plus BPM)"
    }

    private fun extractBpmAndPlus(raw: String): Pair<Double, Boolean>? {
        if (RE_BPM_RANGE.containsMatchIn(raw)) {
            return null
        }
        val match = RE_BPM_EXTRACT.find(raw) ?: RE_BPM_PAREN_TILDE.find(raw) ?: return null
        val valNum = match.groupValues[1].toDoubleOrNull() ?: return null
        if (!valNum.isFinite() || valNum <= 0.0 || valNum >= 300.0) return null
        val hasPlus = match.groupValues[2] == "+"
        return Pair(valNum, hasPlus)
    }

    fun inferTempo(
        genreStr: String?,
        parentGenreStr: String?,
        bpm: Double? = null,
        existingTempo: String? = null
    ): String {
        val validPrefixes = listOf("Slow", "Mid-tempo", "Fast", "Very Fast")

        if (!existingTempo.isNullOrBlank()) {
            val trimmed = existingTempo.trim()
            extractBpmAndPlus(trimmed)?.let { (parsedBpm, hasPlus) ->
                return bpmToTempo(parsedBpm, hasPlus)
            }
            if (validPrefixes.any { trimmed.startsWith(it) }) {
                return trimmed
            }
        }

        if (bpm != null && bpm.isFinite() && bpm > 0.0 && bpm < 300.0) {
            return bpmToTempo(bpm, false)
        }

        val g = genreStr.orEmpty().lowercase()
        val p = parentGenreStr.orEmpty().lowercase()

        if (RE_TEMPO_VERY_FAST.containsMatchIn(g)) {
            return "Very Fast"
        }
        // Check slow sub-genres (e.g. Doom Metal, Cloud Rap, Ambient, Ballad) BEFORE broad metal/edm rule!
        if (RE_TEMPO_SLOW.containsMatchIn(g)) {
            return "Slow"
        }
        if (p == "metal" || p == "edm" || RE_TEMPO_FAST.containsMatchIn(g)) {
            return "Fast"
        }
        return "Mid-tempo"
    }

    fun inferTempoFromStyles(
        styles: List<String>,
        genreStr: String? = null,
        subGenreStr: String? = null,
        parentGenreStr: String? = null,
        bpm: Double? = null,
        existingTempo: String? = null
    ): String {
        val parts = buildList {
            styles.forEach { if (it.isNotBlank()) add(it.trim()) }
            if (!genreStr.isNullOrBlank()) add(genreStr.trim())
            if (!subGenreStr.isNullOrBlank()) add(subGenreStr.trim())
        }
        return inferTempo(
            genreStr = parts.takeIf { it.isNotEmpty() }?.joinToString(" "),
            parentGenreStr = parentGenreStr,
            bpm = bpm,
            existingTempo = existingTempo
        )
    }

    // --- Phase 3: Genre Affinity Matrix & Continuous Era Decay ---

    fun normalizeRadioMode(mode: String?): String {
        return when (mode?.trim()?.lowercase()?.replace('_', '-')) {
            "balanced" -> "balanced"
            "cross-genre", "crossgenre" -> "cross-genre"
            else -> "cohesive"
        }
    }

    fun normalizeEraMode(era: String?): String {
        return when (era?.trim()?.lowercase()) {
            "strict" -> "strict"
            "all", "all-eras", "all_eras" -> "all"
            else -> "auto"
        }
    }

    /**
     * Symmetric parent-genre affinity in [0.0, 1.0]. Same family = 1.0.
     */
    fun genreFamilyAffinity(a: String?, b: String?): Double {
        fun norm(s: String?): String {
            val raw = s?.trim().orEmpty()
            if (raw.isEmpty()) return ""
            return canonicalizeParentGenre(raw) ?: raw
        }
        val fa = norm(a)
        val fb = norm(b)
        if (fa.isEmpty() || fb.isEmpty()) return 0.0
        if (fa.equals(fb, ignoreCase = true)) return 1.0

        val la = fa.lowercase()
        val lb = fb.lowercase()
        val key = if (la <= lb) la to lb else lb to la

        return when (key) {
            "edm" to "electronic" -> 0.85
            "country" to "folk" -> 0.70
            "metal" to "rock" -> 0.70
            "hip hop" to "r&b" -> 0.65
            "pop" to "r&b" -> 0.65
            "blues" to "rock" -> 0.65
            "blues" to "jazz" -> 0.65
            "edm" to "pop" -> 0.60
            "electronic" to "pop" -> 0.55
            "pop" to "rock" -> 0.55
            "latin" to "pop" -> 0.55
            "latin" to "reggae" -> 0.55
            "jazz" to "r&b" -> 0.55
            "blues" to "r&b" -> 0.55
            "blues" to "country" -> 0.50
            "blues" to "folk" -> 0.50
            "country" to "rock" -> 0.50
            "folk" to "rock" -> 0.50
            "country" to "pop" -> 0.45
            "folk" to "pop" -> 0.45
            "electronic" to "hip hop" -> 0.45
            "edm" to "hip hop" -> 0.45
            "hip hop" to "latin" -> 0.45
            "hip hop" to "reggae" -> 0.45
            "r&b" to "reggae" -> 0.45
            "latin" to "r&b" -> 0.45
            "edm" to "latin" -> 0.40
            "pop" to "reggae" -> 0.40
            "classical" to "jazz" -> 0.40
            "classical" to "electronic" -> 0.35
            "classical" to "folk" -> 0.35
            "jazz" to "pop" -> 0.35
            "hip hop" to "rock" -> 0.35
            "electronic" to "rock" -> 0.35
            "latin" to "rock" -> 0.35
            "reggae" to "rock" -> 0.35
            "hip hop" to "pop" -> 0.30
            "electronic" to "metal" -> 0.25
            "hip hop" to "metal" -> 0.25
            "country" to "hip hop" -> 0.20
            "country" to "edm" -> 0.15
            "country" to "metal" -> 0.15
            "classical" to "edm" -> 0.15
            "classical" to "metal" -> 0.15
            "metal" to "pop" -> 0.15
            "classical" to "hip hop" -> 0.10
            "jazz" to "metal" -> 0.10
            else -> 0.20
        }
    }

    /**
     * Era decay constant τ (years) per genre family.
     * Lower τ = era-sensitive (Rock, Country, R&B, Blues, Folk).
     * Higher τ = era-tolerant (Electronic, EDM, Classical, Jazz).
     */
    fun eraHalfLife(parentGenre: String?): Double {
        return when (canonicalizeParentGenre(parentGenre)) {
            "Rock", "Country", "R&B", "Blues", "Folk" -> 11.0
            "Hip Hop", "Pop", "Metal", "Latin", "Reggae" -> 14.0
            "Electronic", "EDM", "Classical", "Jazz" -> 28.0
            else -> 14.0
        }
    }

    fun decadeMidpoint(decade: String?): Double? {
        val s = decade?.trim()?.lowercase()?.removeSuffix("s") ?: return null
        val year = s.toIntOrNull() ?: return null
        return if (year in 1900..2090) year + 5.0 else null
    }

    fun computeEraScore(
        yearA: Int?,
        decadeA: String?,
        yearB: Int?,
        decadeB: String?,
        family: String?,
        eraMode: String
    ): Double {
        val mode = normalizeEraMode(eraMode)
        if (mode == "all") return 1.0
        val tau = if (mode == "strict") 7.0 else eraHalfLife(family)

        val ya = yearA?.takeIf { it in 1900..2100 }?.toDouble() ?: decadeMidpoint(decadeA)
        val yb = yearB?.takeIf { it in 1900..2100 }?.toDouble() ?: decadeMidpoint(decadeB)
        return if (ya != null && yb != null) {
            exp(-abs(ya - yb) / tau)
        } else {
            0.5
        }
    }
}

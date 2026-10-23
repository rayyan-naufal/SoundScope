package com.rayyan.soundscope.player.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rayyan.soundscope.player.data.local.SoundScopeDatabase
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.repository.MusicRepository
import com.rayyan.soundscope.player.data.scanner.LocalAudioScanner
import com.rayyan.soundscope.player.data.scanner.ScanProgress
import com.rayyan.soundscope.player.data.sync.MetadataSyncManager
import com.rayyan.soundscope.player.data.taxonomy.GenreTaxonomy
import android.net.Uri
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PlayerFilterOptions(
    val availableDecades: List<String> = emptyList(),
    val decadeCounts: Map<String, Int> = emptyMap(),
    val availableParents: List<String> = emptyList(),
    val parentCounts: Map<String, Int> = emptyMap(),
    val availableGenres: List<String> = emptyList(),
    val genreCounts: Map<String, Int> = emptyMap(),
    val availableSubGenres: List<String> = emptyList(),
    val subGenreCounts: Map<String, Int> = emptyMap(),
    val availableTempos: List<String> = emptyList(),
    val tempoCounts: Map<String, Int> = emptyMap(),
    val totalBaseCount: Int = 0,
    val activeFilterCount: Int = 0
)

data class SmartMix(
    val id: String,
    val name: String,
    val subtitle: String,
    val badge: String,
    val category: String, // "style", "mood", "decade"
    val color1: Long,
    val color2: Long,
    val tracks: List<TrackEntity>
)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = SoundScopeDatabase.getDatabase(application)
    private val repository = MusicRepository(
        database.trackDao(),
        database.playlistDao(),
        LocalAudioScanner(application)
    )

    // Master list of all tracks
    val allTracks: StateFlow<List<TrackEntity>> = repository.getAllTracksFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Filter states
    val searchQuery = MutableStateFlow("")
    val selectedDecade = MutableStateFlow<String?>(null)
    val selectedParentGenre = MutableStateFlow<String?>(null)
    val selectedGenre = MutableStateFlow<String?>(null)
    val selectedSubGenre = MutableStateFlow<String?>(null)
    val selectedTempo = MutableStateFlow<String?>(null)
    val isLikedOnly = MutableStateFlow(false)

    // Scan progress state
    private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
    val scanProgress: StateFlow<ScanProgress?> = _scanProgress.asStateFlow()

    // Sync State
    private val _syncResult = MutableStateFlow<MetadataSyncManager.SyncResult?>(null)
    val syncResult: StateFlow<MetadataSyncManager.SyncResult?> = _syncResult.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    // Statistics
    val totalTracksCount = repository.getTotalTrackCountFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val likedTracksCount = repository.getLikedCountFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val recentlyAddedTracks = repository.getRecentlyAddedFlow(15)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val likedTracks = repository.getLikedTracksFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Taxonomy values for HomeScreen
    val distinctParentGenres: StateFlow<List<String>> = repository.getDistinctParentGenresFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val distinctDecades: StateFlow<List<String>> = repository.getDistinctDecadesFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Smart Mixes (Spotify-like Style, Mood, and Decade mixes generated offline)
    val smartMixes: StateFlow<List<SmartMix>> = allTracks
        .map { tracks -> computeSmartMixes(tracks) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _selectedSmartMix = MutableStateFlow<SmartMix?>(null)
    val selectedSmartMix: StateFlow<SmartMix?> = _selectedSmartMix.asStateFlow()

    fun selectSmartMix(mix: SmartMix?) {
        _selectedSmartMix.value = mix
    }

    fun buildSongRadio(seed: TrackEntity, limit: Int = 30): List<TrackEntity> {
        return computeSongRadio(seed, allTracks.value, limit)
    }

    private data class FilterCriteria(
        val decade: String?,
        val parentGenre: String?,
        val genre: String?,
        val subGenre: String?,
        val tempo: String?
    )

    private val taxonomyCriteria = combine(
        selectedDecade,
        selectedParentGenre,
        selectedGenre,
        selectedSubGenre,
        selectedTempo
    ) { decade, parent, genre, subGenre, tempo ->
        FilterCriteria(decade, parent, genre, subGenre, tempo)
    }

    // Combined Cascading Filter Computation (exact match with SoundScope web getPlayerFilterOptions)
    private val filterResult = combine(
        allTracks,
        searchQuery,
        isLikedOnly,
        taxonomyCriteria
    ) { tracks, query, likedOnly, criteria ->
        computePlayerFilterOptions(
            all = tracks,
            query = query,
            decade = criteria.decade,
            parentGenre = criteria.parentGenre,
            genre = criteria.genre,
            subGenre = criteria.subGenre,
            tempo = criteria.tempo,
            likedOnly = likedOnly
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Lazily,
        Pair(PlayerFilterOptions(), emptyList())
    )

    // Expose cascading filter options (with dynamic counts)
    val filterOptions: StateFlow<PlayerFilterOptions> = filterResult
        .map { it.first }
        .stateIn(viewModelScope, SharingStarted.Lazily, PlayerFilterOptions())

    // Expose filtered track list
    val tracks: StateFlow<List<TrackEntity>> = filterResult
        .map { it.second }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Total duration of current filtered tracks
    val filteredDurationMs: StateFlow<Long> = tracks.map { trackList ->
        trackList.sumOf { it.durationMs }
    }.stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    val totalDurationMs = repository.getTotalDurationMsFlow()
        .map { it ?: 0L }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    fun startAudioScan() {
        viewModelScope.launch {
            repository.scanAndSyncTracks().collect { progress ->
                _scanProgress.value = progress
                if (progress.isCompleted) {
                    kotlinx.coroutines.delay(2000)
                    _scanProgress.value = null
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setDecadeFilter(decade: String?) {
        selectedDecade.value = decade
    }

    fun setParentGenreFilter(parent: String?) {
        selectedParentGenre.value = parent
        selectedGenre.value = null
        selectedSubGenre.value = null
    }

    fun setGenreFilter(genre: String?) {
        selectedGenre.value = genre
        selectedSubGenre.value = null
    }

    fun setSubGenreFilter(subGenre: String?) {
        selectedSubGenre.value = subGenre
    }

    fun setTempoFilter(tempo: String?) {
        selectedTempo.value = tempo
    }

    fun setLikedOnlyFilter(likedOnly: Boolean) {
        isLikedOnly.value = likedOnly
    }

    fun clearAllFilters() {
        searchQuery.value = ""
        selectedDecade.value = null
        selectedParentGenre.value = null
        selectedGenre.value = null
        selectedSubGenre.value = null
        selectedTempo.value = null
        isLikedOnly.value = false
    }

    fun toggleLike(track: TrackEntity, isLiked: Boolean) {
        viewModelScope.launch {
            repository.toggleTrackLike(track.id, isLiked)
        }
    }

    companion object {
        private val PALETTE_PAIRS = listOf(
            Pair(0xFFE91429L, 0xFF531118L),
            Pair(0xFF1DB954L, 0xFF0A3D1CL),
            Pair(0xFF8C67ACL, 0xFF2E1E3BL),
            Pair(0xFFE8115BL, 0xFF4F0920L),
            Pair(0xFF1E3264L, 0xFF0B142BL),
            Pair(0xFFE13300L, 0xFF4D1200L),
            Pair(0xFF148A08L, 0xFF073103L),
            Pair(0xFFBC5900L, 0xFF421F00L),
            Pair(0xFF7358FFL, 0xFF21165EL),
            Pair(0xFF0D73ECL, 0xFF052854L)
        )

        fun computeSmartMixes(all: List<TrackEntity>): List<SmartMix> {
            if (all.isEmpty()) return emptyList()
            val result = mutableListOf<SmartMix>()
            var colorIdx = 0

            // 1. Style & Genre Mixes (from stylesList() + parentGenre)
            val styleMap = mutableMapOf<String, MutableList<TrackEntity>>()
            for (t in all) {
                val trackStyles = t.stylesList().toMutableSet()
                if (!t.parentGenre.isNullOrBlank()) trackStyles.add(t.parentGenre)
                for (s in trackStyles) {
                    if (s.isNotBlank()) {
                        styleMap.getOrPut(s) { mutableListOf() }.add(t)
                    }
                }
            }
            val topStyles = styleMap.entries
                .filter { it.value.size >= 2 }
                .sortedByDescending { it.value.size }
                .take(12)

            for ((styleName, list) in topStyles) {
                val (c1, c2) = PALETTE_PAIRS[colorIdx % PALETTE_PAIRS.size]
                colorIdx++
                val artists = list.map { it.artist }.filter { it.isNotBlank() && it != "Unknown Artist" }.distinct().take(3)
                val subtitle = if (artists.isNotEmpty()) "${artists.joinToString(", ")} & lainnya" else "${list.size} lagu pilihan"
                result.add(
                    SmartMix(
                        id = "style_${styleName.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                        name = "$styleName Mix",
                        subtitle = subtitle,
                        badge = "Style Mix",
                        category = "style",
                        color1 = c1,
                        color2 = c2,
                        tracks = list.take(50)
                    )
                )
            }

            // 2. Mood & Vibe Mixes
            val moodDefinitions = listOf(
                Triple("Chill & Relax", "Chill", setOf("chill", "relaxing", "calm", "lo-fi", "ambient", "acoustic")),
                Triple("Energetic Boost", "Energetic", setOf("energetic", "upbeat", "workout", "gym", "running", "hype", "festival")),
                Triple("Late Night & Melancholic", "Melancholic", setOf("melancholic", "sad", "emotional", "late-night-drive", "heartbreak")),
                Triple("Dark & Intense", "Dark", setOf("dark", "aggressive", "heavy", "industrial", "intense")),
                Triple("Dreamy & Atmospheric", "Dreamy", setOf("dreamy", "Focus/Atmospheric", "atmospheric", "ethereal", "spacey", "study")),
                Triple("Feel Good & Uplifting", "Uplifting", setOf("uplifting", "happy", "feel-good", "summer", "sunny")),
                Triple("Party & Club Groove", "Party/Groovy", setOf("party", "groovy", "dance", "club", "disco", "funky")),
                Triple("Romantic Vibes", "Romantic", setOf("romantic", "love", "sensual", "intimate", "slow-jam"))
            )

            for ((title, primaryMood, keywords) in moodDefinitions) {
                val matched = all.filter { t ->
                    val moods = t.moodList().map { it.lowercase() }
                    val tags = t.tagsList().map { it.lowercase() }
                    if (moods.contains(primaryMood.lowercase())) return@filter true
                    if (moods.any { keywords.contains(it) } || tags.any { keywords.contains(it) }) return@filter true
                    if (primaryMood == "Energetic" && (t.tempo?.contains("Fast", ignoreCase = true) == true)) return@filter true
                    if (primaryMood == "Chill" && (t.tempo?.contains("Slow", ignoreCase = true) == true)) return@filter true
                    false
                }
                if (matched.size >= 2) {
                    val (c1, c2) = PALETTE_PAIRS[colorIdx % PALETTE_PAIRS.size]
                    colorIdx++
                    val artists = matched.map { it.artist }.filter { it.isNotBlank() && it != "Unknown Artist" }.distinct().take(3)
                    val subtitle = if (artists.isNotEmpty()) "${artists.joinToString(", ")} & lainnya" else "${matched.size} lagu sesuai mood"
                    result.add(
                        SmartMix(
                            id = "mood_${primaryMood.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                            name = title,
                            subtitle = subtitle,
                            badge = primaryMood,
                            category = "mood",
                            color1 = c1,
                            color2 = c2,
                            tracks = matched.take(50)
                        )
                    )
                }
            }

            // 3. Decade Time Machine Mixes
            val decadeMap = mutableMapOf<String, MutableList<TrackEntity>>()
            for (t in all) {
                val d = t.decade
                if (!d.isNullOrBlank()) {
                    decadeMap.getOrPut(d) { mutableListOf() }.add(t)
                }
            }
            for ((decade, list) in decadeMap.entries.sortedByDescending { it.key }) {
                if (list.size >= 2) {
                    val (c1, c2) = PALETTE_PAIRS[colorIdx % PALETTE_PAIRS.size]
                    colorIdx++
                    val artists = list.map { it.artist }.filter { it.isNotBlank() && it != "Unknown Artist" }.distinct().take(3)
                    val subtitle = if (artists.isNotEmpty()) "Hits era $decade dari ${artists.joinToString(", ")}" else "${list.size} lagu era $decade"
                    result.add(
                        SmartMix(
                            id = "decade_${decade.lowercase()}",
                            name = "Mesin Waktu $decade",
                            subtitle = subtitle,
                            badge = decade,
                            category = "decade",
                            color1 = c1,
                            color2 = c2,
                            tracks = list.take(50)
                        )
                    )
                }
            }

            return result
        }

        fun computeSongRadio(seed: TrackEntity, all: List<TrackEntity>, limit: Int = 30): List<TrackEntity> {
            val seedStyles = seed.stylesList().map { it.lowercase() }.toSet()
            val seedMoods = seed.moodList().map { it.lowercase() }.toSet()
            val seedTags = seed.tagsList().map { it.lowercase() }.toSet()
            val seedParent = seed.parentGenre?.lowercase() ?: ""
            val seedDecade = seed.decade?.lowercase() ?: ""

            val scored = all.filter { it.id != seed.id }.map { cand ->
                var score = 0.0
                val cStyles = cand.stylesList().map { it.lowercase() }
                val cMoods = cand.moodList().map { it.lowercase() }
                val cTags = cand.tagsList().map { it.lowercase() }

                for (s in cStyles) {
                    if (seedStyles.contains(s)) score += 3.0
                }
                for (m in cMoods) {
                    if (seedMoods.contains(m)) score += 2.0
                }
                if (seedParent.isNotEmpty() && cand.parentGenre?.lowercase() == seedParent) {
                    score += 1.5
                }
                for (tg in cTags) {
                    if (seedTags.contains(tg)) score += 0.5
                }
                if (seedDecade.isNotEmpty() && cand.decade?.lowercase() == seedDecade) {
                    score += 0.5
                }
                if (seed.artist.isNotBlank() && cand.artist.equals(seed.artist, ignoreCase = true)) {
                    score += 1.2
                }
                Pair(cand, score)
            }.sortedByDescending { it.second }

            return listOf(seed) + scored.take(limit - 1).map { it.first }
        }

        private fun matchesSearch(track: TrackEntity, query: String): Boolean {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return true
            return track.title.lowercase().contains(q) ||
                    track.artist.lowercase().contains(q) ||
                    track.album.lowercase().contains(q) ||
                    track.fileName.lowercase().contains(q) ||
                    (track.parentGenre?.lowercase()?.contains(q) == true) ||
                    (track.genre?.lowercase()?.contains(q) == true) ||
                    (track.subGenre?.lowercase()?.contains(q) == true) ||
                    (track.decade?.lowercase()?.contains(q) == true) ||
                    track.stylesList().any { it.lowercase().contains(q) } ||
                    track.moodList().any { it.lowercase().contains(q) } ||
                    track.tagsList().any { it.lowercase().contains(q) }
        }

        fun computePlayerFilterOptions(
            all: List<TrackEntity>,
            query: String,
            decade: String?,
            parentGenre: String?,
            genre: String?,
            subGenre: String?,
            tempo: String?,
            likedOnly: Boolean
        ): Pair<PlayerFilterOptions, List<TrackEntity>> {
            // 1. Base tracks respect liked filter and search
            var baseTracks = if (likedOnly) all.filter { it.isLiked } else all
            if (query.isNotBlank()) {
                baseTracks = baseTracks.filter { matchesSearch(it, query) }
            }

            // Decades from base tracks
            val decadeCounts = mutableMapOf<String, Int>()
            for (t in baseTracks) {
                val d = t.decade
                if (!d.isNullOrBlank()) {
                    decadeCounts[d] = (decadeCounts[d] ?: 0) + 1
                }
            }
            val availableDecades = decadeCounts.keys.sortedDescending()
            val validDecade = if (decade != null && decadeCounts.containsKey(decade)) decade else null

            // 2. Parent genres from tracks matching selected decade
            val tracksForParents = if (validDecade != null) {
                baseTracks.filter { it.decade == validDecade }
            } else baseTracks

            val parentCounts = mutableMapOf<String, Int>()
            for (t in tracksForParents) {
                val p = t.parentGenre
                if (!p.isNullOrBlank()) {
                    parentCounts[p] = (parentCounts[p] ?: 0) + 1
                }
            }
            val availableParents = parentCounts.keys.sorted()
            val validParent = if (parentGenre != null && parentCounts.containsKey(parentGenre)) parentGenre else null

            // 3. Core genres / styles from tracks matching decade AND parentGenre
            val tracksForGenres = if (validParent != null) {
                tracksForParents.filter { it.parentGenre == validParent }
            } else tracksForParents

            val genreCounts = mutableMapOf<String, Int>()
            for (t in tracksForGenres) {
                val trackStyles = t.stylesList()
                for (s in trackStyles) {
                    if (s.isNotBlank()) {
                        genreCounts[s] = (genreCounts[s] ?: 0) + 1
                    }
                }
            }
            val availableGenres = genreCounts.keys.sorted()
            val validGenre = if (genre != null && genreCounts.containsKey(genre)) genre else null

            // 4. Sub-genres from tracks matching decade, parentGenre, AND genre/style
            val tracksForSubgenres = if (validGenre != null) {
                tracksForGenres.filter { t ->
                    t.genre == validGenre || t.stylesList().contains(validGenre)
                }
            } else tracksForGenres

            val subGenreCounts = mutableMapOf<String, Int>()
            for (t in tracksForSubgenres) {
                val trackStyles = t.stylesList()
                val secondaryStyles = if (trackStyles.size > 1) trackStyles.drop(1) else listOfNotNull(t.subGenre)
                for (sg in secondaryStyles) {
                    if (sg.isNotBlank() && sg != validGenre) {
                        subGenreCounts[sg] = (subGenreCounts[sg] ?: 0) + 1
                    }
                }
            }
            val availableSubGenres = subGenreCounts.keys.sorted()
            val validSubGenre = if (subGenre != null && subGenreCounts.containsKey(subGenre)) subGenre else null

            // 5. Tempos from tracks matching decade, parentGenre, genre, AND subGenre
            val tracksForTempo = if (validSubGenre != null) {
                tracksForSubgenres.filter { t ->
                    t.subGenre == validSubGenre || t.stylesList().contains(validSubGenre)
                }
            } else tracksForSubgenres

            val tempoCounts = mutableMapOf(
                "Slow" to 0,
                "Mid-tempo" to 0,
                "Fast" to 0,
                "Very Fast" to 0
            )
            for (t in tracksForTempo) {
                val tp = t.tempo ?: continue
                when {
                    GenreTaxonomy.matchTempo(tp, "Very Fast") -> tempoCounts["Very Fast"] = (tempoCounts["Very Fast"] ?: 0) + 1
                    GenreTaxonomy.matchTempo(tp, "Mid-tempo") -> tempoCounts["Mid-tempo"] = (tempoCounts["Mid-tempo"] ?: 0) + 1
                    GenreTaxonomy.matchTempo(tp, "Slow") -> tempoCounts["Slow"] = (tempoCounts["Slow"] ?: 0) + 1
                    GenreTaxonomy.matchTempo(tp, "Fast") -> tempoCounts["Fast"] = (tempoCounts["Fast"] ?: 0) + 1
                }
            }
            val allTemposOrder = listOf("Slow", "Mid-tempo", "Fast", "Very Fast")
            val availableTempos = allTemposOrder.filter { (tempoCounts[it] ?: 0) > 0 }
            val validTempo = if (tempo != null && (tempoCounts[tempo] ?: 0) > 0) tempo else null

            // Active filter count
            var activeCount = 0
            if (query.isNotBlank()) activeCount++
            if (validDecade != null) activeCount++
            if (validParent != null) activeCount++
            if (validGenre != null) activeCount++
            if (validSubGenre != null) activeCount++
            if (validTempo != null) activeCount++
            if (likedOnly) activeCount++

            // 6. Final filtered tracks
            val finalTracks = if (validTempo != null) {
                tracksForTempo.filter { GenreTaxonomy.matchTempo(it.tempo, validTempo) }
            } else {
                tracksForTempo
            }

            val options = PlayerFilterOptions(
                availableDecades = availableDecades,
                decadeCounts = decadeCounts,
                availableParents = availableParents,
                parentCounts = parentCounts,
                availableGenres = availableGenres,
                genreCounts = genreCounts,
                availableSubGenres = availableSubGenres,
                subGenreCounts = subGenreCounts,
                availableTempos = availableTempos,
                tempoCounts = tempoCounts,
                totalBaseCount = baseTracks.size,
                activeFilterCount = activeCount
            )

            return Pair(options, finalTracks)
        }
    }

    // --- Metadata & Likes Sync Actions ---
    fun importMetadata(uri: Uri) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.importMetadataFromUri(uri)
                _syncResult.value = res
            } catch (e: Exception) {
                _syncResult.value = MetadataSyncManager.SyncResult(
                    isSuccess = false,
                    errorMessage = e.message
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun exportLikes(outputStream: OutputStream, onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            try {
                val count = repository.exportLikesToStream(outputStream)
                onComplete?.invoke(count)
            } catch (e: Exception) {
                onComplete?.invoke(0)
            }
        }
    }

    fun importLikes(inputStream: InputStream) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.importLikesFromStream(inputStream)
                _syncResult.value = res
            } catch (e: Exception) {
                _syncResult.value = MetadataSyncManager.SyncResult(
                    isSuccess = false,
                    errorMessage = e.message
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun clearSyncResult() {
        _syncResult.value = null
    }
}

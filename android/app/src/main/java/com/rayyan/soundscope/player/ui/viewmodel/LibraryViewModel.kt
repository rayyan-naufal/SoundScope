package com.rayyan.soundscope.player.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rayyan.soundscope.player.data.local.SoundScopeDatabase
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.preferences.AppPreferences
import com.rayyan.soundscope.player.data.preferences.LibraryScanMode
import com.rayyan.soundscope.player.data.repository.MusicRepository
import com.rayyan.soundscope.player.data.scanner.DeviceAudioFolder
import com.rayyan.soundscope.player.data.scanner.LocalAudioScanner
import com.rayyan.soundscope.player.data.scanner.ScanProgress
import com.rayyan.soundscope.player.data.sync.MetadataSyncManager
import com.rayyan.soundscope.player.data.taxonomy.GenreTaxonomy
import com.rayyan.soundscope.player.player.PlayerManager
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

enum class TrackSortBy {
    TITLE, ARTIST, ALBUM, DATE_ADDED, DURATION, YEAR, PLAY_COUNT
}

enum class SortOrder {
    ASC, DESC
}

data class AlbumGroup(
    val album: String,
    val artist: String,
    val albumId: Long,
    val coverUri: String?,
    val year: Int?,
    val tracks: List<TrackEntity>
)

data class ArtistGroup(
    val artist: String,
    val coverUri: String?,
    val albumCount: Int,
    val tracks: List<TrackEntity>,
    val totalPlays: Int,
    val coverUris: List<String> = LibraryViewModel.extractCollageCovers(tracks)
)

data class FolderGroup(
    val folderPath: String,
    val folderName: String,
    val tracks: List<TrackEntity>,
    val coverUri: String? = tracks.firstNotNullOfOrNull { it.coverUriString?.takeIf(String::isNotBlank) }
)

data class CategoryBucket(
    val name: String,
    val trackCount: Int,
    val coverUri: String?
)

data class PlayerFilterOptions(
    val availableDecades: List<String> = emptyList(),
    val decadeCounts: Map<String, Int> = emptyMap(),
    val availableParents: List<String> = emptyList(),
    val parentCounts: Map<String, Int> = emptyMap(),
    val availableGenres: List<String> = emptyList(),
    val genreCounts: Map<String, Int> = emptyMap(),
    val availableSubGenres: List<String> = emptyList(),
    val subGenreCounts: Map<String, Int> = emptyMap(),
    val availableMoods: List<String> = emptyList(),
    val moodCounts: Map<String, Int> = emptyMap(),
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
    val tracks: List<TrackEntity>,
    val coverUris: List<String> = LibraryViewModel.extractCollageCovers(tracks)
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = SoundScopeDatabase.getDatabase(application)
    private val appPrefs = AppPreferences.getInstance(application)
    private val repository = MusicRepository(
        database.trackDao(),
        database.playlistDao(),
        LocalAudioScanner(application)
    )

    // Master list of all tracks
    val allTracks: StateFlow<List<TrackEntity>> = repository.getAllTracksFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Filter & Sort states
    val searchQuery = MutableStateFlow("")
    val selectedDecade = MutableStateFlow<String?>(null)
    val selectedParentGenre = MutableStateFlow<String?>(null)
    val selectedGenre = MutableStateFlow<String?>(null)
    val selectedSubGenre = MutableStateFlow<String?>(null)
    val selectedMood = MutableStateFlow<String?>(null)
    val selectedTempo = MutableStateFlow<String?>(null)
    val isLikedOnly = MutableStateFlow(false)
    val sortBy = MutableStateFlow(TrackSortBy.TITLE)
    val sortOrder = MutableStateFlow(SortOrder.ASC)

    // Scan progress state
    private var scanJob: Job? = null
    private var hasAutoScannedThisSession = false

    private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
    val scanProgress: StateFlow<ScanProgress?> = _scanProgress.asStateFlow()

    private val _deviceFolders = MutableStateFlow<List<DeviceAudioFolder>>(emptyList())
    val deviceFolders: StateFlow<List<DeviceAudioFolder>> = _deviceFolders.asStateFlow()

    private val _isLoadingFolders = MutableStateFlow(false)
    val isLoadingFolders: StateFlow<Boolean> = _isLoadingFolders.asStateFlow()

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

    val recentlyPlayedTracks: StateFlow<List<TrackEntity>> = repository.getRecentlyPlayedFlow(20)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val likedTracks = repository.getLikedTracksFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Grouped library views
    val albums: StateFlow<List<AlbumGroup>> = allTracks
        .debounce(150)
        .map { trackList ->
            trackList
                .groupBy { t ->
                    if (t.albumId > 0L) "id:${t.albumId}"
                    else "name:${t.album.ifBlank { "Unknown Album" }.lowercase()}"
                }
                .values
                .map { group ->
                    val sortedTracks = group.sortedBy { it.title.lowercase() }
                    val first = sortedTracks.first()
                    val distinctArtists = sortedTracks
                        .map { primaryArtistForTrack(it) }
                        .filter { it != "Unknown Artist" }
                        .distinctBy { it.lowercase() }
                    val albumArtist = when {
                        distinctArtists.size > 1 -> "Various Artists"
                        distinctArtists.size == 1 -> distinctArtists.first()
                        else -> first.artist.ifBlank { "Unknown Artist" }
                    }
                    AlbumGroup(
                        album = first.album.ifBlank { "Unknown Album" },
                        artist = albumArtist,
                        albumId = first.albumId,
                        coverUri = sortedTracks.firstNotNullOfOrNull { it.coverUriString?.takeIf(String::isNotBlank) },
                        year = sortedTracks.firstNotNullOfOrNull { it.releaseYear },
                        tracks = sortedTracks
                    )
                }
                .sortedBy { it.album.lowercase() }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val artists: StateFlow<List<ArtistGroup>> = allTracks
        .debounce(150)
        .map { trackList ->
            trackList
                .groupBy { it.artist.ifBlank { "Unknown Artist" }.lowercase() }
                .values
                .map { group ->
                    val sortedTracks = group.sortedBy { it.title.lowercase() }
                    val first = sortedTracks.first()
                    val distinctAlbums = sortedTracks.map { it.album.ifBlank { "Unknown Album" }.lowercase() }.distinct().size
                    val covers = extractCollageCovers(sortedTracks)
                    ArtistGroup(
                        artist = first.artist.ifBlank { "Unknown Artist" },
                        coverUri = covers.firstOrNull(),
                        albumCount = distinctAlbums,
                        tracks = sortedTracks,
                        totalPlays = sortedTracks.sumOf { it.playCount },
                        coverUris = covers
                    )
                }
                .sortedBy { it.artist.lowercase() }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val topArtists: StateFlow<List<ArtistGroup>> = artists
        .map { artistList ->
            artistList
                .sortedWith(
                    compareByDescending<ArtistGroup> { it.totalPlays }
                        .thenByDescending { it.tracks.size }
                        .thenBy { it.artist.lowercase() }
                )
                .take(10)
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val folders: StateFlow<List<FolderGroup>> = allTracks
        .debounce(150)
        .map { trackList ->
            trackList
                .groupBy { t ->
                    t.filePath.takeIf(String::isNotBlank)?.let { File(it).parent }?.takeIf(String::isNotBlank)
                        ?: "Unknown"
                }
                .map { (path, group) ->
                    val name = File(path).name.ifBlank { path }
                    val sorted = group.sortedBy { it.title.lowercase() }
                    FolderGroup(
                        folderPath = path,
                        folderName = name,
                        tracks = sorted,
                        coverUri = sorted.firstNotNullOfOrNull { it.coverUriString?.takeIf(String::isNotBlank) }
                    )
                }
                .sortedBy { it.folderName.lowercase() }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Taxonomy values & summary buckets for HomeScreen / Browse
    val distinctParentGenres: StateFlow<List<String>> = repository.getDistinctParentGenresFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val distinctDecades: StateFlow<List<String>> = repository.getDistinctDecadesFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val parentGenreBuckets: StateFlow<List<CategoryBucket>> = allTracks
        .debounce(150)
        .map { tracks -> computeParentGenreBuckets(tracks) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val decadeBuckets: StateFlow<List<CategoryBucket>> = allTracks
        .debounce(150)
        .map { tracks -> computeDecadeBuckets(tracks) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val quickResumeTracks: StateFlow<List<TrackEntity>> = combine(
        recentlyPlayedTracks,
        recentlyAddedTracks
    ) { played, added ->
        val picked = mutableListOf<TrackEntity>()
        val seenKeys = HashSet<String>()
        fun tryAdd(candidates: List<TrackEntity>) {
            for (t in candidates) {
                if (picked.size >= 2) break
                val key = if (t.albumId > 0L) "alb:${t.albumId}" else "trk:${t.id}"
                if (seenKeys.add(key)) {
                    picked.add(t)
                }
            }
        }
        tryAdd(played)
        if (picked.size < 2) {
            tryAdd(added)
        }
        picked
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Smart Mixes (Spotify-like Style, Mood, and Decade mixes generated offline)
    val smartMixes: StateFlow<List<SmartMix>> = allTracks
        .debounce(150)
        .map { tracks -> computeSmartMixes(tracks) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val styleMixes: StateFlow<List<SmartMix>> = smartMixes
        .map { list -> list.filter { it.category == "style" } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val moodMixes: StateFlow<List<SmartMix>> = smartMixes
        .map { list -> list.filter { it.category == "mood" } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val decadeMixes: StateFlow<List<SmartMix>> = smartMixes
        .map { list -> list.filter { it.category == "decade" } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _selectedSmartMixId = MutableStateFlow<String?>(null)
    private val _selectedSmartMixSnapshot = MutableStateFlow<SmartMix?>(null)

    val selectedSmartMix: StateFlow<SmartMix?> = combine(
        _selectedSmartMixId,
        smartMixes,
        _selectedSmartMixSnapshot
    ) { selectedId, liveMixes, snapshot ->
        if (selectedId == null) null
        else liveMixes.firstOrNull { it.id == selectedId } ?: snapshot
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    fun selectSmartMix(mix: SmartMix?) {
        _selectedSmartMixId.value = mix?.id
        _selectedSmartMixSnapshot.value = mix
    }

    // Radio tuning preferences (persisted via AppPreferences)
    val radioMode = MutableStateFlow(GenreTaxonomy.normalizeRadioMode(appPrefs.radioMode.value))
    val radioEraMode = MutableStateFlow(GenreTaxonomy.normalizeEraMode(appPrefs.radioEraMode.value))

    fun setRadioMode(mode: String) {
        val normalized = GenreTaxonomy.normalizeRadioMode(mode)
        radioMode.value = normalized
        appPrefs.setRadioMode(normalized)
    }

    fun setRadioEraMode(era: String) {
        val normalized = GenreTaxonomy.normalizeEraMode(era)
        radioEraMode.value = normalized
        appPrefs.setRadioEraMode(normalized)
    }

    fun buildSongRadio(
        seed: TrackEntity,
        limit: Int = 30,
        mode: String = radioMode.value,
        eraMode: String = radioEraMode.value
    ): List<TrackEntity> {
        return computeSongRadio(seed, allTracks.value, limit, mode, eraMode)
    }

    private data class FilterCriteria(
        val decade: String?,
        val parentGenre: String?,
        val genre: String?,
        val subGenre: String?,
        val mood: String?,
        val tempo: String?
    )

    private val taxonomyCriteria = combine(
        combine(selectedDecade, selectedParentGenre, selectedGenre) { decade, parent, genre ->
            Triple(decade, parent, genre)
        },
        combine(selectedSubGenre, selectedMood, selectedTempo) { subGenre, mood, tempo ->
            Triple(subGenre, mood, tempo)
        }
    ) { (decade, parent, genre), (subGenre, mood, tempo) ->
        FilterCriteria(decade, parent, genre, subGenre, mood, tempo)
    }

    // Combined Cascading Filter Computation on background dispatcher (exact match with SoundScope web)
    private val debouncedSearchQuery = searchQuery.debounce { query ->
        if (query.isBlank()) 0L else 120L
    }

    private val filterResult = combine(
        allTracks,
        debouncedSearchQuery,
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
            likedOnly = likedOnly,
            mood = criteria.mood
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.Lazily,
            Pair(PlayerFilterOptions(), emptyList())
        )

    // Expose cascading filter options (with dynamic counts)
    val filterOptions: StateFlow<PlayerFilterOptions> = filterResult
        .map { it.first }
        .stateIn(viewModelScope, SharingStarted.Lazily, PlayerFilterOptions())

    // Expose filtered & sorted track list
    val tracks: StateFlow<List<TrackEntity>> = combine(
        filterResult,
        sortBy,
        sortOrder
    ) { (_, filtered), sort, order ->
        sortTracks(filtered, sort, order)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Expose all tracks sorted for LibraryScreen's Tracks tab
    val allTracksSorted: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        sortBy,
        sortOrder
    ) { list, sort, order ->
        sortTracks(list, sort, order)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Total duration of current filtered tracks
    val filteredDurationMs: StateFlow<Long> = tracks.map { trackList ->
        trackList.sumOf { it.durationMs }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    val totalDurationMs = repository.getTotalDurationMsFlow()
        .map { it ?: 0L }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    fun startAudioScan(incremental: Boolean = false) {
        if (scanJob?.isActive == true) return
        val includedFolders = appPrefs.selectedFolders.value
        scanJob = viewModelScope.launch {
            try {
                repository.scanAndSyncTracks(
                    includedFolders = includedFolders,
                    incremental = incremental
                ).collect { progress ->
                    _scanProgress.value = progress
                    if (progress.isCompleted) {
                        kotlinx.coroutines.delay(2000)
                        _scanProgress.value = null
                    }
                }
            } catch (e: CancellationException) {
                _scanProgress.value = null
                throw e
            } catch (_: Exception) {
                _scanProgress.value = null
            } finally {
                scanJob = null
            }
        }
    }

    fun maybeAutoScanOnLaunch() {
        if (hasAutoScannedThisSession) return
        hasAutoScannedThisSession = true
        viewModelScope.launch {
            val isDbEmpty = repository.getTotalTrackCount() == 0
            if (isDbEmpty || appPrefs.scanMode.value == LibraryScanMode.AUTO_ON_LAUNCH) {
                startAudioScan(incremental = !isDbEmpty)
            }
        }
    }

    fun loadDeviceFolders() {
        if (_isLoadingFolders.value) return
        viewModelScope.launch {
            _isLoadingFolders.value = true
            try {
                _deviceFolders.value = repository.discoverAudioFolders()
            } finally {
                _isLoadingFolders.value = false
            }
        }
    }

    fun pruneTracksOutsideSelectedFolders(onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val deletedCount = repository.pruneTracksOutsideFolders(appPrefs.selectedFolders.value)
            withContext(Dispatchers.Main) {
                onDone(deletedCount)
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

    fun setMoodFilter(mood: String?) {
        selectedMood.value = mood
    }

    fun setTempoFilter(tempo: String?) {
        selectedTempo.value = tempo
    }

    fun setLikedOnlyFilter(likedOnly: Boolean) {
        isLikedOnly.value = likedOnly
    }

    fun setSortBy(sort: TrackSortBy) {
        sortBy.value = sort
    }

    fun setSortOrder(order: SortOrder) {
        sortOrder.value = order
    }

    fun toggleSortOrder() {
        sortOrder.value = if (sortOrder.value == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
    }

    fun clearAllFilters() {
        searchQuery.value = ""
        selectedDecade.value = null
        selectedParentGenre.value = null
        selectedGenre.value = null
        selectedSubGenre.value = null
        selectedMood.value = null
        selectedTempo.value = null
        isLikedOnly.value = false
    }

    fun toggleLike(track: TrackEntity, isLiked: Boolean) {
        PlayerManager.syncTrackLiked(track.id, isLiked)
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

        private const val STYLE_CAP = 40
        private const val MOOD_CAP = 40
        private const val DECADE_CAP = 50
        private const val MAX_PER_ARTIST_MIX = 3

        /**
         * Extracts up to [maxCount] distinct non-blank cover URIs from [tracks],
         * deduplicating by albumId (when > 0) and URI string for crisp 2x2 collage artwork.
         */
        fun extractCollageCovers(tracks: List<TrackEntity>, maxCount: Int = 4): List<String> {
            if (tracks.isEmpty() || maxCount <= 0) return emptyList()
            val out = ArrayList<String>(maxCount)
            val seenAlbums = HashSet<Long>(maxCount)
            val seenUris = HashSet<String>(maxCount)
            for (t in tracks) {
                val uri = t.coverUriString?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (t.albumId > 0L && !seenAlbums.add(t.albumId)) continue
                if (!seenUris.add(uri)) continue
                out.add(uri)
                if (out.size >= maxCount) break
            }
            return out
        }

        /** Formats total library duration cleanly for headers (e.g. "366h 35m" or "42m"). */
        fun formatTotalDuration(durationMs: Long): String {
            val totalMinutes = (durationMs.coerceAtLeast(0L)) / 60_000L
            val hours = totalMinutes / 60L
            val minutes = totalMinutes % 60L
            return when {
                hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
                hours > 0L -> "${hours}h"
                else -> "${minutes}m"
            }
        }

        fun computeParentGenreBuckets(tracks: List<TrackEntity>): List<CategoryBucket> {
            if (tracks.isEmpty()) return emptyList()
            val groups = LinkedHashMap<String, MutableList<TrackEntity>>()
            for (t in tracks) {
                val p = t.parentGenre?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                groups.getOrPut(p) { mutableListOf() }.add(t)
            }
            return groups.entries
                .map { (name, list) ->
                    CategoryBucket(
                        name = name,
                        trackCount = list.size,
                        coverUri = list.firstNotNullOfOrNull { it.coverUriString?.takeIf(String::isNotBlank) }
                    )
                }
                .sortedWith(compareByDescending<CategoryBucket> { it.trackCount }.thenBy { it.name })
        }

        fun computeDecadeBuckets(tracks: List<TrackEntity>): List<CategoryBucket> {
            if (tracks.isEmpty()) return emptyList()
            val groups = LinkedHashMap<String, MutableList<TrackEntity>>()
            for (t in tracks) {
                val d = t.decade?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                groups.getOrPut(d) { mutableListOf() }.add(t)
            }
            return groups.entries
                .map { (name, list) ->
                    CategoryBucket(
                        name = name,
                        trackCount = list.size,
                        coverUri = list.firstNotNullOfOrNull { it.coverUriString?.takeIf(String::isNotBlank) }
                    )
                }
                .sortedByDescending { it.name }
        }

        internal fun primaryArtistForTrack(t: TrackEntity): String {
            val clean = t.artist.trim()
            if (clean.isEmpty()) return "Unknown Artist"
            val separators = listOf(" feat. ", " ft. ", " Feat. ", " Ft. ", " / ", ", ")
            for (sep in separators) {
                val idx = clean.indexOf(sep)
                if (idx > 0) {
                    val first = clean.substring(0, idx).trim()
                    if (first.isNotEmpty()) return first
                }
            }
            return clean
        }

        private fun tempoBucket(tempo: String?): String {
            val low = tempo?.trim()?.lowercase().orEmpty()
            if (low.isEmpty()) return ""
            return when {
                low.contains("very fast") -> "very fast"
                low.contains("fast") -> "fast"
                low.contains("mid") -> "mid"
                low.contains("slow") -> "slow"
                else -> ""
            }
        }

        private fun tempoSimilarity(a: String, b: String): Double {
            fun rank(s: String): Int? = when (s) {
                "slow" -> 0
                "mid" -> 1
                "fast" -> 2
                "very fast" -> 3
                else -> null
            }
            val ra = rank(a) ?: return 0.0
            val rb = rank(b) ?: return 0.0
            return when (abs(ra - rb)) {
                0 -> 1.0
                1 -> 0.35
                2 -> -0.15
                else -> -0.40
            }
        }

        private fun trackYearOrMid(t: TrackEntity): Int? {
            val y = t.releaseYear
            if (y != null && y in 1900..2100) return y
            return GenreTaxonomy.decadeMidpoint(t.decade)?.toInt()
        }

        /**
         * Extracts ONLY descriptor/texture/context tags, stripping structural tokens already
         * scored via decade, parentGenre, genre, subGenre, styles, and mood (no double-counting).
         */
        internal fun extractDescriptorTags(t: TrackEntity): Set<String> {
            val excluded = mutableSetOf<String>()
            fun addEx(v: String?) {
                val low = v?.trim()?.lowercase().orEmpty()
                if (low.isNotEmpty()) excluded.add(low)
            }
            addEx(t.decade)
            addEx(t.parentGenre)
            addEx(t.genre)
            t.subGenre?.split(',', ';', '/')?.forEach { addEx(it) }
            t.stylesList().forEach { addEx(it) }
            t.moodList().forEach { addEx(it) }

            return t.tagsList()
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() && it !in excluded }
                .toSet()
        }

        private fun diversifyAndCap(
            scoredInput: List<Pair<Double, TrackEntity>>,
            cap: Int,
            maxPerArtist: Int
        ): List<TrackEntity> {
            val scored = scoredInput.sortedWith(
                compareByDescending<Pair<Double, TrackEntity>> { it.first }
                    .thenByDescending { it.second.isLiked }
                    .thenBy { it.second.id }
            ).toMutableList()

            val chosen = mutableListOf<TrackEntity>()
            val artistCounts = mutableMapOf<String, Int>()
            var lastArtist = ""

            while (chosen.size < cap && scored.isNotEmpty()) {
                val scanWindow = minOf(scored.size, 80)
                // Pass 1: strictly avoid consecutive same artist AND enforce maxPerArtist cap
                var pickIdx: Int? = null
                for (i in 0 until scanWindow) {
                    val art = primaryArtistForTrack(scored[i].second).lowercase()
                    val cnt = artistCounts[art] ?: 0
                    if (cnt < maxPerArtist && (art != lastArtist || lastArtist.isEmpty())) {
                        pickIdx = i
                        break
                    }
                }
                // Pass 2: allow consecutive only if no alternative under cap
                if (pickIdx == null) {
                    for (i in 0 until scanWindow) {
                        val art = primaryArtistForTrack(scored[i].second).lowercase()
                        val cnt = artistCounts[art] ?: 0
                        if (cnt < maxPerArtist) {
                            pickIdx = i
                            break
                        }
                    }
                }
                // Pass 3: avoid consecutive even if over cap; stop if only repeating & already plentiful
                val idx = if (pickIdx != null) {
                    pickIdx
                } else {
                    if (chosen.size >= 15) break
                    (0 until scanWindow).firstOrNull {
                        primaryArtistForTrack(scored[it].second).lowercase() != lastArtist
                    } ?: 0
                }

                val (_, trk) = scored.removeAt(idx)
                val art = primaryArtistForTrack(trk).lowercase()
                artistCounts[art] = (artistCounts[art] ?: 0) + 1
                lastArtist = art
                chosen.add(trk)
            }

            return chosen
        }

        private fun formatEraClusterLabel(parent: String, decades: List<String>, bucket: String): Pair<String, String> {
            val decs = decades.distinct().sorted()
            val shortSpan = when {
                decs.size >= 2 -> {
                    val first = decs.first().removePrefix("19").removePrefix("20")
                    val last = decs.last().removePrefix("19").removePrefix("20")
                    "$first–$last"
                }
                decs.size == 1 -> decs.first().removePrefix("19").removePrefix("20")
                else -> ""
            }
            return when (bucket) {
                "classic" -> "$shortSpan Classic $parent".trim() to "classic_${parent.lowercase()}"
                "mid" -> "$shortSpan $parent".trim() to "mid_${parent.lowercase()}"
                else -> "Modern $parent" to "modern_${parent.lowercase()}"
            }
        }

        private fun sampleArtistsPhrase(tracks: List<TrackEntity>, fallback: String): String {
            val artists = tracks.map { primaryArtistForTrack(it) }
                .filter { it != "Unknown Artist" }
                .distinctBy { it.lowercase() }
                .take(3)
            return if (artists.isEmpty()) fallback else "${artists.joinToString(", ")} & more"
        }

        private fun hasMoodIgnoreCase(t: TrackEntity, names: Set<String>): Boolean {
            return t.moodList().any { m -> names.any { it.equals(m, ignoreCase = true) } }
        }

        private fun primaryMoodIsIgnoreCase(t: TrackEntity, names: Set<String>): Boolean {
            val first = t.moodList().firstOrNull() ?: return false
            return names.any { it.equals(first, ignoreCase = true) }
        }

        private fun anyStyleMatches(t: TrackEntity, keywords: List<String>): Boolean {
            val hay = buildString {
                if (!t.genre.isNullOrBlank()) append(t.genre.lowercase()).append(' ')
                if (!t.subGenre.isNullOrBlank()) append(t.subGenre.lowercase()).append(' ')
                t.stylesList().forEach { append(it.lowercase()).append(' ') }
            }
            return keywords.any { hay.contains(it) }
        }

        private fun mixQualityBoost(t: TrackEntity): Double {
            return (if (t.isLiked) 0.8 else 0.0) + (if (t.isAiTagged) 0.35 else 0.0)
        }

        fun computeSmartMixes(all: List<TrackEntity>): List<SmartMix> {
            if (all.isEmpty()) return emptyList()
            val result = mutableListOf<SmartMix>()
            val usedIds = mutableSetOf<String>()
            fun uniqueMixId(base: String): String {
                if (usedIds.add(base)) return base
                var n = 2
                while (!usedIds.add("${base}_$n")) n++
                return "${base}_$n"
            }
            var colorIdx = 0

            val styleLabels = mutableMapOf<String, String>()
            val styleMap = mutableMapOf<String, MutableList<Pair<Double, TrackEntity>>>()
            val parentMap = mutableMapOf<String, MutableList<TrackEntity>>()
            val decadeMap = mutableMapOf<String, MutableList<Pair<Double, TrackEntity>>>()

            for (t in all) {
                val baseQuality = (if (t.isLiked) 1.2 else 0.0) + (if (t.isAiTagged) 0.4 else 0.0)

                val rawParent = t.parentGenre?.trim().orEmpty()
                val pGenre = if (rawParent.isNotEmpty()) {
                    GenreTaxonomy.canonicalizeParentGenre(rawParent) ?: rawParent
                } else ""
                if (pGenre.isNotEmpty()) {
                    parentMap.getOrPut(pGenre) { mutableListOf() }.add(t)
                }

                // Separate styleMap strictly from parentGenre (mirrors src/database.rs)
                // and merge styles case-insensitively to prevent duplicate mixes/keys.
                val tStyles = t.stylesList().ifEmpty {
                    listOfNotNull(t.genre?.trim()?.takeIf { it.isNotEmpty() })
                }
                tStyles.forEachIndexed { idx, rawSt ->
                    val st = GenreTaxonomy.canonicalizeStyleCasing(rawSt)
                    if (st.isNotBlank() && !st.equals(pGenre, ignoreCase = true)) {
                        val key = st.lowercase()
                        styleLabels.putIfAbsent(key, st)
                        val primacy = if (idx == 0) 2.0 else 0.8
                        styleMap.getOrPut(key) { mutableListOf() }.add((primacy + baseQuality) to t)
                    }
                }

                val dec = t.decade?.trim().orEmpty()
                if (dec.isNotEmpty()) {
                    decadeMap.getOrPut(dec) { mutableListOf() }.add((1.0 + baseQuality) to t)
                }
            }

            // 1. Style Mixes (capped 40, artist-diversified, primary-style weighted)
            val topStyles = styleMap.entries
                .sortedWith(compareByDescending<Map.Entry<String, MutableList<Pair<Double, TrackEntity>>>> { it.value.size }.thenBy { it.key })
                .take(12)

            for ((styleKey, rawScored) in topStyles) {
                val styleName = styleLabels[styleKey] ?: styleKey
                val tracks = diversifyAndCap(rawScored, STYLE_CAP, MAX_PER_ARTIST_MIX)
                if (tracks.isEmpty()) continue
                val (c1, c2) = PALETTE_PAIRS[colorIdx++ % PALETTE_PAIRS.size]
                val sampleParent = tracks.firstNotNullOfOrNull { it.parentGenre?.takeIf { p -> p.isNotBlank() } } ?: "Style Mix"
                result.add(
                    SmartMix(
                        id = uniqueMixId("style_${styleKey.replace(Regex("[^a-z0-9]+"), "_").trim('_')}"),
                        name = "$styleName Mix",
                        subtitle = sampleArtistsPhrase(tracks, "$sampleParent • ${tracks.size} tracks"),
                        badge = sampleParent,
                        category = "style",
                        color1 = c1,
                        color2 = c2,
                        tracks = tracks
                    )
                )
            }

            // 2. Parent Genre Mixes with Era-Aware Splitting for era-sensitive families (tau <= 12)
            //    while keeping era-tolerant families (Electronic, EDM, Classical, Jazz) cross-era.
            val existingStyleVals = topStyles.map { it.key }.toSet()
            val sortedParents = parentMap.entries
                .sortedWith(compareByDescending<Map.Entry<String, MutableList<TrackEntity>>> { it.value.size }.thenBy { it.key })
                .take(10)

            for ((parentName, pTracks) in sortedParents) {
                if (parentName.lowercase() in existingStyleVals) continue
                val isEraSensitive = GenreTaxonomy.eraHalfLife(parentName) <= 12.0

                val classicBucket = mutableListOf<Pair<Double, TrackEntity>>()
                val classicDecs = mutableListOf<String>()
                val midBucket = mutableListOf<Pair<Double, TrackEntity>>()
                val midDecs = mutableListOf<String>()
                val modernBucket = mutableListOf<Pair<Double, TrackEntity>>()
                val modernDecs = mutableListOf<String>()
                val populatedDecades = mutableMapOf<String, Int>()

                for (t in pTracks) {
                    val d = t.decade?.trim().orEmpty()
                    if (d.isNotEmpty()) {
                        populatedDecades[d] = (populatedDecades[d] ?: 0) + 1
                    }
                    val baseQ = 1.0 + (if (t.isLiked) 1.2 else 0.0) + (if (t.isAiTagged) 0.4 else 0.0)
                    val y = trackYearOrMid(t) ?: continue
                    val decLabel = d.ifEmpty { "${(y / 10) * 10}s" }
                    when {
                        y < 1990 -> {
                            classicBucket.add(baseQ to t)
                            classicDecs.add(decLabel)
                        }
                        y < 2010 -> {
                            midBucket.add(baseQ to t)
                            midDecs.add(decLabel)
                        }
                        else -> {
                            modernBucket.add(baseQ to t)
                            modernDecs.add(decLabel)
                        }
                    }
                }

                val majorDecadeCount = populatedDecades.values.count { it >= 10 }
                val populatedEraBuckets = listOf(
                    classicBucket.size >= 8,
                    midBucket.size >= 8,
                    modernBucket.size >= 8
                ).count { it }

                if (isEraSensitive && pTracks.size >= 25 && majorDecadeCount >= 3 && populatedEraBuckets >= 2) {
                    val groups = listOf(
                        Triple("classic", classicBucket, classicDecs),
                        Triple("mid", midBucket, midDecs),
                        Triple("modern", modernBucket, modernDecs)
                    )
                    for ((bKey, bScored, bDecs) in groups) {
                        if (bScored.size < 8) continue
                        val capped = diversifyAndCap(bScored, STYLE_CAP, MAX_PER_ARTIST_MIX)
                        if (capped.isEmpty()) continue
                        val (mixName, slug) = formatEraClusterLabel(parentName, bDecs, bKey)
                        val (c1, c2) = PALETTE_PAIRS[colorIdx++ % PALETTE_PAIRS.size]
                        result.add(
                            SmartMix(
                                id = uniqueMixId("parent_era_$slug"),
                                name = mixName,
                                subtitle = sampleArtistsPhrase(capped, "Era Cluster • ${capped.size} tracks"),
                                badge = parentName,
                                category = "style",
                                color1 = c1,
                                color2 = c2,
                                tracks = capped
                            )
                        )
                    }
                } else {
                    val scoredAll = pTracks.map { t ->
                        val q = 1.0 + (if (t.isLiked) 1.2 else 0.0) + (if (t.isAiTagged) 0.4 else 0.0)
                        q to t
                    }
                    val capped = diversifyAndCap(scoredAll, STYLE_CAP, MAX_PER_ARTIST_MIX)
                    if (capped.isEmpty()) continue
                    val badgeLabel = if (GenreTaxonomy.eraHalfLife(parentName) >= 25.0 && majorDecadeCount >= 2) {
                        "All Eras"
                    } else {
                        "Genre"
                    }
                    val (c1, c2) = PALETTE_PAIRS[colorIdx++ % PALETTE_PAIRS.size]
                    result.add(
                        SmartMix(
                            id = uniqueMixId("parent_${parentName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')}"),
                            name = "$parentName Essentials",
                            subtitle = sampleArtistsPhrase(capped, "$badgeLabel • ${capped.size} tracks"),
                            badge = badgeLabel,
                            category = "style",
                            color1 = c1,
                            color2 = c2,
                            tracks = capped
                        )
                    )
                }
            }

            // 3. Curated Mood Mixes — scored + thresholded + capped at 40 (NO loose OR tempo traps)
            // 3a. Chill & Unwind
            run {
                val scored = all.mapNotNull { t ->
                    if (hasMoodIgnoreCase(t, setOf("Aggressive"))) return@mapNotNull null
                    val tb = tempoBucket(t.tempo)
                    if (tb == "very fast") return@mapNotNull null
                    var s = 0.0
                    if (hasMoodIgnoreCase(t, setOf("Chill"))) {
                        s += if (primaryMoodIsIgnoreCase(t, setOf("Chill"))) 2.4 else 1.6
                    }
                    if (hasMoodIgnoreCase(t, setOf("Dreamy"))) {
                        s += if (primaryMoodIsIgnoreCase(t, setOf("Dreamy"))) 1.8 else 1.2
                    }
                    if (hasMoodIgnoreCase(t, setOf("Romantic"))) s += 1.0
                    s += when (tb) {
                        "slow" -> 1.4
                        "mid" -> 0.4
                        "fast" -> -1.5
                        else -> 0.0
                    }
                    if (anyStyleMatches(
                            t,
                            listOf(
                                "ambient", "lo-fi", "downtempo", "acoustic", "bedroom pop", "dream pop",
                                "soft rock", "bossa nova", "neo-soul", "smooth jazz", "indie folk",
                                "chillwave", "vaporwave"
                            )
                        )
                    ) {
                        s += 1.3
                    }
                    if (s >= 2.6) (s + mixQualityBoost(t)) to t else null
                }
                val matched = diversifyAndCap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX)
                if (matched.isNotEmpty()) {
                    result.add(
                        SmartMix(
                            id = uniqueMixId("mood_chill_unwind"),
                            name = "Chill & Unwind",
                            subtitle = sampleArtistsPhrase(matched, "Chill Vibe • ${matched.size} tracks"),
                            badge = "Chill Vibe",
                            category = "mood",
                            color1 = 0xFF0EA5E9L,
                            color2 = 0xFF312E81L,
                            tracks = matched
                        )
                    )
                }
            }

            // 3b. High Energy Boost
            run {
                val scored = all.mapNotNull { t ->
                    val tb = tempoBucket(t.tempo)
                    if (tb == "slow") return@mapNotNull null
                    var s = 0.0
                    if (hasMoodIgnoreCase(t, setOf("Aggressive"))) s += 2.2
                    if (hasMoodIgnoreCase(t, setOf("Energetic"))) {
                        s += if (primaryMoodIsIgnoreCase(t, setOf("Energetic"))) 1.9 else 1.2
                    }
                    if (hasMoodIgnoreCase(t, setOf("Party/Groovy"))) s += 1.3
                    if (hasMoodIgnoreCase(t, setOf("Chill", "Dreamy", "Melancholic"))) s -= 1.2
                    s += when (tb) {
                        "very fast" -> 2.6
                        "fast" -> 2.0
                        "mid" -> 0.2
                        else -> 0.0
                    }
                    if (s >= 3.2) (s + mixQualityBoost(t)) to t else null
                }
                val matched = diversifyAndCap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX)
                if (matched.isNotEmpty()) {
                    result.add(
                        SmartMix(
                            id = uniqueMixId("mood_high_energy"),
                            name = "High Energy Boost",
                            subtitle = sampleArtistsPhrase(matched, "Energy • ${matched.size} tracks"),
                            badge = "Energy",
                            category = "mood",
                            color1 = 0xFFF97316L,
                            color2 = 0xFFB91C1CL,
                            tracks = matched
                        )
                    )
                }
            }

            // 3c. Late Night Drive — cohesive nocturnal centroid
            run {
                val nocturnalCandidates = all.mapNotNull { t ->
                    val tb = tempoBucket(t.tempo)
                    if (tb == "very fast" ||
                        (hasMoodIgnoreCase(t, setOf("Party/Groovy", "Uplifting")) &&
                            !hasMoodIgnoreCase(t, setOf("Dark", "Melancholic")))
                    ) {
                        return@mapNotNull null
                    }
                    var s = 0.0
                    if (hasMoodIgnoreCase(t, setOf("Dark"))) {
                        s += if (primaryMoodIsIgnoreCase(t, setOf("Dark"))) 2.0 else 1.3
                    }
                    if (hasMoodIgnoreCase(t, setOf("Melancholic"))) s += 1.5
                    if (hasMoodIgnoreCase(t, setOf("Dreamy"))) s += 1.2
                    if (hasMoodIgnoreCase(t, setOf("Focus/Atmospheric"))) s += 0.9
                    if (anyStyleMatches(
                            t,
                            listOf(
                                "synthwave", "darkwave", "dark pop", "alternative r&b", "alt r&b",
                                "cloud rap", "dark trap", "trip hop", "post-punk", "dream pop",
                                "downtempo", "deep house", "shoegaze", "ambient", "emo rap",
                                "melodic techno", "chillwave", "vaporwave", "bedroom r&b"
                            )
                        )
                    ) {
                        s += 1.8
                    }
                    if (tb == "slow" || tb == "mid") s += 0.8
                    if (s >= 2.8) s to t else null
                }

                val familyCounts = mutableMapOf<String, Int>()
                for ((_, t) in nocturnalCandidates) {
                    val p = t.parentGenre?.trim().orEmpty()
                    if (p.isNotEmpty()) {
                        familyCounts[p] = (familyCounts[p] ?: 0) + 1
                    }
                }
                val centroidFamily = familyCounts.entries
                    .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key })
                    ?.key

                val scored = nocturnalCandidates.mapNotNull { (baseS, t) ->
                    if (centroidFamily != null) {
                        val aff = GenreTaxonomy.genreFamilyAffinity(centroidFamily, t.parentGenre)
                        if (aff < 0.55) return@mapNotNull null
                        (baseS + aff * 1.4 + mixQualityBoost(t)) to t
                    } else {
                        (baseS + mixQualityBoost(t)) to t
                    }
                }
                val matched = diversifyAndCap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX)
                if (matched.isNotEmpty()) {
                    result.add(
                        SmartMix(
                            id = uniqueMixId("mood_late_night_drive"),
                            name = "Late Night Drive",
                            subtitle = sampleArtistsPhrase(matched, "Nocturnal • ${matched.size} tracks"),
                            badge = "Nocturnal",
                            category = "mood",
                            color1 = 0xFF4C1D95L,
                            color2 = 0xFF1E1B4BL,
                            tracks = matched
                        )
                    )
                }
            }

            // 3d. Deep Focus & Flow — NO loose `|| mid-tempo`, case-insensitive "Focus/Atmospheric"
            run {
                val scored = all.mapNotNull { t ->
                    if (hasMoodIgnoreCase(t, setOf("Aggressive", "Party/Groovy"))) return@mapNotNull null
                    val tb = tempoBucket(t.tempo)
                    val isLiquidFocus = anyStyleMatches(t, listOf("liquid", "ambient", "downtempo"))
                    if (tb == "very fast" || (tb == "fast" && !isLiquidFocus)) return@mapNotNull null
                    val focusMood = hasMoodIgnoreCase(t, setOf("Focus/Atmospheric"))
                    val chillMood = hasMoodIgnoreCase(t, setOf("Chill", "Dreamy"))
                    val focusStyle = anyStyleMatches(
                        t,
                        listOf(
                            "ambient", "lo-fi", "downtempo", "instrumental", "classical", "soundtrack",
                            "film score", "deep house", "synthwave", "minimal", "jazz", "bossa nova",
                            "post-rock", "acoustic", "chamber", "chillwave", "idm", "trip hop",
                            "study", "neo-classical", "piano", "bedroom pop", "boom bap",
                            "conscious hip hop", "smooth jazz", "new age"
                        )
                    )
                    if (!focusMood && !(chillMood && focusStyle)) return@mapNotNull null
                    var s = 0.0
                    if (focusMood) {
                        s += if (primaryMoodIsIgnoreCase(t, setOf("Focus/Atmospheric"))) 3.0 else 2.2
                    }
                    if (chillMood) s += 1.0
                    if (focusStyle) s += 1.8
                    if (tb == "slow" || tb == "mid") s += 0.9
                    if (s >= 2.8) (s + mixQualityBoost(t)) to t else null
                }
                val matched = diversifyAndCap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX)
                if (matched.isNotEmpty()) {
                    result.add(
                        SmartMix(
                            id = uniqueMixId("mood_deep_focus"),
                            name = "Deep Focus & Flow",
                            subtitle = sampleArtistsPhrase(matched, "Focus • ${matched.size} tracks"),
                            badge = "Focus",
                            category = "mood",
                            color1 = 0xFF059669L,
                            color2 = 0xFF0369A1L,
                            tracks = matched
                        )
                    )
                }
            }

            // 3e. Uplifting & Feel Good
            run {
                val scored = all.mapNotNull { t ->
                    if (hasMoodIgnoreCase(t, setOf("Dark", "Aggressive"))) return@mapNotNull null
                    var s = 0.0
                    if (hasMoodIgnoreCase(t, setOf("Uplifting"))) {
                        s += if (primaryMoodIsIgnoreCase(t, setOf("Uplifting"))) 2.5 else 1.8
                    }
                    if (hasMoodIgnoreCase(t, setOf("Party/Groovy"))) s += 1.6
                    if (hasMoodIgnoreCase(t, setOf("Romantic"))) s += 0.8
                    if (hasMoodIgnoreCase(t, setOf("Energetic"))) s += 0.7
                    if (hasMoodIgnoreCase(t, setOf("Melancholic"))) s -= 1.2
                    val tb = tempoBucket(t.tempo)
                    if (tb == "mid" || tb == "fast") s += 0.7
                    if (s >= 2.8) (s + mixQualityBoost(t)) to t else null
                }
                val matched = diversifyAndCap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX)
                if (matched.isNotEmpty()) {
                    result.add(
                        SmartMix(
                            id = uniqueMixId("mood_feel_good"),
                            name = "Uplifting & Feel Good",
                            subtitle = sampleArtistsPhrase(matched, "Feel Good • ${matched.size} tracks"),
                            badge = "Feel Good",
                            category = "mood",
                            color1 = 0xFFEC4899L,
                            color2 = 0xFFD97706L,
                            tracks = matched
                        )
                    )
                }
            }

            // 4. Individual Standard Mood Mixes (capped at 40, artist-diversified)
            for (stdMood in GenreTaxonomy.STANDARD_MOODS) {
                val scored = all.mapNotNull { t ->
                    val pos = t.moodList().indexOfFirst { it.equals(stdMood, ignoreCase = true) }
                    if (pos < 0) return@mapNotNull null
                    val primacy = if (pos == 0) 2.0 else 1.0
                    (primacy + mixQualityBoost(t)) to t
                }
                val matched = diversifyAndCap(scored, MOOD_CAP, MAX_PER_ARTIST_MIX)
                if (matched.isNotEmpty()) {
                    val (c1, c2) = PALETTE_PAIRS[colorIdx++ % PALETTE_PAIRS.size]
                    result.add(
                        SmartMix(
                            id = uniqueMixId("mood_tag_${stdMood.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')}"),
                            name = "$stdMood Vibes",
                            subtitle = sampleArtistsPhrase(matched, "Mood • ${matched.size} tracks"),
                            badge = stdMood,
                            category = "mood",
                            color1 = c1,
                            color2 = c2,
                            tracks = matched
                        )
                    )
                }
            }

            // 5. Decade Time Machine Mixes (capped at 50, artist-diversified)
            for ((decade, rawScored) in decadeMap.entries.sortedByDescending { it.key }) {
                val tracks = diversifyAndCap(rawScored, DECADE_CAP, MAX_PER_ARTIST_MIX)
                if (tracks.isEmpty()) continue
                val (c1, c2) = PALETTE_PAIRS[colorIdx++ % PALETTE_PAIRS.size]
                result.add(
                    SmartMix(
                        id = uniqueMixId("decade_${decade.lowercase()}"),
                        name = "$decade Time Machine",
                        subtitle = sampleArtistsPhrase(tracks, "Era • ${tracks.size} tracks"),
                        badge = decade,
                        category = "decade",
                        color1 = c1,
                        color2 = c2,
                        tracks = tracks
                    )
                )
            }

            return result
        }

        /**
         * Phase 3 Song Radio engine (parity with `src/database.rs` `get_song_radio_with_options`).
         */
        fun computeSongRadio(
            seed: TrackEntity,
            all: List<TrackEntity>,
            limit: Int = 30,
            mode: String = "cohesive",
            eraMode: String = "auto"
        ): List<TrackEntity> {
            val normMode = GenreTaxonomy.normalizeRadioMode(mode)
            val normEra = GenreTaxonomy.normalizeEraMode(eraMode)
            val safeLimit = limit.coerceIn(1, 100)
            if (safeLimit == 1) return listOf(seed)
            val targetOthers = safeLimit - 1

            fun collectStyles(t: TrackEntity): Set<String> {
                val set = mutableSetOf<String>()
                t.stylesList().forEach { s ->
                    val low = s.trim().lowercase()
                    if (low.isNotEmpty()) set.add(low)
                }
                t.genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { set.add(it) }
                t.subGenre?.split(',', ';', '/')?.forEach { part ->
                    val low = part.trim().lowercase()
                    if (low.isNotEmpty()) set.add(low)
                }
                return set
            }

            val seedStyles = collectStyles(seed)
            val seedMoods = seed.moodList().map { it.trim().lowercase() }.toSet()
            val seedDescTags = extractDescriptorTags(seed)
            val seedTempoB = tempoBucket(seed.tempo)
            val seedArtist = primaryArtistForTrack(seed).lowercase()
            val seedHighConf = seed.isAiTagged
            val seedTau = GenreTaxonomy.eraHalfLife(seed.parentGenre)

            val eraWeight = when {
                normEra == "all" -> 0.0
                normEra == "strict" -> 3.0
                seedTau <= 12.0 -> 2.4
                seedTau <= 16.0 -> 1.5
                else -> 0.7
            }

            val tier0 = mutableListOf<Pair<Double, TrackEntity>>()
            val tier1 = mutableListOf<Pair<Double, TrackEntity>>()
            val tier2 = mutableListOf<Pair<Double, TrackEntity>>()

            for (cand in all) {
                if (cand.id == seed.id) continue
                val affinity = GenreTaxonomy.genreFamilyAffinity(seed.parentGenre, cand.parentGenre)
                val candStyles = collectStyles(cand)
                val styleHits = candStyles.count { it in seedStyles }.coerceAtMost(3).toDouble()
                val moodHits = cand.moodList().count { it.trim().lowercase() in seedMoods }.toDouble()
                val candDescTags = extractDescriptorTags(cand)
                val tagHits = candDescTags.count { it in seedDescTags }.coerceAtMost(5).toDouble()
                val tempoSim = tempoSimilarity(seedTempoB, tempoBucket(cand.tempo))
                val eraScore = GenreTaxonomy.computeEraScore(
                    yearA = seed.releaseYear,
                    decadeA = seed.decade,
                    yearB = cand.releaseYear,
                    decadeB = cand.decade,
                    family = seed.parentGenre,
                    eraMode = normEra
                )

                val candHighConf = cand.isAiTagged
                val moodConf = when {
                    seedHighConf && candHighConf -> 1.0
                    !seedHighConf && !candHighConf -> 0.35
                    else -> 0.55
                }

                val sameArtist = seedArtist.isNotEmpty() &&
                    seedArtist != "unknown artist" &&
                    primaryArtistForTrack(cand).lowercase() == seedArtist
                val artistBonus = if (sameArtist) 1.0 else 0.0
                val likeBonus = if (cand.isLiked) 0.25 else 0.0

                val score = when (normMode) {
                    "cross-genre" -> {
                        val xgMoodConf = if (seedHighConf && candHighConf) 1.0 else 0.65
                        val isDiffFamily = !seed.parentGenre.isNullOrBlank() &&
                            !cand.parentGenre.isNullOrBlank() &&
                            !seed.parentGenre.equals(cand.parentGenre, ignoreCase = true)
                        val bridgeBonus = if (isDiffFamily && moodHits >= 1.0 && tempoSim >= 0.35) 1.1 else 0.0
                        affinity * 0.5 +
                            styleHits * 1.2 +
                            moodHits * (3.2 * xgMoodConf) +
                            tagHits * 1.6 +
                            tempoSim * 2.0 +
                            eraScore * (eraWeight * 0.7) +
                            bridgeBonus +
                            artistBonus * 0.4 +
                            likeBonus
                    }
                    "balanced" -> {
                        affinity * 2.4 +
                            styleHits * 2.6 +
                            moodHits * (2.0 * moodConf) +
                            tagHits * 0.8 +
                            tempoSim * 1.2 +
                            eraScore * eraWeight +
                            artistBonus * 0.85 +
                            likeBonus
                    }
                    else -> {
                        // cohesive (default)
                        affinity * 3.2 +
                            styleHits * 3.0 +
                            moodHits * (1.8 * moodConf) +
                            tagHits * 0.7 +
                            tempoSim * 1.1 +
                            eraScore * eraWeight +
                            artistBonus +
                            likeBonus
                    }
                }

                if (score <= 0.0) continue

                when (normMode) {
                    "cohesive" -> when {
                        affinity >= 0.60 -> tier0.add(score to cand)
                        affinity >= 0.40 -> tier1.add(score to cand)
                        else -> tier2.add(score to cand)
                    }
                    "balanced" -> if (affinity >= 0.40) tier0.add(score to cand) else tier1.add(score to cand)
                    else -> tier0.add(score to cand)
                }
            }

            val descComp = compareByDescending<Pair<Double, TrackEntity>> { it.first }
                .thenByDescending { it.second.isLiked }
                .thenBy { it.second.id }
            tier0.sortWith(descComp)
            tier1.sortWith(descComp)
            tier2.sortWith(descComp)

            val poolList = mutableListOf<Pair<Double, TrackEntity>>()
            poolList.addAll(tier0)
            if (poolList.size < targetOthers) poolList.addAll(tier1)
            if (poolList.size < targetOthers) poolList.addAll(tier2)

            // Artist-diversity spacing: NO consecutive same artist & cap 3 tracks per artist
            val chosen = mutableListOf<TrackEntity>()
            val artistCounts = mutableMapOf<String, Int>()
            var lastArtist = seedArtist
            if (seedArtist.isNotEmpty()) {
                artistCounts[seedArtist] = 1
            }

            while (chosen.size < targetOthers && poolList.isNotEmpty()) {
                val scanWindow = minOf(poolList.size, 80)
                var bestIdx: Int? = null
                for (i in 0 until scanWindow) {
                    val art = primaryArtistForTrack(poolList[i].second).lowercase()
                    val count = artistCounts[art] ?: 0
                    if (count < 3 && art != lastArtist) {
                        bestIdx = i
                        break
                    }
                }
                if (bestIdx == null) {
                    for (i in 0 until scanWindow) {
                        val art = primaryArtistForTrack(poolList[i].second).lowercase()
                        val count = artistCounts[art] ?: 0
                        if (count < 3) {
                            bestIdx = i
                            break
                        }
                    }
                }
                val idx = bestIdx ?: (0 until scanWindow).firstOrNull {
                    primaryArtistForTrack(poolList[it].second).lowercase() != lastArtist
                } ?: 0

                val (_, trk) = poolList.removeAt(idx)
                val art = primaryArtistForTrack(trk).lowercase()
                artistCounts[art] = (artistCounts[art] ?: 0) + 1
                lastArtist = art
                chosen.add(trk)
            }

            return listOf(seed) + chosen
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

        fun sortTracks(
            tracks: List<TrackEntity>,
            sortBy: TrackSortBy,
            sortOrder: SortOrder
        ): List<TrackEntity> {
            val comparator: Comparator<TrackEntity> = when (sortBy) {
                TrackSortBy.TITLE -> compareBy { it.title.lowercase() }
                TrackSortBy.ARTIST -> compareBy<TrackEntity> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
                TrackSortBy.ALBUM -> compareBy<TrackEntity> { it.album.lowercase() }.thenBy { it.title.lowercase() }
                TrackSortBy.DATE_ADDED -> compareBy<TrackEntity> { it.dateAdded }.thenBy { it.title.lowercase() }
                TrackSortBy.DURATION -> compareBy<TrackEntity> { it.durationMs }.thenBy { it.title.lowercase() }
                TrackSortBy.YEAR -> compareBy<TrackEntity> { it.releaseYear ?: 0 }.thenBy { it.title.lowercase() }
                TrackSortBy.PLAY_COUNT -> compareBy<TrackEntity> { it.playCount }.thenBy { it.title.lowercase() }
            }
            val effective = if (sortOrder == SortOrder.DESC) comparator.reversed() else comparator
            return tracks.sortedWith(effective)
        }

        fun computePlayerFilterOptions(
            all: List<TrackEntity>,
            query: String,
            decade: String?,
            parentGenre: String?,
            genre: String?,
            subGenre: String?,
            tempo: String?,
            likedOnly: Boolean,
            mood: String? = null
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

            // 5. Moods from tracks matching decade, parentGenre, genre, AND subGenre
            val tracksForMood = if (validSubGenre != null) {
                tracksForSubgenres.filter { t ->
                    t.subGenre == validSubGenre || t.stylesList().contains(validSubGenre)
                }
            } else tracksForSubgenres

            val moodLabels = mutableMapOf<String, String>()
            val moodCounts = mutableMapOf<String, Int>()
            for (t in tracksForMood) {
                for (m in t.moodList()) {
                    if (m.isNotBlank()) {
                        val key = m.lowercase()
                        val label = moodLabels.getOrPut(key) { m }
                        moodCounts[label] = (moodCounts[label] ?: 0) + 1
                    }
                }
            }
            val availableMoods = moodCounts.keys.sorted()
            val validMood = if (mood != null) {
                moodCounts.keys.firstOrNull { it.equals(mood, ignoreCase = true) }
            } else null

            // 6. Tempos from tracks matching decade, parentGenre, genre, subGenre, AND mood
            val tracksForTempo = if (validMood != null) {
                tracksForMood.filter { t ->
                    t.moodList().any { it.equals(validMood, ignoreCase = true) }
                }
            } else tracksForMood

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
            if (validMood != null) activeCount++
            if (validTempo != null) activeCount++
            if (likedOnly) activeCount++

            // 7. Final filtered tracks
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
                availableMoods = availableMoods,
                moodCounts = moodCounts,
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
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.importMetadataFromUri(uri)
                _syncResult.value = res
            } catch (e: CancellationException) {
                throw e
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
                val count = outputStream.use { stream ->
                    repository.exportLikesToStream(stream)
                }
                onComplete?.invoke(count)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onComplete?.invoke(0)
            }
        }
    }

    fun importLikes(inputStream: InputStream) {
        if (_isSyncing.value) {
            try { inputStream.close() } catch (_: Exception) {}
            return
        }
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = inputStream.use { stream ->
                    repository.importLikesFromStream(stream)
                }
                _syncResult.value = res
            } catch (e: CancellationException) {
                throw e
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

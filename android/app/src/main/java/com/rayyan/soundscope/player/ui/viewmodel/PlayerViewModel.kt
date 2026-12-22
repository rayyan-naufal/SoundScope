package com.rayyan.soundscope.player.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rayyan.soundscope.player.data.local.SoundScopeDatabase
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.lyrics.LocalLyricsReader
import com.rayyan.soundscope.player.data.lyrics.LrcParser
import com.rayyan.soundscope.player.data.lyrics.LyricsCandidate
import com.rayyan.soundscope.player.data.lyrics.LyricsPreferences
import com.rayyan.soundscope.player.data.lyrics.LyricsProvider
import com.rayyan.soundscope.player.data.lyrics.OnlineLyricsClient
import com.rayyan.soundscope.player.data.lyrics.OnlineLyricsResult
import com.rayyan.soundscope.player.data.preferences.AppPreferences
import com.rayyan.soundscope.player.data.repository.MusicRepository
import com.rayyan.soundscope.player.data.scanner.LocalAudioScanner
import com.rayyan.soundscope.player.player.PlayerManager
import com.rayyan.soundscope.player.player.PlayerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LyricsUiState(
    val trackId: Long? = null,
    val activeProvider: LyricsProvider = LyricsProvider.LRCLIB,
    val isLoading: Boolean = false,
    val isSearching: Boolean = false,
    val result: OnlineLyricsResult? = null,
    val candidates: List<LyricsCandidate> = emptyList(),
    val lastSearchProvider: LyricsProvider? = null,
    val lastQuery: String = "",
    val baseOffsetMs: Int = 0,
    val userOffsetMs: Int = 0,
    val offsetMs: Int = 0,
    val errorMessage: String? = null
)

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val playerManager = PlayerManager.getInstance(application)
    private val database = SoundScopeDatabase.getDatabase(application)
    private val repository = MusicRepository(
        database.trackDao(),
        database.playlistDao(),
        LocalAudioScanner(application)
    )
    private val lyricsClient = OnlineLyricsClient()
    private val lyricsPrefs = LyricsPreferences(application)
    private val localLyricsReader = LocalLyricsReader(application)
    private val appPrefs = AppPreferences.getInstance(application)

    val playerState: StateFlow<PlayerState> = playerManager.playerState

    private val _defaultLyricsProvider = MutableStateFlow(lyricsPrefs.getDefaultProvider())
    val defaultLyricsProvider: StateFlow<LyricsProvider> = _defaultLyricsProvider.asStateFlow()

    private val _isNowPlayingExpanded = MutableStateFlow(false)
    val isNowPlayingExpanded: StateFlow<Boolean> = _isNowPlayingExpanded.asStateFlow()

    private val _isQueueSheetVisible = MutableStateFlow(false)
    val isQueueSheetVisible: StateFlow<Boolean> = _isQueueSheetVisible.asStateFlow()

    private val _lyricsState = MutableStateFlow(
        LyricsUiState(activeProvider = _defaultLyricsProvider.value)
    )
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private var lyricsFetchJob: Job? = null
    private var lyricsSearchJob: Job? = null

    init {
        playerManager.onTrackPlayed = { track ->
            viewModelScope.launch {
                repository.recordTrackPlay(track.id)
            }
        }
        playerManager.setAutoplayRadioEnabled(appPrefs.autoplayRadio.value)
    }

    fun playTrack(track: TrackEntity, playlist: List<TrackEntity> = listOf(track)) {
        val index = playlist.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playerManager.playQueue(playlist, index)
    }

    fun playQueue(tracks: List<TrackEntity>, startIndex: Int = 0) {
        playerManager.playQueue(tracks, startIndex)
    }

    fun togglePlayPause() {
        playerManager.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        playerManager.seekTo(positionMs)
    }

    fun skipToNext() {
        playerManager.skipToNext()
    }

    fun skipToPrevious() {
        playerManager.skipToPrevious()
    }

    fun toggleShuffle() {
        playerManager.toggleShuffle()
    }

    fun toggleRepeatMode() {
        playerManager.toggleRepeatMode()
    }

    fun playNext(track: TrackEntity) {
        playerManager.playNext(track)
    }

    fun addToQueue(track: TrackEntity) {
        playerManager.addToQueue(track)
    }

    fun removeFromQueue(index: Int) {
        playerManager.removeFromQueue(index)
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) = playerManager.reorderQueue(fromIndex, toIndex)

    fun setPlaybackSpeed(speed: Float) = playerManager.setPlaybackSpeed(speed)

    fun setAutoplayRadio(enabled: Boolean) {
        appPrefs.setAutoplayRadio(enabled)
        playerManager.setAutoplayRadioEnabled(enabled)
    }

    fun setAutoplayRadioProvider(provider: (TrackEntity) -> List<TrackEntity>) {
        playerManager.onAutoplayRadioRequest = provider
    }

    fun setDefaultLyricsProvider(provider: LyricsProvider) {
        lyricsPrefs.setDefaultProvider(provider)
        _defaultLyricsProvider.value = provider
        _lyricsState.update { it.copy(activeProvider = provider) }
        val currentTrack = playerState.value.currentTrack
        if (currentTrack != null) {
            loadLyricsForTrack(currentTrack, provider = provider, forceRefresh = true)
        }
    }

    fun clearQueue() {
        playerManager.clearQueue()
    }

    fun setNowPlayingExpanded(expanded: Boolean) {
        _isNowPlayingExpanded.value = expanded
    }

    fun setQueueSheetVisible(visible: Boolean) {
        _isQueueSheetVisible.value = visible
    }

    fun toggleLike(track: TrackEntity, isLiked: Boolean) {
        playerManager.updateTrackLiked(track.id, isLiked)
        viewModelScope.launch {
            repository.toggleTrackLike(track.id, isLiked)
        }
    }

    fun setSleepTimer(minutes: Int) {
        playerManager.setSleepTimer(minutes)
    }

    // --- Online Multi-Provider Lyrics Actions ---

    fun loadLyricsForTrack(
        track: TrackEntity,
        provider: LyricsProvider = _lyricsState.value.activeProvider,
        forceRefresh: Boolean = false
    ) {
        val cur = _lyricsState.value
        val sameTrackSameProvider = cur.trackId == track.id && cur.result?.provider == provider && cur.result.hasLyrics
        if (!forceRefresh && sameTrackSameProvider && cur.errorMessage == null) {
            return
        }

        val previousResult = if (cur.trackId == track.id) cur.result else null
        val revertProvider = if (cur.trackId == track.id && cur.result?.hasLyrics == true) {
            cur.result.provider
        } else {
            cur.activeProvider
        }
        val isProviderSwitch = cur.trackId == track.id && provider != revertProvider

        lyricsFetchJob?.cancel()
        lyricsFetchJob = viewModelScope.launch {
            val savedUserOffset = (repository.getTrackById(track.id)?.lyricsOffsetMs ?: track.lyricsOffsetMs)
                .coerceIn(LrcParser.MIN_OFFSET_MS, LrcParser.MAX_OFFSET_MS)
            val durSec = track.durationMs.takeIf { it > 0L }?.let { it / 1000.0 }

            _lyricsState.update {
                val sameTrack = it.trackId == track.id
                val keptBase = if (sameTrack) it.baseOffsetMs else 0
                it.copy(
                    trackId = track.id,
                    activeProvider = provider,
                    isLoading = true,
                    errorMessage = null,
                    baseOffsetMs = keptBase,
                    userOffsetMs = savedUserOffset,
                    offsetMs = resolveEffectiveOffsetMs(keptBase, savedUserOffset),
                    result = if (sameTrack) it.result else null,
                    candidates = if (sameTrack) it.candidates else emptyList(),
                    lastSearchProvider = if (sameTrack) it.lastSearchProvider else null
                )
            }

            if (provider == LyricsProvider.LOCAL) {
                val localRes = localLyricsReader.readLocalLyrics(track)
                if (_lyricsState.value.trackId != track.id) return@launch
                if (localRes != null && localRes.hasLyrics) {
                    if (isProviderSwitch) {
                        lyricsPrefs.setDefaultProvider(LyricsProvider.LOCAL)
                        _defaultLyricsProvider.value = LyricsProvider.LOCAL
                    }
                    _lyricsState.update {
                        it.copy(
                            activeProvider = LyricsProvider.LOCAL,
                            isLoading = false,
                            result = localRes,
                            baseOffsetMs = localRes.baseOffsetMs,
                            offsetMs = resolveEffectiveOffsetMs(localRes.baseOffsetMs, it.userOffsetMs),
                            errorMessage = null
                        )
                    }
                } else {
                    val baseError = "No embedded or .lrc lyrics found locally"
                    val msg = if (isProviderSwitch) {
                        "$baseError — reverted to ${revertProvider.label}"
                    } else {
                        baseError
                    }
                    val revertedBase = if (isProviderSwitch) (previousResult?.baseOffsetMs ?: 0) else _lyricsState.value.baseOffsetMs
                    _lyricsState.update {
                        it.copy(
                            activeProvider = if (isProviderSwitch) revertProvider else LyricsProvider.LOCAL,
                            isLoading = false,
                            result = if (isProviderSwitch) previousResult else it.result,
                            baseOffsetMs = revertedBase,
                            offsetMs = resolveEffectiveOffsetMs(revertedBase, it.userOffsetMs),
                            errorMessage = msg
                        )
                    }
                }
                return@launch
            }

            val fetched = lyricsClient.fetchLyrics(
                provider = provider,
                artist = track.artist,
                title = track.title,
                trackDurationSec = durSec
            )

            // Guard against stale async completion after track changed
            if (_lyricsState.value.trackId != track.id) return@launch

            if ((fetched.errorMessage != null || !fetched.hasLyrics) && !isProviderSwitch) {
                val localFallback = localLyricsReader.readLocalLyrics(track)
                if (_lyricsState.value.trackId != track.id) return@launch
                if (localFallback != null && localFallback.hasLyrics) {
                    _lyricsState.update {
                        it.copy(
                            activeProvider = LyricsProvider.LOCAL,
                            isLoading = false,
                            result = localFallback,
                            baseOffsetMs = localFallback.baseOffsetMs,
                            offsetMs = resolveEffectiveOffsetMs(localFallback.baseOffsetMs, it.userOffsetMs),
                            errorMessage = null
                        )
                    }
                    return@launch
                }
            }

            if (fetched.errorMessage != null) {
                val msg = if (isProviderSwitch) {
                    "${provider.label} failed (${fetched.errorMessage}) — reverted to ${revertProvider.label}"
                } else {
                    "${provider.label}: ${fetched.errorMessage}"
                }
                val revertedBase = if (isProviderSwitch) (previousResult?.baseOffsetMs ?: 0) else _lyricsState.value.baseOffsetMs
                _lyricsState.update {
                    it.copy(
                        activeProvider = if (isProviderSwitch) revertProvider else provider,
                        isLoading = false,
                        result = if (isProviderSwitch) previousResult else it.result,
                        baseOffsetMs = revertedBase,
                        offsetMs = resolveEffectiveOffsetMs(revertedBase, it.userOffsetMs),
                        errorMessage = msg
                    )
                }
                return@launch
            }

            if (isProviderSwitch && fetched.hasLyrics) {
                lyricsPrefs.setDefaultProvider(provider)
                _defaultLyricsProvider.value = provider
            }

            _lyricsState.update {
                it.copy(
                    activeProvider = provider,
                    isLoading = false,
                    result = fetched,
                    baseOffsetMs = fetched.baseOffsetMs,
                    offsetMs = resolveEffectiveOffsetMs(fetched.baseOffsetMs, it.userOffsetMs),
                    errorMessage = null
                )
            }
        }
    }

    fun searchLyricsCandidates(
        track: TrackEntity,
        provider: LyricsProvider = _lyricsState.value.activeProvider,
        customQuery: String? = null
    ) {
        lyricsSearchJob?.cancel()
        if (provider == LyricsProvider.LOCAL) {
            _lyricsState.update {
                it.copy(
                    trackId = track.id,
                    isSearching = false,
                    candidates = emptyList(),
                    lastSearchProvider = LyricsProvider.LOCAL,
                    lastQuery = "",
                    errorMessage = null
                )
            }
            return
        }
        lyricsSearchJob = viewModelScope.launch {
            val durSec = track.durationMs.takeIf { it > 0L }?.let { it / 1000.0 }
            _lyricsState.update {
                val keepCandidates = it.trackId == track.id && it.lastSearchProvider == provider
                it.copy(
                    trackId = track.id,
                    isSearching = true,
                    candidates = if (keepCandidates) it.candidates else emptyList(),
                    lastSearchProvider = provider,
                    errorMessage = null
                )
            }
            val searchRes = lyricsClient.searchCandidates(
                provider = provider,
                artist = track.artist,
                title = track.title,
                trackDurationSec = durSec,
                customQuery = customQuery
            )
            if (_lyricsState.value.trackId != track.id || _lyricsState.value.lastSearchProvider != provider) return@launch
            _lyricsState.update {
                it.copy(
                    isSearching = false,
                    candidates = searchRes.candidates,
                    lastQuery = searchRes.query,
                    errorMessage = searchRes.errorMessage
                )
            }
        }
    }

    fun selectLyricsCandidate(track: TrackEntity, candidate: LyricsCandidate) {
        val cur = _lyricsState.value
        val revertProvider = if (cur.trackId == track.id && cur.result?.hasLyrics == true) {
            cur.result.provider
        } else {
            cur.activeProvider
        }
        val previousResult = if (cur.trackId == track.id) cur.result else null

        lyricsFetchJob?.cancel()
        lyricsFetchJob = viewModelScope.launch {
            val savedUserOffset = (repository.getTrackById(track.id)?.lyricsOffsetMs ?: track.lyricsOffsetMs)
                .coerceIn(LrcParser.MIN_OFFSET_MS, LrcParser.MAX_OFFSET_MS)
            val durSec = track.durationMs.takeIf { it > 0L }?.let { it / 1000.0 }
            _lyricsState.update {
                it.copy(
                    trackId = track.id,
                    activeProvider = candidate.provider,
                    isLoading = true,
                    userOffsetMs = savedUserOffset,
                    errorMessage = null
                )
            }
            val fetched = lyricsClient.fetchLyrics(
                provider = candidate.provider,
                artist = candidate.artist.ifBlank { track.artist },
                title = candidate.title.ifBlank { track.title },
                trackDurationSec = durSec,
                candidateId = candidate.candidateId
            )
            if (_lyricsState.value.trackId != track.id) return@launch
            if (fetched.errorMessage != null) {
                val revertedBase = previousResult?.baseOffsetMs ?: 0
                _lyricsState.update {
                    it.copy(
                        activeProvider = revertProvider,
                        isLoading = false,
                        result = previousResult,
                        baseOffsetMs = revertedBase,
                        offsetMs = resolveEffectiveOffsetMs(revertedBase, it.userOffsetMs),
                        errorMessage = "${candidate.provider.label} failed (${fetched.errorMessage}) — reverted to ${revertProvider.label}"
                    )
                }
                return@launch
            }

            if (fetched.hasLyrics) {
                lyricsPrefs.setDefaultProvider(candidate.provider)
                _defaultLyricsProvider.value = candidate.provider
            }
            _lyricsState.update {
                it.copy(
                    activeProvider = candidate.provider,
                    isLoading = false,
                    result = fetched,
                    baseOffsetMs = fetched.baseOffsetMs,
                    offsetMs = resolveEffectiveOffsetMs(fetched.baseOffsetMs, it.userOffsetMs),
                    errorMessage = null
                )
            }
        }
    }

    fun nudgeLyricsOffset(track: TrackEntity, deltaMs: Int) {
        val cur = _lyricsState.value
        val nextUser = (cur.userOffsetMs + deltaMs).coerceIn(
            LrcParser.MIN_OFFSET_MS,
            LrcParser.MAX_OFFSET_MS
        )
        _lyricsState.update {
            it.copy(
                userOffsetMs = nextUser,
                offsetMs = resolveEffectiveOffsetMs(it.baseOffsetMs, nextUser)
            )
        }
        viewModelScope.launch {
            repository.updateLyricsOffset(track.id, nextUser)
        }
    }

    fun resetLyricsOffset(track: TrackEntity) {
        _lyricsState.update {
            it.copy(
                userOffsetMs = 0,
                offsetMs = resolveEffectiveOffsetMs(it.baseOffsetMs, 0)
            )
        }
        viewModelScope.launch {
            repository.updateLyricsOffset(track.id, 0)
        }
    }

    fun clearLyricsError() {
        _lyricsState.update { it.copy(errorMessage = null) }
    }

    companion object {
        /**
         * Combines the LRC's embedded `[offset:±ms]` tag with the user's persisted Room nudge delta
         * (matches `src/lyrics_providers.rs`), so nudging `+500ms -> 0ms` persists across reloads.
         */
        internal fun resolveEffectiveOffsetMs(baseOffsetMs: Int, userOffsetMs: Int): Int {
            return (baseOffsetMs.toLong() + userOffsetMs.toLong())
                .coerceIn(LrcParser.MIN_OFFSET_MS.toLong(), LrcParser.MAX_OFFSET_MS.toLong())
                .toInt()
        }
    }
}

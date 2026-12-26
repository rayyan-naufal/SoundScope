package com.rayyan.soundscope.player.player

import android.content.ComponentName
import android.content.Context
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RepeatMode {
    OFF, ALL, ONE
}

data class PlayerState(
    val currentTrack: TrackEntity? = null,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isLoading: Boolean = false,
    val sleepTimerMinutes: Int? = null,
    val sleepTimerRemainingSeconds: Long? = null,
    val playbackSpeed: Float = 1.0f,
    val autoplayRadioEnabled: Boolean = false,
    val playbackError: String? = null
)

@OptIn(UnstableApi::class)
class PlayerManager(private val context: Context) {

    private val coroutineScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var autoplayJob: Job? = null

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private val queueTracks = mutableListOf<TrackEntity>()
    private val originalQueueTracks = mutableListOf<TrackEntity>()
    private var isShuffleActive = false
    private var autoplayRadioActive = false
    private var suppressTransitions = false
    private var consecutiveErrorCount = 0
    private var lastReportedTrackId: Long? = null
    private var lastReportedAtMs: Long = 0L

    // Queued operations invoked before MediaController finishes binding on cold launch
    private var pendingPlayRequest: Pair<List<TrackEntity>, Int>? = null
    private var pendingPlaybackSpeed: Float? = null
    private var pendingRepeatMode: RepeatMode? = null

    var onTrackPlayed: ((TrackEntity) -> Unit)? = null
    var onAutoplayRadioRequest: ((TrackEntity) -> List<TrackEntity>)? = null
    var trackResolver: (suspend (List<Long>) -> Map<Long, TrackEntity>)? = null

    init {
        initializeController()
    }

    private fun initializeController() {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )

        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val mediaController = future.get()
                controller = mediaController
                setupPlayerListener(mediaController)
                applyPendingPreConnectSettings(mediaController)
                val pending = pendingPlayRequest
                pendingPlayRequest = null
                if (pending != null) {
                    playQueue(pending.first, pending.second)
                } else {
                    syncInitialState(mediaController)
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    _playerState.update { it.copy(playbackError = e.message ?: "Playback service unavailable") }
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun applyPendingPreConnectSettings(player: MediaController) {
        pendingPlaybackSpeed?.let { speed ->
            player.setPlaybackSpeed(speed)
            pendingPlaybackSpeed = null
        }
        pendingRepeatMode?.let { mode ->
            player.repeatMode = toMedia3RepeatMode(mode)
            pendingRepeatMode = null
        }
    }

    private fun setupPlayerListener(player: MediaController?) {
        player?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    consecutiveErrorCount = 0
                }
                _playerState.update {
                    it.copy(
                        isPlaying = isPlaying,
                        playbackError = if (isPlaying) null else it.playbackError
                    )
                }
                if (isPlaying) {
                    startProgressTracker()
                } else {
                    stopProgressTracker()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val isLoading = playbackState == Player.STATE_BUFFERING
                val duration = player.duration.coerceAtLeast(0L)

                if (playbackState == Player.STATE_READY) {
                    consecutiveErrorCount = 0
                }

                if (playbackState == Player.STATE_ENDED) {
                    if (_playerState.value.sleepTimerMinutes == -1) {
                        player.pause()
                        player.volume = 1.0f
                        _playerState.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
                    } else {
                        val seed = _playerState.value.currentTrack ?: queueTracks.lastOrNull()
                        maybeAppendAutoplayRadio(player, seed, playIfEnded = true)
                    }
                }

                _playerState.update {
                    it.copy(
                        isLoading = isLoading,
                        durationMs = if (duration > 0) duration else it.durationMs
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                stopProgressTracker()
                val failedTrack = _playerState.value.currentTrack
                val errMsg = failedTrack?.let {
                    "Unable to play \"${it.title}\""
                } ?: (error.localizedMessage ?: "Playback error")

                _playerState.update {
                    it.copy(
                        isPlaying = false,
                        isLoading = false,
                        playbackError = errMsg
                    )
                }

                consecutiveErrorCount++
                val curIdx = player.currentMediaItemIndex
                val hasNext = curIdx in 0 until (queueTracks.size - 1) && curIdx + 1 < player.mediaItemCount
                if (consecutiveErrorCount <= MAX_CONSECUTIVE_ERRORS && hasNext) {
                    player.seekTo(curIdx + 1, 0L)
                    player.prepare()
                    player.play()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (suppressTransitions) return

                if (_playerState.value.sleepTimerMinutes == -1 &&
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                ) {
                    player.pause()
                    player.volume = 1.0f
                    _playerState.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
                }

                val index = player.currentMediaItemIndex
                val currentTrack = if (index in queueTracks.indices) queueTracks[index] else null
                val duration = player.duration.coerceAtLeast(0L)

                _playerState.update {
                    it.copy(
                        currentTrack = currentTrack,
                        currentIndex = index,
                        durationMs = if (duration > 0) duration else currentTrack?.durationMs ?: 0L,
                        currentPositionMs = 0L,
                        playbackError = null
                    )
                }

                if (currentTrack != null) {
                    reportTrackPlayed(currentTrack)
                    if (index == queueTracks.lastIndex) {
                        maybeAppendAutoplayRadio(player, currentTrack, playIfEnded = false)
                    }
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                val speed = playbackParameters.speed.coerceIn(0.5f, 2.0f)
                _playerState.update { it.copy(playbackSpeed = speed) }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                // Keep shuffle deterministic via our managed queue order instead of Media3's internal shuffle.
                if (shuffleModeEnabled) {
                    player.shuffleModeEnabled = false
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                val mode = fromMedia3RepeatMode(repeatMode)
                _playerState.update { it.copy(repeatMode = mode) }
            }
        })
    }

    private fun syncInitialState(player: MediaController?) {
        if (player == null) return
        val restoredIds = mutableListOf<Long>()
        if (queueTracks.isEmpty() && player.mediaItemCount > 0) {
            for (i in 0 until player.mediaItemCount) {
                val item = player.getMediaItemAt(i)
                val meta = item.mediaMetadata
                val uriString = item.localConfiguration?.uri?.toString().orEmpty()
                val parsedId = item.mediaId.toLongOrNull() ?: 0L
                if (parsedId > 0L) restoredIds.add(parsedId)
                queueTracks.add(
                    TrackEntity(
                        id = parsedId,
                        mediaStoreId = parsedId,
                        filePath = uriString,
                        contentUriString = uriString,
                        fileName = meta.title?.toString().orEmpty(),
                        title = meta.title?.toString().orEmpty(),
                        artist = meta.artist?.toString().orEmpty(),
                        album = meta.albumTitle?.toString().orEmpty(),
                        albumId = 0L,
                        coverUriString = meta.artworkUri?.toString(),
                        hasCover = meta.artworkUri != null
                    )
                )
            }
        }

        val isPlaying = player.isPlaying
        val index = player.currentMediaItemIndex.takeIf { it in queueTracks.indices } ?: -1
        val currentTrack = if (index in queueTracks.indices) queueTracks[index] else null
        val speed = player.playbackParameters.speed.coerceIn(0.5f, 2.0f)
        val duration = player.duration.coerceAtLeast(0L)

        _playerState.update {
            it.copy(
                isPlaying = isPlaying,
                queue = queueTracks.toList(),
                currentIndex = index,
                currentTrack = currentTrack,
                durationMs = if (duration > 0L) duration else currentTrack?.durationMs ?: 0L,
                currentPositionMs = player.currentPosition.coerceAtLeast(0L),
                isShuffleEnabled = isShuffleActive,
                playbackSpeed = speed,
                autoplayRadioEnabled = autoplayRadioActive,
                repeatMode = fromMedia3RepeatMode(player.repeatMode)
            )
        }

        if (restoredIds.isNotEmpty()) {
            hydrateRestoredTracks(restoredIds)
        }

        if (isPlaying) {
            startProgressTracker()
        }
    }

    private fun hydrateRestoredTracks(ids: List<Long>) {
        val resolver = trackResolver ?: return
        coroutineScope.launch {
            val resolved = try {
                withContext(Dispatchers.IO) { resolver(ids) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            if (resolved.isNotEmpty()) {
                syncTracksMetadata(resolved)
            }
        }
    }

    private fun reportTrackPlayed(track: TrackEntity) {
        if (track.id <= 0L) return
        val now = System.currentTimeMillis()
        if (lastReportedTrackId == track.id && (now - lastReportedAtMs) < 1000L) {
            return
        }
        lastReportedTrackId = track.id
        lastReportedAtMs = now

        // Keep in-memory playCount & lastPlayedAt fresh for Track Inspector / UI
        var changed = false
        for (i in queueTracks.indices) {
            val t = queueTracks[i]
            if (t.id == track.id) {
                queueTracks[i] = t.copy(playCount = t.playCount + 1, lastPlayedAt = now)
                changed = true
            }
        }
        for (i in originalQueueTracks.indices) {
            val t = originalQueueTracks[i]
            if (t.id == track.id) {
                originalQueueTracks[i] = t.copy(playCount = t.playCount + 1, lastPlayedAt = now)
            }
        }
        if (changed) {
            _playerState.update { state ->
                val cur = state.currentTrack
                state.copy(
                    queue = queueTracks.toList(),
                    currentTrack = if (cur != null && cur.id == track.id) {
                        cur.copy(playCount = cur.playCount + 1, lastPlayedAt = now)
                    } else {
                        cur
                    }
                )
            }
        }

        onTrackPlayed?.invoke(track)
    }

    private fun maybeAppendAutoplayRadio(
        player: MediaController,
        seedTrack: TrackEntity?,
        playIfEnded: Boolean
    ) {
        if (!autoplayRadioActive ||
            _playerState.value.repeatMode != RepeatMode.OFF ||
            _playerState.value.sleepTimerMinutes == -1 ||
            seedTrack == null
        ) {
            return
        }
        val provider = onAutoplayRadioRequest ?: return
        if (autoplayJob?.isActive == true) return

        val existingIdsSnapshot = queueTracks.mapTo(HashSet()) { it.id }
        autoplayJob = coroutineScope.launch {
            try {
                val additions = withContext(Dispatchers.Default) {
                    provider(seedTrack)
                        .filter { it.id !in existingIdsSnapshot }
                        .take(15)
                }
                if (additions.isEmpty()) return@launch

                val activePlayer = controller ?: return@launch
                // Re-filter against latest queue in case user modified queue while computing
                val currentIds = queueTracks.mapTo(HashSet()) { it.id }
                val finalAdditions = additions.filter { it.id !in currentIds }
                if (finalAdditions.isEmpty()) return@launch

                val firstAddedIndex = queueTracks.size
                queueTracks.addAll(finalAdditions)
                if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
                    originalQueueTracks.addAll(finalAdditions)
                }
                activePlayer.addMediaItems(finalAdditions.map { MediaItemMapper.toMediaItem(it) })
                _playerState.update { it.copy(queue = queueTracks.toList()) }

                if (playIfEnded && activePlayer.playbackState == Player.STATE_ENDED) {
                    activePlayer.seekTo(firstAddedIndex, 0L)
                    activePlayer.prepare()
                    activePlayer.play()
                }
            } finally {
                autoplayJob = null
            }
        }
    }

    private fun startProgressTracker() {
        progressJob?.cancel()
        progressJob = coroutineScope.launch {
            while (isActive) {
                val player = controller
                val pos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val dur = player?.duration?.coerceAtLeast(0L) ?: 0L
                _playerState.update {
                    it.copy(
                        currentPositionMs = pos,
                        durationMs = if (dur > 0) dur else it.durationMs
                    )
                }

                // Smooth 5-second fade-out before end of current track
                if (_playerState.value.sleepTimerMinutes == -1 && dur > 0) {
                    val remainingMs = dur - pos
                    if (remainingMs in 1..5000) {
                        val fadeFactor = remainingMs / 5000.0f
                        player?.volume = fadeFactor.coerceIn(0.0f, 1.0f)
                    } else if (remainingMs > 5000 && player != null && player.volume < 0.99f) {
                        // Restore volume if user sought back out of fade window
                        player.volume = 1.0f
                    }
                }

                delay(250)
            }
        }
    }

    private fun stopProgressTracker() {
        progressJob?.cancel()
        progressJob = null
    }

    // --- Playback Controls ---

    fun playQueue(tracks: List<TrackEntity>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeStartIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val player = controller
        if (player == null) {
            pendingPlayRequest = tracks.toList() to safeStartIndex
            return
        }

        autoplayJob?.cancel()
        autoplayJob = null
        consecutiveErrorCount = 0

        val finalQueue: List<TrackEntity>
        val finalIndex: Int
        if (isShuffleActive && tracks.size > 1) {
            originalQueueTracks.clear()
            originalQueueTracks.addAll(tracks)
            val current = tracks[safeStartIndex]
            val rest = tracks.filterIndexed { i, _ -> i != safeStartIndex }.shuffled()
            finalQueue = listOf(current) + rest
            finalIndex = 0
        } else {
            originalQueueTracks.clear()
            finalQueue = tracks
            finalIndex = safeStartIndex
        }

        suppressTransitions = true
        try {
            queueTracks.clear()
            queueTracks.addAll(finalQueue)
            val mediaItems = finalQueue.map { MediaItemMapper.toMediaItem(it) }

            if (player.volume < 0.99f && sleepTimerJob == null) {
                player.volume = 1.0f
            }
            player.shuffleModeEnabled = false
            player.setMediaItems(mediaItems, finalIndex, 0L)
            player.prepare()
            player.play()
        } finally {
            suppressTransitions = false
        }

        val startedTrack = queueTracks[finalIndex]
        _playerState.update {
            it.copy(
                queue = queueTracks.toList(),
                currentIndex = finalIndex,
                currentTrack = startedTrack,
                currentPositionMs = 0L,
                durationMs = startedTrack.durationMs.coerceAtLeast(0L),
                isPlaying = true,
                isShuffleEnabled = isShuffleActive,
                playbackError = null
            )
        }
        reportTrackPlayed(startedTrack)
        if (finalIndex == queueTracks.lastIndex) {
            maybeAppendAutoplayRadio(player, startedTrack, playIfEnded = false)
        }
    }

    fun playTrack(track: TrackEntity) {
        playQueue(listOf(track), 0)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED && queueTracks.isNotEmpty()) {
                player.seekTo(0, 0L)
            }
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val maxDur = _playerState.value.durationMs
        val clamped = if (maxDur > 0L) positionMs.coerceIn(0L, maxDur) else positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        if (_playerState.value.sleepTimerMinutes == -1 && maxDur > 0L && (maxDur - clamped) > 5000L) {
            player.volume = 1.0f
        }
        _playerState.update { it.copy(currentPositionMs = clamped) }
    }

    fun skipToNext() {
        val player = controller ?: return
        if (queueTracks.isEmpty()) return
        val curIdx = player.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex)

        // When Repeat ONE is enabled, explicit user Next should still advance to the next track.
        if (_playerState.value.repeatMode == RepeatMode.ONE) {
            if (curIdx < queueTracks.lastIndex && curIdx + 1 < player.mediaItemCount) {
                player.seekTo(curIdx + 1, 0L)
                if (!player.isPlaying) player.play()
            } else if (queueTracks.size > 1) {
                player.seekTo(0, 0L)
                if (!player.isPlaying) player.play()
            } else {
                player.seekTo(0L)
            }
            return
        }

        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        } else if (autoplayRadioActive && _playerState.value.repeatMode == RepeatMode.OFF) {
            val seed = _playerState.value.currentTrack ?: queueTracks.lastOrNull()
            maybeAppendAutoplayRadio(player, seed, playIfEnded = true)
        }
    }

    fun skipToPrevious() {
        val player = controller ?: return
        if (queueTracks.isEmpty()) return

        if (player.currentPosition > 3000L) {
            // If played more than 3 seconds, restart current track
            player.seekTo(0L)
            _playerState.update { it.copy(currentPositionMs = 0L) }
            return
        }

        val curIdx = player.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex)
        if (_playerState.value.repeatMode == RepeatMode.ONE) {
            if (curIdx > 0) {
                player.seekTo(curIdx - 1, 0L)
                if (!player.isPlaying) player.play()
            } else {
                player.seekTo(0L)
                _playerState.update { it.copy(currentPositionMs = 0L) }
            }
            return
        }

        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0L)
            _playerState.update { it.copy(currentPositionMs = 0L) }
        }
    }

    fun toggleShuffle() {
        val newShuffle = !isShuffleActive
        isShuffleActive = newShuffle
        val player = controller
        if (player == null) {
            if (!newShuffle) originalQueueTracks.clear()
            _playerState.update { it.copy(isShuffleEnabled = newShuffle) }
            return
        }
        player.shuffleModeEnabled = false

        if (queueTracks.size <= 1) {
            if (!newShuffle) originalQueueTracks.clear()
            _playerState.update { it.copy(isShuffleEnabled = newShuffle) }
            return
        }

        val mediaCount = player.mediaItemCount
        val curIndex = player.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex)
        val currentTrack = queueTracks[curIndex]

        suppressTransitions = true
        try {
            if (newShuffle) {
                originalQueueTracks.clear()
                originalQueueTracks.addAll(queueTracks)

                val rest = queueTracks.filterIndexed { i, _ -> i != curIndex }.shuffled()
                // Remove items around the active item so playback continues uninterrupted.
                if (curIndex + 1 < mediaCount) {
                    player.removeMediaItems(curIndex + 1, mediaCount)
                }
                if (curIndex > 0 && curIndex <= player.mediaItemCount) {
                    player.removeMediaItems(0, curIndex)
                }
                player.addMediaItems(rest.map { MediaItemMapper.toMediaItem(it) })

                queueTracks.clear()
                queueTracks.add(currentTrack)
                queueTracks.addAll(rest)

                _playerState.update {
                    it.copy(
                        isShuffleEnabled = true,
                        queue = queueTracks.toList(),
                        currentIndex = 0,
                        currentTrack = currentTrack
                    )
                }
            } else {
                val restored = if (originalQueueTracks.isNotEmpty()) {
                    originalQueueTracks.toList()
                } else {
                    queueTracks.toList()
                }
                val targetIndex = restored.indexOfFirst { it.id == currentTrack.id }.coerceAtLeast(0)

                if (originalQueueTracks.isNotEmpty()) {
                    if (curIndex + 1 < mediaCount) {
                        player.removeMediaItems(curIndex + 1, mediaCount)
                    }
                    if (curIndex > 0 && curIndex <= player.mediaItemCount) {
                        player.removeMediaItems(0, curIndex)
                    }
                    if (targetIndex > 0) {
                        val before = restored.subList(0, targetIndex).map { MediaItemMapper.toMediaItem(it) }
                        player.addMediaItems(0, before)
                    }
                    if (targetIndex < restored.lastIndex) {
                        val after = restored.subList(targetIndex + 1, restored.size).map { MediaItemMapper.toMediaItem(it) }
                        player.addMediaItems((targetIndex + 1).coerceAtMost(player.mediaItemCount), after)
                    }

                    queueTracks.clear()
                    queueTracks.addAll(restored)
                    originalQueueTracks.clear()
                }

                _playerState.update {
                    it.copy(
                        isShuffleEnabled = false,
                        queue = queueTracks.toList(),
                        currentIndex = targetIndex,
                        currentTrack = queueTracks.getOrNull(targetIndex)
                    )
                }
            }
        } finally {
            suppressTransitions = false
        }
    }

    fun toggleRepeatMode() {
        val nextMode = when (_playerState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val player = controller
        if (player != null) {
            player.repeatMode = toMedia3RepeatMode(nextMode)
        } else {
            pendingRepeatMode = nextMode
        }
        _playerState.update { it.copy(repeatMode = nextMode) }
    }

    fun addToQueue(track: TrackEntity) {
        if (queueTracks.isEmpty()) {
            playTrack(track)
            return
        }
        val player = controller ?: return
        queueTracks.add(track)
        if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
            originalQueueTracks.add(track)
        }
        player.addMediaItem(MediaItemMapper.toMediaItem(track))
        _playerState.update { it.copy(queue = queueTracks.toList()) }
    }

    fun playNext(track: TrackEntity) {
        if (queueTracks.isEmpty()) {
            playTrack(track)
            return
        }
        val player = controller ?: return
        val curIdx = player.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex)
        val currentTrack = queueTracks.getOrNull(curIdx)
        val nextIndex = (curIdx + 1).coerceAtMost(queueTracks.size)
        queueTracks.add(nextIndex, track)
        if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
            val origIdx = currentTrack?.let { cur ->
                originalQueueTracks.indexOfFirst { it.id == cur.id }
            } ?: -1
            if (origIdx >= 0) {
                originalQueueTracks.add(origIdx + 1, track)
            } else {
                originalQueueTracks.add(track)
            }
        }
        player.addMediaItem(nextIndex.coerceAtMost(player.mediaItemCount), MediaItemMapper.toMediaItem(track))
        _playerState.update { it.copy(queue = queueTracks.toList()) }
    }

    fun removeFromQueue(index: Int) {
        val player = controller ?: return
        if (index !in queueTracks.indices) return

        val curIdx = player.currentMediaItemIndex
        val removingCurrent = index == curIdx
        val removed = queueTracks.removeAt(index)
        if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
            val origIdx = originalQueueTracks.indexOfFirst { it.id == removed.id }
            if (origIdx >= 0) originalQueueTracks.removeAt(origIdx)
        }

        suppressTransitions = true
        try {
            if (index < player.mediaItemCount) {
                player.removeMediaItem(index)
            }
            if (queueTracks.isEmpty()) {
                player.stop()
                stopProgressTracker()
            }
        } finally {
            suppressTransitions = false
        }

        if (queueTracks.isEmpty()) {
            originalQueueTracks.clear()
            _playerState.update {
                it.copy(
                    queue = emptyList(),
                    currentIndex = -1,
                    currentTrack = null,
                    isPlaying = false,
                    currentPositionMs = 0L,
                    durationMs = 0L,
                    playbackError = null
                )
            }
        } else {
            val newIdx = when {
                index < curIdx -> (curIdx - 1).coerceIn(0, queueTracks.lastIndex)
                index == curIdx -> curIdx.coerceAtMost(queueTracks.lastIndex)
                else -> curIdx.coerceIn(0, queueTracks.lastIndex)
            }
            val newTrack = queueTracks.getOrNull(newIdx)
            _playerState.update { state ->
                state.copy(
                    queue = queueTracks.toList(),
                    currentIndex = newIdx,
                    currentTrack = newTrack,
                    currentPositionMs = if (removingCurrent) 0L else state.currentPositionMs,
                    durationMs = if (removingCurrent) (newTrack?.durationMs ?: 0L) else state.durationMs
                )
            }
        }
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in queueTracks.indices || toIndex !in queueTracks.indices || fromIndex == toIndex) {
            return
        }
        val player = controller ?: return
        val item = queueTracks.removeAt(fromIndex)
        queueTracks.add(toIndex, item)

        suppressTransitions = true
        try {
            if (fromIndex < player.mediaItemCount && toIndex < player.mediaItemCount) {
                player.moveMediaItem(fromIndex, toIndex)
            }
        } finally {
            suppressTransitions = false
        }

        val newIdx = player.currentMediaItemIndex.takeIf { it in queueTracks.indices } ?: -1
        val newTrack = queueTracks.getOrNull(newIdx)
        _playerState.update {
            it.copy(
                queue = queueTracks.toList(),
                currentIndex = newIdx,
                currentTrack = newTrack
            )
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        val player = controller
        if (player != null) {
            player.setPlaybackSpeed(clamped)
        } else {
            pendingPlaybackSpeed = clamped
        }
        _playerState.update { it.copy(playbackSpeed = clamped) }
    }

    fun setAutoplayRadioEnabled(enabled: Boolean) {
        autoplayRadioActive = enabled
        _playerState.update { it.copy(autoplayRadioEnabled = enabled) }
    }

    fun clearPlaybackError() {
        _playerState.update { it.copy(playbackError = null) }
    }

    fun clearQueue() {
        autoplayJob?.cancel()
        autoplayJob = null
        val player = controller ?: return
        suppressTransitions = true
        try {
            player.stop()
            player.clearMediaItems()
            stopProgressTracker()
            queueTracks.clear()
            originalQueueTracks.clear()
        } finally {
            suppressTransitions = false
        }
        _playerState.update {
            it.copy(
                queue = emptyList(),
                currentTrack = null,
                currentIndex = -1,
                isPlaying = false,
                currentPositionMs = 0L,
                durationMs = 0L,
                playbackError = null
            )
        }
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        controller?.volume = 1.0f

        if (minutes <= 0 && minutes != -1) {
            _playerState.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
            return
        }

        if (minutes == -1) {
            _playerState.update { it.copy(sleepTimerMinutes = -1, sleepTimerRemainingSeconds = null) }
            return
        }

        val totalSeconds = minutes * 60L
        _playerState.update { it.copy(sleepTimerMinutes = minutes, sleepTimerRemainingSeconds = totalSeconds) }

        sleepTimerJob = coroutineScope.launch {
            try {
                var remaining = totalSeconds
                while (remaining > 0 && isActive) {
                    delay(1000L)
                    remaining--
                    _playerState.update { it.copy(sleepTimerRemainingSeconds = remaining) }

                    // Smooth 5-second fade-out before timer finishes
                    if (remaining in 1..5) {
                        val fadeFactor = remaining / 5.0f
                        controller?.volume = fadeFactor.coerceIn(0.0f, 1.0f)
                    }
                }

                if (isActive) {
                    controller?.volume = 0.0f
                    controller?.pause()
                    delay(500L)
                    controller?.volume = 1.0f
                    _playerState.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
                }
            } finally {
                sleepTimerJob = null
            }
        }
    }

    fun updateTrackLiked(trackId: Long, isLiked: Boolean) {
        var changed = false
        for (i in queueTracks.indices) {
            if (queueTracks[i].id == trackId && queueTracks[i].isLiked != isLiked) {
                queueTracks[i] = queueTracks[i].copy(isLiked = isLiked)
                changed = true
            }
        }
        for (i in originalQueueTracks.indices) {
            if (originalQueueTracks[i].id == trackId && originalQueueTracks[i].isLiked != isLiked) {
                originalQueueTracks[i] = originalQueueTracks[i].copy(isLiked = isLiked)
            }
        }
        val cur = _playerState.value
        val curMatches = cur.currentTrack?.id == trackId && cur.currentTrack.isLiked != isLiked
        if (changed || curMatches) {
            _playerState.update { state ->
                state.copy(
                    queue = if (changed) queueTracks.toList() else state.queue,
                    currentTrack = if (state.currentTrack?.id == trackId) {
                        state.currentTrack.copy(isLiked = isLiked)
                    } else {
                        state.currentTrack
                    }
                )
            }
        }
    }

    fun updateTrackLyricsOffset(trackId: Long, offsetMs: Int) {
        var changed = false
        for (i in queueTracks.indices) {
            if (queueTracks[i].id == trackId && queueTracks[i].lyricsOffsetMs != offsetMs) {
                queueTracks[i] = queueTracks[i].copy(lyricsOffsetMs = offsetMs)
                changed = true
            }
        }
        for (i in originalQueueTracks.indices) {
            if (originalQueueTracks[i].id == trackId && originalQueueTracks[i].lyricsOffsetMs != offsetMs) {
                originalQueueTracks[i] = originalQueueTracks[i].copy(lyricsOffsetMs = offsetMs)
            }
        }
        val cur = _playerState.value
        if (changed || (cur.currentTrack?.id == trackId && cur.currentTrack.lyricsOffsetMs != offsetMs)) {
            _playerState.update { state ->
                state.copy(
                    queue = if (changed) queueTracks.toList() else state.queue,
                    currentTrack = if (state.currentTrack?.id == trackId) {
                        state.currentTrack.copy(lyricsOffsetMs = offsetMs)
                    } else {
                        state.currentTrack
                    }
                )
            }
        }
    }

    /**
     * Refreshes in-memory queue and active track metadata (e.g., after metadata/likes import
     * or after reconnecting to a running PlaybackService).
     */
    fun syncTracksMetadata(updatedById: Map<Long, TrackEntity>) {
        if (updatedById.isEmpty()) return
        var changed = false
        for (i in queueTracks.indices) {
            val fresh = updatedById[queueTracks[i].id]
            if (fresh != null && fresh != queueTracks[i]) {
                queueTracks[i] = fresh
                changed = true
            }
        }
        for (i in originalQueueTracks.indices) {
            val fresh = updatedById[originalQueueTracks[i].id]
            if (fresh != null && fresh != originalQueueTracks[i]) {
                originalQueueTracks[i] = fresh
            }
        }
        val cur = _playerState.value.currentTrack
        val freshCur = cur?.let { updatedById[it.id] }
        if (changed || (freshCur != null && freshCur != cur)) {
            _playerState.update { state ->
                val resolvedCur = state.currentTrack?.let { updatedById[it.id] ?: it }
                state.copy(
                    queue = if (changed) queueTracks.toList() else state.queue,
                    currentTrack = resolvedCur,
                    durationMs = if (state.durationMs <= 0L && resolvedCur != null) {
                        resolvedCur.durationMs
                    } else {
                        state.durationMs
                    }
                )
            }
        }
    }

    fun release() {
        stopProgressTracker()
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        autoplayJob?.cancel()
        autoplayJob = null
        coroutineScope.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
    }

    private fun toMedia3RepeatMode(mode: RepeatMode): Int = when (mode) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    private fun fromMedia3RepeatMode(mode: Int): RepeatMode = when (mode) {
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        else -> RepeatMode.OFF
    }

    companion object {
        private const val MAX_CONSECUTIVE_ERRORS = 3

        @Volatile
        private var INSTANCE: PlayerManager? = null

        fun getInstance(context: Context): PlayerManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PlayerManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        /** Updates the in-memory queue/currentTrack like state if PlayerManager is initialized. */
        fun syncTrackLiked(trackId: Long, isLiked: Boolean) {
            INSTANCE?.updateTrackLiked(trackId, isLiked)
        }

        /** Refreshes in-memory queue/currentTrack metadata if PlayerManager is initialized. */
        fun syncUpdatedTracks(tracks: List<TrackEntity>) {
            val instance = INSTANCE ?: return
            if (tracks.isEmpty()) return
            instance.syncTracksMetadata(tracks.associateBy { it.id })
        }
    }
}

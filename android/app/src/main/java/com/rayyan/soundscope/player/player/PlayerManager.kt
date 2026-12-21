package com.rayyan.soundscope.player.player

import android.content.ComponentName
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    val sleepTimerRemainingSeconds: Long? = null
)

@OptIn(UnstableApi::class)
class PlayerManager(private val context: Context) {

    private val coroutineScope = CoroutineScope(Dispatchers.Main + Job())
    private var progressJob: Job? = null

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private val queueTracks = mutableListOf<TrackEntity>()
    private val originalQueueTracks = mutableListOf<TrackEntity>()
    private var isShuffleActive = false

    init {
        initializeController()
    }

    private fun initializeController() {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )

        controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture?.addListener({
            try {
                val mediaController = controllerFuture?.get()
                controller = mediaController
                setupPlayerListener(mediaController)
                syncInitialState(mediaController)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, MoreExecutors.directExecutor())
    }

    private fun setupPlayerListener(player: MediaController?) {
        player?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playerState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startProgressTracker()
                } else {
                    stopProgressTracker()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val isLoading = playbackState == Player.STATE_BUFFERING
                val duration = player.duration.coerceAtLeast(0L)

                if (playbackState == Player.STATE_ENDED && _playerState.value.sleepTimerMinutes == -1) {
                    player.pause()
                    player.volume = 1.0f
                    _playerState.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
                }

                _playerState.update {
                    it.copy(
                        isLoading = isLoading,
                        durationMs = if (duration > 0) duration else it.durationMs
                    )
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (_playerState.value.sleepTimerMinutes == -1) {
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
                        currentPositionMs = 0L
                    )
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                // Keep shuffle deterministic via our managed queue order instead of Media3's internal shuffle.
                if (shuffleModeEnabled) {
                    player.shuffleModeEnabled = false
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                val mode = when (repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
                _playerState.update { it.copy(repeatMode = mode) }
            }
        })
    }

    private fun syncInitialState(player: MediaController?) {
        if (player == null) return
        val isPlaying = player.isPlaying
        val index = player.currentMediaItemIndex
        val currentTrack = if (index in queueTracks.indices) queueTracks[index] else null

        _playerState.update {
            it.copy(
                isPlaying = isPlaying,
                currentIndex = index,
                currentTrack = currentTrack,
                durationMs = player.duration.coerceAtLeast(0L),
                currentPositionMs = player.currentPosition.coerceAtLeast(0L),
                isShuffleEnabled = isShuffleActive,
                repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
            )
        }

        if (isPlaying) {
            startProgressTracker()
        }
    }

    private fun startProgressTracker() {
        progressJob?.cancel()
        progressJob = coroutineScope.launch {
            while (isActive) {
                val pos = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val dur = controller?.duration?.coerceAtLeast(0L) ?: 0L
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
                        controller?.volume = fadeFactor.coerceIn(0.0f, 1.0f)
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
        val player = controller ?: return

        val safeStartIndex = startIndex.coerceIn(0, tracks.lastIndex)
        queueTracks.clear()
        originalQueueTracks.clear()

        val finalQueue: List<TrackEntity>
        val finalIndex: Int
        if (isShuffleActive && tracks.size > 1) {
            originalQueueTracks.addAll(tracks)
            val current = tracks[safeStartIndex]
            val rest = tracks.filterIndexed { i, _ -> i != safeStartIndex }.shuffled()
            finalQueue = listOf(current) + rest
            finalIndex = 0
        } else {
            finalQueue = tracks
            finalIndex = safeStartIndex
        }

        queueTracks.addAll(finalQueue)
        val mediaItems = finalQueue.map { MediaItemMapper.toMediaItem(it) }

        player.shuffleModeEnabled = false
        player.setMediaItems(mediaItems, finalIndex, 0L)
        player.prepare()
        player.play()

        _playerState.update {
            it.copy(
                queue = queueTracks.toList(),
                currentIndex = finalIndex,
                currentTrack = queueTracks[finalIndex],
                isPlaying = true,
                isShuffleEnabled = isShuffleActive
            )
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
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        player.seekTo(positionMs.coerceAtLeast(0L))
        _playerState.update { it.copy(currentPositionMs = positionMs) }
    }

    fun skipToNext() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        }
    }

    fun skipToPrevious() {
        val player = controller ?: return
        if (player.currentPosition > 3000) {
            // If played more than 3 seconds, restart current track
            player.seekTo(0L)
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val player = controller ?: return
        val newShuffle = !isShuffleActive
        isShuffleActive = newShuffle
        player.shuffleModeEnabled = false

        if (queueTracks.size <= 1) {
            if (!newShuffle) originalQueueTracks.clear()
            _playerState.update { it.copy(isShuffleEnabled = newShuffle) }
            return
        }

        val curIndex = player.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex)
        val currentTrack = queueTracks[curIndex]

        if (newShuffle) {
            originalQueueTracks.clear()
            originalQueueTracks.addAll(queueTracks)

            val rest = queueTracks.filterIndexed { i, _ -> i != curIndex }.shuffled()
            // Remove items around the active item so playback continues uninterrupted.
            if (curIndex < queueTracks.lastIndex) {
                player.removeMediaItems(curIndex + 1, queueTracks.size)
            }
            if (curIndex > 0) {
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
                if (curIndex < queueTracks.lastIndex) {
                    player.removeMediaItems(curIndex + 1, queueTracks.size)
                }
                if (curIndex > 0) {
                    player.removeMediaItems(0, curIndex)
                }
                if (targetIndex > 0) {
                    val before = restored.subList(0, targetIndex).map { MediaItemMapper.toMediaItem(it) }
                    player.addMediaItems(0, before)
                }
                if (targetIndex < restored.lastIndex) {
                    val after = restored.subList(targetIndex + 1, restored.size).map { MediaItemMapper.toMediaItem(it) }
                    player.addMediaItems(targetIndex + 1, after)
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
    }

    fun toggleRepeatMode() {
        val player = controller ?: return
        val nextMode = when (_playerState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val media3Mode = when (nextMode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        player.repeatMode = media3Mode
        _playerState.update { it.copy(repeatMode = nextMode) }
    }

    fun addToQueue(track: TrackEntity) {
        val player = controller ?: return
        queueTracks.add(track)
        if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
            originalQueueTracks.add(track)
        }
        player.addMediaItem(MediaItemMapper.toMediaItem(track))
        _playerState.update { it.copy(queue = queueTracks.toList()) }
    }

    fun playNext(track: TrackEntity) {
        val player = controller ?: return
        val nextIndex = (player.currentMediaItemIndex + 1).coerceAtMost(queueTracks.size)
        queueTracks.add(nextIndex, track)
        if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
            originalQueueTracks.add(track)
        }
        player.addMediaItem(nextIndex, MediaItemMapper.toMediaItem(track))
        _playerState.update { it.copy(queue = queueTracks.toList()) }
    }

    fun removeFromQueue(index: Int) {
        val player = controller ?: return
        if (index in queueTracks.indices) {
            val removed = queueTracks.removeAt(index)
            if (isShuffleActive && originalQueueTracks.isNotEmpty()) {
                val origIdx = originalQueueTracks.indexOfFirst { it.id == removed.id }
                if (origIdx >= 0) originalQueueTracks.removeAt(origIdx)
            }
            player.removeMediaItem(index)
            _playerState.update { it.copy(queue = queueTracks.toList()) }
        }
    }

    fun clearQueue() {
        val player = controller ?: return
        player.clearMediaItems()
        queueTracks.clear()
        originalQueueTracks.clear()
        _playerState.update {
            it.copy(
                queue = emptyList(),
                currentTrack = null,
                currentIndex = -1,
                isPlaying = false,
                currentPositionMs = 0L,
                durationMs = 0L
            )
        }
    }

    private var sleepTimerJob: Job? = null

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null

        if (minutes <= 0 && minutes != -1) {
            controller?.volume = 1.0f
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

            controller?.volume = 0.0f
            controller?.pause()
            delay(500L)
            controller?.volume = 1.0f
            _playerState.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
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

    fun release() {
        stopProgressTracker()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
    }

    companion object {
        @Volatile
        private var INSTANCE: PlayerManager? = null

        fun getInstance(context: Context): PlayerManager {
            return INSTANCE ?: synchronized(this) {
                val instance = PlayerManager(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }

        /** Updates the in-memory queue/currentTrack like state if PlayerManager is initialized. */
        fun syncTrackLiked(trackId: Long, isLiked: Boolean) {
            INSTANCE?.updateTrackLiked(trackId, isLiked)
        }
    }
}

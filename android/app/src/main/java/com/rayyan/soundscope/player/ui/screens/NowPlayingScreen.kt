package com.rayyan.soundscope.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.lyrics.LrcParser
import com.rayyan.soundscope.player.data.lyrics.LyricsCandidate
import com.rayyan.soundscope.player.data.lyrics.LyricsProvider
import com.rayyan.soundscope.player.data.lyrics.OnlineLyricsClient
import com.rayyan.soundscope.player.data.preferences.AppPreferences
import com.rayyan.soundscope.player.data.preferences.LyricsFontSize
import com.rayyan.soundscope.player.player.RepeatMode
import com.rayyan.soundscope.player.ui.components.CompactChoiceChip
import com.rayyan.soundscope.player.ui.components.RadioTuningControls
import com.rayyan.soundscope.player.ui.components.SoundScopeArtwork
import com.rayyan.soundscope.player.ui.components.formatDuration
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.rememberAmbientColor
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.LyricsUiState
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

private fun formatSpeed(speed: Float): String {
    val rounded = ((speed * 100f).toInt()) / 100f
    return if (abs(rounded - rounded.toInt()) < 0.01f) {
        "${rounded.toInt()}.0x"
    } else if (abs(rounded * 10f - (rounded * 10f).toInt()) < 0.01f) {
        String.format(Locale.US, "%.1fx", rounded)
    } else {
        String.format(Locale.US, "%.2fx", rounded)
    }
}

private fun formatCompactSleepBadge(minutes: Int?, remainingSeconds: Long?): String? {
    if (minutes == null) return null
    if (minutes == -1) return "END"
    val remSec = remainingSeconds ?: (minutes * 60L)
    val mins = ceil(remSec / 60.0).toInt()
    return if (mins > 0) "${mins}m" else "${remSec}s"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playerViewModel: PlayerViewModel,
    libraryViewModel: LibraryViewModel,
    onCollapse: () -> Unit,
    onRequestAddToPlaylist: (TrackEntity) -> Unit = {},
    onShowTrackInfo: (TrackEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val context = LocalContext.current
    val density = LocalDensity.current
    val appPrefs = remember(context) { AppPreferences.getInstance(context) }
    val lyricsFontSize by appPrefs.lyricsFontSize.collectAsState()

    val playerState by playerViewModel.playerState.collectAsState()
    val lyricsState by playerViewModel.lyricsState.collectAsState()
    val track = playerState.currentTrack ?: return

    val ambient by rememberAmbientColor(track.coverUriString)

    // Scrubber state — tracks active drag + short post-seek lock to eliminate thumb snap-back
    var isScrubbing by remember(track.id) { mutableStateOf(false) }
    var scrubPositionMs by remember(track.id) { mutableLongStateOf(0L) }
    var pendingSeekMs by remember(track.id) { mutableStateOf<Long?>(null) }

    LaunchedEffect(pendingSeekMs, playerState.currentPositionMs) {
        val target = pendingSeekMs ?: return@LaunchedEffect
        if (abs(playerState.currentPositionMs - target) <= 1500L) {
            pendingSeekMs = null
        }
    }
    LaunchedEffect(pendingSeekMs) {
        if (pendingSeekMs != null) {
            delay(650L)
            pendingSeekMs = null
        }
    }

    val durationMs = playerState.durationMs.coerceAtLeast(1L)
    val displayPositionMs = when {
        isScrubbing -> scrubPositionMs
        pendingSeekMs != null -> pendingSeekMs!!
        else -> playerState.currentPositionMs
    }.coerceIn(0L, durationMs)

    var showLyricsTab by remember { mutableStateOf(false) }
    var showPlaybackToolsSheet by remember { mutableStateOf(false) }
    var showLyricsSettingsSheet by remember { mutableStateOf(false) }
    var showCandidateSheet by remember { mutableStateOf(false) }
    var showRadioSheet by remember { mutableStateOf(false) }

    // System back exits lyrics mode back to cover stage first
    BackHandler(enabled = showLyricsTab) {
        showLyricsTab = false
    }

    // Swipe-down-to-collapse gesture state (attached only to header / non-scrollable cover stage)
    val collapseThresholdPx = remember(density) { with(density) { 120.dp.toPx() } }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var isDraggingCollapse by remember { mutableStateOf(false) }
    val animatedDragY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = if (isDraggingCollapse) {
            snap()
        } else {
            spring(dampingRatio = 0.82f, stiffness = 420f)
        },
        label = "collapseDragY"
    )

    val collapseSwipeModifier = Modifier.pointerInput(collapseThresholdPx, onCollapse) {
        detectVerticalDragGestures(
            onDragStart = { isDraggingCollapse = true },
            onDragEnd = {
                val shouldCollapse = dragOffsetY > collapseThresholdPx
                isDraggingCollapse = false
                dragOffsetY = 0f
                if (shouldCollapse) {
                    onCollapse()
                }
            },
            onDragCancel = {
                isDraggingCollapse = false
                dragOffsetY = 0f
            },
            onVerticalDrag = { _, dragAmount ->
                dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
            }
        )
    }

    // Auto-fetch lyrics when Lyrics mode is open and track changes
    LaunchedEffect(track.id, showLyricsTab) {
        if (showLyricsTab) {
            playerViewModel.loadLyricsForTrack(track)
        }
    }

    val activeResult = lyricsState.result?.takeIf { lyricsState.trackId == track.id }
    val isSpeedModified = abs(playerState.playbackSpeed - 1.0f) >= 0.01f
    val sleepBadge = formatCompactSleepBadge(
        playerState.sleepTimerMinutes,
        playerState.sleepTimerRemainingSeconds
    )
    val toolsBadgeText = sleepBadge ?: if (isSpeedModified) formatSpeed(playerState.playbackSpeed) else null

    val topAlpha = if (colors.isLight) 0.24f else 0.42f
    val midAlpha = if (colors.isLight) 0.08f else 0.14f

    val ambientBackdrop = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to ambient.copy(alpha = topAlpha),
            0.46f to ambient.copy(alpha = midAlpha),
            0.84f to colors.background,
            1.0f to colors.background
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = animatedDragY
                val dragRatio = (animatedDragY / 1100f).coerceIn(0f, 1f)
                alpha = 1f - (dragRatio * 0.22f)
            }
            .background(colors.background)
            .background(ambientBackdrop)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 1. Minimalist Top Bar (3 elements ONLY: Collapse, Eyebrow + Album, Inspector MoreVert)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(collapseSwipeModifier)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = strings.back,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = if (showLyricsTab) {
                            strings.lyricsTab.uppercase()
                        } else {
                            strings.playingFromAlbum.uppercase()
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = track.album.ifBlank { track.artist },
                        color = colors.textPrimary.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { onShowTrackInfo(track) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = strings.trackInfo,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Optional non-intrusive playback error banner
            val playbackError = playerState.playbackError
            if (!playbackError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.danger.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = playbackError,
                        color = colors.textPrimary,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { playerViewModel.clearPlaybackError() },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.dismiss,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // 2. Main Stage: Smooth Crossfade between Cover Mode & Immersive Lyrics Mode
            AnimatedContent(
                targetState = showLyricsTab,
                transitionSpec = {
                    (fadeIn(tween(240)) + scaleIn(
                        initialScale = 0.985f,
                        animationSpec = tween(240)
                    )).togetherWith(fadeOut(tween(180)))
                },
                label = "nowPlayingStageMode",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { isLyricsMode ->
                if (!isLyricsMode) {
                    CoverModeStage(
                        track = track,
                        isPlaying = playerState.isPlaying,
                        displayPositionMs = displayPositionMs,
                        durationMs = durationMs,
                        isShuffleEnabled = playerState.isShuffleEnabled,
                        repeatMode = playerState.repeatMode,
                        ambient = ambient,
                        toolsBadgeText = toolsBadgeText,
                        hasSleepTimer = playerState.sleepTimerMinutes != null,
                        collapseSwipeModifier = collapseSwipeModifier,
                        onToggleLike = { playerViewModel.toggleLike(track, !track.isLiked) },
                        onScrubStart = { pos ->
                            isScrubbing = true
                            scrubPositionMs = pos
                        },
                        onScrubChange = { pos ->
                            isScrubbing = true
                            scrubPositionMs = pos
                        },
                        onScrubFinish = { pos ->
                            isScrubbing = false
                            pendingSeekMs = pos
                            playerViewModel.seekTo(pos)
                        },
                        onScrubCancel = { isScrubbing = false },
                        onToggleShuffle = { playerViewModel.toggleShuffle() },
                        onSkipPrevious = { playerViewModel.skipToPrevious() },
                        onTogglePlayPause = { playerViewModel.togglePlayPause() },
                        onSkipNext = { playerViewModel.skipToNext() },
                        onToggleRepeat = { playerViewModel.toggleRepeatMode() },
                        onOpenLyrics = { showLyricsTab = true },
                        onOpenSongRadio = { showRadioSheet = true },
                        onOpenPlaybackTools = { showPlaybackToolsSheet = true },
                        onOpenQueue = { playerViewModel.setQueueSheetVisible(true) }
                    )
                } else {
                    ImmersiveLyricsStage(
                        track = track,
                        lyricsState = lyricsState,
                        lyricsFontSize = lyricsFontSize,
                        isPlaying = playerState.isPlaying,
                        displayPositionMs = displayPositionMs,
                        durationMs = durationMs,
                        ambient = ambient,
                        collapseSwipeModifier = collapseSwipeModifier,
                        onCloseLyrics = { showLyricsTab = false },
                        onOpenLyricsSettings = { showLyricsSettingsSheet = true },
                        onSearchLyrics = {
                            if (lyricsState.activeProvider != LyricsProvider.LOCAL) {
                                showCandidateSheet = true
                                playerViewModel.searchLyricsCandidates(track, lyricsState.activeProvider)
                            } else {
                                showLyricsSettingsSheet = true
                            }
                        },
                        onDismissError = { playerViewModel.clearLyricsError() },
                        onSeekTo = { ms ->
                            pendingSeekMs = ms
                            playerViewModel.seekTo(ms)
                        },
                        onScrubStart = { pos ->
                            isScrubbing = true
                            scrubPositionMs = pos
                        },
                        onScrubChange = { pos ->
                            isScrubbing = true
                            scrubPositionMs = pos
                        },
                        onScrubFinish = { pos ->
                            isScrubbing = false
                            pendingSeekMs = pos
                            playerViewModel.seekTo(pos)
                        },
                        onScrubCancel = { isScrubbing = false },
                        onSkipPrevious = { playerViewModel.skipToPrevious() },
                        onTogglePlayPause = { playerViewModel.togglePlayPause() },
                        onSkipNext = { playerViewModel.skipToNext() },
                        onOpenQueue = { playerViewModel.setQueueSheetVisible(true) }
                    )
                }
            }
        }
    }

    // --- Unified Playback Tools Bottom Sheet (Speed + Sleep Timer + Add to Playlist) ---
    if (showPlaybackToolsSheet) {
        PlaybackToolsBottomSheet(
            playbackSpeed = playerState.playbackSpeed,
            sleepTimerMinutes = playerState.sleepTimerMinutes,
            sleepTimerRemainingSeconds = playerState.sleepTimerRemainingSeconds,
            onSelectSpeed = { speed -> playerViewModel.setPlaybackSpeed(speed) },
            onSelectSleepTimer = { minutes -> playerViewModel.setSleepTimer(minutes) },
            onAddToPlaylist = {
                showPlaybackToolsSheet = false
                onRequestAddToPlaylist(track)
            },
            onDismiss = { showPlaybackToolsSheet = false }
        )
    }

    // --- Song Radio Bottom Sheet ---
    if (showRadioSheet) {
        val radioMode by libraryViewModel.radioMode.collectAsState()
        val radioEraMode by libraryViewModel.radioEraMode.collectAsState()
        SongRadioBottomSheet(
            track = track,
            radioMode = radioMode,
            radioEraMode = radioEraMode,
            onSelectMode = { libraryViewModel.setRadioMode(it) },
            onSelectEra = { libraryViewModel.setRadioEraMode(it) },
            onStartRadio = {
                val queue = libraryViewModel.buildSongRadio(track)
                if (queue.isNotEmpty()) {
                    playerViewModel.playQueue(queue, 0)
                }
                showRadioSheet = false
            },
            onDismiss = { showRadioSheet = false }
        )
    }

    // --- Lyrics Settings Bottom Sheet ---
    if (showLyricsSettingsSheet) {
        val isSyncedActive = activeResult?.synced == true && activeResult.baseLines.isNotEmpty()
        LyricsSettingsBottomSheet(
            lyricsState = lyricsState,
            lyricsFontSize = lyricsFontSize,
            isSyncedActive = isSyncedActive,
            onSelectProvider = { provider ->
                playerViewModel.loadLyricsForTrack(track, provider, forceRefresh = true)
            },
            onOpenCandidates = {
                showLyricsSettingsSheet = false
                if (lyricsState.activeProvider != LyricsProvider.LOCAL) {
                    showCandidateSheet = true
                    playerViewModel.searchLyricsCandidates(track, lyricsState.activeProvider)
                }
            },
            onSelectFontSize = { size -> appPrefs.setLyricsFontSize(size) },
            onNudgeOffset = { deltaMs -> playerViewModel.nudgeLyricsOffset(track, deltaMs) },
            onResetOffset = { playerViewModel.resetLyricsOffset(track) },
            onDismiss = { showLyricsSettingsSheet = false }
        )
    }

    // --- Lyrics Candidate Picker Bottom Sheet ---
    if (showCandidateSheet) {
        LyricsCandidateBottomSheet(
            track = track,
            lyricsState = lyricsState,
            onSearch = { query ->
                playerViewModel.searchLyricsCandidates(
                    track = track,
                    provider = lyricsState.activeProvider,
                    customQuery = query
                )
            },
            onPickCandidate = { candidate ->
                playerViewModel.selectLyricsCandidate(track, candidate)
                showCandidateSheet = false
            },
            onDismiss = { showCandidateSheet = false }
        )
    }
}

@Composable
private fun CoverModeStage(
    track: TrackEntity,
    isPlaying: Boolean,
    displayPositionMs: Long,
    durationMs: Long,
    isShuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    ambient: Color,
    toolsBadgeText: String?,
    hasSleepTimer: Boolean,
    collapseSwipeModifier: Modifier,
    onToggleLike: () -> Unit,
    onScrubStart: (Long) -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleRepeat: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenSongRadio: () -> Unit,
    onOpenPlaybackTools: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val coverScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.91f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
        label = "coverScale"
    )
    val coverElevation by animateDpAsState(
        targetValue = if (isPlaying) 24.dp else 10.dp,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 300f),
        label = "coverElevation"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Hero Album Artwork Stage — adapts cleanly to shorter screens so controls never clip
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(collapseSwipeModifier)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val artSize = minOf(maxWidth, maxHeight).coerceAtMost(420.dp)
            Box(
                modifier = Modifier
                    .size(artSize)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    }
                    .shadow(
                        elevation = coverElevation,
                        shape = RoundedCornerShape(20.dp),
                        ambientColor = ambient.copy(alpha = 0.45f),
                        spotColor = Color.Black.copy(alpha = 0.65f)
                    )
            ) {
                SoundScopeArtwork(
                    coverUri = track.coverUriString,
                    contentDescription = track.title,
                    cornerRadius = 20.dp,
                    showBorder = true,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Track Meta Row (Bold 22sp Marquee Title + 15sp Artist + Like Heart)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            ) {
                Text(
                    text = track.title,
                    color = colors.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.025).em,
                    maxLines = 1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(
                            iterations = Int.MAX_VALUE,
                            velocity = 34.dp
                        )
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = track.artist,
                    color = colors.textSecondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            LikeHeartButton(
                isLiked = track.isLiked,
                contentDescription = strings.likedSongs,
                onClick = onToggleLike
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Precision Scrubber
        PrecisionScrubber(
            positionMs = displayPositionMs,
            durationMs = durationMs,
            ambient = ambient,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubFinish = onScrubFinish,
            onScrubCancel = onScrubCancel,
            modifier = Modifier.fillMaxWidth()
        )

        // Timestamps & Centered Audio Spec Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(displayPositionMs),
                style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                color = colors.textSecondary
            )

            track.audioSpecBadge()?.let { spec ->
                Text(
                    text = spec,
                    style = TabularMonoStyle.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.4.sp
                    ),
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.surfaceElevated.copy(alpha = if (colors.isLight) 0.85f else 0.72f))
                        .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }

            Text(
                text = formatDuration(durationMs),
                style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                color = colors.textTertiary
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Transport Controls Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TransportToggleIcon(
                icon = Icons.Rounded.Shuffle,
                contentDescription = strings.shuffle,
                isActive = isShuffleEnabled,
                onClick = onToggleShuffle
            )

            IconButton(
                onClick = onSkipPrevious,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(36.dp)
                )
            }

            HeroPlayPauseButton(
                isPlaying = isPlaying,
                ambient = ambient,
                size = 68.dp,
                iconSize = 36.dp,
                onClick = onTogglePlayPause
            )

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(36.dp)
                )
            }

            TransportToggleIcon(
                icon = if (repeatMode == RepeatMode.ONE) {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                },
                contentDescription = "Repeat",
                isActive = repeatMode != RepeatMode.OFF,
                onClick = onToggleRepeat
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Clean 4-Icon Bottom Utility Bar (Lyrics, Song Radio, Playback Tools, Queue)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomUtilityIconButton(
                icon = Icons.Rounded.Lyrics,
                contentDescription = strings.lyricsTab,
                isActive = false,
                onClick = onOpenLyrics
            )

            BottomUtilityIconButton(
                icon = Icons.Rounded.Radio,
                contentDescription = strings.songRadio,
                isActive = false,
                onClick = onOpenSongRadio
            )

            BottomUtilityIconButton(
                icon = if (hasSleepTimer) Icons.Rounded.Timer else Icons.Rounded.Tune,
                contentDescription = strings.playbackTools,
                isActive = toolsBadgeText != null,
                badgeText = toolsBadgeText,
                onClick = onOpenPlaybackTools
            )

            BottomUtilityIconButton(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = strings.queueTitle,
                isActive = false,
                onClick = onOpenQueue
            )
        }
    }
}

@Composable
private fun ImmersiveLyricsStage(
    track: TrackEntity,
    lyricsState: LyricsUiState,
    lyricsFontSize: LyricsFontSize,
    isPlaying: Boolean,
    displayPositionMs: Long,
    durationMs: Long,
    ambient: Color,
    collapseSwipeModifier: Modifier,
    onCloseLyrics: () -> Unit,
    onOpenLyricsSettings: () -> Unit,
    onSearchLyrics: () -> Unit,
    onDismissError: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubStart: (Long) -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val activeResult = lyricsState.result?.takeIf { lyricsState.trackId == track.id }
    val displayLines = remember(lyricsState.trackId, lyricsState.effectiveLines, activeResult, lyricsState.offsetMs) {
        when {
            lyricsState.trackId == track.id && lyricsState.effectiveLines.isNotEmpty() -> lyricsState.effectiveLines
            activeResult == null -> emptyList()
            activeResult.synced -> LrcParser.applyOffset(activeResult.baseLines, lyricsState.offsetMs)
            else -> activeResult.baseLines
        }
    }
    val activeLineIdx = remember(displayLines, displayPositionMs, activeResult?.synced) {
        if (activeResult?.synced == true) {
            LrcParser.findActiveLineIndex(displayLines, displayPositionMs)
        } else {
            -1
        }
    }

    val listState = rememberLazyListState()
    var isUserDragging by remember { mutableStateOf(false) }
    var isManualScrollPaused by remember { mutableStateOf(false) }
    var manualScrollResumeToken by remember { mutableIntStateOf(0) }

    // Distinguish real user touch drags from programmatic animateScrollToItem
    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    isUserDragging = true
                    isManualScrollPaused = true
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    isUserDragging = false
                    manualScrollResumeToken++
                }
            }
        }
    }

    // Resume auto-scroll gracefully 3.5s after user stops manually scrolling
    LaunchedEffect(manualScrollResumeToken, isUserDragging) {
        if (!isUserDragging && isManualScrollPaused) {
            delay(3500L)
            isManualScrollPaused = false
        }
    }

    // Reset lyrics scroll when track changes
    LaunchedEffect(track.id) {
        isManualScrollPaused = false
        listState.scrollToItem(0)
    }

    // Smooth auto-scroll to active line centered in upper third unless user is manually scrolling
    LaunchedEffect(activeLineIdx, isUserDragging, isManualScrollPaused) {
        if (activeLineIdx >= 0 && !isUserDragging && !isManualScrollPaused) {
            val viewportHeight = listState.layoutInfo.viewportSize.height
            val centerOffset = if (viewportHeight > 0) -(viewportHeight * 0.28f).toInt() else 0
            listState.animateScrollToItem(index = activeLineIdx, scrollOffset = centerOffset)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 1. Compact Mini Header (44.dp cover + Title + Artist + single Tune/Settings icon)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(collapseSwipeModifier)
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SoundScopeArtwork(
                coverUri = track.coverUriString,
                contentDescription = track.title,
                cornerRadius = 8.dp,
                showBorder = true,
                modifier = Modifier
                    .size(44.dp)
                    .clickable(onClick = onCloseLyrics)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onCloseLyrics)
            ) {
                Text(
                    text = track.title,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.artist,
                        color = colors.textSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (activeResult?.synced == true && lyricsState.offsetMs != 0) {
                        Text(
                            text = LrcParser.formatOffsetLabel(lyricsState.offsetMs),
                            style = TabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.primaryDim)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated.copy(alpha = 0.65f))
                    .border(0.5.dp, colors.borderSubtle, CircleShape)
                    .clickable(onClick = onOpenLyricsSettings),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = strings.lyricsSettings,
                    tint = colors.textPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Optional non-intrusive error pill
        if (!lyricsState.errorMessage.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.danger.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = lyricsState.errorMessage,
                    color = colors.textPrimary,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismissError,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.dismiss,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        // 2. Full-Screen Borderless Lyrics Area (~70% height) with smooth top & bottom fade masks
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when {
                lyricsState.isLoading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = strings.loadingLyrics,
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = lyricsState.activeProvider.label,
                            style = TabularMonoStyle.copy(fontSize = 11.sp),
                            color = colors.textTertiary
                        )
                    }
                }

                activeResult == null || !activeResult.hasLyrics || displayLines.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = colors.textTertiary.copy(alpha = 0.65f),
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = strings.noLyricsFound,
                            color = colors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = lyricsState.activeProvider.label,
                            color = colors.textTertiary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = onSearchLyrics,
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = strings.searchLyrics,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(onClick = onOpenLyricsSettings) {
                            Text(
                                text = strings.lyricsSettings,
                                color = colors.textSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                else -> {
                    val activeFontSp = (lyricsFontSize.sp + 4).sp
                    val baseFontSp = lyricsFontSize.sp.sp

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.08f to Color.Black,
                                        0.86f to Color.Black,
                                        1.0f to Color.Transparent
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            },
                        contentPadding = PaddingValues(
                            start = 24.dp,
                            end = 24.dp,
                            top = 48.dp,
                            bottom = 112.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(
                            items = displayLines,
                            key = { idx, line -> "${idx}_${line.timeMs ?: -1L}" }
                        ) { index, line ->
                            val isSynced = activeResult.synced
                            val isActive = isSynced && index == activeLineIdx
                            val isPast = isSynced && activeLineIdx >= 0 && index < activeLineIdx

                            val targetColor = when {
                                !isSynced -> colors.textPrimary.copy(alpha = 0.88f)
                                isActive -> colors.textPrimary
                                isPast -> colors.textPrimary.copy(alpha = 0.36f)
                                else -> colors.textPrimary.copy(alpha = 0.62f)
                            }
                            val animatedColor by animateColorAsState(
                                targetValue = targetColor,
                                animationSpec = tween(durationMillis = 260),
                                label = "lyricLineColor"
                            )
                            val lineScale by animateFloatAsState(
                                targetValue = if (isActive) 1.03f else 1.0f,
                                animationSpec = spring(dampingRatio = 0.8f, stiffness = 360f),
                                label = "lyricLineScale"
                            )

                            val lineText = line.text.ifBlank { "♪" }
                            val fontSize = if (isActive) activeFontSp else baseFontSp

                            Text(
                                text = lineText,
                                color = animatedColor,
                                fontSize = fontSize,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                lineHeight = (fontSize.value * 1.38f).sp,
                                letterSpacing = (-0.015).em,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = lineScale
                                        scaleY = lineScale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    }
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = isSynced && line.timeMs != null) {
                                        line.timeMs?.let { targetMs ->
                                            isManualScrollPaused = false
                                            onSeekTo(targetMs)
                                        }
                                    }
                                    .padding(vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Slim Persistent Playback Strip at Bottom (Scrubber + Play/Pause + Lyrics Close Toggle)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(top = 4.dp, bottom = 12.dp)
        ) {
            PrecisionScrubber(
                positionMs = displayPositionMs,
                durationMs = durationMs,
                ambient = ambient,
                onScrubStart = onScrubStart,
                onScrubChange = onScrubChange,
                onScrubFinish = onScrubFinish,
                onScrubCancel = onScrubCancel,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDuration(displayPositionMs),
                    style = TabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = colors.textSecondary
                )
                Text(
                    text = formatDuration(durationMs),
                    style = TabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = colors.textTertiary
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomUtilityIconButton(
                    icon = Icons.Rounded.Lyrics,
                    contentDescription = strings.coverTab,
                    isActive = true,
                    onClick = onCloseLyrics
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    HeroPlayPauseButton(
                        isPlaying = isPlaying,
                        ambient = ambient,
                        size = 54.dp,
                        iconSize = 30.dp,
                        onClick = onTogglePlayPause
                    )

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                BottomUtilityIconButton(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = strings.queueTitle,
                    isActive = false,
                    onClick = onOpenQueue
                )
            }
        }
    }
}

@Composable
private fun PrecisionScrubber(
    positionMs: Long,
    durationMs: Long,
    ambient: Color,
    onScrubStart: (Long) -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    var isDragging by remember { mutableStateOf(false) }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.dp,
        animationSpec = tween(durationMillis = 120),
        label = "scrubberTrackHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 8.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 500f),
        label = "scrubberThumbRadius"
    )

    val inactiveTrackColor = colors.textPrimary.copy(alpha = if (colors.isLight) 0.14f else 0.18f)
    val activeStartColor = ambient.copy(alpha = 0.90f)
    val activeEndColor = colors.primary
    val thumbFillColor = colors.textPrimary
    val thumbStrokeColor = colors.primary

    Box(
        modifier = modifier
            .height(30.dp)
            .pointerInput(safeDuration) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val widthPx = size.width.coerceAtLeast(1)
                    fun xToMs(x: Float): Long {
                        val f = (x / widthPx.toFloat()).coerceIn(0f, 1f)
                        return (f * safeDuration).toLong()
                    }

                    isDragging = true
                    var latestMs = xToMs(down.position.x)
                    onScrubStart(latestMs)

                    val completed = horizontalDrag(down.id) { change ->
                        change.consume()
                        latestMs = xToMs(change.position.x)
                        onScrubChange(latestMs)
                    }

                    isDragging = false
                    if (completed) {
                        onScrubFinish(latestMs)
                    } else {
                        onScrubCancel()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val thumbR = thumbRadius.toPx()
            val trackH = trackHeight.toPx()
            val startX = thumbR
            val endX = (size.width - thumbR).coerceAtLeast(startX)
            val activeX = startX + (endX - startX) * fraction

            // Inactive track
            drawLine(
                color = inactiveTrackColor,
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = trackH,
                cap = StrokeCap.Round
            )

            // Active gradient track
            if (activeX > startX) {
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(activeStartColor, activeEndColor),
                        startX = startX,
                        endX = activeX.coerceAtLeast(startX + 1f)
                    ),
                    start = Offset(startX, cy),
                    end = Offset(activeX, cy),
                    strokeWidth = trackH,
                    cap = StrokeCap.Round
                )
            }

            // Soft glow halo while actively scrubbing
            if (isDragging) {
                drawCircle(
                    color = thumbStrokeColor.copy(alpha = 0.24f),
                    radius = thumbR * 1.9f,
                    center = Offset(activeX, cy)
                )
            }

            // Crisp circular thumb
            drawCircle(
                color = thumbFillColor,
                radius = thumbR,
                center = Offset(activeX, cy)
            )
            drawCircle(
                color = thumbStrokeColor,
                radius = thumbR,
                center = Offset(activeX, cy),
                style = Stroke(width = 1.75.dp.toPx())
            )
        }
    }
}

@Composable
private fun HeroPlayPauseButton(
    isPlaying: Boolean,
    ambient: Color,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.91f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
        label = "playButtonPressScale"
    )

    val containerColor = colors.textPrimary
    val contentColor = if (colors.isLight) Color.White else colors.bgApp

    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(
                elevation = if (isPlaying) 14.dp else 8.dp,
                shape = CircleShape,
                ambientColor = ambient.copy(alpha = 0.42f),
                spotColor = Color.Black.copy(alpha = 0.50f)
            )
            .clip(CircleShape)
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = "Play/Pause",
            tint = contentColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun LikeHeartButton(
    isLiked: Boolean,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    var popTrigger by remember { mutableIntStateOf(0) }
    var isPopping by remember { mutableStateOf(false) }

    LaunchedEffect(popTrigger) {
        if (popTrigger > 0) {
            isPopping = true
            delay(140L)
            isPopping = false
        }
    }

    val heartScale by animateFloatAsState(
        targetValue = if (isPopping) 1.24f else 1.0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = 520f),
        label = "heartPopScale"
    )

    IconButton(
        onClick = {
            if (!isLiked) popTrigger++
            onClick()
        },
        modifier = Modifier.size(48.dp)
    ) {
        Icon(
            imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = contentDescription,
            tint = if (isLiked) colors.rose else colors.textSecondary,
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer {
                    scaleX = heartScale
                    scaleY = heartScale
                }
        )
    }
}

@Composable
private fun TransportToggleIcon(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isActive) colors.primary else colors.textSecondary.copy(alpha = 0.78f),
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(if (isActive) colors.primary else Color.Transparent)
            )
        }
    }
}

@Composable
private fun BottomUtilityIconButton(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    badgeText: String? = null,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    Box(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (isActive) colors.primaryDim else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = if (badgeText != null) 12.dp else 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isActive) colors.primary else colors.textSecondary,
                modifier = Modifier.size(22.dp)
            )
            if (badgeText != null) {
                Text(
                    text = badgeText,
                    style = TabularMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                    color = colors.primary
                )
            }
        }
    }
}

// --- Unified Playback Tools Sheet (Playback Speed + Sleep Timer + Add to Playlist) ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackToolsBottomSheet(
    playbackSpeed: Float,
    sleepTimerMinutes: Int?,
    sleepTimerRemainingSeconds: Long?,
    onSelectSpeed: (Float) -> Unit,
    onSelectSleepTimer: (Int) -> Unit,
    onAddToPlaylist: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val sleepOptions = remember(strings) {
        listOf(
            strings.sleepTimerOff to 0,
            "15 min" to 15,
            "30 min" to 30,
            "45 min" to 45,
            "60 min" to 60,
            strings.sleepTimerEndOfTrack to -1
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = strings.playbackTools,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )

            // 1. Playback Speed
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = strings.playbackSpeed.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textTertiary
                        )
                    }
                    Text(
                        text = formatSpeed(playbackSpeed),
                        style = TabularMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        color = if (abs(playbackSpeed - 1.0f) >= 0.01f) colors.primary else colors.textSecondary
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PLAYBACK_SPEEDS.forEach { speed ->
                        val isSelected = abs(playbackSpeed - speed) < 0.01f
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSelected) colors.primary else colors.surfaceElevated)
                                .border(
                                    0.5.dp,
                                    if (isSelected) colors.primary else colors.borderSubtle,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectSpeed(speed) }
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = formatSpeed(speed),
                                style = TabularMonoStyle.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isSelected) colors.onPrimary else colors.textPrimary
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            // 2. Sleep Timer
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = strings.sleepTimer.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textTertiary
                        )
                    }

                    formatCompactSleepBadge(sleepTimerMinutes, sleepTimerRemainingSeconds)?.let { status ->
                        Text(
                            text = status,
                            style = TabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.primaryDim)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                // 2 rows x 3 balanced pills
                sleepOptions.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (label, minutes) ->
                            val isSelected = when (minutes) {
                                0 -> sleepTimerMinutes == null
                                else -> sleepTimerMinutes == minutes
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) colors.primaryDim else colors.surfaceElevated)
                                    .border(
                                        0.75.dp,
                                        if (isSelected) colors.primary.copy(alpha = 0.55f) else colors.borderSubtle,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectSleepTimer(minutes) }
                                    .padding(horizontal = 8.dp, vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) colors.primary else colors.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            // 3. Add to Playlist Quick Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceElevated)
                    .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(14.dp))
                    .clickable(onClick = onAddToPlaylist)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = strings.addToPlaylist,
                        color = colors.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// --- Song Radio Bottom Sheet ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongRadioBottomSheet(
    track: TrackEntity,
    radioMode: String,
    radioEraMode: String,
    onSelectMode: (String) -> Unit,
    onSelectEra: (String) -> Unit,
    onStartRadio: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.startSongRadio,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "${track.title} — ${track.artist}",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            RadioTuningControls(
                radioMode = radioMode,
                radioEraMode = radioEraMode,
                onSelectMode = onSelectMode,
                onSelectEra = onSelectEra
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onStartRadio,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Radio,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.startSongRadio,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }
    }
}

// --- Lyrics Settings Bottom Sheet ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsSettingsBottomSheet(
    lyricsState: LyricsUiState,
    lyricsFontSize: LyricsFontSize,
    isSyncedActive: Boolean,
    onSelectProvider: (LyricsProvider) -> Unit,
    onOpenCandidates: () -> Unit,
    onSelectFontSize: (LyricsFontSize) -> Unit,
    onNudgeOffset: (Int) -> Unit,
    onResetOffset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = strings.lyricsSettingsTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )

            // 1. Source Provider selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.lyricsSourceLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LyricsProvider.entries.forEach { provider ->
                        CompactChoiceChip(
                            label = if (provider == LyricsProvider.LOCAL) strings.localLyrics else provider.label,
                            selected = lyricsState.activeProvider == provider,
                            onClick = { onSelectProvider(provider) }
                        )
                    }
                }
            }

            // 2. Search Lyrics action (when online provider selected)
            if (lyricsState.activeProvider != LyricsProvider.LOCAL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surfaceElevated)
                        .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenCandidates)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = strings.searchLyrics,
                            tint = colors.primary,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = "${strings.searchLyrics} (${lyricsState.activeProvider.label})",
                            color = colors.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // 3. Font Size selector (S / M / L)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.fontSize.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val sizes = listOf(
                        LyricsFontSize.SMALL to strings.fontSmall,
                        LyricsFontSize.MEDIUM to strings.fontMedium,
                        LyricsFontSize.LARGE to strings.fontLarge
                    )
                    sizes.forEach { (size, label) ->
                        val isSelected = lyricsFontSize == size
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) colors.primaryDim else colors.surfaceElevated)
                                .border(
                                    0.75.dp,
                                    if (isSelected) colors.primary.copy(alpha = 0.55f) else colors.borderSubtle,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectFontSize(size) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) colors.primary else colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // 4. Sync Offset step controls (-0.5s .. +0.5s)
            if (isSyncedActive) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = strings.syncOffset.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textTertiary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceElevated)
                            .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OffsetStepButton(label = "-0.5s") { onNudgeOffset(-500) }
                        OffsetStepButton(label = "-0.1s") { onNudgeOffset(-100) }
                        Text(
                            text = LrcParser.formatOffsetLabel(lyricsState.offsetMs),
                            style = TabularMonoStyle.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (lyricsState.offsetMs != 0) colors.primary else colors.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onResetOffset)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        OffsetStepButton(label = "+0.1s") { onNudgeOffset(100) }
                        OffsetStepButton(label = "+0.5s") { onNudgeOffset(500) }
                    }
                }
            }
        }
    }
}

@Composable
private fun OffsetStepButton(label: String, onClick: () -> Unit) {
    val colors = soundScopeColors()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surface)
            .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
    }
}

// --- Lyrics Candidate Search Bottom Sheet ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsCandidateBottomSheet(
    track: TrackEntity,
    lyricsState: LyricsUiState,
    onSearch: (String) -> Unit,
    onPickCandidate: (LyricsCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val defaultQuery = remember(track.id) {
        val (a, t) = OnlineLyricsClient.normalizeSearchQuery(track.artist, track.title)
        listOf(a, t).filter { it.isNotBlank() }.joinToString(" ")
    }
    var queryText by remember(track.id) { mutableStateOf(defaultQuery) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "${lyricsState.activeProvider.label} · ${strings.searchLyrics}",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = queryText,
                    onValueChange = { queryText = it },
                    singleLine = true,
                    placeholder = { Text("Artist Title", fontSize = 13.sp, color = colors.textTertiary) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(queryText) }),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderSubtle,
                        focusedContainerColor = colors.surfaceElevated,
                        unfocusedContainerColor = colors.surfaceElevated,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onSearch(queryText) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = strings.searchLyrics,
                        tint = colors.onPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when {
                lyricsState.isSearching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.5.dp
                        )
                    }
                }

                lyricsState.candidates.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lyricsState.errorMessage ?: strings.noLyricsFound,
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp, max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = lyricsState.candidates,
                            key = { "${it.provider.id}:${it.candidateId}" }
                        ) { cand ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.surfaceElevated)
                                    .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                                    .clickable { onPickCandidate(cand) }
                                    .padding(horizontal = 14.dp, vertical = 11.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = cand.title.ifBlank { track.title },
                                        color = colors.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = LrcParser.formatDeltaSec(cand.durationDeltaSec),
                                        style = TabularMonoStyle.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = colors.primary
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append(cand.artist)
                                        if (!cand.album.isNullOrBlank()) append(" · ").append(cand.album)
                                        append(if (cand.synced) " · Synced" else " · Plain")
                                    },
                                    color = colors.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (cand.preview.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = cand.preview,
                                        color = colors.textTertiary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

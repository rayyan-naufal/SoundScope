package com.rayyan.soundscope.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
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
import com.rayyan.soundscope.player.ui.components.formatDuration
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.ColorDanger
import com.rayyan.soundscope.player.ui.theme.ColorLiked
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.LyricsUiState
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import kotlin.math.abs

private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

private fun formatSpeed(speed: Float): String {
    val rounded = ((speed * 100f).toInt()) / 100f
    return if (abs(rounded - rounded.toInt()) < 0.01f) {
        "${rounded.toInt()}.0x"
    } else if (abs(rounded * 10f - (rounded * 10f).toInt()) < 0.01f) {
        String.format("%.1fx", rounded)
    } else {
        String.format("%.2fx", rounded)
    }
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
    val appPrefs = remember(context) { AppPreferences.getInstance(context) }
    val lyricsFontSize by appPrefs.lyricsFontSize.collectAsState()

    val playerState by playerViewModel.playerState.collectAsState()
    val lyricsState by playerViewModel.lyricsState.collectAsState()
    val track = playerState.currentTrack ?: return

    val onPrimaryColor = if (colors.isLight) Color.White else Color(0xFF101114)

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showLyricsTab by remember { mutableStateOf(false) }
    var showLyricsSettingsSheet by remember { mutableStateOf(false) }
    var showCandidateDialog by remember { mutableStateOf(false) }
    var showRadioDialog by remember { mutableStateOf(false) }

    val currentMs = if (isDraggingSlider) {
        sliderPosition.toLong()
    } else {
        playerState.currentPositionMs
    }
    val durationMs = playerState.durationMs.coerceAtLeast(1L)

    // Auto-fetch lyrics when Lyrics tab is open and track changes
    LaunchedEffect(track.id, showLyricsTab) {
        if (showLyricsTab) {
            playerViewModel.loadLyricsForTrack(track)
        }
    }

    val activeResult = lyricsState.result?.takeIf { lyricsState.trackId == track.id }
    val statusHeader = when {
        lyricsState.isLoading && lyricsState.trackId == track.id ->
            "${lyricsState.activeProvider.label.uppercase()}..."
        activeResult != null && activeResult.hasLyrics -> {
            val syncSuffix = if (activeResult.synced) "" else " · NO SYNC"
            "${strings.lyricsTab.uppercase()} · ${activeResult.provider.label.uppercase()}$syncSuffix"
        }
        else -> strings.nowPlaying.uppercase()
    }

    val topGradientColor = if (colors.isLight) {
        colors.surfaceHighlight.copy(alpha = 0.7f)
    } else {
        colors.primary.copy(alpha = 0.12f)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        topGradientColor,
                        colors.background,
                        colors.background
                    )
                )
            )
            .padding(horizontal = 24.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCollapse) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = strings.back,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            ) {
                Text(
                    text = statusHeader,
                    color = colors.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.album,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showRadioDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = strings.startSongRadio,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(onClick = { showSleepTimerDialog = true }) {
                    val isTimerActive = playerState.sleepTimerMinutes != null
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = strings.sleepTimer,
                        tint = if (isTimerActive) colors.primary else colors.textSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(onClick = { playerViewModel.setQueueSheetVisible(true) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = strings.queueTitle,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }

        // Cover / Lyrics Toggle Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CompactChoiceChip(
                    label = strings.coverTab,
                    selected = !showLyricsTab,
                    onClick = { showLyricsTab = false }
                )
                CompactChoiceChip(
                    label = strings.lyricsTab,
                    selected = showLyricsTab,
                    onClick = { showLyricsTab = true }
                )
            }
        }

        // --- Playback Speed Selection Dialog ---
        if (showSpeedDialog) {
            AlertDialog(
                onDismissRequest = { showSpeedDialog = false },
                title = {
                    Text(
                        text = strings.playbackSpeed,
                        color = colors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        PLAYBACK_SPEEDS.forEach { speed ->
                            val isSelected = abs(playerState.playbackSpeed - speed) < 0.01f
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        playerViewModel.setPlaybackSpeed(speed)
                                        showSpeedDialog = false
                                    }
                                    .padding(vertical = 11.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatSpeed(speed),
                                    color = if (isSelected) colors.primary else colors.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                if (abs(speed - 1.0f) < 0.01f) {
                                    Text(
                                        text = "Normal",
                                        color = colors.textTertiary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSpeedDialog = false }) {
                        Text(strings.close, color = colors.primary)
                    }
                },
                containerColor = colors.surface,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // --- Sleep Timer Selection Dialog ---
        if (showSleepTimerDialog) {
            val options = listOf(
                Pair(strings.sleepTimerOff, 0),
                Pair("15 min", 15),
                Pair("30 min", 30),
                Pair("45 min", 45),
                Pair("60 min", 60),
                Pair(strings.sleepTimerEndOfTrack, -1)
            )
            AlertDialog(
                onDismissRequest = { showSleepTimerDialog = false },
                title = {
                    Text(
                        text = strings.sleepTimer,
                        color = colors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        options.forEach { (label, minutes) ->
                            val isSelected = when (minutes) {
                                0 -> playerState.sleepTimerMinutes == null
                                else -> playerState.sleepTimerMinutes == minutes
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        playerViewModel.setSleepTimer(minutes)
                                        showSleepTimerDialog = false
                                    }
                                    .padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) colors.primary else colors.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                if (isSelected && playerState.sleepTimerMinutes != null) {
                                    val statusText = if (minutes == -1) {
                                        "Active"
                                    } else {
                                        val remSec = playerState.sleepTimerRemainingSeconds ?: 0L
                                        val m = kotlin.math.ceil(remSec / 60.0).toInt()
                                        if (m > 0) "${m}m" else "${remSec}s"
                                    }
                                    Text(
                                        text = statusText,
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSleepTimerDialog = false }) {
                        Text(strings.close, color = colors.primary)
                    }
                },
                containerColor = colors.surface,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // --- Song Radio Options Dialog ---
        if (showRadioDialog) {
            val radioMode by libraryViewModel.radioMode.collectAsState()
            val radioEraMode by libraryViewModel.radioEraMode.collectAsState()
            AlertDialog(
                onDismissRequest = { showRadioDialog = false },
                title = {
                    Text(
                        text = strings.startSongRadio,
                        color = colors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${track.title} — ${track.artist}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        RadioTuningControls(
                            radioMode = radioMode,
                            radioEraMode = radioEraMode,
                            onSelectMode = { libraryViewModel.setRadioMode(it) },
                            onSelectEra = { libraryViewModel.setRadioEraMode(it) }
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val queue = libraryViewModel.buildSongRadio(track)
                            if (queue.isNotEmpty()) {
                                playerViewModel.playQueue(queue, 0)
                            }
                            showRadioDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = onPrimaryColor
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(strings.startSongRadio, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRadioDialog = false }) {
                        Text(strings.cancel, color = colors.textSecondary)
                    }
                },
                containerColor = colors.surface,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // --- Lyrics Candidate Picker Dialog ---
        if (showCandidateDialog) {
            LyricsCandidateDialog(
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
                    showCandidateDialog = false
                },
                onDismiss = { showCandidateDialog = false }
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
                        showCandidateDialog = true
                        playerViewModel.searchLyricsCandidates(track, lyricsState.activeProvider)
                    }
                },
                onSelectFontSize = { size ->
                    appPrefs.setLyricsFontSize(size)
                },
                onNudgeOffset = { deltaMs -> playerViewModel.nudgeLyricsOffset(track, deltaMs) },
                onResetOffset = { playerViewModel.resetLyricsOffset(track) },
                onDismiss = { showLyricsSettingsSheet = false }
            )
        }

        // Main center content: Cover OR Synced Lyrics Panel
        if (showLyricsTab) {
            LyricsPanel(
                track = track,
                lyricsState = lyricsState,
                currentPositionMs = currentMs,
                lyricsFontSize = lyricsFontSize,
                onOpenSettings = { showLyricsSettingsSheet = true },
                onSeekTo = { ms -> playerViewModel.seekTo(ms) },
                onDismissError = { playerViewModel.clearLyricsError() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            )
        } else {
            Spacer(modifier = Modifier.weight(0.35f))

            // Large Album Cover Art
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border.copy(alpha = 0.4f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (track.coverUriString != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(track.coverUriString)
                            .crossfade(true)
                            .build(),
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(96.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(0.35f))
        }

        // Track Info & Like Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = colors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = track.artist,
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = { playerViewModel.toggleLike(track, !track.isLiked) },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = strings.likedSongs,
                    tint = if (track.isLiked) ColorLiked else colors.textSecondary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Balanced Centered Secondary Action Strip: Add to Playlist, Speed, Inspector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .clickable { onRequestAddToPlaylist(track) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                    contentDescription = strings.addToPlaylist,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = strings.navPlaylists,
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            val isSpeedModified = abs(playerState.playbackSpeed - 1.0f) >= 0.01f
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isSpeedModified) colors.primary.copy(alpha = 0.16f) else colors.surfaceElevated)
                    .border(
                        1.dp,
                        if (isSpeedModified) colors.primary else colors.border.copy(alpha = 0.7f),
                        RoundedCornerShape(16.dp)
                    )
                    .clickable { showSpeedDialog = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Speed,
                    contentDescription = strings.playbackSpeed,
                    tint = if (isSpeedModified) colors.primary else colors.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = formatSpeed(playerState.playbackSpeed),
                    color = if (isSpeedModified) colors.primary else colors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (isSpeedModified) FontWeight.Bold else FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .clickable { onShowTrackInfo(track) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = strings.trackInfo,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = strings.trackInfo,
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Sleek Desktop-Matched Progress Scrubber
        Slider(
            value = currentMs.toFloat().coerceIn(0f, durationMs.toFloat()),
            onValueChange = {
                isDraggingSlider = true
                sliderPosition = it
            },
            onValueChangeFinished = {
                playerViewModel.seekTo(sliderPosition.toLong())
                isDraggingSlider = false
            },
            valueRange = 0f..durationMs.toFloat(),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(colors.primary)
                )
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    colors = SliderDefaults.colors(
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.border
                    ),
                    thumbTrackGapSize = 0.dp,
                    drawStopIndicator = null,
                    modifier = Modifier.height(4.dp)
                )
            },
            modifier = Modifier.fillMaxWidth()
        )

        // Time indicators
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDuration(currentMs),
                color = colors.textTertiary,
                fontSize = 11.sp
            )
            Text(
                text = formatDuration(durationMs),
                color = colors.textTertiary,
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { playerViewModel.toggleShuffle() }) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = strings.shuffle,
                    tint = if (playerState.isShuffleEnabled) colors.primary else colors.textTertiary,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(onClick = { playerViewModel.skipToPrevious() }) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Previous",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(34.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = { playerViewModel.togglePlayPause() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = onPrimaryColor,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            IconButton(onClick = { playerViewModel.skipToNext() }) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(34.dp)
                )
            }

            IconButton(onClick = { playerViewModel.toggleRepeatMode() }) {
                val (icon, tint) = when (playerState.repeatMode) {
                    RepeatMode.ONE -> Pair(Icons.Default.RepeatOne, colors.primary)
                    RepeatMode.ALL -> Pair(Icons.Default.Repeat, colors.primary)
                    RepeatMode.OFF -> Pair(Icons.Default.Repeat, colors.textTertiary)
                }
                Icon(
                    imageVector = icon,
                    contentDescription = "Repeat",
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun LyricsPanel(
    track: TrackEntity,
    lyricsState: LyricsUiState,
    currentPositionMs: Long,
    lyricsFontSize: LyricsFontSize,
    onOpenSettings: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val activeResult = lyricsState.result?.takeIf { lyricsState.trackId == track.id }
    val displayLines = remember(activeResult, lyricsState.offsetMs) {
        if (activeResult == null) {
            emptyList()
        } else if (activeResult.synced) {
            LrcParser.applyOffset(activeResult.baseLines, lyricsState.offsetMs)
        } else {
            activeResult.baseLines
        }
    }
    val activeLineIdx = remember(displayLines, currentPositionMs, activeResult?.synced) {
        if (activeResult?.synced == true) {
            LrcParser.findActiveLineIndex(displayLines, currentPositionMs)
        } else {
            -1
        }
    }
    val listState = rememberLazyListState()

    val activeFontSp = (lyricsFontSize.sp + 2).sp
    val inactiveFontSp = (lyricsFontSize.sp - 2).sp
    val plainFontSp = lyricsFontSize.sp.sp

    LaunchedEffect(activeLineIdx) {
        if (activeLineIdx >= 0 && !listState.isScrollInProgress) {
            val target = (activeLineIdx - 2).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        // Minimal Top Bar: left = status + subtle offset badge (if non-zero), right = Tune settings icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                val syncText = when {
                    lyricsState.activeProvider == LyricsProvider.LOCAL && (activeResult == null || !activeResult.hasLyrics) ->
                        strings.localLyrics
                    activeResult == null || !activeResult.hasLyrics -> lyricsState.activeProvider.label
                    activeResult.synced -> "${activeResult.provider.label} · Synced"
                    else -> "${activeResult.provider.label} · No sync"
                }
                Text(
                    text = syncText,
                    color = if (activeResult?.synced == true) colors.primary else colors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (activeResult?.synced == true && lyricsState.offsetMs != 0) {
                    Text(
                        text = LrcParser.formatOffsetLabel(lyricsState.offsetMs),
                        color = colors.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = strings.lyricsSettingsTitle,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Error / revert notification banner
        if (!lyricsState.errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ColorDanger.copy(alpha = 0.14f))
                    .border(1.dp, ColorDanger.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = lyricsState.errorMessage,
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = onDismissError,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = strings.close,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Lyrics scrolling area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when {
                lyricsState.isLoading -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${lyricsState.activeProvider.label}...",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
                activeResult == null || !activeResult.hasLyrics || displayLines.isEmpty() -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Lyrics,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${strings.noLyricsFound} (${lyricsState.activeProvider.label})",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(displayLines) { index, line ->
                            val isActive = index == activeLineIdx
                            val isPast = activeLineIdx >= 0 && index < activeLineIdx
                            val textColor = when {
                                !activeResult.synced -> colors.textPrimary
                                isActive -> colors.primary
                                isPast -> colors.textTertiary
                                else -> colors.textSecondary
                            }
                            val lineText = line.text.ifBlank { "♪" }
                            val lineFontSize = when {
                                !activeResult.synced -> plainFontSp
                                isActive -> activeFontSp
                                else -> inactiveFontSp
                            }
                            Text(
                                text = lineText,
                                color = textColor,
                                fontSize = lineFontSize,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                lineHeight = (lineFontSize.value + 6f).sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = activeResult.synced && line.timeMs != null) {
                                        line.timeMs?.let { onSeekTo(it) }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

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
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.border)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = strings.lyricsSettingsTitle,
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            // 1. Source Provider chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.lyricsSourceLabel,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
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

            // 2. Search Lyrics button (when provider != LOCAL)
            if (lyricsState.activeProvider != LyricsProvider.LOCAL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenCandidates)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = strings.searchLyrics,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "${strings.searchLyrics} (${lyricsState.activeProvider.label})",
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 3. Font Size selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.lyricsFontSizeLabel,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sizes = listOf(
                        LyricsFontSize.SMALL to strings.fontSmall,
                        LyricsFontSize.MEDIUM to strings.fontMedium,
                        LyricsFontSize.LARGE to strings.fontLarge
                    )
                    sizes.forEach { (size, label) ->
                        CompactChoiceChip(
                            label = label,
                            selected = lyricsFontSize == size,
                            onClick = { onSelectFontSize(size) }
                        )
                    }
                }
            }

            // 4. Sync Offset controls (when synced lyrics are active)
            if (isSyncedActive) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = strings.syncOffset,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceElevated)
                            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OffsetButton(label = "-0.5s") { onNudgeOffset(-500) }
                        OffsetButton(label = "-0.1s") { onNudgeOffset(-100) }
                        Text(
                            text = LrcParser.formatOffsetLabel(lyricsState.offsetMs),
                            color = if (lyricsState.offsetMs != 0) colors.primary else colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onResetOffset)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        OffsetButton(label = "+0.1s") { onNudgeOffset(100) }
                        OffsetButton(label = "+0.5s") { onNudgeOffset(500) }
                    }
                }
            }
        }
    }
}

@Composable
private fun OffsetButton(label: String, onClick: () -> Unit) {
    val colors = soundScopeColors()
    Text(
        text = label,
        color = colors.textPrimary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun LyricsCandidateDialog(
    track: TrackEntity,
    lyricsState: LyricsUiState,
    onSearch: (String) -> Unit,
    onPickCandidate: (LyricsCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val onPrimaryColor = if (colors.isLight) Color.White else Color(0xFF101114)

    val defaultQuery = remember(track.id) {
        val (a, t) = OnlineLyricsClient.normalizeSearchQuery(track.artist, track.title)
        listOf(a, t).filter { it.isNotBlank() }.joinToString(" ")
    }
    var queryText by remember(track.id) { mutableStateOf(defaultQuery) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${lyricsState.activeProvider.label} · ${strings.searchLyrics}",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = queryText,
                        onValueChange = { queryText = it },
                        singleLine = true,
                        placeholder = { Text("Artist Title", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch(queryText) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.primary,
                            unfocusedBorderColor = colors.border,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onSearch(queryText) },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.primary)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = strings.searchLyrics,
                            tint = onPrimaryColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                when {
                    lyricsState.isSearching -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = colors.primary,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                    lyricsState.candidates.isEmpty() -> {
                        Text(
                            text = lyricsState.errorMessage ?: strings.noLyricsFound,
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 72.dp, max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(lyricsState.candidates, key = { "${it.provider.id}:${it.candidateId}" }) { cand ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.surfaceElevated)
                                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                        .clickable { onPickCandidate(cand) }
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = cand.title.ifBlank { track.title },
                                            color = colors.textPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = LrcParser.formatDeltaSec(cand.durationDeltaSec),
                                            color = colors.primary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = buildString {
                                            append(cand.artist)
                                            if (!cand.album.isNullOrBlank()) append(" · ").append(cand.album)
                                            append(if (cand.synced) " · Synced" else " · No sync")
                                        },
                                        color = colors.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (cand.preview.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = cand.preview,
                                            color = colors.textTertiary,
                                            fontSize = 10.sp,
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close, color = colors.primary)
            }
        },
        containerColor = colors.surface,
        shape = RoundedCornerShape(16.dp)
    )
}

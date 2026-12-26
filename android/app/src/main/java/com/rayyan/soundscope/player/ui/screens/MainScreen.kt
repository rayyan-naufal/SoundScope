package com.rayyan.soundscope.player.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.components.AddToPlaylistDialog
import com.rayyan.soundscope.player.ui.components.MiniPlayer
import com.rayyan.soundscope.player.ui.components.TrackInspectorDialog
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.navigation.NavDestination
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlaylistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel,
    hasStoragePermission: Boolean = true,
    onRequestPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val context = LocalContext.current

    var currentTab by remember { mutableStateOf<NavDestination>(NavDestination.Home) }
    var lastBackPressedAt by remember { mutableLongStateOf(0L) }
    val playerState by playerViewModel.playerState.collectAsState()
    val isNowPlayingExpanded by playerViewModel.isNowPlayingExpanded.collectAsState()
    val isQueueSheetVisible by playerViewModel.isQueueSheetVisible.collectAsState()
    val playlists by playlistViewModel.playlists.collectAsState()

    // Central UI overlay states
    var isSettingsOpen by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<TrackEntity?>(null) }
    var trackForInspector by remember { mutableStateOf<TrackEntity?>(null) }

    // Wire Autoplay Radio provider
    LaunchedEffect(Unit) {
        playerViewModel.setAutoplayRadioProvider { seed ->
            libraryViewModel.buildSongRadio(seed, limit = 20)
        }
    }

    // Root back navigation (declared before Scaffold so tab detail BackHandlers inside Scaffold
    // take precedence over returning to Home / double-back to exit)
    BackHandler(enabled = !isNowPlayingExpanded && !isSettingsOpen && !isQueueSheetVisible) {
        if (currentTab != NavDestination.Home) {
            currentTab = NavDestination.Home
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackPressedAt <= 2000L) {
                (context as? Activity)?.finish()
            } else {
                lastBackPressedAt = now
                Toast.makeText(context, strings.pressBackAgainToExit, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Dismissible playback error banner when Now Playing is collapsed
                    val playbackError = playerState.playbackError
                    var displayedPlaybackError by remember { mutableStateOf("") }
                    if (!playbackError.isNullOrBlank()) {
                        displayedPlaybackError = playbackError
                    }
                    AnimatedVisibility(
                        visible = !isNowPlayingExpanded && !playbackError.isNullOrBlank(),
                        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
                        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(150))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceElevated)
                                .background(colors.danger.copy(alpha = 0.16f))
                                .border(
                                    1.dp,
                                    colors.danger.copy(alpha = 0.32f),
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = colors.danger,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = displayedPlaybackError,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { playerViewModel.clearPlaybackError() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = strings.dismiss,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Floating Glass MiniPlayer positioned cleanly above the bottom nav bar
                    AnimatedVisibility(
                        visible = playerState.currentTrack != null,
                        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(200)),
                        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(180))
                    ) {
                        playerState.currentTrack?.let { track ->
                            MiniPlayer(
                                track = track,
                                isPlaying = playerState.isPlaying,
                                progressMs = playerState.currentPositionMs,
                                durationMs = playerState.durationMs,
                                onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                onSkipNext = { playerViewModel.skipToNext() },
                                onPrevious = { playerViewModel.skipToPrevious() },
                                onLikeToggle = { isLiked -> playerViewModel.toggleLike(track, isLiked) },
                                onExpand = { playerViewModel.setNowPlayingExpanded(true) }
                            )
                        }
                    }

                    // Sleek Obsidian Bottom Navigation Bar
                    ObsidianBottomNavBar(
                        currentTab = currentTab,
                        onSelectTab = { currentTab = it }
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(bottom = innerPadding.calculateBottomPadding())
            ) {
                if (!hasStoragePermission) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceElevated)
                            .border(1.dp, colors.primary.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.permissionRequiredTitle,
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = strings.permissionRequiredDesc,
                                color = colors.textSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Button(
                            onClick = onRequestPermission,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            )
                        ) {
                            Text(
                                text = strings.grantPermission,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (currentTab) {
                        NavDestination.Home -> {
                            HomeScreen(
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                onNavigateToLibraryWithGenre = { genre ->
                                    libraryViewModel.setParentGenreFilter(genre)
                                    currentTab = NavDestination.Search
                                },
                                onNavigateToLibraryWithDecade = { decade ->
                                    libraryViewModel.setDecadeFilter(decade)
                                    currentTab = NavDestination.Search
                                },
                                onNavigateToLiked = {
                                    libraryViewModel.setLikedOnlyFilter(true)
                                    currentTab = NavDestination.Search
                                },
                                onOpenSettings = { isSettingsOpen = true },
                                onRequestAddToPlaylist = { trackForPlaylistDialog = it },
                                onShowTrackInfo = { trackForInspector = it }
                            )
                        }

                        NavDestination.Library -> {
                            LibraryScreen(
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                playlistViewModel = playlistViewModel,
                                onOpenSettings = { isSettingsOpen = true },
                                onRequestAddToPlaylist = { trackForPlaylistDialog = it },
                                onShowTrackInfo = { trackForInspector = it }
                            )
                        }

                        NavDestination.Playlists -> {
                            PlaylistsScreen(
                                playlistViewModel = playlistViewModel,
                                playerViewModel = playerViewModel,
                                libraryViewModel = libraryViewModel,
                                onOpenSettings = { isSettingsOpen = true },
                                onRequestAddToPlaylist = { trackForPlaylistDialog = it },
                                onShowTrackInfo = { trackForInspector = it }
                            )
                        }

                        NavDestination.Search -> {
                            SearchScreen(
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                onOpenSettings = { isSettingsOpen = true },
                                onRequestAddToPlaylist = { trackForPlaylistDialog = it },
                                onShowTrackInfo = { trackForInspector = it }
                            )
                        }
                    }
                }
            }
        }

        // Settings overlay (edge-to-edge above Scaffold, below NowPlayingScreen)
        // Overlay BackHandlers live after Scaffold in z-order so they beat tab detail BackHandlers.
        BackHandler(enabled = isSettingsOpen && !isNowPlayingExpanded && !isQueueSheetVisible) {
            isSettingsOpen = false
        }
        AnimatedVisibility(
            visible = isSettingsOpen,
            enter = slideInVertically(initialOffsetY = { it / 10 }) + fadeIn(tween(180)),
            exit = slideOutVertically(targetOffsetY = { it / 10 }) + fadeOut(tween(160))
        ) {
            SettingsScreen(
                libraryViewModel = libraryViewModel,
                playerViewModel = playerViewModel,
                onBack = { isSettingsOpen = false }
            )
        }

        // Full-screen Now Playing overlay (bleeds edge-to-edge behind status & gesture bars).
        // Placed right before NowPlayingScreen so its internal showLyricsTab BackHandler still wins on top.
        BackHandler(enabled = isNowPlayingExpanded && !isQueueSheetVisible) {
            playerViewModel.setNowPlayingExpanded(false)
        }
        AnimatedVisibility(
            visible = isNowPlayingExpanded,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(220)),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(200))
        ) {
            NowPlayingScreen(
                playerViewModel = playerViewModel,
                libraryViewModel = libraryViewModel,
                onCollapse = { playerViewModel.setNowPlayingExpanded(false) },
                onRequestAddToPlaylist = { trackForPlaylistDialog = it },
                onShowTrackInfo = { trackForInspector = it }
            )
        }

        // Slide-up Queue Bottom Sheet
        BackHandler(enabled = isQueueSheetVisible) {
            playerViewModel.setQueueSheetVisible(false)
        }
        if (isQueueSheetVisible) {
            QueueBottomSheet(
                playerViewModel = playerViewModel,
                onDismiss = { playerViewModel.setQueueSheetVisible(false) }
            )
        }

        // Central Add To Playlist Dialog / Sheet
        trackForPlaylistDialog?.let { track ->
            AddToPlaylistDialog(
                track = track,
                playlists = playlists,
                onSelectPlaylist = { playlist ->
                    playlistViewModel.addTrackToPlaylist(playlist.id, track.id)
                    trackForPlaylistDialog = null
                },
                onCreatePlaylistAndAdd = { name, desc ->
                    playlistViewModel.createPlaylistAndAddTrack(name, desc, track.id)
                    trackForPlaylistDialog = null
                },
                onDismiss = { trackForPlaylistDialog = null }
            )
        }

        // Central Track Inspector Bottom Sheet
        trackForInspector?.let { track ->
            TrackInspectorDialog(
                track = track,
                onDismiss = { trackForInspector = null },
                onPlay = {
                    playerViewModel.playTrack(track)
                    trackForInspector = null
                },
                onStartRadio = {
                    val radio = libraryViewModel.buildSongRadio(track)
                    if (radio.isNotEmpty()) {
                        playerViewModel.playQueue(radio, 0)
                    } else {
                        playerViewModel.playTrack(track)
                    }
                    trackForInspector = null
                },
                onAddToPlaylist = {
                    trackForInspector = null
                    trackForPlaylistDialog = track
                }
            )
        }
    }
}

@Composable
private fun ObsidianBottomNavBar(
    currentTab: NavDestination,
    onSelectTab: (NavDestination) -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val navBgColor = colors.bgApp.copy(alpha = if (colors.isLight) 0.96f else 0.94f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(navBgColor)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = colors.borderSubtle
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavDestination.bottomNavItems.forEach { destination ->
                val isSelected = currentTab == destination
                val labelText = when (destination) {
                    NavDestination.Home -> strings.navHome
                    NavDestination.Library -> strings.navLibrary
                    NavDestination.Playlists -> strings.navPlaylists
                    NavDestination.Search -> strings.navSearch
                }
                val iconTint by animateColorAsState(
                    targetValue = if (isSelected) colors.primary else colors.textTertiary,
                    animationSpec = tween(180),
                    label = "navIconTint"
                )
                val labelTint by animateColorAsState(
                    targetValue = if (isSelected) colors.primary else colors.textSecondary,
                    animationSpec = tween(180),
                    label = "navLabelTint"
                )
                val dotAlpha by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0f,
                    animationSpec = tween(180),
                    label = "navDotAlpha"
                )
                val interactionSource = remember { MutableInteractionSource() }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .semantics {
                            selected = isSelected
                            role = Role.Tab
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onSelectTab(destination) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                        contentDescription = labelText,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = labelText,
                        color = labelTint,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .alpha(dotAlpha)
                            .clip(CircleShape)
                            .background(colors.primary)
                    )
                }
            }
        }
    }
}

package com.rayyan.soundscope.player.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

    // Handle back button when Settings overlay is open
    BackHandler(enabled = isSettingsOpen && !isNowPlayingExpanded) {
        isSettingsOpen = false
    }

    // Handle back button when full-screen player is open
    BackHandler(enabled = isNowPlayingExpanded) {
        playerViewModel.setNowPlayingExpanded(false)
    }

    // Handle root back navigation: return to Home tab first, then double-back to exit
    BackHandler(enabled = !isNowPlayingExpanded && !isSettingsOpen) {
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

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.background,
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.background)
                ) {
                    // Persistent MiniPlayer bar
                    AnimatedVisibility(
                        visible = playerState.currentTrack != null,
                        enter = slideInVertically(initialOffsetY = { it }),
                        exit = slideOutVertically(targetOffsetY = { it })
                    ) {
                        playerState.currentTrack?.let { track ->
                            MiniPlayer(
                                track = track,
                                isPlaying = playerState.isPlaying,
                                progressMs = playerState.currentPositionMs,
                                durationMs = playerState.durationMs,
                                onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                onSkipNext = { playerViewModel.skipToNext() },
                                onLikeToggle = { isLiked -> playerViewModel.toggleLike(track, isLiked) },
                                onExpand = { playerViewModel.setNowPlayingExpanded(true) }
                            )
                        }
                    }

                    // Bottom Navigation Bar
                    NavigationBar(
                        containerColor = colors.background,
                        tonalElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NavDestination.bottomNavItems.forEach { destination ->
                            val isSelected = currentTab == destination
                            val labelText = when (destination) {
                                NavDestination.Home -> strings.navHome
                                NavDestination.Library -> strings.navLibrary
                                NavDestination.Playlists -> strings.navPlaylists
                                NavDestination.Search -> strings.navSearch
                            }
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { currentTab = destination },
                                icon = {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = labelText
                                    )
                                },
                                label = {
                                    Text(
                                        text = labelText,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = colors.primary,
                                    selectedTextColor = colors.primary,
                                    unselectedIconColor = colors.textTertiary,
                                    unselectedTextColor = colors.textSecondary,
                                    indicatorColor = colors.primary.copy(alpha = 0.12f)
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!hasStoragePermission) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceElevated)
                            .border(1.dp, colors.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.permissionRequiredTitle,
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = strings.permissionRequiredDesc,
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                lineHeight = 14.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Button(
                            onClick = onRequestPermission,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = if (colors.isLight) Color.White else Color(0xFF101114)
                            )
                        ) {
                            Text(
                                text = strings.grantPermission,
                                fontSize = 11.sp,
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

        // Settings overlay (above Scaffold, below NowPlayingScreen)
        AnimatedVisibility(
            visible = isSettingsOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            SettingsScreen(
                libraryViewModel = libraryViewModel,
                playerViewModel = playerViewModel,
                onBack = { isSettingsOpen = false }
            )
        }

        // Full-screen Now Playing overlay
        AnimatedVisibility(
            visible = isNowPlayingExpanded,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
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
        if (isQueueSheetVisible) {
            QueueBottomSheet(
                playerViewModel = playerViewModel,
                onDismiss = { playerViewModel.setQueueSheetVisible(false) }
            )
        }

        // Central Add To Playlist Dialog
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

        // Central Track Inspector Dialog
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

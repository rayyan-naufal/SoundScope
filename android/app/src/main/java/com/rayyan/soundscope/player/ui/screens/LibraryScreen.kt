package com.rayyan.soundscope.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.player.PlayerState
import com.rayyan.soundscope.player.ui.components.SoundScopeArtwork
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.i18n.AppStrings
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.AlbumGroup
import com.rayyan.soundscope.player.ui.viewmodel.ArtistGroup
import com.rayyan.soundscope.player.ui.viewmodel.FolderGroup
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlaylistViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SortOrder
import com.rayyan.soundscope.player.ui.viewmodel.TrackSortBy
import java.text.NumberFormat
import java.util.Locale

private enum class LibraryTab {
    TRACKS,
    ALBUMS,
    ARTISTS,
    FOLDERS
}

@Composable
fun LibraryScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel,
    onOpenSettings: () -> Unit = {},
    onRequestAddToPlaylist: (TrackEntity) -> Unit = {},
    onShowTrackInfo: (TrackEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val allTracksSorted by libraryViewModel.allTracksSorted.collectAsState()
    val albums by libraryViewModel.albums.collectAsState()
    val artists by libraryViewModel.artists.collectAsState()
    val folders by libraryViewModel.folders.collectAsState()
    val sortBy by libraryViewModel.sortBy.collectAsState()
    val sortOrder by libraryViewModel.sortOrder.collectAsState()
    val totalDurationMs by libraryViewModel.totalDurationMs.collectAsState()
    val playerState by playerViewModel.playerState.collectAsState()
    val syncResult by libraryViewModel.syncResult.collectAsState()
    val isSyncing by libraryViewModel.isSyncing.collectAsState()

    var selectedTab by remember { mutableStateOf(LibraryTab.TRACKS) }
    var selectedAlbumKey by remember { mutableStateOf<String?>(null) }
    var selectedArtistKey by remember { mutableStateOf<String?>(null) }
    var selectedFolderPath by remember { mutableStateOf<String?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    val selectedAlbum: AlbumGroup? = remember(albums, selectedAlbumKey) {
        selectedAlbumKey?.let { key -> albums.find { albumGroupKey(it) == key } }
    }
    val selectedArtist: ArtistGroup? = remember(artists, selectedArtistKey) {
        selectedArtistKey?.let { key -> artists.find { it.artist.lowercase() == key } }
    }
    val selectedFolder: FolderGroup? = remember(folders, selectedFolderPath) {
        selectedFolderPath?.let { path -> folders.find { it.folderPath == path } }
    }

    val isInDetailView = (selectedTab == LibraryTab.ALBUMS && selectedAlbum != null) ||
        (selectedTab == LibraryTab.ARTISTS && selectedArtist != null) ||
        (selectedTab == LibraryTab.FOLDERS && selectedFolder != null)

    // Back handler for detail views
    BackHandler(enabled = selectedTab == LibraryTab.ALBUMS && selectedAlbum != null) {
        selectedAlbumKey = null
    }
    BackHandler(enabled = selectedTab == LibraryTab.ARTISTS && selectedArtist != null) {
        selectedArtistKey = null
    }
    BackHandler(enabled = selectedTab == LibraryTab.FOLDERS && selectedFolder != null) {
        selectedFolderPath = null
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Hide top Library header & tabs when inside a full-bleed detail view for cleaner hierarchy
        if (!isInDetailView) {
            // Clean Editorial Header: bold title + mono summary + single borderless Settings icon
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.libraryTitle,
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatTrackStats(allTracksSorted.size, totalDurationMs, strings),
                        style = TabularMonoStyle.copy(fontSize = 12.sp),
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = strings.navSettings,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Sync In-Progress Banner (if metadata sync was triggered in Settings)
            if (isSyncing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary
                    )
                    Text(
                        text = strings.syncing,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Sync Result Banner
            if (syncResult != null) {
                val res = syncResult!!
                val accent = if (res.isSuccess) colors.primary else colors.danger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (res.isSuccess) {
                            "Imported ${res.matchedCount}/${res.totalImported} (${res.likedUpdatedCount} likes)"
                        } else {
                            "${strings.syncFailed}: ${res.errorMessage ?: "Unknown error"}"
                        },
                        style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                        color = accent,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { libraryViewModel.clearSyncResult() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = strings.dismiss,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Refined Underline Tabs (no outer box borders)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf(
                        LibraryTab.TRACKS to strings.tabTracks,
                        LibraryTab.ALBUMS to strings.tabAlbums,
                        LibraryTab.ARTISTS to strings.tabArtists,
                        LibraryTab.FOLDERS to strings.tabFolders
                    )
                    tabs.forEach { (tab, label) ->
                        val isSelected = selectedTab == tab
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .clickable {
                                    selectedTab = tab
                                    selectedAlbumKey = null
                                    selectedArtistKey = null
                                    selectedFolderPath = null
                                }
                                .padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isSelected) colors.textPrimary else colors.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.68f)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                    .background(if (isSelected) colors.primary else Color.Transparent)
                            )
                        }
                    }
                }
                HorizontalDivider(color = colors.borderSubtle, thickness = 0.75.dp)
            }
        }

        // Tab Content
        if (allTracksSorted.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = strings.emptyLibraryTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = strings.emptyLibraryHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textTertiary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = { libraryViewModel.startAudioScan() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        shape = RoundedCornerShape(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.rescanMusic,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        } else {
            when (selectedTab) {
                LibraryTab.TRACKS -> {
                    // Minimal Sort & Shuffle Strip (borderless sort trigger + primary-tinted Shuffle pill)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showSortMenu = true }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = sortLabel(sortBy, strings),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.textPrimary
                                    )
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = strings.sortBy,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    modifier = Modifier.background(colors.surfaceElevated)
                                ) {
                                    TrackSortBy.entries.forEach { option ->
                                        val isCurrentSort = sortBy == option
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = sortLabel(option, strings),
                                                    color = if (isCurrentSort) colors.primary else colors.textPrimary,
                                                    fontWeight = if (isCurrentSort) FontWeight.SemiBold else FontWeight.Normal,
                                                    fontSize = 13.5.sp
                                                )
                                            },
                                            trailingIcon = if (isCurrentSort) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = colors.primary,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            } else null,
                                            onClick = {
                                                libraryViewModel.setSortBy(option)
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = { libraryViewModel.toggleSortOrder() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (sortOrder == SortOrder.ASC) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                    contentDescription = if (sortOrder == SortOrder.ASC) strings.sortAsc else strings.sortDesc,
                                    tint = colors.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Compact primary-tinted Shuffle pill (borderless)
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(colors.primaryDim)
                                .clickable {
                                    if (allTracksSorted.isNotEmpty()) {
                                        playerViewModel.playQueue(allTracksSorted.shuffled(), 0)
                                    }
                                }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shuffle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = strings.shuffle,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 32.dp)
                    ) {
                        itemsIndexed(allTracksSorted, key = { _, t -> t.id }) { index, track ->
                            val isCurrent = playerState.currentTrack?.id == track.id
                            TrackRowItem(
                                track = track,
                                isCurrentTrack = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                onClick = { playerViewModel.playQueue(allTracksSorted, index) },
                                onLikeToggle = { isLiked -> libraryViewModel.toggleLike(track, isLiked) },
                                onPlayNext = { playerViewModel.playNext(track) },
                                onAddToQueue = { playerViewModel.addToQueue(track) },
                                onAddToPlaylist = { onRequestAddToPlaylist(track) },
                                onTrackInfo = { onShowTrackInfo(track) },
                                onStartRadio = {
                                    val radioQueue = libraryViewModel.buildSongRadio(track)
                                    if (radioQueue.isNotEmpty()) {
                                        playerViewModel.playQueue(radioQueue, 0)
                                    }
                                }
                            )
                        }
                    }
                }

                LibraryTab.ALBUMS -> {
                    if (selectedAlbum != null) {
                        val albumDurationMs = remember(selectedAlbum.tracks) {
                            selectedAlbum.tracks.sumOf { it.durationMs }
                        }
                        GroupDetailView(
                            title = selectedAlbum.album,
                            subtitle = listOfNotNull(
                                selectedAlbum.artist,
                                selectedAlbum.year?.toString()
                            ).joinToString(" · "),
                            statsLabel = formatTrackStats(selectedAlbum.tracks.size, albumDurationMs, strings),
                            coverUri = selectedAlbum.coverUri,
                            isCircularCover = false,
                            isFolder = false,
                            tracks = selectedAlbum.tracks,
                            playerState = playerState,
                            libraryViewModel = libraryViewModel,
                            playerViewModel = playerViewModel,
                            onBack = { selectedAlbumKey = null },
                            onRequestAddToPlaylist = onRequestAddToPlaylist,
                            onShowTrackInfo = onShowTrackInfo
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 32.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            items(albums, key = { albumGroupKey(it) }) { album ->
                                AlbumGridCard(
                                    album = album,
                                    onClick = { selectedAlbumKey = albumGroupKey(album) }
                                )
                            }
                        }
                    }
                }

                LibraryTab.ARTISTS -> {
                    if (selectedArtist != null) {
                        val artistDurationMs = remember(selectedArtist.tracks) {
                            selectedArtist.tracks.sumOf { it.durationMs }
                        }
                        val playsPart = if (selectedArtist.totalPlays > 0) {
                            " · ${selectedArtist.totalPlays} ${strings.playsLabel}"
                        } else ""
                        GroupDetailView(
                            title = selectedArtist.artist,
                            subtitle = "${selectedArtist.albumCount} ${strings.albums.lowercase()}$playsPart",
                            statsLabel = formatTrackStats(selectedArtist.tracks.size, artistDurationMs, strings),
                            coverUri = selectedArtist.coverUri,
                            isCircularCover = true,
                            isFolder = false,
                            tracks = selectedArtist.tracks,
                            playerState = playerState,
                            libraryViewModel = libraryViewModel,
                            playerViewModel = playerViewModel,
                            onBack = { selectedArtistKey = null },
                            onRequestAddToPlaylist = onRequestAddToPlaylist,
                            onShowTrackInfo = onShowTrackInfo
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)
                        ) {
                            items(artists, key = { it.artist.lowercase() }) { artist ->
                                ArtistListRow(
                                    artist = artist,
                                    strings = strings,
                                    onClick = { selectedArtistKey = artist.artist.lowercase() }
                                )
                                HorizontalDivider(
                                    color = colors.borderSubtle,
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(start = 80.dp, end = 20.dp)
                                )
                            }
                        }
                    }
                }

                LibraryTab.FOLDERS -> {
                    if (selectedFolder != null) {
                        val folderDurationMs = remember(selectedFolder.tracks) {
                            selectedFolder.tracks.sumOf { it.durationMs }
                        }
                        GroupDetailView(
                            title = selectedFolder.folderName,
                            subtitle = selectedFolder.folderPath,
                            statsLabel = formatTrackStats(selectedFolder.tracks.size, folderDurationMs, strings),
                            coverUri = null,
                            isCircularCover = false,
                            isFolder = true,
                            tracks = selectedFolder.tracks,
                            playerState = playerState,
                            libraryViewModel = libraryViewModel,
                            playerViewModel = playerViewModel,
                            onBack = { selectedFolderPath = null },
                            onRequestAddToPlaylist = onRequestAddToPlaylist,
                            onShowTrackInfo = onShowTrackInfo
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)
                        ) {
                            items(folders, key = { it.folderPath }) { folder ->
                                FolderListRow(
                                    folder = folder,
                                    strings = strings,
                                    onClick = { selectedFolderPath = folder.folderPath }
                                )
                                HorizontalDivider(
                                    color = colors.borderSubtle,
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(start = 78.dp, end = 20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumGridCard(
    album: AlbumGroup,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        SoundScopeArtwork(
            coverUri = album.coverUri,
            contentDescription = album.album,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            cornerRadius = 12.dp,
            showBorder = false,
            fallbackIcon = Icons.Rounded.Album
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = album.album,
            style = MaterialTheme.typography.titleSmall,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        val artistMeta = remember(album.artist, album.year) {
            if (album.year != null) "${album.artist} · ${album.year}" else album.artist
        }
        Text(
            text = artistMeta,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistListRow(
    artist: ArtistGroup,
    strings: AppStrings,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SoundScopeArtwork(
            coverUri = artist.coverUri,
            contentDescription = artist.artist,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .border(1.dp, colors.borderSubtle, CircleShape),
            cornerRadius = 24.dp,
            showBorder = false,
            fallbackIcon = Icons.Rounded.Person
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.artist,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val playsText = if (artist.totalPlays > 0) " · ${artist.totalPlays} ${strings.playsLabel}" else ""
            Text(
                text = "${artist.albumCount} ${strings.albums.lowercase()} · ${artist.tracks.size} ${strings.tracks.lowercase()}$playsText",
                style = TabularMonoStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun FolderListRow(
    folder: FolderGroup,
    strings: AppStrings,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.folderName,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = folder.folderPath,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        val unit = if (folder.tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()
        Text(
            text = "${folder.tracks.size} $unit",
            style = TabularMonoStyle.copy(fontSize = 11.sp),
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun GroupDetailView(
    title: String,
    subtitle: String,
    statsLabel: String,
    coverUri: String?,
    isCircularCover: Boolean,
    isFolder: Boolean,
    tracks: List<TrackEntity>,
    playerState: PlayerState,
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    onRequestAddToPlaylist: (TrackEntity) -> Unit,
    onShowTrackInfo: (TrackEntity) -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // Minimal Top Back Bar
        item(key = "detail_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.back,
                        tint = colors.textPrimary
                    )
                }
            }
        }

        // Editorial Hero Header
        item(key = "detail_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isFolder) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(colors.surfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                } else if (isCircularCover) {
                    SoundScopeArtwork(
                        coverUri = coverUri,
                        contentDescription = title,
                        modifier = Modifier
                            .size(144.dp)
                            .clip(CircleShape)
                            .border(1.dp, colors.borderSubtle, CircleShape),
                        cornerRadius = 72.dp,
                        showBorder = false,
                        fallbackIcon = Icons.Rounded.Person
                    )
                } else {
                    SoundScopeArtwork(
                        coverUri = coverUri,
                        contentDescription = title,
                        modifier = Modifier.size(168.dp),
                        cornerRadius = 16.dp,
                        showBorder = false,
                        fallbackIcon = Icons.Rounded.Album
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (subtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = statsLabel,
                    style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                    color = colors.textTertiary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Play & Shuffle Action Pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(colors.primary)
                            .clickable(enabled = tracks.isNotEmpty()) {
                                playerViewModel.playQueue(tracks, 0)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.playAll,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(colors.surfaceElevated)
                            .clickable(enabled = tracks.isNotEmpty()) {
                                playerViewModel.playQueue(tracks.shuffled(), 0)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.shuffle,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        // Track list
        itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
            val isCurrent = playerState.currentTrack?.id == track.id
            TrackRowItem(
                track = track,
                isCurrentTrack = isCurrent,
                isPlaying = isCurrent && playerState.isPlaying,
                onClick = { playerViewModel.playQueue(tracks, index) },
                onLikeToggle = { isLiked -> libraryViewModel.toggleLike(track, isLiked) },
                onPlayNext = { playerViewModel.playNext(track) },
                onAddToQueue = { playerViewModel.addToQueue(track) },
                onAddToPlaylist = { onRequestAddToPlaylist(track) },
                onTrackInfo = { onShowTrackInfo(track) },
                onStartRadio = {
                    val radioQueue = libraryViewModel.buildSongRadio(track)
                    if (radioQueue.isNotEmpty()) {
                        playerViewModel.playQueue(radioQueue, 0)
                    }
                }
            )
        }
    }
}

private fun albumGroupKey(album: AlbumGroup): String =
    if (album.albumId > 0L) "id:${album.albumId}" else "name:${album.album.lowercase()}"

private fun sortLabel(sortBy: TrackSortBy, strings: AppStrings): String = when (sortBy) {
    TrackSortBy.TITLE -> strings.sortTitle
    TrackSortBy.ARTIST -> strings.sortArtist
    TrackSortBy.ALBUM -> strings.sortAlbum
    TrackSortBy.DATE_ADDED -> strings.sortDateAdded
    TrackSortBy.DURATION -> strings.sortDuration
    TrackSortBy.YEAR -> strings.sortYear
    TrackSortBy.PLAY_COUNT -> strings.sortPlayCount
}

private fun formatTrackStats(count: Int, durationMs: Long, strings: AppStrings): String {
    val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val formattedCount = NumberFormat.getIntegerInstance(Locale.getDefault()).format(count)
    val unit = if (count == 1) strings.trackSingular else strings.tracks.lowercase()
    return if (hours > 0) {
        "$formattedCount $unit · ${hours}h ${minutes}m"
    } else {
        "$formattedCount $unit · ${minutes}m"
    }
}

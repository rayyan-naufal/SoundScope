package com.rayyan.soundscope.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.i18n.AppStrings
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.ColorDanger
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.AlbumGroup
import com.rayyan.soundscope.player.ui.viewmodel.ArtistGroup
import com.rayyan.soundscope.player.ui.viewmodel.FolderGroup
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlaylistViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SortOrder
import com.rayyan.soundscope.player.ui.viewmodel.TrackSortBy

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
        selectedAlbumKey?.let { key -> albums.find { it.album.lowercase() == key } }
    }
    val selectedArtist: ArtistGroup? = remember(artists, selectedArtistKey) {
        selectedArtistKey?.let { key -> artists.find { it.artist.lowercase() == key } }
    }
    val selectedFolder: FolderGroup? = remember(folders, selectedFolderPath) {
        selectedFolderPath?.let { path -> folders.find { it.folderPath == path } }
    }

    val importMetadataLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { libraryViewModel.importMetadata(it) }
    }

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
        // --- Top Header ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.libraryTitle,
                    color = colors.textPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = formatTrackStats(allTracksSorted.size, totalDurationMs, strings),
                    color = colors.textTertiary,
                    fontSize = 12.sp
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { importMetadataLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                    modifier = Modifier.size(38.dp),
                    enabled = !isSyncing
                ) {
                    Icon(
                        imageVector = Icons.Default.FileUpload,
                        contentDescription = strings.importMetadata,
                        tint = if (isSyncing) colors.primary else colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = { libraryViewModel.startAudioScan() },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = strings.rescanMusic,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = strings.navSettings,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // --- Sync In-Progress Banner ---
        if (isSyncing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.primary
                )
                Text(
                    text = "${strings.importMetadata}...",
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // --- Sync Result Banner ---
        if (syncResult != null) {
            val res = syncResult!!
            val accent = if (res.isSuccess) colors.primary else ColorDanger
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (res.isSuccess) {
                        "Imported: ${res.matchedCount}/${res.totalImported} matched (${res.likedUpdatedCount} likes)"
                    } else {
                        "Import error: ${res.errorMessage ?: "Unknown error"}"
                    },
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { libraryViewModel.clearSyncResult() },
                    modifier = Modifier.size(24.dp)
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

        // --- 4 Segmented Sub-Tabs ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceElevated)
                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val tabs = listOf(
                LibraryTab.TRACKS to strings.tabTracks,
                LibraryTab.ALBUMS to strings.tabAlbums,
                LibraryTab.ARTISTS to strings.tabArtists,
                LibraryTab.FOLDERS to strings.tabFolders
            )
            tabs.forEach { (tab, label) ->
                val isSelected = selectedTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) colors.primary else colors.surfaceElevated)
                        .clickable {
                            selectedTab = tab
                            selectedAlbumKey = null
                            selectedArtistKey = null
                            selectedFolderPath = null
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // --- Tab Content ---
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
                        color = colors.textSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = strings.emptyLibraryHint,
                        color = colors.textTertiary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { libraryViewModel.startAudioScan() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.rescanMusic, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            when (selectedTab) {
                LibraryTab.TRACKS -> {
                    // Compact Sort Bar Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Sort By Dropdown Button
                            Box {
                                Row(
                                    modifier = Modifier
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.surfaceElevated)
                                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                                        .clickable { showSortMenu = true }
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = sortLabel(sortBy, strings),
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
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
                                                    fontWeight = if (isCurrentSort) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 13.sp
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

                            // Asc / Desc Toggle
                            IconButton(
                                onClick = { libraryViewModel.toggleSortOrder() },
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.surfaceElevated)
                                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            ) {
                                Icon(
                                    imageVector = if (sortOrder == SortOrder.ASC) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                    contentDescription = if (sortOrder == SortOrder.ASC) strings.sortAsc else strings.sortDesc,
                                    tint = colors.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Shuffle All Button
                        OutlinedButton(
                            onClick = {
                                if (allTracksSorted.isNotEmpty()) {
                                    playerViewModel.playQueue(allTracksSorted.shuffled(), 0)
                                }
                            },
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, colors.border),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shuffle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = strings.shuffleAll,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp)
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
                        GroupDetailView(
                            title = selectedAlbum.album,
                            subtitle = listOfNotNull(
                                selectedAlbum.artist,
                                selectedAlbum.year?.toString(),
                                "${selectedAlbum.tracks.size} ${if (selectedAlbum.tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()}"
                            ).joinToString(" • "),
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
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(albums, key = { it.album.lowercase() }) { album ->
                                AlbumGridCard(
                                    album = album,
                                    strings = strings,
                                    onClick = { selectedAlbumKey = album.album.lowercase() }
                                )
                            }
                        }
                    }
                }

                LibraryTab.ARTISTS -> {
                    if (selectedArtist != null) {
                        val playsPart = if (selectedArtist.totalPlays > 0) " • ${selectedArtist.totalPlays} ${strings.playsLabel}" else ""
                        GroupDetailView(
                            title = selectedArtist.artist,
                            subtitle = "${selectedArtist.albumCount} ${strings.albums.lowercase()} • ${selectedArtist.tracks.size} ${strings.tracks.lowercase()}$playsPart",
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
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            items(artists, key = { it.artist.lowercase() }) { artist ->
                                ArtistListRow(
                                    artist = artist,
                                    strings = strings,
                                    onClick = { selectedArtistKey = artist.artist.lowercase() }
                                )
                            }
                            item { Spacer(modifier = Modifier.height(24.dp)) }
                        }
                    }
                }

                LibraryTab.FOLDERS -> {
                    if (selectedFolder != null) {
                        GroupDetailView(
                            title = selectedFolder.folderName,
                            subtitle = "${selectedFolder.tracks.size} ${strings.tracks.lowercase()} • ${selectedFolder.folderPath}",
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
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            items(folders, key = { it.folderPath }) { folder ->
                                FolderListRow(
                                    folder = folder,
                                    strings = strings,
                                    onClick = { selectedFolderPath = folder.folderPath }
                                )
                            }
                            item { Spacer(modifier = Modifier.height(24.dp)) }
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
    strings: AppStrings,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (album.coverUri != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(album.coverUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = album.album,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Album,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = album.album,
            color = colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = album.artist,
            color = colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        val meta = listOfNotNull(
            album.year?.toString(),
            "${album.tracks.size} ${if (album.tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()}"
        ).joinToString(" • ")
        Text(
            text = meta,
            color = colors.textTertiary,
            fontSize = 10.sp,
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
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(colors.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (artist.coverUri != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(artist.coverUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = artist.artist,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.artist,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val playsText = if (artist.totalPlays > 0) " • ${artist.totalPlays} ${strings.playsLabel}" else ""
            Text(
                text = "${artist.albumCount} ${strings.albums.lowercase()} • ${artist.tracks.size} ${strings.tracks.lowercase()}$playsText",
                color = colors.textSecondary,
                fontSize = 12.sp,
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
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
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
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.folderName,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = folder.folderPath,
                color = colors.textTertiary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = "${folder.tracks.size} ${if (folder.tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()}",
            color = colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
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
    coverUri: String?,
    isCircularCover: Boolean,
    isFolder: Boolean,
    tracks: List<TrackEntity>,
    playerState: com.rayyan.soundscope.player.player.PlayerState,
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    onRequestAddToPlaylist: (TrackEntity) -> Unit,
    onShowTrackInfo: (TrackEntity) -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    Column(modifier = Modifier.fillMaxSize()) {
        // Detail header with Back button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = strings.back,
                    tint = colors.textPrimary
                )
            }
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Cover & metadata summary
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val shape = if (isCircularCover) CircleShape else RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(shape)
                    .background(colors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (coverUri != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(coverUri)
                            .crossfade(true)
                            .build(),
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = when {
                            isFolder -> Icons.Default.Folder
                            isCircularCover -> Icons.Default.Person
                            else -> Icons.Default.Album
                        },
                        contentDescription = null,
                        tint = if (isFolder) colors.primary else colors.textTertiary,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (tracks.isNotEmpty()) {
                                playerViewModel.playQueue(tracks, 0)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.playAll, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            if (tracks.isNotEmpty()) {
                                playerViewModel.playQueue(tracks.shuffled(), 0)
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, colors.border),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.shuffle, color = colors.textPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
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
}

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
    val unit = if (count == 1) strings.trackSingular else strings.tracks.lowercase()
    return if (hours > 0) {
        "$count $unit • $hours hr $minutes min"
    } else {
        "$count $unit • $minutes min"
    }
}

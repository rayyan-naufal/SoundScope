package com.rayyan.soundscope.player.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.PlaylistEntity
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.player.PlayerState
import com.rayyan.soundscope.player.ui.components.CollageArtwork
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlaylistSummary
import com.rayyan.soundscope.player.ui.viewmodel.PlaylistViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SmartMix

@Composable
fun PlaylistsScreen(
    playlistViewModel: PlaylistViewModel,
    playerViewModel: PlayerViewModel,
    libraryViewModel: LibraryViewModel,
    onOpenSettings: () -> Unit = {},
    onRequestAddToPlaylist: (TrackEntity) -> Unit = {},
    onShowTrackInfo: (TrackEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val context = LocalContext.current

    val playlists by playlistViewModel.playlists.collectAsState()
    val playlistSummaries by playlistViewModel.playlistSummaries.collectAsState()
    val selectedPlaylistId by playlistViewModel.selectedPlaylistId.collectAsState()
    val currentTracks by playlistViewModel.currentPlaylistTracks.collectAsState()
    val currentPlaylistCoverUris by playlistViewModel.currentPlaylistCoverUris.collectAsState()
    val smartMixes by libraryViewModel.smartMixes.collectAsState()
    val selectedSmartMix by libraryViewModel.selectedSmartMix.collectAsState()
    val playerState by playerViewModel.playerState.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
    var playlistToRename by remember { mutableStateOf<PlaylistEntity?>(null) }
    var activeCategory by remember { mutableStateOf("all") } // "all", "style", "mood", "decade", "custom"

    // Intercept back button when inspecting a specific playlist or smart mix
    BackHandler(enabled = selectedPlaylistId != null || selectedSmartMix != null) {
        if (selectedSmartMix != null) {
            libraryViewModel.selectSmartMix(null)
        } else {
            playlistViewModel.selectPlaylist(null)
        }
    }

    // Dialog for creating a new playlist
    if (showCreateDialog) {
        PlaylistFormDialog(
            title = strings.newPlaylist,
            confirmLabel = strings.create,
            initialName = "",
            initialDescription = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, desc ->
                playlistViewModel.createPlaylist(name, desc)
                showCreateDialog = false
            }
        )
    }

    // Dialog for renaming an existing playlist
    val renaming = playlistToRename
    if (renaming != null) {
        PlaylistFormDialog(
            title = strings.renamePlaylist,
            confirmLabel = strings.save,
            initialName = renaming.name,
            initialDescription = renaming.description,
            onDismiss = { playlistToRename = null },
            onConfirm = { newName, newDesc ->
                playlistViewModel.renamePlaylist(renaming.id, newName, newDesc)
                playlistToRename = null
            }
        )
    }

    if (selectedSmartMix != null) {
        val mix = selectedSmartMix!!
        val mixCovers = remember(mix.id, mix.coverUris) {
            mix.coverUris.ifEmpty {
                mix.tracks.mapNotNull { it.coverUriString?.takeIf(String::isNotBlank) }.distinct().take(4)
            }
        }
        PlaylistDetailView(
            playlist = PlaylistEntity(
                id = -1L,
                name = mix.name,
                description = "${mix.badge} · ${mix.subtitle}"
            ),
            tracks = mix.tracks,
            coverUris = mixCovers,
            accentColor = Color(mix.color1),
            playerState = playerState,
            isSmartMix = true,
            onBack = { libraryViewModel.selectSmartMix(null) },
            onPlayAll = {
                if (mix.tracks.isNotEmpty()) {
                    playerViewModel.playQueue(mix.tracks, 0)
                }
            },
            onShuffleAll = {
                if (mix.tracks.isNotEmpty()) {
                    playerViewModel.playQueue(mix.tracks.shuffled(), 0)
                }
            },
            onSaveAsPlaylist = {
                playlistViewModel.saveSmartMixAsPlaylist(
                    name = mix.name,
                    description = mix.subtitle,
                    tracks = mix.tracks
                ) {
                    Toast.makeText(
                        context,
                        "${strings.savedAsPlaylist}: ${mix.name}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onRename = null,
            onTrackClick = { index -> playerViewModel.playQueue(mix.tracks, index) },
            onLikeToggle = { track, isLiked -> libraryViewModel.toggleLike(track, isLiked) },
            onPlayNext = { track -> playerViewModel.playNext(track) },
            onAddToQueue = { track -> playerViewModel.addToQueue(track) },
            onAddToPlaylist = onRequestAddToPlaylist,
            onTrackInfo = onShowTrackInfo,
            onRemoveFromPlaylist = null,
            onStartRadio = { track ->
                val radioQueue = libraryViewModel.buildSongRadio(track)
                if (radioQueue.isNotEmpty()) {
                    playerViewModel.playQueue(radioQueue, 0)
                }
            },
            modifier = modifier
        )
    } else if (selectedPlaylistId != null) {
        val selectedPlaylist = playlists.find { it.id == selectedPlaylistId }
        val derivedCovers = remember(currentPlaylistCoverUris, currentTracks) {
            currentPlaylistCoverUris.ifEmpty {
                currentTracks.mapNotNull { it.coverUriString?.takeIf(String::isNotBlank) }.distinct().take(4)
            }
        }
        PlaylistDetailView(
            playlist = selectedPlaylist,
            tracks = currentTracks,
            coverUris = derivedCovers,
            accentColor = colors.primary,
            playerState = playerState,
            isSmartMix = false,
            onBack = { playlistViewModel.selectPlaylist(null) },
            onPlayAll = {
                if (currentTracks.isNotEmpty()) {
                    playerViewModel.playQueue(currentTracks, 0)
                }
            },
            onShuffleAll = {
                if (currentTracks.isNotEmpty()) {
                    playerViewModel.playQueue(currentTracks.shuffled(), 0)
                }
            },
            onSaveAsPlaylist = null,
            onRename = if (selectedPlaylist != null) {
                { playlistToRename = selectedPlaylist }
            } else {
                null
            },
            onTrackClick = { index -> playerViewModel.playQueue(currentTracks, index) },
            onLikeToggle = { track, isLiked -> libraryViewModel.toggleLike(track, isLiked) },
            onPlayNext = { track -> playerViewModel.playNext(track) },
            onAddToQueue = { track -> playerViewModel.addToQueue(track) },
            onAddToPlaylist = onRequestAddToPlaylist,
            onTrackInfo = onShowTrackInfo,
            onRemoveFromPlaylist = if (selectedPlaylist != null) {
                { track -> playlistViewModel.removeTrackFromPlaylist(selectedPlaylist.id, track.id) }
            } else {
                null
            },
            onStartRadio = { track ->
                val radioQueue = libraryViewModel.buildSongRadio(track)
                if (radioQueue.isNotEmpty()) {
                    playerViewModel.playQueue(radioQueue, 0)
                }
            },
            modifier = modifier
        )
    } else {
        // --- Smart Mixes & Personal Playlists Catalog View ---
        val filteredSmartMixes = remember(smartMixes, activeCategory) {
            when (activeCategory) {
                "all" -> smartMixes
                "style" -> smartMixes.filter { it.category == "style" }
                "mood" -> smartMixes.filter { it.category == "mood" }
                "decade" -> smartMixes.filter { it.category == "decade" }
                else -> emptyList()
            }
        }
        val showCustomPlaylists = activeCategory == "all" || activeCategory == "custom"

        // Fallback mapping if playlistSummaries hasn't emitted yet while playlists has items
        val displaySummaries = remember(playlistSummaries, playlists) {
            if (playlistSummaries.isNotEmpty()) {
                playlistSummaries
            } else {
                playlists.map { PlaylistSummary(it, 0, 0L, emptyList()) }
            }
        }

        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.background)
        ) {
            // Editorial Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.playlistsTitle,
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${smartMixes.size} ${strings.smartMixes} · ${playlists.size} ${strings.personal}",
                        style = TabularMonoStyle.copy(fontSize = 12.sp),
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(colors.primaryDim),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = strings.createPlaylist,
                                tint = colors.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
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
            }

            // Borderless Category Filter Pills
            val filterTabs = listOf(
                Pair("all", strings.catAll),
                Pair("style", strings.catStyle),
                Pair("mood", strings.catMood),
                Pair("decade", strings.catDecade),
                Pair("custom", strings.catPersonal)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((key, label) in filterTabs) {
                    val isSelected = activeCategory == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isSelected) colors.primary else colors.surfaceElevated)
                            .clickable { activeCategory = key }
                            .padding(horizontal = 15.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) colors.onPrimary else colors.textSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (filteredSmartMixes.isEmpty() && (!showCustomPlaylists || displaySummaries.isEmpty())) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = strings.noPlaylistsYet,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = strings.playlistDescHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textTertiary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(RoundedCornerShape(19.dp))
                                .background(colors.primaryDim)
                                .clickable { showCreateDialog = true }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = strings.newPlaylist,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    // Personal Playlists Section (sleek borderless rows with 2x2 CollageArtwork)
                    if (showCustomPlaylists && displaySummaries.isNotEmpty()) {
                        if (activeCategory == "all" && filteredSmartMixes.isNotEmpty()) {
                            item(key = "personal_header", span = { GridItemSpan(2) }) {
                                Text(
                                    text = strings.personal.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textTertiary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        items(
                            items = displaySummaries,
                            key = { "custom_${it.playlist.id}" },
                            span = { GridItemSpan(2) }
                        ) { summary ->
                            PersonalPlaylistRowItem(
                                summary = summary,
                                onClick = { playlistViewModel.selectPlaylist(summary.playlist.id) },
                                onRename = { playlistToRename = summary.playlist },
                                onDelete = { playlistViewModel.deletePlaylist(summary.playlist.id) }
                            )
                        }
                    }

                    // Smart Mixes 2-Column Visual Grid (2x2 CollageArtwork)
                    if (filteredSmartMixes.isNotEmpty()) {
                        if (activeCategory == "all" && displaySummaries.isNotEmpty()) {
                            item(key = "smart_mixes_header", span = { GridItemSpan(2) }) {
                                Text(
                                    text = strings.smartMixes.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textTertiary,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }

                        items(filteredSmartMixes, key = { it.id }) { mix ->
                            SmartMixGridCard(
                                mix = mix,
                                onClick = { libraryViewModel.selectSmartMix(mix) },
                                onQuickPlay = {
                                    if (mix.tracks.isNotEmpty()) {
                                        playerViewModel.playQueue(mix.tracks, 0)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartMixGridCard(
    mix: SmartMix,
    onClick: () -> Unit,
    onQuickPlay: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val coverUris = remember(mix.id, mix.coverUris) {
        mix.coverUris.ifEmpty {
            mix.tracks.mapNotNull { it.coverUriString?.takeIf(String::isNotBlank) }.distinct().take(4)
        }
    }

    val unit = if (mix.tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            CollageArtwork(
                coverUris = coverUris,
                title = mix.name,
                accentColor = Color(mix.color1),
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp
            )

            // Quick-play translucent badge
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(0xA60A0908))
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .clickable(onClick = onQuickPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = strings.playAll,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = mix.name,
            style = MaterialTheme.typography.titleSmall,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "${mix.tracks.size} $unit · ${mix.badge}",
            style = TabularMonoStyle.copy(fontSize = 11.sp),
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PersonalPlaylistRowItem(
    summary: PlaylistSummary,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    var showMenu by remember { mutableStateOf(false) }

    val playlist = summary.playlist
    val unit = if (summary.trackCount == 1) strings.trackSingular else strings.tracks.lowercase()
    val subtitle = remember(summary.trackCount, playlist.description, unit) {
        val countPart = "${summary.trackCount} $unit"
        if (playlist.description.isNotBlank()) "$countPart · ${playlist.description}" else countPart
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 68.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CollageArtwork(
            coverUris = summary.coverUris,
            title = playlist.name,
            accentColor = colors.primary,
            modifier = Modifier.size(54.dp),
            cornerRadius = 10.dp
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(19.dp)
                )
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                modifier = Modifier.background(colors.surfaceElevated)
            ) {
                DropdownMenuItem(
                    text = { Text(strings.rename, color = colors.textPrimary, fontSize = 13.5.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        showMenu = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text(strings.delete, color = colors.danger, fontSize = 13.5.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        showMenu = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
fun PlaylistDetailView(
    playlist: PlaylistEntity?,
    tracks: List<TrackEntity>,
    coverUris: List<String> = emptyList(),
    accentColor: Color = soundScopeColors().primary,
    playerState: PlayerState,
    isSmartMix: Boolean = false,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onSaveAsPlaylist: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onTrackClick: (Int) -> Unit,
    onLikeToggle: (TrackEntity, Boolean) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit = {},
    onTrackInfo: ((TrackEntity) -> Unit)? = null,
    onRemoveFromPlaylist: ((TrackEntity) -> Unit)? = null,
    onStartRadio: ((TrackEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val resolvedCovers = remember(coverUris, tracks) {
        coverUris.ifEmpty {
            tracks.mapNotNull { it.coverUriString?.takeIf(String::isNotBlank) }.distinct().take(4)
        }
    }

    val statsText = remember(tracks, strings) {
        val totalSeconds = (tracks.sumOf { it.durationMs } / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val unit = if (tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()
        if (hours > 0L) "${tracks.size} $unit · ${hours}h ${minutes}m" else "${tracks.size} $unit · ${minutes}m"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // Minimal Top Bar
        item(key = "pl_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.back,
                        tint = colors.textPrimary
                    )
                }

                if (onRename != null) {
                    IconButton(onClick = onRename) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = strings.renamePlaylist,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Collage Hero Header
        item(key = "pl_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CollageArtwork(
                    coverUris = resolvedCovers,
                    title = playlist?.name ?: strings.playlistsTitle,
                    accentColor = accentColor,
                    modifier = Modifier.size(172.dp),
                    cornerRadius = 16.dp
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = playlist?.name ?: strings.playlistsTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (!playlist?.description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = playlist!!.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = statsText,
                    style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                    color = colors.textTertiary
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
                            .clickable(enabled = tracks.isNotEmpty(), onClick = onPlayAll),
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
                            .clickable(enabled = tracks.isNotEmpty(), onClick = onShuffleAll),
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

                if (isSmartMix && onSaveAsPlaylist != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.primaryDim)
                            .clickable(enabled = tracks.isNotEmpty(), onClick = onSaveAsPlaylist)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkAdd,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = strings.saveAsPlaylist,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        // Tracks List or Empty State
        if (tracks.isEmpty()) {
            item(key = "pl_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp, horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = strings.noTracksInPlaylist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textTertiary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                val isCurrent = playerState.currentTrack?.id == track.id
                TrackRowItem(
                    track = track,
                    isCurrentTrack = isCurrent,
                    isPlaying = isCurrent && playerState.isPlaying,
                    onClick = { onTrackClick(index) },
                    onLikeToggle = { isLiked -> onLikeToggle(track, isLiked) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onStartRadio = if (onStartRadio != null) {
                        { onStartRadio(track) }
                    } else null,
                    onTrackInfo = if (onTrackInfo != null) {
                        { onTrackInfo(track) }
                    } else null,
                    onRemoveFromPlaylist = if (onRemoveFromPlaylist != null) {
                        { onRemoveFromPlaylist(track) }
                    } else null
                )
            }
        }
    }
}

@Composable
fun PlaylistFormDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialDescription: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, desc: String) -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    var name by remember(initialName) { mutableStateOf(initialName) }
    var desc by remember(initialDescription) { mutableStateOf(initialDescription) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.borderDefault,
        focusedLabelColor = colors.primary,
        unfocusedLabelColor = colors.textSecondary,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        cursorColor = colors.primary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.playlistNameHint) },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(strings.playlistDescHint) },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim(), desc.trim()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ),
                shape = RoundedCornerShape(20.dp),
                enabled = name.isNotBlank()
            ) {
                Text(confirmLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel, color = colors.textSecondary)
            }
        }
    )
}

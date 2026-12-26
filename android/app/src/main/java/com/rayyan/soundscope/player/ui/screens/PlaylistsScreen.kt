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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.PlaylistEntity
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.player.PlayerState
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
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
    val selectedPlaylistId by playlistViewModel.selectedPlaylistId.collectAsState()
    val currentTracks by playlistViewModel.currentPlaylistTracks.collectAsState()
    val smartMixes by libraryViewModel.smartMixes.collectAsState()
    val selectedSmartMix by libraryViewModel.selectedSmartMix.collectAsState()
    val playerState by playerViewModel.playerState.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
    var playlistToRename by remember { mutableStateOf<PlaylistEntity?>(null) }
    var activeCategory by remember { mutableStateOf("all") } // "all", "style", "mood", "decade", "custom"

    val onPrimaryColor = if (colors.isLight) Color.White else Color(0xFF101114)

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
        PlaylistDetailView(
            playlist = PlaylistEntity(
                id = -1L,
                name = mix.name,
                description = "${mix.badge} • ${mix.subtitle}"
            ),
            tracks = mix.tracks,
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
        // --- Custom Playlist Detail View ---
        val selectedPlaylist = playlists.find { it.id == selectedPlaylistId }
        PlaylistDetailView(
            playlist = selectedPlaylist,
            tracks = currentTracks,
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
        // --- Smart Mixes & Playlists Catalog View ---
        val filteredSmartMixes = when (activeCategory) {
            "all" -> smartMixes
            "style" -> smartMixes.filter { it.category == "style" }
            "mood" -> smartMixes.filter { it.category == "mood" }
            "decade" -> smartMixes.filter { it.category == "decade" }
            else -> emptyList()
        }
        val showCustomPlaylists = activeCategory == "all" || activeCategory == "custom"

        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.background)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.playlistsTitle,
                        color = colors.textPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${smartMixes.size} ${strings.smartMixes} • ${playlists.size} ${strings.catPersonal}",
                        color = colors.textSecondary,
                        fontSize = 11.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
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

                    IconButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = strings.createPlaylist,
                                tint = onPrimaryColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Filter Pills Row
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
                            .border(
                                1.dp,
                                if (isSelected) colors.primary else colors.border,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { activeCategory = key }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) onPrimaryColor else colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (filteredSmartMixes.isEmpty() && (!showCustomPlaylists || playlists.isEmpty())) {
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
                            modifier = Modifier.size(54.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = strings.noPlaylistsYet,
                            color = colors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = strings.playlistDescHint,
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredSmartMixes.isNotEmpty()) {
                        items(filteredSmartMixes, key = { it.id }) { mix ->
                            SmartMixRowItem(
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

                    if (showCustomPlaylists && playlists.isNotEmpty()) {
                        items(playlists, key = { "custom_${it.id}" }) { playlist ->
                            PlaylistRowItem(
                                playlist = playlist,
                                onClick = { playlistViewModel.selectPlaylist(playlist.id) },
                                onRename = { playlistToRename = playlist },
                                onDelete = { playlistViewModel.deletePlaylist(playlist.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SmartMixRowItem(
    mix: SmartMix,
    onClick: () -> Unit,
    onQuickPlay: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceElevated)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(mix.color1), Color(mix.color2))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = mix.name,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = mix.badge,
                    color = colors.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.primary.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            val mixCountUnit = if (mix.tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()
            Text(
                text = "${mix.tracks.size} $mixCountUnit • ${mix.subtitle}",
                color = colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onQuickPlay) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = strings.playAll,
                tint = colors.primary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun PlaylistRowItem(
    playlist: PlaylistEntity,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceElevated)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (playlist.description.isNotBlank()) {
                Text(
                    text = playlist.description,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(onClick = onRename, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = strings.renamePlaylist,
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }

        IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = strings.deletePlaylist,
                tint = colors.textTertiary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun PlaylistDetailView(
    playlist: PlaylistEntity?,
    tracks: List<TrackEntity>,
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
    val onPrimaryColor = if (colors.isLight) Color.White else Color(0xFF101114)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Back Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = strings.back,
                    tint = colors.textPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist?.name ?: strings.playlistsTitle,
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!playlist?.description.isNullOrBlank()) {
                    Text(
                        text = playlist!!.description,
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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

        // Action Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val trackCountUnit = if (tracks.size == 1) strings.trackSingular else strings.tracks.lowercase()
            Text(
                text = "${tracks.size} $trackCountUnit",
                color = colors.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(end = 4.dp)
            )

            Button(
                onClick = onPlayAll,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = onPrimaryColor
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.height(34.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(strings.playAll, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onShuffleAll,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.height(34.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(strings.shuffle, color = colors.textPrimary, fontSize = 12.sp)
            }

            if (isSmartMix && onSaveAsPlaylist != null) {
                OutlinedButton(
                    onClick = onSaveAsPlaylist,
                    enabled = tracks.isNotEmpty(),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BookmarkAdd,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = strings.saveAsPlaylist,
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Tracks List
        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.noTracksInPlaylist,
                    color = colors.textSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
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
                        onStartRadio = if (onStartRadio != null) { { onStartRadio(track) } } else null,
                        onTrackInfo = if (onTrackInfo != null) { { onTrackInfo(track) } } else null,
                        onRemoveFromPlaylist = if (onRemoveFromPlaylist != null) { { onRemoveFromPlaylist(track) } } else null
                    )
                }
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
    val onPrimaryColor = if (colors.isLight) Color.White else Color(0xFF101114)

    var name by remember(initialName) { mutableStateOf(initialName) }
    var desc by remember(initialDescription) { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.playlistNameHint, color = colors.textSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(strings.playlistDescHint, color = colors.textSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim(), desc.trim()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = onPrimaryColor
                ),
                enabled = name.isNotBlank()
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel, color = colors.textSecondary)
            }
        }
    )
}

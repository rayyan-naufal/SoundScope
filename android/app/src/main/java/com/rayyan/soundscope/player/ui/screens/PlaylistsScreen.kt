package com.rayyan.soundscope.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.ui.graphics.Brush
import com.rayyan.soundscope.player.ui.viewmodel.SmartMix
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.PlaylistEntity
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.theme.SoundScopeBackground
import com.rayyan.soundscope.player.ui.theme.SoundScopeBorder
import com.rayyan.soundscope.player.ui.theme.SoundScopePrimary
import com.rayyan.soundscope.player.ui.theme.SoundScopeSurface
import com.rayyan.soundscope.player.ui.theme.SoundScopeSurfaceElevated
import com.rayyan.soundscope.player.ui.theme.TextMuted
import com.rayyan.soundscope.player.ui.theme.TextPrimary
import androidx.activity.compose.BackHandler
import com.rayyan.soundscope.player.ui.theme.TextSecondary
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlaylistViewModel

@Composable
fun PlaylistsScreen(
    playlistViewModel: PlaylistViewModel,
    playerViewModel: PlayerViewModel,
    libraryViewModel: LibraryViewModel,
    modifier: Modifier = Modifier
) {
    val playlists by playlistViewModel.playlists.collectAsState()
    val selectedPlaylistId by playlistViewModel.selectedPlaylistId.collectAsState()
    val currentTracks by playlistViewModel.currentPlaylistTracks.collectAsState()
    val smartMixes by libraryViewModel.smartMixes.collectAsState()
    val selectedSmartMix by libraryViewModel.selectedSmartMix.collectAsState()
    val playerState by playerViewModel.playerState.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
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
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, desc ->
                playlistViewModel.createPlaylist(name, desc)
                showCreateDialog = false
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
            onTrackClick = { index -> playerViewModel.playQueue(mix.tracks, index) },
            onLikeToggle = { track, isLiked -> libraryViewModel.toggleLike(track, isLiked) },
            onPlayNext = { track -> playerViewModel.playNext(track) },
            onAddToQueue = { track -> playerViewModel.addToQueue(track) },
            onStartRadio = { track ->
                val radioQueue = libraryViewModel.buildSongRadio(track)
                if (radioQueue.isNotEmpty()) {
                    playerViewModel.playQueue(radioQueue, 0)
                }
            },
            modifier = modifier
        )
    } else if (selectedPlaylistId != null) {
        // --- Playlist Detail View ---
        val selectedPlaylist = playlists.find { it.id == selectedPlaylistId }
        PlaylistDetailView(
            playlist = selectedPlaylist,
            tracks = currentTracks,
            playerState = playerState,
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
            onTrackClick = { index -> playerViewModel.playQueue(currentTracks, index) },
            onLikeToggle = { track, isLiked -> libraryViewModel.toggleLike(track, isLiked) },
            onPlayNext = { track -> playerViewModel.playNext(track) },
            onAddToQueue = { track -> playerViewModel.addToQueue(track) },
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
                .background(SoundScopeBackground)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Mixes & Playlists",
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${smartMixes.size} Smart Mixes • ${playlists.size} Custom",
                        color = TextSecondary,
                        fontSize = 11.sp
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
                            .background(SoundScopePrimary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Create new playlist",
                            tint = Color(0xFF101114),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Filter Pills Row
            val filterTabs = listOf(
                Pair("all", "Semua"),
                Pair("style", "Genre & Style"),
                Pair("mood", "Mood & Vibe"),
                Pair("decade", "Dekade / Era"),
                Pair("custom", "Playlist Pribadi")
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
                            .background(if (isSelected) SoundScopePrimary else SoundScopeSurfaceElevated)
                            .border(
                                1.dp,
                                if (isSelected) SoundScopePrimary else SoundScopeBorder,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { activeCategory = key }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color(0xFF101114) else TextPrimary,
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
                            tint = TextMuted,
                            modifier = Modifier.size(54.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No mixes or playlists in this category",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Import metadata or tap '+' to create an offline playlist.",
                            color = TextSecondary,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SoundScopeSurfaceElevated)
            .border(1.dp, SoundScopeBorder, RoundedCornerShape(12.dp))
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
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = mix.badge,
                    color = SoundScopePrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SoundScopePrimary.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${mix.tracks.size} lagu • ${mix.subtitle}",
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onQuickPlay) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Play Mix",
                tint = SoundScopePrimary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun PlaylistRowItem(
    playlist: PlaylistEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SoundScopeSurfaceElevated)
            .border(1.dp, SoundScopeBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SoundScopeSurface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = SoundScopePrimary,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (playlist.description.isNotBlank()) {
                Text(
                    text = playlist.description,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Delete Playlist",
                tint = TextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun PlaylistDetailView(
    playlist: PlaylistEntity?,
    tracks: List<com.rayyan.soundscope.player.data.local.entity.TrackEntity>,
    playerState: com.rayyan.soundscope.player.player.PlayerState,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onLikeToggle: (com.rayyan.soundscope.player.data.local.entity.TrackEntity, Boolean) -> Unit,
    onPlayNext: (com.rayyan.soundscope.player.data.local.entity.TrackEntity) -> Unit,
    onAddToQueue: (com.rayyan.soundscope.player.data.local.entity.TrackEntity) -> Unit,
    onStartRadio: ((com.rayyan.soundscope.player.data.local.entity.TrackEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SoundScopeBackground)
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
                    contentDescription = "Back",
                    tint = TextPrimary
                )
            }
            Text(
                text = playlist?.name ?: "Playlist",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Action Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${tracks.size} tracks",
                color = TextSecondary,
                fontSize = 13.sp
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPlayAll,
                    colors = ButtonDefaults.buttonColors(containerColor = SoundScopePrimary),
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
                    Text("Play", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Shuffle", color = TextPrimary, fontSize = 12.sp)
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
                    text = "No tracks in this playlist yet.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                    val isCurrent = playerState.currentTrack?.id == track.id
                    TrackRowItem(
                        track = track,
                        isCurrentTrack = isCurrent,
                        isPlaying = isCurrent && playerState.isPlaying,
                        onClick = { onTrackClick(index) },
                        onLikeToggle = { isLiked -> onLikeToggle(track, isLiked) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { },
                        onStartRadio = if (onStartRadio != null) { { onStartRadio(track) } } else null
                    )
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, desc: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SoundScopeSurfaceElevated,
        title = {
            Text(
                text = "New Playlist",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name", color = TextSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description (optional)", color = TextSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name, desc) },
                colors = ButtonDefaults.buttonColors(containerColor = SoundScopePrimary),
                enabled = name.isNotBlank()
            ) {
                Text("Create", color = TextPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

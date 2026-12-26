package com.rayyan.soundscope.player.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.components.CollageArtwork
import com.rayyan.soundscope.player.ui.components.SoundScopeArtwork
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.ArtistGroup
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SmartMix
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun HomeScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onNavigateToLibraryWithGenre: (String) -> Unit,
    onNavigateToLibraryWithDecade: (String) -> Unit,
    onNavigateToLiked: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onRequestAddToPlaylist: (TrackEntity) -> Unit = {},
    onShowTrackInfo: (TrackEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val totalCount by libraryViewModel.totalTracksCount.collectAsState()
    val likedCount by libraryViewModel.likedTracksCount.collectAsState()
    val totalDurationMs by libraryViewModel.totalDurationMs.collectAsState()
    val scanProgress by libraryViewModel.scanProgress.collectAsState()
    val recentlyPlayed by libraryViewModel.recentlyPlayedTracks.collectAsState()
    val topArtists by libraryViewModel.topArtists.collectAsState()
    val recentlyAdded by libraryViewModel.recentlyAddedTracks.collectAsState()
    val allTracks by libraryViewModel.allTracks.collectAsState()
    val quickResumeTracks by libraryViewModel.quickResumeTracks.collectAsState()
    val smartMixes by libraryViewModel.smartMixes.collectAsState()
    val parentGenres by libraryViewModel.distinctParentGenres.collectAsState()
    val decades by libraryViewModel.distinctDecades.collectAsState()

    val greeting = remember(strings) {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> strings.goodMorning
            in 12..16 -> strings.goodAfternoon
            else -> strings.goodEvening
        }
    }

    val librarySummary = remember(totalCount, totalDurationMs, strings) {
        if (totalCount <= 0) {
            strings.homeSubtitle
        } else {
            val formattedCount = NumberFormat.getIntegerInstance(Locale.getDefault()).format(totalCount)
            val unit = if (totalCount == 1) strings.trackSingular else strings.tracks.lowercase()
            val totalMinutes = ((totalDurationMs.coerceAtLeast(0L)) / 60000L)
            val hours = totalMinutes / 60L
            val durationText = when {
                hours >= 10L -> "${hours}h"
                hours >= 1L -> "${hours}h ${totalMinutes % 60L}m"
                else -> "${totalMinutes}m"
            }
            "$formattedCount $unit · $durationText"
        }
    }

    // Curated "Made For You" mixes interleaving mood and style mixes for rich editorial variety
    val madeForYouMixes = remember(smartMixes) {
        val mood = smartMixes.filter { it.category == "mood" }
        val style = smartMixes.filter { it.category == "style" }
        val decade = smartMixes.filter { it.category == "decade" }
        val combined = mutableListOf<SmartMix>()
        val maxLen = maxOf(style.size, mood.size)
        for (i in 0 until maxLen) {
            if (i < style.size) combined.add(style[i])
            if (i < mood.size) combined.add(mood[i])
        }
        if (combined.size < 8) {
            combined.addAll(decade)
        }
        combined.distinctBy { it.id }.take(14)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // Whisper-thin scan progress indicator at top edge when scanning
        if (scanProgress != null && !scanProgress!!.isCompleted) {
            item(key = "scan_progress") {
                val frac = if (scanProgress!!.totalCount > 0) {
                    scanProgress!!.scannedCount.toFloat() / scanProgress!!.totalCount.toFloat()
                } else 0f
                LinearProgressIndicator(
                    progress = { frac.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = colors.primary,
                    trackColor = Color.Transparent
                )
            }
        }

        // Clean Editorial Header: Time-aware greeting + subtle mono summary + borderless Settings icon
        item(key = "editorial_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = librarySummary,
                        style = if (totalCount > 0) {
                            TabularMonoStyle.copy(fontSize = 12.sp)
                        } else {
                            MaterialTheme.typography.bodySmall
                        },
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
        }

        // 2x2 Compact Quick-Access Grid (Spotify-style 56.dp tall borderless tiles)
        item(key = "quick_access_grid") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Row 1: Liked Songs & Shuffle All
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val likedSubtitle = remember(likedCount, strings) {
                        val unit = if (likedCount == 1) strings.trackSingular else strings.tracks.lowercase()
                        "${NumberFormat.getIntegerInstance(Locale.getDefault()).format(likedCount)} $unit"
                    }

                    QuickAccessIconTile(
                        title = strings.likedSongs,
                        subtitle = likedSubtitle,
                        icon = Icons.Rounded.Favorite,
                        iconTint = Color.White,
                        artBrush = Brush.linearGradient(
                            colors = listOf(Color(0xFFE85D75), Color(0xFF93233C))
                        ),
                        onClick = onNavigateToLiked,
                        modifier = Modifier.weight(1f)
                    )

                    QuickAccessIconTile(
                        title = strings.shuffleAll,
                        subtitle = strings.playAll,
                        icon = Icons.Rounded.Shuffle,
                        iconTint = colors.onPrimary,
                        artBrush = Brush.linearGradient(
                            colors = listOf(colors.primaryHover, colors.primary)
                        ),
                        onClick = {
                            val pool = allTracks.ifEmpty { recentlyAdded }
                            if (pool.isNotEmpty()) {
                                playerViewModel.playQueue(pool.shuffled(), 0)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Row 2: Top 2 quick-resume tracks with real album art for 1-tap instant play
                if (quickResumeTracks.isNotEmpty()) {
                    val resumeQueue = remember(recentlyPlayed, recentlyAdded, allTracks) {
                        when {
                            recentlyPlayed.isNotEmpty() -> recentlyPlayed
                            recentlyAdded.isNotEmpty() -> recentlyAdded
                            else -> allTracks
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickResumeTracks.forEach { track ->
                            QuickAccessTrackTile(
                                track = track,
                                onClick = { playerViewModel.playTrack(track, resumeQueue) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (quickResumeTracks.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Section: Recently Played Shelf (148.dp borderless covers)
        if (recentlyPlayed.isNotEmpty()) {
            item(key = "recently_played_shelf") {
                Spacer(modifier = Modifier.height(24.dp))
                SectionHeader(title = strings.recentlyPlayed)
                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(recentlyPlayed, key = { "rp_${it.id}" }) { track ->
                        RecentTrackCard(
                            track = track,
                            onClick = { playerViewModel.playTrack(track, recentlyPlayed) },
                            onPlayNext = { playerViewModel.playNext(track) },
                            onAddToQueue = { playerViewModel.addToQueue(track) },
                            onStartRadio = {
                                val radioQueue = libraryViewModel.buildSongRadio(track)
                                if (radioQueue.isNotEmpty()) {
                                    playerViewModel.playQueue(radioQueue, 0)
                                }
                            },
                            onAddToPlaylist = { onRequestAddToPlaylist(track) },
                            onTrackInfo = { onShowTrackInfo(track) }
                        )
                    }
                }
            }
        }

        // Section: Made For You (Smart Mixes with 2x2 CollageArtwork mosaics)
        if (madeForYouMixes.isNotEmpty()) {
            item(key = "made_for_you_shelf") {
                Spacer(modifier = Modifier.height(26.dp))
                SectionHeader(title = strings.madeForYou)
                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(madeForYouMixes, key = { it.id }) { mix ->
                        SmartMixHomeCard(
                            mix = mix,
                            onClick = {
                                if (mix.tracks.isNotEmpty()) {
                                    playerViewModel.playQueue(mix.tracks, 0)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Section: Top Artists Shelf (108.dp circular portraits with subtle warm ring)
        if (topArtists.isNotEmpty()) {
            item(key = "top_artists_shelf") {
                Spacer(modifier = Modifier.height(26.dp))
                SectionHeader(title = strings.topArtists)
                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(topArtists, key = { "ta_${it.artist.lowercase()}" }) { artistGroup ->
                        TopArtistCard(
                            artistGroup = artistGroup,
                            onClick = {
                                if (artistGroup.tracks.isNotEmpty()) {
                                    playerViewModel.playQueue(artistGroup.tracks, 0)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Section: Recently Added Shelf
        if (recentlyAdded.isNotEmpty()) {
            item(key = "recently_added_shelf") {
                Spacer(modifier = Modifier.height(26.dp))
                SectionHeader(title = strings.recentlyAdded)
                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(recentlyAdded, key = { "ra_${it.id}" }) { track ->
                        RecentTrackCard(
                            track = track,
                            onClick = { playerViewModel.playTrack(track, recentlyAdded) },
                            onPlayNext = { playerViewModel.playNext(track) },
                            onAddToQueue = { playerViewModel.addToQueue(track) },
                            onStartRadio = {
                                val radioQueue = libraryViewModel.buildSongRadio(track)
                                if (radioQueue.isNotEmpty()) {
                                    playerViewModel.playQueue(radioQueue, 0)
                                }
                            },
                            onAddToPlaylist = { onRequestAddToPlaylist(track) },
                            onTrackInfo = { onShowTrackInfo(track) }
                        )
                    }
                }
            }
        }

        // Section: Browse by Genre (borderless pill chips)
        if (parentGenres.isNotEmpty()) {
            item(key = "browse_genres") {
                Spacer(modifier = Modifier.height(26.dp))
                SectionHeader(title = strings.browseByGenre)
                Spacer(modifier = Modifier.height(10.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(parentGenres, key = { "genre_$it" }) { genre ->
                        BrowsePillChip(
                            label = genre,
                            onClick = { onNavigateToLibraryWithGenre(genre) }
                        )
                    }
                }
            }
        }

        // Section: Browse by Era (borderless pill chips)
        if (decades.isNotEmpty()) {
            item(key = "browse_decades") {
                Spacer(modifier = Modifier.height(22.dp))
                SectionHeader(title = strings.browseByEra)
                Spacer(modifier = Modifier.height(10.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(decades, key = { "decade_$it" }) { decade ->
                        BrowsePillChip(
                            label = decade,
                            isMonospace = true,
                            onClick = { onNavigateToLibraryWithDecade(decade) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAccessIconTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    artBrush: Brush,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceElevated)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(artBrush),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = TabularMonoStyle.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickAccessTrackTile(
    track: TrackEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceElevated)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SoundScopeArtwork(
            coverUri = track.coverUriString,
            contentDescription = track.album,
            modifier = Modifier
                .size(56.dp)
                .fillMaxHeight(),
            cornerRadius = 0.dp,
            showBorder = false
        )

        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 12.5.sp,
                lineHeight = 16.sp
            ),
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)
        )
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    val colors = soundScopeColors()
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        color = colors.textPrimary,
        modifier = modifier.padding(horizontal = 20.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentTrackCard(
    track: TrackEntity,
    onClick: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onStartRadio: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onTrackInfo: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    var showMenu by remember { mutableStateOf(false) }
    val hasMenu = onPlayNext != null || onAddToQueue != null || onStartRadio != null ||
        onAddToPlaylist != null || onTrackInfo != null

    Column(
        modifier = modifier
            .width(148.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = if (hasMenu) {
                    { showMenu = true }
                } else null
            )
    ) {
        Box(
            modifier = Modifier.size(148.dp)
        ) {
            SoundScopeArtwork(
                coverUri = track.coverUriString,
                contentDescription = track.album,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp,
                showBorder = false
            )

            // Subtle bottom-right translucent play badge
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0x9E0A0908))
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = strings.play,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 17.sp
                    ),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (hasMenu) {
                Box {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable { showMenu = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier.background(colors.surfaceElevated)
                    ) {
                        if (onStartRadio != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = strings.startSongRadio,
                                        color = colors.primary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Radio,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onStartRadio()
                                }
                            )
                        }
                        if (onPlayNext != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = strings.playNext,
                                        color = colors.textPrimary,
                                        fontSize = 13.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.QueuePlayNext,
                                        contentDescription = null,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onPlayNext()
                                }
                            )
                        }
                        if (onAddToQueue != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = strings.addToQueue,
                                        color = colors.textPrimary,
                                        fontSize = 13.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = null,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onAddToQueue()
                                }
                            )
                        }
                        if (onAddToPlaylist != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = strings.addToPlaylist,
                                        color = colors.textPrimary,
                                        fontSize = 13.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                        contentDescription = null,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onAddToPlaylist()
                                }
                            )
                        }
                        if (onTrackInfo != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = strings.trackInfo,
                                        color = colors.textPrimary,
                                        fontSize = 13.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onTrackInfo()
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
fun TopArtistCard(
    artistGroup: ArtistGroup,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val countLabel = remember(artistGroup.totalPlays, artistGroup.tracks.size, strings) {
        if (artistGroup.totalPlays > 0) {
            "${artistGroup.totalPlays} ${strings.playsLabel}"
        } else {
            val count = artistGroup.tracks.size
            "$count ${if (count == 1) strings.trackSingular else strings.tracks.lowercase()}"
        }
    }

    Column(
        modifier = modifier
            .width(108.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SoundScopeArtwork(
            coverUri = artistGroup.coverUri,
            contentDescription = artistGroup.artist,
            modifier = Modifier
                .size(108.dp)
                .clip(CircleShape)
                .border(1.dp, colors.borderSubtle, CircleShape),
            cornerRadius = 54.dp,
            showBorder = false,
            fallbackIcon = Icons.Rounded.Person
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = artistGroup.artist,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(1.dp))

        Text(
            text = countLabel,
            style = TabularMonoStyle.copy(fontSize = 10.5.sp),
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun BrowsePillChip(
    label: String,
    onClick: () -> Unit,
    isMonospace: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = if (isMonospace) {
                TabularMonoStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            } else {
                MaterialTheme.typography.labelLarge
            },
            color = colors.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
fun SmartMixHomeCard(
    mix: SmartMix,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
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
        modifier = modifier
            .width(152.dp)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.size(152.dp)) {
            CollageArtwork(
                coverUris = coverUris,
                title = mix.name,
                accentColor = Color(mix.color1),
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp
            )

            // Subtle bottom-right translucent play badge
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0x9E0A0908))
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = strings.playAll,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = mix.name,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = mix.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "${mix.tracks.size} $unit · ${mix.badge}",
            style = TabularMonoStyle.copy(fontSize = 10.5.sp),
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

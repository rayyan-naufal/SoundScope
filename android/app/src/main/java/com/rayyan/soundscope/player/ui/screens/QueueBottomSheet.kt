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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.components.AnimatedEqualizerBars
import com.rayyan.soundscope.player.ui.components.SoundScopeArtwork
import com.rayyan.soundscope.player.ui.components.formatDuration
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.rememberAmbientColor
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val playerState by playerViewModel.playerState.collectAsState()
    val queue = playerState.queue
    val currentTrack = playerState.currentTrack
    val currentIndex = playerState.currentIndex

    val ambient by rememberAmbientColor(currentTrack?.coverUriString)

    val upNext = remember(queue, currentIndex) {
        if (currentIndex in queue.indices) {
            queue.subList(currentIndex + 1, queue.size)
        } else {
            queue
        }
    }
    val upNextDurationMs = remember(upNext) {
        upNext.sumOf { it.durationMs.coerceAtLeast(0L) }
    }
    val totalQueueDurationMs = remember(queue) {
        queue.sumOf { it.durationMs.coerceAtLeast(0L) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = modifier,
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
                .fillMaxHeight(0.80f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.queueTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary
                    )
                    if (queue.isNotEmpty()) {
                        Text(
                            text = "${queue.size} ${strings.tracks.lowercase()} · ${formatDuration(totalQueueDurationMs)}",
                            style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                            color = colors.textTertiary
                        )
                    }
                }

                if (queue.isNotEmpty()) {
                    TextButton(
                        onClick = { playerViewModel.clearQueue() },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = strings.clearQueue,
                            color = colors.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Autoplay Radio Toggle Row (borderless Obsidian elevated surface)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceElevated)
                    .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(14.dp))
                    .clickable {
                        playerViewModel.setAutoplayRadio(!playerState.autoplayRadioEnabled)
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radio,
                        contentDescription = null,
                        tint = if (playerState.autoplayRadioEnabled) colors.primary else colors.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = strings.autoplayRadio,
                        color = colors.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Switch(
                    checked = playerState.autoplayRadioEnabled,
                    onCheckedChange = { playerViewModel.setAutoplayRadio(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onPrimary,
                        checkedTrackColor = colors.primary,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = colors.bgActive,
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Now Playing Highlighted Card
            if (currentTrack != null) {
                Text(
                    text = strings.nowPlaying.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                NowPlayingQueueCard(
                    track = currentTrack,
                    isPlaying = playerState.isPlaying,
                    ambient = ambient
                )

                Spacer(modifier = Modifier.height(18.dp))
            }

            // Up Next Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.upNext.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary
                )

                if (upNext.isNotEmpty()) {
                    Text(
                        text = "${upNext.size} · ${formatDuration(upNextDurationMs)}",
                        style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                        color = colors.textTertiary
                    )
                }
            }

            if (upNext.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = strings.queueEmpty,
                            color = colors.textTertiary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(
                        items = upNext,
                        key = { index, item -> "${item.id}_$index" }
                    ) { index, track ->
                        val originalIndex = if (currentIndex in queue.indices) {
                            (currentIndex + 1) + index
                        } else {
                            index
                        }
                        val canMoveUp = index > 0
                        val canMoveDown = index < upNext.lastIndex

                        QueueItemRow(
                            track = track,
                            isNowPlaying = false,
                            canMoveUp = canMoveUp,
                            canMoveDown = canMoveDown,
                            onClick = {
                                playerViewModel.playQueue(queue, originalIndex)
                            },
                            onMoveUp = {
                                if (canMoveUp) {
                                    playerViewModel.reorderQueue(originalIndex, originalIndex - 1)
                                }
                            },
                            onMoveDown = {
                                if (canMoveDown) {
                                    playerViewModel.reorderQueue(originalIndex, originalIndex + 1)
                                }
                            },
                            onRemove = {
                                playerViewModel.removeFromQueue(originalIndex)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingQueueCard(
    track: TrackEntity,
    isPlaying: Boolean,
    ambient: Color
) {
    val colors = soundScopeColors()
    val highlightAlpha = if (colors.isLight) 0.14f else 0.20f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        ambient.copy(alpha = highlightAlpha),
                        colors.surfaceElevated
                    )
                )
            )
            .border(
                width = 0.75.dp,
                color = ambient.copy(alpha = if (colors.isLight) 0.24f else 0.30f),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SoundScopeArtwork(
            coverUri = track.coverUriString,
            contentDescription = track.title,
            cornerRadius = 8.dp,
            showBorder = true,
            modifier = Modifier.size(46.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = colors.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = track.artist,
                color = colors.textSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        AnimatedEqualizerBars(
            isPlaying = isPlaying,
            color = colors.primary,
            modifier = Modifier.size(18.dp)
        )

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = formatDuration(track.durationMs),
            style = TabularMonoStyle.copy(fontSize = 11.5.sp),
            color = colors.textSecondary
        )
    }
}

@Composable
fun QueueItemRow(
    track: TrackEntity,
    isNowPlaying: Boolean,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onClick: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onRemove: (() -> Unit)?
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isNowPlaying) colors.surfaceElevated else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SoundScopeArtwork(
            coverUri = track.coverUriString,
            contentDescription = track.title,
            cornerRadius = 8.dp,
            showBorder = true,
            modifier = Modifier.size(44.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isNowPlaying) colors.primary else colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = if (isNowPlaying) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = track.artist,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "·",
                    color = colors.textMuted,
                    fontSize = 11.sp
                )
                Text(
                    text = formatDuration(track.durationMs),
                    style = TabularMonoStyle.copy(fontSize = 11.sp),
                    color = colors.textTertiary
                )
            }
        }

        if (onMoveUp != null && onMoveDown != null) {
            IconButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = strings.moveUp,
                    tint = if (canMoveUp) colors.textSecondary else colors.textMuted.copy(alpha = 0.45f),
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = strings.moveDown,
                    tint = if (canMoveDown) colors.textSecondary else colors.textMuted.copy(alpha = 0.45f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        if (onRemove != null) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "${strings.removeFromQueue} ${track.title}",
                    tint = colors.textTertiary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

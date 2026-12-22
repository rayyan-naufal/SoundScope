package com.rayyan.soundscope.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.i18n.appStrings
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        modifier = modifier,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.border)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.queueTitle,
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                if (queue.isNotEmpty()) {
                    TextButton(onClick = { playerViewModel.clearQueue() }) {
                        Text(
                            text = strings.clearQueue,
                            color = colors.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Autoplay Radio toggle row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .clickable {
                        playerViewModel.setAutoplayRadio(!playerState.autoplayRadioEnabled)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = null,
                        tint = if (playerState.autoplayRadioEnabled) colors.primary else colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = strings.autoplayRadio,
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Switch(
                    checked = playerState.autoplayRadioEnabled,
                    onCheckedChange = { playerViewModel.setAutoplayRadio(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = if (colors.isLight) Color.White else Color(0xFF101114),
                        checkedTrackColor = colors.primary,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = colors.surfaceHighlight
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Now Playing Section
            if (currentTrack != null) {
                Text(
                    text = strings.nowPlaying,
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
                )

                QueueItemRow(
                    track = currentTrack,
                    isNowPlaying = true,
                    canMoveUp = false,
                    canMoveDown = false,
                    onClick = { },
                    onMoveUp = null,
                    onMoveDown = null,
                    onRemove = null
                )

                Spacer(modifier = Modifier.height(14.dp))
            }

            // Up Next Section
            val upNext = if (currentIndex in queue.indices) {
                queue.subList(currentIndex + 1, queue.size)
            } else {
                queue
            }

            Text(
                text = "${strings.upNext} (${upNext.size})",
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            if (upNext.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = strings.noTracksInPlaylist,
                        color = colors.textTertiary,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(upNext) { index, track ->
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
            .clip(RoundedCornerShape(8.dp))
            .background(if (isNowPlaying) colors.surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.surface),
            contentAlignment = Alignment.Center
        ) {
            if (track.coverUriString != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(track.coverUriString)
                        .crossfade(true)
                        .build(),
                    contentDescription = track.title,
                    modifier = Modifier.size(40.dp),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isNowPlaying) colors.primary else colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = if (isNowPlaying) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onMoveUp != null && onMoveDown != null) {
            IconButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = strings.moveUp,
                    tint = if (canMoveUp) colors.textSecondary else colors.textTertiary.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = strings.moveDown,
                    tint = if (canMoveDown) colors.textSecondary else colors.textTertiary.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (onRemove != null) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "${strings.delete} ${track.title}",
                    tint = colors.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

package com.rayyan.soundscope.player.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.theme.rememberAmbientColor
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import kotlin.math.abs

@Composable
fun MiniPlayer(
    track: TrackEntity,
    isPlaying: Boolean,
    progressMs: Long,
    durationMs: Long,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onLikeToggle: (Boolean) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {}
) {
    val colors = soundScopeColors()
    val ambientColor by rememberAmbientColor(track.coverUriString)
    val density = LocalDensity.current

    val progressFraction = if (durationMs > 0L) {
        (progressMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val currentOnNext by rememberUpdatedState(onSkipNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)

    val swipeThresholdPx = with(density) { 64.dp.toPx() }
    val maxNudgePx = with(density) { 96.dp.toPx() }

    var rawDragPx by remember(track.id) { mutableFloatStateOf(0f) }
    var isDragging by remember(track.id) { mutableStateOf(false) }

    val animatedOffsetPx by animateFloatAsState(
        targetValue = if (isDragging) {
            (rawDragPx * 0.45f).coerceIn(-maxNudgePx * 0.45f, maxNudgePx * 0.45f)
        } else {
            0f
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "miniPlayerSwipeNudge"
    )

    val swipeProgress = (abs(animatedOffsetPx) / (swipeThresholdPx * 0.45f)).coerceIn(0f, 1f)

    val cardShape = RoundedCornerShape(16.dp)
    val baseGlass = if (colors.isLight) colors.surface else colors.surfaceElevated
    val tintedSurface = lerp(baseGlass, ambientColor, if (colors.isLight) 0.08f else 0.10f)
    val tintedTail = lerp(baseGlass, ambientColor, if (colors.isLight) 0.03f else 0.04f)
    val backgroundBrush = Brush.horizontalGradient(
        colors = listOf(
            tintedSurface.copy(alpha = if (colors.isLight) 0.96f else 0.94f),
            tintedTail.copy(alpha = if (colors.isLight) 0.96f else 0.92f)
        )
    )
    val specularBorderBrush = Brush.verticalGradient(
        colors = listOf(
            ambientColor.copy(alpha = if (colors.isLight) 0.28f else 0.36f),
            colors.borderSubtle
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (colors.isLight) 8.dp else 14.dp,
                    shape = cardShape,
                    ambientColor = ambientColor.copy(alpha = if (colors.isLight) 0.20f else 0.34f),
                    spotColor = Color.Black.copy(alpha = if (colors.isLight) 0.16f else 0.58f)
                )
                .clip(cardShape)
                .background(backgroundBrush)
                .border(width = 1.dp, brush = specularBorderBrush, shape = cardShape)
                .pointerInput(track.id) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            rawDragPx = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            rawDragPx = 0f
                        },
                        onDragEnd = {
                            val totalDrag = rawDragPx
                            isDragging = false
                            rawDragPx = 0f
                            when {
                                totalDrag < -swipeThresholdPx -> currentOnNext()
                                totalDrag > swipeThresholdPx -> currentOnPrevious()
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            rawDragPx = (rawDragPx + dragAmount).coerceIn(-maxNudgePx, maxNudgePx)
                        }
                    )
                }
                .clickable(onClick = onExpand)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Artwork + Track info respond smoothly to horizontal swipe gesture
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            translationX = animatedOffsetPx
                            alpha = 1f - (swipeProgress * 0.22f)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SoundScopeArtwork(
                        coverUri = track.coverUriString,
                        contentDescription = track.album,
                        modifier = Modifier.size(44.dp),
                        cornerRadius = 10.dp,
                        showBorder = true
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = track.artist,
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Like heart toggle
                IconButton(
                    onClick = { onLikeToggle(!track.isLiked) },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (track.isLiked) {
                            "Remove ${track.title} from favorites"
                        } else {
                            "Add ${track.title} to favorites"
                        },
                        tint = if (track.isLiked) colors.rose else colors.textTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Sleek circular Play / Pause button
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause playback" else "Resume playback",
                            tint = colors.onPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }

            // Ultra-slim 2.dp rounded progress bar inset along the bottom edge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 3.dp)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(colors.borderDefault)
            ) {
                if (progressFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction)
                            .clip(CircleShape)
                            .background(colors.primary)
                    )
                }
            }
        }
    }
}

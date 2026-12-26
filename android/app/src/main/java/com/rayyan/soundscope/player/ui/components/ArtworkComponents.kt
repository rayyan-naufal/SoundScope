package com.rayyan.soundscope.player.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.rayyan.soundscope.player.ui.theme.SoundScopeTheme
import com.rayyan.soundscope.player.ui.theme.soundScopeColors

/**
 * Reusable Obsidian v3 album artwork container.
 * Uses Coil AsyncImage with crossfade, subtle hairline border, and a warm
 * vinyl-inspired Obsidian gradient fallback when [coverUri] is null, blank, or fails to load.
 */
@Composable
fun SoundScopeArtwork(
    coverUri: String?,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    showBorder: Boolean = true,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote
) {
    val colors = soundScopeColors()
    val context = LocalContext.current
    val shape = RoundedCornerShape(cornerRadius)
    val sanitizedUri = remember(coverUri) { coverUri?.trim()?.takeIf { it.isNotEmpty() } }
    var loadFailed by remember(sanitizedUri) { mutableStateOf(false) }

    val fallbackBrush = remember(colors.isLight, colors.surfaceElevated, colors.surface, colors.bgApp, colors.primary) {
        if (colors.isLight) {
            Brush.linearGradient(
                colors = listOf(
                    colors.surfaceElevated,
                    colors.surfaceHighlight,
                    colors.bgApp
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    colors.surfaceHighlight,
                    colors.surfaceElevated,
                    colors.bgApp
                )
            )
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(fallbackBrush),
        contentAlignment = Alignment.Center
    ) {
        // Warm subtle vinyl groove & icon backdrop (visible when cover is absent, loading, or errored)
        if (sanitizedUri == null || loadFailed) {
            ArtworkFallbackCanvas(
                accent = colors.primary,
                ringColor = colors.borderDefault,
                iconTint = colors.textTertiary,
                fallbackIcon = fallbackIcon
            )
        }

        if (sanitizedUri != null && !loadFailed) {
            val imageRequest = remember(sanitizedUri, context) {
                ImageRequest.Builder(context)
                    .data(sanitizedUri)
                    .crossfade(220)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (showBorder) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(width = 0.75.dp, color = colors.borderSubtle, shape = shape)
            )
        }
    }
}

@Composable
private fun ArtworkFallbackCanvas(
    accent: Color,
    ringColor: Color,
    iconTint: Color,
    fallbackIcon: ImageVector
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val minDim = if (maxWidth < maxHeight) maxWidth else maxHeight
        val iconSize = (minDim * 0.40f).coerceIn(16.dp, 48.dp)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f

            // Subtle warm amber ambient glow at top-left
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.28f, size.height * 0.25f),
                    radius = radius * 1.35f
                ),
                radius = radius * 1.4f,
                center = center
            )

            // Faint vinyl concentric groove rings
            if (radius > 24f) {
                drawCircle(
                    color = ringColor.copy(alpha = 0.45f),
                    radius = radius * 0.72f,
                    center = center,
                    style = Stroke(width = 1f)
                )
                drawCircle(
                    color = ringColor.copy(alpha = 0.25f),
                    radius = radius * 0.50f,
                    center = center,
                    style = Stroke(width = 1f)
                )
            }
        }

        Icon(
            imageVector = fallbackIcon,
            contentDescription = null,
            tint = iconTint.copy(alpha = 0.85f),
            modifier = Modifier
                .width(iconSize)
                .height(iconSize)
        )
    }
}

/**
 * Editorial mosaic album artwork for Smart Mixes and Playlists.
 * - 4+ unique covers: crisp 2x2 mosaic with 1.dp seam in [bgApp]
 * - 3 unique covers: editorial 1-left + 2-right mosaic
 * - 2 unique covers: 2-panel side-by-side split
 * - 1 unique cover: full-bleed single cover
 * - 0 covers: Obsidian radial tinted gradient with crisp editorial monogram
 */
@Composable
fun CollageArtwork(
    coverUris: List<String?>,
    title: String = "",
    accentColor: Color = SoundScopeTheme.extendedColors.primary,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp
) {
    val colors = soundScopeColors()
    val shape = RoundedCornerShape(cornerRadius)
    val uniqueUris = remember(coverUris) {
        coverUris
            .mapNotNull { it?.trim()?.takeIf { uri -> uri.isNotEmpty() } }
            .distinct()
            .take(4)
    }
    val seamGap = 1.dp

    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.bgApp),
        contentAlignment = Alignment.Center
    ) {
        when (uniqueUris.size) {
            0 -> {
                MonogramFallbackCover(
                    title = title,
                    accentColor = accentColor
                )
            }

            1 -> {
                SoundScopeArtwork(
                    coverUri = uniqueUris[0],
                    contentDescription = title.ifBlank { null },
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showBorder = false
                )
            }

            2 -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(seamGap)
                ) {
                    SoundScopeArtwork(
                        coverUri = uniqueUris[0],
                        contentDescription = null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        cornerRadius = 0.dp,
                        showBorder = false
                    )
                    SoundScopeArtwork(
                        coverUri = uniqueUris[1],
                        contentDescription = null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        cornerRadius = 0.dp,
                        showBorder = false
                    )
                }
            }

            3 -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(seamGap)
                ) {
                    SoundScopeArtwork(
                        coverUri = uniqueUris[0],
                        contentDescription = null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        cornerRadius = 0.dp,
                        showBorder = false
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(seamGap)
                    ) {
                        SoundScopeArtwork(
                            coverUri = uniqueUris[1],
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            cornerRadius = 0.dp,
                            showBorder = false
                        )
                        SoundScopeArtwork(
                            coverUri = uniqueUris[2],
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            cornerRadius = 0.dp,
                            showBorder = false
                        )
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(seamGap)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(seamGap)
                    ) {
                        SoundScopeArtwork(
                            coverUri = uniqueUris[0],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false
                        )
                        SoundScopeArtwork(
                            coverUri = uniqueUris[1],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(seamGap)
                    ) {
                        SoundScopeArtwork(
                            coverUri = uniqueUris[2],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false
                        )
                        SoundScopeArtwork(
                            coverUri = uniqueUris[3],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false
                        )
                    }
                }
            }
        }

        // Crisp outer hairline unifying mosaic edges
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(width = 0.75.dp, color = colors.borderSubtle, shape = shape)
        )
    }
}

@Composable
private fun MonogramFallbackCover(
    title: String,
    accentColor: Color
) {
    val colors = soundScopeColors()
    val monogram = remember(title) { extractEditorialMonogram(title) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (colors.isLight) colors.surfaceElevated else colors.surface),
        contentAlignment = Alignment.Center
    ) {
        val minDim = if (maxWidth < maxHeight) maxWidth else maxHeight
        val fontSizeSp = (minDim.value * 0.30f).coerceIn(14f, 44f).sp
        val iconSize = (minDim * 0.36f).coerceIn(18.dp, 42.dp)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val topAlpha = if (colors.isLight) 0.24f else 0.34f
            val midAlpha = if (colors.isLight) 0.08f else 0.12f

            // Editorial radial bloom from upper-left
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = topAlpha),
                        accentColor.copy(alpha = midAlpha),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.22f, size.height * 0.18f),
                    radius = size.maxDimension * 1.15f
                )
            )

            // Secondary subtle bottom-right warmth
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = midAlpha * 0.7f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.88f),
                    radius = size.maxDimension * 0.8f
                )
            )

            // Delicate concentric vinyl ring
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.38f
            if (radius > 16f) {
                drawCircle(
                    color = accentColor.copy(alpha = if (colors.isLight) 0.18f else 0.20f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 1.2f)
                )
            }
        }

        if (monogram.isNotEmpty()) {
            Text(
                text = monogram,
                color = if (colors.isLight) colors.textPrimary else colors.textPrimary.copy(alpha = 0.92f),
                fontSize = fontSizeSp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.03).em,
                maxLines = 1
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = accentColor.copy(alpha = 0.85f),
                modifier = Modifier
                    .width(iconSize)
                    .height(iconSize)
            )
        }
    }
}

private fun extractEditorialMonogram(title: String): String {
    val words = title
        .trim()
        .split(Regex("[\\s\\-_·/|]+"))
        .map { word -> word.filter { it.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }

    return when {
        words.isEmpty() -> ""
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words[0].first()}${words[1].first()}".uppercase()
    }
}

/**
 * 3 slim animated vertical equalizer bars indicating active playback.
 * Uses staggered infinite oscillation while [isPlaying] is true and settles
 * gracefully to calm low bars when paused (avoiding unnecessary background animation).
 */
@Composable
fun AnimatedEqualizerBars(
    isPlaying: Boolean,
    color: Color = SoundScopeTheme.extendedColors.primary,
    modifier: Modifier = Modifier
) {
    val bar1Fraction: Float
    val bar2Fraction: Float
    val bar3Fraction: Float

    if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eqBars")
        val f1 by transition.animateFloat(
            initialValue = 0.24f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 440, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eqBar1"
        )
        val f2 by transition.animateFloat(
            initialValue = 0.96f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 590, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eqBar2"
        )
        val f3 by transition.animateFloat(
            initialValue = 0.34f,
            targetValue = 0.84f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 510, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eqBar3"
        )
        bar1Fraction = f1
        bar2Fraction = f2
        bar3Fraction = f3
    } else {
        val calm1 by animateFloatAsState(
            targetValue = 0.32f,
            animationSpec = tween(durationMillis = 240),
            label = "eqCalm1"
        )
        val calm2 by animateFloatAsState(
            targetValue = 0.50f,
            animationSpec = tween(durationMillis = 240),
            label = "eqCalm2"
        )
        val calm3 by animateFloatAsState(
            targetValue = 0.26f,
            animationSpec = tween(durationMillis = 240),
            label = "eqCalm3"
        )
        bar1Fraction = calm1
        bar2Fraction = calm2
        bar3Fraction = calm3
    }

    Canvas(
        modifier = modifier.defaultMinSize(minWidth = 16.dp, minHeight = 14.dp)
    ) {
        val barCount = 3
        val gap = (size.width * 0.16f).coerceAtLeast(1.5.dp.toPx())
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val fractions = floatArrayOf(bar1Fraction, bar2Fraction, bar3Fraction)

        for (i in 0 until barCount) {
            val h = (size.height * fractions[i]).coerceAtLeast(barWidth)
            val left = i * (barWidth + gap)
            val top = size.height - h
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, h),
                cornerRadius = corner
            )
        }
    }
}

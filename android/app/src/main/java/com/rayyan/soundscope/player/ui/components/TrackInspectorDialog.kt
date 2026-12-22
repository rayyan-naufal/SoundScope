package com.rayyan.soundscope.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrackInspectorDialog(
    track: TrackEntity,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onStartRadio: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val lastPlayedFormatted = remember(track.lastPlayedAt, strings.never) {
        val ts = track.lastPlayedAt
        if (ts == null || ts <= 0L) {
            strings.never
        } else {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
        }
    }

    val yearDecade = buildString {
        if (track.releaseYear != null && track.releaseYear > 0) append(track.releaseYear)
        if (!track.decade.isNullOrBlank()) {
            if (isNotEmpty()) append(" / ")
            append(track.decade)
        }
        if (isEmpty()) append("—")
    }

    val genreHierarchy = buildList {
        if (!track.parentGenre.isNullOrBlank()) add(track.parentGenre)
        if (!track.genre.isNullOrBlank()) add(track.genre)
        if (!track.subGenre.isNullOrBlank()) add(track.subGenre)
    }.distinct().joinToString(" / ").ifBlank { "—" }

    val stylesText = track.stylesList().joinToString(", ").ifBlank { "—" }
    val moodText = track.moodList().joinToString(", ").ifBlank { "—" }
    val tagsText = track.tagsList().joinToString(", ").ifBlank { "—" }
    val tempoText = track.tempo?.takeIf { it.isNotBlank() } ?: "—"
    val bitrateText = if (track.bitrate > 0) "${track.bitrate} kbps" else "—"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surface),
                    contentAlignment = Alignment.Center
                ) {
                    if (track.coverUriString != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(track.coverUriString)
                                .crossfade(true)
                                .build(),
                            contentDescription = track.album,
                            modifier = Modifier.size(56.dp),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (track.album.isNotBlank()) {
                        Text(
                            text = track.album,
                            color = colors.textTertiary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Quick Action Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InspectorActionChip(
                        icon = Icons.Default.PlayArrow,
                        label = "Play",
                        isPrimary = true,
                        onClick = {
                            onPlay()
                            onDismiss()
                        }
                    )
                    if (onStartRadio != null) {
                        InspectorActionChip(
                            icon = Icons.Default.Radio,
                            label = strings.startSongRadio,
                            onClick = {
                                onStartRadio()
                                onDismiss()
                            }
                        )
                    }
                    if (onAddToPlaylist != null) {
                        InspectorActionChip(
                            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                            label = strings.addToPlaylist,
                            onClick = {
                                onAddToPlaylist()
                                onDismiss()
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
                Spacer(modifier = Modifier.height(10.dp))

                // Metadata Table
                InspectorRow(label = "${strings.inspectorYear} / ${strings.inspectorDecade}", value = yearDecade)
                InspectorRow(label = strings.inspectorGenre, value = genreHierarchy)
                InspectorRow(label = strings.inspectorStyles, value = stylesText)
                InspectorRow(label = strings.inspectorMood, value = moodText)
                InspectorRow(label = strings.inspectorTempo, value = tempoText)
                InspectorRow(label = strings.inspectorTags, value = tagsText)

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = colors.border.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(8.dp))

                InspectorRow(label = strings.inspectorDuration, value = formatDuration(track.durationMs))
                InspectorRow(label = strings.inspectorBitrate, value = bitrateText)
                InspectorRow(label = strings.inspectorPlayCount, value = track.playCount.toString())
                InspectorRow(label = strings.inspectorLastPlayed, value = lastPlayedFormatted)
                InspectorRow(label = strings.inspectorLyrics, value = if (track.hasLyrics) strings.yes else strings.no)
                InspectorRow(label = strings.inspectorAiTagged, value = if (track.isAiTagged) strings.yes else strings.no)

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = colors.border.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(8.dp))

                InspectorRow(label = "File Name", value = track.fileName.ifBlank { "—" })
                InspectorRow(label = strings.inspectorFilePath, value = track.filePath.ifBlank { "—" })
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close, color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun InspectorActionChip(
    icon: ImageVector,
    label: String,
    isPrimary: Boolean = false,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    val bg = if (isPrimary) colors.primary else colors.surface
    val fg = if (isPrimary) (if (colors.isLight) Color.White else Color(0xFF101114)) else colors.textPrimary
    val border = if (isPrimary) colors.primary else colors.border

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun InspectorRow(
    label: String,
    value: String
) {
    val colors = soundScopeColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = colors.textTertiary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = colors.textPrimary,
            fontSize = 12.sp
        )
    }
}

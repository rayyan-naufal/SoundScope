package com.rayyan.soundscope.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class TaxonomyPill(
    val category: String,
    val value: String,
    val accent: Color? = null
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackInspectorDialog(
    track: TrackEntity,
    onDismiss: () -> Unit,
    onPlay: (() -> Unit)? = null,
    onStartRadio: (() -> Unit)? = null,
    onSongRadio: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val effectiveRadio = onSongRadio ?: onStartRadio

    var copiedPath by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(copiedPath) {
        if (copiedPath) {
            delay(1800)
            copiedPath = false
        }
    }

    val lastPlayedFormatted = remember(track.lastPlayedAt, strings.never) {
        val ts = track.lastPlayedAt
        if (ts == null || ts <= 0L) {
            strings.never
        } else {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
        }
    }

    val taxonomyPills = remember(track, strings, colors) {
        buildList {
            track.parentGenre?.trim()?.takeIf { it.isNotEmpty() }?.let {
                add(TaxonomyPill(strings.parentGenre, it, colors.primary))
            }
            track.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { g ->
                if (none { it.value.equals(g, ignoreCase = true) }) {
                    add(TaxonomyPill(strings.genre, g, colors.primary))
                }
            }
            track.stylesList().forEach { style ->
                if (none { it.value.equals(style, ignoreCase = true) }) {
                    add(TaxonomyPill(strings.styles, style))
                }
            }
            track.moodList().forEach { mood ->
                add(TaxonomyPill(strings.mood, mood, colors.aiAccent))
            }
            track.tempo?.trim()?.takeIf { it.isNotEmpty() }?.let {
                add(TaxonomyPill(strings.tempo, it, colors.success))
            }
            track.decade?.trim()?.takeIf { it.isNotEmpty() }?.let {
                add(TaxonomyPill(strings.decade, it))
            }
            track.tagsList().forEach { tag ->
                if (none { it.value.equals(tag, ignoreCase = true) }) {
                    add(TaxonomyPill(strings.tags, tag))
                }
            }
        }
    }

    val bitrateLabel = track.audioSpecBadge() ?: "—"
    val yearLabel = track.releaseYear?.takeIf { it > 0 }?.toString() ?: "—"
    val filePathDisplay = track.filePath.ifBlank { track.fileName.ifBlank { "—" } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        scrimColor = colors.bgScrim,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(colors.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 20.dp)
                .navigationBarsPadding()
        ) {
            // Header: 64.dp Artwork + Title / Artist / Album
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SoundScopeArtwork(
                    coverUri = track.coverUriString,
                    contentDescription = track.album,
                    modifier = Modifier.size(64.dp),
                    cornerRadius = 12.dp,
                    showBorder = true
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = track.artist,
                        color = colors.textSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (track.album.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = track.album,
                            color = colors.textTertiary,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Quick Action Pill Row (shown when any action callback is provided)
            if (onPlay != null || effectiveRadio != null || onAddToPlaylist != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onPlay != null) {
                        InspectorActionPill(
                            icon = Icons.Rounded.PlayArrow,
                            label = strings.play,
                            isPrimary = true,
                            onClick = {
                                onPlay()
                                onDismiss()
                            }
                        )
                    }
                    if (effectiveRadio != null) {
                        InspectorActionPill(
                            icon = Icons.Rounded.Radio,
                            label = strings.songRadio,
                            onClick = {
                                effectiveRadio()
                                onDismiss()
                            }
                        )
                    }
                    if (onAddToPlaylist != null) {
                        InspectorActionPill(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            label = strings.addToPlaylist,
                            onClick = {
                                onAddToPlaylist()
                                onDismiss()
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = colors.borderSubtle, thickness = 1.dp)
            Spacer(modifier = Modifier.height(16.dp))

            // Section 1: Tags & Taxonomy
            InspectorSectionEyebrow(text = strings.taxonomy)
            Spacer(modifier = Modifier.height(10.dp))

            if (taxonomyPills.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = strings.noTagsAvailable,
                        color = colors.textTertiary,
                        fontSize = 12.5.sp
                    )
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    taxonomyPills.forEach { pill ->
                        TaxonomyPillChip(pill = pill)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Section 2: Technical Audio Specs (2-column tabular monospace grid)
            InspectorSectionEyebrow(text = strings.audioSpecs)
            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioSpecCell(
                        label = strings.duration,
                        value = formatDuration(track.durationMs),
                        modifier = Modifier.weight(1f)
                    )
                    AudioSpecCell(
                        label = strings.bitrate,
                        value = bitrateLabel,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioSpecCell(
                        label = strings.year,
                        value = yearLabel,
                        modifier = Modifier.weight(1f)
                    )
                    AudioSpecCell(
                        label = strings.playCount,
                        value = track.playCount.toString(),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioSpecCell(
                        label = strings.inspectorLyrics,
                        value = if (track.hasLyrics) strings.yes else strings.no,
                        valueColor = if (track.hasLyrics) colors.success else colors.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    AudioSpecCell(
                        label = strings.aiTagged,
                        value = if (track.isAiTagged) strings.yes else strings.no,
                        valueColor = if (track.isAiTagged) colors.aiAccent else colors.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (track.lastPlayedAt != null && track.lastPlayedAt > 0L) {
                    AudioSpecCell(
                        label = strings.inspectorLastPlayed,
                        value = lastPlayedFormatted,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Section 3: Compact Selectable & Copyable File Path
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                InspectorSectionEyebrow(text = strings.filePath)
                if (filePathDisplay != "—") {
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(filePathDisplay))
                            copiedPath = true
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (copiedPath) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy file path",
                            tint = if (copiedPath) colors.success else colors.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceElevated)
                    .border(0.75.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                SelectionContainer {
                    Text(
                        text = filePathDisplay,
                        style = TabularMonoStyle,
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun InspectorSectionEyebrow(text: String) {
    val colors = soundScopeColors()
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelSmall,
        color = colors.textTertiary
    )
}

@Composable
private fun InspectorActionPill(
    icon: ImageVector,
    label: String,
    isPrimary: Boolean = false,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    val shape = RoundedCornerShape(999.dp)
    val bg = if (isPrimary) colors.primary else colors.surfaceElevated
    val fg = if (isPrimary) colors.onPrimary else colors.textPrimary

    Row(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .then(
                if (isPrimary) Modifier else Modifier.border(0.75.dp, colors.borderSubtle, shape)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun TaxonomyPillChip(pill: TaxonomyPill) {
    val colors = soundScopeColors()
    val shape = RoundedCornerShape(999.dp)

    Row(
        modifier = Modifier
            .clip(shape)
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.borderSubtle, shape)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (pill.accent != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(pill.accent)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = pill.category,
            color = colors.textTertiary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = pill.value,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AudioSpecCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color? = null
) {
    val colors = soundScopeColors()
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.borderSubtle, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = colors.textTertiary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            style = TabularMonoStyle,
            color = valueColor ?: colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

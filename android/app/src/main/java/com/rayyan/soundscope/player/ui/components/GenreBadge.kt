package com.rayyan.soundscope.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.taxonomy.GenreTaxonomy
import com.rayyan.soundscope.player.ui.theme.ColorAi
import com.rayyan.soundscope.player.ui.theme.ColorAiDim
import com.rayyan.soundscope.player.ui.theme.TempoFastColor
import com.rayyan.soundscope.player.ui.theme.TempoFastDim
import com.rayyan.soundscope.player.ui.theme.TempoMidColor
import com.rayyan.soundscope.player.ui.theme.TempoMidDim
import com.rayyan.soundscope.player.ui.theme.TempoSlowColor
import com.rayyan.soundscope.player.ui.theme.TempoSlowDim
import com.rayyan.soundscope.player.ui.theme.TempoVeryFastColor
import com.rayyan.soundscope.player.ui.theme.TempoVeryFastDim
import com.rayyan.soundscope.player.ui.theme.soundScopeColors

@Composable
fun GenreBadge(
    text: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    textColor: Color? = null,
    onClick: (() -> Unit)? = null
) {
    val colors = soundScopeColors()
    val shape = RoundedCornerShape(999.dp)
    val resolvedBg = backgroundColor ?: colors.surfaceElevated
    val resolvedBorder = borderColor ?: colors.borderSubtle
    val resolvedText = textColor ?: colors.textSecondary

    Box(
        modifier = modifier
            .clip(shape)
            .background(resolvedBg)
            .border(0.75.dp, resolvedBorder, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = resolvedText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun TempoBadge(
    tempo: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val colors = soundScopeColors()
    val (bg, border, text) = when {
        GenreTaxonomy.matchTempo(tempo, "Very Fast") -> Triple(
            TempoVeryFastDim,
            TempoVeryFastColor.copy(alpha = 0.22f),
            if (colors.isLight) Color(0xFFDC2626) else TempoVeryFastColor
        )
        GenreTaxonomy.matchTempo(tempo, "Fast") -> Triple(
            TempoFastDim,
            TempoFastColor.copy(alpha = 0.22f),
            if (colors.isLight) Color(0xFFD97706) else TempoFastColor
        )
        GenreTaxonomy.matchTempo(tempo, "Mid-tempo") -> Triple(
            TempoMidDim,
            TempoMidColor.copy(alpha = 0.22f),
            if (colors.isLight) Color(0xFF059669) else TempoMidColor
        )
        GenreTaxonomy.matchTempo(tempo, "Slow") -> Triple(
            TempoSlowDim,
            TempoSlowColor.copy(alpha = 0.22f),
            if (colors.isLight) Color(0xFF0284C7) else TempoSlowColor
        )
        else -> Triple(
            colors.surfaceElevated,
            colors.borderSubtle,
            colors.textSecondary
        )
    }

    GenreBadge(
        text = tempo,
        modifier = modifier,
        backgroundColor = bg,
        borderColor = border,
        textColor = text,
        onClick = onClick
    )
}

@Composable
fun MoodBadge(
    mood: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val colors = soundScopeColors()
    GenreBadge(
        text = mood,
        modifier = modifier,
        backgroundColor = ColorAiDim,
        borderColor = ColorAi.copy(alpha = 0.22f),
        textColor = if (colors.isLight) Color(0xFF4F46E5) else ColorAi,
        onClick = onClick
    )
}

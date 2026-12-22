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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.taxonomy.GenreTaxonomy
import com.rayyan.soundscope.player.ui.theme.TempoFastBorder
import com.rayyan.soundscope.player.ui.theme.TempoFastColor
import com.rayyan.soundscope.player.ui.theme.TempoFastDim
import com.rayyan.soundscope.player.ui.theme.TempoMidBorder
import com.rayyan.soundscope.player.ui.theme.TempoMidColor
import com.rayyan.soundscope.player.ui.theme.TempoMidDim
import com.rayyan.soundscope.player.ui.theme.TempoSlowBorder
import com.rayyan.soundscope.player.ui.theme.TempoSlowColor
import com.rayyan.soundscope.player.ui.theme.TempoSlowDim
import com.rayyan.soundscope.player.ui.theme.TempoVeryFastBorder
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
    val resolvedBg = backgroundColor ?: if (colors.isLight) Color(0x0D000000) else Color(0x0FFFFFFF)
    val resolvedBorder = borderColor ?: if (colors.isLight) Color(0x1F000000) else Color(0x1AFFFFFF)
    val resolvedText = textColor ?: colors.textSecondary
    val clickModifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier

    Box(
        modifier = clickModifier
            .background(resolvedBg, RoundedCornerShape(4.dp))
            .border(1.dp, resolvedBorder, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = resolvedText,
            fontSize = 10.sp,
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
    val (label, bg, border, text) = when {
        GenreTaxonomy.matchTempo(tempo, "Very Fast") -> Quadruple(
            "🔥 $tempo",
            TempoVeryFastDim,
            TempoVeryFastBorder,
            if (colors.isLight) Color(0xFFDC2626) else TempoVeryFastColor
        )
        GenreTaxonomy.matchTempo(tempo, "Fast") -> Quadruple(
            "⚡ $tempo",
            TempoFastDim,
            TempoFastBorder,
            if (colors.isLight) Color(0xFFD97706) else TempoFastColor
        )
        GenreTaxonomy.matchTempo(tempo, "Mid-tempo") -> Quadruple(
            "🚶 $tempo",
            TempoMidDim,
            TempoMidBorder,
            if (colors.isLight) Color(0xFF059669) else TempoMidColor
        )
        GenreTaxonomy.matchTempo(tempo, "Slow") -> Quadruple(
            "🐢 $tempo",
            TempoSlowDim,
            TempoSlowBorder,
            if (colors.isLight) Color(0xFF0284C7) else TempoSlowColor
        )
        else -> Quadruple(
            tempo,
            if (colors.isLight) Color(0x0D000000) else Color(0x0FFFFFFF),
            if (colors.isLight) Color(0x1F000000) else Color(0x1AFFFFFF),
            colors.textSecondary
        )
    }

    GenreBadge(
        text = label,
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
        text = "✨ $mood",
        modifier = modifier,
        backgroundColor = Color(0x26A855F7),
        borderColor = Color(0x59A855F7),
        textColor = if (colors.isLight) Color(0xFF7E22CE) else Color(0xFFD8B4FE),
        onClick = onClick
    )
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

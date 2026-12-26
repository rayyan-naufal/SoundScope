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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.ui.theme.soundScopeColors

val RADIO_MODE_OPTIONS = listOf(
    "cohesive" to "Cohesive",
    "balanced" to "Balanced",
    "cross-genre" to "Cross-Genre"
)

val RADIO_ERA_OPTIONS = listOf(
    "auto" to "Auto",
    "strict" to "Strict",
    "all" to "All Eras"
)

@Composable
fun RadioTuningControls(
    radioMode: String,
    radioEraMode: String,
    onSelectMode: (String) -> Unit,
    onSelectEra: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "MATCH MODE",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textTertiary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RADIO_MODE_OPTIONS.forEach { (key, label) ->
                CompactChoiceChip(
                    label = label,
                    selected = radioMode == key,
                    onClick = { onSelectMode(key) }
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "ERA RULE",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textTertiary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RADIO_ERA_OPTIONS.forEach { (key, label) ->
                CompactChoiceChip(
                    label = label,
                    selected = radioEraMode == key,
                    onClick = { onSelectEra(key) }
                )
            }
        }
    }
}

@Composable
fun CompactChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val shape = RoundedCornerShape(999.dp)
    val bg = if (selected) colors.primary else colors.surfaceElevated
    val fg = if (selected) colors.onPrimary else colors.textPrimary

    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(
                if (selected) Modifier else Modifier.border(0.75.dp, colors.borderSubtle, shape)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

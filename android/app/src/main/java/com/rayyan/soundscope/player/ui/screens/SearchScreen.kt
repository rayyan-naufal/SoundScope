package com.rayyan.soundscope.player.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.i18n.AppStrings
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.ColorLiked
import com.rayyan.soundscope.player.ui.theme.TempoFastColor
import com.rayyan.soundscope.player.ui.theme.TempoMidColor
import com.rayyan.soundscope.player.ui.theme.TempoSlowColor
import com.rayyan.soundscope.player.ui.theme.TempoVeryFastColor
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SortOrder
import com.rayyan.soundscope.player.ui.viewmodel.TrackSortBy

private enum class FilterSheetType {
    DECADE,
    PARENT_GENRE,
    GENRE,
    SUBGENRE,
    MOOD,
    TEMPO
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onOpenSettings: () -> Unit = {},
    onRequestAddToPlaylist: (TrackEntity) -> Unit = {},
    onShowTrackInfo: (TrackEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    val strings = appStrings()

    val searchQuery by libraryViewModel.searchQuery.collectAsState()
    val searchResults by libraryViewModel.tracks.collectAsState()
    val filterOptions by libraryViewModel.filterOptions.collectAsState()
    val filteredDurationMs by libraryViewModel.filteredDurationMs.collectAsState()

    val selectedDecade by libraryViewModel.selectedDecade.collectAsState()
    val selectedParentGenre by libraryViewModel.selectedParentGenre.collectAsState()
    val selectedGenre by libraryViewModel.selectedGenre.collectAsState()
    val selectedSubGenre by libraryViewModel.selectedSubGenre.collectAsState()
    val selectedMood by libraryViewModel.selectedMood.collectAsState()
    val selectedTempo by libraryViewModel.selectedTempo.collectAsState()
    val isLikedOnly by libraryViewModel.isLikedOnly.collectAsState()

    val sortBy by libraryViewModel.sortBy.collectAsState()
    val sortOrder by libraryViewModel.sortOrder.collectAsState()

    val playerState by playerViewModel.playerState.collectAsState()

    var activeSheet by remember { mutableStateOf<FilterSheetType?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // --- 1. Top Header ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.searchTitle,
                    color = colors.textPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (filterOptions.activeFilterCount > 0)
                        "${filterOptions.activeFilterCount} • ${searchResults.size} ${strings.tracks.lowercase()}"
                    else
                        strings.searchPlaceholder,
                    color = colors.textTertiary,
                    fontSize = 11.sp
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (filterOptions.activeFilterCount > 0) {
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(colors.primary.copy(alpha = 0.14f))
                            .border(1.dp, colors.primary.copy(alpha = 0.4f), RoundedCornerShape(15.dp))
                            .clickable { libraryViewModel.clearAllFilters() }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = strings.reset,
                            tint = colors.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${strings.reset} (${filterOptions.activeFilterCount})",
                            color = colors.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = strings.navSettings,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // --- 2. Search Text Input ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceElevated)
                .border(1.dp, colors.border.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = strings.searchTitle,
                    tint = if (searchQuery.isNotEmpty()) colors.primary else colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))

                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = strings.searchPlaceholder,
                            color = colors.textTertiary,
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { libraryViewModel.setSearchQuery(it) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { libraryViewModel.setSearchQuery("") },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = strings.close,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // --- 3. Cascading Taxonomy Filter Selectors (Decade, Parent Genre, Genre, Subgenre, Mood, Tempo) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 4.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchFilterChip(
                icon = "📅",
                label = strings.filterDecade,
                selectedValue = selectedDecade,
                count = if (selectedDecade != null) filterOptions.decadeCounts[selectedDecade] else null,
                onClick = { activeSheet = FilterSheetType.DECADE },
                onClear = { libraryViewModel.setDecadeFilter(null) }
            )

            SearchFilterChip(
                icon = "🏷️",
                label = strings.filterParentGenre,
                selectedValue = selectedParentGenre,
                count = if (selectedParentGenre != null) filterOptions.parentCounts[selectedParentGenre] else null,
                onClick = { activeSheet = FilterSheetType.PARENT_GENRE },
                onClear = { libraryViewModel.setParentGenreFilter(null) }
            )

            SearchFilterChip(
                icon = "🎸",
                label = strings.filterGenre,
                selectedValue = selectedGenre,
                count = if (selectedGenre != null) filterOptions.genreCounts[selectedGenre] else null,
                onClick = { activeSheet = FilterSheetType.GENRE },
                onClear = { libraryViewModel.setGenreFilter(null) }
            )

            SearchFilterChip(
                icon = "🎛️",
                label = strings.filterSubGenre,
                selectedValue = selectedSubGenre,
                count = if (selectedSubGenre != null) filterOptions.subGenreCounts[selectedSubGenre] else null,
                onClick = { activeSheet = FilterSheetType.SUBGENRE },
                onClear = { libraryViewModel.setSubGenreFilter(null) }
            )

            SearchFilterChip(
                icon = "🎭",
                label = strings.filterMood,
                selectedValue = selectedMood,
                count = if (selectedMood != null) filterOptions.moodCounts[selectedMood] else null,
                onClick = { activeSheet = FilterSheetType.MOOD },
                onClear = { libraryViewModel.setMoodFilter(null) }
            )

            SearchFilterChip(
                icon = "⚡",
                label = strings.filterTempo,
                selectedValue = selectedTempo,
                count = if (selectedTempo != null) filterOptions.tempoCounts[selectedTempo] else null,
                onClick = { activeSheet = FilterSheetType.TEMPO },
                onClear = { libraryViewModel.setTempoFilter(null) }
            )
        }

        // --- 4. Quick Pills Row (Liked + Tempo Quick Toggles) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuickSearchPill(
                isSelected = isLikedOnly,
                onClick = { libraryViewModel.setLikedOnlyFilter(!isLikedOnly) },
                activeColor = ColorLiked,
                activeBg = ColorLiked.copy(alpha = 0.2f)
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = strings.filterLiked,
                    tint = if (isLikedOnly) ColorLiked else colors.textTertiary,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = strings.filterLiked,
                    fontSize = 11.sp,
                    fontWeight = if (isLikedOnly) FontWeight.Bold else FontWeight.Normal,
                    color = if (isLikedOnly) ColorLiked else colors.textSecondary
                )
            }

            val slowCount = filterOptions.tempoCounts["Slow"] ?: 0
            if (slowCount > 0 || selectedTempo == "Slow") {
                QuickSearchPill(
                    isSelected = selectedTempo == "Slow",
                    onClick = { libraryViewModel.setTempoFilter(if (selectedTempo == "Slow") null else "Slow") },
                    activeColor = TempoSlowColor,
                    activeBg = TempoSlowColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "🐢 Slow ($slowCount)",
                        fontSize = 11.sp,
                        fontWeight = if (selectedTempo == "Slow") FontWeight.Bold else FontWeight.Normal,
                        color = if (selectedTempo == "Slow") TempoSlowColor else colors.textSecondary
                    )
                }
            }

            val midCount = filterOptions.tempoCounts["Mid-tempo"] ?: 0
            if (midCount > 0 || selectedTempo == "Mid-tempo") {
                QuickSearchPill(
                    isSelected = selectedTempo == "Mid-tempo",
                    onClick = { libraryViewModel.setTempoFilter(if (selectedTempo == "Mid-tempo") null else "Mid-tempo") },
                    activeColor = TempoMidColor,
                    activeBg = TempoMidColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "🚶 Mid ($midCount)",
                        fontSize = 11.sp,
                        fontWeight = if (selectedTempo == "Mid-tempo") FontWeight.Bold else FontWeight.Normal,
                        color = if (selectedTempo == "Mid-tempo") TempoMidColor else colors.textSecondary
                    )
                }
            }

            val fastCount = filterOptions.tempoCounts["Fast"] ?: 0
            if (fastCount > 0 || selectedTempo == "Fast") {
                QuickSearchPill(
                    isSelected = selectedTempo == "Fast",
                    onClick = { libraryViewModel.setTempoFilter(if (selectedTempo == "Fast") null else "Fast") },
                    activeColor = TempoFastColor,
                    activeBg = TempoFastColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "⚡ Fast ($fastCount)",
                        fontSize = 11.sp,
                        fontWeight = if (selectedTempo == "Fast") FontWeight.Bold else FontWeight.Normal,
                        color = if (selectedTempo == "Fast") TempoFastColor else colors.textSecondary
                    )
                }
            }

            val vfastCount = filterOptions.tempoCounts["Very Fast"] ?: 0
            if (vfastCount > 0 || selectedTempo == "Very Fast") {
                QuickSearchPill(
                    isSelected = selectedTempo == "Very Fast",
                    onClick = { libraryViewModel.setTempoFilter(if (selectedTempo == "Very Fast") null else "Very Fast") },
                    activeColor = TempoVeryFastColor,
                    activeBg = TempoVeryFastColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "🔥 V.Fast ($vfastCount)",
                        fontSize = 11.sp,
                        fontWeight = if (selectedTempo == "Very Fast") FontWeight.Bold else FontWeight.Normal,
                        color = if (selectedTempo == "Very Fast") TempoVeryFastColor else colors.textSecondary
                    )
                }
            }
        }

        // --- 5. Results Summary & Sort Row + Action Buttons ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${searchResults.size} ${strings.tracks.lowercase()} • ${formatDurationSummary(filteredDurationMs)}",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )

                // Sort control chip + Asc/Desc toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box {
                        Row(
                            modifier = Modifier
                                .height(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.surfaceElevated)
                                .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                                .clickable { showSortMenu = true }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = searchSortLabel(sortBy, strings),
                                color = colors.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = strings.sortBy,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            modifier = Modifier.background(colors.surfaceElevated)
                        ) {
                            TrackSortBy.entries.forEach { option ->
                                val isCurrentSort = sortBy == option
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = searchSortLabel(option, strings),
                                            color = if (isCurrentSort) colors.primary else colors.textPrimary,
                                            fontWeight = if (isCurrentSort) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = 13.sp
                                        )
                                    },
                                    trailingIcon = if (isCurrentSort) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        libraryViewModel.setSortBy(option)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { libraryViewModel.toggleSortOrder() },
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceElevated)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    ) {
                        Icon(
                            imageVector = if (sortOrder == SortOrder.ASC) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                            contentDescription = if (sortOrder == SortOrder.ASC) strings.sortAsc else strings.sortDesc,
                            tint = colors.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (searchResults.isNotEmpty()) {
                            playerViewModel.playQueue(searchResults, 0)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(strings.playAll, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        if (searchResults.isNotEmpty()) {
                            playerViewModel.playQueue(searchResults.shuffled(), 0)
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, colors.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = null,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(strings.shuffle, color = colors.textPrimary, fontSize = 11.sp)
                }
            }
        }

        // --- 6. Track Results List ---
        if (searchResults.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = strings.noMatchingTracks,
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (filterOptions.activeFilterCount > 0) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { libraryViewModel.clearAllFilters() },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary.copy(alpha = 0.14f)),
                            border = BorderStroke(1.dp, colors.primary),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(strings.clearAll, color = colors.primary, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(searchResults, key = { _, t -> t.id }) { index, track ->
                    val isCurrent = playerState.currentTrack?.id == track.id
                    TrackRowItem(
                        track = track,
                        isCurrentTrack = isCurrent,
                        isPlaying = isCurrent && playerState.isPlaying,
                        onClick = { playerViewModel.playQueue(searchResults, index) },
                        onLikeToggle = { isLiked -> libraryViewModel.toggleLike(track, isLiked) },
                        onPlayNext = { playerViewModel.playNext(track) },
                        onAddToQueue = { playerViewModel.addToQueue(track) },
                        onAddToPlaylist = { onRequestAddToPlaylist(track) },
                        onTrackInfo = { onShowTrackInfo(track) },
                        onStartRadio = {
                            val radioQueue = libraryViewModel.buildSongRadio(track)
                            if (radioQueue.isNotEmpty()) {
                                playerViewModel.playQueue(radioQueue, 0)
                            }
                        }
                    )
                }
            }
        }
    }

    // --- 7. Modal Bottom Sheet for Taxonomy Pickers ---
    activeSheet?.let { sheetType ->
        val (title, icon, items, counts, selectedValue, totalCount) = when (sheetType) {
            FilterSheetType.DECADE -> Sextuple(
                strings.filterDecade,
                "📅",
                filterOptions.availableDecades,
                filterOptions.decadeCounts,
                selectedDecade,
                filterOptions.totalBaseCount
            )
            FilterSheetType.PARENT_GENRE -> Sextuple(
                strings.filterParentGenre,
                "🏷️",
                filterOptions.availableParents,
                filterOptions.parentCounts,
                selectedParentGenre,
                filterOptions.totalBaseCount
            )
            FilterSheetType.GENRE -> Sextuple(
                strings.filterGenre,
                "🎸",
                filterOptions.availableGenres,
                filterOptions.genreCounts,
                selectedGenre,
                filterOptions.parentCounts[selectedParentGenre] ?: filterOptions.totalBaseCount
            )
            FilterSheetType.SUBGENRE -> Sextuple(
                strings.filterSubGenre,
                "🎛️",
                filterOptions.availableSubGenres,
                filterOptions.subGenreCounts,
                selectedSubGenre,
                filterOptions.genreCounts[selectedGenre] ?: filterOptions.totalBaseCount
            )
            FilterSheetType.MOOD -> Sextuple(
                strings.filterMood,
                "🎭",
                filterOptions.availableMoods,
                filterOptions.moodCounts,
                selectedMood,
                filterOptions.totalBaseCount
            )
            FilterSheetType.TEMPO -> Sextuple(
                strings.filterTempo,
                "⚡",
                filterOptions.availableTempos,
                filterOptions.tempoCounts,
                selectedTempo,
                filterOptions.subGenreCounts[selectedSubGenre] ?: filterOptions.totalBaseCount
            )
        }

        TaxonomyFilterBottomSheet(
            title = title,
            icon = icon,
            items = items,
            counts = counts,
            selectedValue = selectedValue,
            totalCount = totalCount,
            onDismiss = { activeSheet = null },
            onSelect = { selectedItem ->
                when (sheetType) {
                    FilterSheetType.DECADE -> libraryViewModel.setDecadeFilter(selectedItem)
                    FilterSheetType.PARENT_GENRE -> libraryViewModel.setParentGenreFilter(selectedItem)
                    FilterSheetType.GENRE -> libraryViewModel.setGenreFilter(selectedItem)
                    FilterSheetType.SUBGENRE -> libraryViewModel.setSubGenreFilter(selectedItem)
                    FilterSheetType.MOOD -> libraryViewModel.setMoodFilter(selectedItem)
                    FilterSheetType.TEMPO -> libraryViewModel.setTempoFilter(selectedItem)
                }
                activeSheet = null
            }
        )
    }
}

@Composable
private fun SearchFilterChip(
    icon: String,
    label: String,
    selectedValue: String?,
    count: Int?,
    onClick: () -> Unit,
    onClear: () -> Unit
) {
    val colors = soundScopeColors()
    val isActive = selectedValue != null
    val displayText = if (isActive) "$icon $selectedValue (${count ?: 0})" else "$icon $label"

    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) colors.primary.copy(alpha = 0.14f) else colors.surfaceElevated)
            .border(
                1.dp,
                if (isActive) colors.primary else colors.border,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = displayText,
            color = if (isActive) colors.primary else colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
        )

        if (isActive) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = label,
                tint = colors.primary,
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onClear)
            )
        } else {
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun QuickSearchPill(
    isSelected: Boolean,
    onClick: () -> Unit,
    activeColor: Color,
    activeBg: Color,
    content: @Composable () -> Unit
) {
    val colors = soundScopeColors()
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(if (isSelected) activeBg else colors.surfaceElevated)
            .border(
                1.dp,
                if (isSelected) activeColor else colors.border.copy(alpha = 0.65f),
                CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaxonomyFilterBottomSheet(
    title: String,
    icon: String,
    items: List<String>,
    counts: Map<String, Int>,
    selectedValue: String?,
    totalCount: Int,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    var searchFilter by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState()

    val filteredItems = remember(items, searchFilter) {
        if (searchFilter.isBlank()) items
        else items.filter { it.contains(searchFilter.trim(), ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.border)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$icon $title",
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                if (selectedValue != null) {
                    Text(
                        text = strings.clearAll,
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onSelect(null) }
                    )
                }
            }

            if (items.size > 8) {
                Spacer(modifier = Modifier.height(10.dp))
                TextField(
                    value = searchFilter,
                    onValueChange = { searchFilter = it },
                    placeholder = { Text(strings.searchPlaceholder, color = colors.textTertiary, fontSize = 12.sp) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceElevated,
                        unfocusedContainerColor = colors.surfaceElevated,
                        cursorColor = colors.primary,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    singleLine = true
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
            ) {
                item {
                    val isAllSelected = selectedValue == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isAllSelected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { onSelect(null) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${strings.all} ($totalCount)",
                            color = if (isAllSelected) colors.primary else colors.textPrimary,
                            fontWeight = if (isAllSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 14.sp
                        )

                        if (isAllSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                items(filteredItems, key = { it }) { item ->
                    val isItemSelected = selectedValue == item
                    val count = counts[item] ?: 0

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isItemSelected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { onSelect(item) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item,
                            color = if (isItemSelected) colors.primary else colors.textPrimary,
                            fontWeight = if (isItemSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 14.sp
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "($count)",
                                color = if (isItemSelected) colors.primary else colors.textTertiary,
                                fontSize = 12.sp
                            )
                            if (isItemSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun searchSortLabel(sortBy: TrackSortBy, strings: AppStrings): String = when (sortBy) {
    TrackSortBy.TITLE -> strings.sortTitle
    TrackSortBy.ARTIST -> strings.sortArtist
    TrackSortBy.ALBUM -> strings.sortAlbum
    TrackSortBy.DATE_ADDED -> strings.sortDateAdded
    TrackSortBy.DURATION -> strings.sortDuration
    TrackSortBy.YEAR -> strings.sortYear
    TrackSortBy.PLAY_COUNT -> strings.sortPlayCount
}

private fun formatDurationSummary(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    return if (hours > 0) {
        "$hours hr $minutes min"
    } else {
        "$minutes min"
    }
}

private data class Sextuple<A, B, C, D, E, F>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E,
    val sixth: F
)

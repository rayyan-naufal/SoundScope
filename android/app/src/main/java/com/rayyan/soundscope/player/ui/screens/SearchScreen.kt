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
import androidx.compose.material.icons.filled.ChevronRight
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
    var showFiltersHubSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val taxonomyFilterCount = listOf(
        selectedDecade,
        selectedParentGenre,
        selectedGenre,
        selectedSubGenre,
        selectedMood,
        selectedTempo
    ).count { it != null }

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

        // --- 3. Single Compact Filter Bar (Liked + Filters pill + inline active filter chips only) ---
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
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = strings.filterLiked,
                    fontSize = 11.sp,
                    fontWeight = if (isLikedOnly) FontWeight.Bold else FontWeight.Medium,
                    color = if (isLikedOnly) ColorLiked else colors.textSecondary
                )
            }

            // Compact Filters Pill (opens Filters Hub BottomSheet)
            QuickSearchPill(
                isSelected = taxonomyFilterCount > 0,
                onClick = { showFiltersHubSheet = true },
                activeColor = colors.primary,
                activeBg = colors.primary.copy(alpha = 0.16f)
            ) {
                Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = strings.filtersLabel,
                    tint = if (taxonomyFilterCount > 0) colors.primary else colors.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = strings.filtersLabel,
                    fontSize = 11.sp,
                    fontWeight = if (taxonomyFilterCount > 0) FontWeight.Bold else FontWeight.Medium,
                    color = if (taxonomyFilterCount > 0) colors.primary else colors.textPrimary
                )
                if (taxonomyFilterCount > 0) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$taxonomyFilterCount",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Inline active filter chips (shown ONLY when selected)
            if (selectedDecade != null) {
                SearchFilterChip(
                    icon = "📅",
                    label = strings.filterDecade,
                    selectedValue = selectedDecade,
                    count = filterOptions.decadeCounts[selectedDecade],
                    onClick = { activeSheet = FilterSheetType.DECADE },
                    onClear = { libraryViewModel.setDecadeFilter(null) }
                )
            }
            if (selectedParentGenre != null) {
                SearchFilterChip(
                    icon = "🏷️",
                    label = strings.filterParentGenre,
                    selectedValue = selectedParentGenre,
                    count = filterOptions.parentCounts[selectedParentGenre],
                    onClick = { activeSheet = FilterSheetType.PARENT_GENRE },
                    onClear = { libraryViewModel.setParentGenreFilter(null) }
                )
            }
            if (selectedGenre != null) {
                SearchFilterChip(
                    icon = "🎸",
                    label = strings.filterGenre,
                    selectedValue = selectedGenre,
                    count = filterOptions.genreCounts[selectedGenre],
                    onClick = { activeSheet = FilterSheetType.GENRE },
                    onClear = { libraryViewModel.setGenreFilter(null) }
                )
            }
            if (selectedSubGenre != null) {
                SearchFilterChip(
                    icon = "🎛️",
                    label = strings.filterSubGenre,
                    selectedValue = selectedSubGenre,
                    count = filterOptions.subGenreCounts[selectedSubGenre],
                    onClick = { activeSheet = FilterSheetType.SUBGENRE },
                    onClear = { libraryViewModel.setSubGenreFilter(null) }
                )
            }
            if (selectedMood != null) {
                SearchFilterChip(
                    icon = "🎭",
                    label = strings.filterMood,
                    selectedValue = selectedMood,
                    count = filterOptions.moodCounts[selectedMood],
                    onClick = { activeSheet = FilterSheetType.MOOD },
                    onClear = { libraryViewModel.setMoodFilter(null) }
                )
            }
            if (selectedTempo != null) {
                SearchFilterChip(
                    icon = "⚡",
                    label = strings.filterTempo,
                    selectedValue = selectedTempo,
                    count = filterOptions.tempoCounts[selectedTempo],
                    onClick = { activeSheet = FilterSheetType.TEMPO },
                    onClear = { libraryViewModel.setTempoFilter(null) }
                )
            }
        }

        // --- 4. Compact Results Summary, Sort & Play/Shuffle Row ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Count + Compact Play / Shuffle pills
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                val trackUnit = if (searchResults.size == 1) strings.trackSingular else strings.tracks.lowercase()
                Text(
                    text = "${searchResults.size} $trackUnit",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )

                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary)
                        .clickable {
                            if (searchResults.isNotEmpty()) {
                                playerViewModel.playQueue(searchResults, 0)
                            }
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = strings.playAll,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = strings.playAll,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable {
                            if (searchResults.isNotEmpty()) {
                                playerViewModel.playQueue(searchResults.shuffled(), 0)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = strings.shuffle,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // Right: Sort dropdown + compact 30.dp Asc/Desc Box
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .height(30.dp)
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

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                        .clickable { libraryViewModel.toggleSortOrder() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (sortOrder == SortOrder.ASC) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                        contentDescription = if (sortOrder == SortOrder.ASC) strings.sortAsc else strings.sortDesc,
                        tint = colors.primary,
                        modifier = Modifier.size(15.dp)
                    )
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

    // --- 6. Filters Hub ModalBottomSheet (lists all 6 taxonomy pickers) ---
    if (showFiltersHubSheet) {
        val hubSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFiltersHubSheet = false },
            sheetState = hubSheetState,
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
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.filtersLabel,
                        color = colors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (taxonomyFilterCount > 0) {
                        Text(
                            text = strings.clearAll,
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable {
                                libraryViewModel.setDecadeFilter(null)
                                libraryViewModel.setParentGenreFilter(null)
                                libraryViewModel.setGenreFilter(null)
                                libraryViewModel.setSubGenreFilter(null)
                                libraryViewModel.setMoodFilter(null)
                                libraryViewModel.setTempoFilter(null)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                val hubRows = listOf(
                    Triple(FilterSheetType.DECADE, "📅 ${strings.filterDecade}", selectedDecade),
                    Triple(FilterSheetType.PARENT_GENRE, "🏷️ ${strings.filterParentGenre}", selectedParentGenre),
                    Triple(FilterSheetType.GENRE, "🎸 ${strings.filterGenre}", selectedGenre),
                    Triple(FilterSheetType.SUBGENRE, "🎛️ ${strings.filterSubGenre}", selectedSubGenre),
                    Triple(FilterSheetType.MOOD, "🎭 ${strings.filterMood}", selectedMood),
                    Triple(FilterSheetType.TEMPO, "⚡ ${strings.filterTempo}", selectedTempo)
                )

                hubRows.forEach { (type, label, selectedVal) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selectedVal != null) colors.primary.copy(alpha = 0.12f) else colors.surfaceElevated)
                            .border(
                                1.dp,
                                if (selectedVal != null) colors.primary.copy(alpha = 0.5f) else colors.border,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                showFiltersHubSheet = false
                                activeSheet = type
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = selectedVal ?: strings.all,
                                color = if (selectedVal != null) colors.primary else colors.textTertiary,
                                fontSize = 13.sp,
                                fontWeight = if (selectedVal != null) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (selectedVal != null) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = strings.clearAll,
                                    tint = colors.primary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable {
                                            when (type) {
                                                FilterSheetType.DECADE -> libraryViewModel.setDecadeFilter(null)
                                                FilterSheetType.PARENT_GENRE -> libraryViewModel.setParentGenreFilter(null)
                                                FilterSheetType.GENRE -> libraryViewModel.setGenreFilter(null)
                                                FilterSheetType.SUBGENRE -> libraryViewModel.setSubGenreFilter(null)
                                                FilterSheetType.MOOD -> libraryViewModel.setMoodFilter(null)
                                                FilterSheetType.TEMPO -> libraryViewModel.setTempoFilter(null)
                                            }
                                        }
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.textTertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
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

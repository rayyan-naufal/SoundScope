package com.rayyan.soundscope.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.ui.components.TrackRowItem
import com.rayyan.soundscope.player.ui.i18n.AppStrings
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel
import com.rayyan.soundscope.player.ui.viewmodel.SortOrder
import com.rayyan.soundscope.player.ui.viewmodel.TrackSortBy
import java.text.NumberFormat
import java.util.Locale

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

    val activeFacetCount = taxonomyFilterCount + if (isLikedOnly) 1 else 0
    val isDiscoveryState = searchQuery.isBlank() && filterOptions.activeFilterCount == 0

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // 1. Clean Editorial Header (title + single borderless Settings icon)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.searchTitle,
                style = MaterialTheme.typography.headlineLarge,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (filterOptions.activeFilterCount > 0) {
                    Text(
                        text = strings.reset,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { libraryViewModel.clearAllFilters() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = strings.navSettings,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // 2. Pill-Shaped Search Bar (48.dp, 24.dp radius, borderless surfaceElevated) + integrated Tune/Filters button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surfaceElevated)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = strings.searchTitle,
                tint = if (searchQuery.isNotEmpty()) colors.primary else colors.textTertiary,
                modifier = Modifier.size(20.dp)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = strings.searchPlaceholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { libraryViewModel.setSearchQuery(it) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (searchQuery.isNotEmpty()) {
                IconButton(
                    onClick = { libraryViewModel.setSearchQuery("") },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = strings.close,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            // Integrated Filters (Tune) Icon with Amber Count Badge
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (activeFacetCount > 0) colors.primaryDim else Color.Transparent)
                    .clickable { showFiltersHubSheet = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = strings.filtersLabel,
                    tint = if (activeFacetCount > 0) colors.primary else colors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )

                if (activeFacetCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = (-3).dp, y = 3.dp)
                            .size(15.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$activeFacetCount",
                            style = TabularMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                            color = colors.onPrimary
                        )
                    }
                }
            }
        }

        // 3. Context-Aware Pill Strip:
        //    - Active dismissible amber pills ONLY when filters/liked are active
        //    - Clean Quick Discovery pills (Liked, Decades, Top Genres) when in empty Browse state
        if (activeFacetCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLikedOnly) {
                    ActiveFilterPill(
                        label = strings.filterLiked,
                        tint = colors.rose,
                        bgColor = colors.rose.copy(alpha = 0.16f),
                        onClick = { libraryViewModel.setLikedOnlyFilter(false) },
                        onClear = { libraryViewModel.setLikedOnlyFilter(false) }
                    )
                }
                if (selectedDecade != null) {
                    ActiveFilterPill(
                        label = selectedDecade!!,
                        count = filterOptions.decadeCounts[selectedDecade],
                        tint = colors.primary,
                        bgColor = colors.primaryDim,
                        onClick = { activeSheet = FilterSheetType.DECADE },
                        onClear = { libraryViewModel.setDecadeFilter(null) }
                    )
                }
                if (selectedParentGenre != null) {
                    ActiveFilterPill(
                        label = selectedParentGenre!!,
                        count = filterOptions.parentCounts[selectedParentGenre],
                        tint = colors.primary,
                        bgColor = colors.primaryDim,
                        onClick = { activeSheet = FilterSheetType.PARENT_GENRE },
                        onClear = { libraryViewModel.setParentGenreFilter(null) }
                    )
                }
                if (selectedGenre != null) {
                    ActiveFilterPill(
                        label = selectedGenre!!,
                        count = filterOptions.genreCounts[selectedGenre],
                        tint = colors.primary,
                        bgColor = colors.primaryDim,
                        onClick = { activeSheet = FilterSheetType.GENRE },
                        onClear = { libraryViewModel.setGenreFilter(null) }
                    )
                }
                if (selectedSubGenre != null) {
                    ActiveFilterPill(
                        label = selectedSubGenre!!,
                        count = filterOptions.subGenreCounts[selectedSubGenre],
                        tint = colors.primary,
                        bgColor = colors.primaryDim,
                        onClick = { activeSheet = FilterSheetType.SUBGENRE },
                        onClear = { libraryViewModel.setSubGenreFilter(null) }
                    )
                }
                if (selectedMood != null) {
                    ActiveFilterPill(
                        label = selectedMood!!,
                        count = filterOptions.moodCounts[selectedMood],
                        tint = colors.primary,
                        bgColor = colors.primaryDim,
                        onClick = { activeSheet = FilterSheetType.MOOD },
                        onClear = { libraryViewModel.setMoodFilter(null) }
                    )
                }
                if (selectedTempo != null) {
                    ActiveFilterPill(
                        label = selectedTempo!!,
                        count = filterOptions.tempoCounts[selectedTempo],
                        tint = colors.primary,
                        bgColor = colors.primaryDim,
                        onClick = { activeSheet = FilterSheetType.TEMPO },
                        onClear = { libraryViewModel.setTempoFilter(null) }
                    )
                }
            }
        } else if (isDiscoveryState) {
            val discoveryDecades = remember(filterOptions.availableDecades) {
                filterOptions.availableDecades.take(3)
            }
            val discoveryGenres = remember(filterOptions.availableParents) {
                filterOptions.availableParents.take(6)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Liked quick discovery pill
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(colors.surfaceElevated)
                        .clickable { libraryViewModel.setLikedOnlyFilter(true) }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = colors.rose,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = strings.filterLiked,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary
                    )
                }

                discoveryDecades.forEach { decade ->
                    DiscoveryPill(
                        label = decade,
                        isMonospace = true,
                        onClick = { libraryViewModel.setDecadeFilter(decade) }
                    )
                }

                discoveryGenres.forEach { genre ->
                    DiscoveryPill(
                        label = genre,
                        onClick = { libraryViewModel.setParentGenreFilter(genre) }
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        // 4. Compact Results Summary, Play/Shuffle & Borderless Sort Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                val formattedCount = remember(searchResults.size) {
                    NumberFormat.getIntegerInstance(Locale.getDefault()).format(searchResults.size)
                }
                val trackUnit = if (searchResults.size == 1) strings.trackSingular else strings.tracks.lowercase()
                val durationPart = remember(filteredDurationMs) {
                    if (filteredDurationMs > 0L) " · ${formatDurationSummary(filteredDurationMs)}" else ""
                }
                Text(
                    text = "$formattedCount $trackUnit$durationPart",
                    style = TabularMonoStyle.copy(fontSize = 11.5.sp),
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (searchResults.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(colors.primary)
                            .clickable { playerViewModel.playQueue(searchResults, 0) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = strings.playAll,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(colors.primaryDim)
                            .clickable { playerViewModel.playQueue(searchResults.shuffled(), 0) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = strings.shuffle,
                            tint = colors.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Right: Borderless Sort dropdown + Asc/Desc icon
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showSortMenu = true }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = searchSortLabel(sortBy, strings),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = strings.sortBy,
                            tint = colors.textTertiary,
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
                                        fontWeight = if (isCurrentSort) FontWeight.SemiBold else FontWeight.Normal,
                                        fontSize = 13.5.sp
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
                    modifier = Modifier.size(30.dp)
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

        // 5. Track Results List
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
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = strings.noMatchingTracks,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    if (filterOptions.activeFilterCount > 0) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.primaryDim)
                                .clickable { libraryViewModel.clearAllFilters() }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = strings.clearAll,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primary
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp)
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

    // 6. Obsidian v3 Filters Hub ModalBottomSheet (Liked toggle + all 6 taxonomy dimensions)
    if (showFiltersHubSheet) {
        val hubSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFiltersHubSheet = false },
            sheetState = hubSheetState,
            containerColor = colors.surface,
            scrimColor = colors.bgScrim,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.borderStrong)
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.filtersLabel,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary
                    )
                    if (activeFacetCount > 0) {
                        Text(
                            text = strings.clearAll,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    libraryViewModel.setLikedOnlyFilter(false)
                                    libraryViewModel.setDecadeFilter(null)
                                    libraryViewModel.setParentGenreFilter(null)
                                    libraryViewModel.setGenreFilter(null)
                                    libraryViewModel.setSubGenreFilter(null)
                                    libraryViewModel.setMoodFilter(null)
                                    libraryViewModel.setTempoFilter(null)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Liked Songs Only Toggle Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isLikedOnly) colors.rose.copy(alpha = 0.14f) else colors.surfaceElevated)
                        .clickable { libraryViewModel.setLikedOnlyFilter(!isLikedOnly) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = null,
                            tint = if (isLikedOnly) colors.rose else colors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = strings.likedSongs,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                    }

                    Switch(
                        checked = isLikedOnly,
                        onCheckedChange = { libraryViewModel.setLikedOnlyFilter(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.rose,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.bgActive,
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                val hubRows = listOf(
                    FilterHubRowSpec(FilterSheetType.DECADE, Icons.Default.History, strings.filterDecade, selectedDecade),
                    FilterHubRowSpec(FilterSheetType.PARENT_GENRE, Icons.Outlined.Category, strings.filterParentGenre, selectedParentGenre),
                    FilterHubRowSpec(FilterSheetType.GENRE, Icons.Default.MusicNote, strings.filterGenre, selectedGenre),
                    FilterHubRowSpec(FilterSheetType.SUBGENRE, Icons.Default.GraphicEq, strings.filterSubGenre, selectedSubGenre),
                    FilterHubRowSpec(FilterSheetType.MOOD, Icons.Default.Mood, strings.filterMood, selectedMood),
                    FilterHubRowSpec(FilterSheetType.TEMPO, Icons.Default.Speed, strings.filterTempo, selectedTempo)
                )

                hubRows.forEach { spec ->
                    val isSelected = spec.selectedValue != null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) colors.primaryDim else colors.surfaceElevated)
                            .clickable {
                                showFiltersHubSheet = false
                                activeSheet = spec.type
                            }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = null,
                                tint = if (isSelected) colors.primary else colors.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = spec.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = spec.selectedValue ?: strings.all,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isSelected) colors.primary else colors.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = strings.clearAll,
                                    tint = colors.primary,
                                    modifier = Modifier
                                        .size(17.dp)
                                        .clickable {
                                            when (spec.type) {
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

    // 7. Modal Bottom Sheet for Individual Taxonomy Picker
    activeSheet?.let { sheetType ->
        val picker = when (sheetType) {
            FilterSheetType.DECADE -> TaxonomyPickerSpec(
                title = strings.filterDecade,
                icon = Icons.Default.History,
                items = filterOptions.availableDecades,
                counts = filterOptions.decadeCounts,
                selectedValue = selectedDecade,
                totalCount = filterOptions.totalBaseCount
            )
            FilterSheetType.PARENT_GENRE -> TaxonomyPickerSpec(
                title = strings.filterParentGenre,
                icon = Icons.Outlined.Category,
                items = filterOptions.availableParents,
                counts = filterOptions.parentCounts,
                selectedValue = selectedParentGenre,
                totalCount = filterOptions.totalBaseCount
            )
            FilterSheetType.GENRE -> TaxonomyPickerSpec(
                title = strings.filterGenre,
                icon = Icons.Default.MusicNote,
                items = filterOptions.availableGenres,
                counts = filterOptions.genreCounts,
                selectedValue = selectedGenre,
                totalCount = filterOptions.parentCounts[selectedParentGenre] ?: filterOptions.totalBaseCount
            )
            FilterSheetType.SUBGENRE -> TaxonomyPickerSpec(
                title = strings.filterSubGenre,
                icon = Icons.Default.GraphicEq,
                items = filterOptions.availableSubGenres,
                counts = filterOptions.subGenreCounts,
                selectedValue = selectedSubGenre,
                totalCount = filterOptions.genreCounts[selectedGenre] ?: filterOptions.totalBaseCount
            )
            FilterSheetType.MOOD -> TaxonomyPickerSpec(
                title = strings.filterMood,
                icon = Icons.Default.Mood,
                items = filterOptions.availableMoods,
                counts = filterOptions.moodCounts,
                selectedValue = selectedMood,
                totalCount = filterOptions.totalBaseCount
            )
            FilterSheetType.TEMPO -> TaxonomyPickerSpec(
                title = strings.filterTempo,
                icon = Icons.Default.Speed,
                items = filterOptions.availableTempos,
                counts = filterOptions.tempoCounts,
                selectedValue = selectedTempo,
                totalCount = filterOptions.tempoCounts.values.sum().takeIf { it > 0 } ?: filterOptions.totalBaseCount
            )
        }

        TaxonomyFilterBottomSheet(
            title = picker.title,
            icon = picker.icon,
            items = picker.items,
            counts = picker.counts,
            selectedValue = picker.selectedValue,
            totalCount = picker.totalCount,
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
private fun ActiveFilterPill(
    label: String,
    count: Int? = null,
    tint: Color,
    bgColor: Color,
    onClick: () -> Unit,
    onClear: () -> Unit
) {
    val displayText = if (count != null) "$label ($count)" else label
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(start = 13.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = displayText,
            style = MaterialTheme.typography.labelLarge,
            color = tint,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .clickable(onClick = onClear),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun DiscoveryPill(
    label: String,
    onClick: () -> Unit,
    isMonospace: Boolean = false
) {
    val colors = soundScopeColors()
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(colors.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = if (isMonospace) {
                TabularMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            } else {
                MaterialTheme.typography.labelLarge
            },
            color = colors.textSecondary,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaxonomyFilterBottomSheet(
    title: String,
    icon: ImageVector,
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val filteredItems = remember(items, searchFilter) {
        if (searchFilter.isBlank()) items
        else items.filter { it.contains(searchFilter.trim(), ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary
                    )
                }

                if (selectedValue != null) {
                    Text(
                        text = strings.clearAll,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(null) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (items.size > 8) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.surfaceElevated)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchFilter.isEmpty()) {
                            Text(
                                text = strings.searchPlaceholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchFilter,
                            onValueChange = { searchFilter = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchFilter.isNotEmpty()) {
                        IconButton(
                            onClick = { searchFilter = "" },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = strings.close,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item(key = "filter_all_option") {
                    val isAllSelected = selectedValue == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isAllSelected) colors.primaryDim else Color.Transparent)
                            .clickable { onSelect(null) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.all,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isAllSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (isAllSelected) colors.primary else colors.textPrimary
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "$totalCount",
                                style = TabularMonoStyle.copy(fontSize = 12.sp),
                                color = if (isAllSelected) colors.primary else colors.textTertiary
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
                }

                items(filteredItems, key = { it }) { item ->
                    val isItemSelected = selectedValue == item
                    val count = counts[item] ?: 0

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isItemSelected) colors.primaryDim else Color.Transparent)
                            .clickable { onSelect(item) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isItemSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isItemSelected) colors.primary else colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "$count",
                                style = TabularMonoStyle.copy(fontSize = 12.sp),
                                color = if (isItemSelected) colors.primary else colors.textTertiary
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

private data class FilterHubRowSpec(
    val type: FilterSheetType,
    val icon: ImageVector,
    val label: String,
    val selectedValue: String?
)

private data class TaxonomyPickerSpec(
    val title: String,
    val icon: ImageVector,
    val items: List<String>,
    val counts: Map<String, Int>,
    val selectedValue: String?,
    val totalCount: Int
)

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
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    return if (hours > 0L) {
        "${hours}h ${minutes}m"
    } else {
        "${minutes}m"
    }
}

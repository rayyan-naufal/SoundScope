package com.rayyan.soundscope.player.ui.screens

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rayyan.soundscope.player.data.lyrics.LyricsProvider
import com.rayyan.soundscope.player.data.preferences.AppLanguage
import com.rayyan.soundscope.player.data.preferences.AppPreferences
import com.rayyan.soundscope.player.data.preferences.AppThemeMode
import com.rayyan.soundscope.player.data.preferences.LibraryScanMode
import com.rayyan.soundscope.player.data.preferences.LyricsFontSize
import com.rayyan.soundscope.player.data.scanner.DeviceAudioFolder
import com.rayyan.soundscope.player.ui.components.CompactChoiceChip
import com.rayyan.soundscope.player.ui.components.RadioTuningControls
import com.rayyan.soundscope.player.ui.i18n.appStrings
import com.rayyan.soundscope.player.ui.theme.LightBackground
import com.rayyan.soundscope.player.ui.theme.LightPrimary
import com.rayyan.soundscope.player.ui.theme.ObsidianAccent
import com.rayyan.soundscope.player.ui.theme.ObsidianBgCanvas
import com.rayyan.soundscope.player.ui.theme.OledBackground
import com.rayyan.soundscope.player.ui.theme.TabularMonoStyle
import com.rayyan.soundscope.player.ui.theme.soundScopeColors
import com.rayyan.soundscope.player.ui.viewmodel.LibraryViewModel
import com.rayyan.soundscope.player.ui.viewmodel.PlayerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = soundScopeColors()
    val strings = appStrings()
    val appPrefs = remember(context) { AppPreferences.getInstance(context) }

    // Preferences state
    val themeMode by appPrefs.themeMode.collectAsState()
    val dynamicColor by appPrefs.dynamicColor.collectAsState()
    val language by appPrefs.language.collectAsState()
    val lyricsFontSize by appPrefs.lyricsFontSize.collectAsState()
    val autoplayRadio by appPrefs.autoplayRadio.collectAsState()
    val scanMode by appPrefs.scanMode.collectAsState()
    val selectedFolders by appPrefs.selectedFolders.collectAsState()

    // Player & Library state
    val defaultLyricsProvider by playerViewModel.defaultLyricsProvider.collectAsState()
    val radioMode by libraryViewModel.radioMode.collectAsState()
    val radioEraMode by libraryViewModel.radioEraMode.collectAsState()
    val scanProgress by libraryViewModel.scanProgress.collectAsState()
    val isSyncing by libraryViewModel.isSyncing.collectAsState()
    val syncResult by libraryViewModel.syncResult.collectAsState()
    val totalTracks by libraryViewModel.totalTracksCount.collectAsState()
    val likedTracks by libraryViewModel.likedTracksCount.collectAsState()
    val totalDurationMs by libraryViewModel.totalDurationMs.collectAsState()
    val deviceFolders by libraryViewModel.deviceFolders.collectAsState()
    val isLoadingFolders by libraryViewModel.isLoadingFolders.collectAsState()

    var exportMessage by remember { mutableStateOf<String?>(null) }
    var showFolderPickerSheet by remember { mutableStateOf(false) }
    var showPruneDialog by remember { mutableStateOf(false) }

    // SAF Launchers
    val importMetadataLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            exportMessage = null
            libraryViewModel.importMetadata(uri)
        }
    }

    val exportLikesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val out = context.contentResolver.openOutputStream(uri)
            if (out != null) {
                libraryViewModel.exportLikes(out) { count ->
                    val msg = "Exported $count liked tracks"
                    exportMessage = msg
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importLikesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            exportMessage = null
            val stream = context.contentResolver.openInputStream(uri)
            if (stream != null) {
                libraryViewModel.importLikes(stream)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Top App Bar (edge-to-edge aware)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = strings.back,
                    tint = colors.textPrimary
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = strings.settingsTitle,
                color = colors.textPrimary,
                style = MaterialTheme.typography.headlineMedium
            )
        }

        HorizontalDivider(color = colors.borderSubtle, thickness = 1.dp)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // ──────────────────────────────────────────────────────────────
            // Section 1: Appearance
            // ──────────────────────────────────────────────────────────────
            item {
                SettingsSectionHeader(
                    title = strings.sectionAppearance,
                    icon = Icons.Default.Palette
                )
                Spacer(modifier = Modifier.height(8.dp))
                SettingsCard {
                    // Theme Mode
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = strings.themeLabel,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val themeOptions = listOf(
                                Triple(AppThemeMode.OBSIDIAN, strings.themeObsidian, ObsidianBgCanvas to ObsidianAccent),
                                Triple(AppThemeMode.OLED, strings.themeOled, OledBackground to ObsidianAccent),
                                Triple(AppThemeMode.LIGHT, strings.themeLight, LightBackground to LightPrimary)
                            )
                            themeOptions.forEach { (mode, label, swatch) ->
                                ThemeOptionCard(
                                    label = label,
                                    swatchBg = swatch.first,
                                    swatchAccent = swatch.second,
                                    selected = themeMode == mode,
                                    onClick = { appPrefs.setThemeMode(mode) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Dynamic Color (Android 12+)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(color = colors.borderSubtle)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { appPrefs.setDynamicColor(!dynamicColor) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.dynamicColorLabel,
                                    color = colors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = strings.dynamicColorDesc,
                                    color = colors.textSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = dynamicColor,
                                onCheckedChange = { appPrefs.setDynamicColor(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.onPrimary,
                                    checkedTrackColor = colors.primary,
                                    uncheckedThumbColor = colors.textSecondary,
                                    uncheckedTrackColor = colors.surfaceElevated,
                                    uncheckedBorderColor = colors.borderDefault
                                )
                            )
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // Language selector
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.languageLabel,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactChoiceChip(
                                label = "English",
                                selected = language == AppLanguage.EN,
                                onClick = { appPrefs.setLanguage(AppLanguage.EN) }
                            )
                            CompactChoiceChip(
                                label = "Bahasa Indonesia",
                                selected = language == AppLanguage.ID,
                                onClick = { appPrefs.setLanguage(AppLanguage.ID) }
                            )
                        }
                    }
                }
            }

            // ──────────────────────────────────────────────────────────────
            // Section 2: Library & Desktop Sync
            // ──────────────────────────────────────────────────────────────
            item {
                SettingsSectionHeader(
                    title = strings.sectionLibrarySync,
                    icon = Icons.Default.FolderOpen
                )
                Spacer(modifier = Modifier.height(8.dp))
                SettingsCard {
                    // Library Scan Mode (Manual vs Auto on Launch)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.scanModeLabel,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = strings.scanModeDesc,
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactChoiceChip(
                                label = strings.scanModeManual,
                                selected = scanMode == LibraryScanMode.MANUAL,
                                onClick = { appPrefs.setScanMode(LibraryScanMode.MANUAL) }
                            )
                            CompactChoiceChip(
                                label = strings.scanModeAuto,
                                selected = scanMode == LibraryScanMode.AUTO_ON_LAUNCH,
                                onClick = { appPrefs.setScanMode(LibraryScanMode.AUTO_ON_LAUNCH) }
                            )
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // Music Folders Picker Row
                    val folderSummary = if (selectedFolders.isEmpty()) {
                        strings.musicFoldersAll
                    } else {
                        "${selectedFolders.size} ${strings.musicFoldersSelected}"
                    }
                    SettingsActionRow(
                        icon = Icons.Default.Folder,
                        title = strings.musicFoldersTitle,
                        subtitle = folderSummary,
                        onClick = {
                            libraryViewModel.loadDeviceFolders()
                            showFolderPickerSheet = true
                        }
                    )

                    HorizontalDivider(color = colors.borderSubtle)

                    // Rescan Device Music
                    val isScanning = scanProgress != null && scanProgress?.isCompleted == false
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsActionRow(
                            icon = Icons.Default.Refresh,
                            title = strings.rescanLibraryTitle,
                            subtitle = strings.rescanLibraryDesc,
                            trailing = if (isScanning) {
                                {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = colors.primary,
                                        strokeWidth = 2.dp
                                    )
                                }
                            } else null,
                            onClick = {
                                if (!isScanning) {
                                    libraryViewModel.startAudioScan()
                                }
                            }
                        )
                        if (isScanning) {
                            val progress = scanProgress!!
                            val fraction = if (progress.totalCount > 0) {
                                (progress.scannedCount.toFloat() / progress.totalCount.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 52.dp, end = 16.dp, bottom = 12.dp)
                            ) {
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = colors.primary,
                                    trackColor = colors.surfaceElevated
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "${progress.scannedCount} / ${progress.totalCount}  ${progress.currentFileName}",
                                    color = colors.textTertiary,
                                    style = TabularMonoStyle.copy(fontSize = 11.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // Import Metadata
                    SettingsActionRow(
                        icon = Icons.Default.Upload,
                        title = strings.importMetadataTitle,
                        subtitle = "${strings.importMetadataDesc} (soundscope_metadata.json)",
                        onClick = {
                            importMetadataLauncher.launch(arrayOf("application/json", "*/*"))
                        }
                    )

                    HorizontalDivider(color = colors.borderSubtle)

                    // Export Likes
                    SettingsActionRow(
                        icon = Icons.Default.Download,
                        title = strings.exportLikesTitle,
                        subtitle = "${strings.exportLikesDesc} (soundscope_likes.json)",
                        onClick = {
                            exportLikesLauncher.launch("soundscope_likes.json")
                        }
                    )

                    HorizontalDivider(color = colors.borderSubtle)

                    // Import Likes
                    SettingsActionRow(
                        icon = Icons.Default.Favorite,
                        title = strings.importLikesTitle,
                        subtitle = "${strings.importLikesDesc} (soundscope_likes.json)",
                        onClick = {
                            importLikesLauncher.launch(arrayOf("application/json", "*/*"))
                        }
                    )

                    // Inline syncing indicator
                    if (isSyncing) {
                        HorizontalDivider(color = colors.borderSubtle)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = colors.primary,
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = strings.syncing,
                                color = colors.textSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                // Dismissible Sync Result Banner
                syncResult?.let { result ->
                    Spacer(modifier = Modifier.height(10.dp))
                    val isOk = result.isSuccess
                    val accent = if (isOk) colors.success else colors.danger
                    val summary = if (isOk) {
                        buildString {
                            if (result.matchedCount > 0) append("Matched ${result.matchedCount} / ${result.totalImported}")
                            if (result.likedUpdatedCount > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("Likes updated: ${result.likedUpdatedCount}")
                            }
                            if (isEmpty()) append("Processed ${result.totalImported} items")
                        }
                    } else {
                        result.errorMessage ?: strings.syncFailed
                    }
                    ResultBannerCard(
                        text = summary,
                        accentColor = accent,
                        isSuccess = isOk,
                        onDismiss = { libraryViewModel.clearSyncResult() }
                    )
                }

                // Dismissible Export Confirmation Banner
                exportMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(10.dp))
                    ResultBannerCard(
                        text = msg,
                        accentColor = colors.success,
                        isSuccess = true,
                        onDismiss = { exportMessage = null }
                    )
                }
            }

            // ──────────────────────────────────────────────────────────────
            // Section 3: Playback & Lyrics
            // ──────────────────────────────────────────────────────────────
            item {
                SettingsSectionHeader(
                    title = strings.sectionPlaybackLyrics,
                    icon = Icons.Default.Lyrics
                )
                Spacer(modifier = Modifier.height(8.dp))
                SettingsCard {
                    // Default Lyrics Provider
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = strings.defaultLyricsProvider,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val orderedProviders = listOf(
                                LyricsProvider.LOCAL,
                                LyricsProvider.LRCLIB,
                                LyricsProvider.NETEASE,
                                LyricsProvider.KUGOU,
                                LyricsProvider.LYRICS_OVH
                            )
                            orderedProviders.forEach { provider ->
                                CompactChoiceChip(
                                    label = provider.label,
                                    selected = defaultLyricsProvider == provider,
                                    onClick = { playerViewModel.setDefaultLyricsProvider(provider) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // Lyrics Font Size
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = strings.lyricsFontSizeLabel,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val sizes = listOf(
                                LyricsFontSize.SMALL to strings.fontSmall,
                                LyricsFontSize.MEDIUM to strings.fontMedium,
                                LyricsFontSize.LARGE to strings.fontLarge
                            )
                            sizes.forEach { (size, label) ->
                                CompactChoiceChip(
                                    label = label,
                                    selected = lyricsFontSize == size,
                                    onClick = { appPrefs.setLyricsFontSize(size) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // Song Radio Tuning
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Radio,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.songRadioTuning,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        RadioTuningControls(
                            radioMode = radioMode,
                            radioEraMode = radioEraMode,
                            onSelectMode = { libraryViewModel.setRadioMode(it) },
                            onSelectEra = { libraryViewModel.setRadioEraMode(it) }
                        )
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // Autoplay Radio Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playerViewModel.setAutoplayRadio(!autoplayRadio) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.autoplayRadioTitle,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = strings.autoplayRadioDesc,
                                color = colors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = autoplayRadio,
                            onCheckedChange = { playerViewModel.setAutoplayRadio(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.onPrimary,
                                checkedTrackColor = colors.primary,
                                uncheckedThumbColor = colors.textSecondary,
                                uncheckedTrackColor = colors.surfaceElevated,
                                uncheckedBorderColor = colors.borderDefault
                            )
                        )
                    }
                }
            }

            // ──────────────────────────────────────────────────────────────
            // Section 4: About & Library Stats
            // ──────────────────────────────────────────────────────────────
            item {
                SettingsSectionHeader(
                    title = strings.sectionAbout,
                    icon = Icons.Default.Info
                )
                Spacer(modifier = Modifier.height(8.dp))
                SettingsCard {
                    SettingsStatRow(label = strings.appVersionLabel, value = "v1.4.0")
                    HorizontalDivider(color = colors.borderSubtle)
                    SettingsStatRow(label = strings.totalTracksLabel, value = totalTracks.toString())
                    HorizontalDivider(color = colors.borderSubtle)
                    SettingsStatRow(label = strings.totalLikedLabel, value = likedTracks.toString())
                    HorizontalDivider(color = colors.borderSubtle)
                    SettingsStatRow(
                        label = strings.totalDurationLabel,
                        value = formatTotalDuration(totalDurationMs)
                    )
                }
            }

            item {
                Spacer(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(24.dp)
                )
            }
        }
    }

    // Music Folders Picker BottomSheet
    if (showFolderPickerSheet) {
        MusicFoldersBottomSheet(
            deviceFolders = deviceFolders,
            isLoading = isLoadingFolders,
            initialSelected = selectedFolders,
            onDismiss = { showFolderPickerSheet = false },
            onSave = { newSelection ->
                appPrefs.setSelectedFolders(newSelection)
                showFolderPickerSheet = false
                if (newSelection.isNotEmpty()) {
                    showPruneDialog = true
                }
            }
        )
    }

    // Optional Prune / Rescan confirmation after saving non-empty folder filter
    if (showPruneDialog) {
        AlertDialog(
            onDismissRequest = { showPruneDialog = false },
            containerColor = colors.surfaceElevated,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = strings.pruneUnselectedFoldersTitle,
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = strings.pruneUnselectedFoldersDesc,
                    color = colors.textSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            showPruneDialog = false
                            libraryViewModel.pruneTracksOutsideSelectedFolders { removed ->
                                Toast.makeText(
                                    context,
                                    "$removed ${strings.prunedTracksToast}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    ) {
                        Text(strings.pruneAction, color = colors.primary, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            showPruneDialog = false
                            libraryViewModel.pruneTracksOutsideSelectedFolders {
                                libraryViewModel.startAudioScan()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(strings.rescanNow, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showPruneDialog = false }) {
                    Text(strings.cancel, color = colors.textSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicFoldersBottomSheet(
    deviceFolders: List<DeviceAudioFolder>,
    isLoading: Boolean,
    initialSelected: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var draftSelection by remember(initialSelected) { mutableStateOf(initialSelected) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        scrimColor = colors.bgScrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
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
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.musicFoldersTitle,
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = strings.all,
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { draftSelection = emptySet() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = strings.musicFoldersHint,
                color = colors.textSecondary,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.dp
                        )
                    }
                }
                deviceFolders.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.musicFoldersEmpty,
                            color = colors.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(deviceFolders, key = { it.folderPath }) { folder ->
                            val isChecked = draftSelection.contains(folder.folderPath)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isChecked) colors.primaryDim else colors.surfaceElevated)
                                    .border(
                                        1.dp,
                                        if (isChecked) colors.primary.copy(alpha = 0.45f) else colors.borderSubtle,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        draftSelection = if (isChecked) {
                                            draftSelection - folder.folderPath
                                        } else {
                                            draftSelection + folder.folderPath
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        draftSelection = if (checked) {
                                            draftSelection + folder.folderPath
                                        } else {
                                            draftSelection - folder.folderPath
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.primary,
                                        uncheckedColor = colors.textTertiary,
                                        checkmarkColor = colors.onPrimary
                                    )
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.folderName,
                                        color = colors.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = folder.folderPath,
                                        color = colors.textTertiary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${folder.trackCount}",
                                    color = if (isChecked) colors.primary else colors.textSecondary,
                                    style = TabularMonoStyle,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(strings.cancel, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onSave(draftSelection) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(strings.save, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    icon: ImageVector
) {
    val colors = soundScopeColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title.uppercase(),
            color = colors.primary,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun SettingsCard(
    content: @Composable () -> Unit
) {
    val colors = soundScopeColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.borderSubtle, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}

@Composable
private fun ThemeOptionCard(
    label: String,
    swatchBg: Color,
    swatchAccent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = soundScopeColors()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primaryDim else colors.surfaceElevated)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) colors.primary.copy(alpha = 0.7f) else colors.borderSubtle,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(swatchBg)
                .border(1.dp, colors.borderDefault, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(swatchAccent)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = if (selected) colors.primary else colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = soundScopeColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.primaryDim),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (trailing != null) {
            trailing()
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

@Composable
private fun SettingsStatRow(
    label: String,
    value: String
) {
    val colors = soundScopeColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = colors.textSecondary,
            fontSize = 13.sp
        )
        Text(
            text = value,
            color = colors.textPrimary,
            style = TabularMonoStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

@Composable
private fun ResultBannerCard(
    text: String,
    accentColor: Color,
    isSuccess: Boolean,
    onDismiss: () -> Unit
) {
    val colors = soundScopeColors()
    val strings = appStrings()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accentColor.copy(alpha = 0.12f))
            .border(1.dp, accentColor.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            color = colors.textPrimary,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = strings.dismiss,
                tint = colors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun formatTotalDuration(totalMs: Long): String {
    val totalMinutes = (totalMs / 60_000L).coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
}

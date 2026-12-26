package com.rayyan.soundscope.player.data.preferences

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val id: String) {
    OBSIDIAN("obsidian"),
    OLED("oled"),
    LIGHT("light");

    companion object {
        fun fromId(id: String?): AppThemeMode =
            entries.find { it.id == id } ?: OBSIDIAN
    }
}

enum class AppLanguage(val code: String) {
    EN("en"),
    ID("id");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.find { it.code == code } ?: EN
    }
}

enum class LyricsFontSize(val id: String, val sp: Int) {
    SMALL("sm", 16),
    MEDIUM("md", 20),
    LARGE("lg", 24);

    companion object {
        fun fromId(id: String?): LyricsFontSize =
            entries.find { it.id == id } ?: MEDIUM
    }
}

enum class LibraryScanMode(val id: String) {
    MANUAL("manual"),
    AUTO_ON_LAUNCH("auto");

    companion object {
        fun fromId(id: String?): LibraryScanMode =
            entries.find { it.id == id } ?: MANUAL
    }
}

class AppPreferences private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(
        AppThemeMode.fromId(prefs.getString(KEY_THEME_MODE, AppThemeMode.OBSIDIAN.id))
    )
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(
        prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
    )
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _language = MutableStateFlow(
        AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, AppLanguage.EN.code))
    )
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _lyricsFontSize = MutableStateFlow(
        LyricsFontSize.fromId(prefs.getString(KEY_LYRICS_FONT_SIZE, LyricsFontSize.MEDIUM.id))
    )
    val lyricsFontSize: StateFlow<LyricsFontSize> = _lyricsFontSize.asStateFlow()

    private val _radioMode = MutableStateFlow(
        prefs.getString(KEY_RADIO_MODE, DEFAULT_RADIO_MODE) ?: DEFAULT_RADIO_MODE
    )
    val radioMode: StateFlow<String> = _radioMode.asStateFlow()

    private val _radioEraMode = MutableStateFlow(
        prefs.getString(KEY_RADIO_ERA_MODE, DEFAULT_RADIO_ERA_MODE) ?: DEFAULT_RADIO_ERA_MODE
    )
    val radioEraMode: StateFlow<String> = _radioEraMode.asStateFlow()

    private val _autoplayRadio = MutableStateFlow(
        prefs.getBoolean(KEY_AUTOPLAY_RADIO, false)
    )
    val autoplayRadio: StateFlow<Boolean> = _autoplayRadio.asStateFlow()

    private val _scanMode = MutableStateFlow(
        LibraryScanMode.fromId(prefs.getString(KEY_SCAN_MODE, LibraryScanMode.MANUAL.id))
    )
    val scanMode: StateFlow<LibraryScanMode> = _scanMode.asStateFlow()

    private val _selectedFolders = MutableStateFlow(
        prefs.getStringSet(KEY_SELECTED_FOLDERS, null)?.toSet() ?: emptySet()
    )
    val selectedFolders: StateFlow<Set<String>> = _selectedFolders.asStateFlow()

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.id).apply()
        _themeMode.value = mode
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
        _dynamicColor.value = enabled
    }

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, lang.code).apply()
        _language.value = lang
    }

    fun setLyricsFontSize(size: LyricsFontSize) {
        prefs.edit().putString(KEY_LYRICS_FONT_SIZE, size.id).apply()
        _lyricsFontSize.value = size
    }

    fun setRadioMode(mode: String) {
        prefs.edit().putString(KEY_RADIO_MODE, mode).apply()
        _radioMode.value = mode
    }

    fun setRadioEraMode(era: String) {
        prefs.edit().putString(KEY_RADIO_ERA_MODE, era).apply()
        _radioEraMode.value = era
    }

    fun setAutoplayRadio(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOPLAY_RADIO, enabled).apply()
        _autoplayRadio.value = enabled
    }

    fun setScanMode(mode: LibraryScanMode) {
        prefs.edit().putString(KEY_SCAN_MODE, mode.id).apply()
        _scanMode.value = mode
    }

    fun setSelectedFolders(folders: Set<String>) {
        val copy = folders.toSet()
        prefs.edit().putStringSet(KEY_SELECTED_FOLDERS, HashSet(copy)).apply()
        _selectedFolders.value = copy
    }

    companion object {
        private const val PREFS_NAME = "soundscope_app_prefs"

        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_LYRICS_FONT_SIZE = "lyrics_font_size"
        private const val KEY_RADIO_MODE = "radio_mode"
        private const val KEY_RADIO_ERA_MODE = "radio_era_mode"
        private const val KEY_AUTOPLAY_RADIO = "autoplay_radio"
        private const val KEY_SCAN_MODE = "library_scan_mode"
        private const val KEY_SELECTED_FOLDERS = "selected_music_folders"

        private const val DEFAULT_RADIO_MODE = "cohesive"
        private const val DEFAULT_RADIO_ERA_MODE = "auto"

        @Volatile
        private var INSTANCE: AppPreferences? = null

        fun getInstance(context: Context): AppPreferences {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppPreferences(context).also { INSTANCE = it }
            }
        }
    }
}

package com.rayyan.soundscope.player.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.rayyan.soundscope.player.data.preferences.AppLanguage
import com.rayyan.soundscope.player.data.preferences.AppThemeMode
import com.rayyan.soundscope.player.ui.i18n.LocalAppStrings
import com.rayyan.soundscope.player.ui.i18n.stringsFor

@Immutable
data class SoundScopeExtendedColors(
    // Surface Strata
    val bgApp: Color,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighlight: Color,
    val bgActive: Color,
    val surfaceGlass: Color,
    val bgScrim: Color,

    // Hairline Borders
    val border: Color,
    val borderSubtle: Color,
    val borderDefault: Color,
    val borderStrong: Color,

    // Brand & Semantic Accents
    val primary: Color,
    val primaryHover: Color,
    val primaryDim: Color,
    val onPrimary: Color,
    val ambientFallback: Color,
    val rose: Color,
    val aiAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,

    // Ink Hierarchy
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textMuted: Color,

    val isLight: Boolean
) {
    // Semantic aliases preserved for ergonomics across screens & components
    val surfaceVariant: Color get() = surfaceElevated
    val card: Color get() = surface
    val accent: Color get() = primary
}

private val ObsidianExtendedColors = SoundScopeExtendedColors(
    bgApp = ObsidianBgApp,
    background = ObsidianBgCanvas,
    surface = ObsidianBgSurface,
    surfaceElevated = ObsidianBgElevated,
    surfaceHighlight = ObsidianBgActive,
    bgActive = ObsidianBgActive,
    surfaceGlass = ObsidianBgGlass,
    bgScrim = ObsidianBgScrim,
    border = ObsidianBorderDefault,
    borderSubtle = ObsidianBorderSubtle,
    borderDefault = ObsidianBorderDefault,
    borderStrong = ObsidianBorderStrong,
    primary = ObsidianAccent,
    primaryHover = ObsidianAccentHover,
    primaryDim = ObsidianAccentDim,
    onPrimary = ObsidianInkOnAccent,
    ambientFallback = ObsidianAccent,
    rose = ColorRose,
    aiAccent = ColorAi,
    success = ColorOk,
    warning = ColorWarn,
    danger = ColorRose,
    textPrimary = ObsidianInkPrimary,
    textSecondary = ObsidianInkSecondary,
    textTertiary = ObsidianInkTertiary,
    textMuted = ObsidianInkMuted,
    isLight = false
)

private val OledExtendedColors = SoundScopeExtendedColors(
    bgApp = OledBgApp,
    background = OledBackground,
    surface = OledSurface,
    surfaceElevated = OledSurfaceElevated,
    surfaceHighlight = OledSurfaceHighlight,
    bgActive = OledBgActive,
    surfaceGlass = OledBgGlass,
    bgScrim = OledBgScrim,
    border = OledBorderDefault,
    borderSubtle = OledBorderSubtle,
    borderDefault = OledBorderDefault,
    borderStrong = OledBorderStrong,
    primary = ObsidianAccent,
    primaryHover = ObsidianAccentHover,
    primaryDim = ObsidianAccentDim,
    onPrimary = ObsidianInkOnAccent,
    ambientFallback = ObsidianAccent,
    rose = ColorRose,
    aiAccent = ColorAi,
    success = ColorOk,
    warning = ColorWarn,
    danger = ColorRose,
    textPrimary = ObsidianInkPrimary,
    textSecondary = ObsidianInkSecondary,
    textTertiary = ObsidianInkTertiary,
    textMuted = ObsidianInkMuted,
    isLight = false
)

private val LightExtendedColors = SoundScopeExtendedColors(
    bgApp = LightBgApp,
    background = LightBackground,
    surface = LightSurface,
    surfaceElevated = LightSurfaceElevated,
    surfaceHighlight = LightSurfaceHighlight,
    bgActive = LightBgActive,
    surfaceGlass = LightBgGlass,
    bgScrim = LightBgScrim,
    border = LightBorderDefault,
    borderSubtle = LightBorderSubtle,
    borderDefault = LightBorderDefault,
    borderStrong = LightBorderStrong,
    primary = LightPrimary,
    primaryHover = LightPrimaryHover,
    primaryDim = LightPrimaryDim,
    onPrimary = LightOnPrimary,
    ambientFallback = LightPrimary,
    rose = ColorRose,
    aiAccent = ColorAi,
    success = ColorOk,
    warning = ColorWarn,
    danger = ColorRose,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textTertiary = LightTextTertiary,
    textMuted = LightTextMuted,
    isLight = true
)

val LocalSoundScopeColors = staticCompositionLocalOf { ObsidianExtendedColors }

object SoundScopeTheme {
    val extendedColors: SoundScopeExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSoundScopeColors.current
}

@Composable
@ReadOnlyComposable
fun soundScopeColors(): SoundScopeExtendedColors = LocalSoundScopeColors.current

private val SoundScopeDarkColorScheme = darkColorScheme(
    primary = ObsidianAccent,
    onPrimary = ObsidianInkOnAccent,
    primaryContainer = ObsidianAccentDark,
    onPrimaryContainer = ObsidianInkPrimary,
    secondary = ObsidianAccentHover,
    onSecondary = ObsidianInkOnAccent,
    background = ObsidianBgCanvas,
    onBackground = ObsidianInkPrimary,
    surface = ObsidianBgSurface,
    onSurface = ObsidianInkPrimary,
    surfaceVariant = ObsidianBgElevated,
    onSurfaceVariant = ObsidianInkSecondary,
    surfaceContainerLowest = ObsidianBgApp,
    surfaceContainerLow = ObsidianBgCanvas,
    surfaceContainer = ObsidianBgSurface,
    surfaceContainerHigh = ObsidianBgElevated,
    surfaceContainerHighest = ObsidianBgActive,
    outline = ObsidianBorderDefault,
    outlineVariant = ObsidianBorderSubtle,
    scrim = ObsidianBgScrim,
    error = ColorRose,
    onError = Color.White,
    errorContainer = Color(0xFF3E151B),
    onErrorContainer = Color(0xFFFFD6DC)
)

private val SoundScopeOledColorScheme = darkColorScheme(
    primary = ObsidianAccent,
    onPrimary = ObsidianInkOnAccent,
    primaryContainer = ObsidianAccentDark,
    onPrimaryContainer = ObsidianInkPrimary,
    secondary = ObsidianAccentHover,
    onSecondary = ObsidianInkOnAccent,
    background = OledBackground,
    onBackground = ObsidianInkPrimary,
    surface = OledSurface,
    onSurface = ObsidianInkPrimary,
    surfaceVariant = OledSurfaceElevated,
    onSurfaceVariant = ObsidianInkSecondary,
    surfaceContainerLowest = OledBgApp,
    surfaceContainerLow = OledBackground,
    surfaceContainer = OledSurface,
    surfaceContainerHigh = OledSurfaceElevated,
    surfaceContainerHighest = OledSurfaceHighlight,
    outline = OledBorderDefault,
    outlineVariant = OledBorderSubtle,
    scrim = OledBgScrim,
    error = ColorRose,
    onError = Color.White,
    errorContainer = Color(0xFF3E151B),
    onErrorContainer = Color(0xFFFFD6DC)
)

private val SoundScopeLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryDim,
    onPrimaryContainer = LightTextPrimary,
    secondary = LightPrimaryHover,
    onSecondary = LightOnPrimary,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightBackground,
    surfaceContainer = LightBgApp,
    surfaceContainerHigh = LightSurfaceHighlight,
    surfaceContainerHighest = Color(0xFFE2DDD3),
    outline = LightBorderDefault,
    outlineVariant = LightBorderSubtle,
    scrim = LightBgScrim,
    error = ColorRose,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

@Composable
fun SoundScopeTheme(
    themeMode: AppThemeMode = AppThemeMode.OBSIDIAN,
    dynamicColor: Boolean = false,
    language: AppLanguage = AppLanguage.EN,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val isLight = themeMode == AppThemeMode.LIGHT
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val colorScheme = when {
        useDynamic && isLight -> dynamicLightColorScheme(context)
        useDynamic && themeMode == AppThemeMode.OLED -> {
            dynamicDarkColorScheme(context).copy(
                background = OledBackground,
                surface = OledSurface,
                surfaceContainerLowest = OledBgApp,
                surfaceContainerLow = OledBackground,
                surfaceContainer = OledSurface
            )
        }
        useDynamic -> dynamicDarkColorScheme(context)
        themeMode == AppThemeMode.LIGHT -> SoundScopeLightColorScheme
        themeMode == AppThemeMode.OLED -> SoundScopeOledColorScheme
        else -> SoundScopeDarkColorScheme
    }

    val baseExtended = when (themeMode) {
        AppThemeMode.LIGHT -> LightExtendedColors
        AppThemeMode.OLED -> OledExtendedColors
        AppThemeMode.OBSIDIAN -> ObsidianExtendedColors
    }
    val extendedColors = if (useDynamic) {
        val dynBg = if (themeMode == AppThemeMode.OLED) OledBackground else colorScheme.background
        baseExtended.copy(
            bgApp = if (themeMode == AppThemeMode.OLED) OledBgApp else colorScheme.surfaceContainerLowest,
            background = dynBg,
            surface = colorScheme.surface,
            surfaceElevated = colorScheme.surfaceVariant,
            surfaceHighlight = colorScheme.surfaceContainerHighest,
            bgActive = colorScheme.surfaceContainerHighest,
            surfaceGlass = colorScheme.surface.copy(alpha = if (isLight) 0.84f else 0.78f),
            border = colorScheme.outline.copy(alpha = 0.24f),
            borderDefault = colorScheme.outline.copy(alpha = 0.24f),
            borderSubtle = colorScheme.outline.copy(alpha = 0.12f),
            borderStrong = colorScheme.outline.copy(alpha = 0.38f),
            primary = colorScheme.primary,
            primaryHover = colorScheme.secondary,
            primaryDim = colorScheme.primary.copy(alpha = 0.14f),
            onPrimary = colorScheme.onPrimary,
            ambientFallback = colorScheme.primary,
            textPrimary = colorScheme.onSurface,
            textSecondary = colorScheme.onSurfaceVariant
        )
    } else {
        baseExtended
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = isLight
            insetsController.isAppearanceLightNavigationBars = isLight
        }
    }

    CompositionLocalProvider(
        LocalAppStrings provides stringsFor(language),
        LocalSoundScopeColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SoundScopeTypography,
            content = content
        )
    }
}

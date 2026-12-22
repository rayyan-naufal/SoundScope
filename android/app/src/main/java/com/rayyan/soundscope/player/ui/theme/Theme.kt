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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.rayyan.soundscope.player.data.preferences.AppLanguage
import com.rayyan.soundscope.player.data.preferences.AppThemeMode
import com.rayyan.soundscope.player.ui.i18n.LocalAppStrings
import com.rayyan.soundscope.player.ui.i18n.stringsFor

@Immutable
data class SoundScopeExtendedColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighlight: Color,
    val border: Color,
    val primary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val isLight: Boolean
)

private val ObsidianExtendedColors = SoundScopeExtendedColors(
    background = SoundScopeBackground,
    surface = SoundScopeSurface,
    surfaceElevated = SoundScopeSurfaceElevated,
    surfaceHighlight = SoundScopeSurfaceHighlight,
    border = SoundScopeBorder,
    primary = SoundScopePrimary,
    textPrimary = TextPrimary,
    textSecondary = TextSecondary,
    textTertiary = TextTertiary,
    isLight = false
)

private val OledExtendedColors = SoundScopeExtendedColors(
    background = OledBackground,
    surface = OledSurface,
    surfaceElevated = OledSurfaceElevated,
    surfaceHighlight = OledSurfaceHighlight,
    border = OledBorder,
    primary = SoundScopePrimary,
    textPrimary = TextPrimary,
    textSecondary = TextSecondary,
    textTertiary = TextTertiary,
    isLight = false
)

private val LightExtendedColors = SoundScopeExtendedColors(
    background = LightBackground,
    surface = LightSurface,
    surfaceElevated = LightSurfaceElevated,
    surfaceHighlight = LightSurfaceHighlight,
    border = LightBorder,
    primary = LightPrimary,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textTertiary = LightTextTertiary,
    isLight = true
)

val LocalSoundScopeColors = staticCompositionLocalOf { ObsidianExtendedColors }

@Composable
fun soundScopeColors(): SoundScopeExtendedColors = LocalSoundScopeColors.current

private val SoundScopeDarkColorScheme = darkColorScheme(
    primary = SoundScopePrimary,
    onPrimary = Color(0xFF101114),
    primaryContainer = SoundScopePrimaryDark,
    onPrimaryContainer = Color(0xFF101114),
    secondary = SoundScopePrimaryLight,
    onSecondary = Color(0xFF101114),
    background = SoundScopeBackground,
    onBackground = TextPrimary,
    surface = SoundScopeSurface,
    onSurface = TextPrimary,
    surfaceVariant = SoundScopeSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = SoundScopeBorder,
    outlineVariant = SoundScopeSurfaceHighlight,
    error = ColorDanger,
    onError = Color.White,
    errorContainer = Color(0xFF3E1515),
    onErrorContainer = Color(0xFFFFD2D0)
)

private val SoundScopeOledColorScheme = darkColorScheme(
    primary = SoundScopePrimary,
    onPrimary = Color(0xFF000000),
    primaryContainer = SoundScopePrimaryDark,
    onPrimaryContainer = Color(0xFF000000),
    secondary = SoundScopePrimaryLight,
    onSecondary = Color(0xFF000000),
    background = OledBackground,
    onBackground = TextPrimary,
    surface = OledSurface,
    onSurface = TextPrimary,
    surfaceVariant = OledSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = OledBorder,
    outlineVariant = OledSurfaceHighlight,
    error = ColorDanger,
    onError = Color.White,
    errorContainer = Color(0xFF3E1515),
    onErrorContainer = Color(0xFFFFD2D0)
)

private val SoundScopeLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = SoundScopePrimaryDim,
    onPrimaryContainer = LightTextPrimary,
    secondary = SoundScopePrimary,
    onSecondary = Color.White,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorder,
    outlineVariant = LightSurfaceHighlight,
    error = ColorDanger,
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
                surface = OledSurface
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
        baseExtended.copy(
            background = if (themeMode == AppThemeMode.OLED) OledBackground else colorScheme.background,
            surface = colorScheme.surface,
            surfaceElevated = colorScheme.surfaceVariant,
            surfaceHighlight = colorScheme.outlineVariant,
            border = colorScheme.outline,
            primary = colorScheme.primary,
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
            val barColor = extendedColors.background.toArgb()
            window.statusBarColor = barColor
            window.navigationBarColor = barColor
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

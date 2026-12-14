package org.modafox.browser.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.preference.PreferenceManager

data class ThemeChrome(
    val background: Int,
    val statusBar: Int,
    val navigationBar: Int,
    val cardBackground: Int,
    val primary: Int,
    val lightStatusBar: Boolean,
    val lightNavigationBar: Boolean
)

fun resolveThemeChrome(context: Context, theme: String, accent: String, intensity: String): ThemeChrome {
    val safeAccent = if (accent.startsWith("custom:")) "material_you" else accent
    val r = resolveModaFoxTheme(context, theme, safeAccent, intensity)
    return ThemeChrome(
        background = r.background.toArgb(),
        statusBar = r.statusBar.toArgb(),
        navigationBar = r.navigationBar.toArgb(),
        cardBackground = r.cardBackground.toArgb(),
        primary = r.primary.toArgb(),
        lightStatusBar = r.isLight,
        lightNavigationBar = r.isLight
    )
}

data class ModaFoxColors(
    val background: Color,
    val onSurface: Color,
    val secondaryText: Color,
    val cardBackground: Color,
    val buttonBackground: Color,
    val surfaceVariant: Color,
    val popupBackground: Color,
    val primary: Color,
    val iconTint: Color,
    val divider: Color,
    val popupText: Color,
    val surface: Color,
    val buttonIconTint: Color,
    val popupStroke: Color,
    val popupCheck: Color,
    val onPrimary: Color,
    val colorError: Color,
    val colorErrorContainer: Color,
    val colorOnErrorContainer: Color,
    val buttonTextColor: Color,
    val addressBarColor: Color,
    val isLight: Boolean
)

val LocalModaFoxColors = compositionLocalOf<ModaFoxColors> {
    error("ModaFoxComposeTheme not applied")
}

private fun ModaFoxColors(resolved: ModaFoxResolvedTheme) = ModaFoxColors(
    background = resolved.background,
    onSurface = resolved.onSurface,
    secondaryText = resolved.secondaryText,
    cardBackground = resolved.cardBackground,
    buttonBackground = resolved.buttonBackground,
    surfaceVariant = resolved.surfaceVariant,
    popupBackground = resolved.popupBackground,
    primary = resolved.primary,
    iconTint = resolved.iconTint,
    divider = resolved.divider,
    popupText = resolved.popupText,
    surface = resolved.surface,
    buttonIconTint = resolved.buttonIconTint,
    popupStroke = resolved.popupStroke,
    popupCheck = resolved.popupCheck,
    onPrimary = resolved.onPrimary,
    colorError = resolved.error,
    colorErrorContainer = resolved.errorContainer,
    colorOnErrorContainer = resolved.onErrorContainer,
    buttonTextColor = resolved.buttonTextColor,
    addressBarColor = resolved.addressBar,
    isLight = resolved.isLight
)

fun resolveModaFoxColors(context: Context, isLight: Boolean, accent: String, intensity: String): ModaFoxColors {
    val safeAccent = if (accent.startsWith("custom:")) "material_you" else accent
    return ModaFoxColors(resolveModaFoxTheme(context, if (isLight) "light" else "dark", safeAccent, intensity))
}

/**
 * Resolves the user's active theme accent color formatted for the OS notification shade contrast.
 */
fun resolveNotificationAccentColor(context: Context): Int =
    resolveShadeColors(context).primary.toArgb()

/**
 * Resolves the active Material 3 error color formatted for the OS notification shade contrast.
 */
fun resolveNotificationErrorColor(context: Context): Int =
    resolveShadeColors(context).colorError.toArgb()

private fun resolveShadeColors(context: Context): ModaFoxColors {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val accent = prefs.getString("accent_color", "material_you") ?: "material_you"
    val intensity = prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
    return resolveModaFoxColors(context, !ThemeMode.isSystemDark(), accent, intensity)
}

@Composable
fun ModaFoxComposeTheme(theme: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val isLightTheme = rememberIsLightTheme(theme)
    val resolvedTheme = if (isLightTheme) "light" else "dark"
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val accent = prefs.getString("accent_color", "material_you") ?: "material_you"
    val intensity = prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"

    val modafoxColors = remember(resolvedTheme, accent, intensity) {
        resolveModaFoxColors(context, isLightTheme, accent, intensity)
    }

    val isLight = modafoxColors.isLight
    val base = if (isLight) lightColorScheme() else darkColorScheme()
    val colorScheme = base.copy(
        primary = modafoxColors.primary,
        onPrimary = modafoxColors.onPrimary,
        background = modafoxColors.background,
        onBackground = modafoxColors.onSurface,
        surface = modafoxColors.cardBackground,
        onSurface = modafoxColors.onSurface,
        surfaceVariant = modafoxColors.surfaceVariant,
        onSurfaceVariant = modafoxColors.secondaryText,
        error = modafoxColors.colorError,
        errorContainer = modafoxColors.colorErrorContainer,
        onErrorContainer = modafoxColors.colorOnErrorContainer
    )

    CompositionLocalProvider(LocalModaFoxColors provides modafoxColors) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}

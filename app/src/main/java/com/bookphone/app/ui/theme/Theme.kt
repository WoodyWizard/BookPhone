package com.bookphone.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.bookphone.app.data.prefs.AppThemeMode
import com.bookphone.app.data.prefs.ReaderThemeMode

// Editorial minimalist light palette (warm archival paper & terracotta accent)
private val LightColors = lightColorScheme(
    primary = Color(0xFFB55A38),
    onPrimary = Color(0xFFFFFBF7),
    primaryContainer = Color(0xFFF6E3D7),
    onPrimaryContainer = Color(0xFF471C0B),
    secondary = Color(0xFF5D534A),
    onSecondary = Color(0xFFFFFBF7),
    secondaryContainer = Color(0xFFEDE6DC),
    onSecondaryContainer = Color(0xFF28221D),
    tertiary = Color(0xFF3E6A58),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD9EAE2),
    onTertiaryContainer = Color(0xFF133326),
    background = Color(0xFFFAF7F2),
    onBackground = Color(0xFF1E1A17),
    surface = Color(0xFFFAF7F2),
    onSurface = Color(0xFF1E1A17),
    surfaceVariant = Color(0xFFF1ECE3),
    onSurfaceVariant = Color(0xFF665E57),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2EA),
    surfaceContainer = Color(0xFFF1ECE3),
    surfaceContainerHigh = Color(0xFFEAE3D8),
    outline = Color(0xFFD6CEC2),
    outlineVariant = Color(0xFFE7E0D5)
)

// Refined charcoal minimalist dark palette
private val DarkColors = darkColorScheme(
    primary = Color(0xFFE08B67),
    onPrimary = Color(0xFF2A1208),
    primaryContainer = Color(0xFF4B281B),
    onPrimaryContainer = Color(0xFFFCE4D8),
    secondary = Color(0xFFB8AFA4),
    onSecondary = Color(0xFF25211D),
    secondaryContainer = Color(0xFF2B2825),
    onSecondaryContainer = Color(0xFFE8E1D8),
    tertiary = Color(0xFF7CB89E),
    onTertiary = Color(0xFF0E291F),
    tertiaryContainer = Color(0xFF1D3B2F),
    onTertiaryContainer = Color(0xFFD5F0E3),
    background = Color(0xFF131316),
    onBackground = Color(0xFFEDE8E1),
    surface = Color(0xFF131316),
    onSurface = Color(0xFFEDE8E1),
    surfaceVariant = Color(0xFF202024),
    onSurfaceVariant = Color(0xFFA09990),
    surfaceContainerLowest = Color(0xFF0E0E10),
    surfaceContainerLow = Color(0xFF1A1A1E),
    surfaceContainer = Color(0xFF222227),
    surfaceContainerHigh = Color(0xFF2B2B31),
    outline = Color(0xFF414046),
    outlineVariant = Color(0xFF2C2C32)
)

data class ReaderPalette(
    val background: Color,
    val text: Color,
    val secondaryText: Color,
    val accent: Color,
    val highlightWord: Color,
    val highlightBg: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val isDark: Boolean,
    val label: String
)

fun ReaderThemeMode.toPalette(): ReaderPalette = when (this) {
    ReaderThemeMode.WARM_PAPER -> ReaderPalette(
        background = Color(0xFFFAF6EE),
        text = Color(0xFF1F1B18),
        secondaryText = Color(0xFF7A7168),
        accent = Color(0xFFB55A38),
        highlightWord = Color(0x55E39B56),
        highlightBg = Color(0x33E39B56),
        cardBg = Color(0xFFFFFDF9),
        cardBorder = Color(0xFFE5DDD0),
        isDark = false,
        label = "Paper"
    )
    ReaderThemeMode.SEPIA -> ReaderPalette(
        background = Color(0xFFF2E6D0),
        text = Color(0xFF2E2318),
        secondaryText = Color(0xFF7A6855),
        accent = Color(0xFFA24C2B),
        highlightWord = Color(0x55D4873F),
        highlightBg = Color(0x33D4873F),
        cardBg = Color(0xFFFAF1E1),
        cardBorder = Color(0xFFDECDB3),
        isDark = false,
        label = "Sepia"
    )
    ReaderThemeMode.NIGHT_SLATE -> ReaderPalette(
        background = Color(0xFF1B1C20),
        text = Color(0xFFDAD5CE),
        secondaryText = Color(0xFF8C8780),
        accent = Color(0xFFE08B67),
        highlightWord = Color(0x55E08B67),
        highlightBg = Color(0x38E08B67),
        cardBg = Color(0xFF24252B),
        cardBorder = Color(0xFF383A42),
        isDark = true,
        label = "Slate"
    )
    ReaderThemeMode.OLED_BLACK -> ReaderPalette(
        background = Color(0xFF000000),
        text = Color(0xFFCFCAC2),
        secondaryText = Color(0xFF7A7670),
        accent = Color(0xFFE08B67),
        highlightWord = Color(0x55E08B67),
        highlightBg = Color(0x38E08B67),
        cardBg = Color(0xFF141417),
        cardBorder = Color(0xFF2B2B30),
        isDark = true,
        label = "OLED"
    )
}

/**
 * Generates a matching Material 3 ColorScheme for modal sheets inside the Reader
 * so Appearance, Grammar X-Ray, TOC, and Bookmarks never flash bright cream in Dark/OLED reading mode.
 */
fun ReaderPalette.toModalColorScheme(): ColorScheme = if (isDark) {
    DarkColors.copy(
        primary = accent,
        background = background,
        surface = cardBg,
        onSurface = text,
        onBackground = text,
        onSurfaceVariant = secondaryText,
        surfaceContainerLow = Color(
            red = (cardBg.red * 1.15f).coerceAtMost(1f),
            green = (cardBg.green * 1.15f).coerceAtMost(1f),
            blue = (cardBg.blue * 1.15f).coerceAtMost(1f),
            alpha = 1f
        ),
        surfaceContainer = cardBg,
        surfaceContainerHigh = cardBorder,
        outlineVariant = cardBorder
    )
} else {
    LightColors.copy(
        primary = accent,
        background = background,
        surface = cardBg,
        onSurface = text,
        onBackground = text,
        onSurfaceVariant = secondaryText,
        surfaceContainerLow = background,
        surfaceContainerHigh = cardBorder.copy(alpha = 0.65f),
        outlineVariant = cardBorder
    )
}

@Composable
fun ReaderScopedTheme(
    palette: ReaderPalette,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = palette.toModalColorScheme(),
        typography = BookPhoneTypography,
        content = content
    )
}

@Composable
fun BookPhoneTheme(
    appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (appThemeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val view = LocalView.current
    DisposableEffect(view, darkTheme) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !darkTheme
        controller?.isAppearanceLightNavigationBars = !darkTheme
        onDispose {}
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = BookPhoneTypography,
        content = content
    )
}

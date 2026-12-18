package com.plenara.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.plenara.app.data.AppPreferences

private val PlenaraLight = lightColorScheme(
    primary = Color(0xFF0E5A63),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8EA),
    onPrimaryContainer = Color(0xFF06333A),
    secondary = Color(0xFF9A6A12),
    secondaryContainer = Color(0xFFF6E3B8),
    onSecondaryContainer = Color(0xFF3D2A02),
    background = Color(0xFFF7F5EF),
    surface = Color(0xFFF7F5EF),
    surfaceVariant = Color(0xFFE4E0D2),
    onSurfaceVariant = Color(0xFF3E443F),
)

private val PlenaraDark = darkColorScheme(
    primary = Color(0xFF7FD1C0),
    onPrimary = Color(0xFF06333A),
    primaryContainer = Color(0xFF0E4A52),
    onPrimaryContainer = Color(0xFFCDE8EA),
    secondary = Color(0xFFF2B33D),
    secondaryContainer = Color(0xFF5A4208),
    onSecondaryContainer = Color(0xFFF6E3B8),
    background = Color(0xFF0E1B1E),
    surface = Color(0xFF0E1B1E),
    surfaceVariant = Color(0xFF22363A),
    onSurfaceVariant = Color(0xFFC4D2CE),
)

/** Mixes [color] toward [other]; [fraction] 0 keeps [color], 1 yields [other]. */
private fun blend(color: Color, other: Color, fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = color.red + (other.red - color.red) * f,
        green = color.green + (other.green - color.green) * f,
        blue = color.blue + (other.blue - color.blue) * f,
        alpha = 1f,
    )
}

/**
 * Derives the primary family from the user's accent color on top of the
 * warm-neutral base scheme; secondary (amber) and surfaces stay as designed.
 */
private fun ColorScheme.withAccent(accent: Color, dark: Boolean): ColorScheme {
    val primary = if (dark) blend(accent, Color.White, 0.35f) else accent
    val onPrimary = if (primary.luminance() > 0.5f) Color.Black else Color.White
    val primaryContainer = if (dark) {
        blend(accent, background, 0.62f)
    } else {
        blend(accent, background, 0.80f)
    }
    val onPrimaryContainer = if (dark) {
        blend(accent, Color.White, 0.78f)
    } else {
        blend(accent, Color.Black, 0.55f)
    }
    return copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        surfaceTint = primary,
    )
}

@Composable
fun PlenaraTheme(prefs: AppPreferences, content: @Composable () -> Unit) {
    val dark = when (prefs.themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val colors = if (prefs.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        val rawAccent = Color(prefs.accentColor)
        // Tolerate accent values stored without an alpha channel.
        val accent = if (rawAccent.alpha == 0f) rawAccent.copy(alpha = 1f) else rawAccent
        val base = if (dark) PlenaraDark else PlenaraLight
        base.withAccent(accent, dark)
    }
    MaterialTheme(colorScheme = colors, content = content)
}

package com.plenara.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.plenara.app.data.AppPreferences

// ---- Telegram-inspired palette (original values in that spirit) ----
private val TelegramLight = lightColorScheme(
    primary = Color(0xFF2AABEE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFFDDE),
    onPrimaryContainer = Color(0xFF1A2E12),
    secondary = Color(0xFF5B7C99),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8EEF3),
    onSecondaryContainer = Color(0xFF24313D),
    tertiary = Color(0xFF3FA46A),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFF1F1F1),
    onSurfaceVariant = Color(0xFF707579),
    outline = Color(0xFFC7CBD1),
    outlineVariant = Color(0xFFE4E6E9),
    error = Color(0xFFDF3F40),
)

private val TelegramDark = darkColorScheme(
    primary = Color(0xFF2AABEE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2B5278),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF7F91A4),
    onSecondary = Color(0xFF0E1621),
    secondaryContainer = Color(0xFF242F3D),
    onSecondaryContainer = Color(0xFFD7E1EA),
    tertiary = Color(0xFF5DC08A),
    background = Color(0xFF0E1621),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF17212B),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF242F3D),
    onSurfaceVariant = Color(0xFF7F91A4),
    outline = Color(0xFF3A4756),
    outlineVariant = Color(0xFF242F3D),
    error = Color(0xFFFF595A),
)

// ---- Classic PLENARA palette (v0.2/v0.3 look, kept as a preset) ----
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

private val PlenaraShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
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

/** Derives the primary family from the user's accent color. */
private fun ColorScheme.withAccent(accent: Color, dark: Boolean): ColorScheme {
    val primary = if (dark) blend(accent, Color.White, 0.18f) else accent
    val onPrimary = if (primary.luminance() > 0.55f) Color.Black else Color.White
    val primaryContainer = if (dark) {
        blend(accent, background, 0.55f)
    } else {
        blend(accent, Color(0xFFEFFDDE), 0.72f)
    }
    val onPrimaryContainer = if (dark) {
        blend(accent, Color.White, 0.82f)
    } else {
        blend(accent, Color.Black, 0.62f)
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
        val accent = if (rawAccent.alpha == 0f) rawAccent.copy(alpha = 1f) else rawAccent
        val base = when (prefs.stylePreset) {
            "classic" -> if (dark) PlenaraDark else PlenaraLight
            // "telegram" and "custom" share the flat blue-grey surfaces;
            // custom simply leans harder on the user's accent below.
            else -> if (dark) TelegramDark else TelegramLight
        }
        // The preset's own primary stands unless the user picked another accent.
        val presetPrimary = base.primary
        val accentIsPreset = accent == Color(0xFF2AABEE) || accent == Color(0xFF0E5A63)
        if (accentIsPreset && prefs.stylePreset != "custom") {
            base.copy(surfaceTint = presetPrimary)
        } else {
            base.withAccent(accent, dark)
        }
    }
    MaterialTheme(colorScheme = colors, shapes = PlenaraShapes, content = content)
}

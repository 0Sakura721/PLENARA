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
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.plenara.app.data.AppPreferences
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDFF3E4),
    onTertiaryContainer = Color(0xFF12351F),
    // v0.7.0 light warmth: warm paper backdrop, white cards float above it.
    background = Color(0xFFFAF5EC),
    onBackground = Color(0xFF1B1A17),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1A17),
    surfaceVariant = Color(0xFFF1EADF),
    onSurfaceVariant = Color(0xFF6E6A5E),
    surfaceDim = Color(0xFFEDE4D3),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFCF8F1),
    surfaceContainer = Color(0xFFF6EFE2),
    surfaceContainerHigh = Color(0xFFF0E7D5),
    surfaceContainerHighest = Color(0xFFE9DEC9),
    inverseSurface = Color(0xFF2B2A26),
    inverseOnSurface = Color(0xFFFAF5EC),
    inversePrimary = Color(0xFF8FD3F7),
    outline = Color(0xFFC9BFA9),
    outlineVariant = Color(0xFFE6DCC8),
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
    onTertiary = Color(0xFF0B2417),
    tertiaryContainer = Color(0xFF1E4630),
    onTertiaryContainer = Color(0xFFCDEED9),
    // v0.7.0 dark depth: background stays #0E1621 (matches the cold-start
    // window background in themes.xml); surfaces step up tonally instead
    // of one flat black/blue plane.
    background = Color(0xFF0E1621),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF16202B),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF243447),
    onSurfaceVariant = Color(0xFF8FA3B8),
    surfaceDim = Color(0xFF0B121B),
    surfaceBright = Color(0xFF2A3B4D),
    surfaceContainerLowest = Color(0xFF0A1119),
    surfaceContainerLow = Color(0xFF121C27),
    surfaceContainer = Color(0xFF1A2634),
    surfaceContainerHigh = Color(0xFF223140),
    surfaceContainerHighest = Color(0xFF2A3B4D),
    inverseSurface = Color(0xFFE8EEF3),
    inverseOnSurface = Color(0xFF16202B),
    inversePrimary = Color(0xFF0B6FA4),
    outline = Color(0xFF3A4A5C),
    outlineVariant = Color(0xFF2B3A4A),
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
    tertiary = Color(0xFF7A4E8C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBDFF2),
    onTertiaryContainer = Color(0xFF2E1738),
    background = Color(0xFFF7F1E3),
    surface = Color(0xFFFFFCF4),
    surfaceVariant = Color(0xFFE9E1CC),
    onSurfaceVariant = Color(0xFF4A4638),
    surfaceDim = Color(0xFFE7DCC2),
    surfaceBright = Color(0xFFFFFCF4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF6E9),
    surfaceContainer = Color(0xFFF3EBD6),
    surfaceContainerHigh = Color(0xFFECE0C4),
    surfaceContainerHighest = Color(0xFFE2D3B0),
    outline = Color(0xFFB7AB8C),
    outlineVariant = Color(0xFFDDD2B4),
)

private val PlenaraDark = darkColorScheme(
    primary = Color(0xFF7FD1C0),
    onPrimary = Color(0xFF06333A),
    primaryContainer = Color(0xFF0E4A52),
    onPrimaryContainer = Color(0xFFCDE8EA),
    secondary = Color(0xFFF2B33D),
    secondaryContainer = Color(0xFF5A4208),
    onSecondaryContainer = Color(0xFFF6E3B8),
    tertiary = Color(0xFFC9A7E0),
    onTertiary = Color(0xFF2E1738),
    tertiaryContainer = Color(0xFF452A5C),
    onTertiaryContainer = Color(0xFFEBDFF2),
    background = Color(0xFF0C171A),
    surface = Color(0xFF142327),
    surfaceVariant = Color(0xFF22363A),
    onSurfaceVariant = Color(0xFFC4D2CE),
    surfaceDim = Color(0xFF081214),
    surfaceBright = Color(0xFF2A444A),
    surfaceContainerLowest = Color(0xFF070F11),
    surfaceContainerLow = Color(0xFF101E21),
    surfaceContainer = Color(0xFF182B2F),
    surfaceContainerHigh = Color(0xFF20383D),
    surfaceContainerHighest = Color(0xFF2A444A),
    outline = Color(0xFF3E5A60),
    outlineVariant = Color(0xFF2A3F44),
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
    // Secondary / tertiary accents rotate around the accent hue, so any
    // DIY accent produces a coherent gradient trio (see accentGradient).
    val secondary = accent.shiftHue(42f).let {
        if (dark) blend(it, Color.White, 0.12f) else it
    }
    val tertiary = accent.shiftHue(-38f).let {
        if (dark) blend(it, Color.White, 0.12f) else it
    }
    fun containerOf(color: Color): Color = if (dark) {
        blend(color, background, 0.58f)
    } else {
        blend(color, Color(0xFFFAF5EC), 0.78f)
    }
    fun onContainerOf(color: Color): Color = if (dark) {
        blend(color, Color.White, 0.82f)
    } else {
        blend(color, Color.Black, 0.62f)
    }
    fun onColorOf(color: Color): Color =
        if (color.luminance() > 0.55f) Color.Black else Color.White
    return copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onColorOf(secondary),
        secondaryContainer = containerOf(secondary),
        onSecondaryContainer = onContainerOf(secondary),
        tertiary = tertiary,
        onTertiary = onColorOf(tertiary),
        tertiaryContainer = containerOf(tertiary),
        onTertiaryContainer = onContainerOf(tertiary),
        surfaceTint = primary,
    )
}

/**
 * Rotates this color's hue by [degrees] (HSL space, alpha preserved).
 * Used to derive harmonious secondary/tertiary accents from the user's
 * DIY accent color.
 */
fun Color.shiftHue(degrees: Float): Color {
    val r = red
    val g = green
    val b = blue
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val lightness = (maxC + minC) / 2f
    val delta = maxC - minC
    if (delta < 0.0001f) return this
    val saturation = if (lightness > 0.5f) {
        delta / (2f - maxC - minC)
    } else {
        delta / (maxC + minC)
    }
    var hue = when (maxC) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    if (hue < 0f) hue += 360f
    hue = ((hue + degrees) % 360f + 360f) % 360f
    val chroma = (1f - abs(2f * lightness - 1f)) * saturation
    val x = chroma * (1f - abs((hue / 60f) % 2f - 1f))
    val m = lightness - chroma / 2f
    val (rr, gg, bb) = when {
        hue < 60f -> Triple(chroma, x, 0f)
        hue < 120f -> Triple(x, chroma, 0f)
        hue < 180f -> Triple(0f, chroma, x)
        hue < 240f -> Triple(0f, x, chroma)
        hue < 300f -> Triple(x, 0f, chroma)
        else -> Triple(chroma, 0f, x)
    }
    return Color(
        red = (rr + m).coerceIn(0f, 1f),
        green = (gg + m).coerceIn(0f, 1f),
        blue = (bb + m).coerceIn(0f, 1f),
        alpha = alpha,
    )
}

// ---------------------------------------------------------------------------
// v0.7.0 reusable gradient / section-accent helpers for screens.
// Brushes are cheap value objects; the remember* variants cache them keyed
// by the scheme colors so recompositions reuse one instance. No blur, no
// per-frame allocation beyond the cached brush.
// ---------------------------------------------------------------------------

/** Accent trio (primary -> tertiary -> secondary) for gradient fills. */
fun ColorScheme.accentGradientColors(): List<Color> =
    listOf(primary, tertiary, secondary)

/** Diagonal accent gradient brush from this scheme's accent trio. */
fun ColorScheme.accentGradient(): Brush = Brush.linearGradient(
    colors = accentGradientColors(),
    start = Offset.Zero,
    end = Offset.Infinite,
)

/** Cached [accentGradient] for the current [MaterialTheme] scheme. */
@Composable
fun rememberAccentGradient(): Brush {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme.primary, scheme.secondary, scheme.tertiary) {
        scheme.accentGradient()
    }
}

/**
 * Vertical tonal-depth brush: background at the top easing into the low
 * container tone. Gives dark screens layered depth (and light screens a
 * warm falloff) without any blur or image asset.
 */
fun ColorScheme.surfaceGradient(): Brush = Brush.verticalGradient(
    colors = listOf(background, surfaceContainerLow, background),
)

/** Cached [surfaceGradient] for the current [MaterialTheme] scheme. */
@Composable
fun rememberSurfaceGradient(): Brush {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme.background, scheme.surfaceContainerLow) {
        scheme.surfaceGradient()
    }
}

/**
 * [count] harmonious section accent colors derived from [base] by even hue
 * rotation, lightened on dark backgrounds / deepened on light ones so
 * chips, icons and progress rings stay legible in both themes.
 */
fun sectionAccentColors(base: Color, dark: Boolean, count: Int = 6): List<Color> {
    if (count <= 0) return emptyList()
    val step = 360f / count
    return List(count) { index ->
        val rotated = base.shiftHue(step * index)
        if (dark) {
            blend(rotated, Color.White, 0.16f)
        } else {
            blend(rotated, Color.Black, 0.08f)
        }
    }
}

/** Cached [sectionAccentColors] from the current scheme's primary. */
@Composable
fun rememberSectionAccents(count: Int = 6): List<Color> {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    return remember(scheme.primary, dark, count) {
        sectionAccentColors(scheme.primary, dark, count)
    }
}

@Composable
fun PlenaraTheme(prefs: AppPreferences, content: @Composable () -> Unit) {
    val dark = when (prefs.themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    // v0.7.0 PERF: memoize the derived ColorScheme so recompositions keep a
    // stable instance (MaterialTheme consumers can skip) instead of
    // re-blending accent colors on every frame. All surfaces in the
    // palettes above are fully opaque, so no alpha compositing cost.
    // NOTE: the chat doodle backdrop lives in ui/Adaptive.kt (not Theme.kt).
    val colors = remember(
        dark,
        prefs.useDynamicColor,
        prefs.accentColor,
        prefs.stylePreset,
    ) {
        computeColors(prefs, dark, context)
    }
    MaterialTheme(colorScheme = colors, shapes = PlenaraShapes, content = content)
}

private fun computeColors(
    prefs: AppPreferences,
    dark: Boolean,
    context: android.content.Context,
): ColorScheme =
    if (prefs.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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

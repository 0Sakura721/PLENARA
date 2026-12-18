package com.plenara.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.plenara.app.data.AppPreferences
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ===========================================================================
// PLENARA design language v0.9.0 — "墨与极光" (Ink & Aurora).
//
// Principles (original implementation, principles borrowed from Linear/Arc
// restraint, Telegram information density, Material You tonal systems):
//  - Ink first: near-black blue-grey surfaces in 5 tonal steps; light theme
//    is porcelain, not warm paper. Depth comes from tone + hairline borders,
//    never from heavy shadows or saturated fills.
//  - One luminous accent (user DIY) drives primary/secondary/tertiary via
//    HSL derivation with saturation/lightness clamping, so ANY accent the
//    user picks stays legible and harmonious in both themes.
//  - Type does the hierarchy work: tight display sizes, semibold titles,
//    tabular numerals for stats. Generous radius (20dp cards), hairlines.
// ===========================================================================

private val InkDark = darkColorScheme(
    primary = Color(0xFF5EA8FF),
    onPrimary = Color(0xFF04101F),
    primaryContainer = Color(0xFF16324F),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF9DB4D0),
    onSecondary = Color(0xFF0B1420),
    secondaryContainer = Color(0xFF1E2A3A),
    onSecondaryContainer = Color(0xFFD9E4F2),
    tertiary = Color(0xFF6FD3B5),
    onTertiary = Color(0xFF05241A),
    tertiaryContainer = Color(0xFF14382C),
    onTertiaryContainer = Color(0xFFCFF2E4),
    background = Color(0xFF090D15),
    onBackground = Color(0xFFF2F4F8),
    surface = Color(0xFF121826),
    onSurface = Color(0xFFF2F4F8),
    surfaceVariant = Color(0xFF222B3D),
    onSurfaceVariant = Color(0xFFADB9CC),
    surfaceDim = Color(0xFF07090D),
    surfaceBright = Color(0xFF2A3142),
    surfaceContainerLowest = Color(0xFF06080B),
    surfaceContainerLow = Color(0xFF111827),
    surfaceContainer = Color(0xFF17202F),
    surfaceContainerHigh = Color(0xFF202B3D),
    surfaceContainerHighest = Color(0xFF2B3850),
    inverseSurface = Color(0xFFE9EDF4),
    inverseOnSurface = Color(0xFF141922),
    inversePrimary = Color(0xFF0B5FA5),
    outline = Color(0xFF46536E),
    outlineVariant = Color(0xFF2A3549),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2A0505),
    errorContainer = Color(0xFF4A1618),
    onErrorContainer = Color(0xFFFFD9D9),
    scrim = Color(0xFF000000),
)

// v0.11.2 anti-washout pass: the porcelain base deepens one step and
// every tonal step below the white card separates further, so cards,
// tracks and hairlines read on the aurora backdrop instead of melting
// into it. Measured (WCAG ratio): white card vs background 1.12->1.19,
// outlineVariant hairline on white 1.51->1.95, outline on background
// 2.23->3.06, onSurfaceVariant on background 6.82->7.63, primary on
// primaryContainer 4.14->4.97. InkDark is unchanged (墨与极光).
private val PorcelainLight = lightColorScheme(
    primary = Color(0xFF0A62BC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFB),
    onPrimaryContainer = Color(0xFF0A2E52),
    secondary = Color(0xFF46586E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9E1EC),
    onSecondaryContainer = Color(0xFF1E2E3E),
    tertiary = Color(0xFF0C6E54),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBFE9D4),
    onTertiaryContainer = Color(0xFF07392A),
    background = Color(0xFFF2EBDD),
    onBackground = Color(0xFF171A21),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171A21),
    surfaceVariant = Color(0xFFE2D8C2),
    onSurfaceVariant = Color(0xFF3E495E),
    surfaceDim = Color(0xFFD8C9A8),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEAE0CB),
    surfaceContainerHigh = Color(0xFFE0D2B4),
    surfaceContainerHighest = Color(0xFFD3C29C),
    inverseSurface = Color(0xFF1B212C),
    inverseOnSurface = Color(0xFFF2F4F8),
    inversePrimary = Color(0xFF8FC2F5),
    outline = Color(0xFF7C8798),
    outlineVariant = Color(0xFFC4B99F),
    error = Color(0xFFC62F3B),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDF),
    onErrorContainer = Color(0xFF5A1016),
    scrim = Color(0xFF000000),
)

// Classic preset: the v0.2 teal identity, re-toned onto the same ink /
// porcelain surface system so it no longer looks like a different app.
private val ClassicDark = InkDark.copy(
    primary = Color(0xFF6FD3C0),
    onPrimary = Color(0xFF04241E),
    primaryContainer = Color(0xFF123A34),
    onPrimaryContainer = Color(0xFFCFF2E9),
    secondary = Color(0xFFF2C063),
    onSecondary = Color(0xFF2A1A02),
    secondaryContainer = Color(0xFF453208),
    onSecondaryContainer = Color(0xFFF7E3BC),
    tertiary = Color(0xFFC9A7E8),
    onTertiary = Color(0xFF2A173E),
    tertiaryContainer = Color(0xFF37244E),
    onTertiaryContainer = Color(0xFFEBDFF7),
    surfaceTint = Color(0xFF6FD3C0),
)

private val ClassicLight = PorcelainLight.copy(
    primary = Color(0xFF0E5A63),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8EA),
    onPrimaryContainer = Color(0xFF06333A),
    secondary = Color(0xFF8A5E0E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6E3B8),
    onSecondaryContainer = Color(0xFF3D2A02),
    tertiary = Color(0xFF6E4390),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBDFF2),
    onTertiaryContainer = Color(0xFF2E1738),
    surfaceTint = Color(0xFF0E5A63),
)

private val PlenaraShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Type scale: hierarchy from weight/size/tracking on the system font.
 * Label styles carry tabular numerals so stats, timers and token counts
 * align instead of jittering while streaming.
 */
private val PlenaraTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 36.sp,
        lineHeight = 42.sp, letterSpacing = (-0.8).sp,
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 30.sp,
        lineHeight = 36.sp, letterSpacing = (-0.6).sp,
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 26.sp,
        lineHeight = 32.sp, letterSpacing = (-0.4).sp,
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 26.sp,
        lineHeight = 32.sp, letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 23.sp,
        lineHeight = 29.sp, letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 20.sp,
        lineHeight = 26.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 19.sp,
        lineHeight = 25.sp, letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
        lineHeight = 22.sp, letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 25.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        lineHeight = 18.sp, fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
        lineHeight = 16.sp, letterSpacing = 0.3.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 11.sp,
        lineHeight = 14.sp, letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
    ),
)

// ---------------------------------------------------------------------------
// Color math (manual; Color.VectorConverter is unavailable in this BOM).
// ---------------------------------------------------------------------------

/** Mixes [color] toward [other]; [fraction] 0 keeps [color], 1 yields [other]. */
internal fun blendColor(color: Color, other: Color, fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = color.red + (other.red - color.red) * f,
        green = color.green + (other.green - color.green) * f,
        blue = color.blue + (other.blue - color.blue) * f,
        alpha = 1f,
    )
}

private data class Hsl(val h: Float, val s: Float, val l: Float)

private fun Color.toHsl(): Hsl {
    val maxC = max(red, max(green, blue))
    val minC = min(red, min(green, blue))
    val lightness = (maxC + minC) / 2f
    val delta = maxC - minC
    if (delta < 0.0001f) return Hsl(0f, 0f, lightness)
    val saturation = if (lightness > 0.5f) {
        delta / (2f - maxC - minC)
    } else {
        delta / (maxC + minC)
    }
    var hue = when (maxC) {
        red -> 60f * (((green - blue) / delta) % 6f)
        green -> 60f * ((blue - red) / delta + 2f)
        else -> 60f * ((red - green) / delta + 4f)
    }
    if (hue < 0f) hue += 360f
    return Hsl(hue, saturation.coerceIn(0f, 1f), lightness)
}

private fun hslToColor(hsl: Hsl, alpha: Float = 1f): Color {
    val hue = ((hsl.h % 360f) + 360f) % 360f
    val s = hsl.s.coerceIn(0f, 1f)
    val l = hsl.l.coerceIn(0f, 1f)
    val chroma = (1f - abs(2f * l - 1f)) * s
    val x = chroma * (1f - abs((hue / 60f) % 2f - 1f))
    val m = l - chroma / 2f
    val (r, g, b) = when {
        hue < 60f -> Triple(chroma, x, 0f)
        hue < 120f -> Triple(x, chroma, 0f)
        hue < 180f -> Triple(0f, chroma, x)
        hue < 240f -> Triple(0f, x, chroma)
        hue < 300f -> Triple(x, 0f, chroma)
        else -> Triple(chroma, 0f, x)
    }
    return Color(
        red = (r + m).coerceIn(0f, 1f),
        green = (g + m).coerceIn(0f, 1f),
        blue = (b + m).coerceIn(0f, 1f),
        alpha = alpha,
    )
}

/** Rotates this color's hue by [degrees] (HSL space, alpha preserved). */
fun Color.shiftHue(degrees: Float): Color {
    val hsl = toHsl()
    if (hsl.s < 0.001f) return this
    return hslToColor(hsl.copy(h = hsl.h + degrees), alpha)
}

/**
 * Tames a raw user accent into a usable primary: saturation is pulled into
 * a vivid-but-not-neon band and lightness is clamped per theme, so a pale
 * yellow or near-black pick still reads as a deliberate accent.
 */
internal fun Color.tamedAccent(dark: Boolean): Color {
    val hsl = toHsl()
    val s = when {
        hsl.s < 0.08f -> 0.10f // greys stay near-neutral on purpose
        else -> hsl.s.coerceIn(0.42f, 0.88f)
    }
    val l = if (dark) hsl.l.coerceIn(0.60f, 0.76f) else hsl.l.coerceIn(0.32f, 0.45f)
    return hslToColor(Hsl(hsl.h, s, l))
}

private fun onColorOf(color: Color): Color =
    if (color.luminance() > 0.42f) Color(0xFF0B0E14) else Color.White

/** Derives the full accent family from the user's accent color. */
private fun ColorScheme.withAccent(accent: Color, dark: Boolean): ColorScheme {
    val primary = accent.tamedAccent(dark)
    val secondary = accent.shiftHue(38f).tamedAccent(dark)
    val tertiary = accent.shiftHue(-34f).tamedAccent(dark)
    fun containerOf(color: Color): Color = if (dark) {
        blendColor(color, background, 0.72f)
    } else {
        blendColor(color, Color.White, 0.84f)
    }
    fun onContainerOf(color: Color): Color = if (dark) {
        blendColor(color, Color.White, 0.78f)
    } else {
        blendColor(color, Color.Black, 0.58f)
    }
    return copy(
        primary = primary,
        onPrimary = onColorOf(primary),
        primaryContainer = containerOf(primary),
        onPrimaryContainer = onContainerOf(primary),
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

// ---------------------------------------------------------------------------
// Gradient / section-accent helpers (API kept from v0.7.0).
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
 * Vertical tonal-depth brush: background easing through the low container
 * tone and back. Layered depth without blur or image assets.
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
 * rotation, tamed per theme so chips and rings stay legible.
 */
fun sectionAccentColors(base: Color, dark: Boolean, count: Int = 6): List<Color> {
    if (count <= 0) return emptyList()
    val step = 360f / count
    return List(count) { index ->
        base.shiftHue(step * index).tamedAccent(dark)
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

/** True when the current scheme is a dark one (for tonal decisions). */
@Composable
fun rememberIsDarkScheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable
fun PlenaraTheme(prefs: AppPreferences, content: @Composable () -> Unit) {
    val dark = when (prefs.themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    // Memoized so recompositions keep a stable ColorScheme instance.
    val colors = remember(
        dark,
        prefs.useDynamicColor,
        prefs.accentColor,
        prefs.stylePreset,
    ) {
        computeColors(prefs, dark, context)
    }
    // v0.10.2: system-bar icons follow the IN-APP theme, not the
    // system uiMode. enableEdgeToEdge() alone keyed off the system
    // setting, so an in-app light theme on a dark-mode phone showed
    // white status-bar icons on a porcelain background (invisible).
    val view = LocalView.current
    val barBackground = colors.background
    SideEffect {
        if (!view.isInEditMode) {
            var ctx: android.content.Context? = view.context
            while (ctx is ContextWrapper && ctx !is Activity) {
                ctx = ctx.baseContext
            }
            val window = (ctx as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
                // Keep the window backdrop in sync so overscroll /
                // rotation never flashes a mismatched color.
                window.decorView.setBackgroundColor(barBackground.toArgb())
            }
        }
    }
    MaterialTheme(
        colorScheme = colors,
        shapes = PlenaraShapes,
        typography = PlenaraTypography,
        content = content,
    )
}

private fun computeColors(
    prefs: AppPreferences,
    dark: Boolean,
    context: android.content.Context,
): ColorScheme =
    if (prefs.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Dynamic color keeps the wallpaper hue but sits on our ink /
        // porcelain surfaces, so the app identity survives the wallpaper.
        val dynamic =
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        val base = if (dark) InkDark else PorcelainLight
        base.withAccent(dynamic.primary, dark)
    } else {
        val rawAccent = Color(prefs.accentColor)
        val accent = if (rawAccent.alpha == 0f) rawAccent.copy(alpha = 1f) else rawAccent
        val base = when (prefs.stylePreset) {
            "classic" -> if (dark) ClassicDark else ClassicLight
            // "telegram" is the historical name of the default preset; in
            // v0.9.0 it renders the Ink & Aurora design. "custom" leans on
            // the user's accent through the same derivation.
            else -> if (dark) InkDark else PorcelainLight
        }
        val accentIsPreset = accent == Color(0xFF2AABEE) || accent == Color(0xFF0E5A63)
        if (accentIsPreset && prefs.stylePreset != "custom") {
            base.copy(surfaceTint = base.primary)
        } else {
            base.withAccent(accent, dark)
        }
    }

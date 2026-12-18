package com.plenara.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ===========================================================================
// PLENARA design system v0.9.0 — shared tokens & components ("墨与极光").
// Every screen builds from these; per-screen one-off styles are retired.
// No icon font dependency exists in this project, so icons are original
// Canvas line drawings on a 24-unit grid, one stroke weight everywhere.
// ===========================================================================

/** Spacing / radius tokens. Screens use these instead of magic numbers. */
object PDim {
    val pageH = 16.dp
    val cardPad = 16.dp
    val gapXs = 4.dp
    val gapS = 8.dp
    val gapM = 12.dp
    val gapL = 16.dp
    val gapXl = 24.dp
    val gapXxl = 32.dp
    // Section rhythm: generous air above a group, tight to its card.
    val sectionTop = 22.dp
    val sectionBottom = 10.dp
    val radiusXs = 10.dp
    val radiusS = 12.dp
    val radiusM = 16.dp
    val radiusL = 20.dp
    val radiusXl = 26.dp
    // 0.8dp: at 0.7dp the light hairline antialiased into the
    // porcelain backdrop (v0.11.2 anti-washout pass).
    val hairline = 0.8.dp
    // Card outline: a full step above the hairline in light theme.
    val cardBorder = 1.dp
}

// Semantic colors, tuned per theme (ColorScheme has no success/warning).
val ColorScheme.successColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFF4CC38A) else Color(0xFF1E7A46)
val ColorScheme.warningColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFFF5B84C) else Color(0xFF8A5604)
val ColorScheme.infoColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFF6CB2F5) else Color(0xFF0B5FA5)

// v0.10.2 section identity colors: each feature area owns a hue so
// pages read at a glance instead of one washed accent everywhere.
// Fixed semantic hues (tuned per theme), independent of the DIY accent.
val ColorScheme.reviewColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFF3ECF8E) else Color(0xFF0E7351)
val ColorScheme.wrongColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFFFF9E57) else Color(0xFFB34F0E)
val ColorScheme.growthColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFFB79CFF) else Color(0xFF6D4AC8)
val ColorScheme.sourcesColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFF45C8D8) else Color(0xFF0B6E7D)

/**
 * Aurora page backdrop (v0.10.2): warm porcelain / ink base with two
 * soft accent light pools (top-end primary, bottom-start tertiary)
 * plus a faint warm secondary glow. Drawn once per size/theme via
 * drawBehind — no animation, no per-frame cost (perf red-lines).
 */
@Composable
fun Modifier.auroraBackdrop(): Modifier {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val base = scheme.background
    // v0.11.2: light pools drop ~40% and shrink toward the corners.
    // At 0.16/0.13/0.10 over near-white porcelain the glow lifted the
    // whole page toward white and erased card edges mid-screen; the
    // centre now stays clean porcelain so cards keep their contrast.
    // Dark pools are unchanged (glow on ink is the identity).
    val poolA = scheme.primary.copy(alpha = if (dark) 0.20f else 0.10f)
    val poolB = scheme.tertiary.copy(alpha = if (dark) 0.16f else 0.08f)
    val poolC = scheme.secondary.copy(alpha = if (dark) 0.10f else 0.05f)
    return this.drawBehind {
        drawRect(base)
        val r = size.maxDimension * (if (dark) 0.72f else 0.60f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(poolA, Color.Transparent),
                center = Offset(size.width * 1.02f, -size.height * 0.06f),
                radius = r,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(poolB, Color.Transparent),
                center = Offset(-size.width * 0.08f, size.height * 1.02f),
                radius = r,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(poolC, Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.34f),
                radius = r * 0.62f,
            ),
        )
    }
}

/**
 * Progress bar without the Material stop-dot (v0.10.2): gradient fill
 * with round caps over a soft track; zero progress still shows a
 * small nub so the bar never reads as a stray hairline.
 */
@Composable
fun PProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val fraction = progress.coerceIn(0f, 1f)
    val fillBrush = remember(color) {
        Brush.horizontalGradient(listOf(color, color.shiftHue(-26f)))
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceAtLeast(0.035f))
                .height(height)
                .clip(CircleShape)
                .background(fillBrush),
        )
    }
}

/** Original line-icon set. One visual voice: 1.8-unit round-cap strokes. */
enum class PIconKind {
    Model, Agent, Learn, Appearance, Data, About, Search, ChevronRight,
    Back, Growth, Sources, Check, Plus, Globe, Code, Shield, Flame,
    Book, Cards, Target, Spark, Moon, Database, Sliders,
    // v0.11.0: section-semantic icons replacing single-glyph chips
    Key, Thinking, Wrench, Bell, Calendar, Orbit, Image, Tutor,
    Message, Refresh, Download, Plug, Quiz, PlanList, WrongMark,
    Repeat, Compass, Toggle, WidgetGrid, Note, Chart, Clock,
    Wallet, Eye, Lock, Mic, Send, Star, Flag,
}

@Composable
fun PIcon(
    kind: PIconKind,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 22.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val stroke = Stroke(
            width = 1.8f * u,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = 1.8f * u, cap = StrokeCap.Round)
        fun circle(cx: Float, cy: Float, r: Float, filled: Boolean = false) {
            if (filled) {
                drawCircle(color, r * u, p(cx, cy))
            } else {
                drawCircle(color, r * u, p(cx, cy), style = stroke)
            }
        }
        fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) =
            drawRoundRect(
                color = color,
                topLeft = p(x, y),
                size = Size(w * u, h * u),
                cornerRadius = CornerRadius(r * u, r * u),
                style = stroke,
            )
        fun path(block: Path.() -> Unit) {
            val path = Path().apply(block)
            drawPath(path, color, style = stroke)
        }
        when (kind) {
            PIconKind.Model -> { // chip
                roundRect(7f, 7f, 10f, 10f, 2.5f)
                circle(12f, 12f, 2.2f)
                line(9.5f, 4f, 9.5f, 7f); line(14.5f, 4f, 14.5f, 7f)
                line(9.5f, 17f, 9.5f, 20f); line(14.5f, 17f, 14.5f, 20f)
                line(4f, 9.5f, 7f, 9.5f); line(4f, 14.5f, 7f, 14.5f)
                line(17f, 9.5f, 20f, 9.5f); line(17f, 14.5f, 20f, 14.5f)
            }
            PIconKind.Agent -> { // bolt in orbit
                path {
                    moveTo(13f * u, 3.5f * u)
                    lineTo(6.5f * u, 13.5f * u)
                    lineTo(11f * u, 13.5f * u)
                    lineTo(10f * u, 20.5f * u)
                    lineTo(17.5f * u, 10.5f * u)
                    lineTo(12.8f * u, 10.5f * u)
                    close()
                }
            }
            PIconKind.Learn, PIconKind.Book -> { // open book
                path {
                    moveTo(12f * u, 6f * u)
                    cubicTo(9.5f * u, 4.2f * u, 6f * u, 4f * u, 4f * u, 4.6f * u)
                    lineTo(4f * u, 19f * u)
                    cubicTo(6f * u, 18.4f * u, 9.5f * u, 18.6f * u, 12f * u, 20.2f * u)
                    cubicTo(14.5f * u, 18.6f * u, 18f * u, 18.4f * u, 20f * u, 19f * u)
                    lineTo(20f * u, 4.6f * u)
                    cubicTo(18f * u, 4f * u, 14.5f * u, 4.2f * u, 12f * u, 6f * u)
                    close()
                }
                line(12f, 6f, 12f, 20.2f)
            }
            PIconKind.Appearance -> { // droplet / palette
                path {
                    moveTo(12f * u, 3.5f * u)
                    cubicTo(12f * u, 3.5f * u, 5.5f * u, 10.5f * u, 5.5f * u, 14.5f * u)
                    cubicTo(5.5f * u, 18.2f * u, 8.4f * u, 20.5f * u, 12f * u, 20.5f * u)
                    cubicTo(15.6f * u, 20.5f * u, 18.5f * u, 18.2f * u, 18.5f * u, 14.5f * u)
                    cubicTo(18.5f * u, 10.5f * u, 12f * u, 3.5f * u, 12f * u, 3.5f * u)
                    close()
                }
                circle(9.6f, 14.8f, 1.1f, filled = true)
            }
            PIconKind.Data, PIconKind.Database -> { // stacked layers
                path {
                    moveTo(12f * u, 3.8f * u)
                    lineTo(20.5f * u, 8f * u)
                    lineTo(12f * u, 12.2f * u)
                    lineTo(3.5f * u, 8f * u)
                    close()
                }
                path {
                    moveTo(4.2f * u, 12.6f * u)
                    lineTo(12f * u, 16.4f * u)
                    lineTo(19.8f * u, 12.6f * u)
                }
                path {
                    moveTo(4.2f * u, 16.8f * u)
                    lineTo(12f * u, 20.6f * u)
                    lineTo(19.8f * u, 16.8f * u)
                }
            }
            PIconKind.About -> { // info
                circle(12f, 12f, 8.6f)
                line(12f, 11f, 12f, 16.4f)
                circle(12f, 7.8f, 1.15f, filled = true)
            }
            PIconKind.Search -> {
                circle(10.8f, 10.8f, 6.4f)
                line(15.6f, 15.6f, 20.4f, 20.4f)
            }
            PIconKind.ChevronRight -> path {
                moveTo(9.5f * u, 5f * u)
                lineTo(16.5f * u, 12f * u)
                lineTo(9.5f * u, 19f * u)
            }
            PIconKind.Back -> path {
                moveTo(14.5f * u, 5f * u)
                lineTo(7.5f * u, 12f * u)
                lineTo(14.5f * u, 19f * u)
            }
            PIconKind.Growth -> { // sprout / rising bars
                line(4.5f, 20f, 19.5f, 20f)
                line(7.5f, 20f, 7.5f, 14.5f)
                line(12f, 20f, 12f, 10.5f)
                line(16.5f, 20f, 16.5f, 6.5f)
            }
            PIconKind.Sources -> { // stacked pages
                roundRect(7.5f, 4f, 12f, 16f, 2.5f)
                path {
                    moveTo(7.5f * u, 17.5f * u)
                    lineTo(6.8f * u, 17.5f * u)
                    cubicTo(5.2f * u, 17.5f * u, 4f * u, 16.3f * u, 4f * u, 14.7f * u)
                    lineTo(4f * u, 6.8f * u)
                    cubicTo(4f * u, 5.2f * u, 5.2f * u, 4f * u, 6.8f * u, 4f * u)
                    lineTo(7.5f * u, 4f * u)
                }
                line(11f, 9f, 16f, 9f)
                line(11f, 12.8f, 16f, 12.8f)
            }
            PIconKind.Check -> path {
                moveTo(4.5f * u, 12.8f * u)
                lineTo(9.8f * u, 18f * u)
                lineTo(19.5f * u, 6.2f * u)
            }
            PIconKind.Plus -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            PIconKind.Globe -> {
                circle(12f, 12f, 8.6f)
                path {
                    moveTo(3.4f * u, 12f * u)
                    lineTo(20.6f * u, 12f * u)
                }
                path {
                    moveTo(12f * u, 3.4f * u)
                    cubicTo(15.4f * u, 6.4f * u, 15.4f * u, 17.6f * u, 12f * u, 20.6f * u)
                    cubicTo(8.6f * u, 17.6f * u, 8.6f * u, 6.4f * u, 12f * u, 3.4f * u)
                }
            }
            PIconKind.Code -> {
                path {
                    moveTo(8.5f * u, 7f * u)
                    lineTo(4f * u, 12f * u)
                    lineTo(8.5f * u, 17f * u)
                }
                path {
                    moveTo(15.5f * u, 7f * u)
                    lineTo(20f * u, 12f * u)
                    lineTo(15.5f * u, 17f * u)
                }
                line(13.4f, 4.8f, 10.6f, 19.2f)
            }
            PIconKind.Shield -> {
                path {
                    moveTo(12f * u, 3.6f * u)
                    lineTo(19f * u, 6f * u)
                    lineTo(19f * u, 11.5f * u)
                    cubicTo(19f * u, 16.4f * u, 16f * u, 19.4f * u, 12f * u, 20.6f * u)
                    cubicTo(8f * u, 19.4f * u, 5f * u, 16.4f * u, 5f * u, 11.5f * u)
                    lineTo(5f * u, 6f * u)
                    close()
                }
                path {
                    moveTo(9f * u, 11.8f * u)
                    lineTo(11.2f * u, 14f * u)
                    lineTo(15.2f * u, 9.4f * u)
                }
            }
            PIconKind.Flame -> {
                path {
                    moveTo(12f * u, 3.4f * u)
                    cubicTo(13.8f * u, 6.6f * u, 17.6f * u, 9.2f * u, 17.6f * u, 13.8f * u)
                    cubicTo(17.6f * u, 17.6f * u, 15.1f * u, 20.4f * u, 12f * u, 20.4f * u)
                    cubicTo(8.9f * u, 20.4f * u, 6.4f * u, 17.6f * u, 6.4f * u, 13.8f * u)
                    cubicTo(6.4f * u, 10.8f * u, 8.2f * u, 8.8f * u, 9.8f * u, 7f * u)
                    cubicTo(10f * u, 8.8f * u, 10.8f * u, 9.8f * u, 11.8f * u, 10.4f * u)
                    cubicTo(11.6f * u, 8f * u, 11.7f * u, 5.6f * u, 12f * u, 3.4f * u)
                    close()
                }
            }
            PIconKind.Cards -> { // stacked flashcards
                roundRect(4.5f, 7f, 13f, 13f, 2.5f)
                path {
                    moveTo(8f * u, 7f * u)
                    lineTo(8f * u, 6.4f * u)
                    cubicTo(8f * u, 5f * u, 9.1f * u, 4f * u, 10.4f * u, 4f * u)
                    lineTo(17.1f * u, 4f * u)
                    cubicTo(18.5f * u, 4f * u, 19.5f * u, 5f * u, 19.5f * u, 6.4f * u)
                    lineTo(19.5f * u, 13.1f * u)
                    cubicTo(19.5f * u, 14.5f * u, 18.5f * u, 15.5f * u, 17.1f * u, 15.5f * u)
                    lineTo(17.5f * u, 15.5f * u)
                }
                line(8f, 12f, 14f, 12f)
                line(8f, 15.6f, 12f, 15.6f)
            }
            PIconKind.Target -> {
                circle(12f, 12f, 8.6f)
                circle(12f, 12f, 4.8f)
                circle(12f, 12f, 1.3f, filled = true)
            }
            PIconKind.Spark -> { // four-point star
                path {
                    moveTo(12f * u, 3.4f * u)
                    cubicTo(13f * u, 8f * u, 16f * u, 11f * u, 20.6f * u, 12f * u)
                    cubicTo(16f * u, 13f * u, 13f * u, 16f * u, 12f * u, 20.6f * u)
                    cubicTo(11f * u, 16f * u, 8f * u, 13f * u, 3.4f * u, 12f * u)
                    cubicTo(8f * u, 11f * u, 11f * u, 8f * u, 12f * u, 3.4f * u)
                    close()
                }
            }
            PIconKind.Moon -> path {
                moveTo(19.6f * u, 14.6f * u)
                cubicTo(17.8f * u, 17.8f * u, 14.6f * u, 19.8f * u, 11.2f * u, 19.4f * u)
                cubicTo(7f * u, 18.9f * u, 4.2f * u, 15.4f * u, 4.6f * u, 11.2f * u)
                cubicTo(4.9f * u, 7.8f * u, 7.2f * u, 5f * u, 10.6f * u, 4.2f * u)
                cubicTo(9.4f * u, 6f * u, 9.2f * u, 8.4f * u, 10.2f * u, 10.6f * u)
                cubicTo(11.8f * u, 13.9f * u, 15.6f * u, 15.4f * u, 19.6f * u, 14.6f * u)
                close()
            }
            PIconKind.Sliders -> {
                line(4.5f, 7.5f, 19.5f, 7.5f)
                line(4.5f, 12f, 19.5f, 12f)
                line(4.5f, 16.5f, 19.5f, 16.5f)
                circle(15.5f, 7.5f, 2.3f)
                circle(8.5f, 12f, 2.3f)
                circle(13f, 16.5f, 2.3f)
            }
            PIconKind.Key -> {
                circle(8f, 15.5f, 4.6f)
                line(11.4f, 12.1f, 19.5f, 4f)
                line(16f, 7.5f, 19f, 10.5f)
                line(13.2f, 10.3f, 15.4f, 12.5f)
            }
            PIconKind.Thinking -> { // thought cloud with spark
                path {
                    moveTo(8.2f * u, 17.8f * u)
                    cubicTo(5.2f * u, 17.4f * u, 3.6f * u, 15.2f * u, 4.2f * u, 12.8f * u)
                    cubicTo(4.7f * u, 10.7f * u, 6.4f * u, 9.4f * u, 8.4f * u, 9.2f * u)
                    cubicTo(9.4f * u, 6.4f * u, 12.2f * u, 4.6f * u, 15f * u, 5.4f * u)
                    cubicTo(17.8f * u, 6.2f * u, 19.6f * u, 8.8f * u, 19.2f * u, 11.6f * u)
                    cubicTo(20.4f * u, 13.4f * u, 19.8f * u, 16f * u, 17.6f * u, 17.2f * u)
                    cubicTo(16.8f * u, 19.2f * u, 14.6f * u, 20f * u, 12.8f * u, 19.2f * u)
                    cubicTo(11.4f * u, 19.9f * u, 9.6f * u, 19.2f * u, 8.2f * u, 17.8f * u)
                    close()
                }
                circle(12f, 12.2f, 1.25f, filled = true)
            }
            PIconKind.Wrench -> {
                path {
                    moveTo(15.8f * u, 4.2f * u)
                    cubicTo(14.2f * u, 5.8f * u, 13.9f * u, 8.1f * u, 15f * u, 10f * u)
                    cubicTo(16.9f * u, 11.1f * u, 19.2f * u, 10.8f * u, 20.8f * u, 9.2f * u)
                    cubicTo(20.3f * u, 12.4f * u, 18.1f * u, 14.9f * u, 14.9f * u, 15.4f * u)
                    lineTo(6.4f * u, 20.9f * u)
                    cubicTo(5.5f * u, 21.5f * u, 4.3f * u, 21.3f * u, 3.7f * u, 20.4f * u)
                    cubicTo(3.1f * u, 19.5f * u, 3.3f * u, 18.3f * u, 4.2f * u, 17.7f * u)
                    lineTo(9.7f * u, 9.2f * u)
                    cubicTo(10.2f * u, 6f * u, 12.6f * u, 3.7f * u, 15.8f * u, 4.2f * u)
                    close()
                }
            }
            PIconKind.Bell -> {
                path {
                    moveTo(12f * u, 4f * u)
                    cubicTo(15.6f * u, 4f * u, 18f * u, 6.8f * u, 18f * u, 10.6f * u)
                    lineTo(18f * u, 14.6f * u)
                    cubicTo(18f * u, 16.4f * u, 19f * u, 17.6f * u, 20.2f * u, 18.4f * u)
                    lineTo(3.8f * u, 18.4f * u)
                    cubicTo(5f * u, 17.6f * u, 6f * u, 16.4f * u, 6f * u, 14.6f * u)
                    lineTo(6f * u, 10.6f * u)
                    cubicTo(6f * u, 6.8f * u, 8.4f * u, 4f * u, 12f * u, 4f * u)
                    close()
                }
                path {
                    moveTo(10f * u, 20.6f * u)
                    cubicTo(10.6f * u, 21.6f * u, 13.4f * u, 21.6f * u, 14f * u, 20.6f * u)
                }
            }
            PIconKind.Calendar -> {
                roundRect(4f, 5.5f, 16f, 15f, 2.5f)
                line(4f, 10f, 20f, 10f)
                line(8f, 3.8f, 8f, 7f)
                line(16f, 3.8f, 16f, 7f)
                circle(8.4f, 14f, 1.1f, filled = true)
                circle(12f, 14f, 1.1f, filled = true)
                circle(15.6f, 17.2f, 1.1f, filled = true)
            }
            PIconKind.Orbit -> { // embedding vectors
                circle(12f, 12f, 2f, filled = true)
                path {
                    moveTo(12f * u, 3.6f * u)
                    cubicTo(17.4f * u, 3.6f * u, 20.4f * u, 7.4f * u, 20.4f * u, 12f * u)
                    cubicTo(20.4f * u, 16.6f * u, 17.4f * u, 20.4f * u, 12f * u, 20.4f * u)
                    cubicTo(6.6f * u, 20.4f * u, 3.6f * u, 16.6f * u, 3.6f * u, 12f * u)
                    cubicTo(3.6f * u, 7.4f * u, 6.6f * u, 3.6f * u, 12f * u, 3.6f * u)
                }
                circle(18.6f, 6.4f, 1.6f)
                circle(5.6f, 17.8f, 1.6f)
            }
            PIconKind.Image -> {
                roundRect(3.8f, 5f, 16.4f, 14f, 2.5f)
                circle(9f, 10f, 1.7f)
                path {
                    moveTo(4.6f * u, 17.6f * u)
                    lineTo(10f * u, 12.8f * u)
                    lineTo(13.6f * u, 15.8f * u)
                    lineTo(16.2f * u, 13.6f * u)
                    lineTo(19.4f * u, 16.4f * u)
                }
            }
            PIconKind.Tutor -> { // person with book
                circle(12f, 8f, 3.6f)
                path {
                    moveTo(5f * u, 20.4f * u)
                    cubicTo(5.6f * u, 16.8f * u, 8.4f * u, 14.8f * u, 12f * u, 14.8f * u)
                    cubicTo(15.6f * u, 14.8f * u, 18.4f * u, 16.8f * u, 19f * u, 20.4f * u)
                }
            }
            PIconKind.Message -> {
                path {
                    moveTo(5f * u, 4.6f * u)
                    lineTo(19f * u, 4.6f * u)
                    cubicTo(20.2f * u, 4.6f * u, 21f * u, 5.4f * u, 21f * u, 6.6f * u)
                    lineTo(21f * u, 15.4f * u)
                    cubicTo(21f * u, 16.6f * u, 20.2f * u, 17.4f * u, 19f * u, 17.4f * u)
                    lineTo(9.6f * u, 17.4f * u)
                    lineTo(4.6f * u, 21f * u)
                    lineTo(4.6f * u, 17f * u)
                    cubicTo(3.6f * u, 16.6f * u, 3f * u, 16.1f * u, 3f * u, 15.4f * u)
                    lineTo(3f * u, 6.6f * u)
                    cubicTo(3f * u, 5.4f * u, 3.8f * u, 4.6f * u, 5f * u, 4.6f * u)
                    close()
                }
                line(7.4f, 9.4f, 16.6f, 9.4f)
                line(7.4f, 13f, 13.4f, 13f)
            }
            PIconKind.Refresh -> {
                path {
                    moveTo(19.6f * u, 12f * u)
                    cubicTo(19.6f * u, 16.4f * u, 16.2f * u, 19.8f * u, 12f * u, 19.8f * u)
                    cubicTo(7.8f * u, 19.8f * u, 4.4f * u, 16.4f * u, 4.4f * u, 12f * u)
                    cubicTo(4.4f * u, 7.6f * u, 7.8f * u, 4.2f * u, 12f * u, 4.2f * u)
                    cubicTo(14.6f * u, 4.2f * u, 16.8f * u, 5.4f * u, 18.2f * u, 7.2f * u)
                }
                path {
                    moveTo(18.6f * u, 3.6f * u)
                    lineTo(18.4f * u, 7.6f * u)
                    lineTo(14.6f * u, 7.2f * u)
                }
            }
            PIconKind.Download -> {
                line(12f, 4f, 12f, 15f)
                path {
                    moveTo(7f * u, 10.6f * u)
                    lineTo(12f * u, 15.6f * u)
                    lineTo(17f * u, 10.6f * u)
                }
                path {
                    moveTo(4.6f * u, 17.6f * u)
                    lineTo(4.6f * u, 19f * u)
                    cubicTo(4.6f * u, 20.1f * u, 5.5f * u, 20.8f * u, 6.6f * u, 20.8f * u)
                    lineTo(17.4f * u, 20.8f * u)
                    cubicTo(18.5f * u, 20.8f * u, 19.4f * u, 20.1f * u, 19.4f * u, 19f * u)
                    lineTo(19.4f * u, 17.6f * u)
                }
            }
            PIconKind.Plug -> { // MCP connector
                line(9f, 3.8f, 9f, 8f)
                line(15f, 3.8f, 15f, 8f)
                path {
                    moveTo(6.4f * u, 8f * u)
                    lineTo(17.6f * u, 8f * u)
                    lineTo(17.6f * u, 11.4f * u)
                    cubicTo(17.6f * u, 14.6f * u, 15.2f * u, 16.6f * u, 12f * u, 16.6f * u)
                    cubicTo(8.8f * u, 16.6f * u, 6.4f * u, 14.6f * u, 6.4f * u, 11.4f * u)
                    close()
                }
                line(12f, 16.6f, 12f, 20.6f)
            }
            PIconKind.Quiz -> { // question in rounded square
                roundRect(4f, 4f, 16f, 16f, 4f)
                path {
                    moveTo(9.6f * u, 9.2f * u)
                    cubicTo(9.9f * u, 7.6f * u, 11.1f * u, 6.8f * u, 12.4f * u, 7f * u)
                    cubicTo(13.9f * u, 7.3f * u, 14.8f * u, 8.5f * u, 14.5f * u, 9.9f * u)
                    cubicTo(14.2f * u, 11.3f * u, 12.6f * u, 11.7f * u, 12.2f * u, 13.2f * u)
                    lineTo(12.1f * u, 14.2f * u)
                }
                circle(12.1f, 17f, 1.15f, filled = true)
            }
            PIconKind.PlanList -> {
                line(9.4f, 6.4f, 19.6f, 6.4f)
                line(9.4f, 12f, 19.6f, 12f)
                line(9.4f, 17.6f, 19.6f, 17.6f)
                path {
                    moveTo(3.8f * u, 6.4f * u)
                    lineTo(5.2f * u, 7.8f * u)
                    lineTo(7.4f * u, 4.8f * u)
                }
                circle(5.2f, 12f, 1.15f, filled = true)
                circle(5.2f, 17.6f, 1.15f, filled = true)
            }
            PIconKind.WrongMark -> {
                circle(12f, 12f, 8.6f)
                line(9f, 9f, 15f, 15f)
                line(15f, 9f, 9f, 15f)
            }
            PIconKind.Repeat -> {
                path {
                    moveTo(17.8f * u, 6.8f * u)
                    cubicTo(16.2f * u, 5.2f * u, 14.2f * u, 4.4f * u, 12f * u, 4.4f * u)
                    cubicTo(7.8f * u, 4.4f * u, 4.4f * u, 7.8f * u, 4.4f * u, 12f * u)
                    cubicTo(4.4f * u, 16.2f * u, 7.8f * u, 19.6f * u, 12f * u, 19.6f * u)
                    cubicTo(14.2f * u, 19.6f * u, 16.2f * u, 18.8f * u, 17.8f * u, 17.2f * u)
                }
                path {
                    moveTo(18.2f * u, 3.4f * u)
                    lineTo(18f * u, 7.2f * u)
                    lineTo(14.4f * u, 6.6f * u)
                }
                path {
                    moveTo(5.8f * u, 20.6f * u)
                    lineTo(6f * u, 16.8f * u)
                    lineTo(9.6f * u, 17.4f * u)
                }
            }
            PIconKind.Compass -> {
                circle(12f, 12f, 8.6f)
                path {
                    moveTo(15.8f * u, 8.2f * u)
                    lineTo(13.4f * u, 13.4f * u)
                    lineTo(8.2f * u, 15.8f * u)
                    lineTo(10.6f * u, 10.6f * u)
                    close()
                }
                circle(12f, 12f, 1f, filled = true)
            }
            PIconKind.Toggle -> {
                roundRect(3.6f, 7.4f, 16.8f, 9.2f, 4.6f)
                circle(16.2f, 12f, 2.9f, filled = true)
            }
            PIconKind.WidgetGrid -> {
                roundRect(4f, 4f, 7.2f, 7.2f, 2f)
                roundRect(12.8f, 4f, 7.2f, 7.2f, 2f)
                roundRect(4f, 12.8f, 7.2f, 7.2f, 2f)
                roundRect(12.8f, 12.8f, 7.2f, 7.2f, 2f)
            }
            PIconKind.Note -> {
                path {
                    moveTo(6.4f * u, 3.8f * u)
                    lineTo(14.6f * u, 3.8f * u)
                    lineTo(18.4f * u, 7.6f * u)
                    lineTo(18.4f * u, 20.2f * u)
                    lineTo(6.4f * u, 20.2f * u)
                    close()
                }
                path {
                    moveTo(14.6f * u, 3.8f * u)
                    lineTo(14.6f * u, 7.6f * u)
                    lineTo(18.4f * u, 7.6f * u)
                }
                line(9.4f, 12.4f, 15.4f, 12.4f)
                line(9.4f, 16f, 13.6f, 16f)
            }
            PIconKind.Chart -> {
                line(4.4f, 4.4f, 4.4f, 19.6f)
                line(4.4f, 19.6f, 20f, 19.6f)
                path {
                    moveTo(7.6f * u, 15.6f * u)
                    lineTo(11f * u, 11.4f * u)
                    lineTo(13.8f * u, 13.4f * u)
                    lineTo(17.8f * u, 7.6f * u)
                }
                circle(17.8f, 7.6f, 1.2f, filled = true)
            }
            PIconKind.Clock -> {
                circle(12f, 12f, 8.6f)
                path {
                    moveTo(12f * u, 7.4f * u)
                    lineTo(12f * u, 12.2f * u)
                    lineTo(15.6f * u, 14.2f * u)
                }
            }
            PIconKind.Wallet -> {
                roundRect(3.8f, 6f, 16.4f, 12.4f, 2.8f)
                path {
                    moveTo(3.8f * u, 9.6f * u)
                    lineTo(20.2f * u, 9.6f * u)
                }
                circle(16.4f, 14.4f, 1.25f, filled = true)
            }
            PIconKind.Eye -> {
                path {
                    moveTo(3.2f * u, 12f * u)
                    cubicTo(5.8f * u, 7.4f * u, 8.8f * u, 5.2f * u, 12f * u, 5.2f * u)
                    cubicTo(15.2f * u, 5.2f * u, 18.2f * u, 7.4f * u, 20.8f * u, 12f * u)
                    cubicTo(18.2f * u, 16.6f * u, 15.2f * u, 18.8f * u, 12f * u, 18.8f * u)
                    cubicTo(8.8f * u, 18.8f * u, 5.8f * u, 16.6f * u, 3.2f * u, 12f * u)
                    close()
                }
                circle(12f, 12f, 3f)
            }
            PIconKind.Lock -> {
                roundRect(5.4f, 10.6f, 13.2f, 9.6f, 2.4f)
                path {
                    moveTo(8.4f * u, 10.6f * u)
                    lineTo(8.4f * u, 8.2f * u)
                    cubicTo(8.4f * u, 5.8f * u, 10f * u, 4f * u, 12f * u, 4f * u)
                    cubicTo(14f * u, 4f * u, 15.6f * u, 5.8f * u, 15.6f * u, 8.2f * u)
                    lineTo(15.6f * u, 10.6f * u)
                }
                circle(12f, 15.4f, 1.4f, filled = true)
            }
            PIconKind.Mic -> {
                roundRect(9.2f, 3.6f, 5.6f, 10.4f, 2.8f)
                path {
                    moveTo(5.8f * u, 11.4f * u)
                    cubicTo(5.8f * u, 15.2f * u, 8.6f * u, 17.6f * u, 12f * u, 17.6f * u)
                    cubicTo(15.4f * u, 17.6f * u, 18.2f * u, 15.2f * u, 18.2f * u, 11.4f * u)
                }
                line(12f, 17.6f, 12f, 20.6f)
            }
            PIconKind.Send -> {
                path {
                    moveTo(20.6f * u, 3.4f * u)
                    lineTo(10.8f * u, 13.2f * u)
                }
                path {
                    moveTo(20.6f * u, 3.4f * u)
                    lineTo(14.2f * u, 20.6f * u)
                    lineTo(10.8f * u, 13.2f * u)
                    lineTo(3.4f * u, 9.8f * u)
                    close()
                }
            }
            PIconKind.Star -> path {
                moveTo(12f * u, 3.8f * u)
                lineTo(14.5f * u, 9.2f * u)
                lineTo(20.4f * u, 9.8f * u)
                lineTo(16f * u, 13.8f * u)
                lineTo(17.4f * u, 19.6f * u)
                lineTo(12f * u, 16.6f * u)
                lineTo(6.6f * u, 19.6f * u)
                lineTo(8f * u, 13.8f * u)
                lineTo(3.6f * u, 9.8f * u)
                lineTo(9.5f * u, 9.2f * u)
                close()
            }
            PIconKind.Flag -> {
                line(6f, 21f, 6f, 4f)
                path {
                    moveTo(6f * u, 4.6f * u)
                    cubicTo(9.4f * u, 3.2f * u, 12.4f * u, 5.8f * u, 18f * u, 4.8f * u)
                    lineTo(18f * u, 12.6f * u)
                    cubicTo(12.4f * u, 13.6f * u, 9.4f * u, 11f * u, 6f * u, 12.4f * u)
                }
            }
        }
    }
}

/** Tonal rounded-square icon container — the one icon treatment app-wide. */
@Composable
fun PIconChip(
    kind: PIconKind,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
) {
    val dark = rememberIsDarkScheme()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(
                Brush.linearGradient(
                    listOf(
                        color.copy(alpha = if (dark) 0.30f else 0.17f),
                        color.shiftHue(-28f).copy(alpha = if (dark) 0.18f else 0.10f),
                    ),
                ),
            )
            .border(
                PDim.hairline,
                color.copy(alpha = if (dark) 0.45f else 0.48f),
                RoundedCornerShape(size * 0.32f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(kind = kind, color = color, size = size * 0.58f)
    }
}

/** The standard card: layered surface, soft colored shadow, hairline. */
@Composable
fun PCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: Dp = PDim.cardPad,
    accent: Color? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = rememberIsDarkScheme()
    val shape = RoundedCornerShape(PDim.radiusL)
    Box(
        modifier = modifier
            .shadow(
                // Light: 2dp with a whisper of accent tint (was 3dp at
                // 0.10/0.16, a colored haze). Dark: 0dp — depth comes
                // from the ink tone steps, never a glow shadow.
                elevation = if (dark) 0.dp else 2.dp,
                shape = shape,
                clip = false,
                ambientColor = scheme.primary.copy(alpha = 0.06f),
                spotColor = scheme.primary.copy(alpha = 0.10f),
            )
            .clip(shape)
            .background(containerColor)
            .border(
                if (dark) PDim.hairline else PDim.cardBorder,
                scheme.outlineVariant.copy(alpha = if (dark) 0.9f else 1f),
                shape,
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
    ) {
        if (accent != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent, accent.shiftHue(-32f)),
                        ),
                    ),
            )
        }
        Column(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

/** Micro section title: tracked uppercase-feel label above a card group. */
@Composable
fun PSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 4.dp,
                end = 4.dp,
                top = PDim.sectionTop,
                bottom = PDim.sectionBottom,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Haloed accent dot: solid core + faint ring, so the section
        // marker holds its own against the aurora backdrop.
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(accent, accent.shiftHue(-30f)),
                        ),
                    ),
            )
        }
        Spacer(Modifier.width(9.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(
                letterSpacing = 0.3.sp,
            ),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

@Composable
fun PHairline(indent: Dp = 0.dp, modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(start = indent),
        thickness = PDim.hairline,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
    )
}

/** Navigation row: icon chip, title, one-line live summary, chevron. */
@Composable
fun PNavRow(
    icon: PIconKind,
    iconColor: Color,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = rememberIsDarkScheme()
    val bg by animateColorAsState(
        targetValue = if (selected) {
            scheme.primary.copy(alpha = if (dark) 0.14f else 0.11f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(120),
        label = "navRowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PDim.radiusM))
            .background(bg)
            .then(
                if (selected) {
                    Modifier.border(
                        PDim.hairline,
                        scheme.primary.copy(alpha = if (dark) 0.40f else 0.32f),
                        RoundedCornerShape(PDim.radiusM),
                    )
                } else {
                    Modifier
                },
            )
            .clickable { onClick() }
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIconChip(kind = icon, color = iconColor)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        if (!value.isNullOrEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(4.dp))
        PIcon(
            kind = PIconKind.ChevronRight,
            color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
            size = 18.dp,
        )
    }
}

/** Segmented control: one pill track, the selected segment lifts. */
@Composable
fun PSegmented(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(scheme.surfaceContainer)
            .border(
                PDim.hairline,
                scheme.outlineVariant,
                CircleShape,
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) scheme.primaryContainer else Color.Transparent,
                animationSpec = tween(120),
                label = "segmentBg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg)
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                PDim.hairline,
                                scheme.primary.copy(alpha = 0.38f),
                                CircleShape,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(value) }
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Switch row without icon noise: title + description left, switch right. */
@Composable
fun PSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
            )
            if (description.isNotEmpty()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = scheme.onPrimary,
                checkedTrackColor = scheme.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = scheme.onSurfaceVariant,
                uncheckedTrackColor = scheme.surfaceContainerHighest,
                uncheckedBorderColor = scheme.outline,
            ),
        )
    }
}

@Composable
fun PPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val brush = remember(scheme.primary, scheme.tertiary) {
        Brush.horizontalGradient(listOf(scheme.primary, scheme.tertiary))
    }
    Box(
        modifier = modifier
            .heightIn(min = 50.dp)
            .shadow(
                elevation = if (enabled) 4.dp else 0.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = scheme.primary.copy(alpha = 0.16f),
                spotColor = scheme.primary.copy(alpha = 0.26f),
            )
            .clip(CircleShape)
            .background(if (enabled) brush else Brush.linearGradient(
                listOf(scheme.surfaceVariant, scheme.surfaceVariant),
            ))
            .border(
                PDim.hairline,
                if (enabled) {
                    scheme.primary.copy(alpha = 0.45f)
                } else {
                    scheme.outlineVariant
                },
                CircleShape,
            )
            .pressScale(interactionSource, enabled = enabled, pressedScale = 0.97f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) { onClick() }
            .padding(horizontal = 22.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
fun PGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (danger) {
                scheme.error.copy(alpha = 0.10f)
            } else {
                scheme.surfaceContainerLow
            },
            contentColor = if (danger) scheme.error else scheme.onSurface,
        ),
        border = androidx.compose.foundation.BorderStroke(
            0.9.dp,
            if (danger) {
                scheme.error.copy(alpha = 0.55f)
            } else {
                scheme.outline.copy(alpha = 0.65f)
            },
        ),
        modifier = modifier.heightIn(min = 50.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Small tonal badge (counts, states, levels). */
@Composable
fun PBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .border(PDim.hairline, color.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
        )
    }
}

/** Unified top bar: optional back chip, big title, subtitle, actions. */
@Composable
fun PTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PDim.pageH, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerLow
                            .copy(alpha = 0.95f),
                    )
                    .border(
                        PDim.hairline,
                        MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    )
                    .clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                PIcon(kind = PIconKind.Back, size = 19.dp)
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        if (actions != null) actions()
    }
}

/**
 * Gradient ring around an avatar (v0.11.2): sweep of the DIY accent
 * trio. [active] gets the full-strength ring (selected tab / brand
 * header); inactive keeps a faint rim so the avatar still separates
 * from the bar behind it. Pure border + padding, no animation.
 */
@Composable
fun PAvatarRing(
    active: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ringAlpha = if (active) 1f else 0.38f
    Box(
        modifier = modifier
            .clip(CircleShape)
            .border(
                width = if (active) 2.dp else 1.4.dp,
                brush = Brush.sweepGradient(
                    listOf(
                        scheme.primary.copy(alpha = ringAlpha),
                        scheme.tertiary.copy(alpha = ringAlpha),
                        scheme.secondary.copy(alpha = ringAlpha),
                        scheme.primary.copy(alpha = ringAlpha),
                    ),
                ),
                shape = CircleShape,
            )
            .padding(if (active) 2.5.dp else 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Status dot with soft halo (model ready / error / idle). */
@Composable
fun PStatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(
        modifier = modifier
            .size(size + 6.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.24f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color),
        )
    }
}

@Composable
fun PSpacer(height: Dp = PDim.gapM) {
    Spacer(Modifier.height(height))
}

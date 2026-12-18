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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
    val radiusS = 12.dp
    val radiusM = 16.dp
    val radiusL = 20.dp
    val radiusXl = 26.dp
    val hairline = 0.7.dp
}

// Semantic colors, tuned per theme (ColorScheme has no success/warning).
val ColorScheme.successColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFF4CC38A) else Color(0xFF1E7A46)
val ColorScheme.warningColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFFF5B84C) else Color(0xFF9A6206)
val ColorScheme.infoColor: Color
    get() = if (background.luminance() < 0.5f) Color(0xFF6CB2F5) else Color(0xFF0B5FA5)

/** Original line-icon set. One visual voice: 1.8-unit round-cap strokes. */
enum class PIconKind {
    Model, Agent, Learn, Appearance, Data, About, Search, ChevronRight,
    Back, Growth, Sources, Check, Plus, Globe, Code, Shield, Flame,
    Book, Cards, Target, Spark, Moon, Database, Sliders,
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
            .background(color.copy(alpha = if (dark) 0.20f else 0.13f))
            .border(
                PDim.hairline,
                color.copy(alpha = if (dark) 0.32f else 0.22f),
                RoundedCornerShape(size * 0.32f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(kind = kind, color = color, size = size * 0.58f)
    }
}

/** The standard card: low container tone + hairline, radius 20, no shadow. */
@Composable
fun PCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: Dp = PDim.cardPad,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(PDim.radiusL)
    Column(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(
                PDim.hairline,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                shape,
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(contentPadding),
    ) {
        content()
    }
}

/** Micro section title: tracked uppercase-feel label above a card group. */
@Composable
fun PSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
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
    val bg by animateColorAsState(
        targetValue = if (selected) {
            scheme.primary.copy(alpha = 0.10f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(180),
        label = "navRowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PDim.radiusM))
            .background(bg)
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
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(4.dp))
        PIcon(
            kind = PIconKind.ChevronRight,
            color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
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
            .background(scheme.surfaceVariant.copy(alpha = 0.55f))
            .border(
                PDim.hairline,
                scheme.outlineVariant.copy(alpha = 0.6f),
                CircleShape,
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) scheme.surface else Color.Transparent,
                animationSpec = tween(180),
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
                                scheme.outlineVariant.copy(alpha = 0.8f),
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
                uncheckedTrackColor = scheme.surfaceVariant,
                uncheckedBorderColor = scheme.outlineVariant,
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
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier.heightIn(min = 50.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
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
            contentColor = if (danger) scheme.error else scheme.onSurface,
        ),
        border = androidx.compose.foundation.BorderStroke(
            PDim.hairline,
            if (danger) scheme.error.copy(alpha = 0.45f) else scheme.outlineVariant,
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
            .background(color.copy(alpha = 0.14f))
            .border(PDim.hairline, color.copy(alpha = 0.30f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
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
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    )
                    .border(
                        PDim.hairline,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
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

/** Status dot with soft halo (model ready / error / idle). */
@Composable
fun PStatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(
        modifier = modifier
            .size(size + 6.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f)),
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

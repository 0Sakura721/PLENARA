package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Width classes computed ourselves (no extra dependency). */
enum class WindowWidthClass { Compact, Medium, Expanded }

data class AdaptiveInfo(
    val widthDp: Float,
    val heightDp: Float,
    val widthClass: WindowWidthClass,
) {
    val isWide: Boolean get() = widthClass != WindowWidthClass.Compact
    val isExpanded: Boolean get() = widthClass == WindowWidthClass.Expanded
    val isLandscape: Boolean get() = widthDp > heightDp
    /** Landscape phones / short windows: compress chrome, shrink illustrations. */
    val shortHeight: Boolean get() = heightDp < 480f
    /** Suggested grid columns for cards at this width. */
    val gridColumns: Int
        get() = when {
            widthDp >= 1100f -> 4
            widthDp >= 840f -> 3
            widthDp >= 600f -> 2
            else -> 1
        }
}

val LocalAdaptive = staticCompositionLocalOf {
    AdaptiveInfo(400f, 800f, WindowWidthClass.Compact)
}

/**
 * Extra bottom content padding screens must add so scrollable content
 * and the chat input clear the floating pill bottom bar (Compact width,
 * floating style). 0.dp in every other configuration. Provided by
 * PlenaraApp; content scrolls underneath the translucent bar.
 */
val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }

fun adaptiveInfoFor(widthDp: Float, heightDp: Float): AdaptiveInfo {
    val widthClass = when {
        widthDp >= 840f -> WindowWidthClass.Expanded
        widthDp >= 600f -> WindowWidthClass.Medium
        else -> WindowWidthClass.Compact
    }
    return AdaptiveInfo(widthDp, heightDp, widthClass)
}

/** Measures the window once at the root and publishes [LocalAdaptive]. */
@Composable
fun ProvideAdaptive(content: @Composable () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val info = adaptiveInfoFor(maxWidth.value, maxHeight.value)
        CompositionLocalProvider(LocalAdaptive provides info) {
            Box(modifier = Modifier.fillMaxSize()) { content() }
        }
    }
}

/** Centers content with a maximum width on wide screens; full width on phones. */
@Composable
fun AdaptiveCenter(
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .fillMaxHeight(),
        ) { content() }
    }
}

// ---------------------------------------------------------------------------
// Telegram-inspired building blocks (original implementation).
// ---------------------------------------------------------------------------

private val AvatarPalette = listOf(
    Color(0xFF3D8BFD), Color(0xFF7C6BD9), Color(0xFF2FA37C),
    Color(0xFFE08A3C), Color(0xFFD94F70), Color(0xFF2E9DB4),
    Color(0xFFB08A3E), Color(0xFF5B7C99),
)

/** Deterministic per-name avatar color, like chat apps assign per contact. */
fun avatarColorFor(name: String): Color {
    if (name.isEmpty()) return AvatarPalette[0]
    val hash = name.fold(0) { acc, c -> acc * 31 + c.code }
    return AvatarPalette[abs(hash) % AvatarPalette.size]
}

/** Round avatar: tonal gradient disc with hairline ring, optional badge. */
@Composable
fun ChatAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    colorArgb: Long? = null,
    badge: String? = null,
) {
    val color = if (colorArgb != null && colorArgb != 0L) Color(colorArgb) else avatarColorFor(name)
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            blendColor(color, Color.White, 0.18f),
                            color,
                            color.shiftHue(-32f),
                        ),
                    ),
                )
                .border(
                    1.2.dp,
                    Color.White.copy(alpha = 0.38f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            // Gloss highlight so the disc reads as a lit bead, not flat paint.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = size * 0.10f)
                    .size(width = size * 0.46f, height = size * 0.22f)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.20f)),
            )
            Text(
                text = name.trim().firstOrNull()?.toString() ?: "学",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        if (!badge.isNullOrEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .border(
                        0.9.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        CircleShape,
                    )
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Micro section header above a card group (design-system style). */
@Composable
fun TelegramSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** Hairline divider indented past the avatar column. */
@Composable
fun HairlineDivider(indent: Dp = 72.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = indent),
        thickness = 0.7.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

/**
 * Chat-list style row: avatar, title + grey one-line snippet, right-aligned
 * time and optional badge. Compact but keeps a >=56dp touch target.
 */
@Composable
fun TelegramListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    time: String? = null,
    badge: String? = null,
    avatarName: String = title,
    avatarColorArgb: Long? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatAvatar(name = avatarName, size = 46.dp, colorArgb = avatarColorArgb)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!badge.isNullOrEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (!time.isNullOrEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = time,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(4.dp))
            trailing()
        }
    }
}

/**
 * Glyph chip: tonal container + colored glyph (the saturated-block look
 * is retired; PIconChip in Design.kt is the icon-based sibling).
 */
@Composable
fun IconChip(
    glyph: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
) {
    val dark = rememberIsDarkScheme()
    val shape = RoundedCornerShape(size * 0.32f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        color.copy(alpha = if (dark) 0.32f else 0.22f),
                        color.shiftHue(-28f).copy(alpha = if (dark) 0.20f else 0.13f),
                    ),
                ),
            )
            .border(0.7.dp, color.copy(alpha = if (dark) 0.45f else 0.34f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = glyph,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
        )
    }
}

/** Pill search field with line icon and hairline border. */
@Composable
fun PillSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingIcon = {
            PIcon(
                kind = PIconKind.Search,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 19.dp,
            )
        },
        singleLine = true,
        shape = CircleShape,
        textStyle = MaterialTheme.typography.bodyMedium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * Chat backdrop: soft gradient plus an original low-alpha doodle pattern
 * (circles, stars, open books, formula glyphs) drawn with Canvas.
 * [style]: "doodle" / "gradient" / "plain".
 */
@Composable
fun ChatBackground(style: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val top = scheme.primary.copy(alpha = 0.09f)
    val bottom = scheme.tertiary.copy(alpha = 0.08f)
    val ink = scheme.primary
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (style == "plain") {
                    Brush.verticalGradient(listOf(scheme.background, scheme.background))
                } else {
                    Brush.verticalGradient(listOf(top, scheme.background, bottom))
                },
            ),
    ) {
        if (style == "doodle") {
            // graphicsLayer caches the doodle pattern as one layer; it is
            // recorded once per size/theme and replayed cheaply per frame.
            Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
                val stepX = 148.dp.toPx()
                val stepY = 164.dp.toPx()
                var row = 0
                var y = stepY * 0.45f
                while (y < size.height + stepY) {
                    var col = 0
                    var x = stepX * (if (row % 2 == 0) 0.4f else 0.9f)
                    while (x < size.width + stepX) {
                        val seed = (row * 7 + col * 13) % 5
                        val r = 13.dp.toPx()
                        when (seed) {
                            0 -> drawCircle(
                                color = ink.copy(alpha = 0.075f),
                                radius = r,
                                center = Offset(x, y),
                                style = Stroke(width = 1.6.dp.toPx()),
                            )
                            1 -> {
                                // Four-point star.
                                val path = Path().apply {
                                    moveTo(x, y - r)
                                    quadraticBezierTo(x, y, x + r, y)
                                    quadraticBezierTo(x, y, x, y + r)
                                    quadraticBezierTo(x, y, x - r, y)
                                    quadraticBezierTo(x, y, x, y - r)
                                    close()
                                }
                                drawPath(path, color = ink.copy(alpha = 0.085f))
                            }
                            2 -> {
                                // Open book: two page arcs.
                                val w = r * 1.25f
                                val h = r * 0.8f
                                val path = Path().apply {
                                    moveTo(x - w, y - h)
                                    quadraticBezierTo(x - w / 2, y - h - r * 0.35f, x, y - h)
                                    quadraticBezierTo(x + w / 2, y - h - r * 0.35f, x + w, y - h)
                                    lineTo(x + w, y + h)
                                    quadraticBezierTo(x + w / 2, y + h - r * 0.35f, x, y + h)
                                    quadraticBezierTo(x - w / 2, y + h - r * 0.35f, x - w, y + h)
                                    close()
                                }
                                drawPath(
                                    path,
                                    color = ink.copy(alpha = 0.075f),
                                    style = Stroke(width = 1.6.dp.toPx()),
                                )
                                drawLine(
                                    color = ink.copy(alpha = 0.075f),
                                    start = Offset(x, y - h),
                                    end = Offset(x, y + h),
                                    strokeWidth = 1.4.dp.toPx(),
                                )
                            }
                            3 -> {
                                // Plus / formula glyph.
                                drawLine(
                                    ink.copy(alpha = 0.09f),
                                    Offset(x - r * 0.7f, y),
                                    Offset(x + r * 0.7f, y),
                                    strokeWidth = 2.dp.toPx(),
                                )
                                drawLine(
                                    ink.copy(alpha = 0.09f),
                                    Offset(x, y - r * 0.7f),
                                    Offset(x, y + r * 0.7f),
                                    strokeWidth = 2.dp.toPx(),
                                )
                            }
                            else -> drawCircle(
                                color = ink.copy(alpha = 0.07f),
                                radius = r * 0.35f,
                                center = Offset(x, y),
                            )
                        }
                        x += stepX
                        col++
                    }
                    y += stepY
                    row++
                }
            }
        }
    }
}

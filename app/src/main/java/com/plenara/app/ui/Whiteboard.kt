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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.plenara.app.agent.BoardItem
import com.plenara.app.agent.BoardKind
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ===========================================================================
// 老师白板 (v0.17.0 Block B): board actions land here stepwise and stay
// up — text/formula lines, rect/circle/line shapes, arrows — in 0..1
// board coordinates, flat, light/dark coherent via the color scheme.
// Every item is tappable for point-and-ask; the tapped item gets a
// primary ring so the learner sees what they pointed at.
// ===========================================================================

/**
 * @param items board contents in writing order (later = on top).
 * @param selectedIndex item the learner pointed at, -1 for none.
 * @param onItemTap point-and-ask hook (index, item).
 */
@Composable
fun Whiteboard(
    items: List<BoardItem>,
    modifier: Modifier = Modifier,
    selectedIndex: Int = -1,
    onItemTap: (Int, BoardItem) -> Unit = { _, _ -> },
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surface)
            .border(
                0.6.dp,
                scheme.outlineVariant.copy(alpha = 0.8f),
                RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "白板",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (items.isEmpty()) {
                    "老师的板书会出现在这里"
                } else {
                    "已写 ${items.size} 项 · 点一项可以指着问"
                },
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainerLow.copy(alpha = 0.55f)),
        ) {
            val boardWidth = maxWidth
            val boardHeight = maxHeight
            val gridColor = scheme.onSurface.copy(alpha = 0.055f)
            val shapeColor = scheme.tertiary
            val selectedColor = scheme.primary

            // Faint grid + shapes/arrows under the text layer.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stepX = size.width / 8f
                val stepY = size.height / 6f
                for (i in 1 until 8) {
                    drawLine(
                        gridColor,
                        Offset(stepX * i, 0f),
                        Offset(stepX * i, size.height),
                        strokeWidth = 1f,
                    )
                }
                for (i in 1 until 6) {
                    drawLine(
                        gridColor,
                        Offset(0f, stepY * i),
                        Offset(size.width, stepY * i),
                        strokeWidth = 1f,
                    )
                }
                items.forEachIndexed { index, item ->
                    val color = if (index == selectedIndex) {
                        selectedColor
                    } else {
                        shapeColor
                    }
                    val stroke = if (index == selectedIndex) 4f else 3f
                    val start = Offset(
                        item.x * size.width,
                        item.y * size.height,
                    )
                    val end = Offset(
                        item.x2 * size.width,
                        item.y2 * size.height,
                    )
                    when (item.kind) {
                        BoardKind.SHAPE -> when (item.shape) {
                            "circle" -> {
                                val center = Offset(
                                    (start.x + end.x) / 2f,
                                    (start.y + end.y) / 2f,
                                )
                                val radius = min(
                                    kotlin.math.abs(end.x - start.x),
                                    kotlin.math.abs(end.y - start.y),
                                ) / 2f
                                if (radius > 2f) {
                                    drawCircle(
                                        color = color,
                                        radius = radius,
                                        center = center,
                                        style = Stroke(width = stroke),
                                    )
                                }
                            }
                            "line" -> drawLine(
                                color, start, end,
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            else -> drawRoundRect(
                                color = color,
                                topLeft = Offset(
                                    min(start.x, end.x),
                                    min(start.y, end.y),
                                ),
                                size = Size(
                                    kotlin.math.abs(end.x - start.x),
                                    kotlin.math.abs(end.y - start.y),
                                ),
                                cornerRadius = CornerRadius(10f, 10f),
                                style = Stroke(width = stroke),
                            )
                        }
                        BoardKind.ARROW -> {
                            drawLine(
                                color, start, end,
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            val angle = atan2(
                                end.y - start.y,
                                end.x - start.x,
                            )
                            val head = 16f
                            for (spread in listOf(2.65f, -2.65f)) {
                                drawLine(
                                    color,
                                    end,
                                    Offset(
                                        end.x + head * cos(angle + spread),
                                        end.y + head * sin(angle + spread),
                                    ),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        BoardKind.TEXT, BoardKind.FORMULA -> Unit
                    }
                }
            }

            if (items.isEmpty()) {
                Text(
                    "（空）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            // Text/formula chips and tap targets for shapes/arrows.
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                when (item.kind) {
                    BoardKind.TEXT, BoardKind.FORMULA -> {
                        val maxChipWidth =
                            (boardWidth * (1f - item.x) - 8.dp)
                                .coerceAtLeast(72.dp)
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = boardWidth * item.x,
                                    y = boardHeight * item.y,
                                )
                                .widthIn(max = maxChipWidth)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) {
                                        scheme.primaryContainer
                                            .copy(alpha = 0.75f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 0.dp,
                                    color = if (selected) {
                                        scheme.primary
                                    } else {
                                        Color.Transparent
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable { onItemTap(index, item) }
                                .semantics {
                                    contentDescription =
                                        item.contextLabel()
                                }
                                .padding(
                                    horizontal = 6.dp,
                                    vertical = 3.dp,
                                ),
                        ) {
                            if (item.kind == BoardKind.FORMULA) {
                                FormulaText(
                                    latex = item.text.trim()
                                        .trim('$').trim(),
                                    displayMode = true,
                                    fontSize = 18.sp,
                                )
                            } else {
                                MarkdownText(
                                    text = item.text,
                                    baseStyle = MaterialTheme.typography
                                        .bodyMedium,
                                )
                            }
                        }
                    }
                    BoardKind.SHAPE, BoardKind.ARROW -> {
                        val left = min(item.x, item.x2)
                        val top = min(item.y, item.y2)
                        val widthFraction =
                            kotlin.math.abs(item.x2 - item.x)
                                .coerceAtLeast(0.12f)
                        val heightFraction =
                            kotlin.math.abs(item.y2 - item.y)
                                .coerceAtLeast(0.12f)
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = boardWidth * left,
                                    y = boardHeight * top,
                                )
                                .width(boardWidth * widthFraction)
                                .height(boardHeight * heightFraction)
                                .clickable { onItemTap(index, item) }
                                .semantics {
                                    contentDescription =
                                        item.contextLabel()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item.text.isNotBlank()) {
                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography
                                        .bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            scheme.surface
                                                .copy(alpha = 0.85f),
                                        )
                                        .padding(
                                            horizontal = 5.dp,
                                            vertical = 2.dp,
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

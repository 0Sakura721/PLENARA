package com.plenara.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.io.FileOutputStream

/**
 * One pen stroke. Points are normalized to 0..1 relative to the canvas and
 * [widthFraction] is relative to the canvas width, so the exported bitmap
 * matches what was drawn regardless of screen or bitmap size.
 */
private data class SketchStroke(
    val points: List<Offset>,
    val color: Color,
    val widthFraction: Float,
)

private val PenColors: List<Pair<String, Color>> = listOf(
    "黑" to Color(0xFF212121),
    "红" to Color(0xFFC62828),
    "蓝" to Color(0xFF1565C0),
    "绿" to Color(0xFF2E7D32),
    "橙" to Color(0xFFEF6C00),
)

/**
 * Full-screen drawing pad for sketch questions. On send, strokes are
 * rendered to a white-background PNG in the cache dir and handed to
 * [onSend]; the dialog then dismisses itself.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrawingPadDialog(onDismiss: () -> Unit, onSend: (File) -> Unit) {
    val context = LocalContext.current
    var strokes by remember { mutableStateOf<List<SketchStroke>>(emptyList()) }
    var currentStroke by remember { mutableStateOf<SketchStroke?>(null) }
    var selectedColor by remember { mutableStateOf(PenColors[0].second) }
    var penWidth by remember { mutableStateOf(6f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var saveFailed by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            // Full-screen dialog outside the Scaffold: apply system-bar
            // insets here, and center the pad with a max width on wide
            // screens so the canvas does not stretch edge to edge.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 900.dp)
                    .fillMaxHeight()
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "手绘提问",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (!LocalAdaptive.current.shortHeight) {
                    Text(
                        text = "在下方画出你的问题或草图，发送后模型会结合图片一起回答。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(16.dp),
                        )
                        .onSizeChanged { canvasSize = it },
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedColor, penWidth, canvasSize) {
                                val canvasWidth = size.width
                                val canvasHeight = size.height
                                val strokeWidthFraction = if (canvasWidth > 0) {
                                    penWidth.dp.toPx() / canvasWidth
                                } else {
                                    0.01f
                                }

                                fun normalize(position: Offset): Offset = Offset(
                                    x = if (canvasWidth > 0) {
                                        (position.x / canvasWidth).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    },
                                    y = if (canvasHeight > 0) {
                                        (position.y / canvasHeight).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    },
                                )

                                detectDragGestures(
                                    onDragStart = { offset ->
                                        saveFailed = false
                                        currentStroke = SketchStroke(
                                            points = listOf(normalize(offset)),
                                            color = selectedColor,
                                            widthFraction = strokeWidthFraction,
                                        )
                                    },
                                    onDragEnd = {
                                        currentStroke?.let { stroke ->
                                            if (stroke.points.isNotEmpty()) {
                                                strokes = strokes + stroke
                                            }
                                        }
                                        currentStroke = null
                                    },
                                    onDragCancel = {
                                        currentStroke?.let { stroke ->
                                            if (stroke.points.isNotEmpty()) {
                                                strokes = strokes + stroke
                                            }
                                        }
                                        currentStroke = null
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val stroke = currentStroke
                                        if (stroke != null) {
                                            currentStroke = stroke.copy(
                                                points = stroke.points +
                                                    normalize(change.position),
                                            )
                                        }
                                    },
                                )
                            }
                            .pointerInput(selectedColor, penWidth, canvasSize) {
                                val canvasWidth = size.width
                                val canvasHeight = size.height
                                val fraction = if (canvasWidth > 0) {
                                    penWidth.dp.toPx() / canvasWidth
                                } else {
                                    0.01f
                                }
                                detectTapGestures { offset ->
                                    saveFailed = false
                                    val point = Offset(
                                        x = if (canvasWidth > 0) {
                                            (offset.x / canvasWidth).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        },
                                        y = if (canvasHeight > 0) {
                                            (offset.y / canvasHeight).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        },
                                    )
                                    strokes = strokes + SketchStroke(
                                        points = listOf(point),
                                        color = selectedColor,
                                        widthFraction = fraction,
                                    )
                                }
                            },
                    ) {
                        val allStrokes = if (currentStroke != null) {
                            strokes + currentStroke!!
                        } else {
                            strokes
                        }
                        allStrokes.forEach { stroke ->
                            if (stroke.points.isEmpty()) return@forEach
                            val strokeWidthPx =
                                (stroke.widthFraction * size.width).coerceAtLeast(1f)
                            if (stroke.points.size == 1) {
                                val point = stroke.points[0]
                                drawCircle(
                                    color = stroke.color,
                                    radius = strokeWidthPx / 2f,
                                    center = Offset(
                                        x = point.x * size.width,
                                        y = point.y * size.height,
                                    ),
                                )
                            } else {
                                val path = Path().apply {
                                    val first = stroke.points[0]
                                    moveTo(first.x * size.width, first.y * size.height)
                                    for (i in 1 until stroke.points.size) {
                                        val point = stroke.points[i]
                                        lineTo(point.x * size.width, point.y * size.height)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = stroke.color,
                                    style = Stroke(
                                        width = strokeWidthPx,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                            }
                        }
                    }

                    if (strokes.isEmpty() && currentStroke == null) {
                        Text(
                            text = "在这里作画",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color(0xFF9E9E9E),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PenColors.forEach { (name, color) ->
                        val selected = color == selectedColor
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                                .copy(alpha = 0.25f)
                                        },
                                        shape = CircleShape,
                                    )
                                    .clickable { selectedColor = color },
                            )
                            Text(
                                text = name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = if (selected) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "粗细",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Slider(
                        value = penWidth,
                        onValueChange = { penWidth = it },
                        valueRange = 2f..24f,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(penWidth.dp)
                                .clip(CircleShape)
                                .background(selectedColor),
                        )
                    }
                }

                if (saveFailed) {
                    Text(
                        text = "保存图片失败，请重试。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (strokes.isEmpty()) {
                    Text(
                        text = "画布还是空的，先画点什么吧。",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (strokes.isNotEmpty()) {
                                strokes = strokes.dropLast(1)
                            }
                        },
                        enabled = strokes.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("撤销")
                    }
                    OutlinedButton(
                        onClick = {
                            strokes = emptyList()
                            currentStroke = null
                        },
                        enabled = strokes.isNotEmpty() || currentStroke != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("清空")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("取消")
                    }
                    Button(
                        onClick = {
                            val file = renderSketchToFile(context, strokes, canvasSize)
                            if (file != null) {
                                onSend(file)
                                onDismiss()
                            } else {
                                saveFailed = true
                            }
                        },
                        enabled = strokes.isNotEmpty(),
                        modifier = Modifier.weight(2f),
                    ) {
                        Text("发送给模型")
                    }
                }
            }
            }
        }
    }
}

/**
 * Renders [strokes] onto a white 1080px-wide bitmap (height follows the
 * on-screen canvas aspect ratio) and saves it as a PNG in the cache dir.
 * Returns null on any I/O failure.
 */
private fun renderSketchToFile(
    context: Context,
    strokes: List<SketchStroke>,
    canvasSize: IntSize,
): File? = runCatching {
    val bitmapWidth = 1080
    val bitmapHeight = if (canvasSize.width > 0 && canvasSize.height > 0) {
        (bitmapWidth.toFloat() * canvasSize.height / canvasSize.width)
            .toInt()
            .coerceIn(540, 2160)
    } else {
        1350
    }
    val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
    try {
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val strokeWidthPx = (stroke.widthFraction * bitmapWidth).coerceAtLeast(2f)
            paint.color = stroke.color.toArgb()
            paint.strokeWidth = strokeWidthPx
            if (stroke.points.size == 1) {
                val point = stroke.points[0]
                paint.style = Paint.Style.FILL
                canvas.drawCircle(
                    point.x * bitmapWidth,
                    point.y * bitmapHeight,
                    strokeWidthPx / 2f,
                    paint,
                )
                paint.style = Paint.Style.STROKE
            } else {
                val path = android.graphics.Path().apply {
                    val first = stroke.points[0]
                    moveTo(first.x * bitmapWidth, first.y * bitmapHeight)
                    for (i in 1 until stroke.points.size) {
                        val point = stroke.points[i]
                        lineTo(point.x * bitmapWidth, point.y * bitmapHeight)
                    }
                }
                canvas.drawPath(path, paint)
            }
        }
        val file = File(
            context.cacheDir,
            "sketch_${System.currentTimeMillis()}.png",
        )
        FileOutputStream(file).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
        file
    } finally {
        bitmap.recycle()
    }
}.getOrNull()

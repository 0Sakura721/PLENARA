package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.plenara.app.agent.ExprEvaluator
import com.plenara.app.agent.PlotData
import com.plenara.app.agent.PlotFunction
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

// ===========================================================================
// plenara-plot card: native Canvas function plot with parameter sliders,
// trace readout, pan and zoom.
//
// Gesture contract inside the session page (HorizontalPager + LazyColumn):
// - 描点 mode (default): horizontal drag scrubs the trace line and consumes
//   horizontal movement, so the pager does not flip pages mid-scrub;
//   vertical movement is left alone, so the list still scrolls when the
//   drag starts on the canvas. Tap places the trace line.
// - 平移 mode: full 2-D drag pans the view (consumes both axes, so page
//   scroll/pager yield while panning — the user opted in explicitly).
// Zoom is via the +/- buttons (pinch would fight the pager/list worse).
// ===========================================================================

private enum class PlotMode { Trace, Pan }

private data class CompiledPlotFunction(
    val function: PlotFunction,
    val eval: (Double, Map<String, Double>) -> Double,
    val colorIndex: Int,
)

private const val PLOT_SAMPLES = 241
private val PLOT_INSET_LEFT = 42.dp
private val PLOT_INSET_RIGHT = 10.dp
private val PLOT_INSET_TOP = 10.dp
private val PLOT_INSET_BOTTOM = 24.dp

/** Distinct curve hues, tuned per theme (independent of the DIY accent). */
private fun plotPalette(dark: Boolean): List<Color> = if (dark) {
    listOf(
        Color(0xFF6CB2F5), Color(0xFFFF8A80), Color(0xFF4CC38A),
        Color(0xFFF5B84C), Color(0xFFB79CFF), Color(0xFF45C8D8),
    )
} else {
    listOf(
        Color(0xFF2563EB), Color(0xFFDC2626), Color(0xFF059669),
        Color(0xFFD97706), Color(0xFF7C3AED), Color(0xFF0891B2),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlotCard(plot: PlotData, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val palette = remember(scheme.background) {
        plotPalette(scheme.background.luminance() < 0.5f)
    }
    val compiled = remember(plot) {
        val paramNames = plot.params.map { it.name }.toSet()
        plot.functions.mapIndexedNotNull { index, function ->
            ExprEvaluator.compile(function.expr, paramNames)?.let { eval ->
                CompiledPlotFunction(function, eval, index)
            }
        }
    }

    // State holders (not delegated vars) so gesture detectors keyed only
    // on mode always read/write the current values.
    val paramValuesState = remember(plot) {
        mutableStateOf(plot.params.associate { it.name to it.value })
    }
    val paramValues by paramValuesState
    val viewXState = remember(plot) { mutableStateOf(plot.xMin to plot.xMax) }
    val viewX by viewXState
    val fixedY = remember(plot) {
        if (plot.yMin != null && plot.yMax != null) {
            plot.yMin to plot.yMax
        } else {
            null
        }
    }
    val manualYState = remember(plot) { mutableStateOf(fixedY) }
    val manualY by manualYState
    val traceXState = remember(plot) { mutableStateOf<Double?>(null) }
    val traceX by traceXState
    var mode by remember(plot) { mutableStateOf(PlotMode.Trace) }

    val samples = remember(compiled, paramValues, viewX) {
        val (xMin, xMax) = viewX
        compiled.map { fn ->
            List(PLOT_SAMPLES) { i ->
                val x = xMin + (xMax - xMin) * i / (PLOT_SAMPLES - 1)
                x to fn.eval(x, paramValues)
            }
        }
    }
    val autoY = remember(samples, plot) { computePlotAutoY(samples, plot) }
    val effectiveY = manualY ?: autoY
    val effectiveYRef = rememberUpdatedState(effectiveY)
    val traceYs = remember(compiled, paramValues, traceX) {
        val x = traceX
        if (x == null) {
            emptyList()
        } else {
            compiled.map { it.eval(x, paramValues) }
        }
    }

    fun zoom(factor: Double) {
        val (xMin, xMax) = viewXState.value
        val centerX = (xMin + xMax) / 2
        val newWidth = ((xMax - xMin) * factor).coerceIn(1e-6, 4e6)
        viewXState.value = (centerX - newWidth / 2) to (centerX + newWidth / 2)
        manualYState.value?.let { (yMin, yMax) ->
            val centerY = (yMin + yMax) / 2
            val newHeight = ((yMax - yMin) * factor).coerceIn(1e-6, 4e6)
            manualYState.value =
                (centerY - newHeight / 2) to (centerY + newHeight / 2)
        }
    }

    fun reset() {
        viewXState.value = plot.xMin to plot.xMax
        manualYState.value = fixedY
        paramValuesState.value = plot.params.associate { it.name to it.value }
        traceXState.value = null
    }

    val textMeasurer = rememberTextMeasurer()
    // Hoist theme colors: Canvas draw scope must not read MaterialTheme.
    val gridColor = scheme.outlineVariant.copy(alpha = 0.55f)
    val axisColor = scheme.onSurfaceVariant.copy(alpha = 0.65f)
    val borderColor = scheme.outlineVariant.copy(alpha = 0.8f)
    val tickStyle = TextStyle(fontSize = 11.sp, color = scheme.onSurfaceVariant)
    val labelStyle = TextStyle(fontSize = 11.sp, color = scheme.onSurface)
    val labelBg = scheme.surface.copy(alpha = 0.88f)
    val pointCore = scheme.surface

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PDim.radiusM))
            .background(scheme.onSurface.copy(alpha = 0.04f))
            .border(
                width = PDim.hairline,
                color = scheme.outlineVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(PDim.radiusM),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(PDim.gapS),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(kind = PIconKind.Chart, color = scheme.primary, size = 18.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = plot.title.ifBlank { "函数图像" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PlotIconButton(description = "缩小", onClick = { zoom(1.0 / 0.7) }) {
                Box(
                    Modifier
                        .size(width = 12.dp, height = 2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(scheme.onSurfaceVariant),
                )
            }
            Spacer(Modifier.width(6.dp))
            PlotIconButton(description = "放大", onClick = { zoom(0.7) }) {
                PIcon(
                    kind = PIconKind.Plus,
                    color = scheme.onSurfaceVariant,
                    size = 16.dp,
                )
            }
            Spacer(Modifier.width(6.dp))
            PlotIconButton(description = "重置视图与参数", onClick = { reset() }) {
                PIcon(
                    kind = PIconKind.Refresh,
                    color = scheme.onSurfaceVariant,
                    size = 16.dp,
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.65f))
                    .border(
                        PDim.hairline,
                        scheme.outline.copy(alpha = 0.3f),
                        RoundedCornerShape(999.dp),
                    )
                    .padding(2.dp),
            ) {
                PlotModeChip(
                    label = "描点",
                    selected = mode == PlotMode.Trace,
                    onClick = { mode = PlotMode.Trace },
                )
                PlotModeChip(
                    label = "平移",
                    selected = mode == PlotMode.Pan,
                    onClick = { mode = PlotMode.Pan },
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "x ∈ [${formatPlotNumber(viewX.first)}, " +
                    "${formatPlotNumber(viewX.second)}]",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(PDim.radiusS))
                .background(scheme.surfaceContainerLowest)
                .pointerInput(mode) {
                    // Convert a canvas x pixel to data x under the
                    // current view; reads state holders, never stale.
                    fun dataXAt(px: Float): Double {
                        val left = PLOT_INSET_LEFT.toPx()
                        val plotW = size.width - left - PLOT_INSET_RIGHT.toPx()
                        val (xMin, xMax) = viewXState.value
                        if (plotW <= 0f) return (xMin + xMax) / 2
                        val fraction = ((px - left) / plotW).coerceIn(0f, 1f)
                        return xMin + fraction * (xMax - xMin)
                    }
                    if (mode == PlotMode.Trace) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                traceXState.value = dataXAt(offset.x)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                traceXState.value = dataXAt(change.position.x)
                            },
                        )
                    } else {
                        var startOffset = Offset.Zero
                        var startViewX = viewXState.value
                        var startViewY = effectiveYRef.value
                        detectDragGestures(
                            onDragStart = { offset ->
                                startOffset = offset
                                startViewX = viewXState.value
                                startViewY = effectiveYRef.value
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val left = PLOT_INSET_LEFT.toPx()
                                val top = PLOT_INSET_TOP.toPx()
                                val plotW = size.width - left -
                                    PLOT_INSET_RIGHT.toPx()
                                val plotH = size.height - top -
                                    PLOT_INSET_BOTTOM.toPx()
                                if (plotW <= 0f || plotH <= 0f) {
                                    return@detectDragGestures
                                }
                                val dx = change.position.x - startOffset.x
                                val dy = change.position.y - startOffset.y
                                val shiftX = -dx / plotW *
                                    (startViewX.second - startViewX.first)
                                viewXState.value =
                                    (startViewX.first + shiftX) to
                                        (startViewX.second + shiftX)
                                val shiftY = dy / plotH *
                                    (startViewY.second - startViewY.first)
                                manualYState.value =
                                    (startViewY.first + shiftY) to
                                        (startViewY.second + shiftY)
                            },
                        )
                    }
                }
                .pointerInput(mode) {
                    if (mode == PlotMode.Trace) {
                        detectTapGestures { offset ->
                            val left = PLOT_INSET_LEFT.toPx()
                            val plotW = size.width - left -
                                PLOT_INSET_RIGHT.toPx()
                            val (xMin, xMax) = viewXState.value
                            if (plotW > 0f) {
                                val fraction = ((offset.x - left) / plotW)
                                    .coerceIn(0f, 1f)
                                traceXState.value =
                                    xMin + fraction * (xMax - xMin)
                            }
                        }
                    }
                },
        ) {
            val left = PLOT_INSET_LEFT.toPx()
            val right = size.width - PLOT_INSET_RIGHT.toPx()
            val top = PLOT_INSET_TOP.toPx()
            val bottom = size.height - PLOT_INSET_BOTTOM.toPx()
            val plotW = right - left
            val plotH = bottom - top
            if (plotW <= 0f || plotH <= 0f) return@Canvas
            val (xMin, xMax) = viewX
            val (yMin, yMax) = effectiveY
            fun xToPx(x: Double): Float =
                left + ((x - xMin) / (xMax - xMin) * plotW).toFloat()
            fun yToPx(y: Double): Float =
                bottom - ((y - yMin) / (yMax - yMin) * plotH).toFloat()

            // Grid + tick labels.
            val (xTicks, xStep) = nicePlotTicks(xMin, xMax)
            for (tick in xTicks) {
                val px = xToPx(tick)
                drawLine(gridColor, Offset(px, top), Offset(px, bottom), 1f)
                val text = formatPlotTick(tick, xStep)
                val measured = textMeasurer.measure(text, tickStyle)
                val labelX = (px - measured.size.width / 2f)
                    .coerceIn(0f, size.width - measured.size.width)
                drawText(
                    textMeasurer,
                    text,
                    topLeft = Offset(labelX, bottom + 4.dp.toPx()),
                    style = tickStyle,
                )
            }
            val (yTicks, yStep) = nicePlotTicks(yMin, yMax)
            for (tick in yTicks) {
                val py = yToPx(tick)
                drawLine(gridColor, Offset(left, py), Offset(right, py), 1f)
                val text = formatPlotTick(tick, yStep)
                val measured = textMeasurer.measure(text, tickStyle)
                drawText(
                    textMeasurer,
                    text,
                    topLeft = Offset(
                        left - 6.dp.toPx() - measured.size.width,
                        py - measured.size.height / 2f,
                    ),
                    style = tickStyle,
                )
            }
            // Zero axes, stronger than the grid.
            if (xMin < 0 && xMax > 0) {
                val px = xToPx(0.0)
                drawLine(axisColor, Offset(px, top), Offset(px, bottom), 1.4f)
            }
            if (yMin < 0 && yMax > 0) {
                val py = yToPx(0.0)
                drawLine(axisColor, Offset(left, py), Offset(right, py), 1.4f)
            }
            drawRect(
                color = borderColor,
                topLeft = Offset(left, top),
                size = Size(plotW, plotH),
                style = Stroke(width = 1f),
            )

            clipRect(left = left, top = top, right = right, bottom = bottom) {
                // Segments under the curves.
                plot.segments.forEachIndexed { index, segment ->
                    val color = palette[
                        (compiled.size + index) % palette.size
                    ]
                    val a = Offset(xToPx(segment.x1), yToPx(segment.y1))
                    val b = Offset(xToPx(segment.x2), yToPx(segment.y2))
                    if (a.x.isFinite() && a.y.isFinite() &&
                        b.x.isFinite() && b.y.isFinite()
                    ) {
                        drawLine(
                            color,
                            Offset(a.x, a.y.coerceIn(top - plotH, bottom + plotH)),
                            Offset(b.x, b.y.coerceIn(top - plotH, bottom + plotH)),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(color, 3.dp.toPx(), a)
                        drawCircle(color, 3.dp.toPx(), b)
                    }
                }
                // Curves: break the path at non-finite samples and at
                // asymptote jumps (huge dy crossing the view center).
                val yMid = (yMin + yMax) / 2
                samples.forEachIndexed { fnIndex, points ->
                    val color = palette[
                        compiled[fnIndex].colorIndex % palette.size
                    ]
                    val path = Path()
                    var penDown = false
                    var prevY = Double.NaN
                    var prevPy = 0f
                    for ((x, y) in points) {
                        if (!y.isFinite()) {
                            penDown = false
                            prevY = Double.NaN
                            continue
                        }
                        val px = xToPx(x)
                        val py = yToPx(y)
                        if (!py.isFinite()) {
                            penDown = false
                            prevY = Double.NaN
                            continue
                        }
                        val clampedPy = py.coerceIn(top - plotH, bottom + plotH)
                        val asymptoteJump = penDown &&
                            abs(clampedPy - prevPy) > plotH * 1.2f &&
                            (prevY - yMid) * (y - yMid) < 0
                        if (!penDown || asymptoteJump) {
                            path.moveTo(px, clampedPy)
                        } else {
                            path.lineTo(px, clampedPy)
                        }
                        penDown = true
                        prevY = y
                        prevPy = clampedPy
                    }
                    drawPath(
                        path,
                        color,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                        ),
                    )
                }
                // Trace line + dots.
                val tx = traceX
                if (tx != null && tx in xMin..xMax) {
                    val px = xToPx(tx)
                    drawLine(
                        color = axisColor,
                        start = Offset(px, top),
                        end = Offset(px, bottom),
                        strokeWidth = 1.2f,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(6f, 6f),
                        ),
                    )
                    traceYs.forEachIndexed { fnIndex, y ->
                        if (!y.isFinite()) return@forEachIndexed
                        val py = yToPx(y)
                        if (py < top - 2f || py > bottom + 2f) {
                            return@forEachIndexed
                        }
                        val color = palette[
                            compiled[fnIndex].colorIndex % palette.size
                        ]
                        drawCircle(color, 5.dp.toPx(), Offset(px, py))
                        drawCircle(pointCore, 2.2.dp.toPx(), Offset(px, py))
                    }
                }
                // Points on top.
                plot.points.forEachIndexed { index, point ->
                    val color = palette[
                        (compiled.size + plot.segments.size + index) %
                            palette.size
                    ]
                    val center = Offset(xToPx(point.x), yToPx(point.y))
                    if (center.x.isFinite() && center.y.isFinite()) {
                        drawCircle(color, 4.5.dp.toPx(), center)
                        drawCircle(pointCore, 1.8.dp.toPx(), center)
                    }
                }
            }

            // Labels last (outside the clip so edge labels stay readable,
            // clamped into the canvas).
            plot.segments.forEach { segment ->
                if (segment.label.isBlank()) return@forEach
                val mid = Offset(
                    xToPx((segment.x1 + segment.x2) / 2),
                    yToPx((segment.y1 + segment.y2) / 2),
                )
                if (mid.x.isFinite() && mid.y.isFinite()) {
                    drawPlotLabel(
                        textMeasurer, segment.label,
                        Offset(mid.x + 6.dp.toPx(), mid.y - 16.dp.toPx()),
                        labelStyle, labelBg,
                    )
                }
            }
            plot.points.forEach { point ->
                if (point.label.isBlank()) return@forEach
                val center = Offset(xToPx(point.x), yToPx(point.y))
                if (center.x.isFinite() && center.y.isFinite()) {
                    drawPlotLabel(
                        textMeasurer, point.label,
                        Offset(center.x + 7.dp.toPx(), center.y - 18.dp.toPx()),
                        labelStyle, labelBg,
                    )
                }
            }
        }

        // Trace readout / interaction hint.
        val tx = traceX
        if (tx != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "x = ${formatPlotNumber(tx)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                compiled.forEachIndexed { index, fn ->
                    val y = traceYs.getOrNull(index)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(palette[fn.colorIndex % palette.size]),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${fn.function.label}：" +
                                if (y == null || !y.isFinite()) {
                                    "无定义"
                                } else {
                                    formatPlotNumber(y)
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            Text(
                text = if (mode == PlotMode.Trace) {
                    "点按或横向拖动描点 · 纵向滑动仍可滚动页面"
                } else {
                    "拖动画布平移视图 · 点「描点」切回描点"
                },
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }

        // Legend.
        val legendEntries = buildList {
            compiled.forEach { fn ->
                add(fn.function.label to palette[fn.colorIndex % palette.size])
            }
            plot.segments.forEachIndexed { index, segment ->
                if (segment.label.isNotBlank()) {
                    add(
                        segment.label to palette[
                            (compiled.size + index) % palette.size
                        ],
                    )
                }
            }
            plot.points.forEachIndexed { index, point ->
                if (point.label.isNotBlank()) {
                    add(
                        point.label to palette[
                            (compiled.size + plot.segments.size + index) %
                                palette.size
                        ],
                    )
                }
            }
        }
        if (legendEntries.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                legendEntries.forEach { (label, color) ->
                    Row(
                        modifier = Modifier
                            .widthIn(max = 200.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(scheme.surfaceContainerLow)
                            .border(
                                PDim.hairline,
                                scheme.outline.copy(alpha = 0.3f),
                                RoundedCornerShape(999.dp),
                            )
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(width = 14.dp, height = 3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(color),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Parameter sliders (realtime; snapped to the declared step).
        plot.params.forEach { param ->
            val value = paramValues[param.name] ?: param.value
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = param.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(44.dp),
                )
                Slider(
                    value = value.toFloat(),
                    onValueChange = { raw ->
                        val snapped = if (param.step > 0) {
                            val steps = ((raw - param.min) / param.step)
                                .roundToLong()
                            param.min + steps * param.step
                        } else {
                            raw.toDouble()
                        }
                        paramValuesState.value = paramValuesState.value +
                            (param.name to snapped.coerceIn(param.min, param.max))
                    },
                    valueRange = param.min.toFloat()..
                        maxOf(param.max.toFloat(), param.min.toFloat() + 1e-6f),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatPlotNumber(value),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(56.dp),
                )
            }
        }
    }
}

@Composable
private fun PlotIconButton(
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.65f))
            .border(
                PDim.hairline,
                scheme.outline.copy(alpha = 0.3f),
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun PlotModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) {
            scheme.onPrimaryContainer
        } else {
            scheme.onSurfaceVariant
        },
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) scheme.primaryContainer else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/** Small label with a soft backdrop, clamped inside the canvas. */
private fun DrawScope.drawPlotLabel(
    textMeasurer: TextMeasurer,
    text: String,
    topLeft: Offset,
    style: TextStyle,
    background: Color,
) {
    val measured = textMeasurer.measure(text, style)
    val padX = 4.dp.toPx()
    val padY = 1.5.dp.toPx()
    val width = measured.size.width + padX * 2
    val height = measured.size.height + padY * 2
    val x = topLeft.x.coerceIn(0f, (size.width - width).coerceAtLeast(0f))
    val y = topLeft.y.coerceIn(0f, (size.height - height).coerceAtLeast(0f))
    drawRoundRect(
        color = background,
        topLeft = Offset(x, y),
        size = Size(width, height),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
    )
    drawText(
        textMeasurer,
        text,
        topLeft = Offset(x + padX, y + padY),
        style = style,
    )
}

/**
 * Auto y-domain from sampled values: 2%-98% percentile clamp (asymptotes
 * like tan must not flatten the rest), expanded to cover declared
 * points/segments, padded, pulled to zero when zero is just outside,
 * then overridden per side by an explicit yMin/yMax.
 */
private fun computePlotAutoY(
    samples: List<List<Pair<Double, Double>>>,
    plot: PlotData,
): Pair<Double, Double> {
    val finite = samples.flatMap { points ->
        points.mapNotNull { (_, y) -> y.takeIf { it.isFinite() } }
    }.sorted()
    var lo: Double
    var hi: Double
    if (finite.isEmpty()) {
        lo = -10.0
        hi = 10.0
    } else {
        lo = finite[(finite.size * 0.02).toInt().coerceIn(0, finite.lastIndex)]
        hi = finite[
            (finite.size * 0.98).toInt().coerceIn(0, finite.lastIndex)
        ]
    }
    // Declared points/segments are deliberate: always keep them in view.
    val declaredYs = plot.points.map { it.y } +
        plot.segments.flatMap { listOf(it.y1, it.y2) }
    for (y in declaredYs) {
        if (y < lo) lo = y
        if (y > hi) hi = y
    }
    if (hi - lo < 1e-9) {
        val pad = maxOf(1.0, abs(lo) * 0.1)
        lo -= pad
        hi += pad
    }
    val span = hi - lo
    lo -= span * 0.08
    hi += span * 0.08
    // Pull a nearby zero into view so the axis reads naturally.
    if (lo > 0 && lo <= hi * 0.2) lo = 0.0
    if (hi < 0 && hi >= lo * 0.2) hi = 0.0
    plot.yMin?.let { lo = it }
    plot.yMax?.let { hi = it }
    if (hi <= lo) {
        val center = (lo + hi) / 2
        lo = center - 1
        hi = center + 1
    }
    return lo to hi
}

/** "Nice" 1/2/5×10^k ticks targeting about five divisions. */
private fun nicePlotTicks(min: Double, max: Double): Pair<List<Double>, Double> {
    val span = max - min
    if (!span.isFinite() || span <= 0) return emptyList<Double>() to 1.0
    val rawStep = span / 5
    val magnitude = 10.0.pow(floor(log10(rawStep)))
    val normalized = rawStep / magnitude
    val step = when {
        normalized < 1.5 -> magnitude
        normalized < 3.5 -> 2 * magnitude
        normalized < 7.5 -> 5 * magnitude
        else -> 10 * magnitude
    }
    val ticks = mutableListOf<Double>()
    var tick = ceil(min / step) * step
    while (tick <= max + step * 1e-9 && ticks.size < 12) {
        ticks += tick
        tick += step
    }
    return ticks to step
}

private fun trimPlotNumber(text: String): String {
    var out = text
    if (out.contains('.')) {
        out = out.trimEnd('0').trimEnd('.')
    }
    return if (out == "-0" || out.isEmpty()) "0" else out
}

private fun formatPlotNumber(value: Double): String {
    if (!value.isFinite()) return "无定义"
    val magnitude = abs(value)
    return if (magnitude >= 100_000 || (magnitude in 0.0..0.0001 && value != 0.0)) {
        String.format(Locale.US, "%.3e", value)
    } else {
        trimPlotNumber(String.format(Locale.US, "%.4f", value))
    }
}

private fun formatPlotTick(value: Double, step: Double): String {
    if (abs(value) >= 100_000 || (step < 0.0001 && value != 0.0)) {
        return String.format(Locale.US, "%.2e", value)
    }
    val decimals = when {
        step >= 1 -> 0
        step >= 0.1 -> 1
        step >= 0.01 -> 2
        step >= 0.001 -> 3
        else -> 4
    }
    return trimPlotNumber(
        String.format(Locale.US, "%.${decimals}f", value),
    )
}

package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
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
import androidx.compose.ui.graphics.luminance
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
import com.plenara.app.agent.SimParam
import com.plenara.app.agent.SimPhysics
import com.plenara.app.agent.SimSpec
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin

// ===========================================================================
// plenara-sim card: animated physics experiment (Canvas) with realtime
// parameter sliders, play/pause + speed, and live formula readouts.
//
// Gesture contract: sliders are Material3 Sliders, which consume their
// horizontal drag in the child, so the session pager does not flip pages
// mid-drag (same contract as PlotCard). Chips are plain clickables with
// no transition delay (zero click latency).
//
// Animation clock: a MutableFloatState read only inside the Canvas draw
// phase (and the pendulum energy bars), so frames redraw the canvas
// without recomposing sliders/readouts. The loop pauses when the
// enclosing keep-alive page is hidden (LocalPageVisible) or paused;
// motion=off starts paused but the learner can still press 播放.
// ===========================================================================

private fun simPalette(dark: Boolean): List<Color> = if (dark) {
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

private class SimColors(
    val palette: List<Color>,
    val axis: Color,
    val grid: Color,
    val labelStyle: TextStyle,
    val labelBg: Color,
    val surface: Color,
)

private fun simKindLabel(kind: String): String = when (kind) {
    "projectile" -> "斜抛运动"
    "pendulum" -> "单摆"
    "spring" -> "弹簧振子"
    "circuit", "circuit-series" -> "串联电路"
    "circuit-parallel" -> "并联电路"
    "optics" -> "透镜成像"
    "wave" -> "波的叠加"
    else -> "自定义实验"
}

private fun snapSimValue(param: SimParam, raw: Double): Double {
    if (!raw.isFinite()) return param.value
    val snapped = if (param.step > 0) {
        param.min + ((raw - param.min) / param.step).roundToLong() * param.step
    } else {
        raw
    }
    return snapped.coerceIn(param.min, param.max)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SimCard(
    spec: SimSpec,
    modifier: Modifier = Modifier,
    externalParams: Map<String, Double> = emptyMap(),
    paramNonce: Int = 0,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = remember(scheme.background) {
        simPalette(scheme.background.luminance() < 0.5f)
    }
    val motionEnabled = rememberMotionEnabled()
    val pageVisible = LocalPageVisible.current
    val isCircuit = spec.kind.startsWith("circuit")

    val valuesState = remember(spec) {
        mutableStateOf(spec.params.associate { it.name to it.value })
    }
    val values by valuesState
    var circuitParallel by remember(spec) {
        mutableStateOf(
            spec.kind == "circuit-parallel" ||
                (valuesState.value["parallel"] ?: valuesState.value["mode"]
                    ?: 0.0) >= 0.5,
        )
    }
    var playing by remember(spec) { mutableStateOf(motionEnabled) }
    var speed by remember(spec) { mutableFloatStateOf(1f) }
    val timeState = remember(spec) { mutableFloatStateOf(0f) }

    // Teacher setParam: apply external values when the nonce changes.
    // Keyed on the nonce only, so later slider edits are never stomped
    // by recomposition with the same nonce.
    val externalRef = rememberUpdatedState(externalParams)
    LaunchedEffect(paramNonce) {
        if (paramNonce == 0) return@LaunchedEffect
        val external = externalRef.value
        if (external.isEmpty()) return@LaunchedEffect
        var next = valuesState.value
        for (param in spec.params) {
            val raw = external[param.name] ?: continue
            next = next + (param.name to snapSimValue(param, raw))
        }
        valuesState.value = next
        (external["parallel"] ?: external["mode"])?.let { mode ->
            if (mode.isFinite()) circuitParallel = mode >= 0.5
        }
    }

    val speedRef = rememberUpdatedState(speed)
    LaunchedEffect(playing, pageVisible) {
        if (!playing || !pageVisible) return@LaunchedEffect
        var lastFrame = -1L
        while (true) {
            withFrameMillis { frame ->
                if (lastFrame >= 0) {
                    val dtMs = (frame - lastFrame).coerceIn(0L, 50L)
                    timeState.floatValue += dtMs / 1000f * speedRef.value
                }
                lastFrame = frame
            }
        }
    }

    val customEval = remember(spec) {
        if (spec.kind == "custom" && spec.expr != null) {
            ExprEvaluator.compile(
                spec.expr,
                spec.params.map { it.name }.toSet() + "t",
            )
        } else {
            null
        }
    }

    val readouts = remember(spec, values, circuitParallel) {
        simReadouts(spec.kind, values, circuitParallel)
    }
    val textMeasurer = rememberTextMeasurer()
    val colors = SimColors(
        palette = palette,
        axis = scheme.onSurfaceVariant.copy(alpha = 0.65f),
        grid = scheme.outlineVariant.copy(alpha = 0.55f),
        labelStyle = TextStyle(fontSize = 11.sp, color = scheme.onSurface),
        labelBg = scheme.surface.copy(alpha = 0.88f),
        surface = scheme.surface,
    )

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
            PIcon(kind = PIconKind.Orbit, color = scheme.primary, size = 18.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = spec.title.ifBlank { "互动实验" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (isCircuit) {
                    if (circuitParallel) "并联电路" else "串联电路"
                } else {
                    simKindLabel(spec.kind)
                },
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onPrimaryContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.primaryContainer)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SimChip(
                label = if (playing) "暂停" else "播放",
                selected = playing,
                description = if (playing) "暂停动画" else "播放动画",
            ) { playing = !playing }
            listOf(0.5f, 1f, 2f).forEach { rate ->
                SimChip(
                    label = "${simFmt(rate.toDouble())}×",
                    selected = speed == rate,
                    description = "动画速度 ${rate} 倍",
                ) { speed = rate }
            }
            SimChip(label = "重置", selected = false, description = "重置动画与参数") {
                timeState.floatValue = 0f
                valuesState.value =
                    spec.params.associate { it.name to it.value }
            }
            if (isCircuit) {
                Spacer(Modifier.weight(1f))
                SimChip(
                    label = "串联",
                    selected = !circuitParallel,
                    description = "串联电路",
                ) { circuitParallel = false }
                SimChip(
                    label = "并联",
                    selected = circuitParallel,
                    description = "并联电路",
                ) { circuitParallel = true }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(RoundedCornerShape(PDim.radiusS))
                .background(scheme.surfaceContainerLowest)
                .border(
                    PDim.hairline,
                    scheme.outlineVariant.copy(alpha = 0.7f),
                    RoundedCornerShape(PDim.radiusS),
                )
                .semantics {
                    contentDescription =
                        "互动实验画布：${spec.title}（${simKindLabel(spec.kind)}）"
                },
        ) {
            // Read in draw phase only: frames invalidate the canvas,
            // not the whole card composition.
            val time = timeState.floatValue.toDouble()
            when (spec.kind) {
                "projectile" -> drawProjectile(values, time, colors, textMeasurer)
                "pendulum" -> drawPendulum(values, time, colors, textMeasurer)
                "spring" -> drawSpring(values, time, colors, textMeasurer)
                "circuit", "circuit-series", "circuit-parallel" ->
                    drawCircuit(values, circuitParallel, time, colors, textMeasurer)
                "optics" -> drawOptics(values, time, colors, textMeasurer)
                "wave" -> drawWave(values, time, colors, textMeasurer)
                else -> drawCustom(values, time, customEval, spec.expr, colors, textMeasurer)
            }
        }

        if (spec.kind == "pendulum") {
            SimEnergyBars(values = values, timeState = timeState, palette = palette)
        }

        if (readouts.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                readouts.forEach { (label, value) ->
                    Row(
                        modifier = Modifier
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
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = value,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }

        // Parameter sliders (realtime; snapped to the declared step).
        // parallel/mode is the circuit toggle above, not a slider.
        spec.params
            .filter { it.name != "parallel" && it.name != "mode" }
            .forEach { param ->
                val value = values[param.name] ?: param.value
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = param.label.ifBlank { param.name },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(88.dp),
                    )
                    Slider(
                        value = value.toFloat(),
                        onValueChange = { raw ->
                            valuesState.value = valuesState.value +
                                (param.name to snapSimValue(param, raw.toDouble()))
                        },
                        valueRange = param.min.toFloat()..
                            maxOf(param.max.toFloat(), param.min.toFloat() + 1e-6f),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = simFmt(value) +
                            if (param.unit.isNotBlank()) " ${param.unit}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.width(78.dp),
                    )
                }
            }

        if (spec.note.isNotBlank()) {
            Text(
                text = spec.note,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Text(
            text = "拖动滑杆实时改变参数 · 观察读数如何变化",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SimChip(
    label: String,
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) {
                    scheme.primaryContainer
                } else {
                    scheme.surfaceContainerHigh.copy(alpha = 0.65f)
                },
            )
            .border(
                PDim.hairline,
                scheme.outline.copy(alpha = 0.3f),
                RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/** Pendulum kinetic/potential energy split, updated per frame. */
@Composable
private fun SimEnergyBars(
    values: Map<String, Double>,
    timeState: MutableFloatState,
    palette: List<Color>,
) {
    val scheme = MaterialTheme.colorScheme
    val length = values["length"] ?: 1.0
    val angle0 = values["angle0"] ?: 40.0
    val g = values["g"] ?: 9.8
    // Read here (own scope) so only the bars recompose per frame.
    val angle = SimPhysics.pendulumAngleAt(
        length, angle0, g, timeState.floatValue.toDouble(),
    )
    val (kinetic, potential) =
        SimPhysics.pendulumEnergyFractions(angle, angle0)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            Triple("动能", kinetic, palette[0]),
            Triple("势能", potential, palette[3 % palette.size]),
        ).forEach { (label, fraction, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.width(36.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceVariant.copy(alpha = 0.6f)),
                ) {
                    if (fraction > 0.001) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction.toFloat().coerceIn(0.02f, 1f))
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(color),
                        )
                    }
                }
                Text(
                    text = "${(fraction * 100).roundToLong()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(42.dp),
                )
            }
        }
    }
}

private fun simReadouts(
    kind: String,
    v: Map<String, Double>,
    parallel: Boolean,
): List<Pair<String, String>> = when (kind) {
    "projectile" -> {
        val v0 = v["v0"] ?: 20.0
        val angle = v["angle"] ?: 45.0
        val g = v["g"] ?: 9.8
        listOf(
            "射程" to "${simFmt(SimPhysics.projectileRange(v0, angle, g))} m",
            "最高点" to "${simFmt(SimPhysics.projectileMaxHeight(v0, angle, g))} m",
            "飞行时间" to "${simFmt(SimPhysics.projectileFlightTime(v0, angle, g))} s",
            "水平分速度" to "${simFmt(v0 * cos(Math.toRadians(angle)))} m/s",
            "竖直分速度" to "${simFmt(v0 * sin(Math.toRadians(angle)))} m/s",
        )
    }
    "pendulum" -> {
        val length = v["length"] ?: 1.0
        val angle0 = v["angle0"] ?: 40.0
        val g = v["g"] ?: 9.8
        listOf(
            "周期" to "${simFmt(SimPhysics.pendulumPeriod(length, g))} s",
            "频率" to "${simFmt(SimPhysics.pendulumFrequency(length, g))} Hz",
            "最大速度" to
                "${simFmt(SimPhysics.pendulumMaxSpeed(length, angle0, g))} m/s",
        )
    }
    "spring" -> {
        val k = v["k"] ?: 50.0
        val mass = v["mass"] ?: 1.0
        val amplitude = v["amplitude"] ?: 0.4
        listOf(
            "周期" to "${simFmt(SimPhysics.springPeriod(mass, k))} s",
            "角频率" to "${simFmt(SimPhysics.springAngularFrequency(mass, k))} rad/s",
            "最大加速度" to
                "${simFmt(SimPhysics.springMaxAcceleration(k, mass, amplitude))} m/s²",
            "最大速度" to "${simFmt(SimPhysics.springMaxSpeed(mass, k, amplitude))} m/s",
        )
    }
    "circuit", "circuit-series", "circuit-parallel" -> {
        val voltage = v["voltage"] ?: 12.0
        val r = SimPhysics.circuit(voltage, v["R1"] ?: 10.0, v["R2"] ?: 20.0, parallel)
        buildList {
            add("总电阻" to "${simFmt(r.totalResistance)} Ω")
            add("总电流" to "${simFmt(r.totalCurrent)} A")
            if (parallel) {
                add("I1" to "${simFmt(r.current1)} A")
                add("I2" to "${simFmt(r.current2)} A")
            }
            add("U1" to "${simFmt(r.voltage1)} V")
            add("U2" to "${simFmt(r.voltage2)} V")
            add("P1" to "${simFmt(r.power1)} W")
            add("P2" to "${simFmt(r.power2)} W")
            add("总功率" to "${simFmt(r.totalPower)} W")
        }
    }
    "optics" -> {
        val focal = v["focal"] ?: 10.0
        val objectDistance = v["objectDistance"] ?: 30.0
        val r = SimPhysics.optics(focal, objectDistance)
        listOf(
            "像距" to if (r.imageDistance.isFinite()) {
                "${simFmt(r.imageDistance)} cm"
            } else {
                "无穷远"
            },
            "放大率" to if (r.magnification.isFinite()) {
                simFmt(r.magnification)
            } else {
                "—"
            },
            "成像性质" to r.nature,
        )
    }
    "wave" -> {
        val wavelength = v["wavelength"] ?: 4.0
        val frequency = v["frequency"] ?: 0.5
        listOf(
            "波速" to "${simFmt(SimPhysics.waveSpeed(wavelength, frequency))} m/s",
            "周期" to "${simFmt(SimPhysics.wavePeriod(frequency))} s",
            "角频率" to "${simFmt(2 * PI * frequency)} rad/s",
        )
    }
    else -> emptyList()
}

private fun simFmt(value: Double): String {
    if (!value.isFinite()) return "—"
    val magnitude = abs(value)
    val text = if (magnitude >= 100_000 ||
        (magnitude in 0.0..0.0001 && value != 0.0)
    ) {
        String.format(Locale.US, "%.3e", value)
    } else {
        String.format(Locale.US, "%.3f", value)
    }
    var out = text
    if (out.contains('.') && !out.contains('e')) {
        out = out.trimEnd('0').trimEnd('.')
    }
    return if (out == "-0" || out.isEmpty()) "0" else out
}

// ---------------------------------------------------------------------------
// Canvas scenes. All geometry is derived analytically from (params, time),
// so trails are exact past positions, not stored history.
// ---------------------------------------------------------------------------

private fun DrawScope.simLabel(
    measurer: TextMeasurer,
    text: String,
    topLeft: Offset,
    colors: SimColors,
    style: TextStyle = colors.labelStyle,
) {
    val measured = measurer.measure(text, style)
    val padX = 4.dp.toPx()
    val padY = 1.5.dp.toPx()
    val width = measured.size.width + padX * 2
    val height = measured.size.height + padY * 2
    val x = topLeft.x.coerceIn(0f, (size.width - width).coerceAtLeast(0f))
    val y = topLeft.y.coerceIn(0f, (size.height - height).coerceAtLeast(0f))
    drawRoundRect(
        color = colors.labelBg,
        topLeft = Offset(x, y),
        size = Size(width, height),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
    )
    drawText(measurer, text, topLeft = Offset(x + padX, y + padY), style = style)
}

private fun DrawScope.simArrow(
    from: Offset,
    to: Offset,
    color: Color,
    widthPx: Float,
) {
    drawLine(color, from, to, strokeWidth = widthPx, cap = StrokeCap.Round)
    val angle = atan2(to.y - from.y, to.x - from.x)
    val head = 8.dp.toPx()
    for (sign in listOf(1.0, -1.0)) {
        val a = angle + PI + sign * 0.45
        drawLine(
            color,
            to,
            Offset(
                to.x + (head * cos(a)).toFloat(),
                to.y + (head * sin(a)).toFloat(),
            ),
            strokeWidth = widthPx,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.simDashed(
    from: Offset,
    to: Offset,
    color: Color,
    widthPx: Float = 1.2f,
) {
    drawLine(
        color = color,
        start = from,
        end = to,
        strokeWidth = widthPx,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
    )
}

private fun DrawScope.drawProjectile(
    v: Map<String, Double>,
    time: Double,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val v0 = v["v0"] ?: 20.0
    val angle = v["angle"] ?: 45.0
    val g = v["g"] ?: 9.8
    val range = SimPhysics.projectileRange(v0, angle, g).coerceAtLeast(0.01)
    val height = SimPhysics.projectileMaxHeight(v0, angle, g)
    val flight = SimPhysics.projectileFlightTime(v0, angle, g)
    val origin = Offset(34.dp.toPx(), size.height - 30.dp.toPx())
    val scale = minOf(
        (size.width - 64.dp.toPx()) / range.toFloat(),
        (size.height - 64.dp.toPx()) / maxOf(height, range * 0.12, 0.01).toFloat(),
    ).coerceAtLeast(0.01f)
    fun point(x: Double, y: Double) =
        Offset(origin.x + (x * scale).toFloat(), origin.y - (y * scale).toFloat())

    // Ground + range marker.
    drawLine(
        colors.axis,
        Offset(10.dp.toPx(), origin.y),
        Offset(size.width - 10.dp.toPx(), origin.y),
        strokeWidth = 1.6f,
    )
    val landing = point(range, 0.0)
    drawLine(
        colors.palette[1],
        Offset(landing.x, origin.y - 6.dp.toPx()),
        Offset(landing.x, origin.y + 6.dp.toPx()),
        strokeWidth = 2f,
    )
    simLabel(
        measurer, "射程 ${simFmt(range)} m",
        Offset(landing.x - 34.dp.toPx(), origin.y + 7.dp.toPx()), colors,
    )
    // Peak guide.
    val peakX = range / 2
    simDashed(point(0.0, height), point(peakX, height), colors.grid)
    simLabel(
        measurer, "最高 ${simFmt(height)} m",
        Offset(6.dp.toPx(), point(0.0, height).y - 18.dp.toPx()), colors,
    )

    // Full trajectory (dashed) + travelled trail (solid).
    val cycle = flight + 0.7
    val tNow = if (cycle > 0) time % cycle else 0.0
    val ballT = tNow.coerceIn(0.0, flight.coerceAtLeast(0.0))
    val full = Path()
    val steps = 64
    for (i in 0..steps) {
        val (x, y) = SimPhysics.projectilePosition(
            v0, angle, g, flight * i / steps,
        )
        val p = point(x, y)
        if (i == 0) full.moveTo(p.x, p.y) else full.lineTo(p.x, p.y)
    }
    drawPath(
        full,
        colors.palette[0].copy(alpha = 0.45f),
        style = Stroke(
            width = 1.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
        ),
    )
    if (ballT > 0 && flight > 0) {
        val trail = Path()
        val trailSteps = maxOf(2, (steps * ballT / flight).toInt())
        for (i in 0..trailSteps) {
            val (x, y) = SimPhysics.projectilePosition(
                v0, angle, g, ballT * i / trailSteps,
            )
            val p = point(x, y)
            if (i == 0) trail.moveTo(p.x, p.y) else trail.lineTo(p.x, p.y)
        }
        drawPath(
            trail,
            colors.palette[0],
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    val (bx, by) = SimPhysics.projectilePosition(v0, angle, g, ballT)
    val ball = point(bx, by)
    // Velocity vector.
    val (vx, vy) = SimPhysics.projectileVelocity(v0, angle, g, ballT)
    val speedNow = hypot(vx, vy)
    if (speedNow > 0.01) {
        val len = minOf(64.dp.toPx(), (speedNow * 2.2).toFloat().dp.toPx())
        val tip = Offset(
            ball.x + (len * vx / speedNow).toFloat(),
            ball.y - (len * vy / speedNow).toFloat(),
        )
        simArrow(ball, tip, colors.palette[1], 2.dp.toPx())
        simLabel(
            measurer, "v=${simFmt(speedNow)} m/s",
            Offset(tip.x + 4.dp.toPx(), tip.y - 16.dp.toPx()), colors,
        )
    }
    drawCircle(colors.palette[0], 6.dp.toPx(), ball)
    drawCircle(colors.surface, 2.4.dp.toPx(), ball)
}

private fun DrawScope.drawPendulum(
    v: Map<String, Double>,
    time: Double,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val length = v["length"] ?: 1.0
    val angle0 = v["angle0"] ?: 40.0
    val g = v["g"] ?: 9.8
    val pivot = Offset(size.width / 2, 26.dp.toPx())
    val rodPx = minOf(
        size.height - 78.dp.toPx(),
        size.width * 0.38f,
        (length * 105).toFloat().dp.toPx(),
    ).coerceAtLeast(30.dp.toPx())
    fun bobAt(t: Double): Offset {
        val rad = Math.toRadians(SimPhysics.pendulumAngleAt(length, angle0, g, t))
        return Offset(
            pivot.x + (rodPx * sin(rad)).toFloat(),
            pivot.y + (rodPx * cos(rad)).toFloat(),
        )
    }
    // Ceiling + equilibrium dashed line.
    drawLine(
        colors.axis,
        Offset(pivot.x - 56.dp.toPx(), pivot.y),
        Offset(pivot.x + 56.dp.toPx(), pivot.y),
        strokeWidth = 2f,
    )
    for (i in -3..3) {
        val x = pivot.x + i * 16.dp.toPx()
        drawLine(
            colors.axis,
            Offset(x, pivot.y),
            Offset(x - 7.dp.toPx(), pivot.y - 8.dp.toPx()),
            strokeWidth = 1.2f,
        )
    }
    simDashed(pivot, Offset(pivot.x, pivot.y + rodPx + 14.dp.toPx()), colors.grid)
    // Swing arc + trail dots (exact past positions).
    val arc = Path()
    for (i in 0..40) {
        val rad = Math.toRadians(-angle0 + 2 * angle0 * i / 40)
        val p = Offset(
            pivot.x + (rodPx * sin(rad)).toFloat(),
            pivot.y + (rodPx * cos(rad)).toFloat(),
        )
        if (i == 0) arc.moveTo(p.x, p.y) else arc.lineTo(p.x, p.y)
    }
    drawPath(
        arc,
        colors.grid,
        style = Stroke(
            width = 1.4f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 5f)),
        ),
    )
    for (k in 14 downTo 1) {
        drawCircle(
            colors.palette[0].copy(alpha = 0.10f + 0.03f * (14 - k)),
            3.4.dp.toPx(),
            bobAt(time - k * 0.055),
        )
    }
    val bob = bobAt(time)
    drawLine(colors.axis, pivot, bob, strokeWidth = 2.dp.toPx())
    drawCircle(colors.axis, 3.4.dp.toPx(), pivot)
    drawCircle(colors.palette[0], 13.dp.toPx(), bob)
    drawCircle(colors.surface, 4.6.dp.toPx(), bob)
    val angleNow = SimPhysics.pendulumAngleAt(length, angle0, g, time)
    simLabel(
        measurer, "θ=${simFmt(angleNow)}°",
        Offset(bob.x + 15.dp.toPx(), bob.y - 8.dp.toPx()), colors,
    )
    simLabel(
        measurer, "L=${simFmt(length)} m",
        Offset(pivot.x + 10.dp.toPx(), pivot.y + rodPx * 0.42f), colors,
    )
}

private fun DrawScope.drawSpring(
    v: Map<String, Double>,
    time: Double,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val k = v["k"] ?: 50.0
    val mass = v["mass"] ?: 1.0
    val amplitude = v["amplitude"] ?: 0.4
    val omega = SimPhysics.springAngularFrequency(mass, k)
    val wallX = 30.dp.toPx()
    val centerY = size.height * 0.46f
    val equilibriumX = size.width * 0.60f
    val ampPx = minOf(
        size.width * 0.20f,
        (amplitude * 150).toFloat().dp.toPx(),
    ).coerceAtLeast(6.dp.toPx())
    fun dispPx(t: Double): Float =
        (ampPx * cos(omega * t)).toFloat()
    val massW = 54.dp.toPx()
    val massH = 44.dp.toPx()
    val groundY = centerY + massH / 2

    // Wall + ground.
    drawLine(colors.axis, Offset(wallX, centerY - 58.dp.toPx()),
        Offset(wallX, groundY), strokeWidth = 2.4f)
    for (i in 0..5) {
        val y = centerY - 52.dp.toPx() + i * 20.dp.toPx()
        drawLine(colors.axis, Offset(wallX, y),
            Offset(wallX - 9.dp.toPx(), y + 9.dp.toPx()), strokeWidth = 1.2f)
    }
    drawLine(colors.axis, Offset(wallX, groundY),
        Offset(size.width - 14.dp.toPx(), groundY), strokeWidth = 1.6f)
    simDashed(
        Offset(equilibriumX, centerY - 62.dp.toPx()),
        Offset(equilibriumX, groundY + 10.dp.toPx()),
        colors.grid,
    )
    simLabel(
        measurer, "平衡位置",
        Offset(equilibriumX - 26.dp.toPx(), groundY + 12.dp.toPx()), colors,
    )

    // Ghost trail of past mass positions.
    for (step in 5 downTo 1) {
        val ghostX = equilibriumX + dispPx(time - step * 0.07)
        drawRoundRect(
            color = colors.palette[0].copy(alpha = 0.08f + 0.03f * (5 - step)),
            topLeft = Offset(ghostX - massW / 2, centerY - massH / 2),
            size = Size(massW, massH),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
        )
    }

    val massCenterX = equilibriumX + dispPx(time)
    val springEndX = massCenterX - massW / 2
    // Spring zigzag wall -> mass.
    val coils = 9
    val spring = Path()
    spring.moveTo(wallX, centerY)
    val span = (springEndX - wallX).coerceAtLeast(10f)
    for (i in 1 until coils * 2) {
        val x = wallX + span * i / (coils * 2)
        val y = centerY + if (i % 2 == 1) -15.dp.toPx() else 15.dp.toPx()
        spring.lineTo(x, y)
    }
    spring.lineTo(springEndX, centerY)
    drawPath(
        spring,
        colors.palette[2 % colors.palette.size],
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
    )
    simLabel(
        measurer, "k=${simFmt(k)} N/m",
        Offset(wallX + span * 0.32f, centerY - 40.dp.toPx()), colors,
    )

    drawRoundRect(
        color = colors.palette[0],
        topLeft = Offset(massCenterX - massW / 2, centerY - massH / 2),
        size = Size(massW, massH),
        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
    )
    simLabel(
        measurer, "m=${simFmt(mass)} kg",
        Offset(massCenterX - 28.dp.toPx(), centerY - 9.dp.toPx()), colors,
    )
    // Velocity arrow above the mass.
    val velocity = -amplitude * omega * sin(omega * time)
    if (abs(velocity) > 0.02) {
        val len = minOf(58.dp.toPx(), (abs(velocity) * 26).toFloat().dp.toPx())
            .coerceAtLeast(12.dp.toPx())
        val dir = if (velocity > 0) 1f else -1f
        val y = centerY - massH / 2 - 20.dp.toPx()
        simArrow(
            Offset(massCenterX, y),
            Offset(massCenterX + dir * len, y),
            colors.palette[1],
            2.dp.toPx(),
        )
        simLabel(
            measurer, "v=${simFmt(velocity)} m/s",
            Offset(massCenterX - 30.dp.toPx(), y - 24.dp.toPx()), colors,
        )
    }
    val displacement = SimPhysics.springDisplacement(mass, k, amplitude, time)
    simLabel(
        measurer, "x=${simFmt(displacement)} m",
        Offset(massCenterX - 26.dp.toPx(), groundY + 12.dp.toPx()), colors,
    )
}

/** Point at arc-distance [distance] along a polyline (wraps). */
private fun simPointAlong(points: List<Offset>, distance: Float): Offset {
    if (points.size < 2) return points.firstOrNull() ?: Offset.Zero
    var total = 0f
    val lengths = FloatArray(points.size - 1)
    for (i in lengths.indices) {
        lengths[i] = hypot(
            points[i + 1].x - points[i].x,
            points[i + 1].y - points[i].y,
        )
        total += lengths[i]
    }
    if (total <= 0f) return points.first()
    var d = ((distance % total) + total) % total
    for (i in lengths.indices) {
        if (d <= lengths[i]) {
            val f = if (lengths[i] == 0f) 0f else d / lengths[i]
            return Offset(
                points[i].x + (points[i + 1].x - points[i].x) * f,
                points[i].y + (points[i + 1].y - points[i].y) * f,
            )
        }
        d -= lengths[i]
    }
    return points.last()
}

private fun DrawScope.simResistor(
    center: Offset,
    horizontal: Boolean,
    label: String,
    color: Color,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val w = if (horizontal) 64.dp.toPx() else 30.dp.toPx()
    val h = if (horizontal) 30.dp.toPx() else 64.dp.toPx()
    drawRoundRect(
        color = colors.surface,
        topLeft = Offset(center.x - w / 2, center.y - h / 2),
        size = Size(w, h),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - w / 2, center.y - h / 2),
        size = Size(w, h),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        style = Stroke(width = 2.dp.toPx()),
    )
    simLabel(
        measurer, label,
        Offset(center.x - 24.dp.toPx(), center.y - 9.dp.toPx()), colors,
    )
}

private fun DrawScope.drawCircuit(
    v: Map<String, Double>,
    parallel: Boolean,
    time: Double,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val voltage = v["voltage"] ?: 12.0
    val r1 = v["R1"] ?: 10.0
    val r2 = v["R2"] ?: 20.0
    val result = SimPhysics.circuit(voltage, r1, r2, parallel)
    val left = 52.dp.toPx()
    val right = size.width - 40.dp.toPx()
    val top = 42.dp.toPx()
    val bottom = size.height - 44.dp.toPx()
    val midY = (top + bottom) / 2
    val wire = colors.axis

    fun battery() {
        // Gap in the left wire with long/short plates.
        drawLine(wire, Offset(left, top), Offset(left, midY - 16.dp.toPx()),
            strokeWidth = 2f)
        drawLine(wire, Offset(left, midY + 16.dp.toPx()), Offset(left, bottom),
            strokeWidth = 2f)
        drawLine(colors.palette[3 % colors.palette.size],
            Offset(left - 17.dp.toPx(), midY - 7.dp.toPx()),
            Offset(left + 17.dp.toPx(), midY - 7.dp.toPx()), strokeWidth = 3f)
        drawLine(colors.palette[3 % colors.palette.size],
            Offset(left - 9.dp.toPx(), midY + 7.dp.toPx()),
            Offset(left + 9.dp.toPx(), midY + 7.dp.toPx()), strokeWidth = 5f)
        simLabel(
            measurer, "${simFmt(voltage)} V",
            Offset(4.dp.toPx(), midY - 26.dp.toPx()), colors,
        )
    }

    if (!parallel) {
        drawLine(wire, Offset(left, top), Offset(right, top), strokeWidth = 2f)
        drawLine(wire, Offset(right, top), Offset(right, bottom), strokeWidth = 2f)
        drawLine(wire, Offset(right, bottom), Offset(left, bottom), strokeWidth = 2f)
        battery()
        val c1 = Offset(left + (right - left) * 0.30f, top)
        val c2 = Offset(left + (right - left) * 0.72f, top)
        simResistor(c1, true, "R1 ${simFmt(r1)}Ω", colors.palette[0], colors, measurer)
        simResistor(c2, true, "R2 ${simFmt(r2)}Ω", colors.palette[1], colors, measurer)
        simLabel(
            measurer, "I=${simFmt(result.totalCurrent)} A",
            Offset((left + right) / 2 - 30.dp.toPx(), bottom + 8.dp.toPx()), colors,
        )
        // Charge dots around the loop, speed ∝ current.
        val loop = listOf(
            Offset(left, top), Offset(right, top), Offset(right, bottom),
            Offset(left, bottom), Offset(left, top),
        )
        val perimeter = 2 * ((right - left) + (bottom - top))
        val dotSpeed = 26.dp.toPx() + minOf(result.totalCurrent, 4.0).toFloat() * 34.dp.toPx()
        val dots = 14
        for (i in 0 until dots) {
            val p = simPointAlong(
                loop,
                (time.toFloat() * dotSpeed + perimeter * i / dots),
            )
            drawCircle(colors.palette[3 % colors.palette.size], 3.6.dp.toPx(), p)
        }
    } else {
        val branch1X = left + (right - left) * 0.48f
        val branch2X = left + (right - left) * 0.86f
        drawLine(wire, Offset(left, top), Offset(branch2X, top), strokeWidth = 2f)
        drawLine(wire, Offset(left, bottom), Offset(branch2X, bottom), strokeWidth = 2f)
        drawLine(wire, Offset(branch1X, top), Offset(branch1X, bottom), strokeWidth = 2f)
        drawLine(wire, Offset(branch2X, top), Offset(branch2X, bottom), strokeWidth = 2f)
        battery()
        simResistor(
            Offset(branch1X, midY), false, "R1 ${simFmt(r1)}Ω",
            colors.palette[0], colors, measurer,
        )
        simResistor(
            Offset(branch2X, midY), false, "R2 ${simFmt(r2)}Ω",
            colors.palette[1], colors, measurer,
        )
        simLabel(
            measurer, "I1=${simFmt(result.current1)} A",
            Offset(branch1X - 34.dp.toPx(), top - 26.dp.toPx()), colors,
        )
        simLabel(
            measurer, "I2=${simFmt(result.current2)} A",
            Offset(branch2X - 34.dp.toPx(), top - 26.dp.toPx()), colors,
        )
        // Charge dots: one loop per branch, speed ∝ branch current.
        listOf(
            branch1X to result.current1,
            branch2X to result.current2,
        ).forEach { (branchX, branchCurrent) ->
            val loop = listOf(
                Offset(left, top), Offset(branchX, top),
                Offset(branchX, bottom), Offset(left, bottom),
                Offset(left, top),
            )
            val perimeter = 2 * ((branchX - left) + (bottom - top))
            val dotSpeed = 26.dp.toPx() +
                minOf(branchCurrent, 4.0).toFloat() * 34.dp.toPx()
            val dots = 10
            for (i in 0 until dots) {
                val p = simPointAlong(
                    loop,
                    (time.toFloat() * dotSpeed + perimeter * i / dots),
                )
                drawCircle(
                    colors.palette[3 % colors.palette.size], 3.6.dp.toPx(), p,
                )
            }
        }
    }
}

private fun DrawScope.drawOptics(
    v: Map<String, Double>,
    time: Double,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val focal = v["focal"] ?: 10.0
    val objectDistance = v["objectDistance"] ?: 30.0
    val result = SimPhysics.optics(focal, objectDistance)
    val axisY = size.height * 0.54f
    val lensX = size.width * 0.54f
    val di = result.imageDistance
    val rightWorld = maxOf(
        2 * abs(focal),
        if (di.isFinite()) minOf(abs(di), 3 * objectDistance) else 2 * abs(focal),
    )
    val scale = minOf(
        (lensX - 18.dp.toPx()) / maxOf(objectDistance, abs(focal)).toFloat(),
        (size.width - lensX - 18.dp.toPx()) / rightWorld.toFloat(),
    ).coerceAtLeast(0.1f)
    fun xAt(worldX: Double) = lensX + (worldX * scale).toFloat()

    // Principal axis.
    drawLine(colors.axis, Offset(8.dp.toPx(), axisY),
        Offset(size.width - 8.dp.toPx(), axisY), strokeWidth = 1.6f)
    // Focal points.
    for ((fx, label) in listOf(-focal to "F", focal to "F′")) {
        val px = xAt(fx)
        if (px in 0f..size.width) {
            drawCircle(colors.palette[1], 3.4.dp.toPx(), Offset(px, axisY))
            simLabel(measurer, label, Offset(px - 6.dp.toPx(), axisY + 8.dp.toPx()), colors)
        }
    }
    // Lens: vertical line, arrowheads out (convex) or in (concave).
    val lensTop = 26.dp.toPx()
    val lensBottom = size.height - 26.dp.toPx()
    drawLine(colors.palette[0], Offset(lensX, lensTop),
        Offset(lensX, lensBottom), strokeWidth = 2.6.dp.toPx())
    val outward = focal >= 0
    for ((y, dir) in listOf(lensTop to -1f, lensBottom to 1f)) {
        val tipY = if (outward) y else y - dir * 12.dp.toPx()
        val baseY = if (outward) y - dir * 12.dp.toPx() else y
        drawLine(colors.palette[0], Offset(lensX, tipY),
            Offset(lensX - 7.dp.toPx(), baseY), strokeWidth = 2.2.dp.toPx())
        drawLine(colors.palette[0], Offset(lensX, tipY),
            Offset(lensX + 7.dp.toPx(), baseY), strokeWidth = 2.2.dp.toPx())
    }
    simLabel(
        measurer, if (focal >= 0) "凸透镜 f=${simFmt(focal)}" else "凹透镜 f=${simFmt(focal)}",
        Offset(lensX - 44.dp.toPx(), 4.dp.toPx()), colors,
    )

    val objectH = 54.dp.toPx()
    val objectX = xAt(-objectDistance)
    val objectTip = Offset(objectX, axisY - objectH)
    val hasImage = di.isFinite()
    val imageX = if (hasImage) {
        xAt(di).coerceIn(10.dp.toPx(), size.width - 10.dp.toPx())
    } else {
        size.width - 14.dp.toPx()
    }
    val imageH = if (hasImage) {
        (objectH * result.magnification).toFloat()
            .coerceIn(-(axisY - 16.dp.toPx()), axisY - 16.dp.toPx())
    } else {
        0f
    }
    // Note: magnification negative => image tip below axis (inverted).
    val imageTip = Offset(imageX, axisY - imageH)
    val rayColor = colors.palette[3 % colors.palette.size]
    val virtual = hasImage && di < 0

    // Ray 1: parallel to axis, then through far focal point.
    val ray1Lens = Offset(lensX, objectTip.y)
    drawLine(rayColor, objectTip, ray1Lens, strokeWidth = 1.8f)
    if (hasImage) {
        if (virtual) simDashed(ray1Lens, imageTip, rayColor, 1.6f)
        else drawLine(rayColor, ray1Lens, imageTip, strokeWidth = 1.8f)
    } else {
        drawLine(rayColor, ray1Lens,
            Offset(size.width - 10.dp.toPx(), objectTip.y), strokeWidth = 1.8f)
    }
    // Ray 2: through the optical centre (undeviated).
    val centre = Offset(lensX, axisY)
    drawLine(colors.palette[2 % colors.palette.size], objectTip, centre,
        strokeWidth = 1.8f)
    if (hasImage) {
        if (virtual) {
            simDashed(centre, imageTip, colors.palette[2 % colors.palette.size], 1.6f)
        } else {
            drawLine(colors.palette[2 % colors.palette.size], centre, imageTip,
                strokeWidth = 1.8f)
        }
    }
    // Ray 3: through near focal point, then parallel to axis.
    if (hasImage && focal > 0) {
        val ray3Lens = Offset(lensX, imageTip.y)
        drawLine(colors.palette[4 % colors.palette.size], objectTip, ray3Lens,
            strokeWidth = 1.8f)
        if (virtual) {
            simDashed(ray3Lens, imageTip, colors.palette[4 % colors.palette.size], 1.6f)
        } else {
            drawLine(colors.palette[4 % colors.palette.size], ray3Lens, imageTip,
                strokeWidth = 1.8f)
        }
    }

    // Animated light dots along ray 1.
    val rayPath = if (hasImage && !virtual) {
        listOf(objectTip, ray1Lens, imageTip)
    } else {
        listOf(objectTip, ray1Lens, Offset(size.width - 12.dp.toPx(), ray1Lens.y))
    }
    val rayLength = hypot(rayPath[1].x - rayPath[0].x, rayPath[1].y - rayPath[0].y) +
        hypot(rayPath[2].x - rayPath[1].x, rayPath[2].y - rayPath[1].y)
    for (i in 0 until 4) {
        val phase = ((time * 0.22 + i * 0.25) % 1.0).toFloat()
        drawCircle(rayColor, 3.2.dp.toPx(), simPointAlong(rayPath, phase * rayLength))
    }

    // Object and image arrows.
    simArrow(Offset(objectX, axisY), objectTip, colors.palette[0], 2.6.dp.toPx())
    simLabel(measurer, "物", Offset(objectX - 8.dp.toPx(), objectTip.y - 22.dp.toPx()), colors)
    if (hasImage) {
        val imageColor = colors.palette[1]
        if (virtual) {
            simDashed(Offset(imageX, axisY), imageTip, imageColor, 2.2f)
        } else {
            simArrow(Offset(imageX, axisY), imageTip, imageColor, 2.6.dp.toPx())
        }
        simLabel(
            measurer, "像",
            Offset(imageX - 8.dp.toPx(), minOf(imageTip.y, axisY) - 22.dp.toPx()),
            colors,
        )
    } else {
        simLabel(
            measurer, "像在无穷远",
            Offset(size.width - 86.dp.toPx(), axisY - 30.dp.toPx()), colors,
        )
    }
}

private fun DrawScope.drawWave(
    v: Map<String, Double>,
    time: Double,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    val amplitude = v["amplitude"] ?: 1.0
    val wavelength = v["wavelength"] ?: 4.0
    val frequency = v["frequency"] ?: 0.5
    val amplitude2 = v["amplitude2"] ?: 0.0
    val xMax = maxOf(6.0, wavelength * 1.6)
    val yMax = maxOf(amplitude + amplitude2, 0.1) * 1.18
    val left = 14.dp.toPx()
    val right = size.width - 14.dp.toPx()
    val midY = size.height / 2
    val yScale = (size.height / 2 - 26.dp.toPx()) / yMax.toFloat()
    fun px(x: Double) = left + ((x + xMax) / (2 * xMax) * (right - left)).toFloat()
    fun py(y: Double) = midY - (y * yScale).toFloat()

    drawLine(colors.axis, Offset(left, midY), Offset(right, midY), strokeWidth = 1.4f)
    // Wavelength guide.
    val lambdaLeft = px(-wavelength / 2)
    val lambdaRight = px(wavelength / 2)
    simDashed(
        Offset(lambdaLeft, size.height - 24.dp.toPx()),
        Offset(lambdaRight, size.height - 24.dp.toPx()),
        colors.grid,
    )
    simLabel(
        measurer, "λ=${simFmt(wavelength)} m",
        Offset((lambdaLeft + lambdaRight) / 2 - 30.dp.toPx(),
            size.height - 22.dp.toPx()),
        colors,
    )

    fun wavePath(t: Double, which: Int): Path {
        val path = Path()
        val steps = 160
        for (i in 0..steps) {
            val x = -xMax + 2 * xMax * i / steps
            val y = when (which) {
                1 -> SimPhysics.waveY(amplitude, wavelength, frequency, x, t, 1.0)
                2 -> SimPhysics.waveY(amplitude2, wavelength, frequency, x, t, -1.0)
                else -> SimPhysics.waveY(amplitude, wavelength, frequency, x, t, 1.0) +
                    SimPhysics.waveY(amplitude2, wavelength, frequency, x, t, -1.0)
            }
            if (i == 0) path.moveTo(px(x), py(y)) else path.lineTo(px(x), py(y))
        }
        return path
    }

    if (amplitude2 > 0.001) {
        // Faint sum trails (past instants), then components, then sum.
        for (step in 2 downTo 1) {
            drawPath(
                wavePath(time - step * 0.16, 0),
                colors.palette[0].copy(alpha = 0.14f * (3 - step)),
                style = Stroke(width = 1.8f, cap = StrokeCap.Round),
            )
        }
        drawPath(
            wavePath(time, 1),
            colors.palette[2 % colors.palette.size].copy(alpha = 0.55f),
            style = Stroke(width = 1.6f, cap = StrokeCap.Round),
        )
        drawPath(
            wavePath(time, 2),
            colors.palette[1].copy(alpha = 0.55f),
            style = Stroke(width = 1.6f, cap = StrokeCap.Round),
        )
        drawPath(
            wavePath(time, 0),
            colors.palette[0],
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
        )
        simLabel(
            measurer, "合成波",
            Offset(left + 4.dp.toPx(), 6.dp.toPx()), colors,
            colors.labelStyle.copy(color = colors.palette[0]),
        )
        simLabel(
            measurer, "波1 →",
            Offset(left + 58.dp.toPx(), 6.dp.toPx()), colors,
            colors.labelStyle.copy(color = colors.palette[2 % colors.palette.size]),
        )
        simLabel(
            measurer, "← 波2",
            Offset(left + 112.dp.toPx(), 6.dp.toPx()), colors,
            colors.labelStyle.copy(color = colors.palette[1]),
        )
    } else {
        drawPath(
            wavePath(time, 1),
            colors.palette[0],
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawCustom(
    v: Map<String, Double>,
    time: Double,
    eval: ((Double, Map<String, Double>) -> Double)?,
    expr: String?,
    colors: SimColors,
    measurer: TextMeasurer,
) {
    if (eval == null) {
        simLabel(
            measurer, "表达式无法解析",
            Offset(16.dp.toPx(), 16.dp.toPx()), colors,
        )
        return
    }
    val xMin = -10.0
    val xMax = 10.0
    val steps = 180
    fun sample(t: Double): List<Pair<Double, Double>> =
        List(steps + 1) { i ->
            val x = xMin + (xMax - xMin) * i / steps
            x to eval(x, v + ("t" to t))
        }
    val current = sample(time)
    val finite = current.mapNotNull { it.second.takeIf { y -> y.isFinite() } }
        .sorted()
    var yMin = -5.0
    var yMax = 5.0
    if (finite.isNotEmpty()) {
        yMin = finite[(finite.size * 0.02).toInt().coerceIn(0, finite.lastIndex)]
        yMax = finite[(finite.size * 0.98).toInt().coerceIn(0, finite.lastIndex)]
        if (yMax - yMin < 1e-9) {
            yMin -= 1.0
            yMax += 1.0
        }
        val pad = (yMax - yMin) * 0.12
        yMin -= pad
        yMax += pad
    }
    val left = 14.dp.toPx()
    val right = size.width - 14.dp.toPx()
    val top = 30.dp.toPx()
    val bottom = size.height - 18.dp.toPx()
    fun px(x: Double) =
        left + ((x - xMin) / (xMax - xMin) * (right - left)).toFloat()
    fun py(y: Double) =
        bottom - ((y - yMin) / (yMax - yMin) * (bottom - top)).toFloat()
    if (yMin < 0 && yMax > 0) {
        drawLine(colors.axis, Offset(left, py(0.0)), Offset(right, py(0.0)),
            strokeWidth = 1.3f)
    }
    drawLine(colors.axis, Offset(px(0.0), top), Offset(px(0.0), bottom),
        strokeWidth = 1.3f)
    simLabel(
        measurer, "y = ${expr.orEmpty()}",
        Offset(left + 2.dp.toPx(), 5.dp.toPx()), colors,
    )

    fun curve(points: List<Pair<Double, Double>>, color: Color, width: Float) {
        val path = Path()
        var penDown = false
        for ((x, y) in points) {
            if (!y.isFinite()) {
                penDown = false
                continue
            }
            val cx = px(x)
            val cy = py(y).coerceIn(top - 60.dp.toPx(), bottom + 60.dp.toPx())
            if (!penDown) path.moveTo(cx, cy) else path.lineTo(cx, cy)
            penDown = true
        }
        drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round))
    }
    curve(sample(time - 0.25), colors.palette[0].copy(alpha = 0.22f), 1.8f)
    curve(current, colors.palette[0], 2.6.dp.toPx())
}

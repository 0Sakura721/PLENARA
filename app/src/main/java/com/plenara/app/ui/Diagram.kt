package com.plenara.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

// ===========================================================================
// PLENARA diagrams (v0.10.0): original line-based DSL, rendered natively.
//
// Flowchart (default), one statement per line:
//   A[开始]              define node A with label 开始
//   A -> B               edge
//   A -> B : 条件        edge with label (endpoint may also be B[标签])
// Mind map, first line "mindmap", then indented bullets (2 spaces/level):
//   mindmap
//   - 中心主题
//     - 分支一
//       - 子项
// Sequence diagram, first line "sequence":
//   sequence
//   A[用户]              optional participant declaration
//   A -> B : 发送请求    messages in line order
//
// Layout: flowchart layers by longest path (cyclic graphs degrade to a
// grid order), mind map expands right from the root, sequence uses
// participant columns with lifelines. Nodes are Compose boxes (real text
// layout/wrapping); edges are drawn on a Canvas underneath. Colors are
// hoisted from MaterialTheme before entering Canvas. Bad lines are
// ignored; if nothing parses, the source shows as a code block.
//
// Stepwise whiteboard reveal (v0.12): on first composition the elements
// fade/scale in step by step (flow nodes in definition order with their
// incoming edges, mind-map nodes breadth-first, sequence messages in
// order) driven by ONE progress animation — no per-element delays, the
// first step is visible on the first frame, and tapping the diagram
// shows everything instantly. Honors the motion level (off = instant,
// light = faster) and only starts while the page is visible. The reveal
// runs once per composition instance, so streaming source updates never
// restart it or hide already-shown content.
// ===========================================================================

@Composable
fun DiagramView(source: String, modifier: Modifier = Modifier) {
    val model = remember(source) { parseDiagram(source) }
    val level = LocalMotionLevel.current
    val pageVisible = LocalPageVisible.current
    val steps = remember(model) { diagramStepCount(model) }
    // Start with the first step fully visible (zero-latency first frame).
    val progress = remember {
        Animatable(if (steps > 1) 1f / steps else 1f)
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(level, pageVisible) {
        when {
            level == "off" -> progress.snapTo(1f)
            pageVisible && progress.value < 1f -> {
                val totalMillis = (steps * 170).coerceIn(340, 1900)
                val millis = if (level == "light") {
                    totalMillis * 3 / 5
                } else {
                    totalMillis
                }
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = millis,
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        }
    }
    val reveal = DiagramReveal(progress = progress.value, steps = steps)
    val revealing = progress.value < 1f && level != "off"
    // Hoist theme colors: Canvas draw scope must not read MaterialTheme.
    val lineColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    val nodeFill = MaterialTheme.colorScheme.surfaceContainerLow
    val nodeBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val rootFill = MaterialTheme.colorScheme.primaryContainer
    val labelBg = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    val palette = DiagramPalette(lineColor, nodeFill, nodeBorder, rootFill, labelBg)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(PDim.radiusM))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
            .border(
                width = PDim.hairline,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(PDim.radiusM),
            )
            // Tap while revealing = show everything now (no waiting).
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = revealing,
            ) {
                scope.launch { progress.snapTo(1f) }
            },
    ) {
        when (model) {
            is DiagramModel.Flow -> FlowDiagram(model, palette, reveal)
            is DiagramModel.Mind -> MindDiagram(model, palette, reveal)
            is DiagramModel.Sequence -> SequenceDiagram(model, palette, reveal)
            DiagramModel.Invalid -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = source.trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        if (revealing) {
            Text(
                text = "分步呈现中 · 点击显示全部",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/**
 * Stepwise-reveal state: one [progress] (0..1) over [steps] steps.
 * [alpha] maps an element's step to its smoothed opacity; at progress
 * 1 everything is fully visible.
 */
private data class DiagramReveal(val progress: Float, val steps: Int) {
    fun alpha(step: Int): Float {
        if (steps <= 1 || progress >= 1f) return 1f
        val local = (progress * steps - step).coerceIn(0f, 1f)
        // Smoothstep so each step eases in instead of popping.
        return local * local * (3f - 2f * local)
    }
}

/** Number of reveal steps for [model] (at least 1). */
private fun diagramStepCount(model: DiagramModel): Int = when (model) {
    is DiagramModel.Flow -> model.nodes.size.coerceAtLeast(1)
    is DiagramModel.Mind -> countMindNodes(model.root).coerceAtLeast(1)
    is DiagramModel.Sequence -> model.messages.size + 1
    DiagramModel.Invalid -> 1
}

private fun countMindNodes(node: MindNode): Int =
    1 + node.children.sumOf { countMindNodes(it) }

/** Fade + slight scale for one reveal step. */
private fun Modifier.diagramReveal(alpha: Float): Modifier =
    if (alpha >= 1f) {
        this
    } else {
        graphicsLayer {
            this.alpha = alpha
            val scale = 0.92f + 0.08f * alpha
            scaleX = scale
            scaleY = scale
        }
    }

private data class DiagramPalette(
    val line: Color,
    val nodeFill: Color,
    val nodeBorder: Color,
    val rootFill: Color,
    val labelBg: Color,
)

// ---------------------------------------------------------------------------
// Model + parser
// ---------------------------------------------------------------------------

private sealed interface DiagramModel {
    data class Flow(
        val nodes: List<DiagramNode>,
        val edges: List<DiagramEdge>,
    ) : DiagramModel

    data class Mind(val root: MindNode) : DiagramModel

    data class Sequence(
        val participants: List<DiagramNode>,
        val messages: List<DiagramEdge>,
    ) : DiagramModel

    data object Invalid : DiagramModel
}

private data class DiagramNode(val id: String, val label: String)
private data class DiagramEdge(val from: String, val to: String, val label: String)
private data class MindNode(val text: String, val children: List<MindNode>)

private const val MAX_DIAGRAM_LINES = 240
private const val MAX_DIAGRAM_NODES = 64

private fun parseDiagram(source: String): DiagramModel {
    val lines = source.replace("\r\n", "\n").lines().take(MAX_DIAGRAM_LINES)
    val firstContent = lines.firstOrNull { it.isNotBlank() }?.trim()?.lowercase()
    return when (firstContent) {
        "mindmap" -> parseMindmap(lines) ?: DiagramModel.Invalid
        "sequence" -> parseSequenceDiagram(lines) ?: DiagramModel.Invalid
        else -> parseFlowchart(lines) ?: DiagramModel.Invalid
    }
}

/** Parses `id`, `id[标签]` or `id(标签)`; returns id to label, or null. */
private fun parseEndpoint(raw: String): Pair<String, String?>? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val bracket = text.indexOfFirst { it == '[' || it == '(' }
    if (bracket > 0) {
        val close = if (text[bracket] == '[') ']' else ')'
        if (!text.endsWith(close)) return null
        val id = text.substring(0, bracket).trim()
        val label = text.substring(bracket + 1, text.length - 1).trim()
        if (id.isEmpty() || label.isEmpty() || id.any { it.isWhitespace() }) return null
        return id to label
    }
    if (text.any { it.isWhitespace() }) return null
    return text to null
}

private class NodeRegistry {
    private val labels = LinkedHashMap<String, String>()
    fun register(id: String, label: String?) {
        if (labels.size >= MAX_DIAGRAM_NODES && id !in labels) return
        val existing = labels[id]
        labels[id] = when {
            label != null -> label
            existing != null -> existing
            else -> id
        }
    }

    fun contains(id: String): Boolean = id in labels
    fun nodes(): List<DiagramNode> = labels.map { DiagramNode(it.key, it.value) }
}

/**
 * Splits `A -> B : 标签`. The label colon must sit outside brackets.
 * Returns (fromRaw, toRaw, label) or null when there is no arrow.
 */
private fun splitEdgeLine(line: String): Triple<String, String, String>? {
    val arrow = line.indexOf("->")
    if (arrow < 0) return null
    val fromRaw = line.substring(0, arrow)
    val rest = line.substring(arrow + 2)
    var bracketDepth = 0
    var colon = -1
    for (i in rest.indices) {
        when (rest[i]) {
            '[', '(' -> bracketDepth++
            ']', ')' -> bracketDepth--
            ':' -> if (bracketDepth == 0) {
                colon = i
                break
            }
        }
    }
    val toRaw = if (colon >= 0) rest.substring(0, colon) else rest
    val label = if (colon >= 0) rest.substring(colon + 1).trim() else ""
    return Triple(fromRaw, toRaw, label)
}

private fun parseFlowchart(lines: List<String>): DiagramModel.Flow? {
    val registry = NodeRegistry()
    val edges = mutableListOf<DiagramEdge>()
    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
        val edge = splitEdgeLine(line)
        if (edge != null) {
            val from = parseEndpoint(edge.first) ?: continue
            val to = parseEndpoint(edge.second) ?: continue
            registry.register(from.first, from.second)
            registry.register(to.first, to.second)
            if (registry.contains(from.first) && registry.contains(to.first)) {
                edges += DiagramEdge(from.first, to.first, edge.third)
            }
        } else {
            val node = parseEndpoint(line) ?: continue
            // A bare word with no label only counts if it looks like an id.
            if (node.second == null && node.first.length > 24) continue
            registry.register(node.first, node.second)
        }
    }
    val nodes = registry.nodes()
    if (nodes.isEmpty()) return null
    if (nodes.size == 1 && edges.isEmpty()) return null // not a diagram
    return DiagramModel.Flow(nodes, edges)
}

private fun parseSequenceDiagram(lines: List<String>): DiagramModel.Sequence? {
    val registry = NodeRegistry()
    val messages = mutableListOf<DiagramEdge>()
    var sawHeader = false
    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        if (!sawHeader && line.equals("sequence", ignoreCase = true)) {
            sawHeader = true
            continue
        }
        val edge = splitEdgeLine(line)
        if (edge != null) {
            val from = parseEndpoint(edge.first) ?: continue
            val to = parseEndpoint(edge.second) ?: continue
            registry.register(from.first, from.second)
            registry.register(to.first, to.second)
            if (registry.contains(from.first) && registry.contains(to.first)) {
                messages += DiagramEdge(from.first, to.first, edge.third)
            }
        } else {
            val participant = parseEndpoint(
                line.removePrefix("participant").trim(),
            ) ?: continue
            registry.register(participant.first, participant.second)
        }
    }
    val participants = registry.nodes()
    if (participants.isEmpty() || messages.isEmpty()) return null
    return DiagramModel.Sequence(participants, messages)
}

private fun parseMindmap(lines: List<String>): DiagramModel.Mind? {
    // (level, text) in document order.
    val items = mutableListOf<Pair<Int, String>>()
    var sawHeader = false
    for (rawLine in lines) {
        if (rawLine.isBlank()) continue
        val trimmed = rawLine.trim()
        if (!sawHeader && trimmed.equals("mindmap", ignoreCase = true)) {
            sawHeader = true
            continue
        }
        val indent = rawLine.takeWhile { it == ' ' || it == '\t' }
            .fold(0) { acc, c -> acc + if (c == '\t') 2 else 1 }
        val text = trimmed.removePrefix("-").removePrefix("*").trim()
        if (text.isEmpty()) continue
        items += (indent / 2) to text
        if (items.size >= MAX_DIAGRAM_NODES) break
    }
    if (items.isEmpty()) return null
    // Normalize: shallowest level becomes the root level.
    val baseLevel = items.minOf { it.first }
    var index = 0
    fun build(level: Int): MindNode? {
        if (index >= items.size || items[index].first != level) return null
        val text = items[index].second
        index++
        val children = mutableListOf<MindNode>()
        while (index < items.size && items[index].first > level) {
            // Clamp skipped levels so a jump still nests under this node.
            val childLevel = items[index].first
            val child = build(childLevel) ?: break
            children += child
        }
        return MindNode(text, children)
    }
    val root = build(baseLevel) ?: return null
    // Extra top-level items become children of a synthetic pass: attach
    // remaining roots under the first root so nothing is lost.
    val extraRoots = mutableListOf<MindNode>()
    while (index < items.size) {
        val next = build(items[index].first) ?: break
        extraRoots += next
    }
    val merged = if (extraRoots.isEmpty()) {
        root
    } else {
        root.copy(children = root.children + extraRoots)
    }
    return DiagramModel.Mind(merged)
}

// ---------------------------------------------------------------------------
// Shared drawing helpers
// ---------------------------------------------------------------------------

@Composable
private fun DiagramNodeBox(
    label: String,
    width: Dp,
    height: Dp,
    palette: DiagramPalette,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(width, height)
            .clip(RoundedCornerShape(12.dp))
            .background(if (emphasized) palette.rootFill else palette.nodeFill)
            .border(
                width = if (emphasized) 1.2.dp else PDim.hairline,
                color = palette.nodeBorder,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DiagramEdgeLabel(label: String, palette: DiagramPalette, modifier: Modifier) {
    if (label.isBlank()) return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.labelBg)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Arrowhead at [tip] pointing along [angleRad]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawArrowHead(
    tip: Offset,
    angleRad: Float,
    color: Color,
    sizePx: Float,
) {
    val spread = 0.46f
    drawLine(
        color,
        tip,
        Offset(
            tip.x - sizePx * cos(angleRad - spread),
            tip.y - sizePx * sin(angleRad - spread),
        ),
        strokeWidth = 1.8f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color,
        tip,
        Offset(
            tip.x - sizePx * cos(angleRad + spread),
            tip.y - sizePx * sin(angleRad + spread),
        ),
        strokeWidth = 1.8f,
        cap = StrokeCap.Round,
    )
}

// ---------------------------------------------------------------------------
// Flowchart: longest-path layering, cyclic remainder degrades to grid order
// ---------------------------------------------------------------------------

private val FLOW_NODE_W = 138.dp
private val FLOW_NODE_H = 52.dp
private val FLOW_H_GAP = 28.dp
private val FLOW_V_GAP = 44.dp
private val DIAGRAM_PAD = 14.dp

@Composable
private fun FlowDiagram(
    model: DiagramModel.Flow,
    palette: DiagramPalette,
    reveal: DiagramReveal,
) {
    val layout = remember(model) { layoutFlow(model) }
    // Reveal step per node: definition order (usually flow order).
    val stepOf = remember(model) {
        model.nodes.mapIndexed { index, node -> node.id to index }.toMap()
    }
    val density = LocalDensity.current
    val width = DIAGRAM_PAD * 2 + FLOW_NODE_W * layout.columns +
        FLOW_H_GAP * (layout.columns - 1).coerceAtLeast(0)
    val height = DIAGRAM_PAD * 2 + FLOW_NODE_H * layout.layers +
        FLOW_V_GAP * (layout.layers - 1).coerceAtLeast(0)

    fun nodeX(col: Int): Dp = DIAGRAM_PAD + (FLOW_NODE_W + FLOW_H_GAP) * col
    fun nodeY(layer: Int): Dp = DIAGRAM_PAD + (FLOW_NODE_H + FLOW_V_GAP) * layer

    Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        Box(modifier = Modifier.size(width, height)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val nodeWPx = with(density) { FLOW_NODE_W.toPx() }
                val nodeHPx = with(density) { FLOW_NODE_H.toPx() }
                fun center(id: String): Offset {
                    val (layer, col) = layout.positions.getValue(id)
                    return Offset(
                        with(density) { nodeX(col).toPx() } + nodeWPx / 2f,
                        with(density) { nodeY(layer).toPx() } + nodeHPx / 2f,
                    )
                }
                for (edge in model.edges) {
                    // An edge appears together with its target node.
                    val edgeAlpha = reveal.alpha(stepOf[edge.to] ?: 0)
                    if (edgeAlpha <= 0.01f) continue
                    val lineColor = palette.line.copy(
                        alpha = palette.line.alpha * edgeAlpha,
                    )
                    val fromLayer = layout.positions.getValue(edge.from).first
                    val toLayer = layout.positions.getValue(edge.to).first
                    val a = center(edge.from)
                    val b = center(edge.to)
                    if (edge.from == edge.to) {
                        // Self loop on the right side.
                        val r = nodeHPx * 0.42f
                        drawArc(
                            color = lineColor,
                            startAngle = -70f,
                            sweepAngle = 250f,
                            useCenter = false,
                            topLeft = Offset(a.x + nodeWPx / 2f - r * 0.4f, a.y - r),
                            size = androidx.compose.ui.geometry.Size(r * 1.5f, r * 2f),
                            style = Stroke(width = 1.8f, cap = StrokeCap.Round),
                        )
                    } else if (toLayer > fromLayer) {
                        val start = Offset(a.x, a.y + nodeHPx / 2f)
                        val end = Offset(b.x, b.y - nodeHPx / 2f)
                        val path = Path().apply {
                            moveTo(start.x, start.y)
                            cubicTo(
                                start.x, (start.y + end.y) / 2f,
                                end.x, (start.y + end.y) / 2f,
                                end.x, end.y,
                            )
                        }
                        drawPath(path, lineColor, style = Stroke(1.8f, cap = StrokeCap.Round))
                        drawArrowHead(end, (Math.PI / 2).toFloat(), lineColor, 11f)
                    } else {
                        // Back / same-layer edge: route around the right side.
                        val start = Offset(a.x + nodeWPx / 2f, a.y)
                        val end = Offset(b.x + nodeWPx / 2f, b.y)
                        val railX = maxOf(start.x, end.x) + with(density) { 18.dp.toPx() }
                        val path = Path().apply {
                            moveTo(start.x, start.y)
                            lineTo(railX, start.y)
                            lineTo(railX, end.y)
                            lineTo(end.x, end.y)
                        }
                        drawPath(path, lineColor, style = Stroke(1.8f, cap = StrokeCap.Round))
                        drawArrowHead(end, Math.PI.toFloat(), lineColor, 11f)
                    }
                }
            }
            model.nodes.forEach { node ->
                val (layer, col) = layout.positions.getValue(node.id)
                DiagramNodeBox(
                    label = node.label,
                    width = FLOW_NODE_W,
                    height = FLOW_NODE_H,
                    palette = palette,
                    emphasized = layer == 0,
                    modifier = Modifier
                        .offset(x = nodeX(col), y = nodeY(layer))
                        .diagramReveal(reveal.alpha(stepOf[node.id] ?: 0)),
                )
            }
            model.edges.forEach { edge ->
                if (edge.label.isBlank() || edge.from == edge.to) return@forEach
                val (fromLayer, fromCol) = layout.positions.getValue(edge.from)
                val (toLayer, toCol) = layout.positions.getValue(edge.to)
                val midX = (nodeX(fromCol) + nodeX(toCol)) / 2 + FLOW_NODE_W / 2
                val midY = if (toLayer > fromLayer) {
                    (nodeY(fromLayer) + nodeY(toLayer)) / 2 + FLOW_NODE_H / 2
                } else {
                    (nodeY(fromLayer) + nodeY(toLayer)) / 2 + FLOW_NODE_H / 2
                }
                DiagramEdgeLabel(
                    label = edge.label,
                    palette = palette,
                    modifier = Modifier
                        .offset(x = midX - 24.dp, y = midY - 9.dp)
                        .diagramReveal(reveal.alpha(stepOf[edge.to] ?: 0)),
                )
            }
        }
    }
}

private data class FlowLayout(
    /** node id -> (layer, column) */
    val positions: Map<String, Pair<Int, Int>>,
    val layers: Int,
    val columns: Int,
)

private fun layoutFlow(model: DiagramModel.Flow): FlowLayout {
    val ids = model.nodes.map { it.id }
    val layerOf = HashMap<String, Int>()
    // Longest-path layering via repeated relaxation; cycles simply stop
    // improving once the iteration cap hits (grid-like degradation).
    ids.forEach { layerOf[it] = 0 }
    repeat(ids.size) {
        var changed = false
        for (edge in model.edges) {
            if (edge.from == edge.to) continue
            val candidate = (layerOf[edge.from] ?: 0) + 1
            if (candidate > (layerOf[edge.to] ?: 0) && candidate <= ids.size) {
                layerOf[edge.to] = candidate
                changed = true
            }
        }
        if (!changed) return@repeat
    }
    val maxLayer = (layerOf.values.maxOrNull() ?: 0)
    // If layering exploded (long chain through a cycle), compress to a
    // near-square grid so the diagram stays readable.
    val effectiveLayer: Map<String, Int> = if (maxLayer > 14) {
        val cols = kotlin.math.ceil(kotlin.math.sqrt(ids.size.toDouble())).toInt()
        ids.mapIndexed { index, id -> id to (index / cols) }.toMap()
    } else {
        layerOf
    }
    val byLayer = ids.groupBy { effectiveLayer.getValue(it) }
    // One barycenter pass: order each layer by mean predecessor column.
    val columnOf = HashMap<String, Int>()
    val sortedLayers = byLayer.keys.sorted()
    for (layer in sortedLayers) {
        val members = byLayer.getValue(layer)
        val ordered = if (layer == sortedLayers.first()) {
            members
        } else {
            members.sortedBy { id ->
                val preds = model.edges
                    .filter { it.to == id && columnOf.containsKey(it.from) }
                    .map { columnOf.getValue(it.from) }
                if (preds.isEmpty()) Float.MAX_VALUE else preds.average().toFloat()
            }
        }
        ordered.forEachIndexed { col, id -> columnOf[id] = col }
    }
    val positions = ids.associateWith {
        effectiveLayer.getValue(it) to (columnOf[it] ?: 0)
    }
    return FlowLayout(
        positions = positions,
        layers = (effectiveLayer.values.maxOrNull() ?: 0) + 1,
        columns = byLayer.values.maxOf { it.size },
    )
}

// ---------------------------------------------------------------------------
// Mind map: root on the left, branches expand right
// ---------------------------------------------------------------------------

private val MIND_NODE_W = 132.dp
private val MIND_NODE_H = 40.dp
private val MIND_H_GAP = 46.dp
private val MIND_ROW_H = 52.dp

private data class MindPlacement(val node: MindNode, val depth: Int, val row: Float)

@Composable
private fun MindDiagram(
    model: DiagramModel.Mind,
    palette: DiagramPalette,
    reveal: DiagramReveal,
) {
    val placements = remember(model) {
        val out = mutableListOf<MindPlacement>()
        var leafRow = 0f
        fun place(node: MindNode, depth: Int): Float {
            val row = if (node.children.isEmpty()) {
                leafRow.also { leafRow += 1f }
            } else {
                val childRows = node.children.map { place(it, depth + 1) }
                (childRows.first() + childRows.last()) / 2f
            }
            out += MindPlacement(node, depth, row)
            return row
        }
        place(model.root, 0)
        out
    }
    // Reveal step per placement: breadth-first (depth, then row).
    val stepOfPlacement = remember(placements) {
        placements.indices
            .sortedWith(
                compareBy({ placements[it].depth }, { placements[it].row }),
            )
            .mapIndexed { step, placementIndex -> placementIndex to step }
            .toMap()
    }
    val maxDepth = placements.maxOf { it.depth }
    val rows = (placements.maxOf { it.row } + 1f).coerceAtLeast(1f)
    val width = DIAGRAM_PAD * 2 + (MIND_NODE_W + MIND_H_GAP) * (maxDepth + 1) - MIND_H_GAP
    val height = DIAGRAM_PAD * 2 + (MIND_ROW_H.value * rows).dp
    val density = LocalDensity.current

    fun nodeX(depth: Int): Dp = DIAGRAM_PAD + (MIND_NODE_W + MIND_H_GAP) * depth
    fun nodeY(row: Float): Dp =
        DIAGRAM_PAD + (MIND_ROW_H.value * row).dp + (MIND_ROW_H - MIND_NODE_H) / 2

    Box(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .verticalScroll(rememberScrollState()),
    ) {
        Box(modifier = Modifier.size(width, height)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val nodeWPx = with(density) { MIND_NODE_W.toPx() }
                val nodeHPx = with(density) { MIND_NODE_H.toPx() }
                val byNode = placements.associateBy { it.node }
                val indexOfNode = placements.mapIndexed { index, placement ->
                    placement.node to index
                }.toMap()
                fun center(p: MindPlacement): Offset = Offset(
                    with(density) { nodeX(p.depth).toPx() } + nodeWPx / 2f,
                    with(density) { nodeY(p.row).toPx() } + nodeHPx / 2f,
                )
                for (placement in placements) {
                    val parent = center(placement)
                    for (child in placement.node.children) {
                        val childPlacement = byNode[child] ?: continue
                        // A branch line appears with its child node.
                        val childStep = indexOfNode[child]
                            ?.let { stepOfPlacement[it] } ?: 0
                        val edgeAlpha = reveal.alpha(childStep)
                        if (edgeAlpha <= 0.01f) continue
                        val lineColor = palette.line.copy(
                            alpha = palette.line.alpha * edgeAlpha,
                        )
                        val target = center(childPlacement)
                        val start = Offset(parent.x + nodeWPx / 2f, parent.y)
                        val end = Offset(target.x - nodeWPx / 2f, target.y)
                        val midX = (start.x + end.x) / 2f
                        val path = Path().apply {
                            moveTo(start.x, start.y)
                            cubicTo(midX, start.y, midX, end.y, end.x, end.y)
                        }
                        drawPath(
                            path,
                            lineColor,
                            style = Stroke(1.8f, cap = StrokeCap.Round),
                        )
                    }
                }
            }
            placements.forEachIndexed { placementIndex, placement ->
                DiagramNodeBox(
                    label = placement.node.text,
                    width = MIND_NODE_W,
                    height = MIND_NODE_H,
                    palette = palette,
                    emphasized = placement.depth == 0,
                    modifier = Modifier
                        .offset(
                            x = nodeX(placement.depth),
                            y = nodeY(placement.row),
                        )
                        .diagramReveal(
                            reveal.alpha(stepOfPlacement[placementIndex] ?: 0),
                        ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Sequence diagram: participant columns, lifelines, ordered messages
// ---------------------------------------------------------------------------

private val SEQ_COL_W = 118.dp
private val SEQ_HEAD_H = 44.dp
private val SEQ_ROW_H = 46.dp

@Composable
private fun SequenceDiagram(
    model: DiagramModel.Sequence,
    palette: DiagramPalette,
    reveal: DiagramReveal,
) {
    val columns = model.participants.size
    val width = DIAGRAM_PAD * 2 + SEQ_COL_W * columns
    val height = DIAGRAM_PAD * 2 + SEQ_HEAD_H + SEQ_ROW_H * model.messages.size
    val density = LocalDensity.current
    val indexOf = remember(model) {
        model.participants.mapIndexed { index, node -> node.id to index }.toMap()
    }

    fun centerX(col: Int): Dp = DIAGRAM_PAD + SEQ_COL_W * col + SEQ_COL_W / 2
    fun messageY(row: Int): Dp = DIAGRAM_PAD + SEQ_HEAD_H + SEQ_ROW_H * row + SEQ_ROW_H / 2

    Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        Box(modifier = Modifier.size(width, height)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                val topY = with(density) { (DIAGRAM_PAD + SEQ_HEAD_H).toPx() }
                val bottomY = with(density) { (height - DIAGRAM_PAD).toPx() }
                for (col in 0 until columns) {
                    val x = with(density) { centerX(col).toPx() }
                    drawLine(
                        color = palette.line.copy(alpha = 0.55f),
                        start = Offset(x, topY),
                        end = Offset(x, bottomY),
                        strokeWidth = 1.4f,
                        pathEffect = dash,
                    )
                }
                model.messages.forEachIndexed { row, message ->
                    // Messages reveal in order, after the participants.
                    val messageAlpha = reveal.alpha(row + 1)
                    if (messageAlpha <= 0.01f) return@forEachIndexed
                    val lineColor = palette.line.copy(
                        alpha = palette.line.alpha * messageAlpha,
                    )
                    val fromCol = indexOf[message.from] ?: return@forEachIndexed
                    val toCol = indexOf[message.to] ?: return@forEachIndexed
                    val y = with(density) { messageY(row).toPx() }
                    val x1 = with(density) { centerX(fromCol).toPx() }
                    val x2 = with(density) { centerX(toCol).toPx() }
                    if (fromCol == toCol) {
                        val loopW = with(density) { 34.dp.toPx() }
                        val loopH = with(density) { 16.dp.toPx() }
                        val path = Path().apply {
                            moveTo(x1, y - loopH / 2f)
                            lineTo(x1 + loopW, y - loopH / 2f)
                            lineTo(x1 + loopW, y + loopH / 2f)
                            lineTo(x1, y + loopH / 2f)
                        }
                        drawPath(path, lineColor, style = Stroke(1.8f, cap = StrokeCap.Round))
                        drawArrowHead(
                            Offset(x1, y + loopH / 2f),
                            Math.PI.toFloat(),
                            lineColor,
                            10f,
                        )
                    } else {
                        drawLine(
                            color = lineColor,
                            start = Offset(x1, y),
                            end = Offset(x2, y),
                            strokeWidth = 1.8f,
                            cap = StrokeCap.Round,
                        )
                        drawArrowHead(
                            Offset(x2, y),
                            if (x2 > x1) 0f else Math.PI.toFloat(),
                            lineColor,
                            11f,
                        )
                    }
                }
            }
            model.participants.forEachIndexed { col, participant ->
                DiagramNodeBox(
                    label = participant.label,
                    width = SEQ_COL_W - 14.dp,
                    height = SEQ_HEAD_H - 8.dp,
                    palette = palette,
                    emphasized = true,
                    modifier = Modifier.offset(
                        x = centerX(col) - (SEQ_COL_W - 14.dp) / 2,
                        y = DIAGRAM_PAD,
                    ),
                )
            }
            model.messages.forEachIndexed { row, message ->
                if (message.label.isBlank()) return@forEachIndexed
                val fromCol = indexOf[message.from] ?: return@forEachIndexed
                val toCol = indexOf[message.to] ?: return@forEachIndexed
                val midX = (centerX(fromCol) + centerX(toCol)) / 2
                DiagramEdgeLabel(
                    label = message.label,
                    palette = palette,
                    modifier = Modifier
                        .offset(
                            x = if (fromCol == toCol) {
                                centerX(fromCol) + 38.dp
                            } else {
                                midX - 30.dp
                            },
                            y = messageY(row) - 22.dp,
                        )
                        .diagramReveal(reveal.alpha(row + 1)),
                )
            }
        }
    }
}

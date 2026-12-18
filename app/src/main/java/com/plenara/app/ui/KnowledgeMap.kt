package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.MasteryCalibrator
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.ConceptEvidenceCount
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import org.json.JSONArray

private val MapMasteryLow = Color(0xFFE05252)
private val MapMasteryMid = Color(0xFFF5B84C)
private val MapMasteryHigh = Color(0xFF2FA37C)

private const val MAP_LABEL_WIDTH_DP = 88

/**
 * 知识地图区块：把追踪中的概念画成节点图，节点大小/颜色表示掌握度，
 * 连线表示概念间关系。点按节点查看详情并可直接开始学习该概念。
 * 设计为嵌入已有滚动容器（如复习页 LazyColumn 的一个 item）。
 */
@Composable
fun KnowledgeMapSection(
    viewModel: PlenaraViewModel,
    onStartConcept: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 每概念证据聚合（条数/最近时间），用于显示可信度；缺省为空。 */
    evidenceCounts: Map<String, ConceptEvidenceCount> = emptyMap(),
) {
    val concepts by viewModel.concepts.collectAsState()
    val adaptive = LocalAdaptive.current
    var selectedName by remember { mutableStateOf<String?>(null) }
    val selected = concepts.firstOrNull { it.name == selectedName }

    val averageMastery = if (concepts.isEmpty()) {
        0
    } else {
        (concepts.sumOf { it.mastery.coerceIn(0.0, 1.0) } / concepts.size * 100).toInt()
    }
    val now = remember(concepts, evidenceCounts) { System.currentTimeMillis() }
    val averageConfidence = remember(concepts, evidenceCounts, now) {
        if (concepts.isEmpty()) {
            0
        } else {
            val total = concepts.fold(0.0) { acc, concept ->
                val evidence = evidenceCounts[concept.name]
                acc + MasteryCalibrator.confidence(
                    evidence?.count ?: 0,
                    evidence?.lastAt ?: 0L,
                    now,
                )
            }
            (total / concepts.size * 100).toInt()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(
                "知识地图",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                if (concepts.isEmpty()) {
                    "你学过的概念会连成一张地图，颜色越绿掌握得越牢。"
                } else {
                    "共 ${concepts.size} 个概念 · 平均掌握度 $averageMastery%" +
                        " · 平均可信度 $averageConfidence% · 点按节点查看详情"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (concepts.isEmpty()) {
            KnowledgeMapEmptyState()
        } else {
            ConceptGraph(
                concepts = concepts,
                heightDp = when {
                    adaptive.shortHeight -> 260
                    adaptive.isExpanded -> 520
                    adaptive.isWide -> 440
                    else -> 380
                },
                selectedName = selectedName,
                onSelect = { name ->
                    selectedName = if (selectedName == name) null else name
                },
            )
            MapLegend()
            if (concepts.size > 24) {
                Text(
                    "概念较多，标签可能重叠，点按节点即可查看详情。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            selected?.let { concept ->
                ConceptDetailCard(
                    viewModel = viewModel,
                    concept = concept,
                    evidenceCount = evidenceCounts[concept.name],
                    knownNames = concepts.map { it.name }.toSet(),
                    onSelectRelation = { selectedName = it },
                    onStart = { onStartConcept(concept.name) },
                    onClose = { selectedName = null },
                )
            }
        }
    }
}

@Composable
private fun ConceptGraph(
    concepts: List<ConceptEntity>,
    heightDp: Int,
    selectedName: String?,
    onSelect: (String) -> Unit,
) {
    val sorted = remember(concepts) { concepts.sortedBy { it.name } }
    val edges = remember(concepts) { conceptEdges(concepts) }
    val edgeColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    val selectedRing = MaterialTheme.colorScheme.growthColor

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp.dp)
                .padding(8.dp),
        ) {
            val widthDp = maxWidth
            val heightDp = maxHeight
            val positions = remember(sorted, widthDp, heightDp) {
                conceptPositions(sorted, widthDp, heightDp)
            }

            // 连线层
            Canvas(modifier = Modifier.fillMaxSize()) {
                edges.forEach { (from, to) ->
                    val start = positions[from]
                    val end = positions[to]
                    if (start != null && end != null) {
                        val isSelectedEdge = from == selectedName || to == selectedName
                        drawLine(
                            color = if (isSelectedEdge) {
                                selectedRing.copy(alpha = 0.65f)
                            } else {
                                edgeColor
                            },
                            start = Offset(start.x.toPx(), start.y.toPx()),
                            end = Offset(end.x.toPx(), end.y.toPx()),
                            strokeWidth = if (isSelectedEdge) 3f else 2f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            // 节点层（Compose 覆盖层，便于点按与文字排版）
            sorted.forEach { concept ->
                val center = positions[concept.name] ?: return@forEach
                val mastery = concept.mastery.coerceIn(0.0, 1.0).toFloat()
                val diameter = (36f + mastery * 36f).dp
                val radius = diameter / 2
                val isSelected = concept.name == selectedName
                Box(
                    modifier = Modifier
                        .offset(x = center.x - radius, y = center.y - radius)
                        .size(diameter)
                        .clip(CircleShape)
                        .background(masteryColor(mastery))
                        .border(
                            BorderStroke(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) {
                                    selectedRing
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                            ),
                            CircleShape,
                        )
                        .clickable { onSelect(concept.name) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${(mastery * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
                val labelX = (center.x - (MAP_LABEL_WIDTH_DP / 2).dp)
                    .coerceIn(0.dp, (widthDp - MAP_LABEL_WIDTH_DP.dp).coerceAtLeast(0.dp))
                val labelY = (center.y + radius + 2.dp)
                    .coerceIn(0.dp, (heightDp - 30.dp).coerceAtLeast(0.dp))
                Text(
                    concept.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .offset(x = labelX, y = labelY)
                        .width(MAP_LABEL_WIDTH_DP.dp)
                        .clickable { onSelect(concept.name) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapLegend() {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LegendDot(MapMasteryLow, "生疏")
        LegendDot(MapMasteryMid, "形成中")
        LegendDot(MapMasteryHigh, "熟练")
        Text(
            "节点越大掌握度越高 · 证据越多可信度越高",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ConceptDetailCard(
    viewModel: PlenaraViewModel,
    concept: ConceptEntity,
    evidenceCount: ConceptEvidenceCount?,
    knownNames: Set<String>,
    onSelectRelation: (String) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    val mastery = concept.mastery.coerceIn(0.0, 1.0)
    val relations = remember(concept.relationsJson) {
        parseConceptRelations(concept.relationsJson)
    }
    val now = remember(concept.name) { System.currentTimeMillis() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChatAvatar(
                    name = concept.name,
                    size = 42.dp,
                    badge = "${(mastery * 100).toInt()}%",
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        concept.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "掌握度 ${(mastery * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onClose) { Text("收起") }
            }
            LinearProgressIndicator(
                progress = { mastery.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            val evidenceTotal = evidenceCount?.count ?: 0
            Text(
                MasteryCalibrator.evidenceSummaryText(
                    evidenceTotal,
                    evidenceCount?.lastAt ?: 0L,
                    now,
                ) + if (evidenceTotal == 0) {
                    "（旧估计，首次答题证据后将平滑校准）"
                } else {
                    ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PProgressBar(
                progress = MasteryCalibrator.confidence(
                    evidenceTotal,
                    evidenceCount?.lastAt ?: 0L,
                    now,
                ).toFloat(),
                height = 6.dp,
                color = MaterialTheme.colorScheme.growthColor,
            )
            concept.misconception?.takeIf { it.isNotBlank() }?.let { misconception ->
                Text(
                    "易错点：$misconception",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                when {
                    concept.nextReviewAt <= 0L -> "下次复习：未安排"
                    concept.nextReviewAt <= now -> "下次复习：已到期"
                    else -> "下次复习：${mapDateText(concept.nextReviewAt)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (relations.isNotEmpty()) {
                Text(
                    "相关概念",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    relations.forEach { relation ->
                        val known = relation in knownNames
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (known) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                )
                                .clickable(enabled = known) { onSelectRelation(relation) }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(
                                relation,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (known) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
            val evidence by viewModel.evidenceFlow(concept.name)
                .collectAsState(initial = emptyList())
            if (evidence.isNotEmpty()) {
                Text(
                    "掌握证据链",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                evidence.take(5).forEach { item ->
                    Text(
                        "· ${item.evidence}（置信度 " +
                            "${(item.confidence * 100).toInt()}%，掌握度 " +
                            "${(item.masteryAfter * 100).toInt()}%）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            val daysSince = if (concept.lastReviewedAt > 0) {
                ((now - concept.lastReviewedAt) / 86_400_000L).toInt()
            } else {
                -1
            }
            if (daysSince >= 0) {
                val retention = kotlin.math.exp(
                    -daysSince / (3.0 + mastery * 21.0),
                )
                Text(
                    "遗忘预估：距上次学习 $daysSince 天，预计保留 " +
                        "${(retention * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                Text("开始学习这个概念")
            }
        }
    }
}

@Composable
private fun KnowledgeMapEmptyState() {
    val nodeColors = listOf(MapMasteryLow, MapMasteryMid, MapMasteryHigh)
    val edgeColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            modifier = Modifier.size(
                width = 180.dp,
                height = if (LocalAdaptive.current.shortHeight) 76.dp else 110.dp,
            ),
        ) {
            val centers = listOf(
                Offset(size.width * 0.22f, size.height * 0.68f),
                Offset(size.width * 0.52f, size.height * 0.30f),
                Offset(size.width * 0.82f, size.height * 0.66f),
            )
            for (i in centers.indices) {
                for (j in i + 1 until centers.size) {
                    drawLine(
                        color = edgeColor,
                        start = centers[i],
                        end = centers[j],
                        strokeWidth = 3f,
                        cap = StrokeCap.Round,
                    )
                }
            }
            centers.forEachIndexed { index, center ->
                drawCircle(
                    color = nodeColors[index].copy(alpha = 0.85f),
                    radius = 17f + index * 4f,
                    center = center,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "知识地图还没有节点",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "开始一次学习后，你接触的概念会出现在这里，\n并随着掌握度变化连成属于你的地图。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 手动颜色混合（不依赖 graphics.lerp 的重载解析）。 */
private fun blendMapColor(from: Color, to: Color, fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * f,
        green = from.green + (to.green - from.green) * f,
        blue = from.blue + (to.blue - from.blue) * f,
        alpha = from.alpha + (to.alpha - from.alpha) * f,
    )
}

/** 掌握度配色：红 → 琥珀 → 绿。 */
private fun masteryColor(mastery: Float): Color {
    val value = mastery.coerceIn(0f, 1f)
    return if (value < 0.5f) {
        blendMapColor(MapMasteryLow, MapMasteryMid, value * 2f)
    } else {
        blendMapColor(MapMasteryMid, MapMasteryHigh, (value - 0.5f) * 2f)
    }
}

/**
 * 确定性布局：按名称排序后环形排布；概念数 ≥3 时掌握度最高者居中，
 * 其余均匀分布在圆周上。坐标为节点中心（Dp，相对于地图容器）。
 */
private fun conceptPositions(
    sorted: List<ConceptEntity>,
    width: Dp,
    height: Dp,
): Map<String, OffsetDp> {
    if (sorted.isEmpty()) return emptyMap()
    val centerX = width / 2
    val centerY = height / 2
    if (sorted.size == 1) {
        return mapOf(sorted[0].name to OffsetDp(centerX, centerY))
    }
    if (sorted.size == 2) {
        val offsetX = min(width.value, height.value).dp / 4
        return mapOf(
            sorted[0].name to OffsetDp(centerX - offsetX, centerY),
            sorted[1].name to OffsetDp(centerX + offsetX, centerY),
        )
    }
    val hub = sorted.maxWithOrNull(
        compareBy<ConceptEntity> { it.mastery }.thenBy { it.name },
    ) ?: sorted[0]
    val ring = sorted.filter { it.name != hub.name }
    val radius = (min(width.value, height.value) / 2f - 58f).coerceAtLeast(40f)
    val result = mutableMapOf(hub.name to OffsetDp(centerX, centerY))
    ring.forEachIndexed { index, concept ->
        val angle = -PI / 2 + 2 * PI * index / ring.size
        result[concept.name] = OffsetDp(
            x = centerX + (radius * cos(angle)).toFloat().dp,
            y = centerY + (radius * sin(angle)).toFloat().dp,
        )
    }
    return result
}

private data class OffsetDp(val x: Dp, val y: Dp)

private fun parseConceptRelations(relationsJson: String): List<String> {
    return runCatching {
        val array = JSONArray(relationsJson)
        List(array.length()) { index -> array.optString(index) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }.getOrElse { emptyList() }
}

/** 关系边：仅保留两端概念都存在的边，并按无序对去重。 */
private fun conceptEdges(concepts: List<ConceptEntity>): List<Pair<String, String>> {
    val names = concepts.map { it.name }.toSet()
    val seen = mutableSetOf<Pair<String, String>>()
    val edges = mutableListOf<Pair<String, String>>()
    concepts.forEach { concept ->
        parseConceptRelations(concept.relationsJson).forEach { relation ->
            if (relation in names && relation != concept.name) {
                val key = if (concept.name < relation) {
                    concept.name to relation
                } else {
                    relation to concept.name
                }
                if (seen.add(key)) edges += key
            }
        }
    }
    return edges
}

private fun mapDateText(timestamp: Long): String {
    return SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(timestamp))
}

package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.data.WrongAnswerEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

private val WrongBookCorrectGreen = Color(0xFF2FA37C)
private val WrongBookWrongRed = Color(0xFFE05252)

private enum class WrongFilter(val label: String) {
    ALL("全部"),
    UNMASTERED("未掌握"),
    MASTERED("已掌握"),
}

/**
 * 错题本区块：汇总答错的题目，可按掌握状态/概念筛选，
 * 支持隐藏答案重做、标记已掌握与删除。
 * 设计为嵌入已有滚动容器（如复习页 LazyColumn 的一个 item）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrongBookSection(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val wrongAnswers by viewModel.wrongAnswers.collectAsState()
    val adaptive = LocalAdaptive.current
    // Wrong-answer cards are content-heavy: at most two columns on wide screens.
    val columns = if (adaptive.isWide) minOf(adaptive.gridColumns, 2) else 1

    var filter by remember { mutableStateOf(WrongFilter.ALL) }
    var conceptFilter by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<WrongAnswerEntity?>(null) }

    val unmasteredCount = wrongAnswers.count { !it.mastered }
    val topConcepts = remember(wrongAnswers) {
        wrongAnswers
            .mapNotNull { it.concept?.takeIf { name -> name.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(8)
            .map { it.key }
    }
    // 若当前筛选的概念已不存在（题目被删/掌握状态变化），自动清除筛选
    val effectiveConcept = conceptFilter?.takeIf { it in topConcepts }

    val filtered = remember(wrongAnswers, filter, effectiveConcept) {
        wrongAnswers
            .filter { item ->
                when (filter) {
                    WrongFilter.ALL -> true
                    WrongFilter.UNMASTERED -> !item.mastered
                    WrongFilter.MASTERED -> item.mastered
                }
            }
            .filter { effectiveConcept == null || it.concept == effectiveConcept }
            .sortedByDescending { it.createdAt }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconChip(glyph = "错", color = WrongBookWrongRed)
            Text(
                "错题本",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (wrongAnswers.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (unmasteredCount > 0) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        if (unmasteredCount > 0) "未掌握 $unmasteredCount 道" else "全部已掌握",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (unmasteredCount > 0) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                }
            }
        }

        if (wrongAnswers.isEmpty()) {
            WrongBookEmptyState()
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WrongFilter.entries.forEach { entry ->
                    FilterChip(
                        selected = filter == entry,
                        onClick = { filter = entry },
                        label = { Text(entry.label) },
                    )
                }
                if (topConcepts.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .size(width = 1.dp, height = 28.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                            .align(Alignment.CenterVertically),
                    )
                    topConcepts.forEach { concept ->
                        FilterChip(
                            selected = effectiveConcept == concept,
                            onClick = {
                                conceptFilter = if (effectiveConcept == concept) null else concept
                            },
                            label = { Text(concept) },
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                Text(
                    "当前筛选下没有错题。",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                filtered.chunked(columns).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEach { item ->
                            WrongAnswerCard(
                                item = item,
                                onRedo = { selected ->
                                    viewModel.redoWrongAnswer(item, selected)
                                },
                                onMarkMastered = { viewModel.markWrongMastered(item) },
                                onDelete = { deleteTarget = item },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        repeat(columns - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除错题？") },
            text = { Text("确定要把这道题从错题本中删除吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteWrongAnswer(item)
                        deleteTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WrongAnswerCard(
    item: WrongAnswerEntity,
    onRedo: (selected: Int) -> Unit,
    onMarkMastered: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = remember(item.optionsJson) { parseWrongOptions(item.optionsJson) }
    var redoMode by remember(item.id) { mutableStateOf(false) }
    var redoSelected by remember(item.id) { mutableStateOf<Int?>(null) }
    var showExplanation by remember(item.id) { mutableStateOf(false) }

    val redoAnswered = redoMode && redoSelected != null
    // 展示标记：普通模式看原始作答；重做未答时隐藏；重做已答看本次作答
    val shownPick: Int? = when {
        redoMode && redoSelected == null -> null
        redoAnswered -> redoSelected
        else -> item.selectedIndex
    }
    val revealAnswer = !redoMode || redoAnswered

    Card(
        modifier = modifier.fillMaxWidth(),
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            concept,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                if (item.mastered) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(WrongBookCorrectGreen.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            "已掌握",
                            style = MaterialTheme.typography.labelMedium,
                            color = WrongBookCorrectGreen,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    wrongDateText(item.createdAt) +
                        if (item.redoCount > 0) " · 重做 ${item.redoCount} 次" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            MarkdownText(text = item.question)

            if (redoMode && redoSelected == null) {
                Text(
                    "重做中：选一个答案，选完再看对错。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            options.forEachIndexed { index, option ->
                val isPick = shownPick == index
                val isAnswer = index == item.answerIndex
                val container = when {
                    revealAnswer && isAnswer -> WrongBookCorrectGreen.copy(alpha = 0.16f)
                    revealAnswer && isPick -> WrongBookWrongRed.copy(alpha = 0.16f)
                    else -> MaterialTheme.colorScheme.surface
                }
                val border = when {
                    revealAnswer && isAnswer -> WrongBookCorrectGreen
                    revealAnswer && isPick -> WrongBookWrongRed
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = redoMode && redoSelected == null) {
                            redoSelected = index
                            onRedo(index)
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = container,
                    border = BorderStroke(1.dp, border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        revealAnswer && isAnswer -> WrongBookCorrectGreen
                                        revealAnswer && isPick -> WrongBookWrongRed
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = ('A' + index).toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (revealAnswer && (isAnswer || isPick)) {
                                    Color.White
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        MarkdownText(
                            text = option,
                            modifier = Modifier.weight(1f),
                            baseStyle = MaterialTheme.typography.bodyMedium,
                        )
                        if (revealAnswer && isAnswer) {
                            Text(
                                "✓ 正确答案",
                                style = MaterialTheme.typography.labelMedium,
                                color = WrongBookCorrectGreen,
                                fontWeight = FontWeight.Bold,
                            )
                        } else if (revealAnswer && isPick) {
                            Text(
                                "✗ " + if (redoAnswered) "你这次选的" else "你选的",
                                style = MaterialTheme.typography.labelMedium,
                                color = WrongBookWrongRed,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            if (redoAnswered) {
                val correct = redoSelected == item.answerIndex
                Text(
                    if (correct) {
                        "答对了，这道题正在被你攻克。"
                    } else {
                        "还是不对，正确答案是 ${'A' + item.answerIndex}，看看解析再想想。"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (correct) WrongBookCorrectGreen else WrongBookWrongRed,
                    fontWeight = FontWeight.Bold,
                )
                if (correct && !item.mastered) {
                    Text(
                        "如果已经真正理解，可以点下方「标记已掌握」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (item.explanation.isNotBlank()) {
                TextButton(onClick = { showExplanation = !showExplanation }) {
                    Text(if (showExplanation) "收起解析" else "查看解析")
                }
                if (showExplanation) {
                    MarkdownText(
                        text = item.explanation,
                        baseStyle = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when {
                    redoMode && redoSelected == null -> {
                        OutlinedButton(onClick = { redoMode = false }) { Text("取消重做") }
                    }
                    redoAnswered -> {
                        OutlinedButton(
                            onClick = {
                                redoSelected = null
                                // 保持重做模式，再试一次
                            },
                        ) { Text("再试一次") }
                        TextButton(
                            onClick = {
                                redoMode = false
                                redoSelected = null
                            },
                        ) { Text("退出重做") }
                    }
                    else -> {
                        OutlinedButton(
                            onClick = {
                                redoMode = true
                                redoSelected = null
                                showExplanation = false
                            },
                            enabled = options.isNotEmpty(),
                        ) { Text("重做") }
                    }
                }
                if (!item.mastered) {
                    TextButton(onClick = onMarkMastered) { Text("标记已掌握") }
                }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
private fun WrongBookEmptyState() {
    val circleColor = MaterialTheme.colorScheme.primary
    val checkColor = WrongBookCorrectGreen
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            modifier = Modifier.size(
                if (LocalAdaptive.current.shortHeight) 64.dp else 96.dp,
            ),
        ) {
            val radius = size.minDimension / 2f - 6f
            drawCircle(
                color = circleColor.copy(alpha = 0.35f),
                radius = radius,
                style = Stroke(width = 5f),
            )
            val cx = size.width / 2f
            val cy = size.height / 2f
            drawLine(
                color = checkColor,
                start = Offset(cx - radius * 0.45f, cy + radius * 0.02f),
                end = Offset(cx - radius * 0.12f, cy + radius * 0.38f),
                strokeWidth = 8f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = checkColor,
                start = Offset(cx - radius * 0.12f, cy + radius * 0.38f),
                end = Offset(cx + radius * 0.48f, cy - radius * 0.34f),
                strokeWidth = 8f,
                cap = StrokeCap.Round,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "错题本是空的",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "学习中答错的题会自动收进来，\n方便你回头重做、逐个攻克。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

private fun parseWrongOptions(optionsJson: String): List<String> {
    return runCatching {
        val array = JSONArray(optionsJson)
        List(array.length()) { index -> array.optString(index) }
    }.getOrElse { emptyList() }
}

private fun wrongDateText(timestamp: Long): String {
    if (timestamp <= 0L) return "日期未知"
    return SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(timestamp))
}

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
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.WrongConquest
import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.WrongStates
import com.plenara.app.data.effectiveWrongState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

private val WrongBookCorrectGreen = Color(0xFF2FA37C)
private val WrongBookWrongRed = Color(0xFFE05252)

private enum class WrongFilter(val label: String, val state: String?) {
    ALL("全部", null),
    PENDING("待攻克", WrongStates.PENDING),
    VARIANT("变式中", WrongStates.VARIANT),
    CONQUERED("已攻克", WrongStates.CONQUERED),
    RETESTING("复测中", WrongStates.RETESTING),
}

/**
 * 错题本区块：按攻克状态（待攻克/变式中/已攻克/复测中）与概念筛选，
 * 支持重做原题、单题变式重练与今日变式队列。
 * 变式题的生成与答后落库走回调（由 ViewModel/总协调接线），
 * [variantQuizFor] 是已生成好的变式题（错题 id to 题目），
 * [variantGeneratingId] 是正在生成的错题 id。
 * 设计为嵌入已有滚动容器（如复习页 LazyColumn 的一个 item）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrongBookSection(
    viewModel: PlenaraViewModel,
    modifier: Modifier = Modifier,
    variantQuizFor: Pair<Long, QuizData>? = null,
    variantGeneratingId: Long? = null,
    onRequestVariant: (WrongAnswerEntity) -> Unit = {},
    onVariantAnswer: (WrongAnswerEntity, QuizData, Int) -> Unit =
        { _, _, _ -> },
    onStartVariantQueue: (List<WrongAnswerEntity>) -> Unit = {},
) {
    val wrongAnswers by viewModel.wrongAnswers.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val adaptive = LocalAdaptive.current
    // Wrong-answer cards are content-heavy: at most two columns on wide screens.
    val columns = if (adaptive.isWide) minOf(adaptive.gridColumns, 2) else 1

    var filter by remember { mutableStateOf(WrongFilter.ALL) }
    var conceptFilter by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<WrongAnswerEntity?>(null) }

    val now = remember(wrongAnswers) { System.currentTimeMillis() }
    val conquestStats = remember(wrongAnswers, now) {
        WrongConquest.stats(wrongAnswers, now)
    }
    val todayQueue = remember(wrongAnswers, now) {
        WrongConquest.todayQueue(wrongAnswers, now)
    }
    val unmasteredCount = conquestStats.pending + conquestStats.variant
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

    val filtered = remember(wrongAnswers, filter, effectiveConcept, now) {
        val stateOrder = mapOf(
            WrongStates.RETESTING to 0,
            WrongStates.PENDING to 1,
            WrongStates.VARIANT to 2,
            WrongStates.CONQUERED to 3,
        )
        wrongAnswers
            .filter { item ->
                filter.state == null ||
                    item.effectiveWrongState(now) == filter.state
            }
            .filter { effectiveConcept == null || it.concept == effectiveConcept }
            .sortedWith(
                compareBy<WrongAnswerEntity> {
                    stateOrder[it.effectiveWrongState(now)] ?: 1
                }.thenByDescending { it.createdAt },
            )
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
            PIconChip(
                kind = PIconKind.WrongMark,
                color = MaterialTheme.colorScheme.wrongColor,
            )
            Text(
                "错题本",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.wrongColor,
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
                        when {
                            conquestStats.dueRetest > 0 ->
                                "${conquestStats.dueRetest} 道待复测"
                            unmasteredCount > 0 -> "待攻克 $unmasteredCount 道"
                            else -> "全部已攻克"
                        },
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
            if (todayQueue.isNotEmpty()) {
                VariantQueueEntryCard(
                    queue = todayQueue,
                    dueRetestCount = conquestStats.dueRetest,
                    onStart = { onStartVariantQueue(todayQueue) },
                )
            }
            Text(
                "待攻克 ${conquestStats.pending} · 变式中 ${conquestStats.variant}" +
                    " · 已攻克 ${conquestStats.conquered}" +
                    " · 复测中 ${conquestStats.retesting}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WrongFilter.entries.forEach { entry ->
                    val count = when (entry) {
                        WrongFilter.ALL -> conquestStats.total
                        WrongFilter.PENDING -> conquestStats.pending
                        WrongFilter.VARIANT -> conquestStats.variant
                        WrongFilter.CONQUERED -> conquestStats.conquered
                        WrongFilter.RETESTING -> conquestStats.retesting
                    }
                    FilterChip(
                        selected = filter == entry,
                        onClick = { filter = entry },
                        label = { Text("${entry.label} $count") },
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
                                now = now,
                                variantQuiz = variantQuizFor
                                    ?.takeIf { it.first == item.id }?.second,
                                variantGenerating =
                                    variantGeneratingId == item.id,
                                onRedo = { selected ->
                                    viewModel.redoWrongAnswer(item, selected)
                                },
                                onRequestVariant = { onRequestVariant(item) },
                                onVariantAnswer = { quiz, selected ->
                                    onVariantAnswer(item, quiz, selected)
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
            text = {
                Text(
                    "确定要把这道题从错题本中删除吗？" +
                        trashRetentionText(prefs.trashRetentionDays),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteWrongAnswer(item)
                        deleteTarget = null
                    },
                ) { Text("移入回收站") }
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
    now: Long,
    variantQuiz: QuizData?,
    variantGenerating: Boolean,
    onRedo: (selected: Int) -> Unit,
    onRequestVariant: () -> Unit,
    onVariantAnswer: (QuizData, Int) -> Unit,
    onMarkMastered: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = remember(item.optionsJson) { parseWrongOptions(item.optionsJson) }
    var redoMode by remember(item.id) { mutableStateOf(false) }
    var redoSelected by remember(item.id) { mutableStateOf<Int?>(null) }
    var showExplanation by remember(item.id) { mutableStateOf(false) }
    var variantSelected by remember(item.id, variantQuiz?.question) {
        mutableStateOf<Int?>(null)
    }
    val effectiveState = item.effectiveWrongState(now)
    val stateColor = when (effectiveState) {
        WrongStates.CONQUERED -> WrongBookCorrectGreen
        WrongStates.RETESTING -> MaterialTheme.colorScheme.reviewColor
        WrongStates.VARIANT -> MaterialTheme.colorScheme.tertiary
        else -> WrongBookWrongRed
    }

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
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(stateColor.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        WrongStates.label(effectiveState),
                        style = MaterialTheme.typography.labelMedium,
                        color = stateColor,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    wrongDateText(item.createdAt) +
                        if (item.redoCount > 0) " · 重做 ${item.redoCount} 次" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val stateDetail = when {
                effectiveState == WrongStates.RETESTING &&
                    item.nextRetestAt in 1..now ->
                    "复测已到期，答对一道变式题即可巩固攻克。"
                effectiveState == WrongStates.CONQUERED &&
                    item.nextRetestAt > now ->
                    "已攻克，${wrongDateText(item.nextRetestAt)}复测验证是否真会。"
                item.variantCount > 0 ->
                    "变式练习 ${item.variantCount} 次，答对 ${item.variantCorrectCount} 次。"
                else -> null
            }
            stateDetail?.let { detail ->
                Text(
                    detail,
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
                        "原题答对了。再答对一道变式题，才算真正攻克。"
                    } else {
                        "还是不对，正确答案是 ${'A' + item.answerIndex}，看看解析再想想。"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (correct) WrongBookCorrectGreen else WrongBookWrongRed,
                    fontWeight = FontWeight.Bold,
                )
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

            if (variantQuiz != null) {
                WrongVariantQuiz(
                    quiz = variantQuiz,
                    selected = variantSelected,
                    onSelect = { selected ->
                        if (variantSelected == null) {
                            variantSelected = selected
                            onVariantAnswer(variantQuiz, selected)
                        }
                    },
                )
            } else if (variantGenerating) {
                Text(
                    "正在生成变式题…换个情境考同一个易错点。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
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
                        ) { Text("重做原题") }
                    }
                }
                if (variantQuiz == null) {
                    OutlinedButton(
                        onClick = onRequestVariant,
                        enabled = !variantGenerating,
                    ) {
                        Text(
                            when {
                                variantGenerating -> "生成中…"
                                effectiveState == WrongStates.RETESTING -> "开始复测"
                                effectiveState == WrongStates.CONQUERED ->
                                    "再练一道变式"
                                else -> "变式重练"
                            },
                        )
                    }
                }
                if (effectiveState != WrongStates.CONQUERED) {
                    TextButton(onClick = onMarkMastered) { Text("标记已攻克") }
                }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

/** 变式题内嵌作答：选完立即判对错，答后锁定，解析随即展开。 */
@Composable
private fun WrongVariantQuiz(
    quiz: QuizData,
    selected: Int?,
    onSelect: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.tertiary.copy(alpha = 0.08f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(kind = PIconKind.Repeat, color = scheme.tertiary, size = 18.dp)
            Text(
                "变式题 · 换个情境再考一次",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.tertiary,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        MarkdownText(text = quiz.question)
        quiz.options.forEachIndexed { index, option ->
            val isPick = selected == index
            val isAnswer = index == quiz.answerIndex
            val revealed = selected != null
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !revealed) { onSelect(index) },
                shape = RoundedCornerShape(12.dp),
                color = when {
                    revealed && isAnswer ->
                        WrongBookCorrectGreen.copy(alpha = 0.16f)
                    revealed && isPick -> WrongBookWrongRed.copy(alpha = 0.16f)
                    else -> scheme.surface
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        revealed && isAnswer -> WrongBookCorrectGreen
                        revealed && isPick -> WrongBookWrongRed
                        else -> scheme.onSurface.copy(alpha = 0.18f)
                    },
                ),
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
                                    revealed && isAnswer -> WrongBookCorrectGreen
                                    revealed && isPick -> WrongBookWrongRed
                                    else -> scheme.primaryContainer
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = ('A' + index).toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (revealed && (isAnswer || isPick)) {
                                Color.White
                            } else {
                                scheme.onPrimaryContainer
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    MarkdownText(
                        text = option,
                        modifier = Modifier.weight(1f),
                        baseStyle = MaterialTheme.typography.bodyMedium,
                    )
                    if (revealed && isAnswer) {
                        PIcon(
                            kind = PIconKind.Check,
                            color = WrongBookCorrectGreen,
                            size = 18.dp,
                        )
                    } else if (revealed && isPick) {
                        PIcon(
                            kind = PIconKind.WrongMark,
                            color = WrongBookWrongRed,
                            size = 18.dp,
                        )
                    }
                }
            }
        }
        if (selected != null) {
            val correct = selected == quiz.answerIndex
            Text(
                if (correct) {
                    "变式答对，已攻克。之后会按间隔复测，确认不是蒙对的。"
                } else {
                    "变式还是错了，已记录。回到待攻克，看完解析再来。"
                },
                style = MaterialTheme.typography.titleSmall,
                color = if (correct) WrongBookCorrectGreen else WrongBookWrongRed,
                fontWeight = FontWeight.Bold,
            )
            if (quiz.explanation.isNotBlank()) {
                MarkdownText(
                    text = quiz.explanation,
                    baseStyle = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** 今日变式队列入口卡（错题本与今日页共用）。 */
@Composable
fun VariantQueueEntryCard(
    queue: List<WrongAnswerEntity>,
    dueRetestCount: Int,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.wrongColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Repeat, color = scheme.wrongColor)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    "今日变式队列 · ${queue.size} 道",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    when {
                        dueRetestCount > 0 ->
                            "其中 $dueRetestCount 道是到期复测，先验证攻克是否牢靠。"
                        queue.isNotEmpty() ->
                            "换情境重考易错点，答对才算攻克，之后间隔复测。"
                        else -> "队列已清空，错题都攻克了。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (queue.isNotEmpty()) {
            PPrimaryButton(
                text = "开始变式队列",
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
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

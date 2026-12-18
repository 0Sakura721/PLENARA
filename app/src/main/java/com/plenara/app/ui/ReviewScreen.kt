package com.plenara.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.Fsrs
import com.plenara.app.agent.MasteryCalibrator
import com.plenara.app.agent.QuizData
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.ConceptEvidenceCount
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.WrongAnswerEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(
    viewModel: PlenaraViewModel,
    onOpenSession: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** v0.11.0 学习闭环接线（总协调注入，缺省为无操作/空）。 */
    evidenceCounts: Map<String, ConceptEvidenceCount> = emptyMap(),
    variantQuizFor: Pair<Long, QuizData>? = null,
    variantGeneratingId: Long? = null,
    onRequestVariant: (WrongAnswerEntity) -> Unit = {},
    onVariantAnswer: (WrongAnswerEntity, QuizData, Int) -> Unit =
        { _, _, _ -> },
    onStartVariantQueue: (List<WrongAnswerEntity>) -> Unit = {},
) {
    // 0 闪卡复习 / 1 错题本 / 2 知识地图 / 3 资料库
    var section by rememberSaveable { mutableStateOf(0) }
    val concepts by viewModel.concepts.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val timestamps by viewModel.messageTimestamps.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val haptic = LocalHapticFeedback.current
    val reviewListState = rememberLazyListState()
    val reviewScope = rememberCoroutineScope()
    val adaptive = LocalAdaptive.current
    val bottomBarInset = LocalBottomBarInset.current
    val darkScheme = rememberIsDarkScheme()
    val gridColumns = if (adaptive.isWide) minOf(adaptive.gridColumns, 3) else 1

    val now = remember(concepts, flashcards) { System.currentTimeMillis() }
    val dueCards = remember(flashcards, now) {
        flashcards.filter { it.nextReviewAt <= now }
            .sortedBy { it.nextReviewAt }
    }
    val dueConcepts = remember(concepts, now) {
        concepts.filter { it.nextReviewAt in 1..now }
    }
    val allCardsSorted = remember(flashcards) {
        flashcards.sortedBy { it.nextReviewAt }
    }
    val conceptsByMastery = remember(concepts) {
        concepts.sortedBy { it.mastery }
    }
    val averageMastery = if (concepts.isEmpty()) {
        0
    } else {
        (concepts.sumOf { it.mastery } / concepts.size * 100).toInt()
    }
    val streak = remember(timestamps) { reviewStreakDays(timestamps) }

    var reviewedThisRound by remember { mutableStateOf(0) }
    var flippedCardId by remember { mutableStateOf<Long?>(null) }
    var showAllCards by remember { mutableStateOf(false) }
    var showAddCard by remember { mutableStateOf(false) }
    var showAddConcept by remember { mutableStateOf(false) }
    var editConceptTarget by remember { mutableStateOf<ConceptEntity?>(null) }
    var deleteCardTarget by remember { mutableStateOf<FlashcardEntity?>(null) }
    var deleteConceptTarget by remember { mutableStateOf<ConceptEntity?>(null) }

    AdaptiveCenter(maxWidth = 1100.dp, modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp),
            ) {
                Text(
                    "复习",
                    style = if (adaptive.shortHeight) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.headlineSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                if (!adaptive.shortHeight) {
                    Text(
                        "今日到期：闪卡 ${dueCards.size} 张 · 概念 ${dueConcepts.size} 个。" +
                            "按真实记忆作答，间隔会随你的表现调整。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("闪卡复习", "错题本", "知识地图", "资料库")
                        .forEachIndexed { index, label ->
                            if (section == index) {
                                Button(
                                    onClick = { section = index },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp, vertical = 10.dp,
                                    ),
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 2,
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { section = index },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme
                                            .surfaceContainerLow,
                                        contentColor = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                    ),
                                    border = BorderStroke(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.outline
                                            .copy(alpha = 0.55f),
                                    ),
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp, vertical = 10.dp,
                                    ),
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                }
                val dueTotal = dueCards.size + dueConcepts.size
                if (dueTotal > 0) {
                    Button(
                        onClick = {
                            section = 0
                            if (prefs.hapticsEnabled) {
                                haptic.performHapticFeedback(
                                    HapticFeedbackType.TextHandleMove,
                                )
                            }
                            reviewScope.launch {
                                runCatching {
                                    reviewListState.animateScrollToItem(1)
                                }
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(top = 12.dp),
                    ) {
                        Text(
                            "开始复习（闪卡 ${dueCards.size} · 概念 ${dueConcepts.size} 到期）",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = 16.dp),
            ) {
                when (section) {
                    1 -> LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(bottom = 16.dp + bottomBarInset),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "wrongbook", contentType = "section") {
                            WrongBookSection(
                                viewModel = viewModel,
                                variantQuizFor = variantQuizFor,
                                variantGeneratingId = variantGeneratingId,
                                onRequestVariant = onRequestVariant,
                                onVariantAnswer = onVariantAnswer,
                                onStartVariantQueue = onStartVariantQueue,
                            )
                        }
                        item(key = "wrongbook-spacer", contentType = "spacer") {
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    2 -> LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(bottom = 16.dp + bottomBarInset),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "knowledge-map", contentType = "section") {
                            KnowledgeMapSection(
                                viewModel = viewModel,
                                evidenceCounts = evidenceCounts,
                                onStartConcept = { name ->
                                    viewModel.startConceptSession(name)
                                    onOpenSession()
                                },
                            )
                        }
                        item(key = "map-spacer", contentType = "spacer") {
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    3 -> SourcesScreen(
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxSize(),
                        onImportPdf = { viewModel.importPdfSource(it) },
                        onImportImage = { viewModel.importImageSource(it) },
                    )
                    else -> LazyColumn(
                        state = reviewListState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(bottom = 16.dp + bottomBarInset),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {

            // 闪卡复习
            item(key = "flashcard-title", contentType = "title") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReviewSectionTitle("闪卡复习", modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAddCard = true }) { Text("手动添加") }
                }
            }
            item(key = "flashcard-current", contentType = "reviewCard") {
                PlenaraEntrance(index = 0, motionLevel = prefs.motionLevel) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    ) {
                        val current = dueCards.firstOrNull()
                        if (current == null) {
                            ReviewFlatCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    if (reviewedThisRound > 0) {
                                        Text(
                                            "本轮复习完成，共复习 $reviewedThisRound 张。",
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        TextButton(onClick = { reviewedThisRound = 0 }) {
                                            Text("重置计数")
                                        }
                                    } else if (flashcards.isEmpty()) {
                                        Text(
                                            "还没有闪卡。学习过程中 PLENARA 会自动生成，也可以手动添加。",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                    } else {
                                        Text(
                                            "到期闪卡已全部复习完，共 ${flashcards.size} 张闪卡在计划中。",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else {
                            val total = reviewedThisRound + dueCards.size
                            val flipped = flippedCardId == current.id
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier.size(56.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val ringColor = MaterialTheme.colorScheme.reviewColor
                                    val trackColor = MaterialTheme.colorScheme
                                        .reviewColor.copy(alpha = 0.24f)
                                    Canvas(modifier = Modifier.size(56.dp)) {
                                        drawArc(
                                            color = trackColor,
                                            startAngle = -90f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                                        )
                                        drawArc(
                                            brush = Brush.sweepGradient(
                                                listOf(ringColor, ringColor.shiftHue(-36f), ringColor),
                                            ),
                                            startAngle = -90f,
                                            sweepAngle = if (total == 0) {
                                                0f
                                            } else {
                                                360f * reviewedThisRound / total
                                            },
                                            useCenter = false,
                                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                                        )
                                    }
                                    Text(
                                        "${reviewedThisRound + 1}/$total",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(Modifier.width(16.dp))
                                Column {
                                    Text(
                                        "第 ${reviewedThisRound + 1} / $total 张",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "先在心里作答，再翻卡评分",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                            Box(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                                // 叠放的卡片层（纯视觉，提示后面还有卡）
                                if (dueCards.size > 2) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .rotate(2.2f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(
                                                MaterialTheme.colorScheme
                                                    .growthColor.copy(alpha = 0.26f),
                                            ),
                                    )
                                }
                                if (dueCards.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .rotate(-1.4f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(
                                                MaterialTheme.colorScheme
                                                    .reviewColor
                                                    .copy(alpha = 0.26f),
                                            ),
                                    )
                                }
                            ReviewFlatCard(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    flippedCardId = if (flipped) null else current.id
                                },
                            ) {
                                Column(modifier = Modifier.padding(24.dp).heightIn(min = 128.dp)) {
                                    current.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                                        Text(
                                            concept,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.reviewColor,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(Modifier.height(12.dp))
                                    }
                                    AnimatedContent(
                                        targetState = flipped,
                                        transitionSpec = {
                                            val ms = when (prefs.motionLevel) {
                                                "off" -> 0
                                                "light" -> 110
                                                else -> 160
                                            }
                                            (fadeIn(tween(ms)) +
                                                expandVertically(tween(ms))) togetherWith
                                                (fadeOut(tween(ms)) +
                                                    shrinkVertically(tween(ms)))
                                        },
                                        label = "cardFlip",
                                    ) { showingBack ->
                                        Text(
                                            if (showingBack) {
                                                current.back
                                            } else {
                                                current.front
                                            },
                                            style = MaterialTheme.typography
                                                .titleLarge,
                                        )
                                    }
                                    Text(
                                        if (flipped) {
                                            "点按卡片回到正面"
                                        } else {
                                            "先在心里作答，再点按卡片看答案"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 16.dp),
                                    )
                                }
                            }
                            }
                            AnimatedVisibility(
                                visible = flipped,
                                enter = fadeIn(tween(120)) +
                                    expandVertically(tween(160)),
                                exit = fadeOut(tween(90)) +
                                    shrinkVertically(tween(130)),
                            ) {
                                val gradeLabels = listOf("忘了", "模糊", "记得", "熟练")
                                val gradeColumns = if (adaptive.widthDp < 420f) 2 else 4
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    gradeLabels.withIndex().chunked(gradeColumns)
                                        .forEach { rowGrades ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                rowGrades.forEach { (grade, label) ->
                                                    // Tonal grade colors: deep on
                                                    // porcelain, luminous on ink.
                                                    val gradeColor = when (grade) {
                                                        0 -> if (darkScheme) {
                                                            Color(0xFFFF8A80)
                                                        } else {
                                                            Color(0xFFB3261E)
                                                        }
                                                        1 -> if (darkScheme) {
                                                            Color(0xFFF5B84C)
                                                        } else {
                                                            Color(0xFF8F5600)
                                                        }
                                                        2 -> if (darkScheme) {
                                                            Color(0xFF6CB2F5)
                                                        } else {
                                                            Color(0xFF155FA8)
                                                        }
                                                        else -> if (darkScheme) {
                                                            Color(0xFF3ECF8E)
                                                        } else {
                                                            Color(0xFF0E6B4A)
                                                        }
                                                    }
                                                    val intervalLabel = remember(
                                                        current.id, grade,
                                                    ) {
                                                        val next = Fsrs.schedule(
                                                            current, grade, now,
                                                        ).nextReviewAt
                                                        val deltaMs = next - now
                                                        when {
                                                            deltaMs < 3_600_000L ->
                                                                "${deltaMs / 60_000} 分钟后"
                                                            deltaMs < 86_400_000L ->
                                                                "约 ${deltaMs / 3_600_000} 小时后"
                                                            else ->
                                                                "约 ${deltaMs / 86_400_000} 天后"
                                                        }
                                                    }
                                                    Button(
                                                        onClick = {
                                                            if (prefs.hapticsEnabled) {
                                                                haptic.performHapticFeedback(
                                                                    HapticFeedbackType
                                                                        .TextHandleMove,
                                                                )
                                                            }
                                                            viewModel.gradeCard(current, grade)
                                                            reviewedThisRound++
                                                            flippedCardId = null
                                                        },
                                                        shape = RoundedCornerShape(16.dp),
                                                        colors = ButtonDefaults
                                                            .buttonColors(
                                                                containerColor = gradeColor
                                                                    .copy(
                                                                        alpha = if (darkScheme) {
                                                                            0.22f
                                                                        } else {
                                                                            0.13f
                                                                        },
                                                                    ),
                                                                contentColor = gradeColor,
                                                            ),
                                                        border = BorderStroke(
                                                            0.8.dp,
                                                            gradeColor.copy(alpha = 0.50f),
                                                        ),
                                                        elevation = ButtonDefaults
                                                            .buttonElevation(
                                                                defaultElevation = 0.dp,
                                                            ),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 64.dp),
                                                    ) {
                                                        Column(
                                                            horizontalAlignment =
                                                                Alignment.CenterHorizontally,
                                                        ) {
                                                            Text(
                                                                label,
                                                                style = MaterialTheme
                                                                    .typography.titleMedium,
                                                                fontWeight =
                                                                    FontWeight.SemiBold,
                                                            )
                                                            Text(
                                                                intervalLabel,
                                                                style = MaterialTheme
                                                                    .typography.labelSmall,
                                                                fontWeight =
                                                                    FontWeight.SemiBold,
                                                                color = gradeColor
                                                                    .copy(alpha = 0.85f),
                                                                modifier = Modifier
                                                                    .padding(top = 2.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                repeat(gradeColumns - rowGrades.size) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                }
                            }
                        }
                    }
                }
                }
            }

            // 全部闪卡（可折叠）
            item(key = "all-cards-title", contentType = "title") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReviewSectionTitle(
                        "全部闪卡（${flashcards.size}）",
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showAllCards = !showAllCards }) {
                        Text(if (showAllCards) "收起" else "展开")
                    }
                }
            }
            if (showAllCards) {
                if (flashcards.isEmpty()) {
                    item(key = "cards-empty", contentType = "empty") {
                        Text(
                            "暂无闪卡。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(
                        allCardsSorted.chunked(gridColumns),
                        key = { row -> "cards-" + row.joinToString("-") { it.id.toString() } },
                        contentType = { "cardRow" },
                    ) { rowCards ->
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowCards.forEach { card ->
                                FlashcardListCard(
                                    card = card,
                                    now = now,
                                    onDelete = { deleteCardTarget = card },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                            repeat(gridColumns - rowCards.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 概念掌握
            item(key = "concepts-title", contentType = "title") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReviewSectionTitle("概念掌握", modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAddConcept = true }) { Text("手动添加") }
                }
            }
            if (concepts.isEmpty()) {
                item(key = "concepts-empty", contentType = "empty") {
                    Text(
                        "还没有追踪中的概念。开始一次学习后，概念会根据你的表现出现在这里。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (dueConcepts.isNotEmpty()) {
                item(key = "due-concepts-title", contentType = "title") {
                    ReviewSectionTitle("到期概念", modifier = Modifier.padding(top = 8.dp))
                }
                items(
                    dueConcepts.chunked(gridColumns),
                    key = { row -> "due-" + row.joinToString("-") { it.name } },
                    contentType = { "conceptRow" },
                ) { rowConcepts ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowConcepts.forEach { concept ->
                            ConceptRow(
                                concept = concept,
                                now = now,
                                evidenceCount = evidenceCounts[concept.name],
                                showReviewActions = true,
                                onRemembered = {
                                    viewModel.reviewConcept(concept, remembered = true)
                                },
                                onForgot = {
                                    viewModel.reviewConcept(concept, remembered = false)
                                },
                                onEdit = { editConceptTarget = concept },
                                onDelete = { deleteConceptTarget = concept },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        repeat(gridColumns - rowConcepts.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (concepts.isNotEmpty()) {
                item(key = "all-concepts-title", contentType = "title") {
                    ReviewSectionTitle("全部概念", modifier = Modifier.padding(top = 8.dp))
                }
                items(
                    conceptsByMastery.chunked(gridColumns),
                    key = { row -> "all-" + row.joinToString("-") { it.name } },
                    contentType = { "conceptRow" },
                ) { rowConcepts ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowConcepts.forEach { concept ->
                            ConceptRow(
                                concept = concept,
                                now = now,
                                evidenceCount = evidenceCounts[concept.name],
                                showReviewActions = false,
                                onRemembered = {},
                                onForgot = {},
                                onEdit = { editConceptTarget = concept },
                                onDelete = { deleteConceptTarget = concept },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        repeat(gridColumns - rowConcepts.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // 学习统计
            item(key = "stats-title", contentType = "title") {
                ReviewSectionTitle("学习统计", modifier = Modifier.padding(top = 8.dp))
            }
            item(key = "stats-card", contentType = "stats") {
                val buckets = remember(concepts) {
                    val counts = IntArray(5)
                    concepts.forEach { concept ->
                        val index = (concept.mastery * 5).toInt().coerceIn(0, 4)
                        counts[index]++
                    }
                    counts.toList()
                }
                val last7 = remember(timestamps) { reviewLast7Days(timestamps) }
                ReviewFlatCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "会话 ${sessions.size} · 消息 ${timestamps.size} · " +
                                "概念 ${concepts.size} · 闪卡 ${flashcards.size}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "平均掌握度 $averageMastery% · 连续学习 $streak 天",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        if (adaptive.isWide && concepts.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                ReviewStatChart(
                                    title = "掌握度分布",
                                    values = buckets,
                                    labels = listOf("0–20%", "20–40%", "40–60%", "60–80%", "80–100%"),
                                    modifier = Modifier.weight(1f),
                                )
                                ReviewStatChart(
                                    title = "最近 7 天活跃度",
                                    values = last7.map { it.second },
                                    labels = last7.map { it.first },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            if (concepts.isNotEmpty()) {
                                ReviewStatChart(
                                    title = "掌握度分布",
                                    values = buckets,
                                    labels = listOf("0–20%", "20–40%", "40–60%", "60–80%", "80–100%"),
                                )
                                Spacer(Modifier.height(16.dp))
                            }
                            ReviewStatChart(
                                title = "最近 7 天活跃度",
                                values = last7.map { it.second },
                                labels = last7.map { it.first },
                            )
                        }
                    }
                }
            }

                        item(key = "review-spacer", contentType = "spacer") {
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
            }
        }

    }
    if (showAddCard) {
        AddCardDialog(
            onDismiss = { showAddCard = false },
            onConfirm = { front, back, concept ->
                viewModel.addCard(front, back, concept)
                showAddCard = false
            },
        )
    }

    if (showAddConcept) {
        ConceptEditDialog(
            title = "添加概念",
            initialName = "",
            nameEditable = true,
            initialMastery = 0.3f,
            initialMisconception = "",
            onDismiss = { showAddConcept = false },
            onConfirm = { name, mastery, misconception ->
                viewModel.saveConcept(name, mastery.toDouble(), misconception)
                showAddConcept = false
            },
        )
    }

    editConceptTarget?.let { concept ->
        ConceptEditDialog(
            title = "编辑概念",
            initialName = concept.name,
            nameEditable = false,
            initialMastery = concept.mastery.toFloat().coerceIn(0f, 1f),
            initialMisconception = concept.misconception ?: "",
            onDismiss = { editConceptTarget = null },
            onConfirm = { name, mastery, misconception ->
                viewModel.saveConcept(name, mastery.toDouble(), misconception)
                editConceptTarget = null
            },
        )
    }

    deleteCardTarget?.let { card ->
        AlertDialog(
            onDismissRequest = { deleteCardTarget = null },
            title = { Text("删除闪卡？") },
            text = {
                Text(
                    "确定要删除这张闪卡吗？" +
                        trashRetentionText(prefs.trashRetentionDays),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCard(card)
                        deleteCardTarget = null
                    },
                ) { Text("移入回收站") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCardTarget = null }) { Text("取消") }
            },
        )
    }

    deleteConceptTarget?.let { concept ->
        AlertDialog(
            onDismissRequest = { deleteConceptTarget = null },
            title = { Text("删除概念？") },
            text = { Text("确定要停止追踪「${concept.name}」吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteConcept(concept)
                        deleteConceptTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConceptTarget = null }) { Text("取消") }
            },
        )
    }
}

/** Flat card: soft elevation, defined hairline border, 20dp radius. */
@Composable
private fun ReviewFlatCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    )
    // outline (not outlineVariant) keeps the edge readable on the
    // porcelain light background without hardening the dark theme.
    val border = BorderStroke(
        0.8.dp,
        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
    )
    val elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(20.dp),
            colors = colors,
            elevation = elevation,
            border = border,
        ) { content() }
    } else {
        Card(
            modifier = modifier,
            shape = RoundedCornerShape(20.dp),
            colors = colors,
            elevation = elevation,
            border = border,
        ) { content() }
    }
}

/** Accent section title matching TelegramSectionHeader, without its indent. */
@Composable
private fun ReviewSectionTitle(text: String, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.reviewColor
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(
                    Brush.linearGradient(listOf(accent, accent.shiftHue(-30f))),
                ),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun FlashcardListCard(
    card: FlashcardEntity,
    now: Long,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ReviewFlatCard(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatAvatar(
                    name = card.concept?.takeIf { it.isNotBlank() } ?: card.front,
                    size = 40.dp,
                )
                Text(
                    card.front,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                card.back,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val conceptText = card.concept
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "$it · " } ?: ""
                Text(
                    conceptText + if (card.nextReviewAt <= now) {
                        "已到期"
                    } else {
                        "下次复习 ${reviewDateText(card.nextReviewAt)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConceptRow(
    concept: ConceptEntity,
    now: Long,
    evidenceCount: ConceptEvidenceCount? = null,
    showReviewActions: Boolean,
    onRemembered: () -> Unit,
    onForgot: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ReviewFlatCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatAvatar(name = concept.name, size = 44.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        concept.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when {
                            concept.nextReviewAt <= 0L -> "下次复习：未安排"
                            concept.nextReviewAt <= now -> "下次复习：已到期"
                            else -> "下次复习：${reviewDateText(concept.nextReviewAt)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        "${(concept.mastery * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
            PProgressBar(
                progress = concept.mastery.toFloat().coerceIn(0f, 1f),
                height = 8.dp,
            )
            Text(
                MasteryCalibrator.evidenceSummaryText(
                    evidenceCount?.count ?: 0,
                    evidenceCount?.lastAt ?: 0L,
                    now,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            concept.misconception?.takeIf { it.isNotBlank() }?.let { misconception ->
                Text(
                    "易错点：$misconception",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showReviewActions) {
                    OutlinedButton(
                        onClick = onForgot,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("忘了") }
                    OutlinedButton(
                        onClick = onRemembered,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("记得") }
                }
                TextButton(onClick = onEdit) { Text("编辑") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
private fun ReviewStatChart(
    title: String,
    values: List<Int>,
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        ReviewBars(values)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            labels.forEach { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AddCardDialog(
    onDismiss: () -> Unit,
    onConfirm: (front: String, back: String, concept: String?) -> Unit,
) {
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }
    var concept by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加闪卡") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = front,
                    onValueChange = { front = it },
                    label = { Text("正面（问题）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = back,
                    onValueChange = { back = it },
                    label = { Text("背面（答案）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = concept,
                    onValueChange = { concept = it },
                    label = { Text("所属概念（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        front.trim(),
                        back.trim(),
                        concept.trim().ifBlank { null },
                    )
                },
                enabled = front.isNotBlank() && back.isNotBlank(),
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ConceptEditDialog(
    title: String,
    initialName: String,
    nameEditable: Boolean,
    initialMastery: Float,
    initialMisconception: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, mastery: Float, misconception: String?) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var mastery by remember { mutableStateOf(initialMastery) }
    var misconception by remember { mutableStateOf(initialMisconception) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("概念名称") },
                    singleLine = true,
                    enabled = nameEditable,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "掌握度 ${(mastery * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = mastery,
                    onValueChange = { mastery = it },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = misconception,
                    onValueChange = { misconception = it },
                    label = { Text("易错点（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        name.trim(),
                        mastery,
                        misconception.trim().ifBlank { null },
                    )
                },
                enabled = name.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ReviewBars(values: List<Int>) {
    val barColor = MaterialTheme.colorScheme.primary
    val barColor2 = MaterialTheme.colorScheme.tertiary
    val baseline = MaterialTheme.colorScheme.outlineVariant
    val maxValue = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
        if (values.isEmpty()) return@Canvas
        drawLine(
            color = baseline,
            start = Offset(0f, size.height - 1.dp.toPx()),
            end = Offset(size.width, size.height - 1.dp.toPx()),
            strokeWidth = 1.4.dp.toPx(),
        )
        val slot = size.width / values.size
        val barWidth = slot * 0.55f
        values.forEachIndexed { index, value ->
            val barHeight = size.height * value / maxValue
            val visibleHeight = maxOf(barHeight, 4.dp.toPx())
            drawRoundRect(
                brush = if (value == 0) {
                    Brush.verticalGradient(
                        listOf(
                            baseline.copy(alpha = 0.55f),
                            baseline.copy(alpha = 0.55f),
                        ),
                    )
                } else {
                    Brush.verticalGradient(listOf(barColor2, barColor))
                },
                topLeft = Offset(
                    x = slot * index + (slot - barWidth) / 2f,
                    y = size.height - visibleHeight,
                ),
                size = Size(barWidth, visibleHeight),
                cornerRadius = androidx.compose.ui.geometry
                    .CornerRadius(5.dp.toPx()),
            )
        }
    }
}

private fun reviewDateText(timestamp: Long): String {
    return SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(timestamp))
}

private fun reviewDayStart(timestamp: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = timestamp
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun reviewStreakDays(timestamps: List<Long>): Int {
    if (timestamps.isEmpty()) return 0
    val days = timestamps.map { reviewDayStart(it) }.toSet()
    val cursor = Calendar.getInstance()
    cursor.timeInMillis = reviewDayStart(System.currentTimeMillis())
    if (cursor.timeInMillis !in days) {
        cursor.add(Calendar.DAY_OF_YEAR, -1)
        if (cursor.timeInMillis !in days) return 0
    }
    var streak = 0
    while (cursor.timeInMillis in days) {
        streak++
        cursor.add(Calendar.DAY_OF_YEAR, -1)
    }
    return streak
}

private fun reviewLast7Days(timestamps: List<Long>): List<Pair<String, Int>> {
    val countsByDay = timestamps.groupingBy { reviewDayStart(it) }.eachCount()
    val labelFormat = SimpleDateFormat("E", Locale.CHINA)
    val result = mutableListOf<Pair<String, Int>>()
    val cursor = Calendar.getInstance()
    cursor.timeInMillis = reviewDayStart(System.currentTimeMillis())
    cursor.add(Calendar.DAY_OF_YEAR, -6)
    repeat(7) {
        val dayStart = cursor.timeInMillis
        result += labelFormat.format(Date(dayStart)) to (countsByDay[dayStart] ?: 0)
        cursor.add(Calendar.DAY_OF_YEAR, 1)
    }
    return result
}

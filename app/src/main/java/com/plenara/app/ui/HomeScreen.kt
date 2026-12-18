package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.DiagnosisModes
import com.plenara.app.agent.Growth
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.agent.WeeklyReportData
import com.plenara.app.agent.WrongConquest
import com.plenara.app.data.GoalEntity
import com.plenara.app.data.WrongAnswerEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: PlenaraViewModel,
    onOpenSession: (Long?) -> Unit,
    onStartReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit = {},
    onOpenSessionTab: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** v0.11.0 学习闭环入口接线（总协调注入，缺省为无操作/空）。 */
    onStartDiagnosis: (String) -> Unit = {},
    diagnosisLastSummary: String? = null,
    weeklyReport: WeeklyReportData? = null,
    weeklyMondayHint: Boolean = false,
    onOpenWeeklyReport: () -> Unit = {},
    onGenerateWeeklyReport: () -> Unit = {},
    onStartVariantQueue: (List<WrongAnswerEntity>) -> Unit = {},
) {
    val sessions by viewModel.sessions.collectAsState()
    val concepts by viewModel.concepts.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val timestamps by viewModel.messageTimestamps.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val goals by viewModel.goals.collectAsState()
    val goalTasks by viewModel.goalTasks.collectAsState()
    val sources by viewModel.sources.collectAsState()
    val wrongAnswers by viewModel.wrongAnswers.collectAsState()
    val usageRows by viewModel.usageRows.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val growth by viewModel.growth.collectAsState()
    EnsureDefaultConfig(viewModel)
    var showSetupWizard by remember { mutableStateOf(false) }
    val adaptive = LocalAdaptive.current
    val bottomBarInset = LocalBottomBarInset.current

    var showNewGoal by remember { mutableStateOf(false) }
    var showAddTask by remember { mutableStateOf(false) }
    var deleteGoalTarget by remember { mutableStateOf<GoalEntity?>(null) }

    val todayKey = remember { Growth.todayKey() }
    val activeGoals = remember(goals) { goals.filter { !it.archived } }
    val goalTitleById = remember(goals) { goals.associate { it.id to it.title } }
    val todayTasks = remember(goalTasks, todayKey) {
        goalTasks
            .filter { it.dateKey == todayKey || (it.dateKey < todayKey && !it.done) }
            .sortedWith(compareBy({ it.done }, { it.dateKey }, { it.createdAt }))
    }
    val unmasteredWrong = wrongAnswers.count { !it.mastered }
    // 键盘稳定性：诊断主题输入状态 hoist 到 LazyColumn 之外，
    // onValueChange 只改本地状态，不写偏好、不回流覆盖编辑态。
    var diagnosisTopic by rememberSaveable { mutableStateOf("") }
    val variantQueue = remember(wrongAnswers) {
        WrongConquest.todayQueue(wrongAnswers, System.currentTimeMillis())
    }
    val dueRetestCount = remember(wrongAnswers) {
        WrongConquest.stats(wrongAnswers, System.currentTimeMillis()).dueRetest
    }

    val now = remember(sessions, concepts, flashcards) { System.currentTimeMillis() }
    val dueCards = flashcards.count { it.nextReviewAt <= now }
    val dueConcepts = concepts.count { it.nextReviewAt in 1..now }
    val dueTotal = dueCards + dueConcepts
    val streak = remember(timestamps) { homeStreakDays(timestamps) }
    val averageMastery = if (concepts.isEmpty()) {
        0
    } else {
        (concepts.sumOf { it.mastery } / concepts.size * 100).toInt()
    }
    val buckets = remember(concepts) {
        val counts = IntArray(5)
        concepts.forEach { concept ->
            val index = (concept.mastery * 5).toInt().coerceIn(0, 4)
            counts[index]++
        }
        counts.toList()
    }
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "早上好"
            in 12..17 -> "下午好"
            else -> "晚上好"
        }
    }
    val dateLine = remember {
        SimpleDateFormat("yyyy年M月d日 EEEE", Locale.CHINA).format(Date())
    }
    val recent = remember(sessions) {
        sessions.sortedByDescending { it.updatedAt }.take(5)
    }
    val lastSession = sessions.maxByOrNull { it.updatedAt }

    AdaptiveCenter(maxWidth = 980.dp, modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                PlenaraEntrance(index = 0, motionLevel = prefs.motionLevel) {
                    val scheme = MaterialTheme.colorScheme
                    val level = Growth.levelForXp(growth.xp).coerceAtLeast(1)
                    val levelStart = Growth.xpForLevel(level)
                    val levelNext = Growth.xpForLevel(level + 1)
                    val levelProgress = if (levelNext > levelStart) {
                        (growth.xp - levelStart).toFloat() /
                            (levelNext - levelStart)
                    } else {
                        1f
                    }.coerceIn(0f, 1f)
                    val tasksDone = todayTasks.count { it.done }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (adaptive.shortHeight) 8.dp else 16.dp)
                            .shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(26.dp),
                                clip = false,
                                ambientColor = scheme.primary.copy(alpha = 0.22f),
                                spotColor = scheme.primary.copy(alpha = 0.38f),
                            )
                            .clip(RoundedCornerShape(26.dp))
                            .background(rememberHeroBrush())
                            .border(
                                0.8.dp,
                                Color.White.copy(alpha = 0.24f),
                                RoundedCornerShape(26.dp),
                            ),
                    ) {
                        HomeHeroDecor()
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 20.dp, vertical = 20.dp,
                            ),
                        ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    greeting,
                                    style = if (adaptive.shortHeight) {
                                        MaterialTheme.typography.titleLarge
                                    } else {
                                        MaterialTheme.typography.headlineMedium
                                    },
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                                Text(
                                    dateLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Row(
                                    modifier = Modifier
                                        .padding(top = 12.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White.copy(alpha = 0.20f))
                                        .border(
                                            0.7.dp,
                                            Color.White.copy(alpha = 0.38f),
                                            RoundedCornerShape(999.dp),
                                        )
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PIcon(
                                        kind = PIconKind.Flame,
                                        color = Color(0xFFFFB25E),
                                        size = 18.dp,
                                    )
                                    Text(
                                        "连续学习 $streak 天",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                    if (growth.freezeCount > 0) {
                                        Text(
                                            "· 补签卡 ${growth.freezeCount}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.88f),
                                        )
                                    }
                                }
                            }
                            // 等级环：粗环 + 发光层 + 端点，0 进度也有存在感
                            Box(
                                modifier = Modifier.size(84.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                val ringGlow = Color.White.copy(alpha = 0.20f)
                                val ringTrack = Color.White.copy(alpha = 0.36f)
                                Canvas(modifier = Modifier.size(84.dp)) {
                                    val stroke = 9.dp.toPx()
                                    val inset = stroke / 2f + 3.dp.toPx()
                                    val arcSize = Size(
                                        size.width - inset * 2,
                                        size.height - inset * 2,
                                    )
                                    val arcTopLeft = Offset(inset, inset)
                                    drawArc(
                                        color = ringGlow,
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = arcTopLeft,
                                        size = arcSize,
                                        style = Stroke(width = stroke + 7.dp.toPx()),
                                    )
                                    drawArc(
                                        color = ringTrack,
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = arcTopLeft,
                                        size = arcSize,
                                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    )
                                    if (levelProgress > 0f) {
                                        drawArc(
                                            brush = Brush.sweepGradient(
                                                listOf(
                                                    Color.White,
                                                    Color(0xFFFFD98A),
                                                    Color.White,
                                                ),
                                            ),
                                            startAngle = -90f,
                                            sweepAngle = 360f * levelProgress,
                                            useCenter = false,
                                            topLeft = arcTopLeft,
                                            size = arcSize,
                                            style = Stroke(
                                                width = stroke, cap = StrokeCap.Round,
                                            ),
                                        )
                                    }
                                    val endAngle = Math.toRadians(
                                        (-90f + 360f * levelProgress).toDouble(),
                                    )
                                    val radius = arcSize.width / 2f
                                    val endCenter = Offset(
                                        x = size.width / 2f +
                                            (cos(endAngle) * radius).toFloat(),
                                        y = size.height / 2f +
                                            (sin(endAngle) * radius).toFloat(),
                                    )
                                    drawCircle(
                                        color = Color.White,
                                        radius = 5.5.dp.toPx(),
                                        center = endCenter,
                                    )
                                    drawCircle(
                                        color = Color(0xFFFFB25E),
                                        radius = 3.dp.toPx(),
                                        center = endCenter,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "Lv.$level",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                    Text(
                                        "${growth.xp} XP",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White.copy(alpha = 0.90f),
                                    )
                                }
                            }
                        }
                        // 今日目标进度
                        Text(
                            if (todayTasks.isEmpty()) {
                                "今日目标：还没有任务，定个目标开始吧"
                            } else {
                                "今日目标：已完成 $tasksDone / ${todayTasks.size}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.padding(top = 16.dp),
                        )
                        PProgressBar(
                            progress = if (todayTasks.isEmpty()) {
                                0f
                            } else {
                                tasksDone.toFloat() / todayTasks.size
                            },
                            height = 8.dp,
                            color = Color(0xFFFFD98A),
                            trackColor = Color.White.copy(alpha = 0.32f),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        }
                    }
                }
            }

            // 主 CTA：继续上次 / 开始新学习；没填密钥时先引导填密钥。
            item {
                PlenaraEntrance(index = 0, motionLevel = prefs.motionLevel) {
                    HomeFlatCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            if (!settings.isConfigured) {
                                Text(
                                    "先填入 API 密钥，就可以开始学习",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "PLENARA 使用你自己的模型接口，三步就能配好：" +
                                        "选服务商、粘贴密钥、测试连接。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Button(
                                    onClick = { showSetupWizard = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .padding(top = 16.dp),
                                ) { Text("填入 API 密钥开始") }
                            } else if (lastSession != null) {
                                Text(
                                    "继续上次学习",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    lastSession.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Row(
                                    modifier = Modifier.padding(top = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onOpenSession(lastSession.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 52.dp),
                                    ) { Text("继续学习") }
                                    OutlinedButton(
                                        onClick = { onOpenSession(null) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 52.dp),
                                    ) { Text("开始新学习") }
                                }
                            } else {
                                Text(
                                    "开始你的第一次学习",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "说出一个目标、贴一道题，或点下面的主题直接开始。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Button(
                                    onClick = { onOpenSession(null) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .padding(top = 16.dp),
                                ) { Text("开始新学习") }
                            }
                            // 一键主题：点一下直接开新会话并发出第一句。
                            val topicAccents = rememberSectionAccents(6)
                            FlowRow(
                                modifier = Modifier.padding(top = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                homeTopicSuggestions.forEachIndexed { topicIndex, topic ->
                                    val chipColor = topicAccents[topicIndex % 6]
                                    val chipInteraction = remember {
                                        androidx.compose.foundation.interaction
                                            .MutableInteractionSource()
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(chipColor.copy(alpha = 0.16f))
                                            .border(
                                                0.8.dp,
                                                chipColor.copy(alpha = 0.50f),
                                                RoundedCornerShape(999.dp),
                                            )
                                            .pressScale(
                                                chipInteraction, pressedScale = 0.95f,
                                            )
                                            .clickable(
                                                interactionSource = chipInteraction,
                                                indication = null,
                                            ) {
                                                if (settings.isConfigured) {
                                                    viewModel.newSession()
                                                    viewModel.send(
                                                        "我想学习「$topic」。" +
                                                            "请先用一两个问题诊断我的基础，" +
                                                            "再带我一步步学透。",
                                                    )
                                                    onOpenSessionTab()
                                                } else {
                                                    showSetupWizard = true
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(androidx.compose.foundation.shape.CircleShape)
                                                .background(chipColor),
                                        )
                                        Text(
                                            topic,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                PlenaraEntrance(index = 1, motionLevel = prefs.motionLevel) {
                    GrowthCard(viewModel = viewModel, modifier = Modifier.fillMaxWidth())
                }
            }

            // 快捷入口：资料库 / 错题本 / 开始复习 / 新建学习，列数随宽度变化
            item {
                val quickEntries = listOf(
                    HomeQuickEntry(
                        title = "资料库",
                        subtitle = if (sources.isEmpty()) {
                            "导入资料，学习时引用"
                        } else {
                            "共 ${sources.size} 份资料"
                        },
                        icon = PIconKind.Sources,
                        color = MaterialTheme.colorScheme.sourcesColor,
                        alert = false,
                        onClick = onOpenSources,
                    ),
                    HomeQuickEntry(
                        title = "错题本",
                        subtitle = when {
                            unmasteredWrong > 0 -> "待攻克 $unmasteredWrong 道"
                            wrongAnswers.isNotEmpty() -> "全部已掌握"
                            else -> "暂无错题"
                        },
                        icon = PIconKind.WrongMark,
                        color = MaterialTheme.colorScheme.wrongColor,
                        alert = unmasteredWrong > 0,
                        onClick = onStartReview,
                    ),
                    HomeQuickEntry(
                        title = "开始复习",
                        subtitle = if (dueTotal > 0) {
                            "$dueTotal 项已到期"
                        } else {
                            "暂无到期内容"
                        },
                        icon = PIconKind.Repeat,
                        color = MaterialTheme.colorScheme.reviewColor,
                        alert = false,
                        onClick = onStartReview,
                    ),
                    HomeQuickEntry(
                        title = "新建学习",
                        subtitle = "开启一次新的学习",
                        icon = PIconKind.Learn,
                        color = MaterialTheme.colorScheme.growthColor,
                        alert = false,
                        onClick = { onOpenSession(null) },
                    ),
                )
                val quickColumns = maxOf(2, adaptive.gridColumns).coerceAtMost(4)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    quickEntries.chunked(quickColumns).forEach { rowEntries ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowEntries.forEachIndexed { entryIndex, entry ->
                                PlenaraEntrance(
                                    index = 2 + entryIndex,
                                    motionLevel = prefs.motionLevel,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    HomeQuickEntryCard(
                                        entry,
                                        motionLevel = prefs.motionLevel,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            repeat(quickColumns - rowEntries.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 学习闭环入口：先测测我 / 今日变式队列 / 学习周报。
            // 含输入框的 item 用稳定 key 且恒存在（关闭模式仅禁用），
            // 避免条件分支增删含焦点 item 导致键盘反复弹出。
            item(key = "diagnosis-entry", contentType = "diagnosisEntry") {
                DiagnosisEntryCard(
                    topic = diagnosisTopic,
                    onTopicChange = { diagnosisTopic = it },
                    onStart = onStartDiagnosis,
                    modeLabel = DiagnosisModes.label(prefs.diagnosisMode),
                    lastResultSummary = diagnosisLastSummary,
                    enabled = prefs.diagnosisMode != DiagnosisModes.OFF,
                )
            }
            item(key = "variant-queue-entry", contentType = "variantQueue") {
                VariantQueueEntryCard(
                    queue = variantQueue,
                    dueRetestCount = dueRetestCount,
                    onStart = { onStartVariantQueue(variantQueue) },
                )
            }
            item(key = "weekly-report-entry", contentType = "weeklyReport") {
                WeeklyReportCard(
                    report = weeklyReport,
                    mondayHint = weeklyMondayHint,
                    onOpen = onOpenWeeklyReport,
                    onGenerate = onGenerateWeeklyReport,
                )
            }

            if (dueTotal > 0) {
                item {
                    PlenaraEntrance(index = 2, motionLevel = prefs.motionLevel) {
                        HomeFlatCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .plenaraPressScaleClickable(
                                    prefs.motionLevel,
                                    onClick = onStartReview,
                                ),
                            containerColor = MaterialTheme.colorScheme
                                .reviewColor.copy(alpha = 0.14f),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PIconChip(
                                    kind = PIconKind.Repeat,
                                    color = MaterialTheme.colorScheme.reviewColor,
                                    size = 40.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "有 $dueTotal 项到期复习",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "闪卡 $dueCards 张 · 概念 $dueConcepts 个，" +
                                            "趁记忆还热乎过一遍",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                                Text(
                                    "开始复习 ›",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            // 今日任务
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeSectionTitle("今日任务", modifier = Modifier.weight(1f))
                    if (activeGoals.isNotEmpty()) {
                        TextButton(onClick = { showAddTask = true }) { Text("添加任务") }
                    }
                }
            }
            if (todayTasks.isEmpty()) {
                item {
                    HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (activeGoals.isEmpty()) {
                                "还没有学习目标。先在下方新建一个目标，再让 AI 帮你排计划。"
                            } else {
                                "今天没有待办任务，享受一下轻松的时光，或添加一个新任务。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(todayTasks, key = { "task-" + it.id }) { task ->
                    val overdue = task.dateKey < todayKey && !task.done
                    HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = task.done,
                                onCheckedChange = { viewModel.toggleGoalTask(task) },
                            )
                            Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
                                Text(
                                    task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textDecoration = if (task.done) {
                                        TextDecoration.LineThrough
                                    } else {
                                        null
                                    },
                                    color = if (task.done) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                val goalTitle = goalTitleById[task.goalId]
                                val subText = listOfNotNull(
                                    goalTitle,
                                    if (overdue) "逾期" else null,
                                ).joinToString(" · ")
                                if (subText.isNotEmpty()) {
                                    Text(
                                        subText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (overdue) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                            TextButton(onClick = { viewModel.deleteGoalTask(task) }) {
                                Text("删除")
                            }
                        }
                    }
                }
            }

            // 学习目标
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeSectionTitle("学习目标", modifier = Modifier.weight(1f))
                    TextButton(onClick = { showNewGoal = true }) { Text("新建目标") }
                }
            }
            if (activeGoals.isEmpty()) {
                item {
                    HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "定一个目标，PLENARA 会帮你拆成每天的任务。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = { showNewGoal = true },
                                modifier = Modifier.padding(top = 16.dp),
                            ) { Text("新建目标") }
                        }
                    }
                }
            } else {
                items(activeGoals, key = { "goal-" + it.id }) { goal ->
                    val tasksOfGoal = goalTasks.filter { it.goalId == goal.id }
                    val doneCount = tasksOfGoal.count { it.done }
                    HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(goal.title, style = MaterialTheme.typography.titleMedium)
                            val metaParts = mutableListOf<String>()
                            if (goal.deadlineAt > 0) {
                                val daysLeft = ((goal.deadlineAt - now) / 86_400_000L).toInt()
                                metaParts += when {
                                    daysLeft > 0 -> "还剩 $daysLeft 天"
                                    daysLeft == 0 -> "今天到期"
                                    else -> "已过期 ${-daysLeft} 天"
                                }
                            }
                            metaParts += "每天 ${goal.dailyMinutes} 分钟"
                            if (tasksOfGoal.isNotEmpty()) {
                                metaParts += "任务 $doneCount/${tasksOfGoal.size}"
                            }
                            Text(
                                metaParts.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            if (tasksOfGoal.isNotEmpty()) {
                                PProgressBar(
                                    progress = doneCount.toFloat() / tasksOfGoal.size,
                                    height = 8.dp,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.generateGoalPlan(goal)
                                        onOpenSessionTab()
                                    },
                                ) { Text("AI 排计划") }
                                OutlinedButton(
                                    onClick = { viewModel.archiveGoal(goal) },
                                ) { Text("归档") }
                                TextButton(onClick = { deleteGoalTarget = goal }) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }

            item {
                PlenaraEntrance(index = 3, motionLevel = prefs.motionLevel) {
                    val last7 = remember(timestamps) {
                        val today = homeDayStart(System.currentTimeMillis())
                        (6 downTo 0).map { daysAgo ->
                            val day = today - daysAgo * 86_400_000L
                            timestamps.count { homeDayStart(it) == day }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 7 天活跃迷你柱状图
                        HomeFlatCard(modifier = Modifier.weight(1.2f)) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "近 7 天活跃",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val barColor = MaterialTheme.colorScheme.primary
                                val barColor2 = MaterialTheme.colorScheme.tertiary
                                val maxCount = (last7.maxOrNull() ?: 0)
                                    .coerceAtLeast(1)
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .padding(top = 8.dp),
                                ) {
                                    val slot = size.width / last7.size
                                    val barWidth = slot * 0.55f
                                    last7.forEachIndexed { index, count ->
                                        val barHeight = if (count == 0) {
                                            3.dp.toPx()
                                        } else {
                                            size.height * count / maxCount
                                        }
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                listOf(
                                                    barColor2.copy(
                                                        alpha = if (index == last7.lastIndex) 1f else 0.78f,
                                                    ),
                                                    barColor.copy(
                                                        alpha = if (index == last7.lastIndex) 1f else 0.78f,
                                                    ),
                                                ),
                                            ),
                                            topLeft = Offset(
                                                x = slot * index +
                                                    (slot - barWidth) / 2f,
                                                y = size.height - barHeight,
                                            ),
                                            size = Size(barWidth, barHeight),
                                            cornerRadius = androidx.compose.ui.geometry
                                                .CornerRadius(3.dp.toPx()),
                                        )
                                    }
                                }
                                Text(
                                    "连续 $streak 天 · 今日 ${last7.lastOrNull() ?: 0} 条消息",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                        // 掌握度甜甜圈
                        HomeFlatCard(modifier = Modifier.weight(1f)) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier.size(56.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val ringColor = MaterialTheme.colorScheme.growthColor
                                    val trackColor = MaterialTheme.colorScheme
                                        .growthColor.copy(alpha = 0.24f)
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
                                            sweepAngle = 360f * averageMastery / 100f,
                                            useCenter = false,
                                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                                        )
                                    }
                                    Text(
                                        "$averageMastery%",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    "平均掌握 · ${concepts.size} 个概念",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                        // 到期复习
                        HomeFlatCard(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .plenaraPressScaleClickable(
                                    prefs.motionLevel,
                                    onClick = onStartReview,
                                ),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "$dueTotal",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (dueTotal > 0) {
                                        MaterialTheme.colorScheme.reviewColor
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    "今日到期复习",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Text(
                                    if (dueTotal > 0) "点按开始 ›" else "全部已完成",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.reviewColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (recent.isNotEmpty()) {
                item { HomeSectionTitle("最近会话", modifier = Modifier.padding(top = 8.dp)) }
                item {
                    HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            recent.forEachIndexed { index, session ->
                                val modeName = SystemPrompt.MODES
                                    .firstOrNull { it.id == session.mode }?.name ?: session.mode
                                val dateText = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                                    .format(Date(session.updatedAt))
                                TelegramListRow(
                                    title = session.title,
                                    subtitle = modeName,
                                    time = dateText,
                                    badge = if (session.pinned) "置顶" else null,
                                    onClick = { onOpenSession(session.id) },
                                )
                                if (index < recent.lastIndex) {
                                    HairlineDivider(indent = 70.dp)
                                }
                            }
                        }
                    }
                }
            }

            item {
                HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        HomeSectionTitle("掌握度概览")
                        if (concepts.isEmpty()) {
                            Text(
                                "还没有追踪中的概念。开始一次学习后，PLENARA 会根据你的表现记录掌握度。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else {
                            Text(
                                "共 ${concepts.size} 个概念，平均掌握 $averageMastery%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            MasteryBars(buckets)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                listOf("0–20%", "20–40%", "40–60%", "60–80%", "80–100%").forEach {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (usageRows.isNotEmpty()) {
                item {
                    HomeFlatCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            HomeSectionTitle("模型用量")
                            val dayStart = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, 0)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }.timeInMillis
                            val todayRows = usageRows.filter {
                                it.createdAt >= dayStart
                            }
                            val hitRate = DeepSeek.cacheHitRate(
                                usageRows.sumOf { it.cacheHitTokens },
                                usageRows.sumOf { it.cacheMissTokens },
                            )
                            Text(
                                "今日：输入 " + DeepSeek.formatTokens(
                                    todayRows.sumOf { it.promptTokens },
                                ) + " · 输出 " + DeepSeek.formatTokens(
                                    todayRows.sumOf { it.completionTokens },
                                ) + " tokens",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Text(
                                "累计：输入 " + DeepSeek.formatTokens(
                                    usageRows.sumOf { it.promptTokens },
                                ) + " · 输出 " + DeepSeek.formatTokens(
                                    usageRows.sumOf { it.completionTokens },
                                ) + "（思考 " + DeepSeek.formatTokens(
                                    usageRows.sumOf { it.reasoningTokens },
                                ) + "）tokens" +
                                    (hitRate?.let { " · 缓存命中 $it" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                "缓存命中越多越省钱；费用以服务商账单为准。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp + bottomBarInset)) }
        }

    }
    if (showSetupWizard) {
        SetupWizardSheet(
            viewModel = viewModel,
            onDismiss = { showSetupWizard = false },
        )
    }
    if (showNewGoal) {
        NewGoalDialog(
            onDismiss = { showNewGoal = false },
            onConfirm = { title, deadlineDays, dailyMinutes ->
                val deadlineAt = if (deadlineDays > 0) {
                    System.currentTimeMillis() + deadlineDays * 86_400_000L
                } else {
                    0L
                }
                viewModel.addGoal(title, deadlineAt, dailyMinutes)
                showNewGoal = false
            },
        )
    }

    if (showAddTask && activeGoals.isNotEmpty()) {
        AddGoalTaskDialog(
            goals = activeGoals,
            onDismiss = { showAddTask = false },
            onConfirm = { goalId, title ->
                viewModel.addGoalTask(goalId, title, todayKey)
                showAddTask = false
            },
        )
    }

    deleteGoalTarget?.let { goal ->
        AlertDialog(
            onDismissRequest = { deleteGoalTarget = null },
            title = { Text("删除目标？") },
            text = {
                Text("确定要删除「${goal.title}」吗？该目标下的任务也会一并删除，此操作无法撤销。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteGoal(goal)
                        deleteGoalTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteGoalTarget = null }) { Text("取消") }
            },
        )
    }
}

/** One-tap starter topics on the home primary CTA card. */
private val homeTopicSuggestions = listOf(
    "傅里叶变换",
    "英语四级备考",
    "从零学 Python",
    "量子纠缠",
    "微积分入门",
    "光合作用",
)

@Composable
private fun NewGoalDialog(
    onDismiss: () -> Unit,
    onConfirm: (title: String, deadlineDays: Int, dailyMinutes: Int) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf(20f) }
    var deadlineDaysText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建目标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("目标名称") },
                    placeholder = { Text("例如：30 天拿下微积分") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "每天投入 ${minutes.toInt()} 分钟",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = minutes,
                    onValueChange = { minutes = it },
                    valueRange = 5f..120f,
                    steps = 22,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = deadlineDaysText,
                    onValueChange = { input ->
                        deadlineDaysText = input.filter { it.isDigit() }.take(4)
                    },
                    label = { Text("期限（天，0 或留空 = 无期限）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        title.trim(),
                        deadlineDaysText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        minutes.toInt(),
                    )
                },
                enabled = title.isNotBlank(),
            ) { Text("创建") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun AddGoalTaskDialog(
    goals: List<GoalEntity>,
    onDismiss: () -> Unit,
    onConfirm: (goalId: Long, title: String) -> Unit,
) {
    var selectedGoalId by remember(goals) { mutableStateOf(goals.firstOrNull()?.id ?: 0L) }
    var title by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加今日任务") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("所属目标", style = MaterialTheme.typography.bodyMedium)
                goals.forEach { goal ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedGoalId = goal.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedGoalId == goal.id,
                            onClick = { selectedGoalId = goal.id },
                        )
                        Text(
                            goal.title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("任务内容") },
                    placeholder = { Text("例如：复习极限的定义并做 5 道题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selectedGoalId, title.trim()) },
                enabled = title.isNotBlank() && selectedGoalId != 0L,
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** Flat card: soft elevation, defined hairline border, 20dp radius. */
@Composable
private fun HomeFlatCard(
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = CardDefaults.cardColors(
        containerColor = containerColor ?: scheme.surfaceContainerLow,
    )
    // outline (not outlineVariant) keeps the edge readable on the
    // porcelain light background without hardening the dark theme.
    val border = BorderStroke(
        0.8.dp,
        scheme.outline.copy(alpha = 0.55f),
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
private fun HomeSectionTitle(text: String, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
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

/** Original hero decoration: orbit rings, stars and a soft wave. */
@Composable
private fun HomeHeroDecor() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val ringColor = Color.White.copy(alpha = 0.13f)
        val center = Offset(size.width * 0.92f, size.height * 0.08f)
        listOf(46.dp, 78.dp, 112.dp).forEach { radius ->
            drawCircle(
                color = ringColor,
                radius = radius.toPx(),
                center = center,
                style = Stroke(width = 1.4.dp.toPx()),
            )
        }
        drawCircle(
            color = Color(0xFFFFD98A).copy(alpha = 0.85f),
            radius = 3.5.dp.toPx(),
            center = Offset(size.width * 0.70f, size.height * 0.20f),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.65f),
            radius = 2.4.dp.toPx(),
            center = Offset(size.width * 0.56f, size.height * 0.12f),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.45f),
            radius = 2.dp.toPx(),
            center = Offset(size.width * 0.82f, size.height * 0.52f),
        )
        // Soft wave along the bottom edge.
        val wave = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, size.height * 0.94f)
            quadraticBezierTo(
                size.width * 0.28f, size.height * 0.80f,
                size.width * 0.55f, size.height * 0.94f,
            )
            quadraticBezierTo(
                size.width * 0.80f, size.height * 1.06f,
                size.width, size.height * 0.90f,
            )
        }
        drawPath(
            path = wave,
            color = Color.White.copy(alpha = 0.16f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private data class HomeQuickEntry(
    val title: String,
    val subtitle: String,
    val icon: PIconKind,
    val color: Color,
    val alert: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun HomeQuickEntryCard(
    entry: HomeQuickEntry,
    motionLevel: String = "standard",
    modifier: Modifier = Modifier,
) {
    HomeFlatCard(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .plenaraPressScaleClickable(motionLevel, onClick = entry.onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(entry.color, entry.color.shiftHue(-32f)),
                    ),
                ),
        )
        Column(modifier = Modifier.padding(16.dp)) {
            PIconChip(kind = entry.icon, color = entry.color, size = 40.dp)
            Text(
                entry.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                entry.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.alert) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    HomeFlatCard(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun MasteryBars(buckets: List<Int>) {
    val barColor = MaterialTheme.colorScheme.primary
    val barColor2 = MaterialTheme.colorScheme.tertiary
    val baseline = MaterialTheme.colorScheme.outlineVariant
    val maxCount = (buckets.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
        drawLine(
            color = baseline,
            start = Offset(0f, size.height - 1.dp.toPx()),
            end = Offset(size.width, size.height - 1.dp.toPx()),
            strokeWidth = 1.4.dp.toPx(),
        )
        val slot = size.width / buckets.size
        val barWidth = slot * 0.55f
        buckets.forEachIndexed { index, count ->
            val barHeight = size.height * count / maxCount
            val visibleHeight = maxOf(barHeight, 4.dp.toPx())
            drawRoundRect(
                brush = if (count == 0) {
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
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
            )
        }
    }
}

private fun homeDayStart(timestamp: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = timestamp
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun homeStreakDays(timestamps: List<Long>): Int {
    if (timestamps.isEmpty()) return 0
    val days = timestamps.map { homeDayStart(it) }.toSet()
    val cursor = Calendar.getInstance()
    cursor.timeInMillis = homeDayStart(System.currentTimeMillis())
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

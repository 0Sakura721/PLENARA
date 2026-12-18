package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.Growth
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.GoalEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: PlenaraViewModel,
    onOpenSession: (Long?) -> Unit,
    onStartReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit = {},
    onOpenSessionTab: () -> Unit = {},
    modifier: Modifier = Modifier,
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

    var showNewGoal by remember { mutableStateOf(false) }
    var showAddTask by remember { mutableStateOf(false) }
    var deleteGoalTarget by remember { mutableStateOf<GoalEntity?>(null) }

    val todayKey = remember { Growth.todayKey() }
    val activeGoals = goals.filter { !it.archived }
    val goalTitleById = remember(goals) { goals.associate { it.id to it.title } }
    val todayTasks = goalTasks
        .filter { it.dateKey == todayKey || (it.dateKey < todayKey && !it.done) }
        .sortedWith(compareBy({ it.done }, { it.dateKey }, { it.createdAt }))
    val unmasteredWrong = wrongAnswers.count { !it.mastered }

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
    val recent = sessions.sortedByDescending { it.updatedAt }.take(5)
    val lastSession = sessions.maxByOrNull { it.updatedAt }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(top = 16.dp)) {
                Text(greeting, style = MaterialTheme.typography.headlineMedium)
                Text(
                    dateLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        item { GrowthCard(viewModel = viewModel, modifier = Modifier.fillMaxWidth()) }

        // 入口：资料库 / 错题本
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Card(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenSources() },
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("资料库", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (sources.isEmpty()) {
                                "导入资料，学习时引用"
                            } else {
                                "共 ${sources.size} 份资料"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                Card(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onStartReview() },
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("错题本", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                unmasteredWrong > 0 -> "待攻克 $unmasteredWrong 道"
                                wrongAnswers.isNotEmpty() -> "全部已掌握"
                                else -> "暂无错题"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unmasteredWrong > 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        // 今日任务
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "今日任务",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (activeGoals.isNotEmpty()) {
                    TextButton(onClick = { showAddTask = true }) { Text("添加任务") }
                }
            }
        }
        if (todayTasks.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (activeGoals.isEmpty()) {
                            "还没有学习目标。先在下方新建一个目标，再让 AI 帮你排计划。"
                        } else {
                            "今天没有待办任务，享受一下轻松的时光，或添加一个新任务。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(todayTasks, key = { "task-" + it.id }) { task ->
                val overdue = task.dateKey < todayKey && !task.done
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = task.done,
                            onCheckedChange = { viewModel.toggleGoalTask(task) },
                        )
                        Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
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
                                    modifier = Modifier.padding(top = 2.dp),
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
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "学习目标",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showNewGoal = true }) { Text("新建目标") }
            }
        }
        if (activeGoals.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "定一个目标，PLENARA 会帮你拆成每天的任务。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = { showNewGoal = true },
                            modifier = Modifier.padding(top = 12.dp),
                        ) { Text("新建目标") }
                    }
                }
            }
        } else {
            items(activeGoals, key = { "goal-" + it.id }) { goal ->
                val tasksOfGoal = goalTasks.filter { it.goalId == goal.id }
                val doneCount = tasksOfGoal.count { it.done }
                Card(modifier = Modifier.fillMaxWidth()) {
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
                            LinearProgressIndicator(
                                progress = {
                                    doneCount.toFloat() / tasksOfGoal.size
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { deleteGoalTarget = goal }) {
                                Text("删除")
                            }
                        }
                    }
                }
            }
        }

        if (!settings.isConfigured) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("还没有配置模型", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "PLENARA 使用你自己的模型接口。先到「我的」里填好服务商、模型和密钥，就可以开始学习了。",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Button(
                            onClick = onOpenSettings,
                            modifier = Modifier.padding(top = 12.dp),
                        ) { Text("去配置") }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatCard(
                    value = "$dueTotal",
                    label = "今日到期复习",
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = "$streak 天",
                    label = "连续学习",
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = "${concepts.size}",
                    label = "概念 · 平均掌握 $averageMastery%",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lastSession != null) {
                    Button(
                        onClick = { onOpenSession(lastSession.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "继续上次学习：${lastSession.title}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { onOpenSession(null) },
                        modifier = Modifier.weight(1f),
                    ) { Text("新建学习") }
                    OutlinedButton(
                        onClick = onStartReview,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (dueTotal > 0) "开始复习（$dueTotal 到期）" else "开始复习")
                    }
                }
            }
        }

        if (recent.isNotEmpty()) {
            item {
                Text(
                    "最近会话",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(recent, key = { it.id }) { session ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSession(session.id) },
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                session.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (session.pinned) {
                                Text(
                                    "置顶",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        val modeName = SystemPrompt.MODES
                            .firstOrNull { it.id == session.mode }?.name ?: session.mode
                        val dateText = remember(session.updatedAt) {
                            SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                                .format(Date(session.updatedAt))
                        }
                        Text(
                            "$dateText · $modeName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("掌握度概览", style = MaterialTheme.typography.titleMedium)
                    if (concepts.isEmpty()) {
                        Text(
                            "还没有追踪中的概念。开始一次学习后，PLENARA 会根据你的表现记录掌握度。",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    } else {
                        Text(
                            "共 ${concepts.size} 个概念，平均掌握 $averageMastery%",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        MasteryBars(buckets)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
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

        item { Spacer(Modifier.height(16.dp)) }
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

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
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
    val maxCount = (buckets.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
        val slot = size.width / buckets.size
        val barWidth = slot * 0.55f
        buckets.forEachIndexed { index, count ->
            val barHeight = size.height * count / maxCount
            drawRect(
                color = barColor,
                topLeft = Offset(
                    x = slot * index + (slot - barWidth) / 2f,
                    y = size.height - barHeight,
                ),
                size = Size(barWidth, barHeight),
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

package com.plenara.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.Goals
import com.plenara.app.data.GoalEntity

/**
 * v0.18 目标页：学习舱入口卡进入的全屏覆盖页（五标签 pager 不动）。
 * 追踪中列表 + 按分类创建 + 详情（子任务清单 / 关联概念 / 备注 /
 * 关联讲义与复习计数）。进度 = 子任务完成率与关联概念掌握度混合，
 * 纯逻辑在 agent.Goals；本文件只做展示与本地输入状态。
 *
 * 键盘安全：含输入框的详情/表单走 Column+verticalScroll（不进
 * LazyColumn，滚动不销毁焦点节点）；列表页无输入框。
 */

private enum class GoalPage { LIST, DETAIL, FORM }

@Composable
fun GoalsScreen(
    viewModel: PlenaraViewModel,
    onBack: () -> Unit,
    onOpenReview: () -> Unit = {},
    onOpenDeckLibrary: () -> Unit = {},
    onGeneratePlan: (GoalEntity) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val prefs by viewModel.prefs.collectAsState()
    val s = Strings.of(prefs.language)
    val goals by viewModel.goals.collectAsState()
    val concepts by viewModel.concepts.collectAsState()
    val decks by viewModel.decks.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val masteryByConcept = remember(concepts) {
        concepts.associate { it.name to it.mastery }
    }
    val active = remember(goals) { goals.filter { Goals.isActive(it) } }
    val completed = remember(goals) {
        goals.filter { Goals.isCompleted(it) }
            .sortedByDescending { it.completedAt }
    }

    var page by rememberSaveable { mutableStateOf(GoalPage.LIST) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var presetCategory by rememberSaveable {
        mutableStateOf(Goals.DEFAULT_CATEGORY)
    }
    val selected = goals.firstOrNull { it.id == selectedId }
    val editing = goals.firstOrNull { it.id == editingId }

    // 详情/表单的返回先回列表，列表的返回由 PlenaraApp 关闭覆盖层。
    BackHandler(enabled = page != GoalPage.LIST) {
        page = if (page == GoalPage.FORM && editingId != null) {
            GoalPage.DETAIL
        } else {
            GoalPage.LIST
        }
    }

    AdaptiveCenter(maxWidth = 980.dp, modifier = modifier) {
        when (page) {
            GoalPage.LIST -> GoalListPage(
                s = s,
                active = active,
                completed = completed,
                masteryByConcept = masteryByConcept,
                onBack = onBack,
                onOpenGoal = { goal ->
                    selectedId = goal.id
                    page = GoalPage.DETAIL
                },
                onCreate = { category ->
                    presetCategory = category
                    editingId = null
                    page = GoalPage.FORM
                },
            )
            GoalPage.DETAIL -> {
                if (selected == null) {
                    // 目标刚被删除/归档：回列表而不是白屏。
                    GoalListPage(
                        s = s,
                        active = active,
                        completed = completed,
                        masteryByConcept = masteryByConcept,
                        onBack = onBack,
                        onOpenGoal = { goal ->
                            selectedId = goal.id
                            page = GoalPage.DETAIL
                        },
                        onCreate = { category ->
                            presetCategory = category
                            editingId = null
                            page = GoalPage.FORM
                        },
                    )
                } else {
                    key(selected.id) {
                        GoalDetailPage(
                            goal = selected,
                            masteryByConcept = masteryByConcept,
                            related = remember(selected, decks, flashcards) {
                                Goals.relatedCounts(
                                    Goals.parseLinkedConcepts(
                                        selected.linkedConceptsJson,
                                    ),
                                    decks,
                                    flashcards,
                                    System.currentTimeMillis(),
                                )
                            },
                            onBack = { page = GoalPage.LIST },
                            onEdit = {
                                editingId = selected.id
                                page = GoalPage.FORM
                            },
                            onToggleSubtask = { subtaskId ->
                                viewModel.toggleGoalSubtask(
                                    selected.id, subtaskId,
                                )
                            },
                            onAddSubtask = { title ->
                                viewModel.addGoalSubtask(selected.id, title)
                            },
                            onDeleteSubtask = { subtaskId ->
                                viewModel.deleteGoalSubtask(
                                    selected.id, subtaskId,
                                )
                            },
                            onComplete = {
                                viewModel.completeGoal(selected.id)
                            },
                            onReopen = {
                                viewModel.reopenGoal(selected.id)
                            },
                            onDelete = {
                                viewModel.deleteGoal(selected)
                                selectedId = null
                                page = GoalPage.LIST
                            },
                            onOpenReview = onOpenReview,
                            onOpenDeckLibrary = onOpenDeckLibrary,
                            onGeneratePlan = {
                                onGeneratePlan(selected)
                            },
                        )
                    }
                }
            }
            GoalPage.FORM -> key(editingId, presetCategory) {
                GoalFormPage(
                    editing = editing,
                    presetCategory = presetCategory,
                    conceptNames = remember(concepts) {
                        concepts.map { it.name }
                    },
                    onBack = {
                        page = if (editingId != null) {
                            GoalPage.DETAIL
                        } else {
                            GoalPage.LIST
                        }
                    },
                    onSave = { result ->
                        if (editing != null) {
                            viewModel.updateGoalDetailed(
                                goalId = editing.id,
                                title = result.title,
                                category = result.category,
                                deadlineAt = result.deadlineAt,
                                notes = result.notes,
                                linkedConcepts = result.linkedConcepts,
                            )
                            selectedId = editing.id
                            page = GoalPage.DETAIL
                        } else {
                            viewModel.createGoalDetailed(
                                title = result.title,
                                category = result.category,
                                deadlineAt = result.deadlineAt,
                                notes = result.notes,
                                subtaskTitles = result.subtaskTitles,
                                linkedConcepts = result.linkedConcepts,
                            )
                            page = GoalPage.LIST
                        }
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 列表：追踪中 + 创建目标（分类）+ 已完成
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalListPage(
    active: List<GoalEntity>,
    s: AppStrings = Strings.zh,
    completed: List<GoalEntity>,
    masteryByConcept: Map<String, Double>,
    onBack: () -> Unit,
    onOpenGoal: (GoalEntity) -> Unit,
    onCreate: (String) -> Unit,
) {
    val now = remember(active, completed) { System.currentTimeMillis() }
    Column(modifier = Modifier.fillMaxSize()) {
        PTopBar(
            title = s.goalsTitle,
            subtitle = "${s.goalsTracking} ${active.size} · " +
                "${s.goalsCompleted} ${completed.size}",
            onBack = onBack,
            actions = {
                Button(onClick = { onCreate(Goals.DEFAULT_CATEGORY) }) {
                    Text(s.goalsNew)
                }
            },
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = PDim.pageH),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "tracking-title") {
                GoalSectionTitle(s.goalsTracking)
            }
            if (active.isEmpty()) {
                item(key = "tracking-empty") {
                    PCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "还没有追踪中的目标。选一个分类，把想达成的事" +
                                "写下来，再拆成一步步的子任务。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(active, key = { "goal-" + it.id }) { goal ->
                    GoalCard(
                        goal = goal,
                        masteryByConcept = masteryByConcept,
                        now = now,
                        onClick = { onOpenGoal(goal) },
                    )
                }
            }
            item(key = "create-title") {
                GoalSectionTitle(s.goalsCreate)
            }
            item(key = "create-categories") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Goals.CATEGORIES.forEach { category ->
                        PCard(
                            modifier = Modifier.fillMaxWidth(0.48f),
                            onClick = { onCreate(category) },
                            contentPadding = 14.dp,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PIconChip(
                                    kind = categoryIcon(category),
                                    color = categoryColor(category),
                                    size = 36.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        category + "目标",
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        categoryHint(category),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (completed.isNotEmpty()) {
                item(key = "completed-title") {
                    GoalSectionTitle(s.goalsCompleted)
                }
                items(completed, key = { "done-" + it.id }) { goal ->
                    GoalCard(
                        goal = goal,
                        masteryByConcept = masteryByConcept,
                        now = now,
                        onClick = { onOpenGoal(goal) },
                    )
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun GoalSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun GoalCard(
    goal: GoalEntity,
    masteryByConcept: Map<String, Double>,
    now: Long,
    onClick: () -> Unit,
) {
    val progress = remember(goal, masteryByConcept) {
        Goals.progress(goal, masteryByConcept)
    }
    val subtasks = remember(goal.subtasksJson) {
        Goals.parseSubtasks(goal.subtasksJson)
    }
    val next = subtasks.firstOrNull { !it.done }
    val linkedCount = remember(goal.linkedConceptsJson) {
        Goals.parseLinkedConcepts(goal.linkedConceptsJson).size
    }
    PCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        accent = categoryColor(goal.category),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = categoryIcon(goal.category),
                color = categoryColor(goal.category),
                size = 40.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    goal.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildList {
                        add(Goals.normalizeCategory(goal.category))
                        add(Goals.deadlineLabel(goal.deadlineAt, now))
                        if (progress.subtaskTotal > 0) {
                            add(
                                "子任务 ${progress.subtaskDone}" +
                                    "/${progress.subtaskTotal}",
                            )
                        }
                        if (linkedCount > 0) add("关联概念 $linkedCount")
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                "${progress.percent}%",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = categoryColor(goal.category),
            )
        }
        PProgressBar(
            progress = progress.fraction,
            color = categoryColor(goal.category),
            modifier = Modifier.padding(top = 12.dp),
        )
        if (goal.completedAt > 0) {
            Text(
                "已完成，去详情可以重新打开",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.successColor,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else if (next != null) {
            Text(
                "下一步：${next.title}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 详情
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalDetailPage(
    goal: GoalEntity,
    masteryByConcept: Map<String, Double>,
    related: Goals.RelatedCounts,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleSubtask: (String) -> Unit,
    onAddSubtask: (String) -> Unit,
    onDeleteSubtask: (String) -> Unit,
    onComplete: () -> Unit,
    onReopen: () -> Unit,
    onDelete: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenDeckLibrary: () -> Unit,
    onGeneratePlan: () -> Unit,
) {
    val progress = remember(goal, masteryByConcept) {
        Goals.progress(goal, masteryByConcept)
    }
    val subtasks = remember(goal.subtasksJson) {
        Goals.parseSubtasks(goal.subtasksJson)
    }
    val linked = remember(goal.linkedConceptsJson) {
        Goals.parseLinkedConcepts(goal.linkedConceptsJson)
    }
    var newSubtask by rememberSaveable { mutableStateOf("") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmComplete by rememberSaveable { mutableStateOf(false) }
    val now = remember(goal.id) { System.currentTimeMillis() }

    Column(modifier = Modifier.fillMaxSize()) {
        PTopBar(
            title = "目标详情",
            subtitle = Goals.normalizeCategory(goal.category) + " · " +
                Goals.deadlineLabel(goal.deadlineAt, now),
            onBack = onBack,
            actions = {
                TextButton(onClick = onEdit) { Text("编辑") }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PDim.pageH),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PCard(
                modifier = Modifier.fillMaxWidth(),
                accent = categoryColor(goal.category),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PIconChip(
                        kind = categoryIcon(goal.category),
                        color = categoryColor(goal.category),
                        size = 44.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            goal.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (goal.completedAt > 0) {
                                "已完成 · 进度 100%"
                            } else {
                                "追踪中 · 每天约 ${goal.dailyMinutes} 分钟"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Text(
                        "${progress.percent}%",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = categoryColor(goal.category),
                    )
                }
                PProgressBar(
                    progress = progress.fraction,
                    height = 10.dp,
                    color = categoryColor(goal.category),
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    progressExplain(progress),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (goal.notes.isNotBlank()) {
                    Text(
                        goal.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }

            GoalSectionTitle("子任务")
            PCard(modifier = Modifier.fillMaxWidth()) {
                if (subtasks.isEmpty()) {
                    Text(
                        "还没有子任务。把目标拆成今天就能做的一小步，" +
                            "勾完一步 +${Goals.SUBTASK_XP} XP。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                subtasks.forEach { task ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = task.done,
                            onCheckedChange = { onToggleSubtask(task.id) },
                        )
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
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onToggleSubtask(task.id) }
                                .padding(vertical = 10.dp),
                        )
                        TextButton(
                            onClick = { onDeleteSubtask(task.id) },
                        ) { Text("删除") }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newSubtask,
                        onValueChange = { newSubtask = it },
                        placeholder = { Text("加一个子任务，例如：做 10 道题") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            onAddSubtask(newSubtask.trim())
                            newSubtask = ""
                        },
                        enabled = newSubtask.isNotBlank(),
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) { Text("添加") }
                }
            }

            GoalSectionTitle("关联概念")
            PCard(modifier = Modifier.fillMaxWidth()) {
                if (linked.isEmpty()) {
                    Text(
                        "还没关联概念。编辑目标时选几个已有概念，" +
                            "进度会把掌握度也算进来。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        linked.forEach { name ->
                            val mastery = masteryByConcept[name]
                            PBadge(
                                text = if (mastery != null) {
                                    "$name ${(mastery * 100).toInt()}%"
                                } else {
                                    "$name · 未追踪"
                                },
                                color = categoryColor(goal.category),
                            )
                        }
                    }
                    Text(
                        "相关讲义 ${related.deckCount} 份 · " +
                            "到期复习 ${related.dueReviewCount} 张",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Row(
                        modifier = Modifier.padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = onOpenDeckLibrary) {
                            Text("看讲义库")
                        }
                        OutlinedButton(onClick = onOpenReview) {
                            Text("去复习")
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (goal.completedAt > 0) {
                    Button(onClick = onReopen) { Text("重新打开") }
                } else {
                    Button(onClick = { confirmComplete = true }) {
                        Text("标记完成 +${Goals.GOAL_XP} XP")
                    }
                    OutlinedButton(onClick = onGeneratePlan) {
                        Text("AI 排计划")
                    }
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Text(
                        "删除目标",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmComplete) {
        AlertDialog(
            onDismissRequest = { confirmComplete = false },
            title = { Text("标记完成？") },
            text = {
                Text(
                    "「${goal.title}」将移到已完成" +
                        if (goal.xpAwarded) {
                            "（XP 已发过，不重复发）。"
                        } else {
                            "，并发放 ${Goals.GOAL_XP} XP。"
                        } + "之后可以重新打开。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmComplete = false
                        onComplete()
                    },
                ) { Text("完成") }
            },
            dismissButton = {
                TextButton(onClick = { confirmComplete = false }) {
                    Text("取消")
                }
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除目标？") },
            text = {
                Text(
                    "确定要删除「${goal.title}」吗？子任务与每日任务" +
                        "也会一并删除，此操作无法撤销。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                ) {
                    Text(
                        "删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("取消")
                }
            },
        )
    }
}

private fun progressExplain(progress: Goals.Progress): String {
    val mastery = progress.masteryAverage
    return when {
        progress.subtaskTotal > 0 && mastery != null ->
            "子任务 ${progress.subtaskDone}/${progress.subtaskTotal}" +
                "（占 60%）+ 关联概念掌握度 " +
                "${(mastery * 100).toInt()}%（占 40%）"
        progress.subtaskTotal > 0 ->
            "按子任务完成率计算：${progress.subtaskDone}" +
                "/${progress.subtaskTotal}"
        mastery != null ->
            "按关联概念掌握度计算：${(mastery * 100).toInt()}%"
        else -> "加子任务或关联概念后，这里会显示真实进度"
    }
}

// ---------------------------------------------------------------------------
// 创建 / 编辑表单
// ---------------------------------------------------------------------------

private data class GoalFormResult(
    val title: String,
    val category: String,
    val deadlineAt: Long,
    val notes: String,
    val subtaskTitles: List<String>,
    val linkedConcepts: List<String>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalFormPage(
    editing: GoalEntity?,
    presetCategory: String,
    conceptNames: List<String>,
    onBack: () -> Unit,
    onSave: (GoalFormResult) -> Unit,
) {
    val dayMs = 86_400_000L
    val initialDays = remember(editing?.id) {
        val deadline = editing?.deadlineAt ?: 0L
        if (deadline <= 0) {
            ""
        } else {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) "" else ((left + dayMs - 1) / dayMs).toString()
        }
    }
    var title by rememberSaveable {
        mutableStateOf(editing?.title ?: "")
    }
    var category by rememberSaveable {
        mutableStateOf(
            Goals.normalizeCategory(editing?.category ?: presetCategory),
        )
    }
    var daysText by rememberSaveable { mutableStateOf(initialDays) }
    var notes by rememberSaveable { mutableStateOf(editing?.notes ?: "") }
    var subtasksText by rememberSaveable { mutableStateOf("") }
    var linked by remember {
        mutableStateOf(
            editing?.let {
                Goals.parseLinkedConcepts(it.linkedConceptsJson)
            } ?: emptyList(),
        )
    }
    var freeConcept by rememberSaveable { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        PTopBar(
            title = if (editing != null) "编辑目标" else "创建目标",
            subtitle = category + "目标 · 写下来就开始追踪",
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PDim.pageH),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("目标名称") },
                placeholder = { Text("例如：期末数学冲到 120 分") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            GoalSectionTitle("分类")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Goals.CATEGORIES.forEach { item ->
                    FilterChip(
                        selected = category == item,
                        onClick = { category = item },
                        label = { Text(item) },
                    )
                }
            }
            GoalSectionTitle("期限（可选）")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("" to "无期限", "7" to "一周后", "30" to "一月后",
                    "90" to "三月后").forEach { (days, label) ->
                    FilterChip(
                        selected = daysText == days,
                        onClick = { daysText = days },
                        label = { Text(label) },
                    )
                }
            }
            OutlinedTextField(
                value = daysText,
                onValueChange = { input ->
                    daysText = input.filter { it.isDigit() }.take(4)
                },
                label = { Text("或填天数（留空 = 无期限）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (editing == null) {
                GoalSectionTitle("初始子任务（可选）")
                OutlinedTextField(
                    value = subtasksText,
                    onValueChange = { subtasksText = it },
                    label = { Text("一行一个子任务") },
                    placeholder = {
                        Text("整理错题本\n每天刷 10 道题\n周末做一次模拟")
                    },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    "子任务在目标详情里增删勾选，编辑这里不会动它们。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GoalSectionTitle("关联概念（可选）")
            if (conceptNames.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    conceptNames.take(16).forEach { name ->
                        FilterChip(
                            selected = name in linked,
                            onClick = {
                                linked = if (name in linked) {
                                    linked - name
                                } else {
                                    linked + name
                                }
                            },
                            label = { Text(name) },
                        )
                    }
                }
            }
            if (linked.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    linked.forEach { name ->
                        FilterChip(
                            selected = true,
                            onClick = { linked = linked - name },
                            label = { Text("$name ✕") },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = freeConcept,
                    onValueChange = { freeConcept = it },
                    label = { Text("或自己写一个概念") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val name = freeConcept.trim()
                        if (name.isNotEmpty() && name !in linked) {
                            linked = linked + name
                        }
                        freeConcept = ""
                    },
                    enabled = freeConcept.isNotBlank(),
                    modifier = Modifier.heightIn(min = 52.dp),
                ) { Text("加入") }
            }
            GoalSectionTitle("备注（可选）")
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("为什么定这个目标、要注意什么") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val days = daysText.toIntOrNull() ?: 0
                    // 编辑且天数没改：保留原截止时刻，不漂移。
                    val deadlineAt = when {
                        editing != null && daysText == initialDays ->
                            editing.deadlineAt
                        days > 0 ->
                            System.currentTimeMillis() + days * dayMs
                        else -> 0L
                    }
                    onSave(
                        GoalFormResult(
                            title = title.trim(),
                            category = category,
                            deadlineAt = deadlineAt,
                            notes = notes,
                            subtaskTitles = subtasksText.lines()
                                .map { it.trim() }
                                .filter { it.isNotEmpty() },
                            linkedConcepts = linked,
                        ),
                    )
                },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(if (editing != null) "保存" else "创建并开始追踪")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 学习舱入口卡（今日任务区）：目标入口 + 下一批子任务可直接勾
// ---------------------------------------------------------------------------

@Composable
fun GoalsEntryCard(
    goals: List<GoalEntity>,
    s: AppStrings = Strings.zh,
    onOpenGoals: () -> Unit,
    onToggleSubtask: (goalId: Long, subtaskId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeCount = remember(goals) {
        goals.count { Goals.isActive(it) }
    }
    val today = remember(goals) { Goals.todaySubtasks(goals, limit = 3) }
    PCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenGoals() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIconChip(
                kind = PIconKind.Target,
                color = MaterialTheme.colorScheme.growthColor,
                size = 42.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "我的目标",
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (activeCount > 0) {
                        "追踪中 $activeCount 个 · 点开看进度与子任务"
                    } else {
                        "定一个目标，拆成每天能做的一小步"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (activeCount > 0) "查看全部 ›" else "${s.goalsCreate} ›",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        today.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = item.subtask.done,
                    onCheckedChange = {
                        onToggleSubtask(item.goal.id, item.subtask.id)
                    },
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenGoals() }
                        .padding(vertical = 6.dp),
                ) {
                    Text(
                        item.subtask.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        item.goal.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 分类图标 / 颜色 / 一句话说明
// ---------------------------------------------------------------------------

private fun categoryIcon(category: String): PIconKind = when (
    Goals.normalizeCategory(category)
) {
    "考试" -> PIconKind.Quiz
    "技能" -> PIconKind.Wrench
    "习惯" -> PIconKind.Repeat
    "兴趣" -> PIconKind.Star
    "其他" -> PIconKind.Compass
    else -> PIconKind.Book
}

@Composable
private fun categoryColor(category: String): Color {
    val scheme = MaterialTheme.colorScheme
    return when (Goals.normalizeCategory(category)) {
        "考试" -> scheme.wrongColor
        "技能" -> scheme.sourcesColor
        "习惯" -> scheme.reviewColor
        "兴趣" -> scheme.growthColor
        "其他" -> scheme.onSurfaceVariant
        else -> scheme.primary
    }
}

private fun categoryHint(category: String): String = when (category) {
    "考试" -> "分数与名次"
    "技能" -> "学会一门本事"
    "习惯" -> "每天坚持一点"
    "兴趣" -> "纯粹因为喜欢"
    "其他" -> "自己定义"
    else -> "搞懂一个主题"
}

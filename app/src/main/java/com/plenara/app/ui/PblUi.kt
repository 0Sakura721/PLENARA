package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.PblMilestone
import com.plenara.app.agent.PblMilestoneStatus
import com.plenara.app.agent.PblProject
import com.plenara.app.agent.PblStage

/**
 * PBL 里程碑项目 UI：项目列表 + 项目详情（阶段步进、里程碑、
 * 动手阶段的产物/代码文本编辑、复盘）。
 *
 * 本文件不接 ViewModel，全部经回调上报，统筹接线方式：
 * - 列表：[PblProjectList] 的 onOpen 打开详情、onCreate 新建
 *   （ViewModel 用 PblProjects.create 建项目并持久化）。
 * - 详情：每个回调对应 agent/PblProject.kt 的一个状态机转换，
 *   ViewModel 执行转换、持久化新项目、把 ok=false 的 reason
 *   以 snackbar/提示展示。回调签名见 [PblProjectDetail] 参数。
 * - 运行代码：onRunCode(milestoneId, code) 里 ViewModel 先
 *   PblProjects.setCode 存代码，再 JsSandbox.run(context, code)，
 *   结果（output 或 error）经 PblProjects.setOutput 写回里程碑；
 *   运行期间把 runningMilestoneId 设为该里程碑 id 禁用按钮。
 *   也可不写回、只经 codeOutputs 临时展示，但写回才能持久化。
 *
 * 动手阶段降级说明（界面内也有一行小字告知用户）：产物与代码
 * 都是纯文本编辑，无语法高亮/补全/多文件；代码在隔离 JS 沙箱
 * 运行（无网络、无文件、约 3 秒超时），只适合验证逻辑片段。
 *
 * 编辑器为显式「保存」按钮、不逐字回调，避免每次按键都落盘；
 * 编辑器初值按项目/里程碑 id 记忆，外部改写同一里程碑的文本
 * 不会刷新正在编辑的框（切走再回来即刷新）。
 */

@Composable
fun PblProjectList(
    projects: List<PblProject>,
    onOpen: (PblProject) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = PDim.pageH,
            vertical = PDim.gapM,
        ),
        verticalArrangement = Arrangement.spacedBy(PDim.gapM),
    ) {
        item(key = "pbl_header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PIconChip(kind = PIconKind.Flag, color = scheme.growthColor)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "项目式学习",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "讨论 → 计划 → 动手 → 复盘，把一个主题做成作品。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "pbl_create") {
            PPrimaryButton(
                text = "新建项目",
                onClick = onCreate,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (projects.isEmpty()) {
            item(key = "pbl_empty") {
                PCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "还没有项目。新建一个，先和导师讨论目标，再拆里程碑动手做。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(projects, key = { it.id }) { project ->
            PblProjectCard(project = project, onClick = { onOpen(project) })
        }
    }
}

@Composable
private fun PblProjectCard(project: PblProject, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    PCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        accent = pblStageColor(project.stage),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                project.title.ifBlank { "未命名项目" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PBadge(text = project.stage.label, color = pblStageColor(project.stage))
        }
        if (project.goal.isNotBlank()) {
            Spacer(Modifier.height(PDim.gapXs))
            Text(
                project.goal,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(PDim.gapM))
        PProgressBar(progress = project.progress, color = scheme.growthColor)
        Spacer(Modifier.height(PDim.gapS))
        val current = project.currentMilestone
        Text(
            when {
                project.stage == PblStage.DONE -> "已完成 · 共 ${project.milestones.size} 个里程碑"
                project.milestones.isEmpty() -> "尚未拆里程碑"
                current != null ->
                    "里程碑 ${project.doneCount}/${project.milestones.size} · 当前：${current.title}"
                else -> "里程碑 ${project.doneCount}/${project.milestones.size} · 全部完成"
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PblProjectDetail(
    project: PblProject,
    onBack: () -> Unit,
    onAdvance: () -> Unit,
    onRetreat: () -> Unit,
    onAddMilestone: (title: String, detail: String) -> Unit,
    onRemoveMilestone: (milestoneId: String) -> Unit,
    onMilestoneStatus: (milestoneId: String, status: PblMilestoneStatus) -> Unit,
    onSaveArtifact: (milestoneId: String, artifact: String) -> Unit,
    onSaveCode: (milestoneId: String, code: String) -> Unit,
    onRunCode: (milestoneId: String, code: String) -> Unit,
    onSaveReflection: (reflection: String) -> Unit,
    onSaveTitleGoal: (title: String, goal: String) -> Unit,
    modifier: Modifier = Modifier,
    onDiscuss: ((PblProject) -> Unit)? = null,
    runningMilestoneId: String? = null,
    codeOutputs: Map<String, String> = emptyMap(),
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxSize()) {
        PTopBar(
            title = project.title.ifBlank { "未命名项目" },
            subtitle = "项目式学习 · ${project.stage.label}阶段",
            onBack = onBack,
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = PDim.pageH,
                vertical = PDim.gapM,
            ),
            verticalArrangement = Arrangement.spacedBy(PDim.gapM),
        ) {
            item(key = "pbl_stepper") {
                PCard(modifier = Modifier.fillMaxWidth()) {
                    PblStageStepper(stage = project.stage)
                    Spacer(Modifier.height(PDim.gapM))
                    PProgressBar(progress = project.progress, color = scheme.growthColor)
                    Spacer(Modifier.height(PDim.gapS))
                    Text(
                        if (project.milestones.isEmpty()) {
                            "尚未拆里程碑"
                        } else {
                            "里程碑 ${project.doneCount}/${project.milestones.size} 已完成"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    if (project.goal.isNotBlank()) {
                        Spacer(Modifier.height(PDim.gapS))
                        Text(
                            "目标：${project.goal}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            item(key = "pbl_stage_hint") {
                Text(
                    pblStageHint(project.stage),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            if (project.stage == PblStage.DISCUSS) {
                item(key = "pbl_title_goal") {
                    PblTitleGoalEditor(project = project, onSave = onSaveTitleGoal)
                }
            }

            if (project.stage == PblStage.DISCUSS && onDiscuss != null) {
                item(key = "pbl_discuss") {
                    PPrimaryButton(
                        text = "和导师讨论这个项目",
                        onClick = { onDiscuss(project) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (project.stage == PblStage.BUILD) {
                item(key = "pbl_build_note") {
                    Text(
                        "动手说明：产物与代码为纯文本编辑（无高亮/补全）；" +
                            "代码在隔离 JS 沙箱运行，无网络、无文件、约 3 秒超时，" +
                            "只适合验证逻辑片段。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            items(project.milestones, key = { it.id }) { milestone ->
                PblMilestoneCard(
                    project = project,
                    milestone = milestone,
                    running = runningMilestoneId == milestone.id,
                    outputOverride = codeOutputs[milestone.id],
                    onRemove = { onRemoveMilestone(milestone.id) },
                    onStatus = { status -> onMilestoneStatus(milestone.id, status) },
                    onSaveArtifact = { text -> onSaveArtifact(milestone.id, text) },
                    onSaveCode = { text -> onSaveCode(milestone.id, text) },
                    onRunCode = { text -> onRunCode(milestone.id, text) },
                )
            }

            if (project.stage != PblStage.REVIEW && project.stage != PblStage.DONE) {
                item(key = "pbl_add_milestone") {
                    PblAddMilestoneForm(
                        projectId = project.id,
                        onAdd = onAddMilestone,
                    )
                }
            }

            if (project.stage == PblStage.REVIEW) {
                item(key = "pbl_reflection") {
                    PblReflectionEditor(
                        projectId = project.id,
                        initial = project.reflection,
                        onSave = onSaveReflection,
                    )
                }
            }
            if (project.stage == PblStage.DONE && project.reflection.isNotBlank()) {
                item(key = "pbl_reflection_done") {
                    PCard(modifier = Modifier.fillMaxWidth(), accent = scheme.reviewColor) {
                        Text(
                            "复盘",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(PDim.gapS))
                        Text(project.reflection, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // 阶段推进栏：不能推进时按钮禁用并直接显示状态机给出的原因。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PDim.pageH, vertical = PDim.gapM),
        ) {
            val blockReason = project.advanceBlockReason
            if (blockReason != null && project.stage != PblStage.DONE) {
                Text(
                    blockReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.warningColor,
                )
                Spacer(Modifier.height(PDim.gapS))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PDim.gapM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (project.stage != PblStage.DISCUSS) {
                    PGhostButton(
                        text = "回退到${project.stage.previous()?.label.orEmpty()}",
                        onClick = onRetreat,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (project.stage != PblStage.DONE) {
                    PPrimaryButton(
                        text = pblAdvanceLabel(project.stage),
                        onClick = onAdvance,
                        enabled = project.canAdvance,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PblStageStepper(stage: PblStage) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PblStage.entries.forEachIndexed { index, entry ->
            val reached = entry.ordinal <= stage.ordinal
            val color = if (reached) pblStageColor(entry) else scheme.outlineVariant
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = if (entry == stage) 1f else 0.22f))
                        .border(PDim.hairline, color, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (entry.ordinal < stage.ordinal) {
                        PIcon(
                            kind = PIconKind.Check,
                            color = color,
                            size = 14.dp,
                        )
                    } else {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (entry == stage) scheme.onPrimary else color,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    entry.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (entry == stage) FontWeight.Bold else FontWeight.Normal,
                    color = if (reached) scheme.onSurface else scheme.onSurfaceVariant,
                )
            }
            if (index < PblStage.entries.lastIndex) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(2.dp)
                        .padding(horizontal = 4.dp)
                        .background(
                            if (entry.ordinal < stage.ordinal) {
                                pblStageColor(entry)
                            } else {
                                scheme.outlineVariant
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun PblMilestoneCard(
    project: PblProject,
    milestone: PblMilestone,
    running: Boolean,
    outputOverride: String?,
    onRemove: () -> Unit,
    onStatus: (PblMilestoneStatus) -> Unit,
    onSaveArtifact: (String) -> Unit,
    onSaveCode: (String) -> Unit,
    onRunCode: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val stage = project.stage
    PCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = if (milestone.status == PblMilestoneStatus.DONE) {
                    PIconKind.Check
                } else {
                    PIconKind.Target
                },
                color = pblStatusColor(milestone.status),
                size = 34.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    milestone.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (milestone.detail.isNotBlank()) {
                    Text(
                        milestone.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            PBadge(
                text = milestone.status.label,
                color = pblStatusColor(milestone.status),
            )
        }

        // 状态切换与状态机门槛一致：讨论/复盘/完成不可改，
        // 计划阶段不能标完成，动手阶段三态都可。
        val editableStatuses = when (stage) {
            PblStage.PLAN -> listOf(PblMilestoneStatus.TODO, PblMilestoneStatus.DOING)
            PblStage.BUILD -> PblMilestoneStatus.entries.toList()
            else -> emptyList()
        }
        if (editableStatuses.isNotEmpty()) {
            Spacer(Modifier.height(PDim.gapM))
            Row(horizontalArrangement = Arrangement.spacedBy(PDim.gapS)) {
                editableStatuses.forEach { status ->
                    PblStatusChip(
                        text = status.label,
                        selected = milestone.status == status,
                        color = pblStatusColor(status),
                        onClick = { onStatus(status) },
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "删除",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.error,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onRemove() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        if (stage == PblStage.BUILD || stage == PblStage.REVIEW) {
            Spacer(Modifier.height(PDim.gapM))
            PblTextEditor(
                editorKey = "${project.id}:${milestone.id}:artifact",
                label = "产物（做了什么、成果在哪）",
                initial = milestone.artifact,
                minLines = 2,
                onSave = onSaveArtifact,
            )
        } else if (milestone.artifact.isNotBlank()) {
            Spacer(Modifier.height(PDim.gapM))
            Text(
                "产物：${milestone.artifact}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }

        if (stage == PblStage.BUILD) {
            Spacer(Modifier.height(PDim.gapM))
            PblCodeEditor(
                editorKey = "${project.id}:${milestone.id}:code",
                initial = milestone.code,
                running = running,
                onSave = onSaveCode,
                onRun = onRunCode,
            )
            val output = outputOverride ?: milestone.output
            if (output.isNotBlank()) {
                Spacer(Modifier.height(PDim.gapS))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PDim.radiusS))
                        .background(scheme.surfaceContainer)
                        .border(PDim.hairline, scheme.outlineVariant, RoundedCornerShape(PDim.radiusS))
                        .padding(PDim.gapM),
                ) {
                    Text(
                        output,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun PblStatusChip(
    text: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) color.copy(alpha = 0.18f) else scheme.surfaceContainer)
            .border(
                PDim.hairline,
                if (selected) color else scheme.outlineVariant,
                CircleShape,
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) color else scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PblTextEditor(
    editorKey: String,
    label: String,
    initial: String,
    minLines: Int,
    onSave: (String) -> Unit,
) {
    // v0.19: unsaved edits survive rotation/process death,
    // keyed per project/milestone so they never bleed across.
    var text by rememberSaveable(editorKey) { mutableStateOf(initial) }
    Column {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(label) },
            minLines = minLines,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(PDim.gapS))
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            PGhostButton(
                text = "保存",
                onClick = { onSave(text) },
                enabled = text != initial,
            )
        }
    }
}

@Composable
private fun PblCodeEditor(
    editorKey: String,
    initial: String,
    running: Boolean,
    onSave: (String) -> Unit,
    onRun: (String) -> Unit,
) {
    var code by rememberSaveable(editorKey) { mutableStateOf(initial) }
    Column {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("代码（JS 沙箱验证）") },
            placeholder = { Text("console.log('hello')") },
            minLines = 4,
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(PDim.gapS))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PDim.gapM),
        ) {
            PGhostButton(
                text = "保存代码",
                onClick = { onSave(code) },
                enabled = code != initial,
                modifier = Modifier.weight(1f),
            )
            PPrimaryButton(
                text = if (running) "运行中…" else "运行代码",
                onClick = { onRun(code) },
                enabled = !running && code.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PblAddMilestoneForm(
    projectId: String,
    onAdd: (title: String, detail: String) -> Unit,
) {
    var title by rememberSaveable(projectId) { mutableStateOf("") }
    var detail by rememberSaveable(projectId) { mutableStateOf("") }
    PCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(kind = PIconKind.Plus, color = MaterialTheme.colorScheme.growthColor, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                "加一个里程碑",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(PDim.gapM))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("里程碑标题") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(PDim.gapS))
        OutlinedTextField(
            value = detail,
            onValueChange = { detail = it },
            label = { Text("说明（可选）：做到什么算完成") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(PDim.gapM))
        PPrimaryButton(
            text = "添加里程碑",
            onClick = {
                onAdd(title, detail)
                title = ""
                detail = ""
            },
            enabled = title.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PblReflectionEditor(
    projectId: String,
    initial: String,
    onSave: (String) -> Unit,
) {
    PCard(
        modifier = Modifier.fillMaxWidth(),
        accent = MaterialTheme.colorScheme.reviewColor,
    ) {
        Text(
            "复盘",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(PDim.gapXs))
        Text(
            "做成了什么、卡在哪、学到了什么、下次怎么做。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(PDim.gapM))
        PblTextEditor(
            editorKey = "$projectId:reflection",
            label = "复盘文本",
            initial = initial,
            minLines = 4,
            onSave = onSave,
        )
    }
}

@Composable
private fun pblStageColor(stage: PblStage): Color {
    val scheme = MaterialTheme.colorScheme
    return when (stage) {
        PblStage.DISCUSS -> scheme.infoColor
        PblStage.PLAN -> scheme.sourcesColor
        PblStage.BUILD -> scheme.growthColor
        PblStage.REVIEW -> scheme.reviewColor
        PblStage.DONE -> scheme.successColor
    }
}

@Composable
private fun pblStatusColor(status: PblMilestoneStatus): Color {
    val scheme = MaterialTheme.colorScheme
    return when (status) {
        PblMilestoneStatus.TODO -> scheme.onSurfaceVariant
        PblMilestoneStatus.DOING -> scheme.warningColor
        PblMilestoneStatus.DONE -> scheme.successColor
    }
}

private fun pblStageHint(stage: PblStage): String = when (stage) {
    PblStage.DISCUSS -> "讨论阶段：先把目标说清楚——要做成什么、给谁用、怎么算成功。可以先和导师聊，再进入计划。"
    PblStage.PLAN -> "计划阶段：把项目拆成可验收的里程碑，每步写清「做到什么算完成」。"
    PblStage.BUILD -> "动手阶段：逐个完成里程碑，产物写进产物框，想法先用代码在沙箱里验证。"
    PblStage.REVIEW -> "复盘阶段：全部里程碑已完成。写下复盘后即可完成项目，产物说明也可在此补记。"
    PblStage.DONE -> "项目已完成。如需继续修改，回退到复盘阶段重开。"
}

private fun pblAdvanceLabel(stage: PblStage): String = when (stage) {
    PblStage.DISCUSS -> "目标确认，进入计划"
    PblStage.PLAN -> "计划完成，开始动手"
    PblStage.BUILD -> "全部完成，去复盘"
    PblStage.REVIEW -> "完成项目"
    PblStage.DONE -> "已完成"
}

@Composable
private fun PblTitleGoalEditor(
    project: PblProject,
    onSave: (title: String, goal: String) -> Unit,
) {
    var title by rememberSaveable(project.id) {
        mutableStateOf(project.title)
    }
    var goal by rememberSaveable(project.id) {
        mutableStateOf(project.goal)
    }
    PCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            "标题与目标",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(PDim.gapM))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("项目标题") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(PDim.gapS))
        OutlinedTextField(
            value = goal,
            onValueChange = { goal = it },
            label = { Text("目标：做成什么、怎么算成功") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(PDim.gapM))
        PPrimaryButton(
            text = "保存标题与目标",
            onClick = { onSave(title, goal) },
            enabled = title.isNotBlank() &&
                (title != project.title || goal != project.goal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

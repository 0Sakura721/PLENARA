package com.plenara.app.agent

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * PBL（项目式学习）里程碑项目：讨论 → 计划 → 动手 → 复盘 → 完成。
 *
 * 纯状态机 + JSON 序列化，不依赖 Android UI / Room。ViewModel 负责
 * 持久化（建议整表存 [PblProjects.listToJson] 的字符串，或按项目存
 * [PblProjects.toJson]）与把 UI 回调接到这里的转换函数上。
 *
 * 状态机规则（所有转换都返回 [PblTransition]，非法转换不抛异常、
 * 不改原项目，只给出中文原因，UI 可直接展示）：
 * - 阶段只能相邻推进/回退，不能跳级：[PblProjects.advance] /
 *   [PblProjects.retreat]。
 * - 讨论 → 计划：标题与目标都非空。
 * - 计划 → 动手：至少 1 个里程碑。
 * - 动手 → 复盘：全部里程碑为 DONE。
 * - 复盘 → 完成：复盘文本非空。DONE 为终态，只能回退到复盘重开。
 * - 里程碑增删改：讨论/计划/动手可增，复盘/完成不可增；
 *   标记 DONE 只能在动手阶段（计划阶段只能在 TODO/DOING 间切换，
 *   讨论阶段不能改状态）。
 * - 产物（artifact）文本：动手/复盘可写；代码（code）：仅动手可写。
 * - 复盘文本：仅复盘阶段可写。
 *
 * 动手阶段的降级边界（有意为之，不是缺陷）：产物与代码都是纯文本
 * 编辑，没有语法高亮/补全/多文件工程；代码经回调交给
 * [JsSandbox.run] 在隔离 WebView 里运行（无网络、无文件、无 DOM
 * 持久化、约 3 秒超时），只适合验证逻辑片段，跑不了需要文件、
 * 网络或长耗时的程序。运行结果由调用方写回里程碑的 output。
 */
enum class PblStage(val label: String) {
    DISCUSS("讨论"),
    PLAN("计划"),
    BUILD("动手"),
    REVIEW("复盘"),
    DONE("完成"),
    ;

    fun next(): PblStage? = entries.getOrNull(ordinal + 1)
    fun previous(): PblStage? = entries.getOrNull(ordinal - 1)

    companion object {
        fun fromName(name: String?): PblStage =
            entries.firstOrNull { it.name == name } ?: DISCUSS
    }
}

enum class PblMilestoneStatus(val label: String) {
    TODO("待做"),
    DOING("进行中"),
    DONE("已完成"),
    ;

    companion object {
        fun fromName(name: String?): PblMilestoneStatus =
            entries.firstOrNull { it.name == name } ?: TODO
    }
}

/**
 * 一个里程碑。[artifact] 是产物说明/文本成果，[code] 是动手阶段
 * 在 JS 沙箱里验证的代码片段，[output] 是最近一次运行结果
 * （由调用方在 JsSandbox 返回后写回）。
 */
data class PblMilestone(
    val id: String,
    val title: String,
    val detail: String = "",
    val status: PblMilestoneStatus = PblMilestoneStatus.TODO,
    val artifact: String = "",
    val code: String = "",
    val output: String = "",
    val updatedAt: Long = 0L,
)

data class PblProject(
    val id: String,
    val title: String,
    val goal: String = "",
    val stage: PblStage = PblStage.DISCUSS,
    val milestones: List<PblMilestone> = emptyList(),
    val reflection: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val doneCount: Int get() = milestones.count { it.status == PblMilestoneStatus.DONE }

    /** 第一个未完成的里程碑；全部完成或无里程碑时为 null。 */
    val currentMilestone: PblMilestone?
        get() = milestones.firstOrNull { it.status != PblMilestoneStatus.DONE }

    /**
     * 0f..1f。有里程碑时按完成占比；无里程碑时按阶段粗估
     * （讨论 0、计划 0.1、其余按阶段序号），避免进度条恒为 0。
     */
    val progress: Float
        get() = when {
            stage == PblStage.DONE -> 1f
            milestones.isNotEmpty() -> doneCount.toFloat() / milestones.size
            else -> stage.ordinal.toFloat() / PblStage.entries.lastIndex
        }

    /** 当前不能推进到下一阶段的原因；可以推进时为 null。 */
    val advanceBlockReason: String?
        get() = PblProjects.advanceBlockReason(this)

    val canAdvance: Boolean get() = advanceBlockReason == null
}

/** 一次状态转换的结果：成功时 [project] 为新项目，失败时为原项目。 */
data class PblTransition(
    val ok: Boolean,
    val project: PblProject,
    val reason: String = "",
)

object PblProjects {

    const val MAX_MILESTONES = 50
    private const val MAX_TITLE = 120
    private const val MAX_GOAL = 2_000
    private const val MAX_MILESTONE_TITLE = 160
    private const val MAX_DETAIL = 2_000
    private const val MAX_ARTIFACT = 20_000
    private const val MAX_CODE = 20_000
    private const val MAX_OUTPUT = 8_000
    private const val MAX_REFLECTION = 5_000
    private const val JSON_VERSION = 1

    fun newId(): String = UUID.randomUUID().toString()

    /**
     * 新建项目，落在讨论阶段。[milestoneTitles] 可预置里程碑
     * （如模型在讨论中建议的拆解），但阶段仍从讨论开始，
     * 计划阶段可再增删。
     */
    fun create(
        id: String = newId(),
        title: String,
        goal: String = "",
        milestoneTitles: List<String> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ): PblProject = PblProject(
        id = id.ifBlank { newId() },
        title = title.trim().take(MAX_TITLE),
        goal = goal.trim().take(MAX_GOAL),
        stage = PblStage.DISCUSS,
        milestones = milestoneTitles
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_MILESTONES)
            .map { PblMilestone(id = newId(), title = it.take(MAX_MILESTONE_TITLE), updatedAt = now) },
        createdAt = now,
        updatedAt = now,
    )

    // ---- 阶段推进 -------------------------------------------------------

    fun advanceBlockReason(project: PblProject): String? = when (project.stage) {
        PblStage.DISCUSS -> when {
            project.title.isBlank() -> "先给项目起个标题，再进入计划。"
            project.goal.isBlank() -> "先把目标说清楚（讨论阶段写下目标），再进入计划。"
            else -> null
        }
        PblStage.PLAN ->
            if (project.milestones.isEmpty()) "先拆出至少 1 个里程碑，再开始动手。" else null
        PblStage.BUILD -> {
            val left = project.milestones.size - project.doneCount
            when {
                project.milestones.isEmpty() -> "还没有里程碑，先回计划阶段拆解。"
                left > 0 -> "还有 $left 个里程碑未完成，全部完成后再复盘。"
                else -> null
            }
        }
        PblStage.REVIEW ->
            if (project.reflection.isBlank()) "先写下复盘（做成了什么、卡在哪、下次怎么做），再完成项目。"
            else null
        PblStage.DONE -> "项目已完成。如需修改，先回退到复盘阶段重开。"
    }

    /** 推进到下一阶段；不满足门槛时原样返回并给出原因。 */
    fun advance(
        project: PblProject,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        val reason = advanceBlockReason(project)
        if (reason != null) return PblTransition(false, project, reason)
        val next = project.stage.next()
            ?: return PblTransition(false, project, "项目已完成。")
        return PblTransition(true, project.copy(stage = next, updatedAt = now))
    }

    /** 回退到上一阶段（数据全保留）；讨论阶段不可再退。 */
    fun retreat(
        project: PblProject,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        val prev = project.stage.previous()
            ?: return PblTransition(false, project, "已在讨论阶段，不能再回退。")
        return PblTransition(true, project.copy(stage = prev, updatedAt = now))
    }

    // ---- 项目字段 -------------------------------------------------------

    fun updateTitleGoal(
        project: PblProject,
        title: String,
        goal: String,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage == PblStage.DONE) {
            return PblTransition(false, project, "项目已完成，先回退到复盘阶段再修改。")
        }
        if (title.isBlank()) return PblTransition(false, project, "标题不能为空。")
        return PblTransition(
            true,
            project.copy(
                title = title.trim().take(MAX_TITLE),
                goal = goal.trim().take(MAX_GOAL),
                updatedAt = now,
            ),
        )
    }

    fun setReflection(
        project: PblProject,
        reflection: String,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage != PblStage.REVIEW) {
            return PblTransition(false, project, "复盘文本只能在复盘阶段填写。")
        }
        return PblTransition(
            true,
            project.copy(reflection = reflection.take(MAX_REFLECTION), updatedAt = now),
        )
    }

    // ---- 里程碑 ---------------------------------------------------------

    fun addMilestone(
        project: PblProject,
        title: String,
        detail: String = "",
        id: String = newId(),
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage == PblStage.REVIEW || project.stage == PblStage.DONE) {
            return PblTransition(false, project, "复盘/完成阶段不能再加里程碑，先回退到动手或计划阶段。")
        }
        if (title.isBlank()) return PblTransition(false, project, "里程碑标题不能为空。")
        if (project.milestones.size >= MAX_MILESTONES) {
            return PblTransition(false, project, "里程碑已达上限（$MAX_MILESTONES 个），先合并或删掉一些。")
        }
        val milestone = PblMilestone(
            id = id.ifBlank { newId() },
            title = title.trim().take(MAX_MILESTONE_TITLE),
            detail = detail.trim().take(MAX_DETAIL),
            updatedAt = now,
        )
        return PblTransition(
            true,
            project.copy(milestones = project.milestones + milestone, updatedAt = now),
        )
    }

    fun removeMilestone(
        project: PblProject,
        milestoneId: String,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage == PblStage.REVIEW || project.stage == PblStage.DONE) {
            return PblTransition(false, project, "复盘/完成阶段不能删里程碑，先回退到动手或计划阶段。")
        }
        if (project.milestones.none { it.id == milestoneId }) {
            return PblTransition(false, project, "找不到这个里程碑。")
        }
        return PblTransition(
            true,
            project.copy(
                milestones = project.milestones.filterNot { it.id == milestoneId },
                updatedAt = now,
            ),
        )
    }

    /**
     * 改里程碑状态：讨论阶段不可改；计划阶段只能 TODO/DOING；
     * 标记 DONE 只能在动手阶段；复盘/完成不可改（先回退）。
     */
    fun setMilestoneStatus(
        project: PblProject,
        milestoneId: String,
        status: PblMilestoneStatus,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        when (project.stage) {
            PblStage.DISCUSS ->
                return PblTransition(false, project, "讨论阶段还不能推进里程碑，先进入计划。")
            PblStage.PLAN -> if (status == PblMilestoneStatus.DONE) {
                return PblTransition(false, project, "计划阶段不能标记完成，进入动手阶段后再做。")
            }
            PblStage.BUILD -> Unit
            PblStage.REVIEW, PblStage.DONE ->
                return PblTransition(false, project, "复盘/完成阶段不能改里程碑状态，先回退到动手阶段。")
        }
        return updateMilestone(project, milestoneId, now) { it.copy(status = status) }
    }

    /** 写产物文本：动手/复盘可写（复盘时可补记成果说明）。 */
    fun setArtifact(
        project: PblProject,
        milestoneId: String,
        artifact: String,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage != PblStage.BUILD && project.stage != PblStage.REVIEW) {
            return PblTransition(false, project, "产物只能在动手/复盘阶段填写。")
        }
        return updateMilestone(project, milestoneId, now) {
            it.copy(artifact = artifact.take(MAX_ARTIFACT))
        }
    }

    /** 写代码片段：仅动手阶段。运行经 UI 回调走 JsSandbox，见类注释的降级边界。 */
    fun setCode(
        project: PblProject,
        milestoneId: String,
        code: String,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage != PblStage.BUILD) {
            return PblTransition(false, project, "代码只能在动手阶段编辑。")
        }
        return updateMilestone(project, milestoneId, now) {
            it.copy(code = code.take(MAX_CODE))
        }
    }

    /** 写回 JS 沙箱运行结果：仅动手阶段（与 setCode 同门槛）。 */
    fun setOutput(
        project: PblProject,
        milestoneId: String,
        output: String,
        now: Long = System.currentTimeMillis(),
    ): PblTransition {
        if (project.stage != PblStage.BUILD) {
            return PblTransition(false, project, "运行结果只能在动手阶段写回。")
        }
        return updateMilestone(project, milestoneId, now) {
            it.copy(output = output.take(MAX_OUTPUT))
        }
    }

    private fun updateMilestone(
        project: PblProject,
        milestoneId: String,
        now: Long,
        transform: (PblMilestone) -> PblMilestone,
    ): PblTransition {
        if (project.milestones.none { it.id == milestoneId }) {
            return PblTransition(false, project, "找不到这个里程碑。")
        }
        return PblTransition(
            true,
            project.copy(
                milestones = project.milestones.map {
                    if (it.id == milestoneId) transform(it).copy(updatedAt = now) else it
                },
                updatedAt = now,
            ),
        )
    }

    // ---- JSON 序列化 ------------------------------------------------------
    // 宽容解析：未知枚举回退默认值、缺字段取默认、坏 JSON 返回 null/空表，
    // 旧版本数据或手改数据都不会让项目列表整体崩掉。

    fun toJson(project: PblProject): String {
        val milestones = JSONArray()
        project.milestones.forEach { m ->
            milestones.put(
                JSONObject()
                    .put("id", m.id)
                    .put("title", m.title)
                    .put("detail", m.detail)
                    .put("status", m.status.name)
                    .put("artifact", m.artifact)
                    .put("code", m.code)
                    .put("output", m.output)
                    .put("updatedAt", m.updatedAt),
            )
        }
        return JSONObject()
            .put("v", JSON_VERSION)
            .put("id", project.id)
            .put("title", project.title)
            .put("goal", project.goal)
            .put("stage", project.stage.name)
            .put("milestones", milestones)
            .put("reflection", project.reflection)
            .put("createdAt", project.createdAt)
            .put("updatedAt", project.updatedAt)
            .toString()
    }

    fun fromJson(json: String): PblProject? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        return fromJsonObject(root)
    }

    fun listToJson(projects: List<PblProject>): String {
        val array = JSONArray()
        projects.forEach { array.put(JSONObject(toJson(it))) }
        return JSONObject().put("v", JSON_VERSION).put("projects", array).toString()
    }

    fun listFromJson(json: String): List<PblProject> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("projects") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let { fromJsonObject(it) }
        }
    }

    private fun fromJsonObject(root: JSONObject): PblProject? {
        val id = root.optString("id").trim()
        val title = root.optString("title").trim()
        if (id.isEmpty() || title.isEmpty()) return null
        val array = root.optJSONArray("milestones")
        val milestones = if (array == null) {
            emptyList()
        } else {
            (0 until array.length()).mapNotNull { i ->
                val m = array.optJSONObject(i) ?: return@mapNotNull null
                val mId = m.optString("id").trim()
                val mTitle = m.optString("title").trim()
                if (mId.isEmpty() || mTitle.isEmpty()) return@mapNotNull null
                PblMilestone(
                    id = mId,
                    title = mTitle.take(MAX_MILESTONE_TITLE),
                    detail = m.optString("detail").take(MAX_DETAIL),
                    status = PblMilestoneStatus.fromName(m.optString("status")),
                    artifact = m.optString("artifact").take(MAX_ARTIFACT),
                    code = m.optString("code").take(MAX_CODE),
                    output = m.optString("output").take(MAX_OUTPUT),
                    updatedAt = m.optLong("updatedAt", 0L),
                )
            }.take(MAX_MILESTONES)
        }
        return PblProject(
            id = id,
            title = title.take(MAX_TITLE),
            goal = root.optString("goal").take(MAX_GOAL),
            stage = PblStage.fromName(root.optString("stage")),
            milestones = milestones,
            reflection = root.optString("reflection").take(MAX_REFLECTION),
            createdAt = root.optLong("createdAt", 0L),
            updatedAt = root.optLong("updatedAt", 0L),
        )
    }
}

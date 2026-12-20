package com.plenara.app.agent

import com.plenara.app.data.DeckEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.GoalEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.18 目标页纯逻辑：分类、子任务清单（JSON 列）、关联概念、
 * 进度混合（子任务完成率 + 关联概念掌握度）、今日任务抽取。
 *
 * 存储复用 v3 的 goals 表（DB v10 只加列，见 PlenaraDatabase
 * MIGRATION_9_10 的 GOALS 标记块）；子任务与关联概念以 JSON 列
 * 存在目标行内，不新建表，旧目标/旧备份天然兼容。
 */
object Goals {

    /** 创建目标的分类（学习场景适配，原创命名）。 */
    val CATEGORIES: List<String> =
        listOf("学习", "考试", "技能", "习惯", "兴趣", "其他")

    const val DEFAULT_CATEGORY = "学习"

    /** 完成一个子任务的 XP（与每日任务 15 相区分，子任务更轻）。 */
    const val SUBTASK_XP = 10

    /** 完成整个目标的 XP（只发一次，xpAwarded 防刷）。 */
    const val GOAL_XP = 100

    /** 有子任务又有掌握度时的混合权重：行动为主，掌握为辅。 */
    const val SUBTASK_WEIGHT = 0.6f
    const val MASTERY_WEIGHT = 0.4f

    const val MAX_SUBTASKS = 100
    const val MAX_LINKED_CONCEPTS = 20
    const val MAX_TITLE = 80
    const val MAX_SUBTASK_TITLE = 120
    const val MAX_NOTES = 2_000

    fun normalizeCategory(raw: String?): String =
        raw?.trim()?.takeIf { it in CATEGORIES } ?: DEFAULT_CATEGORY

    fun isActive(goal: GoalEntity): Boolean =
        !goal.archived && goal.completedAt == 0L

    fun isCompleted(goal: GoalEntity): Boolean =
        !goal.archived && goal.completedAt > 0L

    // ---- 子任务 ----

    data class Subtask(
        val id: String,
        val title: String,
        val done: Boolean = false,
        /** XP 已发过（取消勾选不回收，再勾不重复发，防刷）。 */
        val xpAwarded: Boolean = false,
        val doneAt: Long = 0,
    )

    /** 容错解析 subtasksJson；坏行跳过，标题截断，条数封顶。 */
    fun parseSubtasks(json: String): List<Subtask> {
        val array = runCatching { JSONArray(json) }.getOrNull()
            ?: return emptyList()
        val result = mutableListOf<Subtask>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            if (result.size >= MAX_SUBTASKS) break
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
                .take(MAX_SUBTASK_TITLE)
            if (title.isEmpty()) continue
            var id = obj.optString("id").trim()
            if (id.isEmpty() || id in seenIds) id = "s${result.size + 1}"
            seenIds += id
            result += Subtask(
                id = id,
                title = title,
                done = obj.optBoolean("done"),
                xpAwarded = obj.optBoolean("xpAwarded"),
                doneAt = obj.optLong("doneAt").coerceAtLeast(0),
            )
        }
        return result
    }

    fun subtasksToJson(subtasks: List<Subtask>): String {
        val array = JSONArray()
        subtasks.take(MAX_SUBTASKS).forEach { task ->
            array.put(
                JSONObject()
                    .put("id", task.id)
                    .put("title", task.title.take(MAX_SUBTASK_TITLE))
                    .put("done", task.done)
                    .put("xpAwarded", task.xpAwarded)
                    .put("doneAt", task.doneAt),
            )
        }
        return array.toString()
    }

    /** 追加子任务；空标题/超上限时原样返回。id 由调用方给（时间戳等）。 */
    fun addSubtask(
        subtasks: List<Subtask>,
        title: String,
        id: String,
    ): List<Subtask> {
        val trimmed = title.trim().take(MAX_SUBTASK_TITLE)
        if (trimmed.isEmpty() || subtasks.size >= MAX_SUBTASKS) {
            return subtasks
        }
        val uniqueId = if (subtasks.any { it.id == id }) {
            id + "-" + subtasks.size
        } else {
            id
        }
        return subtasks + Subtask(id = uniqueId, title = trimmed)
    }

    data class ToggleResult(
        val subtasks: List<Subtask>,
        /** 本次勾选应发 XP（首次完成才 true）。 */
        val awardXp: Boolean,
        /** 勾选后子任务是否全部完成（且非空）。 */
        val allDone: Boolean,
    )

    fun toggleSubtask(
        subtasks: List<Subtask>,
        id: String,
        now: Long,
    ): ToggleResult {
        var award = false
        val next = subtasks.map { task ->
            if (task.id != id) {
                task
            } else if (task.done) {
                task.copy(done = false, doneAt = 0)
            } else {
                award = !task.xpAwarded
                task.copy(done = true, xpAwarded = true, doneAt = now)
            }
        }
        return ToggleResult(
            subtasks = next,
            awardXp = award,
            allDone = next.isNotEmpty() && next.all { it.done },
        )
    }

    fun removeSubtask(subtasks: List<Subtask>, id: String): List<Subtask> =
        subtasks.filter { it.id != id }

    // ---- 关联概念 ----

    /** 容错解析 linkedConceptsJson（字符串数组），去重保序封顶。 */
    fun parseLinkedConcepts(json: String): List<String> {
        val array = runCatching { JSONArray(json) }.getOrNull()
            ?: return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            if (result.size >= MAX_LINKED_CONCEPTS) break
            val name = array.optString(i).trim().take(60)
            if (name.isNotEmpty() && name !in result) result += name
        }
        return result
    }

    fun linkedConceptsToJson(names: List<String>): String {
        val array = JSONArray()
        names.map { it.trim().take(60) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_LINKED_CONCEPTS)
            .forEach { array.put(it) }
        return array.toString()
    }

    // ---- 进度 ----

    data class Progress(
        /** 0..1 混合进度。 */
        val fraction: Float,
        val subtaskDone: Int,
        val subtaskTotal: Int,
        /** 关联且已被追踪的概念平均掌握度 0..1；无则 null。 */
        val masteryAverage: Float?,
    ) {
        val percent: Int get() = (fraction * 100).toInt()
    }

    /**
     * 进度混合：已完成目标恒 100%。否则子任务完成率与关联概念
     * 掌握度（仅统计已追踪到的概念，自由文本概念不计）按
     * 60/40 混合；只有一侧有数据时用那一侧；两侧都无为 0。
     */
    fun progress(
        goal: GoalEntity,
        masteryByConcept: Map<String, Double>,
    ): Progress {
        val subtasks = parseSubtasks(goal.subtasksJson)
        val done = subtasks.count { it.done }
        val linked = parseLinkedConcepts(goal.linkedConceptsJson)
        val tracked = linked.mapNotNull { masteryByConcept[it] }
        val mastery = if (tracked.isEmpty()) {
            null
        } else {
            (tracked.sumOf { it.coerceIn(0.0, 1.0) } / tracked.size)
                .toFloat()
        }
        val subtaskFraction = if (subtasks.isEmpty()) {
            null
        } else {
            done.toFloat() / subtasks.size
        }
        val fraction = when {
            goal.completedAt > 0 -> 1f
            subtaskFraction != null && mastery != null ->
                subtaskFraction * SUBTASK_WEIGHT + mastery * MASTERY_WEIGHT
            subtaskFraction != null -> subtaskFraction
            mastery != null -> mastery
            else -> 0f
        }
        return Progress(
            fraction = fraction.coerceIn(0f, 1f),
            subtaskDone = done,
            subtaskTotal = subtasks.size,
            masteryAverage = mastery,
        )
    }

    // ---- 今日任务抽取 ----

    data class TodaySubtask(val goal: GoalEntity, val subtask: Subtask)

    /**
     * 学习舱今日任务：从追踪中目标抽下一批未完成子任务。
     * 目标按截止日（无期限靠后）→ 创建时间排序，轮流各取一个，
     * 保证每个目标都有露脸机会，而不是被一个目标占满。
     */
    fun todaySubtasks(
        goals: List<GoalEntity>,
        limit: Int = 3,
    ): List<TodaySubtask> {
        if (limit <= 0) return emptyList()
        val active = goals.filter { isActive(it) }.sortedWith(
            compareBy(
                { if (it.deadlineAt > 0) 0 else 1 },
                { it.deadlineAt },
                { it.createdAt },
                { it.id },
            ),
        )
        val queues = active.map { goal ->
            goal to parseSubtasks(goal.subtasksJson).filter { !it.done }
        }.filter { it.second.isNotEmpty() }
        val result = mutableListOf<TodaySubtask>()
        var round = 0
        while (result.size < limit) {
            var progressed = false
            for ((goal, pending) in queues) {
                if (result.size >= limit) break
                pending.getOrNull(round)?.let { task ->
                    result += TodaySubtask(goal, task)
                    progressed = true
                }
            }
            if (!progressed) break
            round++
        }
        return result
    }

    // ---- 关联讲义 / 复习 ----

    data class RelatedCounts(val deckCount: Int, val dueReviewCount: Int)

    /**
     * 目标详情的关联计数：讲义标题/大纲/页面提到任一关联概念
     * 即算相关；到期闪卡的概念命中关联概念即算待复习。
     * 无关联概念时恒为 0（不做全库误报）。
     */
    fun relatedCounts(
        linkedConcepts: List<String>,
        decks: List<DeckEntity>,
        flashcards: List<FlashcardEntity>,
        now: Long,
    ): RelatedCounts {
        val names = linkedConcepts.map { it.trim() }
            .filter { it.isNotEmpty() }
        if (names.isEmpty()) return RelatedCounts(0, 0)
        val deckCount = decks.count { deck ->
            deck.deletedAt == 0L && names.any { name ->
                deck.title.contains(name, ignoreCase = true) ||
                    deck.outlineJson.contains(name, ignoreCase = true) ||
                    deck.pagesJson.contains(name, ignoreCase = true)
            }
        }
        val dueReviewCount = flashcards.count { card ->
            card.deletedAt == 0L && card.nextReviewAt <= now &&
                card.concept != null && card.concept in names
        }
        return RelatedCounts(deckCount, dueReviewCount)
    }

    /** 截止日文案：无期限 / 今天到期 / 还剩 N 天 / 已过期 N 天。 */
    fun deadlineLabel(deadlineAt: Long, now: Long): String {
        if (deadlineAt <= 0) return "无期限"
        val dayMs = 86_400_000L
        // 按自然日差算，避免时分秒让「明天」显示成 0 天。
        val days = ((deadlineAt - now) / dayMs).toInt()
        return when {
            days > 0 -> "还剩 $days 天"
            days == 0 -> "今天到期"
            else -> "已过期 ${-days} 天"
        }
    }
}

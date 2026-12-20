package com.plenara.app.agent

import com.plenara.app.data.DeckEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.GoalEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v0.18 目标页纯逻辑：进度混合 / 子任务 / 今日抽取 / 关联计数。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoalsTest {

    private fun goal(
        id: Long = 1,
        subtasks: List<Goals.Subtask> = emptyList(),
        linked: List<String> = emptyList(),
        deadlineAt: Long = 0,
        createdAt: Long = id * 1000,
        completedAt: Long = 0,
        archived: Boolean = false,
    ) = GoalEntity(
        id = id,
        title = "目标$id",
        deadlineAt = deadlineAt,
        createdAt = createdAt,
        archived = archived,
        subtasksJson = Goals.subtasksToJson(subtasks),
        linkedConceptsJson = Goals.linkedConceptsToJson(linked),
        completedAt = completedAt,
    )

    private fun task(id: String, done: Boolean = false) =
        Goals.Subtask(id = id, title = "任务$id", done = done)

    // ---- 分类 ----

    @Test
    fun categoryWhitelist() {
        assertEquals("考试", Goals.normalizeCategory("考试"))
        assertEquals("学习", Goals.normalizeCategory("不存在的分类"))
        assertEquals("学习", Goals.normalizeCategory(null))
        assertEquals("学习", Goals.normalizeCategory("  "))
        assertEquals(6, Goals.CATEGORIES.size)
    }

    // ---- 子任务 JSON / 操作 ----

    @Test
    fun subtaskJsonRoundTripAndTolerance() {
        val original = listOf(
            Goals.Subtask("a", "做题", done = true, xpAwarded = true, doneAt = 5),
            Goals.Subtask("b", "整理"),
        )
        assertEquals(original, Goals.parseSubtasks(Goals.subtasksToJson(original)))
        assertEquals(emptyList<Goals.Subtask>(), Goals.parseSubtasks("不是JSON"))
        assertEquals(emptyList<Goals.Subtask>(), Goals.parseSubtasks("[]"))
        // 空标题行跳过、重复 id 自动改名。
        val parsed = Goals.parseSubtasks(
            """[{"id":"x","title":""},{"id":"x","title":"一"},""" +
                """{"id":"x","title":"二"}]""",
        )
        assertEquals(2, parsed.size)
        assertEquals(2, parsed.map { it.id }.distinct().size)
    }

    @Test
    fun addAndRemoveSubtask() {
        var list = emptyList<Goals.Subtask>()
        list = Goals.addSubtask(list, "  第一步 ", "s1")
        list = Goals.addSubtask(list, "", "s2")
        list = Goals.addSubtask(list, "第二步", "s1")
        assertEquals(2, list.size)
        assertEquals("第一步", list[0].title)
        assertEquals(2, list.map { it.id }.distinct().size)
        list = Goals.removeSubtask(list, list[0].id)
        assertEquals(1, list.size)
        assertEquals("第二步", list[0].title)
    }

    @Test
    fun toggleSubtaskAwardsXpOnce() {
        val start = listOf(task("a"), task("b"))
        val first = Goals.toggleSubtask(start, "a", now = 100)
        assertTrue(first.awardXp)
        assertFalse(first.allDone)
        assertTrue(first.subtasks[0].done)
        assertEquals(100L, first.subtasks[0].doneAt)

        // 取消再勾：不重复发 XP（防刷）。
        val undone = Goals.toggleSubtask(first.subtasks, "a", now = 200)
        assertFalse(undone.awardXp)
        assertFalse(undone.subtasks[0].done)
        val redone = Goals.toggleSubtask(undone.subtasks, "a", now = 300)
        assertFalse(redone.awardXp)

        val last = Goals.toggleSubtask(redone.subtasks, "b", now = 400)
        assertTrue(last.awardXp)
        assertTrue(last.allDone)
    }

    @Test
    fun linkedConceptsParseDedupCap() {
        assertEquals(
            listOf("函数", "导数"),
            Goals.parseLinkedConcepts("""["函数"," 函数 ","导数",""]"""),
        )
        assertEquals(
            emptyList<String>(),
            Goals.parseLinkedConcepts("坏JSON"),
        )
        val many = (1..30).map { "概念$it" }
        assertEquals(
            Goals.MAX_LINKED_CONCEPTS,
            Goals.parseLinkedConcepts(
                Goals.linkedConceptsToJson(many),
            ).size,
        )
    }

    // ---- 进度混合 ----

    @Test
    fun progressBlendsSubtasksAndMastery() {
        val g = goal(
            subtasks = listOf(task("a", done = true), task("b")),
            linked = listOf("函数", "自由概念"),
        )
        // 子任务 50% * 0.6 + 掌握度 80% * 0.4 = 62%（自由概念不计）。
        val progress = Goals.progress(g, mapOf("函数" to 0.8))
        assertEquals(0.62f, progress.fraction, 0.001f)
        assertEquals(62, progress.percent)
        assertEquals(1, progress.subtaskDone)
        assertEquals(2, progress.subtaskTotal)
        assertEquals(0.8f, progress.masteryAverage!!, 0.001f)
    }

    @Test
    fun progressSingleSideAndEmptyAndCompleted() {
        val onlyTasks = goal(
            subtasks = listOf(task("a", done = true), task("b"), task("c")),
        )
        assertEquals(
            1f / 3f,
            Goals.progress(onlyTasks, emptyMap()).fraction,
            0.001f,
        )
        assertNull(Goals.progress(onlyTasks, emptyMap()).masteryAverage)

        val onlyMastery = goal(linked = listOf("函数", "导数"))
        assertEquals(
            0.5f,
            Goals.progress(
                onlyMastery,
                mapOf("函数" to 0.4, "导数" to 0.6),
            ).fraction,
            0.001f,
        )

        assertEquals(
            0f,
            Goals.progress(goal(), mapOf("函数" to 1.0)).fraction,
            0.001f,
        )

        val completed = goal(
            subtasks = listOf(task("a")),
            completedAt = 999,
        )
        assertEquals(
            1f,
            Goals.progress(completed, emptyMap()).fraction,
            0.001f,
        )
        assertEquals(100, Goals.progress(completed, emptyMap()).percent)
    }

    @Test
    fun progressClampsMastery() {
        val g = goal(linked = listOf("函数"))
        assertEquals(
            1f,
            Goals.progress(g, mapOf("函数" to 1.7)).fraction,
            0.001f,
        )
    }

    // ---- 今日任务抽取 ----

    @Test
    fun todaySubtasksRoundRobinByDeadline() {
        val day = 86_400_000L
        val far = goal(
            id = 1, deadlineAt = 30 * day,
            subtasks = listOf(task("a1"), task("a2")),
        )
        val near = goal(
            id = 2, deadlineAt = 3 * day,
            subtasks = listOf(task("b1", done = true), task("b2")),
        )
        val noDeadline = goal(
            id = 3,
            subtasks = listOf(task("c1")),
        )
        val done = goal(
            id = 4, completedAt = 5,
            subtasks = listOf(task("d1")),
        )
        val archived = goal(
            id = 5, archived = true,
            subtasks = listOf(task("e1")),
        )
        val today = Goals.todaySubtasks(
            listOf(far, near, noDeadline, done, archived),
            limit = 3,
        )
        // 近期限先、轮流各取一个；已完成/归档不进今日。
        assertEquals(listOf("b2", "a1", "c1"), today.map { it.subtask.id })
        assertEquals(listOf(2L, 1L, 3L), today.map { it.goal.id })

        val more = Goals.todaySubtasks(listOf(far, near), limit = 5)
        assertEquals(listOf("b2", "a1", "a2"), more.map { it.subtask.id })
        assertTrue(Goals.todaySubtasks(listOf(far), limit = 0).isEmpty())
        assertTrue(
            Goals.todaySubtasks(
                listOf(goal(subtasks = listOf(task("x", done = true)))),
            ).isEmpty(),
        )
    }

    // ---- 关联计数 / 期限文案 ----

    @Test
    fun relatedCountsMatchDecksAndDueCards() {
        val now = 10_000L
        val decks = listOf(
            DeckEntity(
                id = 1, title = "二次函数讲义",
                createdAt = 1, updatedAt = 1,
            ),
            DeckEntity(
                id = 2, title = "英语语法",
                outlineJson = """[{"title":"定语从句"}]""",
                createdAt = 1, updatedAt = 1,
            ),
            DeckEntity(
                id = 3, title = "二次函数（已删）",
                createdAt = 1, updatedAt = 1, deletedAt = 5,
            ),
        )
        val cards = listOf(
            FlashcardEntity(
                id = 1, front = "判别式", back = "Δ",
                concept = "判别式", createdAt = 1, nextReviewAt = 5_000,
            ),
            FlashcardEntity(
                id = 2, front = "图像", back = "抛物线",
                concept = "二次函数图像", createdAt = 1,
                nextReviewAt = 99_000,
            ),
            FlashcardEntity(
                id = 3, front = "无关", back = "x",
                concept = "被动语态", createdAt = 1, nextReviewAt = 5_000,
            ),
        )
        val counts = Goals.relatedCounts(
            listOf("二次函数", "判别式", "二次函数图像"),
            decks, cards, now,
        )
        assertEquals(1, counts.deckCount)
        assertEquals(1, counts.dueReviewCount)
        assertEquals(
            Goals.RelatedCounts(0, 0),
            Goals.relatedCounts(emptyList(), decks, cards, now),
        )
    }

    @Test
    fun deadlineLabels() {
        val day = 86_400_000L
        val now = 100 * day
        assertEquals("无期限", Goals.deadlineLabel(0, now))
        assertEquals("还剩 7 天", Goals.deadlineLabel(now + 7 * day, now))
        assertEquals("今天到期", Goals.deadlineLabel(now + day / 2, now))
        assertEquals("已过期 2 天", Goals.deadlineLabel(now - 2 * day, now))
    }

    @Test
    fun activeAndCompletedStates() {
        assertTrue(Goals.isActive(goal()))
        assertTrue(Goals.isCompleted(goal(completedAt = 1)))
        assertFalse(Goals.isActive(goal(completedAt = 1)))
        assertFalse(Goals.isActive(goal(archived = true)))
        assertFalse(
            Goals.isCompleted(goal(completedAt = 1, archived = true)),
        )
    }
}

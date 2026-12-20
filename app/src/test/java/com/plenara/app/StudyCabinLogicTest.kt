package com.plenara.app

import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.DeckEntity
import com.plenara.app.ui.StudyCabinLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyCabinLogicTest {
    @Test
    fun greetingByHour() {
        assertEquals("早上好", StudyCabinLogic.greetingForHour(8))
        assertEquals("中午好", StudyCabinLogic.greetingForHour(12))
        assertEquals("下午好", StudyCabinLogic.greetingForHour(15))
        assertEquals("晚上好", StudyCabinLogic.greetingForHour(21))
    }

    @Test
    fun latestDeckSkipsTrashAndProgressClamps() {
        val old = deck(id = 1, updatedAt = 10, pages = 2, outline = 4)
        val trashed = deck(id = 2, updatedAt = 30, pages = 4, outline = 4)
            .copy(deletedAt = 99)
        val latest = deck(id = 3, updatedAt = 20, pages = 9, outline = 4)
        assertEquals(3L, StudyCabinLogic.latestDeck(listOf(old, trashed, latest))?.id)
        assertEquals(1f, StudyCabinLogic.deckProgress(latest), 0.001f)
        assertEquals(0.5f, StudyCabinLogic.deckProgress(old), 0.001f)
    }

    @Test
    fun learningPathUsesRealMasteryStates() {
        val path = StudyCabinLogic.learningPath(
            listOf(
                ConceptEntity(name = "受力分析", mastery = 0.86),
                ConceptEntity(name = "牛顿第二定律", mastery = 0.62),
                ConceptEntity(name = "曲线运动", mastery = 0.20),
            ),
        )
        assertEquals(3, path.size)
        assertEquals(StudyCabinLogic.PathState.MASTERED, path[0].state)
        assertEquals("牛顿第二定律", path[1].title)
        assertEquals(StudyCabinLogic.PathState.CURRENT, path[1].state)
        assertEquals(StudyCabinLogic.PathState.LOCKED, path[2].state)
        assertTrue(StudyCabinLogic.learningPath(emptyList()).isEmpty())
    }

    private fun deck(id: Long, updatedAt: Long, pages: Int, outline: Int) =
        DeckEntity(
            id = id,
            title = "课程$id",
            outlineJson = titles(outline),
            pagesJson = titles(pages),
            createdAt = 1,
            updatedAt = updatedAt,
        )

    private fun titles(count: Int): String =
        (1..count).joinToString(prefix = "[", postfix = "]") {
            "{\"title\":\"第${it}节\"}"
        }
}

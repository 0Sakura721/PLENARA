package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassroomTest {

    private fun deck(pages: Int) = DeckData(
        title = "等差数列",
        slides = (1..pages).map {
            SlideData("第${it}节", "正文$it", "备注$it")
        },
    )

    @Test
    fun planPhasesInOrderWithInteraction() {
        val plan = Classroom.plan(deck(4))
        assertEquals(ClassroomPhase.INTRO, plan.first().phase)
        assertEquals(ClassroomPhase.SUMMARY, plan.last().phase)
        assertEquals(
            ClassroomPhase.QUIZ,
            plan[plan.lastIndex - 1].phase,
        )
        assertEquals(
            4,
            plan.count { it.phase == ClassroomPhase.LECTURE },
        )
        // Interaction after slide 2, none after the last slide.
        val interactions = plan.filter {
            it.phase == ClassroomPhase.INTERACTION
        }
        assertEquals(1, interactions.size)
        assertEquals(1, interactions.single().slideIndex)
        assertEquals(
            listOf(
                ClassroomPhase.INTRO,
                ClassroomPhase.LECTURE,
                ClassroomPhase.INTERACTION,
                ClassroomPhase.QUIZ,
                ClassroomPhase.SUMMARY,
            ),
            Classroom.phasesOf(plan),
        )
    }

    @Test
    fun planSingleSlideStillInteracts() {
        val plan = Classroom.plan(deck(1))
        assertEquals(
            listOf(
                ClassroomPhase.INTRO,
                ClassroomPhase.LECTURE,
                ClassroomPhase.INTERACTION,
                ClassroomPhase.QUIZ,
                ClassroomPhase.SUMMARY,
            ),
            plan.map { it.phase },
        )
    }

    @Test
    fun planEmptyDeckDoesNotCrash() {
        val plan = Classroom.plan(DeckData("空", emptyList()))
        assertEquals(ClassroomPhase.INTRO, plan.first().phase)
        assertEquals(ClassroomPhase.SUMMARY, plan.last().phase)
        assertEquals(
            0,
            plan.count { it.phase == ClassroomPhase.LECTURE },
        )
    }

    @Test
    fun classmateThrottle() {
        val plan = Classroom.plan(deck(6))
        val lectureIdx = plan.indexOfFirst {
            it.phase == ClassroomPhase.LECTURE
        }
        assertTrue(
            Classroom.shouldClassmateSpeak(
                plan, lectureIdx, -1, 0, enabled = true,
            ),
        )
        // Disabled switch silences classmates entirely.
        assertFalse(
            Classroom.shouldClassmateSpeak(
                plan, lectureIdx, -1, 0, enabled = false,
            ),
        )
        // Too soon after the last line.
        assertFalse(
            Classroom.shouldClassmateSpeak(
                plan, lectureIdx + 1, lectureIdx, 1, enabled = true,
            ),
        )
        // Per-lesson cap.
        assertFalse(
            Classroom.shouldClassmateSpeak(
                plan,
                lectureIdx,
                -1,
                Classroom.MAX_CLASSMATE_LINES,
                enabled = true,
            ),
        )
        // Never during intro / quiz / summary.
        assertFalse(
            Classroom.shouldClassmateSpeak(plan, 0, -1, 0, true),
        )
        assertFalse(
            Classroom.shouldClassmateSpeak(
                plan, plan.lastIndex, -1, 0, true,
            ),
        )
    }

    @Test
    fun classmateRosterClampsAndRotates() {
        assertEquals(1, Classroom.classmates(0).size)
        assertEquals(3, Classroom.classmates(9).size)
        assertEquals("小满", Classroom.classmates(2).first().name)
        val roster = Classroom.classmates(2)
        assertEquals("小满", Classroom.classmateFor(roster, 0)?.name)
        assertEquals("阿澈", Classroom.classmateFor(roster, 1)?.name)
        assertEquals("小满", Classroom.classmateFor(roster, 2)?.name)
        assertNull(Classroom.classmateFor(emptyList(), 0))
    }

    @Test
    fun parseOneLineCleansModelJunk() {
        assertEquals(
            "为什么公差可以是零？",
            Classroom.parseOneLine("小满：为什么公差可以是零？"),
        )
        assertEquals(
            "先看定义",
            Classroom.parseOneLine("「先看定义」\n多余的第二行"),
        )
        assertNull(Classroom.parseOneLine(null))
        assertNull(Classroom.parseOneLine("   "))
        assertNull(Classroom.parseOneLine("好"))
        val long = Classroom.parseOneLine("字".repeat(200), maxChars = 50)
        assertTrue(long != null && long.length <= 51)
    }

    @Test
    fun fallbacksAreUsableWithoutModel() {
        val intro = Classroom.introLine(deck(3), "明衡")
        assertTrue(intro.contains("等差数列"))
        assertTrue(intro.contains("明衡"))
        assertTrue(
            Classroom.interactionFallback(deck(1).slides.single())
                .contains("第1节"),
        )
        val summary = Classroom.summaryFallback(
            deck(2),
            answers = listOf(
                ClassroomAnswer("问", "答", "点评"),
            ),
            outcomes = listOf(
                ClassroomQuizOutcome("题一", true, 1.0),
                ClassroomQuizOutcome("题二", false, 0.0),
            ),
        )
        assertTrue(summary.contains("1/2"))
        assertTrue(summary.contains("题二"))
    }

    @Test
    fun recordMarkdownHasAllSections() {
        val record = Classroom.recordMarkdown(
            deck = deck(2),
            teacherName = "明衡",
            answers = listOf(
                ClassroomAnswer("为什么？", "因为定义", "答得对"),
            ),
            outcomes = listOf(
                ClassroomQuizOutcome("错题一", false, 0.0, "等差"),
            ),
            classmateLines = listOf("小满" to "我有个问题"),
            summaryText = "总结正文",
        )
        assertTrue(record.contains("课堂纪要"))
        assertTrue(record.contains("要点主线"))
        assertTrue(record.contains("我的回答"))
        assertTrue(record.contains("因为定义"))
        assertTrue(record.contains("错题"))
        assertTrue(record.contains("错题一"))
        assertTrue(record.contains("小满：我有个问题"))
        assertTrue(record.contains("总结正文"))
    }

    @Test
    fun promptsCarryContext() {
        val slide = deck(1).slides.single()
        assertTrue(
            Classroom.classmatePrompt(
                Classroom.CLASSMATES.first(),
                "等差数列",
                slide,
            ).contains("小满"),
        )
        assertTrue(
            Classroom.teacherAnswerPrompt(
                "明衡",
                "等差数列",
                slide,
                "公差能为零吗？",
            ).contains("公差能为零吗？"),
        )
        assertTrue(
            Classroom.quizPrompt(deck(2), 3).contains("plenara-quiz"),
        )
        assertTrue(
            Classroom.summaryPrompt(
                deck(2),
                emptyList(),
                emptyList(),
            ).contains("plenara-cards"),
        )
    }
}

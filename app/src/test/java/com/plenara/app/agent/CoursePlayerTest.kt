package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoursePlayerTest {

    private fun slide(
        script: List<SlideScriptStep> = emptyList(),
        note: String = "",
    ) = SlideData(
        title = "标题",
        body = "第一段。\n\n第二段 \$x^2\$。",
        note = note,
        script = script,
    )

    @Test
    fun elementsTitleThenParagraphs() {
        assertEquals(
            listOf("标题", "第一段。", "第二段 \$x^2\$。"),
            CoursePlayer.elementsOf(slide()),
        )
        assertEquals(
            listOf("只有正文"),
            CoursePlayer.elementsOf(SlideData("", "只有正文", "")),
        )
    }

    @Test
    fun scriptedStepsClampFocus() {
        val steps = CoursePlayer.stepsForSlide(
            2,
            slide(
                script = listOf(
                    SlideScriptStep(0, "先看标题"),
                    SlideScriptStep(99, "再看公式"),
                    SlideScriptStep(1, "  "),
                ),
            ),
        )
        assertEquals(2, steps.size)
        assertEquals(2, steps[0].page)
        assertEquals(0, steps[0].focus)
        assertEquals(2, steps[1].focus)
    }

    @Test
    fun legacyNoteDistributedAcrossElements() {
        val steps = CoursePlayer.stepsForSlide(
            0,
            slide(note = "第一句。第二句。第三句。"),
        )
        assertEquals(3, steps.size)
        assertEquals(listOf(0, 1, 2), steps.map { it.focus })
        assertTrue(steps.all { it.say.isNotBlank() })
    }

    @Test
    fun legacyNoNoteSpeaksElements() {
        val steps = CoursePlayer.stepsForSlide(0, slide())
        assertEquals(3, steps.size)
        assertEquals("标题", steps[0].say)
        assertTrue(steps[2].say.contains("x^2"))
        assertTrue(!steps[2].say.contains("$"))
    }

    @Test
    fun timelineSkipsBlankSlidesAndSeeks() {
        val deck = DeckData(
            title = "课",
            slides = listOf(slide(), SlideData("", "", ""), slide()),
        )
        val steps = CoursePlayer.timeline(deck)
        assertEquals(6, steps.size)
        assertEquals(3, CoursePlayer.firstStepOfPage(steps, 2))
        assertEquals(-1, CoursePlayer.firstStepOfPage(steps, 1))
        assertEquals(4, CoursePlayer.stepForElement(steps, 2, 1))
        assertEquals(0.5f, CoursePlayer.progress(2, 6), 1e-6f)
        assertEquals(0f, CoursePlayer.progress(0, 0), 1e-6f)
    }

    @Test
    fun parseDeckReadsScript() {
        val deck = BlockParser.parseDeck(
            """{"title":"课","slides":[{"title":"页","body":"段一\n\n段二",""" +
                """"note":"备注","script":[{"focus":0,"say":"讲标题"},""" +
                """{"focus":2,"say":"讲段二"},{"say":"无 focus 默认顺序"}]}]}""",
        )
        val script = deck!!.slides[0].script
        assertEquals(3, script.size)
        assertEquals(2, script[1].focus)
        assertEquals("讲段二", script[1].say)
    }
}

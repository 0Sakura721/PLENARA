package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * VideoPlan 纯 JVM 测试：封面+逐页时间轴、旁白时长估计/音频时长优先/
 * 固定时长、帧数、按时间定位页面、文本换行。编码层（MediaCodec）
 * 不在此测。
 */
class VideoExportPlanTest {

    private fun slide(
        title: String = "标题",
        body: String = "正文",
        note: String = "",
        script: List<SlideScriptStep> = emptyList(),
    ) = SlideData(title = title, body = body, note = note, script = script)

    private fun deck(slides: List<SlideData>) =
        DeckData(title = "光合作用", slides = slides)

    @Test
    fun planStartsWithCoverThenSlides() {
        val plan = VideoPlan.plan(deck(listOf(slide(), slide())))
        assertEquals(3, plan.size)
        assertTrue(plan[0].isCover)
        assertEquals("光合作用", plan[0].title)
        assertEquals(VideoPlan.COVER_MS, plan[0].durationMs)
        assertEquals(0L, plan[0].startMs)
        assertEquals(VideoPlan.COVER_MS, plan[1].startMs)
        assertEquals(
            plan[1].startMs + plan[1].durationMs,
            plan[2].startMs,
        )
        assertEquals(
            plan[2].startMs + plan[2].durationMs,
            VideoPlan.totalMs(plan),
        )
    }

    @Test
    fun blankNarrationUsesFixedDuration() {
        val plan = VideoPlan.plan(deck(listOf(slide(note = ""))))
        assertEquals(VideoPlan.FIXED_SLIDE_MS, plan[1].durationMs)
        assertEquals(
            VideoPlan.FIXED_SLIDE_MS,
            VideoPlan.estimateNarrationMs("   "),
        )
    }

    @Test
    fun narrationEstimateScalesWithLengthAndClamps() {
        // 42 chars at ~4.2 chars/sec = 10s.
        assertEquals(10_000L, VideoPlan.estimateNarrationMs("字".repeat(42)))
        // Short narration still gets the fixed minimum slot.
        assertEquals(
            VideoPlan.FIXED_SLIDE_MS,
            VideoPlan.estimateNarrationMs("你好"),
        )
        // Very long narration clamps at 60s.
        assertEquals(
            60_000L,
            VideoPlan.estimateNarrationMs("字".repeat(10_000)),
        )
        // Whitespace does not count.
        assertEquals(
            VideoPlan.estimateNarrationMs("字".repeat(42)),
            VideoPlan.estimateNarrationMs("字 ".repeat(42)),
        )
    }

    @Test
    fun audioDurationWinsOverEstimateWithTail() {
        val longNote = "字".repeat(420) // would estimate 60s (clamped)
        val plan = VideoPlan.plan(
            deck(listOf(slide(note = longNote))),
            audioDurationsMs = listOf(8_000L),
        )
        assertEquals(8_000L + VideoPlan.AUDIO_TAIL_MS, plan[1].durationMs)
    }

    @Test
    fun missingAudioFallsBackToEstimatePerSlide() {
        val plan = VideoPlan.plan(
            deck(
                listOf(
                    slide(note = "字".repeat(42)),
                    slide(note = ""),
                    slide(note = "字".repeat(84)),
                ),
            ),
            audioDurationsMs = listOf(null, 6_000L),
        )
        assertEquals(10_000L, plan[1].durationMs)
        assertEquals(6_000L + VideoPlan.AUDIO_TAIL_MS, plan[2].durationMs)
        assertEquals(20_000L, plan[3].durationMs)
    }

    @Test
    fun narrationPrefersScriptOverNote() {
        val withScript = slide(
            note = "讲授词",
            script = listOf(
                SlideScriptStep(focus = 0, say = "先看标题"),
                SlideScriptStep(focus = 1, say = "再看正文"),
            ),
        )
        assertEquals("先看标题 再看正文", VideoPlan.narrationFor(withScript))
        assertEquals("讲授词", VideoPlan.narrationFor(slide(note = "讲授词")))
        assertEquals("", VideoPlan.narrationFor(slide()))
    }

    @Test
    fun planCapsSlideCount() {
        val many = List(VideoPlan.MAX_VIDEO_SLIDES + 30) { slide() }
        val plan = VideoPlan.plan(deck(many))
        assertEquals(VideoPlan.MAX_VIDEO_SLIDES + 1, plan.size)
    }

    @Test
    fun frameCountsCoverDuration() {
        assertEquals(10L, VideoPlan.frameCount(1_000L, fps = 10))
        assertEquals(11L, VideoPlan.frameCount(1_050L, fps = 10))
        assertEquals(1L, VideoPlan.frameCount(0L, fps = 10))
        val plan = VideoPlan.plan(deck(listOf(slide())))
        // Cover 2.5s at 10fps = 25 frames; fixed slide 4s = 40.
        assertEquals(25L, VideoPlan.slideFrameCount(plan[0]))
        assertEquals(40L, VideoPlan.slideFrameCount(plan[1]))
    }

    @Test
    fun slideIndexAtFindsVisibleSlide() {
        val plan = VideoPlan.plan(deck(listOf(slide(), slide())))
        assertEquals(0, VideoPlan.slideIndexAt(plan, 0L))
        assertEquals(0, VideoPlan.slideIndexAt(plan, VideoPlan.COVER_MS - 1))
        assertEquals(1, VideoPlan.slideIndexAt(plan, VideoPlan.COVER_MS))
        assertEquals(2, VideoPlan.slideIndexAt(plan, VideoPlan.totalMs(plan)))
        assertEquals(-1, VideoPlan.slideIndexAt(emptyList(), 0L))
    }

    @Test
    fun wrapTextBreaksCjkByCharacter() {
        // Each char measures 10 wide; line holds 3 chars.
        val lines = VideoPlan.wrapText("一二三四五六七", 30f) {
            it.length * 10f
        }
        assertEquals(listOf("一二三", "四五六", "七"), lines)
    }

    @Test
    fun wrapTextKeepsLatinWordsTogether() {
        val lines = VideoPlan.wrapText("hello world again", 55f) {
            it.length * 10f
        }
        assertEquals(listOf("hello", "world", "again"), lines)
    }

    @Test
    fun wrapTextHardBreaksOverlongWordAndHonorsNewlines() {
        val lines = VideoPlan.wrapText("abcdefghij\n第二行", 30f) {
            it.length * 10f
        }
        assertEquals(listOf("abc", "def", "ghi", "j", "第二行"), lines)
    }

    @Test
    fun wrapTextEmptyAndBlankLines() {
        assertEquals(listOf(""), VideoPlan.wrapText("", 100f) { 0f })
        val lines = VideoPlan.wrapText("甲\n\n乙", 100f) { it.length * 10f }
        assertEquals(listOf("甲", "", "乙"), lines)
    }

    @Test
    fun planParagraphsComeFromDeckExport() {
        val plan = VideoPlan.plan(
            deck(
                listOf(
                    slide(
                        body = "导语\n\n- 要点一\n- 要点二",
                    ),
                ),
            ),
        )
        val paragraphs = plan[1].paragraphs
        assertEquals(3, paragraphs.size)
        assertEquals("导语", paragraphs[0].text)
        assertTrue(paragraphs[1].bullet)
        assertEquals("要点二", paragraphs[2].text)
    }
}

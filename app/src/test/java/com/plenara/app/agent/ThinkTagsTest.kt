package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkTagsTest {
    @Test
    fun splitsClosedThinkBlock() {
        val (visible, reasoning) = ThinkTags.split(
            "<think>排版：先讲定义，不要给 memory 块</think>正式回答",
        )
        assertEquals("正式回答", visible)
        assertTrue(reasoning.contains("排版"))
    }

    @Test
    fun splitsUnclosedThinkBlock() {
        val (visible, reasoning) = ThinkTags.split("开头<think>还没想完")
        assertEquals("开头", visible)
        assertEquals("还没想完", reasoning)
    }

    @Test
    fun plainContentUntouched() {
        val (visible, reasoning) = ThinkTags.split("普通回答 a_{n+1}")
        assertEquals("普通回答 a_{n+1}", visible)
        assertEquals("", reasoning)
    }

    @Test
    fun cacheHitRateUnknownIsNull() {
        assertNull(DeepSeek.cacheHitRate(0, 0))
        assertEquals("0.0%", DeepSeek.cacheHitRate(0, 2100))
        assertEquals("50%", DeepSeek.cacheHitRate(100, 100))
        assertEquals("0.5%", DeepSeek.cacheHitRate(10, 1990))
    }
}

package com.plenara.app

import com.plenara.app.agent.DeepSeek
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * DeepSeek 家族适配纯函数（该文件无 HTTP 错误映射 API，
 * 错误处理在调用方；此处覆盖端点识别/退役模型/思考档位/token 格式化）。
 */
class DeepSeekTest {

    private lateinit var previousLocale: Locale

    @Before
    fun pinLocale() {
        // formatTokens 用 String.format（默认 Locale），钉住以免小数点变逗号。
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }

    @Test
    fun isDeepSeek_officialHostsOnly() {
        assertTrue(DeepSeek.isDeepSeek("https://api.deepseek.com"))
        assertTrue(DeepSeek.isDeepSeek("https://api.deepseek.com/v1"))
        assertTrue(DeepSeek.isDeepSeek("  https://API.DEEPSEEK.COM  "))
        assertTrue(DeepSeek.isDeepSeek("https://foo.deepseek.com"))
        // 裸域名、仿冒后缀、畸形输入都不算。
        assertFalse(DeepSeek.isDeepSeek("https://deepseek.com"))
        assertFalse(DeepSeek.isDeepSeek("https://api.deepseek.com.evil.com"))
        assertFalse(DeepSeek.isDeepSeek("https://notdeepseek.com"))
        assertFalse(DeepSeek.isDeepSeek(""))
        assertFalse(DeepSeek.isDeepSeek("不是地址"))
        assertFalse(DeepSeek.isDeepSeek("api.deepseek.com"))
    }

    @Test
    fun retiredModels_replacementMapping() {
        assertTrue(DeepSeek.isRetiredModel("deepseek-chat"))
        assertTrue(DeepSeek.isRetiredModel(" DeepSeek-Reasoner "))
        assertFalse(DeepSeek.isRetiredModel(DeepSeek.MODEL_FLASH))
        assertFalse(DeepSeek.isRetiredModel(""))
        assertEquals(DeepSeek.MODEL_FLASH, DeepSeek.replacementFor("deepseek-chat"))
        assertEquals(DeepSeek.MODEL_PRO, DeepSeek.replacementFor("DEEPSEEK-REASONER"))
        assertNull(DeepSeek.replacementFor(DeepSeek.MODEL_PRO))
        assertNull(DeepSeek.replacementFor("gpt-unknown"))
    }

    @Test
    fun familyModelAndDisplayName_fallbackToRawId() {
        assertEquals("深度求索 Flash", DeepSeek.familyModel("deepseek-flash")!!.name)
        assertEquals("深度求索 Pro", DeepSeek.familyModel(" DeepSeek-V4-Pro ")!!.name)
        assertNull(DeepSeek.familyModel("deepseek-chat"))
        assertEquals("深度求索 Flash", DeepSeek.displayName(DeepSeek.MODEL_FLASH))
        // 未知模型原样显示（含大小写与空白不做改写）。
        assertEquals("Custom-Model", DeepSeek.displayName("Custom-Model"))
        assertEquals(
            listOf(DeepSeek.MODEL_FLASH, DeepSeek.MODEL_PRO),
            DeepSeek.FAMILY.map { it.id },
        )
        assertEquals(setOf("deep", "drill", "exam"), DeepSeek.ESCALATE_MODES)
    }

    @Test
    fun thinkingLevels_labelsAndEnabled() {
        assertEquals("关", DeepSeek.thinkingLabel(DeepSeek.THINKING_OFF))
        assertEquals("低", DeepSeek.thinkingLabel(DeepSeek.THINKING_LOW))
        assertEquals("高", DeepSeek.thinkingLabel(DeepSeek.THINKING_HIGH))
        assertEquals("最高", DeepSeek.thinkingLabel(DeepSeek.THINKING_MAX))
        // 未知档位按「高」兜底且视为开启。
        assertEquals("高", DeepSeek.thinkingLabel("turbo"))
        assertFalse(DeepSeek.thinkingEnabled(DeepSeek.THINKING_OFF))
        assertTrue(DeepSeek.thinkingEnabled(DeepSeek.THINKING_LOW))
        assertTrue(DeepSeek.thinkingEnabled("turbo"))
        assertEquals(4, DeepSeek.THINKING_LEVELS.size)
    }

    @Test
    fun effectiveMaxTokens_thinkingFloor() {
        // 0/负数 = 省略字段，不被思考下限抬起。
        assertEquals(0, DeepSeek.effectiveMaxTokens(0, DeepSeek.THINKING_MAX))
        assertEquals(0, DeepSeek.effectiveMaxTokens(-100, DeepSeek.THINKING_HIGH))
        // 关思考时原样。
        assertEquals(100, DeepSeek.effectiveMaxTokens(100, DeepSeek.THINKING_OFF))
        // 低档下限 8192，高/最高（及未知档）下限 16384。
        assertEquals(8192, DeepSeek.effectiveMaxTokens(100, DeepSeek.THINKING_LOW))
        assertEquals(9000, DeepSeek.effectiveMaxTokens(9000, DeepSeek.THINKING_LOW))
        assertEquals(16384, DeepSeek.effectiveMaxTokens(100, DeepSeek.THINKING_HIGH))
        assertEquals(16384, DeepSeek.effectiveMaxTokens(100, DeepSeek.THINKING_MAX))
        assertEquals(16384, DeepSeek.effectiveMaxTokens(100, "turbo"))
        assertEquals(20000, DeepSeek.effectiveMaxTokens(20000, DeepSeek.THINKING_MAX))
    }

    @Test
    fun formatTokens_compactUnits() {
        assertEquals("0", DeepSeek.formatTokens(0))
        assertEquals("950", DeepSeek.formatTokens(950))
        assertEquals("999", DeepSeek.formatTokens(999))
        assertEquals("1.0k", DeepSeek.formatTokens(1000))
        assertEquals("12.3k", DeepSeek.formatTokens(12_345))
        assertEquals("100k", DeepSeek.formatTokens(100_000))
        assertEquals("999k", DeepSeek.formatTokens(999_999))
        assertEquals("1.00M", DeepSeek.formatTokens(1_000_000))
        assertEquals("1.23M", DeepSeek.formatTokens(1_234_567))
    }

    @Test
    fun cacheHitRate_percentOrNullWhenUnknown() {
        assertNull(DeepSeek.cacheHitRate(0, 0))
        assertNull(DeepSeek.cacheHitRate(-1, 0))
        assertEquals("25%", DeepSeek.cacheHitRate(1, 3))
        // 向下取整，不四舍五入。
        assertEquals("66%", DeepSeek.cacheHitRate(2, 1))
        assertEquals("100%", DeepSeek.cacheHitRate(10, 0))
        // 10% 以下保留一位小数。
        assertEquals("0.0%", DeepSeek.cacheHitRate(0, 10))
    }
}

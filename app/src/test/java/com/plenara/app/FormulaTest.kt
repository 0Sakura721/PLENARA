package com.plenara.app

import com.plenara.app.ui.estimateFormulaSizeEm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Formula.kt 唯一非 Compose 公开面 estimateFormulaSizeEm（internal，
 * 单测为 friend module 可见）：解析成功走 measureEm，
 * 空/过长/畸形走文本长度兜底。Diagram.kt 解析全为 private、
 * 仅 @Composable DiagramView 公开，无法纯 JVM 测，跳过（见交付说明）。
 */
class FormulaTest {

    @Test
    fun emptyAndBlank_fallBackToLengthEstimate() {
        // 空串：长度估计 0 钳到 1em，高度固定 1.2em。
        assertEquals(1f, estimateFormulaSizeEm("").first, 1e-6f)
        assertEquals(1.2f, estimateFormulaSizeEm("").second, 1e-6f)
        // 纯空白 trim 后为空，但兜底按原始长度算：3*0.5=1.5。
        assertEquals(1.5f, estimateFormulaSizeEm("   ").first, 1e-6f)
        assertEquals(1.2f, estimateFormulaSizeEm("   ").second, 1e-6f)
    }

    @Test
    fun malformed_fallsBackInsteadOfCrashing() {
        // 未闭合分组、脚本缺参数、多余右花括号都解析失败走兜底。
        // 解析器对未闭合分组宽容处理：只要尺寸有限为正、不崩。
        val (w, h) = estimateFormulaSizeEm("x^{")
        assertTrue(w.isFinite() && w > 0f && h.isFinite() && h > 0f)
        assertEquals(1f, estimateFormulaSizeEm("x^").first, 1e-6f)
        assertEquals(1f, estimateFormulaSizeEm("}").first, 1e-6f)
        // 嵌套过深（>28 层）同样兜底且宽度钳到 40em。
        val deep = "{".repeat(40) + "x" + "}".repeat(40)
        assertEquals(40f, estimateFormulaSizeEm(deep).first, 1e-6f)
    }

    @Test
    fun tooLong_fallsBackWithClampedWidth() {
        val long = "x".repeat(3000)
        assertEquals(40f, estimateFormulaSizeEm(long).first, 1e-6f)
        assertEquals(1.2f, estimateFormulaSizeEm(long).second, 1e-6f)
    }

    @Test
    fun plainText_measuredByGlyphWidths() {
        // 单字母宽 0.56 钳到下限 0.6，高 1.12。
        assertEquals(0.6f, estimateFormulaSizeEm("x").first, 1e-6f)
        assertEquals(1.12f, estimateFormulaSizeEm("x").second, 1e-6f)
        // 三位数字：3*0.52=1.56。
        assertEquals(1.56f, estimateFormulaSizeEm("123").first, 1e-4f)
        // CJK 字符按 1em。
        assertEquals(1f, estimateFormulaSizeEm("中").first, 1e-6f)
        // x + y：0.56 + (0.28+0.72+0.28) + 0.56 = 2.4。
        assertEquals(2.4f, estimateFormulaSizeEm("x+y").first, 1e-4f)
        // 更长的公式更宽。
        assertTrue(estimateFormulaSizeEm("xxxx").first > estimateFormulaSizeEm("x").first)
    }

    @Test
    fun fractionAndSqrt_areTallerThanPlain() {
        val frac = estimateFormulaSizeEm("\\frac{1}{2}")
        // 高 (1.12+1.12)*0.84+0.28 ≈ 2.16；宽 0.52*0.84+0.55 ≈ 0.99。
        assertEquals(2.1616f, frac.second, 1e-3f)
        assertEquals(0.9868f, frac.first, 1e-3f)
        val sqrt = estimateFormulaSizeEm("\\sqrt{x}")
        assertEquals(1.28f, sqrt.first, 1e-4f)
        assertEquals(1.42f, sqrt.second, 1e-4f)
        assertTrue(frac.second > estimateFormulaSizeEm("x").second)
    }

    @Test
    fun scripts_addWidthAndHeight() {
        val plain = estimateFormulaSizeEm("x")
        val sup = estimateFormulaSizeEm("x^2")
        assertTrue(sup.first > plain.first)
        assertTrue(sup.second > plain.second)
        val both = estimateFormulaSizeEm("x_i^2")
        assertTrue(both.first >= sup.first)
        // 结果始终落在钳制区间内。
        val big = estimateFormulaSizeEm("\\frac{\\frac{1}{2}}{\\frac{3}{4}}")
        assertTrue(big.first in 0.6f..42f)
        assertTrue(big.second in 1.05f..7f)
        assertTrue(big.second > estimateFormulaSizeEm("\\frac{1}{2}").second)
    }
}

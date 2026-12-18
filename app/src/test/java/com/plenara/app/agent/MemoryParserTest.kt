package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

/**
 * stripForDisplay is pure regex and fully testable on the JVM.
 * parse() uses org.json, which is an Android stub in JVM unit tests
 * (its methods throw; parse catches that and returns empty, same as for
 * malformed JSON on device). Valid-block parse tests are therefore
 * @Ignore'd until a real org.json is added as a test dependency.
 */
class MemoryParserTest {

    private fun block(json: String) = "```plenara-memory\n$json\n```"

    // ---- stripForDisplay ----

    @Test
    fun stripWithoutBlockReturnsTrimmedText() {
        assertEquals("你好，世界", MemoryParser.stripForDisplay("你好，世界"))
        assertEquals("hello", MemoryParser.stripForDisplay("  hello  "))
        assertEquals("", MemoryParser.stripForDisplay(""))
        assertEquals("", MemoryParser.stripForDisplay("   \n  "))
    }

    @Test
    fun stripRemovesBlockKeepingSurroundingText() {
        val text = "前文\n" + block("""{"concepts":[]}""") + "\n后文"
        assertEquals("前文\n\n后文", MemoryParser.stripForDisplay(text))
    }

    @Test
    fun stripRemovesMultipleBlocks() {
        val text = "A\n" + block("{}") + "\nB\n" + block("{}") + "\nC"
        assertEquals("A\n\nB\n\nC", MemoryParser.stripForDisplay(text))
    }

    @Test
    fun stripBlockOnlyTextBecomesEmpty() {
        assertEquals("", MemoryParser.stripForDisplay(block("""{"concepts":[]}""")))
        assertEquals("", MemoryParser.stripForDisplay("\n" + block("{}") + "\n"))
    }

    @Test
    fun stripLeavesUnterminatedBlockAndOtherCodeFencesAlone() {
        val unterminated = "A\n```plenara-memory\n{}"
        assertEquals(unterminated, MemoryParser.stripForDisplay(unterminated))

        val otherFence = "看代码：\n```kotlin\nval x = 1\n```"
        assertEquals(otherFence, MemoryParser.stripForDisplay(otherFence))
    }

    @Test
    fun stripHandlesMultilineJsonInsideBlock() {
        val text = "讲解\n" + block("{\n  \"concepts\": [\n    {\"name\": \"函数\"}\n  ]\n}") + "\n结束"
        assertEquals("讲解\n\n结束", MemoryParser.stripForDisplay(text))
    }

    // ---- parse: no / malformed block (same result on JVM stub and device) ----

    @Test
    fun parseWithoutBlockReturnsEmpty() {
        assertTrue(MemoryParser.parse("").isEmpty())
        assertTrue(MemoryParser.parse("普通回复，没有记忆块").isEmpty())
        assertTrue(MemoryParser.parse("```kotlin\n{}\n```").isEmpty())
    }

    @Test
    fun parseMalformedBlockReturnsEmpty() {
        assertTrue(MemoryParser.parse(block("not json")).isEmpty())
        assertTrue(MemoryParser.parse(block("")).isEmpty())
        assertTrue(MemoryParser.parse(block("[]")).isEmpty())
        assertTrue(MemoryParser.parse(block("{}")).isEmpty())
        // unterminated block is not a block at all
        assertTrue(MemoryParser.parse("```plenara-memory\n{}").isEmpty())
    }

    // ---- parse: valid blocks (needs real org.json) ----

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseValidConceptUpdate() {
        val updates = MemoryParser.parse(
            "讲解完成\n" + block(
                """{"concepts":[{"name":" 二次函数 ","mastery":0.8,"misconception":"顶点公式记混","reviewInDays":3,"relations":["函数图像","二次函数","  ","配方法"]}]}""",
            ),
        )
        assertEquals(1, updates.size)
        val update = updates[0]
        assertEquals("二次函数", update.name)
        assertEquals(0.8, update.mastery, 1e-9)
        assertEquals("顶点公式记混", update.misconception)
        assertEquals(3, update.reviewInDays)
        // self-relation and blanks are filtered out
        assertEquals(listOf("函数图像", "配方法"), update.relations)
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseClampsMasteryAndReviewDays() {
        val updates = MemoryParser.parse(
            block(
                """{"concepts":[""" +
                    """{"name":"a","mastery":1.5,"reviewInDays":999},""" +
                    """{"name":"b","mastery":-0.2,"reviewInDays":0},""" +
                    """{"name":"c","mastery":0.5}]}""",
            ),
        )
        assertEquals(3, updates.size)
        assertEquals(1.0, updates[0].mastery, 1e-9)
        assertEquals(60, updates[0].reviewInDays)
        assertEquals(0.0, updates[1].mastery, 1e-9)
        assertEquals(1, updates[1].reviewInDays)
        assertEquals(1, updates[2].reviewInDays) // default when absent
        assertTrue(updates[2].relations.isEmpty())
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseSkipsNamelessOrMasterylessConcepts() {
        val updates = MemoryParser.parse(
            block(
                """{"concepts":[{"name":"","mastery":0.5},{"name":"  ","mastery":0.5},""" +
                    """{"name":"无掌握度"},{"mastery":0.5},""" +
                    """{"name":"有效","mastery":0.5}]}""",
            ),
        )
        assertEquals(listOf("有效"), updates.map { it.name })
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseMisconceptionNullSentinelsBecomeNull() {
        val updates = MemoryParser.parse(
            block(
                """{"concepts":[{"name":"a","mastery":0.5,"misconception":"null"},""" +
                    """{"name":"b","mastery":0.5,"misconception":"  "},""" +
                    """{"name":"c","mastery":0.5}]}""",
            ),
        )
        assertEquals(3, updates.size)
        assertNull(updates[0].misconception)
        assertNull(updates[1].misconception)
        assertNull(updates[2].misconception)
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseCollectsUpdatesAcrossMultipleBlocks() {
        val text = block("""{"concepts":[{"name":"a","mastery":0.1}]}""") +
            "\n中间文字\n" +
            block("""{"concepts":[{"name":"b","mastery":0.2},{"name":"c","mastery":0.3}]}""")
        val updates = MemoryParser.parse(text)
        assertEquals(listOf("a", "b", "c"), updates.map { it.name })
    }
}

package com.plenara.app

import com.plenara.app.agent.CustomToolDef
import com.plenara.app.agent.CustomTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * CustomTools 纯 JVM 部分：工具命名/id/畸形输入容错。
 * 模板替换 substitute 是 private 且入参为 org.json.JSONObject；
 * parse/toJson/toToolSchema/sampleArgs 的有效 JSON 路径走 org.json stub，
 * 故只断言畸形/空输入的容错结果（真机亦然）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomToolsTest {

    private fun def(name: String, id: String = "ct_1", url: String = "") =
        CustomToolDef(id = id, name = name, url = url)

    @Test
    fun toolName_sanitizesToLowercaseAscii() {
        assertEquals("custom_weather_api", CustomTools.toolName(def("Weather API!")))
        assertEquals("custom_a_b_c", CustomTools.toolName(def("a  b___c")))
        assertEquals("custom_hello--world", CustomTools.toolName(def("--Hello--World--")))
        assertEquals("custom_tool-2", CustomTools.toolName(def("Tool-2")))
    }

    @Test
    fun toolName_chineseNameFallsBackToIdThenHash() {
        assertEquals("custom_ct_123", CustomTools.toolName(def("查天气", id = "ct_123")))
        // 名称与 id 都无可用 ASCII 时退化为稳定 hash，永不为空。
        val hashed = CustomTools.toolName(def("查天气", id = "", url = "https://example.com"))
        assertTrue(hashed.startsWith("custom_tool_"))
        assertTrue(hashed.length > "custom_tool_".length)
        // 同输入同输出（稳定）。
        assertEquals(hashed, CustomTools.toolName(def("查天气", id = "", url = "https://example.com")))
    }

    @Test
    fun toolName_capsAt64CharsWithoutTrailingSeparator() {
        val long = CustomTools.toolName(def("a".repeat(100)))
        assertEquals(64, long.length)
        assertTrue(long.startsWith("custom_"))
        // 截断点落在分隔符上时尾部不留 _ / -。
        val cut = CustomTools.toolName(def("a".repeat(56) + " bbbb"))
        assertTrue(cut.length <= 64)
        assertFalse(cut.endsWith("_") || cut.endsWith("-"))
    }

    @Test
    fun newId_format() {
        repeat(20) {
            assertTrue(CustomTools.newId().matches(Regex("""ct_[0-9a-z]+_\d{4}""")))
        }
    }

    @Test
    fun parse_malformedOrEmptyReturnsEmptyList() {
        assertTrue(CustomTools.parse("").isEmpty())
        assertTrue(CustomTools.parse("   ").isEmpty())
        assertTrue(CustomTools.parse("不是 JSON").isEmpty())
        assertTrue(CustomTools.parse("[坏掉").isEmpty())
        assertTrue(CustomTools.parse("{坏掉").isEmpty())
        assertTrue(CustomTools.parse("123").isEmpty())
    }

    @Test
    fun hasPlaintextHeaderValues_emptyAndBlankAreFalse() {
        assertFalse(CustomTools.hasPlaintextHeaderValues(emptyList()))
        assertFalse(CustomTools.hasPlaintextHeaderValues(listOf(def("t").copy(headersJson = ""))))
        assertFalse(CustomTools.hasPlaintextHeaderValues(listOf(def("t").copy(headersJson = "  "))))
        assertFalse(CustomTools.hasPlaintextHeaderValues(listOf(def("t").copy(headersJson = "{}"))))
    }

    @Test
    fun customToolDef_defaults() {
        val tool = CustomToolDef(id = "ct_1", name = "t")
        assertEquals("GET", tool.method)
        assertEquals("{}", tool.headersJson)
        assertEquals("", tool.bodyTemplate)
        assertTrue(tool.enabled)
    }
}

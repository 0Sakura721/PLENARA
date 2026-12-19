package com.plenara.app

import com.plenara.app.agent.McpHeaderEntry
import com.plenara.app.agent.McpServerConfig
import com.plenara.app.agent.McpServers
import com.plenara.app.agent.McpToolInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * McpServers 纯 JVM 部分：请求头行解析/工具命名/URL 形状校验/截断。
 * McpClient 的 JSON-RPC 与 SSE 解析是 private 且内部用 org.json，
 * parse/toJson/toToolSchema 的有效 JSON 路径走 org.json stub，均跳过；
 * 只断言畸形输入容错（真机亦然）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class McpClientTest {

    private fun config(
        name: String = "My Server",
        id: String = "mcp_1",
        enabled: Boolean = true,
        disabledTools: Set<String> = emptySet(),
    ) = McpServerConfig(id = id, name = name, enabled = enabled, disabledTools = disabledTools)

    @Test
    fun parseHeaderLines_validCommentBlankAndColonInValue() {
        val result = McpServers.parseHeaderLines(
            """
            # 注释行

            Authorization: Bearer a:b:c
            X-Api-Key:  secret
            """.trimIndent(),
        )
        assertTrue(result.isSuccess)
        assertEquals(
            listOf("Authorization" to "Bearer a:b:c", "X-Api-Key" to "secret"),
            result.getOrThrow(),
        )
        assertEquals(emptyList<Pair<String, String>>(), McpServers.parseHeaderLines("").getOrThrow())
        assertEquals(emptyList<Pair<String, String>>(), McpServers.parseHeaderLines("\n # 只有注释").getOrThrow())
    }

    @Test
    fun parseHeaderLines_malformedReportsLineNumber() {
        val noColon = McpServers.parseHeaderLines("Good: v\n这一行没有冒号")
        assertTrue(noColon.isFailure)
        assertTrue(noColon.exceptionOrNull()!!.message!!.contains("第 2 行"))
        val emptyName = McpServers.parseHeaderLines(": value")
        assertTrue(emptyName.isFailure)
        assertTrue(emptyName.exceptionOrNull()!!.message!!.contains("第 1 行"))
        val spacedName = McpServers.parseHeaderLines("Bad Name: value")
        assertTrue(spacedName.isFailure)
        assertTrue(spacedName.exceptionOrNull()!!.message!!.contains("名称不合法"))
    }

    @Test
    fun formatHeaderLines_roundTripsThroughParse() {
        val plain = listOf("Authorization" to "Bearer x", "X-Empty" to "")
        val text = McpServers.formatHeaderLines(plain)
        assertEquals("Authorization: Bearer x\nX-Empty: ", text)
        assertEquals(plain, McpServers.parseHeaderLines(text).getOrThrow())
        assertEquals("", McpServers.formatHeaderLines(emptyList()))
    }

    @Test
    fun toolName_sanitizesServerAndToolSegments() {
        assertEquals(
            "mcp__my_server__get_weather",
            McpServers.toolName(config(), "get_weather"),
        )
        assertEquals(
            "mcp__my_server__search_web",
            McpServers.toolName(config(), "Search Web!"),
        )
        // 服务器名纯中文时退化到 id。
        assertEquals(
            "mcp__mcp_9__ping",
            McpServers.toolName(config(name = "我的服务器", id = "mcp_9"), "ping"),
        )
        // 工具名纯中文时退化为 hash 段，永不为空。
        val hashed = McpServers.toolName(config(), "查天气")
        assertTrue(hashed.startsWith("mcp__my_server__tool_"))
    }

    @Test
    fun toolName_capsAt64AndKeepsLongToolsDistinct() {
        val a = McpServers.toolName(config(), "t".repeat(80) + "_alpha")
        val b = McpServers.toolName(config(), "t".repeat(80) + "_beta")
        assertTrue(a.length <= 64)
        assertTrue(b.length <= 64)
        assertTrue(a.startsWith("mcp__"))
        // hash 后缀保证仅尾部不同的长工具名不撞名。
        assertFalse(a == b)
        val longServer = McpServers.toolName(config(name = "s".repeat(80)), "ping")
        assertTrue(longServer.length <= 64)
        assertTrue(longServer.endsWith("__ping"))
    }

    @Test
    fun isToolEnabled_serverAndToolSwitches() {
        assertTrue(McpServers.isToolEnabled(config(), "ping"))
        assertFalse(McpServers.isToolEnabled(config(enabled = false), "ping"))
        assertFalse(McpServers.isToolEnabled(config(disabledTools = setOf("ping")), "ping"))
        assertTrue(McpServers.isToolEnabled(config(disabledTools = setOf("ping")), "pong"))
        // 服务器禁用时 schemasFor 直接为空（不触碰 org.json）。
        val tool = McpToolInfo(serverId = "mcp_1", serverName = "s", name = "ping")
        assertTrue(McpServers.schemasFor(config(enabled = false), listOf(tool)).isEmpty())
    }

    @Test
    fun validateUrlShape_rejectsBlankMalformedAndCredentials() {
        assertEquals("请填写服务器地址", McpServers.validateUrlShape("  ", allowIntranet = false))
        assertTrue(
            McpServers.validateUrlShape("不是地址", allowIntranet = false)!!
                .contains("地址格式不正确"),
        )
        assertTrue(
            McpServers.validateUrlShape("ftp://example.com/mcp", allowIntranet = false)!!
                .contains("地址格式不正确"),
        )
        assertTrue(
            McpServers.validateUrlShape("https://user:pass@example.com/mcp", allowIntranet = false)!!
                .contains("账号密码"),
        )
        assertNull(McpServers.validateUrlShape("https://example.com/mcp", allowIntranet = false))
        assertNull(McpServers.validateUrlShape("  https://example.com/mcp  ", allowIntranet = false))
    }

    @Test
    fun validateUrlShape_localhostBlockedUnlessIntranetAllowed() {
        val blocked = McpServers.validateUrlShape("http://localhost:8080/mcp", allowIntranet = false)
        assertTrue(blocked!!.contains("内网"))
        assertNull(McpServers.validateUrlShape("http://localhost:8080/mcp", allowIntranet = true))
        assertTrue(
            McpServers.validateUrlShape("http://nas.local/mcp", allowIntranet = false)!!
                .contains("内网"),
        )
    }

    @Test
    fun headerCryptoHelpers_emptyValuesSkipKeystore() {
        // 空值不走 Keystore 加密；空白名被过滤、名称去空白。
        assertEquals(
            listOf(McpHeaderEntry("X-A", "")),
            McpServers.encryptHeaders(listOf("" to "v", "  " to "v", " X-A " to "")),
        )
        assertTrue(McpServers.encryptHeaders(emptyList()).isEmpty())
        // 空密文解密为同名空值，不触碰 Keystore。
        val cfg = config().copy(headers = listOf(McpHeaderEntry("X-A", "")))
        assertEquals(listOf("X-A" to ""), McpServers.decryptHeaders(cfg))
        assertTrue(McpServers.decryptHeaders(config()).isEmpty())
    }

    @Test
    fun parse_malformedReturnsEmptyAndNewIdFormat() {
        assertTrue(McpServers.parse("").isEmpty())
        assertTrue(McpServers.parse("不是 JSON").isEmpty())
        assertTrue(McpServers.parse("[坏掉").isEmpty())
        assertTrue(McpServers.parse("{坏掉").isEmpty())
        repeat(20) {
            assertTrue(McpServers.newId().matches(Regex("""mcp_[0-9a-z]+_\d{4}""")))
        }
        assertEquals("MCP·ping", McpServers.displayLabel("", "ping"))
        assertEquals("MCP·服务器/ping", McpServers.displayLabel("服务器", "ping"))
    }

    @Test
    fun truncateText_ellipsisAndSurrogateSafety() {
        assertEquals("abc", McpServers.truncateText("abc", 10))
        assertEquals("abcd", McpServers.truncateText("abcd", 4))
        assertEquals("abc…", McpServers.truncateText("abcdef", 4))
        // 截断点落在代理对中间时回退一格，不产生孤代理。
        assertEquals("ab…", McpServers.truncateText("ab😀cdef", 4))
        assertEquals("a😀…", McpServers.truncateText("a😀bcdef", 4))
    }
}

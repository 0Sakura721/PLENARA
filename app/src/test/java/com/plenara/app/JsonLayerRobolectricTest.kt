package com.plenara.app

import com.plenara.app.agent.BackupCrypto
import com.plenara.app.agent.CustomToolDef
import com.plenara.app.agent.CustomTools
import com.plenara.app.agent.DiagnosisEngine
import com.plenara.app.agent.ForgettingRisk
import com.plenara.app.agent.McpClient
import com.plenara.app.agent.McpHeaderEntry
import com.plenara.app.agent.McpServerConfig
import com.plenara.app.agent.McpServers
import com.plenara.app.agent.McpToolInfo
import com.plenara.app.agent.WeeklyReports
import com.plenara.app.agent.WeeklyStats
import com.plenara.app.data.AdvancedSettings
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.HeaderEntry
import com.plenara.app.data.KeyEntry
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.appPreferencesFromJson
import com.plenara.app.data.providerProfileFromConfigJson
import com.plenara.app.data.toConfigJson
import com.plenara.app.data.toJson
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * org.json 真实实现下才能测的 JSON 层（纯 JVM 的 android stub 会抛
 * "not mocked"）：BackupCrypto、Diagnosis 解析、WeeklyReport stats
 * 编解码、CustomTools/McpServers 的 parse/toJson/schema、Preferences
 * 钳制。private 的 substitute / JSON-RPC / SSE 解析只测公开面
 * （execute 的错误信息、McpClient 的 SSRF/地址校验失败路径），
 * 无网络。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JsonLayerRobolectricTest {

    // ---- BackupCrypto ----

    @Test
    fun backupCryptoRoundTripAndEnvelopeShape() {
        val plain = """{"app":"PLENARA","内容":"中文与 emoji 😀"}"""
        val envelope = BackupCrypto.encrypt(plain, "正确密码")
        assertTrue(BackupCrypto.isEncrypted(envelope))
        val root = JSONObject(envelope)
        assertEquals(1, root.getInt("plenaraBackup"))
        assertTrue(root.getBoolean("encrypted"))
        assertEquals("PBKDF2WithHmacSHA256", root.getString("kdf"))
        assertEquals(120_000, root.getInt("iterations"))
        assertTrue(root.getString("salt").isNotEmpty())
        assertTrue(root.getString("iv").isNotEmpty())
        assertFalse(envelope.contains("中文"))
        assertEquals(plain, BackupCrypto.decrypt(envelope, "正确密码"))

        // 随机盐/IV：同明文两次加密结果不同，均可解。
        val again = BackupCrypto.encrypt(plain, "正确密码")
        assertNotEquals(envelope, again)
        assertEquals(plain, BackupCrypto.decrypt(again, "正确密码"))
    }

    @Test
    fun backupCryptoWrongPasswordAndTamperingReturnNull() {
        val envelope = BackupCrypto.encrypt("秘密数据", "pw1")
        assertNull(BackupCrypto.decrypt(envelope, "pw2"))
        assertNull(BackupCrypto.decrypt(envelope, ""))

        // 篡改密文一位（保持合法 Base64）：GCM 标签校验失败。
        val tamperedData = JSONObject(envelope).apply {
            val data = getString("data")
            val flipped = if (data[0] == 'A') 'B' else 'A'
            put("data", flipped + data.substring(1))
        }.toString()
        assertNull(BackupCrypto.decrypt(tamperedData, "pw1"))

        // 篡改盐同样解不出。
        val tamperedSalt = JSONObject(envelope).apply {
            val salt = getString("salt")
            val flipped = if (salt[0] == 'A') 'B' else 'A'
            put("salt", flipped + salt.substring(1))
        }.toString()
        assertNull(BackupCrypto.decrypt(tamperedSalt, "pw1"))

        // iterations 超出允许区间（防恶意信封耗 CPU）：直接拒绝。
        val badIterations = JSONObject(envelope)
            .put("iterations", 9_999_999).toString()
        assertNull(BackupCrypto.decrypt(badIterations, "pw1"))
        val lowIterations = JSONObject(envelope)
            .put("iterations", 1).toString()
        assertNull(BackupCrypto.decrypt(lowIterations, "pw1"))
    }

    @Test
    fun backupCryptoIsEncryptedRejectsPlainAndMalformed() {
        assertFalse(BackupCrypto.isEncrypted("""{"app":"PLENARA"}"""))
        assertFalse(BackupCrypto.isEncrypted("不是 JSON"))
        assertFalse(BackupCrypto.isEncrypted(""))
        assertFalse(
            BackupCrypto.isEncrypted(
                """{"plenaraBackup":1,"encrypted":false}""",
            ),
        )
        assertNull(BackupCrypto.decrypt("不是 JSON", "pw"))
        assertNull(BackupCrypto.decrypt("""{"plenaraBackup":2}""", "pw"))
    }

    // ---- Diagnosis parsePlan / parseVariant ----

    private fun questionJson(
        question: String,
        concept: String,
        difficulty: Int,
        answerIndex: Int = 1,
    ): String =
        """{"question":"$question","options":["甲","乙","丙","丁"],""" +
            """"answerIndex":$answerIndex,"explanation":"解析",""" +
            """"concept":"$concept","difficulty":$difficulty}"""

    @Test
    fun diagnosisParsePlanValidJson() {
        val raw = """{"topic":"函数","questions":[""" +
            questionJson("题一", "定义域", 1) + "," +
            questionJson("题二", "单调性", 2) + "," +
            questionJson("题三", "复合函数", 9) + "," + // difficulty 钳到 3
            questionJson("题四", "反函数", 0) + // difficulty 钳到 1
            "]}"
        val plan = DiagnosisEngine.parsePlan(raw, fallbackTopic = "兜底")!!
        assertEquals("函数", plan.topic)
        assertEquals(4, plan.questions.size)
        assertEquals(
            listOf("定义域", "单调性", "复合函数", "反函数"),
            plan.questions.map { it.concept },
        )
        assertEquals(listOf(1, 2, 3, 1), plan.questions.map { it.difficulty })
        assertEquals(1, plan.questions[0].quiz.answerIndex)
        assertEquals(listOf("甲", "乙", "丙", "丁"), plan.questions[0].quiz.options)
    }

    @Test
    fun diagnosisParsePlanToleratesProseAndDedupes() {
        val raw = "好的，这是诊断题：\n{\"topic\":\"\",\"questions\":[" +
            questionJson("重复题", "甲概念", 1) + "," +
            questionJson("重复题", "甲概念", 1) + "," + // 同题干去重
            questionJson("题二", "乙概念", 2) + "," +
            questionJson("题三", "丙概念", 3) +
            "]}\n希望有帮助"
        val plan = DiagnosisEngine.parsePlan(raw, fallbackTopic = "极限")!!
        // topic 为空回落 fallbackTopic；去重后 3 题。
        assertEquals("极限", plan.topic)
        assertEquals(3, plan.questions.size)
    }

    @Test
    fun diagnosisParsePlanTooFewOrMalformedReturnsNull() {
        val two = """{"topic":"x","questions":[""" +
            questionJson("一", "a", 1) + "," + questionJson("二", "b", 2) + "]}"
        assertNull(DiagnosisEngine.parsePlan(two, "x"))
        assertNull(DiagnosisEngine.parsePlan("完全不是 JSON", "x"))
        assertNull(DiagnosisEngine.parsePlan("""{"questions":[]}""", "x"))
        // answerIndex 越界的题被丢弃，剩不足 3 道即失败。
        val badAnswers = """{"questions":[""" +
            questionJson("一", "a", 1, answerIndex = 9) + "," +
            questionJson("二", "b", 2) + "," +
            questionJson("三", "c", 3) + "]}"
        assertNull(DiagnosisEngine.parsePlan(badAnswers, "x"))
    }

    @Test
    fun diagnosisParsePlanFromQuizFences() {
        fun fence(question: String, concept: String) =
            "```plenara-quiz\n" +
                questionJson(question, concept, 2) +
                "\n```"
        val raw = listOf(
            fence("围栏一", "甲"),
            fence("围栏二", "乙"),
            fence("围栏三", "丙"),
        ).joinToString("\n")
        val plan = DiagnosisEngine.parsePlan(raw, fallbackTopic = "数列")!!
        assertEquals("数列", plan.topic)
        assertEquals(3, plan.questions.size)
        assertEquals(listOf("甲", "乙", "丙"), plan.questions.map { it.concept })
    }

    @Test
    fun diagnosisParseVariantAndList() {
        val single = DiagnosisEngine.parseVariant(
            questionJson("变式题", "", 2),
            fallbackConcept = "函数",
        )!!
        assertEquals("变式题", single.question)
        // concept 为空时用 fallback。
        assertEquals("函数", single.concept)

        val wrapped = DiagnosisEngine.parseVariant(
            """{"questions":[${questionJson("包装变式", "极限", 2)}]}""",
            fallbackConcept = null,
        )!!
        assertEquals("包装变式", wrapped.question)
        assertEquals("极限", wrapped.concept)

        val list = DiagnosisEngine.parseVariantList(
            """{"questions":[""" +
                questionJson("变式一", "甲", 1) + "," +
                questionJson("变式二", "乙", 2) + "]}",
        )
        assertEquals(listOf("变式一", "变式二"), list.map { it.question })

        assertNull(DiagnosisEngine.parseVariant("不是 JSON", "x"))
        assertTrue(DiagnosisEngine.parseVariantList("不是 JSON").isEmpty())
        assertTrue(DiagnosisEngine.parseVariantList("""{"questions":[]}""").isEmpty())
    }

    @Test
    fun diagnosisResultToRecordEntityJson() {
        val plan = DiagnosisEngine.parsePlan(
            """{"topic":"函数","questions":[""" +
                questionJson("一", "定义域", 1) + "," +
                questionJson("二", "单调性", 2) + "," +
                questionJson("三", "复合", 3) + "]}",
            fallbackTopic = "函数",
        )!!
        // 全对：单调性/复合为已掌握；定义域仅基础题全对为不稳。
        val result = DiagnosisEngine.evaluate(plan, listOf(1, 1, 1))
        val entity = result.toRecordEntity(now = 12345L)
        assertEquals("函数", entity.topic)
        assertEquals(12345L, entity.createdAt)
        assertEquals(3, entity.questionCount)
        assertEquals(3, entity.correctCount)
        val mastered = JSONArray(entity.masteredConceptsJson)
        assertEquals(
            listOf("单调性", "复合"),
            (0 until mastered.length()).map { mastered.getString(it) },
        )
        val gaps = JSONArray(entity.gapConceptsJson)
        assertEquals(listOf("定义域"), (0 until gaps.length()).map { gaps.getString(it) })
        val path = JSONArray(entity.pathJson)
        assertTrue(path.length() >= 3)
        assertEquals("定义域", path.getJSONObject(0).getString("concept"))
    }

    // ---- WeeklyReport stats 往返 ----

    @Test
    fun weeklyStatsJsonRoundTrip() {
        val stats = WeeklyStats(
            weekStartKey = "2026-12-14",
            weekEndKey = "2026-12-20",
            activeDays = 5,
            studyMinutesApprox = 123,
            messageCount = 42,
            quizTotal = 10,
            quizCorrect = 8,
            reviewCount = 7,
            newConcepts = listOf("函数", "极限"),
            conqueredCount = 3,
            wrongPending = 2,
            forgettingRisks = listOf(
                ForgettingRisk("数列", 0.6, 0.42, 9, overdue = true),
                ForgettingRisk("向量", 0.8, 0.61, 4, overdue = false),
            ),
            streakDays = 6,
            xpGained = 88,
        )
        val restored = WeeklyReports.statsFromJson(WeeklyReports.statsToJson(stats))
        assertEquals(stats, restored)
        assertEquals(0.8, restored!!.quizAccuracy!!, 1e-9)

        // xpGained 为 null 时不写字段，读回仍为 null。
        val noXp = stats.copy(xpGained = null, forgettingRisks = emptyList())
        val json = WeeklyReports.statsToJson(noXp)
        assertFalse(JSONObject(json).has("xpGained"))
        assertEquals(noXp, WeeklyReports.statsFromJson(json))

        assertNull(WeeklyReports.statsFromJson("不是 JSON"))
        // 缺字段容错为 0/空。
        val sparse = WeeklyReports.statsFromJson("""{"weekStartKey":"2026-12-14"}""")!!
        assertEquals("2026-12-14", sparse.weekStartKey)
        assertEquals(0, sparse.messageCount)
        assertTrue(sparse.newConcepts.isEmpty())
        assertNull(sparse.xpGained)
    }

    @Test
    fun weeklyReportEntityRoundTrip() {
        val stats = WeeklyStats(
            weekStartKey = "2026-12-14", weekEndKey = "2026-12-20",
            activeDays = 3, studyMinutesApprox = 60, messageCount = 20,
            quizTotal = 5, quizCorrect = 4, reviewCount = 2,
            newConcepts = listOf("函数"), conqueredCount = 1,
            wrongPending = 0, forgettingRisks = emptyList(),
            streakDays = 3, xpGained = null,
        )
        val report = WeeklyReports.buildReport(stats, modelComment = "点评")
        val entity = report.toEntity(now = 999L)
        assertEquals("2026-12-14", entity.weekStartKey)
        assertEquals(999L, entity.createdAt)
        val restored = WeeklyReports.reportFromEntity(entity)!!
        assertEquals(stats, restored.stats)
        assertEquals(report.bodyMarkdown, restored.bodyMarkdown)
        assertEquals("点评", restored.modelComment)
        assertTrue(restored.shareText().contains("导师点评"))
    }

    // ---- CustomTools parse / toJson / schema / 模板替换公开面 ----

    @Test
    fun customToolsParseArrayObjectAndDropsEmpty() {
        val arrayJson = """
            [
              {"id":"ct1","name":"查天气","description":"天气","url":"https://example.com/w",
               "method":"post","headersJson":"{\"X-Key\":\"v\"}",
               "bodyTemplate":"{\"city\":\"{{city}}\"}","enabled":false,
               "parametersJson":"{\"type\":\"object\"}"},
              {"name":"","url":""},
              {"name":"无 id 工具","url":"https://example.com/x"},
              {"id":"ct1","name":"重复 id","url":"https://example.com/y","method":"DELETE"}
            ]
        """.trimIndent()
        val parsed = CustomTools.parse(arrayJson)
        assertEquals(3, parsed.size)
        val first = parsed[0]
        assertEquals("ct1", first.id)
        assertEquals("POST", first.method) // method 规范化大写
        assertFalse(first.enabled)
        assertEquals("""{"X-Key":"v"}""", first.headersJson)
        // 缺 id 按位置派生；重复 id 也派生新 id。
        assertEquals("ct_imported_2", parsed[1].id)
        assertEquals("ct_imported_3", parsed[2].id)
        // 非 POST 一律 GET；headersJson 缺省 {}。
        assertEquals("GET", parsed[2].method)
        assertEquals("{}", parsed[1].headersJson)

        // {"tools":[...]} 包装与单对象形态。
        val wrapped = CustomTools.parse("""{"tools":[{"name":"a","url":"https://e.com"}]}""")
        assertEquals(1, wrapped.size)
        val single = CustomTools.parse("""{"name":"a","url":"https://e.com"}""")
        assertEquals(1, single.size)
        assertEquals("a", single.single().name)
    }

    @Test
    fun customToolsToJsonRoundTripAndHeaderBlanking() {
        val defs = listOf(
            CustomToolDef(
                id = "ct1", name = "工具", description = "说明",
                parametersJson = """{"type":"object"}""",
                url = "https://example.com", method = "POST",
                headersJson = """{"Authorization":"Bearer SECRET","X-A":"1"}""",
                bodyTemplate = "{}", enabled = true,
            ),
        )
        assertEquals(defs, CustomTools.parse(CustomTools.toJson(defs)))

        val exported = CustomTools.toJson(defs, includeHeaderValues = false)
        assertFalse(exported.contains("SECRET"))
        val headers = JSONObject(
            JSONArray(exported).getJSONObject(0).getString("headersJson"),
        )
        assertEquals("", headers.getString("Authorization"))
        assertEquals("", headers.getString("X-A"))
        // 畸形 headersJson 导出时降级为 {}，不泄漏原文。
        val broken = defs[0].copy(headersJson = "SECRET 不是 JSON")
        val brokenExport = CustomTools.toJson(listOf(broken), includeHeaderValues = false)
        assertFalse(brokenExport.contains("SECRET"))
    }

    @Test
    fun customToolsPlaintextHeaderDetection() {
        fun def(headers: String) = CustomToolDef(
            id = "ct1", name = "t", url = "https://example.com",
            headersJson = headers,
        )
        assertTrue(
            CustomTools.hasPlaintextHeaderValues(
                listOf(def("""{"Authorization":"Bearer x"}""")),
            ),
        )
        assertFalse(
            CustomTools.hasPlaintextHeaderValues(
                listOf(def("""{"Authorization":"enc:v1:cipher"}""")),
            ),
        )
        assertFalse(
            CustomTools.hasPlaintextHeaderValues(listOf(def("""{"Authorization":""}"""))),
        )
        assertFalse(CustomTools.hasPlaintextHeaderValues(listOf(def("不是 JSON"))))
    }

    @Test
    fun customToolsSchemaAndSampleArgs() {
        val def = CustomToolDef(
            id = "ct1", name = "Weather API", description = "查天气",
            parametersJson = """
                {"type":"object","properties":{
                  "city":{"type":"string","example":"深圳"},
                  "days":{"type":"integer","default":3},
                  "detail":{"type":"boolean"},
                  "tags":{"type":"array"}
                }}
            """.trimIndent(),
            url = "https://example.com",
        )
        val schema = CustomTools.toToolSchema(def)
        assertEquals("function", schema.getString("type"))
        val function = schema.getJSONObject("function")
        assertEquals("custom_weather_api", function.getString("name"))
        assertEquals("查天气", function.getString("description"))
        assertTrue(
            function.getJSONObject("parameters")
                .getJSONObject("properties").has("city"),
        )

        val args = CustomTools.sampleArgs(def)
        assertEquals("深圳", args.getString("city")) // example 优先
        assertEquals(3, args.getInt("days")) // default 次之
        assertTrue(args.getBoolean("detail"))
        assertEquals(0, args.getJSONArray("tags").length())

        // 畸形 parametersJson 降级为空 object schema，工具仍可调用。
        val broken = def.copy(parametersJson = "不是 JSON", description = "")
        val brokenSchema = CustomTools.toToolSchema(broken)
            .getJSONObject("function")
        assertEquals("自定义工具：Weather API", brokenSchema.getString("description"))
        assertEquals(
            "object",
            brokenSchema.getJSONObject("parameters").getString("type"),
        )
        assertEquals(0, CustomTools.sampleArgs(broken).length())
    }

    @Test
    fun customToolsTemplateSubstitutionViaExecuteErrors() = runBlocking {
        fun def(url: String, headersJson: String = "{}") = CustomToolDef(
            id = "ct1", name = "工具", url = url, headersJson = headersJson,
        )
        // 缺失参数替换为空串：url 只剩占位符时报未配置地址。
        // withTimeout：这些路径本应在发请求前返回；若校验回归导致
        // 真触网，超时只挂本用例，不拖死整个 CI 任务。
        val missing = withTimeout(15_000) {
            CustomTools.execute(
                def("{{missing}}"), JSONObject(), allowIntranet = false,
            )
        }
        assertTrue(missing.contains("未配置请求地址"))

        // 替换后的非法 URL 出现在错误信息里（证明字符串参数已代入）。
        val substituted = withTimeout(15_000) {
            CustomTools.execute(
                def("{{target}}"),
                JSONObject().put("target", "not a url"),
                allowIntranet = false,
            )
        }
        assertTrue(substituted.contains("not a url"))

        // 对象参数 JSON 编码后代入。
        val objectArg = withTimeout(15_000) {
            CustomTools.execute(
                def("{{payload}}"),
                JSONObject().put("payload", JSONObject().put("a", 1)),
                allowIntranet = false,
            )
        }
        assertTrue(objectArg.contains("""{"a":1}"""))

        // 内网地址在发请求前被 SSRF 拦截（无网络）。
        val blocked = withTimeout(15_000) {
            CustomTools.execute(
                def("http://localhost:8080/{{path}}"),
                JSONObject().put("path", "x"),
                allowIntranet = false,
            )
        }
        assertTrue(blocked.contains("内网"))

        // 畸形 headersJson 在发请求前报错。
        val badHeaders = withTimeout(15_000) {
            CustomTools.execute(
                def("https://example.com", headersJson = "不是 JSON"),
                JSONObject(),
                allowIntranet = false,
            )
        }
        assertTrue(badHeaders.contains("请求头 JSON 格式不正确"))
    }

    // ---- McpServers parse / toJson / schema + McpClient 公开面 ----

    @Test
    fun mcpServersParseAndToJsonRoundTrip() {
        val json = """
            [
              {"id":"m1","name":"服务一","url":"https://example.com/mcp",
               "headers":[{"name":"Authorization","encryptedValue":"ENC1"},
                          {"name":"","encryptedValue":"丢弃"}],
               "enabled":true,"allowIntranet":false,
               "disabledTools":["ping"," ping ",""]},
              {"name":"","url":""},
              {"id":"m1","name":"重复 id","url":"https://example.com/2"}
            ]
        """.trimIndent()
        val parsed = McpServers.parse(json)
        assertEquals(2, parsed.size)
        assertEquals(
            listOf(McpHeaderEntry("Authorization", "ENC1")),
            parsed[0].headers,
        )
        assertEquals(setOf("ping"), parsed[0].disabledTools)
        assertEquals("mcp_imported_2", parsed[1].id)

        val wrapped = McpServers.parse(
            """{"servers":[{"name":"a","url":"https://e.com"}]}""",
        )
        assertEquals(1, wrapped.size)

        assertEquals(parsed, McpServers.parse(McpServers.toJson(parsed)))

        // 导出形态清空头值，密文不出现。
        val exported = McpServers.toJson(parsed, includeHeaderValues = false)
        assertFalse(exported.contains("ENC1"))
        val header = JSONArray(exported).getJSONObject(0)
            .getJSONArray("headers").getJSONObject(0)
        assertEquals("Authorization", header.getString("name"))
        assertEquals("", header.getString("encryptedValue"))
    }

    @Test
    fun mcpServersToolSchemaAndSchemasFor() {
        val config = McpServerConfig(
            id = "m1", name = "My Server", url = "https://example.com/mcp",
            disabledTools = setOf("off_tool"),
        )
        val tool = McpToolInfo(
            serverId = "m1", serverName = "My Server", name = "get_weather",
            description = "查天气",
            inputSchemaJson = """{"${'$'}schema":"http://x","type":"object",""" +
                """"properties":{"city":{"type":"string"}}}""",
        )
        val schema = McpServers.toToolSchema(config, tool)
        assertEquals("function", schema.getString("type"))
        val function = schema.getJSONObject("function")
        assertEquals("mcp__my_server__get_weather", function.getString("name"))
        assertEquals("查天气", function.getString("description"))
        val parameters = function.getJSONObject("parameters")
        assertFalse(parameters.has("${'$'}schema"))
        assertTrue(parameters.getJSONObject("properties").has("city"))

        // inputSchema 缺 type/properties 时回填；畸形时降级空 schema。
        val bare = tool.copy(name = "ping", inputSchemaJson = "{}")
        val bareParams = McpServers.toToolSchema(config, bare)
            .getJSONObject("function").getJSONObject("parameters")
        assertEquals("object", bareParams.getString("type"))
        assertEquals(0, bareParams.getJSONObject("properties").length())
        val broken = tool.copy(name = "ping", inputSchemaJson = "不是 JSON")
        assertEquals(
            "object",
            McpServers.toToolSchema(config, broken)
                .getJSONObject("function").getJSONObject("parameters")
                .getString("type"),
        )

        // schemasFor：禁用工具过滤、同名去重、服务器禁用全空。
        val off = tool.copy(name = "off_tool")
        val dup = tool.copy()
        val schemas = McpServers.schemasFor(config, listOf(tool, off, dup))
        assertEquals(1, schemas.size)
        assertTrue(
            McpServers.schemasFor(config.copy(enabled = false), listOf(tool))
                .isEmpty(),
        )
    }

    @Test
    fun mcpClientPublicSurfaceRejectsBadAndIntranetUrlsWithoutNetwork() = runBlocking {
        // JSON-RPC/SSE 解析是 McpClient private 且需真实 HTTP 响应，
        // 无 MockWebServer 依赖时只能测公开面的校验失败路径
        // （均在发请求前返回，不触网）。
        val malformed = withTimeout(15_000) {
            McpClient(
                McpServerConfig(id = "m1", name = "坏地址", url = "不是地址"),
            ).initialize()
        }
        assertTrue(malformed.isFailure)
        assertTrue(
            "malformed=$malformed",
            malformed.exceptionOrNull()?.message
                ?.contains("地址格式不正确") == true,
        )

        val intranet = withTimeout(15_000) {
            McpClient(
                McpServerConfig(
                    id = "m2", name = "内网",
                    url = "http://localhost:8080/mcp",
                    allowIntranet = false,
                ),
            ).probe()
        }
        assertTrue(intranet.isFailure)
        assertTrue(
            "intranet=$intranet",
            intranet.exceptionOrNull()?.message?.contains("内网") == true,
        )

        val callBlocked = withTimeout(15_000) {
            McpClient(
                McpServerConfig(
                    id = "m3", name = "内网", url = "http://nas.local/mcp",
                ),
            ).callTool("ping", JSONObject())
        }
        assertTrue(callBlocked.isFailure)
    }

    // ---- Preferences 钳制 ----

    @Test
    fun preferencesFromJsonClampsNumericFields() {
        val prefs = appPreferencesFromJson(
            """
            {
              "fontScale": 99, "cornerRadius": -5,
              "temperature": 99, "topP": 2,
              "roundtableRounds": 99, "agentToolRounds": 0,
              "dailyReminderHour": 24, "dailyReminderMinute": 60,
              "lastAutoBackupAt": -5, "lastUpdateCheckAt": -1,
              "lastWebdavSyncAt": -9
            }
            """.trimIndent(),
        )
        assertEquals(1.6f, prefs.fontScale)
        assertEquals(0f, prefs.cornerRadius)
        assertEquals(2f, prefs.temperature)
        assertEquals(1f, prefs.topP)
        assertEquals(3, prefs.roundtableRounds)
        assertEquals(1, prefs.agentToolRounds)
        assertEquals(23, prefs.dailyReminderHour)
        assertEquals(59, prefs.dailyReminderMinute)
        assertEquals(0L, prefs.lastAutoBackupAt)
        assertEquals(0L, prefs.lastUpdateCheckAt)
        assertEquals(0L, prefs.lastWebdavSyncAt)

        val low = appPreferencesFromJson(
            """{"fontScale":0.1,"cornerRadius":99,"temperature":-1,""" +
                """"topP":-1,"roundtableRounds":0,"agentToolRounds":99}""",
        )
        assertEquals(0.7f, low.fontScale)
        assertEquals(40f, low.cornerRadius)
        assertEquals(0f, low.temperature)
        assertEquals(0f, low.topP)
        assertEquals(1, low.roundtableRounds)
        assertEquals(12, low.agentToolRounds)
    }

    @Test
    fun preferencesFromJsonClampsEnumLikeFields() {
        val prefs = appPreferencesFromJson(
            """
            {
              "motionLevel": "wild", "diagnosisMode": "x",
              "deepSeekThinking": "ultra", "reasoningDisplay": "x",
              "answerReviewMode": "x", "autoBackupMode": "hourly",
              "trashRetentionDays": 13, "cacheAutoCleanDays": 4,
              "autoDeleteDefaultDays": 5, "appLockTimeoutMinutes": 3
            }
            """.trimIndent(),
        )
        assertEquals("standard", prefs.motionLevel)
        assertEquals("manual", prefs.diagnosisMode)
        assertEquals("high", prefs.deepSeekThinking)
        // 非法思考样式回落默认 stream（DeepSeek 式流式渐显）。
        assertEquals("stream", prefs.reasoningDisplay)
        assertEquals("off", prefs.answerReviewMode)
        assertEquals("off", prefs.autoBackupMode)
        // 非法保留天数回落默认 30（不是钳到最近档位）。
        assertEquals(30, prefs.trashRetentionDays)
        assertEquals(0, prefs.cacheAutoCleanDays)
        assertEquals(0, prefs.autoDeleteDefaultDays)
        assertEquals(0, prefs.appLockTimeoutMinutes)

        // 合法档位原样保留（含 0 = 永不/关闭）。
        val valid = appPreferencesFromJson(
            """{"trashRetentionDays":0,"cacheAutoCleanDays":7,""" +
                """"autoDeleteDefaultDays":30,"appLockTimeoutMinutes":5,""" +
                """"motionLevel":"off","diagnosisMode":"always"}""",
        )
        assertEquals(0, valid.trashRetentionDays)
        assertEquals(7, valid.cacheAutoCleanDays)
        assertEquals(30, valid.autoDeleteDefaultDays)
        assertEquals(5, valid.appLockTimeoutMinutes)
        assertEquals("off", valid.motionLevel)
        assertEquals("always", valid.diagnosisMode)
    }

    @Test
    fun preferencesToJsonNormalizesOnWrite() {
        val json = JSONObject(
            AppPreferences(
                motionLevel = "wild",
                agentToolRounds = 99,
                dailyReminderHour = 99,
                dailyReminderMinute = -1,
                diagnosisMode = "x",
                autoBackupMode = "hourly",
                backupHistoryJson = "不是数组",
                lastAutoBackupAt = -5,
                lastWebdavSyncAt = -9,
                cacheAutoCleanDays = 4,
                trashRetentionDays = 13,
                autoDeleteDefaultDays = 5,
                appLockTimeoutMinutes = 3,
            ).toJson(),
        )
        assertEquals("standard", json.getString("motionLevel"))
        assertEquals(12, json.getInt("agentToolRounds"))
        assertEquals(23, json.getInt("dailyReminderHour"))
        assertEquals(0, json.getInt("dailyReminderMinute"))
        assertEquals("manual", json.getString("diagnosisMode"))
        assertEquals("off", json.getString("autoBackupMode"))
        assertEquals("[]", json.getString("backupHistoryJson"))
        assertEquals(0L, json.getLong("lastAutoBackupAt"))
        assertEquals(0L, json.getLong("lastWebdavSyncAt"))
        assertEquals(0, json.getInt("cacheAutoCleanDays"))
        assertEquals(30, json.getInt("trashRetentionDays"))
        assertEquals(0, json.getInt("autoDeleteDefaultDays"))
        assertEquals(0, json.getInt("appLockTimeoutMinutes"))
    }

    @Test
    fun profileConfigJsonExportImportAndClamps() {
        val profile = ProviderProfile(
            id = "p1", name = "配置", baseUrl = "https://api.example.com",
            model = "m1", encryptedKey = "ENC_MAIN",
            customHeaders = listOf(HeaderEntry("X-A", "v")),
            keyPool = listOf(KeyEntry(id = "k1", encryptedKey = "ENC_POOL")),
            advanced = AdvancedSettings(maxConcurrency = 3, retryCount = 2),
        )
        // 不含密钥的导出：无 apiKey 也无 encryptedKey 字段。
        val noKeys = profile.toConfigJson(includeKeys = false) { "PLAIN:$it" }
        assertFalse(noKeys.has("apiKey"))
        assertFalse(noKeys.has("encryptedKey"))
        assertFalse(noKeys.toString().contains("ENC_MAIN"))
        assertFalse(noKeys.toString().contains("ENC_POOL"))
        assertFalse(
            noKeys.getJSONArray("keyPool").getJSONObject(0).has("apiKey"),
        )

        // 含密钥导出经 decrypt 回调写明文；导入经 encrypt 回调再加密。
        val withKeys = profile.toConfigJson(includeKeys = true) { "PLAIN:$it" }
        assertEquals("PLAIN:ENC_MAIN", withKeys.getString("apiKey"))
        val imported = providerProfileFromConfigJson(withKeys) { "ENC:$it" }!!
        assertEquals("ENC:PLAIN:ENC_MAIN", imported.encryptedKey)
        assertEquals("ENC:PLAIN:ENC_POOL", imported.keyPool.single().encryptedKey)
        assertEquals(profile.copy(
            encryptedKey = imported.encryptedKey,
            keyPool = imported.keyPool,
        ), imported)

        // 导入钳制：并发/重试/策略/思考等级/多模型模式/provider 推断。
        val crafted = JSONObject(
            """
            {
              "name":"x","baseUrl":"https://api.deepseek.com","model":"m",
              "providerId":"不存在的","multiModelMode":"乱序",
              "context":{"truncateStrategy":"乱截","maxMessages":-3},
              "summary":{"thresholdMessages":0,"keepRecent":-1},
              "thinkingRules":[{"pattern":"pro","level":"ultra"}],
              "advanced":{"maxConcurrency":99,"retryCount":99,
                          "keyRotation":"乱转","connectTimeoutSec":0}
            }
            """.trimIndent(),
        )
        val clamped = providerProfileFromConfigJson(crafted) { it }!!
        assertEquals("deepseek", clamped.providerId)
        assertEquals("fallback", clamped.multiModelMode)
        assertEquals("recent", clamped.context.truncateStrategy)
        assertEquals(0, clamped.context.maxMessages)
        assertEquals(1, clamped.summary.thresholdMessages)
        assertEquals(0, clamped.summary.keepRecent)
        assertEquals("high", clamped.thinkingRules.single().level)
        assertEquals(5, clamped.advanced.maxConcurrency)
        assertEquals(5, clamped.advanced.retryCount)
        assertEquals("failover", clamped.advanced.keyRotation)
        assertEquals(1, clamped.advanced.connectTimeoutSec)

        // 无可用内容返回 null。
        assertNull(providerProfileFromConfigJson(JSONObject("{}")) { it })
    }
}

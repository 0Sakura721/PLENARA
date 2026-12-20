package com.plenara.app

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.DeckEntity
import com.plenara.app.data.ConceptEvidenceEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.HeaderEntry
import com.plenara.app.data.KeyEntry
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.PlenaraDao
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.PlanStateEntity
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.SettingsStore
import com.plenara.app.data.SourceEntity
import com.plenara.app.data.WrongAnswerEntity
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * 导出/导入往返，经 ViewModel 公开面 exportJson/importJson 测
 * （buildExportJson/importJsonInternal 是 private，且耦合真实
 * DB + DataStore；这里用 PlenaraDatabase 单例的真实文件库，
 * 每例先清表清 prefs）。断言：敏感字段剥离、回收站行过滤、
 * 导入不信任文件里的敏感字段。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportImportRobolectricTest {

    private lateinit var context: Context
    private lateinit var dao: PlenaraDao
    private lateinit var store: SettingsStore

    private val now = System.currentTimeMillis()

    /** 本类建的 VM；@After 取消其 scope，防 widget 循环/流收集跨用例累积。 */
    private val viewModels = mutableListOf<PlenaraViewModel>()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        dao = PlenaraDatabase.get(context).dao()
        store = SettingsStore(context)
        clearAllTables()
        store.resetAll()
        // 冲掉同 sandbox 其他类 VM 遗留在主 looper 上的到期任务，
        // 免得它们在本用例中途才跑（草稿 flush / 流发射等）。
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        // 不取消的话每个 VM 的 widget 60s 循环 + Eagerly 流收集会一直
        // 活在共享 sandbox 里，后续用例每次写库/写 prefs 都要喂全部
        // 遗留 VM，主 looper 与 Room 执行器越积越堵，await 易超时。
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
    }

    private suspend fun clearAllTables() {
        dao.deleteAllQuizAttempts()
        dao.deleteAllPlanStates()
        dao.deleteAllMessages()
        dao.deleteAllSessions()
        dao.deleteAllConcepts()
        dao.deleteAllCards()
        dao.deleteAllSources()
        dao.deleteAllWrongAnswers()
        dao.deleteAllGoalTasks()
        dao.deleteAllGoals()
        dao.deleteAllGrowth()
        dao.deleteAllEmbeddings()
        dao.deleteAllLongMemory()
        dao.deleteAllEvidence()
        dao.deleteAllReminders()
        dao.deleteAllDiagnosisRecords()
        dao.deleteAllWeeklyReports()
        dao.deleteAllDecks()
        // v0.18 feed_cards：不清理的话截图/其他用例播种的卡会
        // 漏进导出（导出含 feedCards）与导入往返断言。
        dao.deleteAllFeedCards()
    }

    /**
     * 主 looper 在 Robolectric 下暂停：轮询时反复 idle 推进协程。
     * 上限 30s（CI 冷 sandbox + 共享执行器下 10s 偏紧）；超时信息带
     * [diagnostics] 现场状态，便于从 CI 报告直接定位卡在哪一步。
     */
    private fun awaitCondition(
        description: String,
        diagnostics: () -> String = { "" },
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        if (!condition()) {
            fail("等待超时：$description；${diagnostics()}")
        }
    }

    private fun vmState(viewModel: PlenaraViewModel): String =
        "dataBusy=${viewModel.dataBusy.value} " +
            "dataStatus=${viewModel.dataStatus.value} " +
            "appLockReady=${viewModel.appLockReady.value} " +
            "error=${viewModel.error.value}"

    /** 真实时间沉降：泵主 looper 让 VM init 异步任务跑完。 */
    private fun settleMain(millis: Long = 300) {
        val deadline = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun newViewModel(): PlenaraViewModel {
        val viewModel = PlenaraViewModel(
            ApplicationProvider.getApplicationContext<Application>(),
        )
        viewModels += viewModel
        // VM init 有异步启动维护（DataPolicy 回收站保留/自动过期）+
        // 自动备份检查，读的是执行时刻的 prefs/库。若不等它沉降，
        // 它可能在 export/import 中途才跑，时序随 CI 负载漂移。
        // 先等首次 prefs 决策完成（appLockReady），再沉降一小段让
        // 维护任务跑完，后续断言面对的是确定状态。种子已设
        // trashRetentionDays=0 且活会话未到期，维护本身应为 no-op。
        awaitCondition("VM init prefs 就绪", { vmState(viewModel) }) {
            viewModel.appLockReady.value
        }
        settleMain()
        return viewModel
    }

    private fun export(viewModel: PlenaraViewModel): String {
        val result = AtomicReference<String?>()
        viewModel.exportJson { result.set(it) }
        awaitCondition("exportJson 回调", { vmState(viewModel) }) {
            result.get() != null
        }
        return result.get()!!
    }

    private fun import(viewModel: PlenaraViewModel, json: String) {
        awaitCondition("导入前 dataBusy 空闲", { vmState(viewModel) }) {
            !viewModel.dataBusy.value
        }
        viewModel.importJson(json)
        awaitCondition("导入完成", { vmState(viewModel) }) {
            // 「正在导入…」也以「导入」开头，必须排除，免得 dataBusy
            // 任何竞态下误判完成、随后断言读到导入中途状态。
            !viewModel.dataBusy.value &&
                viewModel.dataStatus.value?.startsWith("导入") == true &&
                viewModel.dataStatus.value != "正在导入…"
        }
    }

    private fun titles(array: JSONArray, key: String = "title"): List<String> =
        (0 until array.length()).map { array.getJSONObject(it).getString(key) }

    /** 种一活一删的各表行 + 带全部敏感字段的 prefs。 */
    private suspend fun seedLiveAndTrashWithSecrets() {
        val liveSession = dao.insertSession(
            SessionEntity(
                title = "活会话", createdAt = now, updatedAt = now,
                draft = "活草稿", autoDeleteDays = 7,
            ),
        )
        val liveMessage = dao.insertMessage(
            MessageEntity(
                sessionId = liveSession, role = "user",
                content = "活消息", createdAt = now,
            ),
        )
        val trashSession = dao.insertSession(
            SessionEntity(
                title = "回收站会话", createdAt = now, updatedAt = now,
                deletedAt = now,
            ),
        )
        val trashMessage = dao.insertMessage(
            MessageEntity(
                sessionId = trashSession, role = "user",
                content = "回收站消息", createdAt = now,
            ),
        )
        dao.upsertQuizAttempt(
            QuizAttemptEntity(
                messageId = liveMessage, selectedIndex = 1,
                correct = true, createdAt = now, concept = "函数",
            ),
        )
        dao.upsertQuizAttempt(
            QuizAttemptEntity(
                messageId = trashMessage, selectedIndex = 0,
                correct = false, createdAt = now,
            ),
        )
        dao.upsertPlanState(PlanStateEntity(liveMessage, "[0]"))
        dao.upsertPlanState(PlanStateEntity(trashMessage, "[1]"))
        dao.insertSource(
            SourceEntity(
                title = "活资料", content = "正文",
                createdAt = now, updatedAt = now,
            ),
        )
        dao.insertSource(
            SourceEntity(
                title = "回收站资料", content = "正文",
                createdAt = now, updatedAt = now, deletedAt = now,
            ),
        )
        dao.insertWrongAnswer(
            WrongAnswerEntity(
                question = "活错题", optionsJson = "[]",
                selectedIndex = 0, answerIndex = 1, createdAt = now,
            ),
        )
        dao.insertWrongAnswer(
            WrongAnswerEntity(
                question = "回收站错题", optionsJson = "[]",
                selectedIndex = 0, answerIndex = 1, createdAt = now,
                deletedAt = now,
            ),
        )
        dao.insertCard(
            FlashcardEntity(
                front = "活卡", back = "背",
                createdAt = now, nextReviewAt = now,
            ),
        )
        dao.insertCard(
            FlashcardEntity(
                front = "回收站卡", back = "背",
                createdAt = now, nextReviewAt = now, deletedAt = now,
            ),
        )
        dao.upsertConcept(ConceptEntity(name = "函数", mastery = 0.7, updatedAt = now))
        dao.insertEvidence(
            ConceptEvidenceEntity(
                concept = "函数", evidence = "答对", confidence = 0.9,
                masteryAfter = 0.7, createdAt = now, kind = "quiz", weight = 0.5,
            ),
        )
        dao.insertDeck(
            DeckEntity(title = "活讲义", createdAt = now, updatedAt = now),
        )
        dao.insertDeck(
            DeckEntity(
                title = "回收站讲义", createdAt = now, updatedAt = now,
                deletedAt = now,
            ),
        )
        store.update {
            it.copy(
                profiles = listOf(
                    ProviderProfile(
                        id = "p1", name = "配置", baseUrl = "https://api.example.com",
                        model = "m1", encryptedKey = "SECRET_MAIN_KEY",
                        customHeaders = listOf(
                            HeaderEntry("Authorization", "SECRET_HEADER"),
                        ),
                        keyPool = listOf(
                            KeyEntry(id = "k1", encryptedKey = "SECRET_POOL_KEY"),
                        ),
                    ),
                ),
                activeProfileId = "p1",
                searchEncryptedKey = "SECRET_SEARCH_KEY",
                customToolsJson = """[{"id":"ct1","name":"工具",""" +
                    """"url":"https://example.com",""" +
                    """"headersJson":"{\"Authorization\":\"SECRET_CT\"}"}]""",
                mcpServersJson = """[{"id":"m1","name":"服务",""" +
                    """"url":"https://example.com/mcp","headers":[""" +
                    """{"name":"Authorization","encryptedValue":"SECRET_MCP"}]}]""",
                backupEncryptedPassword = "SECRET_BACKUP_PW",
                backupTreeUri = "content://SECRET_TREE",
                backupHistoryJson = """[{"uri":"content://SECRET_HIST"}]""",
                webdavEncryptedPassword = "SECRET_WEBDAV_PW",
                webdavUrl = "https://dav.example.com",
                appLockEnabled = true,
                appLockPinHash = "SECRET_PIN_HASH",
                // 避免 VM 启动维护清掉刚种的回收站行。
                trashRetentionDays = 0,
            )
        }
    }

    @Test
    fun exportExcludesTrashRowsAndStripsSecrets() = runBlocking {
        seedLiveAndTrashWithSecrets()
        val viewModel = newViewModel()
        // buildExportJson 读 prefs.value，先等它加载到种入的敏感值。
        awaitCondition("prefs 加载", { vmState(viewModel) }) {
            viewModel.prefs.value.webdavEncryptedPassword == "SECRET_WEBDAV_PW"
        }

        val exported = export(viewModel)
        // 任何敏感串都不得出现在导出文本任何位置。
        listOf(
            "SECRET_MAIN_KEY", "SECRET_POOL_KEY", "SECRET_HEADER",
            "SECRET_SEARCH_KEY", "SECRET_CT", "SECRET_MCP",
            "SECRET_BACKUP_PW", "SECRET_TREE", "SECRET_HIST",
            "SECRET_WEBDAV_PW", "SECRET_PIN_HASH",
        ).forEach { secret ->
            assertFalse("导出泄漏 $secret", exported.contains(secret))
        }

        val root = JSONObject(exported)
        assertEquals("PLENARA", root.getString("app"))
        // v0.18 导出格式 v10（+ 目标新字段 + feedCards）。
        assertEquals(10, root.getInt("version"))
        assertEquals(listOf("活会话"), titles(root.getJSONArray("sessions")))
        assertEquals(
            "活草稿",
            root.getJSONArray("sessions").getJSONObject(0).getString("draft"),
        )
        assertEquals(
            listOf("活消息"),
            titles(root.getJSONArray("messages"), "content"),
        )
        assertEquals(listOf("活资料"), titles(root.getJSONArray("sources")))
        assertEquals(
            listOf("活错题"),
            titles(root.getJSONArray("wrongAnswers"), "question"),
        )
        assertEquals(
            listOf("活卡"),
            titles(root.getJSONArray("flashcards"), "front"),
        )
        // 挂在回收站会话消息下的 quiz/plan 一并过滤。
        assertEquals(1, root.getJSONArray("quizAttempts").length())
        assertEquals(1, root.getJSONArray("planStates").length())
        assertEquals(listOf("活讲义"), titles(root.getJSONArray("decks")))
        assertEquals(1, root.getJSONArray("concepts").length())
        assertEquals(1, root.getJSONArray("evidence").length())

        val prefs = root.getJSONObject("prefs")
        assertEquals("", prefs.getString("webdavEncryptedPassword"))
        assertEquals("", prefs.getString("backupEncryptedPassword"))
        assertEquals("", prefs.getString("appLockPinHash"))
        assertEquals("", prefs.getString("backupTreeUri"))
        assertEquals("[]", prefs.getString("backupHistoryJson"))
        assertEquals("", prefs.getString("searchEncryptedKey"))
        // 非敏感 prefs 保留。
        assertEquals("https://dav.example.com", prefs.getString("webdavUrl"))
        val profile = prefs.getJSONArray("profiles").getJSONObject(0)
        assertEquals("", profile.getString("encryptedKey"))
        assertEquals(
            "",
            profile.getJSONArray("keyPool").getJSONObject(0)
                .getString("encryptedKey"),
        )
        assertEquals(
            "",
            profile.getJSONArray("customHeaders").getJSONObject(0)
                .getString("value"),
        )
        // customTools/mcp 头值清空但键保留。
        val ctHeaders = JSONObject(
            JSONArray(prefs.getString("customToolsJson"))
                .getJSONObject(0).getString("headersJson"),
        )
        assertEquals("", ctHeaders.getString("Authorization"))
        val mcpHeader = JSONArray(prefs.getString("mcpServersJson"))
            .getJSONObject(0).getJSONArray("headers").getJSONObject(0)
        assertEquals("", mcpHeader.getString("encryptedValue"))
    }

    @Test
    fun exportImportRoundTripRestoresLiveDataOnly() = runBlocking {
        seedLiveAndTrashWithSecrets()
        val viewModel = newViewModel()
        awaitCondition("prefs 加载", { vmState(viewModel) }) {
            viewModel.prefs.value.webdavEncryptedPassword == "SECRET_WEBDAV_PW"
        }
        val exported = export(viewModel)

        // 模拟换机：清表，prefs 换成本机已有的档案/搜索密钥。
        clearAllTables()
        store.update {
            it.copy(
                profiles = listOf(
                    ProviderProfile(
                        id = "device", name = "本机配置",
                        baseUrl = "https://device.example.com", model = "dm",
                        encryptedKey = "DEVICE_KEY",
                    ),
                ),
                activeProfileId = "device",
                searchEncryptedKey = "DEVICE_SEARCH",
                webdavEncryptedPassword = "DEVICE_WEBDAV",
                appLockPinHash = "DEVICE_PIN",
                appLockEnabled = true,
            )
        }

        import(viewModel, exported)
        assertEquals("导入完成", viewModel.dataStatus.value)

        assertEquals(listOf("活会话"), dao.allSessionsOnce().map { it.title })
        assertEquals(0L, dao.allSessionsOnce().single().deletedAt)
        assertEquals("活草稿", dao.allSessionsOnce().single().draft)
        assertEquals(7, dao.allSessionsOnce().single().autoDeleteDays)
        assertEquals(listOf("活消息"), dao.allMessagesOnce().map { it.content })
        assertEquals(listOf("活资料"), dao.allSourcesOnce().map { it.title })
        assertEquals(listOf("活错题"), dao.allWrongOnce().map { it.question })
        assertEquals(listOf("活卡"), dao.allCardsOnce().map { it.front })
        assertEquals(listOf("活讲义"), dao.allDecksOnce().map { it.title })
        assertEquals(0, dao.countTrash())
        assertEquals(1, dao.allEvidenceOnce().size)
        assertEquals("函数", dao.allConceptsOnce().single().name)

        // 本机档案/密钥保留；文件里的敏感字段不生效且被强制清空。
        val prefs = store.currentPrefs()
        assertEquals(listOf("device"), prefs.profiles.map { it.id })
        assertEquals("DEVICE_KEY", prefs.profiles.single().encryptedKey)
        assertEquals("DEVICE_SEARCH", prefs.searchEncryptedKey)
        assertEquals("", prefs.webdavEncryptedPassword)
        assertEquals("", prefs.backupEncryptedPassword)
        assertEquals("", prefs.appLockPinHash)
        assertFalse(prefs.appLockEnabled)
        assertEquals("https://dav.example.com", prefs.webdavUrl)
    }

    @Test
    fun importCraftedSecretsAndTrashMarkersAreNotTrusted() = runBlocking {
        val viewModel = newViewModel()
        val crafted = JSONObject().apply {
            put("app", "PLENARA")
            put("messages", JSONArray())
            put(
                "sessions",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", 42); put("title", "伪造会话")
                        put("createdAt", now); put("updatedAt", now)
                        put("deletedAt", now) // 应被忽略，导入行恒为活行
                        put("autoDeleteDays", 999) // 非法值回落 0
                        put("draft", "伪造草稿")
                    },
                ),
            )
            put(
                "prefs",
                JSONObject().apply {
                    put("themeMode", "dark")
                    put("webdavEncryptedPassword", "CRAFTED_WEBDAV")
                    put("backupEncryptedPassword", "CRAFTED_BACKUP")
                    put("appLockPinHash", "CRAFTED_PIN")
                    put("appLockEnabled", true)
                    put("backupTreeUri", "content://crafted")
                    put(
                        "customToolsJson",
                        """[{"id":"ct1","name":"工具","url":"https://example.com",""" +
                            """"headersJson":"{\"Authorization\":\"CRAFTED_CT\"}"}]""",
                    )
                },
            )
        }.toString()

        import(viewModel, crafted)
        assertEquals("导入完成", viewModel.dataStatus.value)
        val session = dao.allSessionsOnce().single()
        assertEquals(42L, session.id)
        assertEquals(0L, session.deletedAt)
        assertEquals(0, session.autoDeleteDays)
        assertEquals("伪造草稿", session.draft)

        val prefs = store.currentPrefs()
        assertEquals("dark", prefs.themeMode)
        assertEquals("", prefs.webdavEncryptedPassword)
        assertEquals("", prefs.backupEncryptedPassword)
        assertEquals("", prefs.appLockPinHash)
        assertFalse(prefs.appLockEnabled)
        assertEquals("", prefs.backupTreeUri)
        assertFalse(prefs.customToolsJson.contains("CRAFTED_CT"))
    }

    @Test
    fun importMalformedJsonKeepsExistingData() = runBlocking {
        dao.insertSession(
            SessionEntity(title = "原有会话", createdAt = now, updatedAt = now),
        )
        val viewModel = newViewModel()

        import(viewModel, "{这不是 JSON")
        assertTrue(
            "dataStatus=${viewModel.dataStatus.value}",
            viewModel.dataStatus.value?.startsWith("导入失败") == true,
        )
        assertEquals(listOf("原有会话"), dao.allSessionsOnce().map { it.title })
    }

    @Test
    fun importMessageReferencingMissingSessionRejectedBeforeWipe() = runBlocking {
        dao.insertSession(
            SessionEntity(title = "原有会话", createdAt = now, updatedAt = now),
        )
        val viewModel = newViewModel()
        val broken = JSONObject().apply {
            put(
                "sessions",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", 1); put("title", "新会话")
                        put("createdAt", now); put("updatedAt", now)
                    },
                ),
            )
            put(
                "messages",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", 1); put("sessionId", 999)
                        put("role", "user"); put("content", "孤儿消息")
                        put("createdAt", now)
                    },
                ),
            )
        }.toString()

        import(viewModel, broken)
        assertTrue(
            "dataStatus=${viewModel.dataStatus.value}",
            viewModel.dataStatus.value?.startsWith("导入失败") == true,
        )
        // FK 闭包校验在删表前：原有数据完好。
        assertEquals(listOf("原有会话"), dao.allSessionsOnce().map { it.title })
        assertTrue(dao.allMessagesOnce().isEmpty())
    }
}

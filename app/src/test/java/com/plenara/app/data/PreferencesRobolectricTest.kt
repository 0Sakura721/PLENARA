package com.plenara.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Preferences JSON（org.json 在 Robolectric 下真实可用）+ DataStore
 * 往返。钳制矩阵在 JsonLayerRobolectricTest，这里测容错解析与
 * SettingsStore 的持久化/档案管理（不走 Keystore：Robolectric 无
 * AndroidKeyStore，saveProfile 只传空 apiKey / 预置 encryptedKey）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreferencesRobolectricTest {

    private lateinit var context: Context
    private lateinit var store: SettingsStore

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        store = SettingsStore(context)
        // DataStore 文件在同一 sandbox 内跨用例共享，先清干净。
        store.resetAll()
    }

    private fun profile(
        id: String = "p1",
        name: String = "配置一",
        baseUrl: String = "https://api.deepseek.com",
        model: String = "deepseek-flash",
        encryptedKey: String = "",
    ) = ProviderProfile(
        id = id, name = name, baseUrl = baseUrl, model = model,
        encryptedKey = encryptedKey,
    )

    // ---- DataStore 往返 ----

    @Test
    fun dataStoreDefaultsWhenEmpty() = runBlocking {
        val prefs = store.currentPrefs()
        assertEquals(AppPreferences(), prefs)
        assertEquals("system", prefs.themeMode)
        assertEquals(30, prefs.trashRetentionDays)
        assertTrue(prefs.profiles.isEmpty())
        assertEquals(TutorProfile.DEFAULT_TUTORS, prefs.tutors)
    }

    @Test
    fun dataStoreWriteReadRoundTrip() = runBlocking {
        store.update {
            it.copy(
                themeMode = "dark",
                fontScale = 1.2f,
                temperature = 0.3f,
                contextLimit = 50,
                quickPrompts = listOf("甲", "乙"),
                onboardingDone = true,
                trashRetentionDays = 7,
                webdavUrl = "https://dav.example.com",
                appLockEnabled = true,
            )
        }
        val read = store.currentPrefs()
        assertEquals("dark", read.themeMode)
        assertEquals(1.2f, read.fontScale)
        assertEquals(0.3f, read.temperature)
        assertEquals(50, read.contextLimit)
        assertEquals(listOf("甲", "乙"), read.quickPrompts)
        assertTrue(read.onboardingDone)
        assertEquals(7, read.trashRetentionDays)
        assertEquals("https://dav.example.com", read.webdavUrl)
        assertTrue(read.appLockEnabled)

        // 新 SettingsStore 实例（同 context）读到同一份持久化数据。
        val reread = SettingsStore(context).prefs.first()
        assertEquals(read, reread)
    }

    @Test
    fun dataStoreUpdateAccumulatesAndResetClears() = runBlocking {
        store.update { it.copy(themeMode = "dark") }
        store.update { it.copy(fontScale = 1.4f) }
        var prefs = store.currentPrefs()
        assertEquals("dark", prefs.themeMode)
        assertEquals(1.4f, prefs.fontScale)

        store.resetAll()
        prefs = store.currentPrefs()
        assertEquals(AppPreferences(), prefs)
    }

    @Test
    fun saveProfileNormalizesAndActivatesFirst() = runBlocking {
        val saved = store.saveProfile(
            profile(
                name = "  配置一  ",
                baseUrl = "https://api.deepseek.com/chat/completions/",
                model = "  deepseek-flash  ",
                encryptedKey = "ENC1",
            ),
            apiKey = "",
        )
        assertEquals("配置一", saved.name)
        assertEquals("https://api.deepseek.com", saved.baseUrl)
        assertEquals("deepseek-flash", saved.model)
        // 空 apiKey + 无既有档案：保留传入的 encryptedKey，不走 Keystore。
        assertEquals("ENC1", saved.encryptedKey)

        val prefs = store.currentPrefs()
        assertEquals(listOf("p1"), prefs.profiles.map { it.id })
        assertEquals("p1", prefs.activeProfileId)
        assertEquals("ENC1", prefs.activeProfile()!!.encryptedKey)
    }

    @Test
    fun saveProfileBlankKeyKeepsStoredKeyAndActiveId() = runBlocking {
        store.saveProfile(profile(encryptedKey = "ENC1"), apiKey = "")
        store.saveProfile(profile(id = "p2", name = "配置二"), apiKey = "")
        // 第二个档案不抢 active。
        assertEquals("p1", store.currentPrefs().activeProfileId)

        // 改名保存、apiKey 留空：旧密文保留。
        val renamed = store.saveProfile(
            profile(name = "改名", encryptedKey = ""),
            apiKey = "",
        )
        assertEquals("ENC1", renamed.encryptedKey)
        val prefs = store.currentPrefs()
        assertEquals(2, prefs.profiles.size)
        assertEquals("改名", prefs.profiles.first { it.id == "p1" }.name)
        assertEquals("ENC1", prefs.profiles.first { it.id == "p1" }.encryptedKey)
    }

    @Test
    fun saveConfigRecordsEndpointHistory() = runBlocking {
        store.saveConfig(
            profile(baseUrl = "https://a.example.com/v1/"),
            apiKey = "",
            poolPlainKeys = emptyList(),
        )
        store.saveConfig(
            profile(id = "p2", baseUrl = "https://b.example.com"),
            apiKey = "",
            poolPlainKeys = emptyList(),
        )
        // 重复端点去重并移到最前。
        store.saveConfig(
            profile(id = "p3", baseUrl = "https://a.example.com/v1"),
            apiKey = "",
            poolPlainKeys = emptyList(),
        )
        assertEquals(
            listOf("https://a.example.com/v1", "https://b.example.com"),
            store.currentPrefs().endpointHistory,
        )
    }

    @Test
    fun deleteAndSetActiveProfile() = runBlocking {
        store.saveProfile(profile(), apiKey = "")
        store.saveProfile(profile(id = "p2", name = "二"), apiKey = "")

        store.setActiveProfile("不存在")
        assertEquals("p1", store.currentPrefs().activeProfileId)
        store.setActiveProfile("p2")
        assertEquals("p2", store.currentPrefs().activeProfileId)

        // 删掉 active：回落到第一个剩余档案。
        store.deleteProfile("p2")
        var prefs = store.currentPrefs()
        assertEquals(listOf("p1"), prefs.profiles.map { it.id })
        assertEquals("p1", prefs.activeProfileId)

        store.deleteProfile("p1")
        prefs = store.currentPrefs()
        assertTrue(prefs.profiles.isEmpty())
        assertEquals("", prefs.activeProfileId)
    }

    @Test
    fun updateProfileOnlyTouchesTarget() = runBlocking {
        store.saveProfile(profile(), apiKey = "")
        store.updateProfile("p1") { it.copy(model = "deepseek-pro") }
        store.updateProfile("不存在") { it.copy(model = "x") }
        assertEquals("deepseek-pro", store.currentPrefs().profiles.single().model)
    }

    // ---- JSON 容错解析 ----

    @Test
    fun fromJsonMalformedFallsBackToDefaults() {
        assertEquals(AppPreferences(), appPreferencesFromJson("不是 JSON"))
        assertEquals(AppPreferences(), appPreferencesFromJson(""))
        assertEquals(AppPreferences(), appPreferencesFromJson("[1,2]"))
        assertEquals(AppPreferences(), appPreferencesFromJson("{}"))
    }

    @Test
    fun fromJsonWrongTypesFallBackPerField() {
        val prefs = appPreferencesFromJson(
            """
            {
              "themeMode": "dark",
              "fontScale": "很大",
              "temperature": null,
              "contextLimit": "五十",
              "streaming": "yes",
              "quickPrompts": "不是数组",
              "profiles": {"不是": "数组"},
              "tutors": [],
              "backupHistoryJson": "不是数组",
              "endpointHistory": [" https://a.example.com ", "", "https://a.example.com"]
            }
            """.trimIndent(),
        )
        val defaults = AppPreferences()
        assertEquals("dark", prefs.themeMode)
        assertEquals(defaults.fontScale, prefs.fontScale)
        assertEquals(defaults.temperature, prefs.temperature)
        assertEquals(defaults.contextLimit, prefs.contextLimit)
        assertEquals(defaults.quickPrompts, prefs.quickPrompts)
        assertTrue(prefs.profiles.isEmpty())
        // 空 tutors 数组回落默认导师团（不能没有导师）。
        assertEquals(TutorProfile.DEFAULT_TUTORS, prefs.tutors)
        assertEquals("[]", prefs.backupHistoryJson)
        // endpointHistory 去空白、去空、去重。
        assertEquals(listOf("https://a.example.com"), prefs.endpointHistory)
    }

    @Test
    fun fromJsonQuickPromptsTrimmedAndEndpointHistoryCapped() {
        val history = (1..12).joinToString(",") { "\"https://e$it.example.com\"" }
        val prefs = appPreferencesFromJson(
            """{"quickPrompts": [" 甲 ", "", "乙"], "endpointHistory": [$history]}""",
        )
        assertEquals(listOf("甲", "乙"), prefs.quickPrompts)
        assertEquals(8, prefs.endpointHistory.size)
        assertEquals("https://e1.example.com", prefs.endpointHistory.first())
    }

    @Test
    fun fromJsonLegacyProfileSeedsParamsAndProvider() {
        // v0.5 形态：档案无 params/providerId，继承全局采样参数并按域名推断。
        val prefs = appPreferencesFromJson(
            """
            {
              "temperature": 0.2, "topP": 0.5, "maxTokens": 1234,
              "profiles": [{
                "id": "old", "name": "旧配置",
                "baseUrl": "https://api.deepseek.com",
                "model": "deepseek-chat", "encryptedKey": "ENC_OLD"
              }],
              "activeProfileId": "old"
            }
            """.trimIndent(),
        )
        val loaded = prefs.profiles.single()
        assertEquals("deepseek", loaded.providerId)
        assertEquals("ENC_OLD", loaded.encryptedKey)
        assertEquals(0.2, loaded.params.temperature, 1e-6)
        assertEquals(0.5, loaded.params.topP, 1e-6)
        assertEquals(1234, loaded.params.maxTokens)
        assertEquals(loaded, prefs.activeProfile())
    }

    @Test
    fun fromJsonLegacyAccentMigratesOnlyWithoutStylePreset() {
        val oldTeal = 0xFF0E5A63L
        // 无 stylePreset + 旧默认青色 -> 新默认蓝。
        val migrated = appPreferencesFromJson("""{"accentColor": $oldTeal}""")
        assertEquals(AppPreferences().accentColor, migrated.accentColor)
        // 有 stylePreset（新版本写过）则保留用户选的青色。
        val kept = appPreferencesFromJson(
            """{"accentColor": $oldTeal, "stylePreset": "classic"}""",
        )
        assertEquals(oldTeal, kept.accentColor)
        // 非默认色一律保留。
        val custom = appPreferencesFromJson("""{"accentColor": 4278190335}""")
        assertEquals(4278190335L, custom.accentColor)
    }

    @Test
    fun toJsonFromJsonFullRoundTrip() {
        val original = AppPreferences(
            themeMode = "dark",
            accentColor = 0xFF112233,
            fontScale = 1.2f,
            temperature = 0.3f,
            topP = 0.9f,
            maxTokens = 2048,
            contextLimit = 42,
            quickPrompts = listOf("甲", "乙"),
            profiles = listOf(
                profile(encryptedKey = "ENC_MAIN").copy(
                    providerId = "openai",
                    multiModelMode = "rotate",
                    visionEnabled = false,
                    audioEnabled = true,
                    context = ContextSettings(
                        maxMessages = 20, tokenBudget = 8000,
                        truncateStrategy = "summary",
                        sendSystemPrompt = false,
                    ),
                    summary = SummarySettings(
                        enabled = true, thresholdMessages = 30,
                        keepRecent = 8, summaryPrompt = "摘要提示",
                    ),
                    thinkingRules = listOf(
                        ThinkingRule(pattern = "pro", level = "max", maxTokensFloor = 4096),
                    ),
                    params = ModelParamSettings(
                        temperature = 0.4, topP = 0.8, maxTokens = 1024,
                        presencePenalty = 0.1, presencePenaltyEnabled = true,
                        seed = 7, seedEnabled = true,
                        stopSequences = listOf("STOP"), stopEnabled = true,
                    ),
                    customHeaders = listOf(HeaderEntry("X-Test", "v")),
                    advanced = AdvancedSettings(
                        maxConcurrency = 3, retryCount = 2,
                        keyPoolEnabled = true, keyRotation = "roundRobin",
                        extraBodyJson = """{"a":1}""",
                    ),
                    keyPool = listOf(
                        KeyEntry(id = "k1", encryptedKey = "ENC_POOL", requestCount = 5),
                    ),
                ),
            ),
            activeProfileId = "p1",
            tutors = listOf(
                TutorProfile("t1", "导师", "主讲", "提示", 0xFF000001, enabled = false),
            ),
            roundtableRounds = 3,
            searchEncryptedKey = "ENC_SEARCH",
            endpointHistory = listOf("https://a.example.com"),
            motionLevel = "light",
            agentToolRounds = 5,
            dailyReminderHour = 7,
            dailyReminderMinute = 30,
            diagnosisMode = "always",
            autoBackupMode = "daily",
            backupEncryptedPassword = "ENC_BACKUP_PW",
            webdavEncryptedPassword = "ENC_WEBDAV_PW",
            trashRetentionDays = 7,
            autoDeleteDefaultDays = 30,
            appLockEnabled = true,
            appLockPinHash = "PIN_HASH",
            appLockTimeoutMinutes = 5,
            flagSecureEnabled = true,
        )
        val restored = appPreferencesFromJson(original.toJson())
        assertEquals(original, restored)
        // 存储形态确实带密文字段（导出剥离是 ViewModel 的事，见导出测试）。
        val stored = JSONObject(original.toJson())
        assertEquals("ENC_WEBDAV_PW", stored.getString("webdavEncryptedPassword"))
        assertEquals("PIN_HASH", stored.getString("appLockPinHash"))
        assertTrue(restored.activeProfile()!!.hasKey)
    }

    @Test
    fun modelSlotsAndSourceFolders_roundTripAndTolerantParse() {
        val original = AppPreferences(
            profiles = listOf(profile("p1"), profile("p2")),
            activeProfileId = "p1",
            modelSlotOutlineProfileId = "p2",
            modelSlotQuizProfileId = "p2",
            sourceFolders = listOf(
                SourceFolder(id = "f1", name = "生物", colorArgb = 0xFF112233),
                SourceFolder(id = "f2", name = "数学"),
            ),
            sourceFolderBySourceId = mapOf(7L to "f1", 9L to "f2"),
        )
        assertEquals(original, appPreferencesFromJson(original.toJson()))

        // 容错：槽位非字符串 -> 空；文件夹裸字符串条目、重名去重；
        // 分配数组形态、未知文件夹与坏 sourceId 被丢弃。
        val tolerant = appPreferencesFromJson(
            """
            {
              "modelSlotOutlineProfileId": 42,
              "modelSlotContentProfileId": " p2 ",
              "sourceFolders": ["生物", {"id":"f2","name":"数学"},
                {"id":"f3","name":"生物"}, {"name":""}, 123],
              "sourceFolderBySourceId": [
                {"sourceId": 7, "folderId": "生物"},
                {"sourceId": 8, "folderId": "不存在"},
                {"sourceId": -1, "folderId": "f2"},
                {"sourceId": 9, "folderId": 5}
              ]
            }
            """.trimIndent(),
        )
        assertEquals("", tolerant.modelSlotOutlineProfileId)
        assertEquals("p2", tolerant.modelSlotContentProfileId)
        assertEquals(listOf("生物", "数学"), tolerant.sourceFolders.map { it.name })
        assertEquals(mapOf(7L to "生物"), tolerant.sourceFolderBySourceId)
        assertEquals("生物", tolerant.sourceFolderOf(7L)!!.name)

        // 旧版本 JSON（无新字段）解析为默认值。
        val legacy = appPreferencesFromJson("""{"themeMode":"dark"}""")
        assertEquals("", legacy.modelSlotTtsProfileId)
        assertTrue(legacy.sourceFolders.isEmpty())
        assertTrue(legacy.sourceFolderBySourceId.isEmpty())
    }
}

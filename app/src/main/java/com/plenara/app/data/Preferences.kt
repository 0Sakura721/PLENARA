package com.plenara.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * One complete model configuration preset (Operit-style, v0.6.0): endpoint,
 * model list, capability flags, context / summary / thinking rules,
 * sampling parameters, custom headers and advanced queue / key-pool
 * settings. Keys are stored Keystore-encrypted. See ModelConfig.kt.
 */
data class ProviderProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    /** Model name, or several comma-separated models (see [modelList]). */
    val model: String,
    /** Keystore-encrypted API key; empty means none configured. */
    val encryptedKey: String = "",
    /** Provider template id, see [ProviderTemplates]. */
    val providerId: String = "deepseek",
    /** With several models: "fallback" （故障切换） | "rotate" （轮询）. */
    val multiModelMode: String = "fallback",
    val visionEnabled: Boolean = true,
    val audioEnabled: Boolean = false,
    val videoEnabled: Boolean = false,
    /** DeepSeek Responses-endpoint server-side web search. */
    val deepSeekSearchEnabled: Boolean = false,
    /** Native tool calling; off = built-in block parsing. */
    val toolCallEnabled: Boolean = false,
    /** Set when native tool calling failed and PLENARA fell back. */
    val toolCallFallback: Boolean = false,
    val context: ContextSettings = ContextSettings(),
    val summary: SummarySettings = SummarySettings(),
    val thinkingRules: List<ThinkingRule> = emptyList(),
    val params: ModelParamSettings = ModelParamSettings(),
    val customHeaders: List<HeaderEntry> = emptyList(),
    val advanced: AdvancedSettings = AdvancedSettings(),
    val keyPool: List<KeyEntry> = emptyList(),
) {
    val hasKey: Boolean get() = encryptedKey.isNotBlank()
}


/** One roundtable tutor （圆桌导师）: original persona, fully user-editable. */
data class TutorProfile(
    val id: String,
    val name: String,
    /** Short role label, e.g. 主讲 / 质疑 / 举例 / 考官. */
    val role: String,
    /** Role instruction injected into that tutor's system prompt. */
    val prompt: String,
    /** ARGB accent color for avatar / name. */
    val colorArgb: Long,
    val enabled: Boolean = true,
) {
    companion object {
        val DEFAULT_TUTORS: List<TutorProfile> = listOf(
            TutorProfile(
                id = "lead",
                name = "明衡",
                role = "主讲",
                prompt = "你是圆桌的主讲：负责把主题的骨架讲清楚——核心概念、逻辑链条、关键结论。" +
                    "结构先行，推进节奏；其他导师插话后，你负责收束并决定下一步讲什么。",
                colorArgb = 0xFF0E5A63,
            ),
            TutorProfile(
                id = "critic",
                name = "砺锋",
                role = "质疑",
                prompt = "你是圆桌的质疑者：专挑含糊、跳步和想当然。追问定义是否严密、结论的前提是什么、" +
                    "有没有反例；也向学习者抛尖锐问题检验他是不是真懂。犀利但就事论事，不抬杠。",
                colorArgb = 0xFFB3261E,
            ),
            TutorProfile(
                id = "examples",
                name = "喻然",
                role = "举例",
                prompt = "你是圆桌的举例者：把抽象概念落到具体例子、生活类比和可动手的小实验上。" +
                    "例子要贴切且能揭示本质，讲完点明例子与概念的对应关系，也指出类比的边界。",
                colorArgb = 0xFF7A4E00,
            ),
            TutorProfile(
                id = "examiner",
                name = "衡尺",
                role = "考官",
                prompt = "你是圆桌的考官：在关键节点出题检验掌握（多用 plenara-quiz 块），" +
                    "判分后讲清错因与正确思路；根据答题表现调整难度，专攻薄弱点。",
                colorArgb = 0xFF3D5AFE,
                enabled = false,
            ),
        )
    }
}

/** All user-customizable app preferences, persisted as one JSON string. */
data class AppPreferences(
    /** "system" / "light" / "dark". */
    val themeMode: String = "system",
    val useDynamicColor: Boolean = false,
    /** ARGB accent color. */
    val accentColor: Long = 0xFF2AABEE,
    val fontScale: Float = 1.0f,
    /** "bubble" / "card" / "minimal". */
    val bubbleStyle: String = "bubble",
    val cornerRadius: Float = 18f,
    val showAvatar: Boolean = true,
    val showTimestamp: Boolean = true,
    val personaId: String = "professor",
    val customPrompt: String = "",
    /** "append" / "replace". */
    val customPromptMode: String = "append",
    val replyLanguage: String = "中文",
    /** "简洁" / "适中" / "详尽". */
    val replyLength: String = "适中",
    val temperature: Float = 0.7f,
    val topP: Float = 1.0f,
    /** 0 = unlimited. */
    val maxTokens: Int = 0,
    /** Max history messages sent as context. */
    val contextLimit: Int = 30,
    val streaming: Boolean = true,
    val quickPrompts: List<String> = DEFAULT_QUICK_PROMPTS,
    val widgetsEnabled: Boolean = true,
    val memoryEnabled: Boolean = true,
    val autoTts: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val keepScreenOn: Boolean = false,
    val profiles: List<ProviderProfile> = emptyList(),
    val activeProfileId: String = "",
    // ---- v3 ----
    /** Roundtable tutor roster (2-4 enabled take turns). */
    val tutors: List<TutorProfile> = TutorProfile.DEFAULT_TUTORS,
    /** Roundtable rounds per user message, 1..3. */
    val roundtableRounds: Int = 1,
    /** Send reasoning_effort (only some providers accept it). */
    val reasoningEnabled: Boolean = false,
    /** "low" / "medium" / "high". */
    val reasoningEffort: String = "medium",
    /** Tavily-compatible web search grounding. */
    val searchEnabled: Boolean = false,
    val searchEndpoint: String = "https://api.tavily.com/search",
    /** Keystore-encrypted search API key. */
    val searchEncryptedKey: String = "",
    val onboardingDone: Boolean = false,
    // ---- v4 ----
    /** "telegram" （电报风， default) / "classic" / "custom". */
    val stylePreset: String = "telegram",
    /** Chat backdrop: "doodle" / "gradient" / "plain". */
    val chatBackground: String = "doodle",
    // ---- v5 ----
    /** Floating pill bottom bar (Compact width); off = classic flat bar. */
    val floatingBottomBar: Boolean = true,
    /** DeepSeek thinking level: "off" / "low" / "high" / "max". */
    val deepSeekThinking: String = "high",
    /** DeepSeek smart routing: Flash normally, Pro+max for hard modes. */
    val smartRouting: Boolean = false,
    /** Reasoning card default: "expanded" / "collapsed" / "hidden". */
    val reasoningDisplay: String = "collapsed",
    // ---- v6 ----
    /** Recently used API endpoints, most recent first, capped at 8. */
    val endpointHistory: List<String> = emptyList(),
    // ---- v7 ----
    /** Motion level: "off" / "light" / "standard" (default). */
    val motionLevel: String = "standard",
    // ---- v8: agent （模型满血包） ----
    /** Max native tool-call rounds per reply, 1..12. */
    val agentToolRounds: Int = 8,
    /** Allow the model to fetch web pages via fetch_url tool. */
    val agentWebFetchEnabled: Boolean = true,
    /** Allow the model to actively web-search mid-loop (needs search key). */
    val agentWebSearchToolEnabled: Boolean = true,
    /** Allow the model to run JS in the on-device sandbox tool. */
    val agentJsEnabled: Boolean = true,
    /** Answer verification: "off" / "hard" （难题自动） / "always". */
    val answerReviewMode: String = "off",
    // ---- v1.0: full-power ----
    val embeddingModel: String = "",
    val imageGenEnabled: Boolean = false,
    val imageModel: String = "",
    val customToolsJson: String = "[]",
    val customToolsEnabled: Boolean = false,
    val allowIntranetTools: Boolean = false,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 20,
    val dailyReminderMinute: Int = 0,
    val autoLongMemory: Boolean = true,
    val ocrOnImport: Boolean = false,
    val delegateEnabled: Boolean = true,
    val askUserEnabled: Boolean = true,
    // v0.11.0 learning loop / polish / MCP / updates
    val diagnosisMode: String = "manual",
    val weeklyReportMondayHint: Boolean = true,
    val shareAutoSend: Boolean = false,
    val mcpServersJson: String = "[]",
    val mcpEnabled: Boolean = false,
    val updateCheckEnabled: Boolean = true,
    val lastUpdateCheckAt: Long = 0L,
    // ---- v0.11.1: backup / WebDAV / storage / trash / app lock ----
    /** Auto backup cadence: "off" / "daily" / "weekly". */
    val autoBackupMode: String = "off",
    /** SAF tree URI the auto backup writes into; empty = not chosen. */
    val backupTreeUri: String = "",
    /** Encrypt backup files with a user password (see BackupCrypto). */
    val backupEncryptEnabled: Boolean = false,
    /**
     * Keystore-encrypted backup password (plaintext is the BackupCrypto
     * password). NEVER include in any export/backup payload.
     */
    val backupEncryptedPassword: String = "",
    val lastAutoBackupAt: Long = 0L,
    /** JSON array of past backup records, shape owned by the ViewModel. */
    val backupHistoryJson: String = "[]",
    val webdavEnabled: Boolean = false,
    val webdavUrl: String = "",
    val webdavUser: String = "",
    /**
     * Keystore-encrypted WebDAV password.
     * NEVER include in any export/backup payload (ViewModel strips it).
     */
    val webdavEncryptedPassword: String = "",
    /** Allow plain http WebDAV (default https only). */
    val webdavAllowHttp: Boolean = false,
    val lastWebdavSyncAt: Long = 0L,
    /** Auto-clean cache older than N days: 0 = off, else 3 / 7 / 30. */
    val cacheAutoCleanDays: Int = 0,
    /** Trash retention days: 7 / 30 / 90, 0 = keep forever. */
    val trashRetentionDays: Int = 30,
    /** Default session auto-expire for new sessions: 0 / 1 / 7 / 30. */
    val autoDeleteDefaultDays: Int = 0,
    /** Session auto-expire deletes forever instead of using the trash. */
    val autoDeleteHard: Boolean = false,
    val appLockEnabled: Boolean = false,
    /**
     * Salted PBKDF2 hash of the app-lock PIN (see PinLock).
     * NEVER include in any export/backup payload (ViewModel strips it).
     */
    val appLockPinHash: String = "",
    val appLockBiometric: Boolean = false,
    /** Re-lock after N minutes in background: 0 = immediately, 1 / 5. */
    val appLockTimeoutMinutes: Int = 0,
    /** FLAG_SECURE: block screenshots / recents preview. */
    val flagSecureEnabled: Boolean = false,
) {
    /** The active profile, falling back to the first one if the id is stale. */
    fun activeProfile(): ProviderProfile? =
        profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()

    companion object {
        val DEFAULT_QUICK_PROMPTS: List<String> = listOf(
            "举个例子",
            "出道题考我",
            "总结一下",
            "画个图演示",
            "我没懂，换个讲法",
            "做成闪卡",
        )
    }
}

fun AppPreferences.toJson(): String {
    val root = JSONObject()
    root.put("themeMode", themeMode)
    root.put("useDynamicColor", useDynamicColor)
    root.put("accentColor", accentColor)
    root.put("fontScale", fontScale.toDouble())
    root.put("bubbleStyle", bubbleStyle)
    root.put("cornerRadius", cornerRadius.toDouble())
    root.put("showAvatar", showAvatar)
    root.put("showTimestamp", showTimestamp)
    root.put("personaId", personaId)
    root.put("customPrompt", customPrompt)
    root.put("customPromptMode", customPromptMode)
    root.put("replyLanguage", replyLanguage)
    root.put("replyLength", replyLength)
    root.put("temperature", temperature.toDouble())
    root.put("topP", topP.toDouble())
    root.put("maxTokens", maxTokens)
    root.put("contextLimit", contextLimit)
    root.put("streaming", streaming)
    root.put("quickPrompts", JSONArray(quickPrompts))
    root.put("widgetsEnabled", widgetsEnabled)
    root.put("memoryEnabled", memoryEnabled)
    root.put("autoTts", autoTts)
    root.put("hapticsEnabled", hapticsEnabled)
    root.put("keepScreenOn", keepScreenOn)
    root.put(
        "profiles",
        JSONArray().apply {
            profiles.forEach { p -> put(p.toStoredJson()) }
        },
    )
    root.put("activeProfileId", activeProfileId)
    root.put(
        "tutors",
        JSONArray().apply {
            tutors.forEach { t ->
                put(
                    JSONObject().apply {
                        put("id", t.id)
                        put("name", t.name)
                        put("role", t.role)
                        put("prompt", t.prompt)
                        put("colorArgb", t.colorArgb)
                        put("enabled", t.enabled)
                    },
                )
            }
        },
    )
    root.put("roundtableRounds", roundtableRounds)
    root.put("reasoningEnabled", reasoningEnabled)
    root.put("reasoningEffort", reasoningEffort)
    root.put("searchEnabled", searchEnabled)
    root.put("searchEndpoint", searchEndpoint)
    root.put("searchEncryptedKey", searchEncryptedKey)
    root.put("onboardingDone", onboardingDone)
    root.put("stylePreset", stylePreset)
    root.put("chatBackground", chatBackground)
    root.put("floatingBottomBar", floatingBottomBar)
    root.put("deepSeekThinking", deepSeekThinking)
    root.put("smartRouting", smartRouting)
    root.put("reasoningDisplay", reasoningDisplay)
    root.put("endpointHistory", JSONArray(endpointHistory))
    root.put(
        "motionLevel",
        motionLevel.takeIf { it in setOf("off", "light", "standard") } ?: "standard",
    )
    root.put("agentToolRounds", agentToolRounds.coerceIn(1, 12))
    root.put("agentWebFetchEnabled", agentWebFetchEnabled)
    root.put("agentWebSearchToolEnabled", agentWebSearchToolEnabled)
    root.put("agentJsEnabled", agentJsEnabled)
    root.put(
        "answerReviewMode",
        answerReviewMode.takeIf { it in setOf("off", "hard", "always") } ?: "off",
    )
    root.put("embeddingModel", embeddingModel)
    root.put("imageGenEnabled", imageGenEnabled)
    root.put("imageModel", imageModel)
    root.put("customToolsJson", customToolsJson)
    root.put("customToolsEnabled", customToolsEnabled)
    root.put("allowIntranetTools", allowIntranetTools)
    root.put("dailyReminderEnabled", dailyReminderEnabled)
    root.put("dailyReminderHour", dailyReminderHour.coerceIn(0, 23))
    root.put("dailyReminderMinute", dailyReminderMinute.coerceIn(0, 59))
    root.put("autoLongMemory", autoLongMemory)
    root.put("ocrOnImport", ocrOnImport)
    root.put("delegateEnabled", delegateEnabled)
    root.put("askUserEnabled", askUserEnabled)
    root.put(
        "diagnosisMode",
        diagnosisMode.takeIf { it in setOf("always", "manual", "off") } ?: "manual",
    )
    root.put("weeklyReportMondayHint", weeklyReportMondayHint)
    root.put("shareAutoSend", shareAutoSend)
    root.put("mcpServersJson", mcpServersJson)
    root.put("mcpEnabled", mcpEnabled)
    root.put("updateCheckEnabled", updateCheckEnabled)
    root.put("lastUpdateCheckAt", lastUpdateCheckAt)
    root.put(
        "autoBackupMode",
        autoBackupMode.takeIf { it in setOf("off", "daily", "weekly") } ?: "off",
    )
    root.put("backupTreeUri", backupTreeUri)
    root.put("backupEncryptEnabled", backupEncryptEnabled)
    // Persisted locally only; export code must strip this field.
    root.put("backupEncryptedPassword", backupEncryptedPassword)
    root.put("lastAutoBackupAt", lastAutoBackupAt.coerceAtLeast(0L))
    root.put(
        "backupHistoryJson",
        backupHistoryJson.takeIf {
            runCatching { JSONArray(it) }.isSuccess
        } ?: "[]",
    )
    root.put("webdavEnabled", webdavEnabled)
    root.put("webdavUrl", webdavUrl)
    root.put("webdavUser", webdavUser)
    // Persisted locally only; export code must strip this field.
    root.put("webdavEncryptedPassword", webdavEncryptedPassword)
    root.put("webdavAllowHttp", webdavAllowHttp)
    root.put("lastWebdavSyncAt", lastWebdavSyncAt.coerceAtLeast(0L))
    root.put(
        "cacheAutoCleanDays",
        cacheAutoCleanDays.takeIf { it in setOf(0, 3, 7, 30) } ?: 0,
    )
    root.put(
        "trashRetentionDays",
        trashRetentionDays.takeIf { it in setOf(0, 7, 30, 90) } ?: 30,
    )
    root.put(
        "autoDeleteDefaultDays",
        autoDeleteDefaultDays.takeIf { it in setOf(0, 1, 7, 30) } ?: 0,
    )
    root.put("autoDeleteHard", autoDeleteHard)
    root.put("appLockEnabled", appLockEnabled)
    // Persisted locally only; export code must strip this field.
    root.put("appLockPinHash", appLockPinHash)
    root.put("appLockBiometric", appLockBiometric)
    root.put(
        "appLockTimeoutMinutes",
        appLockTimeoutMinutes.takeIf { it in setOf(0, 1, 5) } ?: 0,
    )
    root.put("flagSecureEnabled", flagSecureEnabled)
    return root.toString()
}

/** Tolerant parse: any missing or malformed field falls back to its default. */
fun appPreferencesFromJson(json: String): AppPreferences {
    val defaults = AppPreferences()
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return defaults

    fun str(key: String, fallback: String): String =
        if (root.has(key) && !root.isNull(key)) root.optString(key, fallback) else fallback

    fun bool(key: String, fallback: Boolean): Boolean =
        if (root.has(key) && !root.isNull(key)) root.optBoolean(key, fallback) else fallback

    fun float(key: String, fallback: Float): Float {
        if (!root.has(key) || root.isNull(key)) return fallback
        val value = root.optDouble(key, Double.NaN)
        return if (value.isNaN()) fallback else value.toFloat()
    }

    fun int(key: String, fallback: Int): Int =
        if (root.has(key) && !root.isNull(key)) root.optInt(key, fallback) else fallback

    fun long(key: String, fallback: Long): Long =
        if (root.has(key) && !root.isNull(key)) root.optLong(key, fallback) else fallback

    val quickPrompts = root.optJSONArray("quickPrompts")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    } ?: defaults.quickPrompts

    // v0.5 -> v0.6 migration seeding: a profile without its own "params"
    // inherits the old global temperature / topP / maxTokens; a profile
    // without "providerId" gets it inferred from its endpoint host; a
    // profile without "context" gets defaults (maxMessages 0 = follow the
    // global contextLimit). Existing profiles convert losslessly.
    val seedParams = ModelParamSettings(
        temperature = float("temperature", defaults.temperature).toDouble(),
        topP = float("topP", defaults.topP).toDouble(),
        maxTokens = int("maxTokens", defaults.maxTokens).coerceAtLeast(0),
    )
    val profiles = root.optJSONArray("profiles")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                providerProfileFromStoredJson(obj, seedParams)?.let { add(it) }
            }
        }
    } ?: defaults.profiles

    val endpointHistory = root.optJSONArray("endpointHistory")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty() && item !in this) add(item)
            }
        }.take(8)
    } ?: defaults.endpointHistory

    val tutors = root.optJSONArray("tutors")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                add(
                    TutorProfile(
                        id = id,
                        name = name,
                        role = obj.optString("role"),
                        prompt = obj.optString("prompt"),
                        colorArgb = obj.optLong("colorArgb", 0xFF0E5A63),
                        enabled = obj.optBoolean("enabled", true),
                    ),
                )
            }
        }.takeIf { it.isNotEmpty() }
    } ?: defaults.tutors

    return AppPreferences(
        themeMode = str("themeMode", defaults.themeMode),
        useDynamicColor = bool("useDynamicColor", defaults.useDynamicColor),
        accentColor = if (root.has("accentColor") && !root.isNull("accentColor")) {
            val stored = root.optLong("accentColor", defaults.accentColor)
            // Pre-v4 installs that never changed the old teal default get the
            // new Telegram-blue default; any other stored accent is kept.
            if (!root.has("stylePreset") && stored == 0xFF0E5A63L) {
                defaults.accentColor
            } else {
                stored
            }
        } else {
            defaults.accentColor
        },
        fontScale = float("fontScale", defaults.fontScale).takeIf { it.isFinite() }?.coerceIn(0.7f, 1.6f) ?: defaults.fontScale,
        bubbleStyle = str("bubbleStyle", defaults.bubbleStyle),
        cornerRadius = float("cornerRadius", defaults.cornerRadius).takeIf { it.isFinite() }?.coerceIn(0f, 40f) ?: defaults.cornerRadius,
        showAvatar = bool("showAvatar", defaults.showAvatar),
        showTimestamp = bool("showTimestamp", defaults.showTimestamp),
        personaId = str("personaId", defaults.personaId),
        customPrompt = str("customPrompt", defaults.customPrompt),
        customPromptMode = str("customPromptMode", defaults.customPromptMode),
        replyLanguage = str("replyLanguage", defaults.replyLanguage),
        replyLength = str("replyLength", defaults.replyLength),
        temperature = float("temperature", defaults.temperature).takeIf { it.isFinite() }?.coerceIn(0f, 2f) ?: defaults.temperature,
        topP = float("topP", defaults.topP).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: defaults.topP,
        maxTokens = int("maxTokens", defaults.maxTokens),
        contextLimit = int("contextLimit", defaults.contextLimit),
        streaming = bool("streaming", defaults.streaming),
        quickPrompts = quickPrompts,
        widgetsEnabled = bool("widgetsEnabled", defaults.widgetsEnabled),
        memoryEnabled = bool("memoryEnabled", defaults.memoryEnabled),
        autoTts = bool("autoTts", defaults.autoTts),
        hapticsEnabled = bool("hapticsEnabled", defaults.hapticsEnabled),
        keepScreenOn = bool("keepScreenOn", defaults.keepScreenOn),
        profiles = profiles,
        activeProfileId = str("activeProfileId", defaults.activeProfileId),
        tutors = tutors,
        roundtableRounds = int("roundtableRounds", defaults.roundtableRounds).coerceIn(1, 3),
        reasoningEnabled = bool("reasoningEnabled", defaults.reasoningEnabled),
        reasoningEffort = str("reasoningEffort", defaults.reasoningEffort),
        searchEnabled = bool("searchEnabled", defaults.searchEnabled),
        searchEndpoint = str("searchEndpoint", defaults.searchEndpoint),
        searchEncryptedKey = str("searchEncryptedKey", defaults.searchEncryptedKey),
        onboardingDone = bool("onboardingDone", defaults.onboardingDone),
        stylePreset = str("stylePreset", defaults.stylePreset),
        chatBackground = str("chatBackground", defaults.chatBackground),
        floatingBottomBar = bool("floatingBottomBar", defaults.floatingBottomBar),
        deepSeekThinking = str("deepSeekThinking", defaults.deepSeekThinking)
            .takeIf { it in setOf("off", "low", "high", "max") }
            ?: defaults.deepSeekThinking,
        smartRouting = bool("smartRouting", defaults.smartRouting),
        reasoningDisplay = str("reasoningDisplay", defaults.reasoningDisplay)
            .takeIf { it in setOf("expanded", "collapsed", "hidden") }
            ?: defaults.reasoningDisplay,
        endpointHistory = endpointHistory,
        motionLevel = str("motionLevel", defaults.motionLevel)
            .takeIf { it in setOf("off", "light", "standard") }
            ?: defaults.motionLevel,
        agentToolRounds = int("agentToolRounds", defaults.agentToolRounds)
            .coerceIn(1, 12),
        agentWebFetchEnabled = bool(
            "agentWebFetchEnabled", defaults.agentWebFetchEnabled,
        ),
        agentWebSearchToolEnabled = bool(
            "agentWebSearchToolEnabled", defaults.agentWebSearchToolEnabled,
        ),
        agentJsEnabled = bool("agentJsEnabled", defaults.agentJsEnabled),
        answerReviewMode = str("answerReviewMode", defaults.answerReviewMode)
            .takeIf { it in setOf("off", "hard", "always") }
            ?: defaults.answerReviewMode,
        embeddingModel = str("embeddingModel", defaults.embeddingModel),
        imageGenEnabled = bool("imageGenEnabled", defaults.imageGenEnabled),
        imageModel = str("imageModel", defaults.imageModel),
        customToolsJson = str("customToolsJson", defaults.customToolsJson),
        customToolsEnabled = bool("customToolsEnabled", defaults.customToolsEnabled),
        allowIntranetTools = bool("allowIntranetTools", defaults.allowIntranetTools),
        dailyReminderEnabled = bool("dailyReminderEnabled", defaults.dailyReminderEnabled),
        dailyReminderHour = int("dailyReminderHour", defaults.dailyReminderHour).coerceIn(0, 23),
        dailyReminderMinute = int("dailyReminderMinute", defaults.dailyReminderMinute).coerceIn(0, 59),
        autoLongMemory = bool("autoLongMemory", defaults.autoLongMemory),
        ocrOnImport = bool("ocrOnImport", defaults.ocrOnImport),
        delegateEnabled = bool("delegateEnabled", defaults.delegateEnabled),
        askUserEnabled = bool("askUserEnabled", defaults.askUserEnabled),
        diagnosisMode = str("diagnosisMode", defaults.diagnosisMode)
            .takeIf { it in setOf("always", "manual", "off") }
            ?: defaults.diagnosisMode,
        weeklyReportMondayHint = bool(
            "weeklyReportMondayHint", defaults.weeklyReportMondayHint,
        ),
        shareAutoSend = bool("shareAutoSend", defaults.shareAutoSend),
        mcpServersJson = str("mcpServersJson", defaults.mcpServersJson),
        mcpEnabled = bool("mcpEnabled", defaults.mcpEnabled),
        updateCheckEnabled = bool("updateCheckEnabled", defaults.updateCheckEnabled),
        lastUpdateCheckAt = long("lastUpdateCheckAt", defaults.lastUpdateCheckAt)
            .coerceAtLeast(0L),
        autoBackupMode = str("autoBackupMode", defaults.autoBackupMode)
            .takeIf { it in setOf("off", "daily", "weekly") }
            ?: defaults.autoBackupMode,
        backupTreeUri = str("backupTreeUri", defaults.backupTreeUri),
        backupEncryptEnabled = bool(
            "backupEncryptEnabled", defaults.backupEncryptEnabled,
        ),
        backupEncryptedPassword = str(
            "backupEncryptedPassword", defaults.backupEncryptedPassword,
        ),
        lastAutoBackupAt = long("lastAutoBackupAt", defaults.lastAutoBackupAt)
            .coerceAtLeast(0L),
        backupHistoryJson = str("backupHistoryJson", defaults.backupHistoryJson)
            .takeIf { runCatching { JSONArray(it) }.isSuccess }
            ?: defaults.backupHistoryJson,
        webdavEnabled = bool("webdavEnabled", defaults.webdavEnabled),
        webdavUrl = str("webdavUrl", defaults.webdavUrl),
        webdavUser = str("webdavUser", defaults.webdavUser),
        webdavEncryptedPassword = str(
            "webdavEncryptedPassword", defaults.webdavEncryptedPassword,
        ),
        webdavAllowHttp = bool("webdavAllowHttp", defaults.webdavAllowHttp),
        lastWebdavSyncAt = long("lastWebdavSyncAt", defaults.lastWebdavSyncAt)
            .coerceAtLeast(0L),
        cacheAutoCleanDays = int("cacheAutoCleanDays", defaults.cacheAutoCleanDays)
            .takeIf { it in setOf(0, 3, 7, 30) }
            ?: defaults.cacheAutoCleanDays,
        trashRetentionDays = int("trashRetentionDays", defaults.trashRetentionDays)
            .takeIf { it in setOf(0, 7, 30, 90) }
            ?: defaults.trashRetentionDays,
        autoDeleteDefaultDays = int(
            "autoDeleteDefaultDays", defaults.autoDeleteDefaultDays,
        ).takeIf { it in setOf(0, 1, 7, 30) }
            ?: defaults.autoDeleteDefaultDays,
        autoDeleteHard = bool("autoDeleteHard", defaults.autoDeleteHard),
        appLockEnabled = bool("appLockEnabled", defaults.appLockEnabled),
        appLockPinHash = str("appLockPinHash", defaults.appLockPinHash),
        appLockBiometric = bool("appLockBiometric", defaults.appLockBiometric),
        appLockTimeoutMinutes = int(
            "appLockTimeoutMinutes", defaults.appLockTimeoutMinutes,
        ).takeIf { it in setOf(0, 1, 5) }
            ?: defaults.appLockTimeoutMinutes,
        flagSecureEnabled = bool("flagSecureEnabled", defaults.flagSecureEnabled),
    )
}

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

/**
 * Model slots (v0.12): different lesson-generation stages may use
 * different provider profiles (e.g. a fast model for the outline, a
 * strong one for content, a cheap one for quizzes). A blank slot id in
 * [AppPreferences] means "follow the active profile".
 */
enum class ModelSlot(val key: String, val label: String) {
    OUTLINE("outline", "大纲"),
    CONTENT("content", "内容"),
    QUIZ("quiz", "出题"),
    TTS("tts", "语音"),
}

/**
 * One user folder in the source library （资料文件夹， v0.12). Folders
 * live in preferences (not the database): [AppPreferences.sourceFolders]
 * holds the folder list and
 * [AppPreferences.sourceFolderBySourceId] maps source id -> folder id,
 * so grouping needs no schema migration.
 */
data class SourceFolder(
    val id: String,
    val name: String,
    /** ARGB accent color for the folder chip / header. */
    val colorArgb: Long = 0xFF0E7C86,
)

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
    val reasoningDisplay: String = "stream",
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
    // ---- v0.12: model slots + source folders ----
    /**
     * Provider profile id for the outline stage; blank = follow
     * [activeProfileId]. See [ModelSlot] / [profileForSlot].
     */
    val modelSlotOutlineProfileId: String = "",
    /** Provider profile id for lesson content; blank = follow active. */
    val modelSlotContentProfileId: String = "",
    /** Provider profile id for quiz generation; blank = follow active. */
    val modelSlotQuizProfileId: String = "",
    /** Provider profile id for TTS / narration; blank = follow active. */
    val modelSlotTtsProfileId: String = "",
    /** Source-library folders, in display order (capped at 50). */
    val sourceFolders: List<SourceFolder> = emptyList(),
    /** Source id -> folder id; sources absent here are ungrouped. */
    val sourceFolderBySourceId: Map<Long, String> = emptyMap(),
    // ---- v0.12 integration: PBL / roundtable classmate / quiz results ----
    /** PBL projects JSON (shape owned by agent.PblProjects.listToJson). */
    val pblProjectsJson: String = "",
    /** AI classmate joins the roundtable (default off, v0.12). */
    val roundtableClassmateEnabled: Boolean = false,
    /**
     * Graded new-type quiz results by message id (JSON object, shape
     * owned by the ViewModel) so multiple/fill/short answers restore
     * after process death; single-choice keeps using quiz_attempts.
     */
    val quizResultsJson: String = "{}",
    // ---- v0.13 classroom mode ----
    /**
     * Classroom mode master switch (default on): off hides the
     * 进入课堂 entry, leaving only the plain deck player.
     */
    val classroomModeEnabled: Boolean = true,
    /** AI classmates speak during classroom lessons (default on). */
    val classroomClassmatesEnabled: Boolean = true,
    /** How many AI classmates sit in the classroom (1..3). */
    val classroomClassmateCount: Int = 2,
    /** Teacher narration voice during classroom lessons. */
    val classroomVoiceEnabled: Boolean = true,
    /** Suggested follow-up chips after replies (default on). */
    val followupSuggestionsEnabled: Boolean = true,
    // ---- v0.18 FEED 动态页 ----
    /**
     * 动态编辑方针 (brief): what the learner wants the feed to
     * write. Blank = agent.FeedCards.DEFAULT_BRIEF. Exported with
     * prefs (not sensitive).
     */
    val feedBrief: String = "",
    /** Auto-refresh the feed on open when stale (default on). */
    val feedAutoGenerate: Boolean = true,
    /** Last successful model generation time; 0 = never. */
    val feedLastGeneratedAt: Long = 0L,
    // ---- v0.19: feed periodic / classroom resume / language / TTS ----
    /**
     * Background periodic feed generation (WorkManager, see
     * agent.FeedWorker). Default on; the worker still no-ops until a
     * model is configured, and never notifies.
     */
    val feedPeriodicEnabled: Boolean = true,
    /** Periodic feed interval in hours, clamped to 1..168 on storage. */
    val feedPeriodicHours: Int = 12,
    /**
     * In-progress classroom snapshot (shape owned by
     * agent.ClassroomResumeCodec) so a lesson survives process death.
     * Device-local progress incl. the learner's answers: stripped
     * from every export/backup (see [forExport]).
     */
    val classroomResumeJson: String = "",
    /** UI language tag, e.g. "zh" / "en"; blank stores as "zh". */
    val language: String = "zh",
    /**
     * TTS engine mode: "system" (on-device) or a cloud/custom mode id
     * owned by the TTS layer. No key is stored here: cloud TTS reuses
     * the active provider profile's key.
     */
    val ttsMode: String = "system",
    /**
     * Cloud TTS endpoint base URL (blank = follow the provider
     * profile). Stored with any userinfo / query / fragment removed
     * so a pasted token can never persist or leave in an export.
     */
    val ttsBaseUrl: String = "",
    /** Cloud TTS model id; blank = provider default. */
    val ttsModel: String = "",
    /** Cloud TTS voice name/id; blank = provider default. */
    val ttsVoice: String = "",
    /** User-cloned / custom voice id; blank = none. Not a credential. */
    val ttsCustomVoiceId: String = "",
    /** AI classmates are read aloud in the classroom (default on). */
    val classmateVoiceEnabled: Boolean = true,
) {
    /** The active profile, falling back to the first one if the id is stale. */
    fun activeProfile(): ProviderProfile? =
        profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()

    /** Configured profile id for [slot]; blank means follow the active one. */
    fun modelSlotProfileId(slot: ModelSlot): String = when (slot) {
        ModelSlot.OUTLINE -> modelSlotOutlineProfileId
        ModelSlot.CONTENT -> modelSlotContentProfileId
        ModelSlot.QUIZ -> modelSlotQuizProfileId
        ModelSlot.TTS -> modelSlotTtsProfileId
    }.trim()

    /**
     * Profile to use for [slot]: the slot's own profile when configured
     * and still present, otherwise [activeProfile] (so deleting a
     * profile never breaks a stage).
     */
    fun profileForSlot(slot: ModelSlot): ProviderProfile? {
        val slotId = modelSlotProfileId(slot)
        if (slotId.isNotEmpty()) {
            profiles.firstOrNull { it.id == slotId }?.let { return it }
        }
        return activeProfile()
    }

    /** Copy with [slot] pointed at [profileId] (blank = follow active). */
    fun withModelSlot(slot: ModelSlot, profileId: String): AppPreferences {
        val cleaned = profileId.trim().take(128)
        return when (slot) {
            ModelSlot.OUTLINE -> copy(modelSlotOutlineProfileId = cleaned)
            ModelSlot.CONTENT -> copy(modelSlotContentProfileId = cleaned)
            ModelSlot.QUIZ -> copy(modelSlotQuizProfileId = cleaned)
            ModelSlot.TTS -> copy(modelSlotTtsProfileId = cleaned)
        }
    }

    /** Folder containing [sourceId], or null when ungrouped / stale. */
    fun sourceFolderOf(sourceId: Long): SourceFolder? {
        val folderId = sourceFolderBySourceId[sourceId] ?: return null
        return sourceFolders.firstOrNull { it.id == folderId }
    }

    /**
     * Copy with [sourceId] moved into [folderId] (null/blank/unknown
     * folder = ungrouped). Pure; the caller persists via updatePrefs.
     */
    fun withSourceInFolder(
        sourceId: Long,
        folderId: String?,
    ): AppPreferences {
        val target = folderId?.trim().orEmpty()
        val next = sourceFolderBySourceId.toMutableMap()
        if (target.isEmpty() || sourceFolders.none { it.id == target }) {
            next.remove(sourceId)
        } else {
            next[sourceId] = target
        }
        return copy(sourceFolderBySourceId = next)
    }

    /** Copy without folder [folderId]; its sources become ungrouped. */
    fun withoutSourceFolder(folderId: String): AppPreferences = copy(
        sourceFolders = sourceFolders.filterNot { it.id == folderId },
        sourceFolderBySourceId = sourceFolderBySourceId
            .filterValues { it != folderId },
    )

    /**
     * Copy safe to leave the device (export / backup payload): every
     * key, password, PIN hash and device-local bookkeeping field is
     * blanked, profile header values (which can carry credentials)
     * are emptied, and the classroom resume snapshot (the learner's
     * in-progress answers) is dropped. Callers that additionally
     * strip custom-tool / MCP header values keep doing so on top.
     * The v0.19 language / TTS fields carry no secret (cloud TTS
     * reuses the profile key) and are exported as-is; [ttsBaseUrl]
     * is already stored userinfo/query-free.
     */
    fun forExport(): AppPreferences = copy(
        profiles = profiles.map { profile ->
            profile.copy(
                encryptedKey = "",
                keyPool = profile.keyPool.map {
                    it.copy(encryptedKey = "")
                },
                customHeaders = profile.customHeaders.map {
                    it.copy(value = "")
                },
            )
        },
        searchEncryptedKey = "",
        backupEncryptedPassword = "",
        backupHistoryJson = "[]",
        backupTreeUri = "",
        webdavEncryptedPassword = "",
        appLockPinHash = "",
        classroomResumeJson = "",
        ttsBaseUrl = cleanTtsBaseUrl(ttsBaseUrl),
    )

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

private const val MAX_SOURCE_FOLDERS = 50
private const val MAX_SOURCE_FOLDER_ASSIGNMENTS = 2_000

/** Trims / caps a stored model-slot profile id; non-strings become blank. */
private fun cleanSlotProfileId(value: Any?): String =
    (value as? String)?.trim()?.take(128) ?: ""

/** Periodic feed interval bounds (hours); WorkManager minimum is 15 min. */
const val FEED_PERIODIC_MIN_HOURS = 1
const val FEED_PERIODIC_MAX_HOURS = 168

/** Caps a stored classroom resume snapshot; larger payloads are dropped. */
private const val MAX_CLASSROOM_RESUME_CHARS = 32_768

/** Language tag: trimmed, capped, blank falls back to Chinese. */
private fun cleanLanguage(raw: String): String =
    raw.trim().take(16).ifBlank { "zh" }

/** TTS mode id: trimmed/lowercased, blank falls back to on-device. */
private fun cleanTtsMode(raw: String): String =
    raw.trim().lowercase().take(32).ifBlank { "system" }

/**
 * TTS endpoint for storage: trims, caps, and removes any userinfo,
 * query string and fragment, so a pasted URL carrying a token can
 * never persist in preferences or leave the device in an export.
 * Scheme/host/path (incl. a trailing /v1) are kept verbatim.
 */
internal fun cleanTtsBaseUrl(raw: String): String {
    var url = raw.trim().take(500)
    url = url.substringBefore('#').substringBefore('?')
    val schemeEnd = url.indexOf("://")
    if (schemeEnd >= 0) {
        val rest = url.substring(schemeEnd + 3)
        val authority = rest.substringBefore('/')
        if ('@' in authority) {
            url = url.substring(0, schemeEnd + 3) +
                authority.substringAfterLast('@') +
                rest.substring(authority.length)
        }
    }
    while (url.endsWith("/")) url = url.dropLast(1)
    return url
}

/** Resume snapshot: kept only when it is a bounded JSON object. */
private fun cleanClassroomResumeJson(raw: String): String {
    val text = raw.trim()
    if (text.isEmpty() || text.length > MAX_CLASSROOM_RESUME_CHARS) return ""
    return if (runCatching { JSONObject(text) }.isSuccess) text else ""
}

/**
 * Normalizes a folder list for storage: trims, caps name/id length,
 * drops blanks and duplicate ids/names, caps the count. Applied on
 * both write and read so a hand-edited or stale payload stays sane.
 */
private fun cleanSourceFolders(folders: List<SourceFolder>): List<SourceFolder> {
    val seenIds = HashSet<String>()
    val seenNames = HashSet<String>()
    return buildList {
        for (folder in folders) {
            if (size >= MAX_SOURCE_FOLDERS) break
            val name = folder.name.trim().take(40)
            if (name.isEmpty()) continue
            val id = folder.id.trim().take(64).ifBlank { name }
            if (!seenIds.add(id) || !seenNames.add(name.lowercase())) continue
            add(SourceFolder(id = id, name = name, colorArgb = folder.colorArgb))
        }
    }
}

/** Keeps only assignments pointing at a known folder; caps the count. */
private fun cleanSourceFolderAssignments(
    assignments: Map<Long, String>,
    folders: List<SourceFolder>,
): Map<Long, String> {
    val folderIds = folders.mapTo(HashSet()) { it.id }
    if (folderIds.isEmpty()) return emptyMap()
    val out = LinkedHashMap<Long, String>()
    for ((sourceId, folderId) in assignments) {
        if (out.size >= MAX_SOURCE_FOLDER_ASSIGNMENTS) break
        val cleaned = folderId.trim()
        if (sourceId > 0 && cleaned in folderIds) out[sourceId] = cleaned
    }
    return out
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
    root.put(
        "modelSlotOutlineProfileId",
        cleanSlotProfileId(modelSlotOutlineProfileId),
    )
    root.put(
        "modelSlotContentProfileId",
        cleanSlotProfileId(modelSlotContentProfileId),
    )
    root.put("modelSlotQuizProfileId", cleanSlotProfileId(modelSlotQuizProfileId))
    root.put("modelSlotTtsProfileId", cleanSlotProfileId(modelSlotTtsProfileId))
    val cleanedFolders = cleanSourceFolders(sourceFolders)
    root.put(
        "sourceFolders",
        JSONArray().apply {
            cleanedFolders.forEach { folder ->
                put(
                    JSONObject().apply {
                        put("id", folder.id)
                        put("name", folder.name)
                        put("colorArgb", folder.colorArgb)
                    },
                )
            }
        },
    )
    root.put(
        "pblProjectsJson",
        pblProjectsJson.takeIf {
            runCatching { JSONObject(it).optJSONArray("projects") != null }
                .getOrDefault(false)
        } ?: "",
    )
    root.put("roundtableClassmateEnabled", roundtableClassmateEnabled)
    root.put("classroomModeEnabled", classroomModeEnabled)
    root.put("classroomClassmatesEnabled", classroomClassmatesEnabled)
    root.put(
        "classroomClassmateCount",
        classroomClassmateCount.coerceIn(1, 3),
    )
    root.put("classroomVoiceEnabled", classroomVoiceEnabled)
    root.put("followupSuggestionsEnabled", followupSuggestionsEnabled)
    // v0.18 FEED: brief + auto toggle + last generation stamp.
    root.put("feedBrief", feedBrief.take(500))
    root.put("feedAutoGenerate", feedAutoGenerate)
    root.put("feedLastGeneratedAt", feedLastGeneratedAt.coerceAtLeast(0L))
    // v0.19 feed periodic / classroom resume / language / TTS.
    // None of these is a credential; ttsBaseUrl is stored token-free.
    root.put("feedPeriodicEnabled", feedPeriodicEnabled)
    root.put(
        "feedPeriodicHours",
        feedPeriodicHours.coerceIn(
            FEED_PERIODIC_MIN_HOURS, FEED_PERIODIC_MAX_HOURS,
        ),
    )
    root.put(
        "classroomResumeJson",
        cleanClassroomResumeJson(classroomResumeJson),
    )
    root.put("language", cleanLanguage(language))
    root.put("ttsMode", cleanTtsMode(ttsMode))
    root.put("ttsBaseUrl", cleanTtsBaseUrl(ttsBaseUrl))
    root.put("ttsModel", ttsModel.trim().take(128))
    root.put("ttsVoice", ttsVoice.trim().take(128))
    root.put("ttsCustomVoiceId", ttsCustomVoiceId.trim().take(128))
    root.put("classmateVoiceEnabled", classmateVoiceEnabled)
    root.put(
        "quizResultsJson",
        quizResultsJson.takeIf {
            runCatching { JSONObject(it) }.isSuccess
        } ?: "{}",
    )
    root.put(
        "sourceFolderBySourceId",
        JSONObject().apply {
            cleanSourceFolderAssignments(sourceFolderBySourceId, cleanedFolders)
                .forEach { (sourceId, folderId) ->
                    put(sourceId.toString(), folderId)
                }
        },
    )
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

    // v0.12 source folders. Tolerant shapes: folder entries may be
    // objects {id,name,colorArgb} or bare name strings; assignments may
    // be an object {sourceId: folderId} or an array of
    // {sourceId, folderId}. Anything else degrades to ungrouped.
    val sourceFolders = cleanSourceFolders(
        root.optJSONArray("sourceFolders")?.let { array ->
            buildList {
                for (i in 0 until array.length()) {
                    when (val item = array.opt(i)) {
                        is JSONObject -> add(
                            SourceFolder(
                                id = item.optString("id"),
                                name = item.optString("name"),
                                colorArgb = item.optLong(
                                    "colorArgb",
                                    0xFF0E7C86,
                                ),
                            ),
                        )
                        is String -> add(
                            SourceFolder(id = item, name = item),
                        )
                        else -> Unit
                    }
                }
            }
        } ?: defaults.sourceFolders,
    )
    val rawAssignments = LinkedHashMap<Long, String>()
    root.optJSONObject("sourceFolderBySourceId")?.let { obj ->
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val sourceId = key.toLongOrNull() ?: continue
            val folderId = obj.opt(key) as? String ?: continue
            rawAssignments[sourceId] = folderId
        }
    }
    if (rawAssignments.isEmpty()) {
        root.optJSONArray("sourceFolderBySourceId")?.let { array ->
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val sourceId = obj.optLong("sourceId", 0L)
                val folderId = obj.opt("folderId") as? String ?: continue
                if (sourceId > 0) rawAssignments[sourceId] = folderId
            }
        }
    }
    val sourceFolderBySourceId =
        cleanSourceFolderAssignments(rawAssignments, sourceFolders)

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
            .takeIf { it in setOf("stream", "collapsed", "hidden", "expanded") }
            ?.let { if (it == "expanded") "stream" else it }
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
        modelSlotOutlineProfileId =
            cleanSlotProfileId(root.opt("modelSlotOutlineProfileId")),
        modelSlotContentProfileId =
            cleanSlotProfileId(root.opt("modelSlotContentProfileId")),
        modelSlotQuizProfileId =
            cleanSlotProfileId(root.opt("modelSlotQuizProfileId")),
        modelSlotTtsProfileId =
            cleanSlotProfileId(root.opt("modelSlotTtsProfileId")),
        sourceFolders = sourceFolders,
        sourceFolderBySourceId = sourceFolderBySourceId,
        pblProjectsJson = str("pblProjectsJson", defaults.pblProjectsJson)
            .takeIf {
                runCatching { JSONObject(it).optJSONArray("projects") != null }
                    .getOrDefault(false)
            } ?: defaults.pblProjectsJson,
        roundtableClassmateEnabled = bool(
            "roundtableClassmateEnabled",
            defaults.roundtableClassmateEnabled,
        ),
        quizResultsJson = str("quizResultsJson", defaults.quizResultsJson)
            .takeIf { runCatching { JSONObject(it) }.isSuccess }
            ?: defaults.quizResultsJson,
        classroomModeEnabled = bool(
            "classroomModeEnabled",
            defaults.classroomModeEnabled,
        ),
        classroomClassmatesEnabled = bool(
            "classroomClassmatesEnabled",
            defaults.classroomClassmatesEnabled,
        ),
        classroomClassmateCount = int(
            "classroomClassmateCount",
            defaults.classroomClassmateCount,
        ).coerceIn(1, 3),
        classroomVoiceEnabled = bool(
            "classroomVoiceEnabled",
            defaults.classroomVoiceEnabled,
        ),
        followupSuggestionsEnabled = bool(
            "followupSuggestionsEnabled",
            defaults.followupSuggestionsEnabled,
        ),
        // v0.18 FEED.
        feedBrief = str("feedBrief", defaults.feedBrief).take(500),
        feedAutoGenerate = bool(
            "feedAutoGenerate",
            defaults.feedAutoGenerate,
        ),
        feedLastGeneratedAt = long(
            "feedLastGeneratedAt",
            defaults.feedLastGeneratedAt,
        ).coerceAtLeast(0L),
        // v0.19 feed periodic / classroom resume / language / TTS.
        feedPeriodicEnabled = bool(
            "feedPeriodicEnabled",
            defaults.feedPeriodicEnabled,
        ),
        feedPeriodicHours = int(
            "feedPeriodicHours",
            defaults.feedPeriodicHours,
        ).coerceIn(FEED_PERIODIC_MIN_HOURS, FEED_PERIODIC_MAX_HOURS),
        classroomResumeJson = cleanClassroomResumeJson(
            str("classroomResumeJson", defaults.classroomResumeJson),
        ),
        language = cleanLanguage(str("language", defaults.language)),
        ttsMode = cleanTtsMode(str("ttsMode", defaults.ttsMode)),
        ttsBaseUrl = cleanTtsBaseUrl(
            str("ttsBaseUrl", defaults.ttsBaseUrl),
        ),
        ttsModel = str("ttsModel", defaults.ttsModel).trim().take(128),
        ttsVoice = str("ttsVoice", defaults.ttsVoice).trim().take(128),
        ttsCustomVoiceId = str(
            "ttsCustomVoiceId",
            defaults.ttsCustomVoiceId,
        ).trim().take(128),
        classmateVoiceEnabled = bool(
            "classmateVoiceEnabled",
            defaults.classmateVoiceEnabled,
        ),
    )
}

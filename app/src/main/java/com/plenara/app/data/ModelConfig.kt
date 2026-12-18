package com.plenara.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Operit-style model configuration presets (v0.6.0).
 *
 * A [ProviderProfile] is one complete, named model configuration: endpoint,
 * model list, capability flags, context / summary / thinking rules, sampling
 * parameters, custom headers, queue + key-pool advanced settings. This file
 * holds the value types, provider templates, URL / matching helpers and the
 * JSON forms (stored form with Keystore-encrypted keys, export form with
 * optional plaintext keys). Plaintext keys only ever exist transiently in
 * memory; they are never logged.
 */

/** One thinking rule: first match wins, evaluated in list order. */
data class ThinkingRule(
    /** Blank = matches every model; "regex:" prefix = regex; else contains. */
    val pattern: String = "",
    /** "off" / "low" / "high" / "max". */
    val level: String = "high",
    /** Minimum max_tokens while this rule applies; 0 = no floor. */
    val maxTokensFloor: Int = 0,
)

/** One custom HTTP request header. */
data class HeaderEntry(
    val name: String = "",
    val value: String = "",
)

/** One API key in a profile's key pool. The key itself stays encrypted. */
data class KeyEntry(
    val id: String,
    /** Keystore-encrypted API key; empty means not filled in yet. */
    val encryptedKey: String = "",
    val requestCount: Int = 0,
    /** Last test / request outcome, human-readable Chinese; "" = unknown. */
    val lastStatus: String = "",
) {
    val hasKey: Boolean get() = encryptedKey.isNotBlank()
}

/** Sampling parameters; each can be individually disabled (not sent). */
data class ModelParamSettings(
    val temperature: Double = 0.7,
    val temperatureEnabled: Boolean = true,
    val topP: Double = 1.0,
    val topPEnabled: Boolean = true,
    /** 0 = provider default / unlimited. */
    val maxTokens: Int = 0,
    val maxTokensEnabled: Boolean = true,
    val presencePenalty: Double = 0.0,
    val presencePenaltyEnabled: Boolean = false,
    val frequencyPenalty: Double = 0.0,
    val frequencyPenaltyEnabled: Boolean = false,
    val seed: Int = 0,
    val seedEnabled: Boolean = false,
    val stopSequences: List<String> = emptyList(),
    val stopEnabled: Boolean = false,
)

/** How much conversation context is sent with each request. */
data class ContextSettings(
    /** 0 = follow the global contextLimit preference. */
    val maxMessages: Int = 0,
    /** 0 = off; otherwise an estimated-token budget for history. */
    val tokenBudget: Int = 0,
    /** "recent" | "token" | "summary". */
    val truncateStrategy: String = "recent",
    val sendSystemPrompt: Boolean = true,
    val sendMemory: Boolean = true,
    val sendSources: Boolean = true,
)

/** Automatic conversation summarisation for long sessions. */
data class SummarySettings(
    val enabled: Boolean = false,
    val thresholdMessages: Int = 40,
    /** 0 = off; otherwise summarise once estimated tokens pass this. */
    val thresholdTokens: Int = 0,
    val keepRecent: Int = 12,
    /** Profile id used for summarising; "" = same config. */
    val summaryConfigId: String = "",
    val summaryPrompt: String = DEFAULT_SUMMARY_PROMPT,
)

const val DEFAULT_SUMMARY_PROMPT: String =
    "请把下面这段学习对话压缩成一份结构化摘要，供后续继续学习时参考。" +
    "按以下小节输出：列出已经讲解过的核心概念与关键结论；" +
    "学习者已经理解、能正确运用的部分；" +
    "出现过的错误、误解与仍不牢固的地方；" +
    "尚未解答或需要继续追问的问题；" +
    "建议接下来学习或练习的内容。" +
    "只保留对话中真实出现过的信息，不要编造学习者没有说过的内容，" +
    "不要加入新的讲解；尽量简洁，保留具体的例子、题目与结论。"

/** Queueing, key pool, timeouts, retries and raw extra request body. */
data class AdvancedSettings(
    val queueEnabled: Boolean = true,
    /** 1..5 simultaneous requests when the queue is enabled. */
    val maxConcurrency: Int = 2,
    /** Minimum interval between requests, milliseconds; 0 = no limit. */
    val minIntervalMs: Int = 0,
    val keyPoolEnabled: Boolean = false,
    /** "failover" | "roundRobin". */
    val keyRotation: String = "failover",
    val connectTimeoutSec: Int = 30,
    val readTimeoutSec: Int = 300,
    /** 0..5 automatic retries on transient failures. */
    val retryCount: Int = 1,
    /** Extra JSON object merged into the request body; "" = none. */
    val extraBodyJson: String = "",
)

/** Built-in provider templates for the API provider picker. */
object ProviderTemplates {

    data class Template(
        val id: String,
        val name: String,
        val baseUrl: String,
        val defaultModel: String,
        val note: String,
    )

    val ALL: List<Template> = listOf(
        Template(
            id = "deepseek",
            name = "深度求索",
            baseUrl = "https://api.deepseek.com",
            defaultModel = "deepseek-flash",
            note = "DeepSeek 官方接口，支持思考模式与账户余额查询。",
        ),
        Template(
            id = "openai",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "",
            note = "OpenAI 官方接口，模型名称请按账号可用模型填写。",
        ),
        Template(
            id = "anthropic",
            name = "Anthropic Claude",
            baseUrl = "https://api.anthropic.com/v1",
            defaultModel = "",
            note = "通过 OpenAI 兼容端点接入 Claude，模型名称请按账号可用模型填写。",
        ),
        Template(
            id = "gemini",
            name = "Google Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "",
            note = "通过 OpenAI 兼容端点接入 Gemini，模型名称请按账号可用模型填写。",
        ),
        Template(
            id = "openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "",
            note = "聚合多家模型的 OpenAI 兼容接口，模型名称通常带厂商前缀。",
        ),
        Template(
            id = "moonshot",
            name = "Moonshot",
            baseUrl = "https://api.moonshot.cn/v1",
            defaultModel = "",
            note = "Moonshot（Kimi）OpenAI 兼容接口。",
        ),
        Template(
            id = "siliconflow",
            name = "硅基流动",
            baseUrl = "https://api.siliconflow.cn/v1",
            defaultModel = "",
            note = "硅基流动 OpenAI 兼容接口，模型名称通常带厂商前缀。",
        ),
        Template(
            id = "custom",
            name = "自定义",
            baseUrl = "",
            defaultModel = "",
            note = "任意兼容 OpenAI 接口的服务，端点与模型名称手动填写。",
        ),
    )

    fun byId(id: String): Template =
        ALL.firstOrNull { it.id == id}?: ALL.last()

    /** Guesses the template id from an endpoint host; "custom" if unknown. */
    fun inferId(baseUrl: String): String {
        val host = hostOf(baseUrl)
        if (host.isEmpty()) return "custom"
        return ALL.firstOrNull { template ->
                template.baseUrl.isNotEmpty() && hostOf(template.baseUrl) == host
        }?.id?: "custom"
    }

    private fun hostOf(url: String): String {
        var rest = url.trim().lowercase()
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd >= 0) rest = rest.substring(schemeEnd + 3)
        rest = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        // Strip userinfo and port.
        rest = rest.substringAfterLast('@').substringBefore(':')
        return rest.trim()
    }
}

/** Models configured on this profile (comma / semicolon / newline separated). */
fun ProviderProfile.modelList(): List<String> =
    model.split(',', '，', ';', '；', '\n', '\r')
    .map { it.trim()}
    .filter { it.isNotEmpty()}
    .distinct()

/**
 * Normalises a user-typed endpoint: trims, drops trailing slashes and a
 * trailing "/chat/completions" or "/responses" path (users often paste the
 * full request URL). A trailing "/v1" is kept.
 */
fun normalizeBaseUrl(raw: String): String {
    var url = raw.trim()
    while (url.endsWith("/")) url = url.dropLast(1)
    val lower = url.lowercase()
    for (suffix in listOf("/chat/completions", "/responses")) {
        if (lower.endsWith(suffix)) {
            url = url.dropLast(suffix.length)
            break
        }
    }
    while (url.endsWith("/")) url = url.dropLast(1)
    return url
}

/** The actual chat-completions URL requests are POSTed to. */
fun resolvedChatUrl(baseUrl: String): String =
    normalizeBaseUrl(baseUrl) + "/chat/completions"

/**
 * First thinking rule matching [model], or null when none matches.
 * Blank pattern matches everything; "regex:" prefix is a regex
 * contains-match (an invalid regex never matches); anything else is a
 * case-insensitive substring match.
 */
fun matchThinkingRule(rules: List<ThinkingRule>, model: String): ThinkingRule? {
    val target = model.trim()
    for (rule in rules) {
        val pattern = rule.pattern.trim()
        val matched = when {
            pattern.isEmpty() -> true
            pattern.startsWith("regex:") -> {
                val regex = runCatching {
                    Regex(pattern.removePrefix("regex:"), RegexOption.IGNORE_CASE)
                }.getOrNull()
                regex!= null && regex.containsMatchIn(target)
            }
            else -> target.contains(pattern, ignoreCase = true)
        }
        if (matched) return rule
    }
    return null
}

// ---------------------------------------------------------------------------
// JSON forms
// ---------------------------------------------------------------------------

/**
 * Full export form of this config. With [includeKeys] the plaintext keys are
 * written as "apiKey" / "keyPool"[]."apiKey" (decrypted via [decrypt]);
 * without it no key material of any kind is included.
 */
fun ProviderProfile.toConfigJson(
    includeKeys: Boolean,
    decrypt: (String) -> String,
): JSONObject = buildConfigJson(
    stored = false,
    includeKeys = includeKeys,
    decrypt = decrypt,
)

/**
 * Tolerant inverse of [toConfigJson]. Returns null when the object carries
 * nothing usable (no name, endpoint or model). A missing/blank id stays ""
 * for the caller to assign. Plaintext "apiKey" fields are passed through
 * [encrypt]; already-encrypted key fields (stored form) are kept as-is.
 */
fun providerProfileFromConfigJson(
    obj: JSONObject,
    encrypt: (String) -> String,
): ProviderProfile? = parseProfileJson(obj, encrypt = encrypt, seedParams = null)

/** Stored form: like the export form but keys stay Keystore-encrypted. */
internal fun ProviderProfile.toStoredJson(): JSONObject =
    buildConfigJson(stored = true, includeKeys = false, decrypt = { ""})

/**
 * Parses the stored form. [seedParams] (the legacy global temperature /
 * topP / maxTokens) is used only when the profile JSON has no "params"
 * object yet — the v0.5 -> v0.6 migration seeding.
 */
internal fun providerProfileFromStoredJson(
    obj: JSONObject,
    seedParams: ModelParamSettings,
): ProviderProfile? {
    val profile = parseProfileJson(obj, encrypt = { it}, seedParams = seedParams)
        ?: return null
    return profile.takeIf { it.id.isNotBlank()}
}

private fun ProviderProfile.buildConfigJson(
    stored: Boolean,
    includeKeys: Boolean,
    decrypt: (String) -> String,
): JSONObject {
    val obj = JSONObject()
    obj.put("plenaraConfigVersion", 1)
    obj.put("id", id)
    obj.put("name", name)
    obj.put("providerId", providerId)
    obj.put("baseUrl", baseUrl)
    obj.put("model", model)
    obj.put("multiModelMode", multiModelMode)
    obj.put("visionEnabled", visionEnabled)
    obj.put("audioEnabled", audioEnabled)
    obj.put("videoEnabled", videoEnabled)
    obj.put("deepSeekSearchEnabled", deepSeekSearchEnabled)
    obj.put("toolCallEnabled", toolCallEnabled)
    obj.put("toolCallFallback", toolCallFallback)
    obj.put(
        "context",
        JSONObject().apply {
            put("maxMessages", context.maxMessages)
            put("tokenBudget", context.tokenBudget)
            put("truncateStrategy", context.truncateStrategy)
            put("sendSystemPrompt", context.sendSystemPrompt)
            put("sendMemory", context.sendMemory)
            put("sendSources", context.sendSources)
        },
    )
    obj.put(
        "summary",
        JSONObject().apply {
            put("enabled", summary.enabled)
            put("thresholdMessages", summary.thresholdMessages)
            put("thresholdTokens", summary.thresholdTokens)
            put("keepRecent", summary.keepRecent)
            put("summaryConfigId", summary.summaryConfigId)
            put("summaryPrompt", summary.summaryPrompt)
        },
    )
    obj.put(
        "thinkingRules",
        JSONArray().apply {
            thinkingRules.forEach { rule ->
                    put(
                    JSONObject().apply {
                        put("pattern", rule.pattern)
                        put("level", rule.level)
                        put("maxTokensFloor", rule.maxTokensFloor)
                    },
                )
            }
        },
    )
    obj.put(
        "params",
        JSONObject().apply {
            put("temperature", params.temperature)
            put("temperatureEnabled", params.temperatureEnabled)
            put("topP", params.topP)
            put("topPEnabled", params.topPEnabled)
            put("maxTokens", params.maxTokens)
            put("maxTokensEnabled", params.maxTokensEnabled)
            put("presencePenalty", params.presencePenalty)
            put("presencePenaltyEnabled", params.presencePenaltyEnabled)
            put("frequencyPenalty", params.frequencyPenalty)
            put("frequencyPenaltyEnabled", params.frequencyPenaltyEnabled)
            put("seed", params.seed)
            put("seedEnabled", params.seedEnabled)
            put("stopSequences", JSONArray(params.stopSequences))
            put("stopEnabled", params.stopEnabled)
        },
    )
    obj.put(
        "customHeaders",
        JSONArray().apply {
            customHeaders.forEach { header ->
                    put(
                    JSONObject().apply {
                        put("name", header.name)
                        put("value", header.value)
                    },
                )
            }
        },
    )
    obj.put(
        "advanced",
        JSONObject().apply {
            put("queueEnabled", advanced.queueEnabled)
            put("maxConcurrency", advanced.maxConcurrency)
            put("minIntervalMs", advanced.minIntervalMs)
            put("keyPoolEnabled", advanced.keyPoolEnabled)
            put("keyRotation", advanced.keyRotation)
            put("connectTimeoutSec", advanced.connectTimeoutSec)
            put("readTimeoutSec", advanced.readTimeoutSec)
            put("retryCount", advanced.retryCount)
            put("extraBodyJson", advanced.extraBodyJson)
        },
    )
    obj.put(
        "keyPool",
        JSONArray().apply {
            keyPool.forEach { entry ->
                    put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("requestCount", entry.requestCount)
                        put("lastStatus", entry.lastStatus)
                        when {
                            stored -> put("encryptedKey", entry.encryptedKey)
                            includeKeys -> put(
                                "apiKey",
                                entry.encryptedKey
                                    .takeIf { it.isNotBlank()}
                                ?.let(decrypt)?: "",
                            )
                        }
                    },
                )
            }
        },
    )
    when {
        stored -> obj.put("encryptedKey", encryptedKey)
        includeKeys -> obj.put(
            "apiKey",
            encryptedKey.takeIf { it.isNotBlank()}?.let(decrypt)?: "",
        )
    }
    return obj
}

private fun parseProfileJson(
    obj: JSONObject,
    encrypt: (String) -> String,
    seedParams: ModelParamSettings?,
): ProviderProfile? {
    val name = obj.optString("name").trim()
    val baseUrl = obj.optString("baseUrl").trim()
    val model = obj.optString("model").trim()
    if (name.isEmpty() && baseUrl.isEmpty() && model.isEmpty()) return null

    val providerId = obj.optString("providerId").trim()
        .takeIf { id -> ProviderTemplates.ALL.any { it.id == id}}
        ?: ProviderTemplates.inferId(baseUrl)

    val contextObj = obj.optJSONObject("context")
    val context = if (contextObj == null) {
        ContextSettings()
    } else {
        ContextSettings(
            maxMessages = contextObj.optInt("maxMessages", 0).coerceAtLeast(0),
            tokenBudget = contextObj.optInt("tokenBudget", 0).coerceAtLeast(0),
            truncateStrategy = contextObj.optString("truncateStrategy", "recent")
                .takeIf { it in setOf("recent", "token", "summary")}?: "recent",
            sendSystemPrompt = contextObj.optBoolean("sendSystemPrompt", true),
            sendMemory = contextObj.optBoolean("sendMemory", true),
            sendSources = contextObj.optBoolean("sendSources", true),
        )
    }

    val summaryObj = obj.optJSONObject("summary")
    val summary = if (summaryObj == null) {
        SummarySettings()
    } else {
        SummarySettings(
            enabled = summaryObj.optBoolean("enabled", false),
            thresholdMessages = summaryObj.optInt("thresholdMessages", 40)
                .coerceAtLeast(1),
            thresholdTokens = summaryObj.optInt("thresholdTokens", 0)
                .coerceAtLeast(0),
            keepRecent = summaryObj.optInt("keepRecent", 12).coerceAtLeast(0),
            summaryConfigId = summaryObj.optString("summaryConfigId"),
            summaryPrompt = if (summaryObj.has("summaryPrompt") &&
                    !summaryObj.isNull("summaryPrompt")
            ) {
                summaryObj.optString("summaryPrompt")
            } else {
                DEFAULT_SUMMARY_PROMPT
            },
        )
    }

    val thinkingRules = obj.optJSONArray("thinkingRules")?.let { array ->
            buildList {
            for (i in 0 until array.length()) {
                val rule = array.optJSONObject(i)?: continue
                add(
                    ThinkingRule(
                        pattern = rule.optString("pattern"),
                        level = rule.optString("level", "high")
                            .takeIf { it in setOf("off", "low", "high", "max")}
                            ?: "high",
                        maxTokensFloor = rule.optInt("maxTokensFloor", 0)
                            .coerceAtLeast(0),
                    ),
                )
            }
        }
    }?: emptyList()

    val paramsObj = obj.optJSONObject("params")
    val params = when {
        paramsObj!= null -> ModelParamSettings(
            temperature = paramsObj.optDouble("temperature", 0.7),
            temperatureEnabled = paramsObj.optBoolean("temperatureEnabled", true),
            topP = paramsObj.optDouble("topP", 1.0),
            topPEnabled = paramsObj.optBoolean("topPEnabled", true),
            maxTokens = paramsObj.optInt("maxTokens", 0).coerceAtLeast(0),
            maxTokensEnabled = paramsObj.optBoolean("maxTokensEnabled", true),
            presencePenalty = paramsObj.optDouble("presencePenalty", 0.0),
            presencePenaltyEnabled = paramsObj
                .optBoolean("presencePenaltyEnabled", false),
            frequencyPenalty = paramsObj.optDouble("frequencyPenalty", 0.0),
            frequencyPenaltyEnabled = paramsObj
                .optBoolean("frequencyPenaltyEnabled", false),
            seed = paramsObj.optInt("seed", 0),
            seedEnabled = paramsObj.optBoolean("seedEnabled", false),
            stopSequences = parseStringList(paramsObj.opt("stopSequences")),
            stopEnabled = paramsObj.optBoolean("stopEnabled", false),
        )
        seedParams!= null -> seedParams
        else -> ModelParamSettings()
    }

    val customHeaders = parseHeaders(obj.opt("customHeaders"))

    val advancedObj = obj.optJSONObject("advanced")
    val advanced = if (advancedObj == null) {
        AdvancedSettings()
    } else {
        AdvancedSettings(
            queueEnabled = advancedObj.optBoolean("queueEnabled", true),
            maxConcurrency = advancedObj.optInt("maxConcurrency", 2)
                .coerceIn(1, 5),
            minIntervalMs = advancedObj.optInt("minIntervalMs", 0)
                .coerceAtLeast(0),
            keyPoolEnabled = advancedObj.optBoolean("keyPoolEnabled", false),
            keyRotation = advancedObj.optString("keyRotation", "failover")
                .takeIf { it in setOf("failover", "roundRobin")}?: "failover",
            connectTimeoutSec = advancedObj.optInt("connectTimeoutSec", 30)
                .coerceAtLeast(1),
            readTimeoutSec = advancedObj.optInt("readTimeoutSec", 300)
                .coerceAtLeast(1),
            retryCount = advancedObj.optInt("retryCount", 1).coerceIn(0, 5),
            extraBodyJson = when (val extra = advancedObj.opt("extraBodyJson")) {
                is JSONObject -> extra.toString()
                is String -> extra
                else -> ""
            },
        )
    }

    val keyPool = obj.optJSONArray("keyPool")?.let { array ->
            val seenIds = mutableSetOf<String>()
        buildList {
            for (i in 0 until array.length()) {
                val entryObj = array.optJSONObject(i)
                // Tolerate a bare string entry as a plaintext key.
                val plainKey = entryObj?.optString("apiKey")?.trim()
                    ?: array.optString(i).trim()
                val storedKey = entryObj?.optString("encryptedKey").orEmpty()
                var entryId = entryObj?.optString("id")?.trim().orEmpty()
                if (entryId.isEmpty()) entryId = "key-${i + 1}"
                var uniqueId = entryId
                var suffix = 2
                while (!seenIds.add(uniqueId)) {
                    uniqueId = "$entryId-${suffix++}"
                }
                add(
                    KeyEntry(
                        id = uniqueId,
                        encryptedKey = when {
                            plainKey.isNotEmpty() -> encrypt(plainKey)
                            else -> storedKey
                        },
                        requestCount = entryObj?.optInt("requestCount", 0)
                        ?.coerceAtLeast(0)?: 0,
                        lastStatus = entryObj?.optString("lastStatus").orEmpty(),
                    ),
                )
            }
        }
    }?: emptyList()

    val plainMainKey = obj.optString("apiKey").trim()
    return ProviderProfile(
        id = obj.optString("id").trim(),
        name = name,
        baseUrl = baseUrl,
        model = model,
        encryptedKey = when {
            plainMainKey.isNotEmpty() -> encrypt(plainMainKey)
            else -> obj.optString("encryptedKey")
        },
        providerId = providerId,
        multiModelMode = obj.optString("multiModelMode", "fallback")
            .takeIf { it in setOf("fallback", "rotate")}?: "fallback",
        visionEnabled = obj.optBoolean("visionEnabled", true),
        audioEnabled = obj.optBoolean("audioEnabled", false),
        videoEnabled = obj.optBoolean("videoEnabled", false),
        deepSeekSearchEnabled = obj.optBoolean("deepSeekSearchEnabled", false),
        toolCallEnabled = obj.optBoolean("toolCallEnabled", false),
        toolCallFallback = obj.optBoolean("toolCallFallback", false),
        context = context,
        summary = summary,
        thinkingRules = thinkingRules,
        params = params,
        customHeaders = customHeaders,
        advanced = advanced,
        keyPool = keyPool,
    )
}

/** Accepts a JSON array of strings or one comma/newline separated string. */
private fun parseStringList(raw: Any?): List<String> = when (raw) {
    is JSONArray -> buildList {
        for (i in 0 until raw.length()) {
            val item = raw.optString(i).trim()
            if (item.isNotEmpty()) add(item)
        }
    }
    is String -> raw.split(',', '，', '\n', '\r')
        .map { it.trim()}
        .filter { it.isNotEmpty()}
    else -> emptyList()
}

/** Accepts [{"name":..,"value":..}] or a plain {"Header": "value"} object. */
private fun parseHeaders(raw: Any?): List<HeaderEntry> = when (raw) {
    is JSONArray -> buildList {
        for (i in 0 until raw.length()) {
            val header = raw.optJSONObject(i)?: continue
            add(
                HeaderEntry(
                    name = header.optString("name"),
                    value = header.optString("value"),
                ),
            )
        }
    }
    is JSONObject -> buildList {
        val keys = raw.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            add(HeaderEntry(name = key, value = raw.optString(key)))
        }
    }
    else -> emptyList()
}

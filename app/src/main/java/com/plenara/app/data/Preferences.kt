package com.plenara.app.data

import org.json.JSONArray
import org.json.JSONObject

/** One OpenAI-compatible provider configuration. The key is stored encrypted. */
data class ProviderProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    /** Keystore-encrypted API key; empty means none configured. */
    val encryptedKey: String = "",
) {
    val hasKey: Boolean get() = encryptedKey.isNotBlank()
}

/** All user-customizable app preferences, persisted as one JSON string. */
data class AppPreferences(
    /** "system" / "light" / "dark". */
    val themeMode: String = "system",
    val useDynamicColor: Boolean = false,
    /** ARGB accent color. */
    val accentColor: Long = 0xFF0E5A63,
    val fontScale: Float = 1.0f,
    /** "bubble" / "card" / "minimal". */
    val bubbleStyle: String = "bubble",
    val cornerRadius: Float = 16f,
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
            profiles.forEach { p ->
                put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("baseUrl", p.baseUrl)
                        put("model", p.model)
                        put("encryptedKey", p.encryptedKey)
                    },
                )
            }
        },
    )
    root.put("activeProfileId", activeProfileId)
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

    val quickPrompts = root.optJSONArray("quickPrompts")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    } ?: defaults.quickPrompts

    val profiles = root.optJSONArray("profiles")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                add(
                    ProviderProfile(
                        id = id,
                        name = obj.optString("name"),
                        baseUrl = obj.optString("baseUrl"),
                        model = obj.optString("model"),
                        encryptedKey = obj.optString("encryptedKey"),
                    ),
                )
            }
        }
    } ?: defaults.profiles

    return AppPreferences(
        themeMode = str("themeMode", defaults.themeMode),
        useDynamicColor = bool("useDynamicColor", defaults.useDynamicColor),
        accentColor = if (root.has("accentColor") && !root.isNull("accentColor")) {
            root.optLong("accentColor", defaults.accentColor)
        } else {
            defaults.accentColor
        },
        fontScale = float("fontScale", defaults.fontScale),
        bubbleStyle = str("bubbleStyle", defaults.bubbleStyle),
        cornerRadius = float("cornerRadius", defaults.cornerRadius),
        showAvatar = bool("showAvatar", defaults.showAvatar),
        showTimestamp = bool("showTimestamp", defaults.showTimestamp),
        personaId = str("personaId", defaults.personaId),
        customPrompt = str("customPrompt", defaults.customPrompt),
        customPromptMode = str("customPromptMode", defaults.customPromptMode),
        replyLanguage = str("replyLanguage", defaults.replyLanguage),
        replyLength = str("replyLength", defaults.replyLength),
        temperature = float("temperature", defaults.temperature),
        topP = float("topP", defaults.topP),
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
    )
}

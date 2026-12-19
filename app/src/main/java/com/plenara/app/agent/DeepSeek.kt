package com.plenara.app.agent

/**
 * DeepSeek family adaptation (v0.5.0).
 *
 * Facts this encodes (DeepSeek API, verified 2026-12-18):
 * - Current models: `deepseek-flash` (fast/cheap) and `deepseek-v4-pro`
 *   (strongest). Legacy `deepseek-chat` / `deepseek-reasoner` retired
 *   2026-07-24.
 * - OpenAI-format base URL https://api.deepseek.com (`/v1` also accepted).
 * - Thinking mode is on by default; controlled via
 *   `thinking: {type: enabled|disabled}` and `reasoning_effort`
 *   (none/low/high/max). Chain-of-thought streams as
 *   `delta.reasoning_content`, separate from `content`, and reasoning
 *   tokens count against max_tokens. In thinking mode temperature /
 *   top_p / penalties have no effect, so PLENARA does not send them.
 * - GET /user/balance for balance; usage carries
 *   prompt_cache_hit_tokens / prompt_cache_miss_tokens and
 *   completion_tokens_details.reasoning_tokens.
 */
object DeepSeek {

    const val BASE_URL = "https://api.deepseek.com"
    const val MODEL_FLASH = "deepseek-flash"
    const val MODEL_PRO = "deepseek-v4-pro"

    /** Retired model name -> suggested replacement. */
    val RETIRED_MODELS: Map<String, String> = mapOf(
        "deepseek-chat" to MODEL_FLASH,
        "deepseek-reasoner" to MODEL_PRO,
    )

    data class FamilyModel(
        val id: String,
        val name: String,
        val tagline: String,
        val strengths: String,
    )

    val FAMILY: List<FamilyModel> = listOf(
        FamilyModel(
            id = MODEL_FLASH,
            name = "深度求索 Flash",
            tagline = "日常学习 · 快 · 便宜",
            strengths = "响应快、价格低，适合日常讲解、刷题、闪卡与圆桌讨论；同样支持思考模式。",
        ),
        FamilyModel(
            id = MODEL_PRO,
            name = "深度求索 Pro",
            tagline = "难题 · 深度推理",
            strengths = "家族最强推理，适合难题深挖、深度讲解、考试冲刺与复杂推导；思考开到最高更稳。",
        ),
    )

    /** True when the configured endpoint is DeepSeek's own API. */
    fun isDeepSeek(baseUrl: String): Boolean {
        val host = runCatching {
            java.net.URI(baseUrl.trim()).host?.lowercase()
        }.getOrNull() ?: return false
        return host == "api.deepseek.com" || host.endsWith(".deepseek.com")
    }

    fun isRetiredModel(model: String): Boolean =
        model.trim().lowercase() in RETIRED_MODELS

    fun replacementFor(model: String): String? =
        RETIRED_MODELS[model.trim().lowercase()]

    fun familyModel(model: String): FamilyModel? =
        FAMILY.firstOrNull { it.id == model.trim().lowercase() }

    /** Display name for a model id, falling back to the raw id. */
    fun displayName(model: String): String =
        familyModel(model)?.name ?: model

    // ---- Thinking levels （思考：关/低/高/最高） ----

    const val THINKING_OFF = "off"
    const val THINKING_LOW = "low"
    const val THINKING_HIGH = "high"
    const val THINKING_MAX = "max"

    val THINKING_LEVELS: List<Pair<String, String>> = listOf(
        THINKING_OFF to "关",
        THINKING_LOW to "低",
        THINKING_HIGH to "高",
        THINKING_MAX to "最高",
    )

    fun thinkingLabel(level: String): String =
        THINKING_LEVELS.firstOrNull { it.first == level }?.second ?: "高"

    fun thinkingEnabled(level: String): Boolean = level != THINKING_OFF

    /**
     * max_tokens floor while thinking: reasoning tokens count against the
     * cap, so a small user cap would truncate the actual answer. 0 means
     * "omit the field" (server default is generous in thinking mode).
     */
    fun effectiveMaxTokens(userMaxTokens: Int, thinkingLevel: String): Int {
        if (userMaxTokens <= 0) return 0
        if (!thinkingEnabled(thinkingLevel)) return userMaxTokens
        val floor = if (thinkingLevel == THINKING_LOW) 8192 else 16384
        return maxOf(userMaxTokens, floor)
    }

    /** Modes where smart routing escalates to Pro + max thinking. */
    val ESCALATE_MODES: Set<String> = setOf("deep", "drill", "exam")

    /** Compact token count: 950 / 12.3k / 1.2M. */
    fun formatTokens(count: Int): String = when {
        count < 1000 -> count.toString()
        count < 1_000_000 -> {
            val k = count / 1000.0
            if (k >= 100) "${k.toInt()}k" else String.format("%.1fk", k)
        }
        else -> String.format("%.2fM", count / 1_000_000.0)
    }

    /** Cache hit rate as a percent string, or null when unknown. */
    fun cacheHitRate(hit: Int, miss: Int): String? {
        val total = hit + miss
        if (total <= 0) return null
        val pct = hit * 100.0 / total
        return if (pct < 10.0) String.format("%.1f%%", pct)
        else "${pct.toInt()}%"
    }
}

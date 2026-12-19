package com.plenara.app.agent

/**
 * Some providers inline chain-of-thought in content as
 * <think>...</think> instead of a separate reasoning_content field.
 * Split it out so planning text never renders inside the answer bubble.
 */
object ThinkTags {
    private val closed = Regex(
        "<think>(.*?)</think>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val unclosed = Regex(
        "<think>(.*)$",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    /** Returns (visible content, extracted reasoning). */
    fun split(content: String): Pair<String, String> {
        if (!content.contains("<think>", ignoreCase = true)) {
            return content to ""
        }
        val reasoning = StringBuilder()
        var visible = closed.replace(content) { match ->
            reasoning.append(match.groupValues[1].trim()).append('\n')
            ""
        }
        unclosed.find(visible)?.let { match ->
            reasoning.append(match.groupValues[1].trim())
            visible = visible.removeRange(match.range)
        }
        return visible.trim() to reasoning.toString().trim()
    }
}

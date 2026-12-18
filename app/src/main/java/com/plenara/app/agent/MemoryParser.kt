package com.plenara.app.agent

import org.json.JSONObject

/** One concept update reported by the model in a plenara-memory block. */
data class ConceptUpdate(
    val name: String,
    val mastery: Double,
    val misconception: String?,
    val reviewInDays: Int,
    /** Related concept names for the knowledge map (v3, optional). */
    val relations: List<String> = emptyList(),
)

/**
 * Extracts ```plenara-memory JSON blocks from assistant replies.
 * Tolerant by design: malformed blocks are ignored, never fatal.
 */
object MemoryParser {

    private val blockRegex = Regex(
        """```plenara-memory\s*\n(.*?)```""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )

    /** Assistant text with all memory blocks removed, for display. */
    fun stripForDisplay(text: String): String =
        blockRegex.replace(text, "").trim()

    /** All valid concept updates found in [text] (usually zero or one block). */
    fun parse(text: String): List<ConceptUpdate> {
        val updates = mutableListOf<ConceptUpdate>()
        for (match in blockRegex.findAll(text)) {
            val jsonText = match.groupValues[1].trim()
            val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: continue
            val array = root.optJSONArray("concepts") ?: continue
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val mastery = obj.optDouble("mastery", Double.NaN)
                if (mastery.isNaN()) continue
                val misconception = obj.optString("misconception")
                    .trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                val relations = obj.optJSONArray("relations")?.let { array ->
                    buildList {
                        for (j in 0 until array.length()) {
                            val rel = array.optString(j).trim()
                            if (rel.isNotEmpty() && rel != name) add(rel)
                        }
                    }
                } ?: emptyList()
                updates += ConceptUpdate(
                    name = name,
                    mastery = mastery.coerceIn(0.0, 1.0),
                    misconception = misconception,
                    reviewInDays = obj.optInt("reviewInDays", 1).coerceIn(1, 60),
                    relations = relations,
                )
            }
        }
        return updates
    }
}

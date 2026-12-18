package com.plenara.app.agent

import org.json.JSONArray
import org.json.JSONObject

/** A parsed plenara-quiz block. */
data class QuizData(
    val question: String,
    val options: List<String>,
    val answerIndex: Int,
    val explanation: String,
    val concept: String?,
)

/** One parsed card from a plenara-cards block. */
data class CardData(
    val front: String,
    val back: String,
    val concept: String?,
)

/** A parsed plenara-plan block. */
data class PlanData(
    val title: String,
    val steps: List<String>,
)

/** One slide of a plenara-deck block. */
data class SlideData(
    val title: String,
    val body: String,
    val note: String,
)

/** A parsed plenara-deck block （讲义）. */
data class DeckData(
    val title: String,
    val slides: List<SlideData>,
)

/** One spoken segment of a plenara-audio block. */
data class AudioSegment(
    val speaker: String,
    val text: String,
)

/** A parsed plenara-audio block （音频讲解脚本）. */
data class AudioData(
    val title: String,
    val segments: List<AudioSegment>,
)

/** One dated task from a plenara-tasks block. */
data class TaskData(
    val title: String,
    val daysFromNow: Int,
)

/** A parsed plenara-tasks block (goal plan tasks). */
data class TasksData(
    val goal: String,
    val tasks: List<TaskData>,
)

/**
 * Tolerant parsers for the structured blocks the model emits
 * (plenara-quiz / plenara-cards / plenara-plan). Malformed input yields
 * null / empty, never an exception, so rendering can fall back to raw text.
 */
object BlockParser {

    fun parseQuiz(json: String): QuizData? {
        val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return null
        val question = root.optString("question").trim()
        if (question.isEmpty()) return null
        val optionsArray = root.optJSONArray("options") ?: return null
        val rawAnswerIndex = root.optInt("answerIndex", -1)
        val options = mutableListOf<String>()
        var answerIndex = -1
        for (i in 0 until optionsArray.length()) {
            val option = optionsArray.optString(i).trim()
            if (option.isEmpty()) continue
            if (i == rawAnswerIndex) answerIndex = options.size
            options += option
        }
        if (options.size < 2) return null
        if (answerIndex !in options.indices) return null
        return QuizData(
            question = question,
            options = options,
            answerIndex = answerIndex,
            explanation = root.optString("explanation").trim(),
            concept = root.optNullableString("concept"),
        )
    }

    fun parseCards(json: String): List<CardData> {
        val trimmed = json.trim()
        val array: JSONArray = runCatching { JSONArray(trimmed) }.getOrNull()
            ?: runCatching { JSONObject(trimmed).optJSONArray("cards") }.getOrNull()
            ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val front = obj.optString("front").trim()
                val back = obj.optString("back").trim()
                if (front.isEmpty() || back.isEmpty()) continue
                add(CardData(front = front, back = back, concept = obj.optNullableString("concept")))
            }
        }
    }

    fun parsePlan(json: String): PlanData? {
        val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return null
        val stepsArray = root.optJSONArray("steps") ?: return null
        val steps = buildList {
            for (i in 0 until stepsArray.length()) {
                val step = stepsArray.optJSONObject(i)?.optString("title")?.trim()
                    ?: stepsArray.optString(i).trim()
                if (step.isNotEmpty()) add(step)
            }
        }
        if (steps.isEmpty()) return null
        return PlanData(title = root.optString("title").trim(), steps = steps)
    }


    fun parseDeck(json: String): DeckData? {
        val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return null
        val slidesArray = root.optJSONArray("slides") ?: return null
        val slides = buildList {
            for (i in 0 until slidesArray.length()) {
                val obj = slidesArray.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val body = obj.optString("body").trim()
                if (title.isEmpty() && body.isEmpty()) continue
                add(
                    SlideData(
                        title = title,
                        body = body,
                        note = obj.optString("note").trim(),
                    ),
                )
            }
        }
        if (slides.isEmpty()) return null
        return DeckData(title = root.optString("title").trim(), slides = slides)
    }

    fun parseAudio(json: String): AudioData? {
        val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return null
        val linesArray = root.optJSONArray("lines")
        val segments = if (linesArray != null) {
            buildList {
                for (i in 0 until linesArray.length()) {
                    val obj = linesArray.optJSONObject(i)
                    if (obj != null) {
                        val text = obj.optString("text").trim()
                        if (text.isNotEmpty()) {
                            add(
                                AudioSegment(
                                    speaker = obj.optString("speaker").trim()
                                        .ifEmpty { "讲解" },
                                    text = text,
                                ),
                            )
                        }
                    } else {
                        val text = linesArray.optString(i).trim()
                        if (text.isNotEmpty()) add(AudioSegment("讲解", text))
                    }
                }
            }
        } else {
            // Plain script: split into sentence-ish segments for highlighting.
            val script = root.optString("script").trim()
            if (script.isEmpty()) {
                emptyList()
            } else {
                script.split(Regex("(?<=[。！？!?])\\s*"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .chunked(2)
                    .map { AudioSegment("讲解", it.joinToString("")) }
            }
        }
        if (segments.isEmpty()) return null
        return AudioData(title = root.optString("title").trim(), segments = segments)
    }

    fun parseTasks(json: String): TasksData? {
        val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return null
        val tasksArray = root.optJSONArray("tasks") ?: return null
        val tasks = buildList {
            for (i in 0 until tasksArray.length()) {
                val obj = tasksArray.optJSONObject(i)
                if (obj != null) {
                    val title = obj.optString("title").trim()
                    if (title.isNotEmpty()) {
                        add(
                            TaskData(
                                title = title,
                                daysFromNow = obj.optInt("daysFromNow", i)
                                    .coerceIn(0, 365),
                            ),
                        )
                    }
                } else {
                    val title = tasksArray.optString(i).trim()
                    if (title.isNotEmpty()) add(TaskData(title, i))
                }
            }
        }
        if (tasks.isEmpty()) return null
        return TasksData(goal = root.optString("goal").trim(), tasks = tasks)
    }

    /** optString that maps missing / JSON null / blank / "null" to null. */
    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim()
            .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }
}

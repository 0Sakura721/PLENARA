package com.plenara.app.agent

import org.json.JSONArray
import org.json.JSONObject

/** 题型。id 是 plenara-quiz 块里 `type` 字段的取值。 */
enum class QuizType(val id: String, val label: String) {
    SINGLE("single", "单选"),
    MULTIPLE("multiple", "多选"),
    FILL("fill", "填空"),
    SHORT("short", "简答"),
    ;

    companion object {
        /** 容错解析：大小写/别名不敏感，未知取值返回 null（由字段推断）。 */
        fun fromId(raw: String?): QuizType? = when (raw?.trim()?.lowercase()) {
            "single", "choice", "single-choice", "radio" -> SINGLE
            "multiple", "multi", "multiple-choice", "checkbox" -> MULTIPLE
            "fill", "blank", "fill-in", "fill-blank" -> FILL
            "short", "short-answer", "essay", "open" -> SHORT
            else -> null
        }
    }
}

/**
 * A parsed plenara-quiz block.
 *
 * 旧单选协议（无 `type`）完全兼容：[options] + [answerIndex]。
 * 新题型字段全部带默认值，旧构造点（诊断/错题变式/测试）无需改动：
 * - 多选：[type]=MULTIPLE，正确答案集合在 [answerIndices]（升序），
 *   [answerIndex] 保留为第一个正确答案，仅供旧代码兜底展示，
 *   判定必须用 [effectiveAnswerIndices] / [QuizGrader]。
 * - 填空：[options] 为空、[answerIndex]=-1，[acceptedAnswers] 是
 *   标准答案 + 同义答案列表（第一个为标准答案）。
 * - 简答：[options] 为空、[answerIndex]=-1，[referenceAnswer] 是
 *   参考答案，[rubric] 是可选评分要点（给 AI 批改用）。
 */
data class QuizData(
    val question: String,
    val options: List<String>,
    val answerIndex: Int,
    val explanation: String,
    val concept: String?,
    val type: QuizType = QuizType.SINGLE,
    val answerIndices: List<Int> = emptyList(),
    val acceptedAnswers: List<String> = emptyList(),
    val referenceAnswer: String = "",
    val rubric: String = "",
    /** 本题满分，默认 1；结果得分按此缩放，证据校准用得分率。 */
    val maxScore: Double = 1.0,
) {
    /** 选择题的正确答案集合；旧单选构造（未填 answerIndices）自动回退。 */
    val effectiveAnswerIndices: List<Int>
        get() = when {
            answerIndices.isNotEmpty() -> answerIndices
            answerIndex >= 0 -> listOf(answerIndex)
            else -> emptyList()
        }

    /** 填空标准答案 / 简答参考答案（展示用），无则空串。 */
    val canonicalAnswer: String
        get() = when (type) {
            QuizType.FILL -> acceptedAnswers.firstOrNull().orEmpty()
            QuizType.SHORT -> referenceAnswer
            else -> effectiveAnswerIndices
                .joinToString("") { ('A' + it).toString() }
        }
}

/**
 * Composite identity of one quiz question inside one message
 * (v0.19 multi-question): a single assistant message may carry
 * several plenara-quiz blocks (or one block with several questions),
 * so messageId alone cannot key attempts / snapshots / dedupe /
 * Compose state. [questionIndex] is the 0-based position among ALL
 * quiz questions in the message; [contentHash] pins the exact
 * question content, so an edited/regenerated message never inherits
 * another question's answer just because it sits at the same index.
 */
data class QuizIdentity(
    val messageId: Long,
    val questionIndex: Int,
    val contentHash: String,
) {
    /** Stable string key for snapshot maps, dedupe sets, Compose key(). */
    val key: String get() = "$messageId:$questionIndex:$contentHash"

    companion object {
        fun of(messageId: Long, questionIndex: Int, quiz: QuizData): QuizIdentity =
            QuizIdentity(messageId, questionIndex, quiz.contentHash())

        /**
         * Parses a [key] back; null on any malformed part. The hash
         * itself never contains ':', so a plain split is exact.
         */
        fun parseKey(key: String): QuizIdentity? {
            val parts = key.split(':')
            if (parts.size != 3) return null
            val messageId = parts[0].toLongOrNull() ?: return null
            val index = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val hash = parts[2].takeIf { it.isNotEmpty() } ?: return null
            return QuizIdentity(messageId, index, hash)
        }
    }
}

/**
 * Deterministic content hash of a question (FNV-1a 64, hex).
 * Covers everything that changes what a correct answer is — type,
 * question, options, answer set, accepted answers, reference —
 * but not explanation/concept/maxScore, so fixing a typo in the
 * explanation does not orphan a recorded attempt. Pure and stable
 * across processes (unlike identity hashCode), cheap enough to run
 * per render for the handful of questions in a message.
 */
fun QuizData.contentHash(): String {
    var hash = -3750763034362895579L // FNV-1a 64 offset basis
    fun mix(text: String) {
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L // FNV prime; overflow is intended
        }
        // Field separator so ("ab","c") and ("a","bc") differ.
        hash = hash xor 0x1fL
        hash *= 1099511628211L
    }
    mix(type.id)
    mix(question)
    options.forEach { mix(it) }
    mix(effectiveAnswerIndices.joinToString(","))
    acceptedAnswers.forEach { mix(it) }
    mix(referenceAnswer)
    mix(rubric)
    return java.lang.Long.toUnsignedString(hash, 16).padStart(16, '0')
}

/** 一次作答的判定来源，供证据权重/错题本区分可信度。 */
enum class QuizGradeSource(val id: String) {
    /** 本地确定性判定（单选/多选/填空）。 */
    LOCAL("local"),

    /** AI 批改（简答）。 */
    AI("ai"),

    /** 无 AI 回调或批改失败时学习者自评（简答降级）。 */
    SELF("self"),
}

/**
 * 统一作答结果：所有题型判定后都产出这一份，供证据校准
 * （outcome 用 [scoreRatio]）与错题本（[correct]=false 时收录，
 * 题面/所选/文本答案都在这里）。Cards 只回调一次。
 */
data class QuizResult(
    val quiz: QuizData,
    /** 是否算答对：客观题要求满分；简答由批改/自评给出。 */
    val correct: Boolean,
    /** 本次得分（0..maxScore），多选漏选/简答部分答对给部分分。 */
    val score: Double,
    val maxScore: Double = quiz.maxScore,
    /** 选择题所选下标（升序）；填空/简答为空。 */
    val selectedIndices: List<Int> = emptyList(),
    /** 填空/简答的文本作答原文；选择题为 null。 */
    val textAnswer: String? = null,
    /** AI 批改评语 / 自评说明；本地判定为 null。 */
    val feedback: String? = null,
    /** AI 批改指出的缺失要点。 */
    val missingPoints: List<String> = emptyList(),
    val source: QuizGradeSource = QuizGradeSource.LOCAL,
) {
    /** 得分率 0..1，证据校准的 outcome 直接用它。 */
    val scoreRatio: Double
        get() = if (maxScore > 0.0) {
            (score / maxScore).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

    val type: QuizType get() = quiz.type
    val concept: String? get() = quiz.concept
}

/**
 * 简答 AI 批改结果。统筹层实现批改时让模型输出 JSON 后用
 * [BlockParser.parseShortGrade] 解析，或直接构造本类返回 Cards。
 */
data class ShortAnswerGrade(
    /** 得分率 0..1（不是绝对分，Cards 按题目 maxScore 缩放）。 */
    val scoreRatio: Double,
    /** 是否算答对；缺省由得分率 >= 0.6 推导。 */
    val correct: Boolean = scoreRatio >= 0.6,
    /** 评语：答对了什么、错/缺在哪。 */
    val feedback: String = "",
    /** 缺失或答错的要点列表。 */
    val missingPoints: List<String> = emptyList(),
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

/** One focus step of a slide's narration script (v0.12.2 course player). */
data class SlideScriptStep(
    /** Element index on the slide: 0 = title, 1.. = body paragraphs. */
    val focus: Int,
    /** Narration spoken while [focus] is spotlighted. */
    val say: String,
)

/** One slide of a plenara-deck block. */
data class SlideData(
    val title: String,
    val body: String,
    val note: String,
    /** Element-level narration script; empty on legacy decks. */
    val script: List<SlideScriptStep> = emptyList(),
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

    /**
     * 解析 plenara-quiz 块。协议（`type` 缺省 = single，旧格式不变）：
     * - single:   {"question","options":[...],"answerIndex":0,...}
     * - multiple: {"type":"multiple","question","options":[...],
     *              "answerIndices":[0,2],...}
     * - fill:     {"type":"fill","question":"…____…","answer":"标准答案",
     *              "acceptedAnswers":["同义答案",...],...}
     * - short:    {"type":"short","question","referenceAnswer":"参考答案",
     *              "rubric":"评分要点（可选）",...}
     * 通用可选字段：explanation / concept / maxScore（默认 1）。
     * `type` 缺失或未知时按字段推断：有 answerIndices(>1)->multiple，
     * 有 acceptedAnswers/answer 且无 options->fill，
     * 有 referenceAnswer/rubric 且无 options->short，否则 single。
     * 畸形输入返回 null，渲染层回退原文。
     */
    fun parseQuiz(json: String): QuizData? {
        val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return null
        return parseQuizObject(root)
    }

    /**
     * 解析一个 plenara-quiz 块里的全部题目（v0.19 多题）：
     * - 单题对象（旧协议）：`{"question":...}` -> 一道题；
     * - 题组对象：`{"questions":[{...},{...}]}`；
     * - 裸数组：`[{...},{...}]`。
     * 畸形条目跳过、其余保留（顺序即 questionIndex 的依据，跳过
     * 畸形条目会让后续题号前移——但畸形题本来就渲染不出来，
     * 身份 hash 仍能区分内容）；整块无一题可解析返回空列表，
     * 渲染层回退原文。一条消息里多个 plenara-quiz 块的情形由
     * 渲染层跨块累计 questionIndex，不在这里处理。
     */
    fun parseQuizzes(json: String): List<QuizData> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array = runCatching { JSONArray(trimmed) }.getOrNull()
            ?: runCatching { JSONObject(trimmed) }.getOrNull()?.let { root ->
                root.optJSONArray("questions") ?: return listOfNotNull(
                    parseQuizObject(root),
                )
            }
            ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                parseQuizObject(obj)?.let { add(it) }
                if (size >= MAX_QUIZZES_PER_BLOCK) break
            }
        }
    }

    /** 单块题数上限：防模型一次塞几百题拖垮气泡渲染。 */
    const val MAX_QUIZZES_PER_BLOCK = 20

    private fun parseQuizObject(root: JSONObject): QuizData? {
        val question = root.optString("question").trim()
        if (question.isEmpty()) return null
        val explanation = root.optString("explanation").trim()
        val concept = root.optNullableString("concept")
        val maxScore = root.optDouble("maxScore", root.optDouble("score", 1.0))
            .takeIf { it > 0.0 && it <= 100.0 } ?: 1.0

        // 选项：空白项丢弃并记录旧下标 -> 新下标映射，答案随之重映射。
        val options = mutableListOf<String>()
        val remap = mutableMapOf<Int, Int>()
        val optionsArray = root.optJSONArray("options")
        if (optionsArray != null) {
            for (i in 0 until optionsArray.length()) {
                val option = optionsArray.optString(i).trim()
                if (option.isEmpty()) continue
                remap[i] = options.size
                options += option
            }
        }
        val rawIndices = root.optIntList("answerIndices")
            .ifEmpty { root.optIntList("answers") }
        val rawAnswerIndex = root.optInt("answerIndex", -1)
        val accepted = root.optStringList("acceptedAnswers")
            .ifEmpty { root.optStringList("aliases") }
            .ifEmpty { root.optStringList("synonyms") }
        // answer 可能是数组（同义列表），只取字符串形态，避免把
        // JSONArray.toString() 当成一个答案。
        val answerText = (root.opt("answer") as? String)?.trim().orEmpty()
        val reference = root.optString("referenceAnswer").trim()
            .ifEmpty { root.optString("reference").trim() }
        val rubric = root.optString("rubric").trim()

        val type = QuizType.fromId(root.optString("type")) ?: when {
            options.size >= 2 && rawIndices.size > 1 -> QuizType.MULTIPLE
            options.size < 2 && (reference.isNotEmpty() || rubric.isNotEmpty()) ->
                QuizType.SHORT
            options.size < 2 && (accepted.isNotEmpty() || answerText.isNotEmpty()) ->
                QuizType.FILL
            else -> QuizType.SINGLE
        }

        return when (type) {
            QuizType.SINGLE, QuizType.MULTIPLE -> {
                if (options.size < 2) return null
                val raw = rawIndices.ifEmpty {
                    if (rawAnswerIndex >= 0) listOf(rawAnswerIndex) else emptyList()
                }
                // 任一答案指向空白（已丢弃）或越界选项，整题作废，避免错判。
                if (raw.isEmpty() || raw.any { it !in remap }) return null
                val indices = raw.map { remap.getValue(it) }.distinct().sorted()
                if (type == QuizType.SINGLE && indices.size != 1) return null
                QuizData(
                    question = question,
                    options = options,
                    answerIndex = indices.first(),
                    explanation = explanation,
                    concept = concept,
                    type = type,
                    answerIndices = indices,
                    maxScore = maxScore,
                )
            }

            QuizType.FILL -> {
                // 标准答案在前，同义答案去重保序；answer 也可写成数组。
                val fromAnswer = root.optStringList("answer")
                val all = (listOf(answerText) + fromAnswer + accepted)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinctBy { QuizGrader.normalizeFillAnswer(it) }
                if (all.isEmpty()) return null
                QuizData(
                    question = question,
                    options = emptyList(),
                    answerIndex = -1,
                    explanation = explanation,
                    concept = concept,
                    type = type,
                    acceptedAnswers = all,
                    maxScore = maxScore,
                )
            }

            QuizType.SHORT -> {
                val ref = reference.ifEmpty { answerText }
                if (ref.isEmpty() && rubric.isEmpty()) return null
                QuizData(
                    question = question,
                    options = emptyList(),
                    answerIndex = -1,
                    explanation = explanation,
                    concept = concept,
                    type = type,
                    referenceAnswer = ref,
                    rubric = rubric,
                    maxScore = maxScore,
                )
            }
        }
    }

    /**
     * 解析简答 AI 批改的模型输出。约定 JSON：
     * {"score":0.8,"correct":true,"feedback":"评语","missingPoints":["要点"]}
     * score 可为 0..1 得分率或 0..100 百分制（>1 时按百分制换算）；
     * 也接受 scoreRatio 字段名。correct 缺省按得分率 >= 0.6 推导。
     * 容忍 JSON 前后带围栏/废话（取首个 { 到末个 }）。解析失败返回 null，
     * 调用方应降级自评而不是把作答判错。
     */
    fun parseShortGrade(raw: String): ShortAnswerGrade? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val root = runCatching {
            JSONObject(raw.substring(start, end + 1))
        }.getOrNull() ?: return null
        val ratio = when {
            // scoreRatio 明确是得分率，超界直接钳制。
            root.has("scoreRatio") ->
                root.optDouble("scoreRatio", Double.NaN)
            // score 可能是百分制：>1 时按百分换算。
            root.has("score") -> root.optDouble("score", Double.NaN)
                .let { if (it > 1.0) it / 100.0 else it }
            else -> Double.NaN
        }.coerceIn(0.0, 1.0)
        if (ratio.isNaN()) return null
        return ShortAnswerGrade(
            scoreRatio = ratio,
            correct = if (root.has("correct")) {
                root.optBoolean("correct", ratio >= 0.6)
            } else {
                ratio >= 0.6
            },
            feedback = root.optString("feedback").trim()
                .ifEmpty { root.optString("comment").trim() },
            missingPoints = root.optStringList("missingPoints")
                .ifEmpty { root.optStringList("missing") },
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
                        script = parseSlideScript(obj.optJSONArray("script")),
                    ),
                )
            }
        }
        if (slides.isEmpty()) return null
        return DeckData(title = root.optString("title").trim(), slides = slides)
    }

    /** Tolerant script parse: bad steps dropped, focus clamped later. */
    fun parseSlideScript(array: org.json.JSONArray?): List<SlideScriptStep> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val say = obj.optString("say").trim()
                    .ifBlank { obj.optString("text").trim() }
                if (say.isEmpty()) continue
                add(
                    SlideScriptStep(
                        focus = obj.optInt("focus", size).coerceAtLeast(0),
                        say = say,
                    ),
                )
                if (size >= 24) break
            }
        }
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

    /** JSON 数组 -> Int 列表；非数字元素跳过，字段缺失/非数组返回空。 */
    private fun JSONObject.optIntList(key: String): List<Int> {
        val array = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.opt(i)
                when (value) {
                    is Number -> add(value.toInt())
                    is String -> value.trim().toIntOrNull()?.let { add(it) }
                }
            }
        }
    }

    /** JSON 数组 -> 非空字符串列表；字段缺失/非数组返回空。 */
    private fun JSONObject.optStringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }
}

/**
 * 本地确定性判定（单选/多选/填空）与简答结果组装。纯函数、无 Android
 * 依赖，Cards 与统筹层（证据/错题本）共用同一套口径。
 *
 * 多选计分：选对一个 +1、选错一个 -1，除以正确答案数后钳制到 0..1
 * （漏选给部分分，错选扣分）；[QuizResult.correct] 仅当集合完全相等。
 * 填空：归一化后与任一同义答案相等即满分，否则 0 分。
 */
object QuizGrader {

    fun gradeSingle(quiz: QuizData, selected: Int): QuizResult {
        val correct = selected == quiz.answerIndex
        return QuizResult(
            quiz = quiz,
            correct = correct,
            score = if (correct) quiz.maxScore else 0.0,
            selectedIndices = listOf(selected),
        )
    }

    fun gradeMultiple(quiz: QuizData, selected: Set<Int>): QuizResult {
        val answers = quiz.effectiveAnswerIndices.toSet()
        val hits = selected.count { it in answers }
        val wrongPicks = selected.size - hits
        val ratio = if (answers.isEmpty()) {
            0.0
        } else {
            ((hits - wrongPicks).toDouble() / answers.size)
                .coerceIn(0.0, 1.0)
        }
        return QuizResult(
            quiz = quiz,
            correct = selected == answers,
            score = ratio * quiz.maxScore,
            selectedIndices = selected.sorted(),
        )
    }

    fun gradeFill(quiz: QuizData, input: String): QuizResult {
        val correct = isFillCorrect(quiz, input)
        return QuizResult(
            quiz = quiz,
            correct = correct,
            score = if (correct) quiz.maxScore else 0.0,
            textAnswer = input.trim(),
        )
    }

    /** 填空容错判定：归一化后命中任一同义答案，或数值等价。 */
    fun isFillCorrect(quiz: QuizData, input: String): Boolean {
        val normalized = normalizeFillAnswer(input)
        if (normalized.isEmpty()) return false
        return quiz.acceptedAnswers.any { accepted ->
            val target = normalizeFillAnswer(accepted)
            normalized == target || numericEquals(normalized, target)
        }
    }

    /**
     * 填空答案归一化：全角转半角、去全部空白（含全角空格）、小写、
     * 去首尾引号/书名号与句末标点。内部标点保留，避免误判
     * （如 "1,000" 与 "1000" 不等价，除非同义列表里写了）。
     */
    fun normalizeFillAnswer(raw: String): String {
        val halfWidth = buildString(raw.length) {
            for (ch in raw) {
                append(
                    when (ch) {
                        in '！'..'～' -> (ch.code - 0xFEE0).toChar()
                        '　' -> ' '
                        else -> ch
                    },
                )
            }
        }
        val punctuation = charArrayOf(
            '.', '。', '!', '！', '?', '？', ',', '，', ';', '；', ':', '：', '、',
        )
        return halfWidth
            .filterNot { it.isWhitespace() }
            .lowercase()
            // 先去句末标点再去引号，否则《答案》。的》会被。挡住。
            .trimEnd(*punctuation)
            .trim('"', '\'', '“', '”', '‘', '’', '《', '》', '「', '」')
            .trimEnd(*punctuation)
    }

    private fun numericEquals(a: String, b: String): Boolean {
        val x = a.toDoubleOrNull() ?: return false
        val y = b.toDoubleOrNull() ?: return false
        return kotlin.math.abs(x - y) < 1e-9
    }

    /** AI 批改结果 -> 统一结果（得分率按题目满分缩放）。 */
    fun shortResult(
        quiz: QuizData,
        answer: String,
        grade: ShortAnswerGrade,
    ): QuizResult {
        val ratio = grade.scoreRatio.coerceIn(0.0, 1.0)
        return QuizResult(
            quiz = quiz,
            correct = grade.correct,
            score = ratio * quiz.maxScore,
            textAnswer = answer.trim(),
            feedback = grade.feedback.takeIf { it.isNotBlank() },
            missingPoints = grade.missingPoints,
            source = QuizGradeSource.AI,
        )
    }

    /**
     * 简答自评降级（无 AI 回调/批改失败）：ratio 取 1.0 完全掌握 /
     * 0.5 部分答对 / 0.0 没掌握；仅完全掌握算答对。
     */
    fun shortSelfResult(
        quiz: QuizData,
        answer: String,
        ratio: Double,
    ): QuizResult {
        val clamped = ratio.coerceIn(0.0, 1.0)
        return QuizResult(
            quiz = quiz,
            correct = clamped >= 0.999,
            score = clamped * quiz.maxScore,
            textAnswer = answer.trim(),
            source = QuizGradeSource.SELF,
        )
    }
}

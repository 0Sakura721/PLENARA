package com.plenara.app.agent

import com.plenara.app.data.DiagnosisRecordEntity
import com.plenara.app.data.WrongAnswerEntity
import org.json.JSONArray
import org.json.JSONObject

/** 入门诊断模式（Preferences.diagnosisMode 的取值）。 */
object DiagnosisModes {
    const val ALWAYS = "always"
    const val MANUAL = "manual"
    const val OFF = "off"

    fun label(mode: String): String = when (mode) {
        ALWAYS -> "总是先测"
        OFF -> "关闭"
        else -> "手动触发"
    }

    /** 新主题开始前是否自动先做诊断。手动/关闭都不自动打断。 */
    fun shouldAutoDiagnose(mode: String, isNewTopic: Boolean): Boolean =
        mode == ALWAYS && isNewTopic
}

/** 一道诊断题：复用现有 quiz 结构，额外带概念与难度梯度。 */
data class DiagnosisQuestion(
    val quiz: QuizData,
    val concept: String,
    /** 1 基础（前置）/ 2 核心 / 3 进阶。 */
    val difficulty: Int,
) {
    val difficultyLabel: String
        get() = when (difficulty.coerceIn(1, 3)) {
            1 -> "基础"
            2 -> "核心"
            else -> "进阶"
        }
}

/** 一次入门诊断的题目集（目标 5-8 道梯度题）。 */
data class DiagnosisPlan(
    val topic: String,
    val questions: List<DiagnosisQuestion>,
)

/** 单个前置概念的诊断判定。 */
enum class ConceptVerdict(val label: String) {
    MASTERED("已掌握"),
    SHAKY("基本会但不稳"),
    GAP("空白"),
}

data class ConceptDiagnosis(
    val concept: String,
    val verdict: ConceptVerdict,
    val correct: Int,
    val total: Int,
    /** 由本次作答推出的掌握度估计 0..1（仍会经校准器平滑后落库）。 */
    val masteryEstimate: Double,
)

/** 学习路径的一步：跳过已会，专补空白与不稳。 */
data class LearningPathStep(
    val concept: String,
    /** 跳过 / 快速回顾 / 重点补齐 / 从零学。 */
    val action: String,
    val reason: String,
)

/** 一条可直接喂给 MasteryCalibrator 的诊断证据。 */
data class DiagnosisEvidence(
    val concept: String,
    val correct: Boolean,
    val difficulty: Int,
    val evidenceText: String,
)

data class DiagnosisResult(
    val topic: String,
    val concepts: List<ConceptDiagnosis>,
    val path: List<LearningPathStep>,
    val correctCount: Int,
    val totalCount: Int,
    val summary: String,
) {
    val masteredConcepts: List<String>
        get() = concepts.filter { it.verdict == ConceptVerdict.MASTERED }
            .map { it.concept }
    val gapConcepts: List<String>
        get() = concepts.filter { it.verdict == ConceptVerdict.GAP }
            .map { it.concept }
    val shakyConcepts: List<String>
        get() = concepts.filter { it.verdict == ConceptVerdict.SHAKY }
            .map { it.concept }

    /** 转成可落库的诊断记录（diagnosis_records 表）。 */
    fun toRecordEntity(now: Long): DiagnosisRecordEntity = DiagnosisRecordEntity(
        topic = topic,
        createdAt = now,
        questionCount = totalCount,
        correctCount = correctCount,
        masteredConceptsJson = JSONArray(masteredConcepts).toString(),
        gapConceptsJson = JSONArray(gapConcepts + shakyConcepts).toString(),
        pathJson = JSONArray().apply {
            path.forEach { step ->
                put(
                    JSONObject().apply {
                        put("concept", step.concept)
                        put("action", step.action)
                        put("reason", step.reason)
                    },
                )
            }
        }.toString(),
        summary = summary,
    )
}

/**
 * 入门诊断与错题变式的生成/解析/判定（v0.11.0 学习闭环）。
 * 题目 JSON 与现有 plenara-quiz 完全同构，解析复用 BlockParser.parseQuiz，
 * 模型输出不规范时容错提取，失败返回 null 由调用方降级为普通对话诊断。
 */
object DiagnosisEngine {

    const val TARGET_QUESTIONS = 6
    const val MIN_QUESTIONS = 3
    const val MAX_QUESTIONS = 8

    /** 让模型生成梯度诊断题的提示词。要求只输出一个 JSON 对象。 */
    fun buildPrompt(
        topic: String,
        knownConcepts: List<String> = emptyList(),
        targetCount: Int = TARGET_QUESTIONS,
    ): String {
        val count = targetCount.coerceIn(5, MAX_QUESTIONS)
        val known = knownConcepts.filter { it.isNotBlank() }.distinct().take(12)
        return buildString {
            append("请为主题「").append(topic.trim()).append("」生成入门诊断题，")
            append("用来摸清学习者学这个主题所需的前置概念掌握情况。\n")
            append("要求：\n")
            append("1. 共 ").append(count).append(" 道选择题，难度梯度递进：")
            append("前 2 道考最基础的前置概念（difficulty=1），中间考核心概念")
            append("（difficulty=2），最后 1-2 道考进阶理解（difficulty=3）。\n")
            append("2. 每道题只考一个概念，concept 填简短概念名，尽量每题不同概念。\n")
            append("3. 每题 4 个选项，干扰项要对应常见误解，不要搞文字陷阱；")
            append("正确答案位置随机分布。\n")
            append("4. explanation 一句话讲清为什么对、常见错法错在哪。\n")
            if (known.isNotEmpty()) {
                append("5. 学习者已接触过这些概念，可酌情少考或提高难度：")
                append(known.joinToString("、")).append("。\n")
            }
            append("只输出下面这个 JSON 对象，不要任何解释文字，不要代码围栏：\n")
            append("{\"topic\":\"").append(topic.trim()).append("\",\"questions\":[")
            append("{\"question\":\"题干\",\"options\":[\"选项A\",\"选项B\",")
            append("\"选项C\",\"选项D\"],\"answerIndex\":0,")
            append("\"explanation\":\"解析\",\"concept\":\"概念名\",\"difficulty\":1}]}")
        }
    }

    /**
     * 解析模型返回的诊断题。兼容：纯 JSON 对象、代码围栏包裹、
     * 多个 plenara-quiz 块、JSON 前后带少量废话。少于 3 道视为失败。
     */
    fun parsePlan(raw: String, fallbackTopic: String): DiagnosisPlan? {
        val topic = fallbackTopic.trim().ifBlank { "新主题" }
        val fromObject = parsePlanObject(raw, topic)
        if (fromObject != null) return fromObject
        // 降级：多个 plenara-quiz 围栏块拼成一套题。
        val quizzes = extractFences(raw, "plenara-quiz")
            .mapNotNull { BlockParser.parseQuiz(it) }
        if (quizzes.size < MIN_QUESTIONS) return null
        val questions = quizzes.take(MAX_QUESTIONS).mapIndexed { index, quiz ->
            DiagnosisQuestion(
                quiz = quiz,
                concept = quiz.concept?.takeIf { it.isNotBlank() } ?: topic,
                difficulty = gradientDifficulty(index, quizzes.size),
            )
        }
        return DiagnosisPlan(topic = topic, questions = questions)
    }

    private fun parsePlanObject(raw: String, fallbackTopic: String): DiagnosisPlan? {
        val jsonText = extractJsonObject(raw) ?: return null
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val array = root.optJSONArray("questions") ?: return null
        val seen = mutableSetOf<String>()
        val questions = buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val quiz = BlockParser.parseQuiz(obj.toString()) ?: continue
                if (!seen.add(quiz.question)) continue
                val difficulty = if (obj.has("difficulty")) {
                    obj.optInt("difficulty", 2).coerceIn(1, 3)
                } else {
                    gradientDifficulty(size, array.length())
                }
                add(
                    DiagnosisQuestion(
                        quiz = quiz,
                        concept = quiz.concept?.takeIf { it.isNotBlank() }
                            ?: obj.optString("concept").trim()
                                .takeIf { it.isNotEmpty() }
                            ?: fallbackTopic,
                        difficulty = difficulty,
                    ),
                )
                if (size >= MAX_QUESTIONS) break
            }
        }
        if (questions.size < MIN_QUESTIONS) return null
        val topic = root.optString("topic").trim().ifBlank { fallbackTopic }
        return DiagnosisPlan(topic = topic, questions = questions)
    }

    private fun gradientDifficulty(index: Int, total: Int): Int {
        if (total <= 1) return 1
        return (1 + index * 3 / total).coerceIn(1, 3)
    }

    /** 从混排文本里截取第一个完整 JSON 对象（按花括号配平）。 */
    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val ch = raw[i]
            when {
                escaped -> escaped = false
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                !inString && ch == '{' -> depth++
                !inString && ch == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun extractFences(raw: String, tag: String): List<String> =
        Regex("```$tag\\s*\\n(.*?)```", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(raw).map { it.groupValues[1].trim() }.toList()

    /**
     * 判定诊断结果。[answers] 与题目等长，未答为 null（按答错计）。
     * 判定规则：全对且至少一题非基础难度（或同概念多题全对）为已掌握；
     * 全错为空白；其余为基本会但不稳。路径先补空白、再稳不稳、已掌握跳过。
     */
    fun evaluate(plan: DiagnosisPlan, answers: List<Int?>): DiagnosisResult {
        val byConcept = LinkedHashMap<String, MutableList<Pair<DiagnosisQuestion, Boolean>>>()
        var correctCount = 0
        plan.questions.forEachIndexed { index, question ->
            val correct = answers.getOrNull(index) == question.quiz.answerIndex
            if (correct) correctCount++
            byConcept.getOrPut(question.concept) { mutableListOf() }
                .add(question to correct)
        }
        val concepts = byConcept.map { (concept, items) ->
            val correct = items.count { it.second }
            val total = items.size
            val maxDifficulty = items.maxOf { it.first.difficulty }
            val verdict = when {
                correct == 0 -> ConceptVerdict.GAP
                correct == total && (maxDifficulty >= 2 || total >= 2) ->
                    ConceptVerdict.MASTERED
                else -> ConceptVerdict.SHAKY
            }
            // 按难度加权的正确率映射到掌握度估计，避免一题定生死。
            val weightTotal = items.fold(0.0) { acc, item ->
                acc + MasteryCalibrator.difficultyFactor(item.first.difficulty)
            }
            val weightCorrect = items.fold(0.0) { acc, item ->
                if (item.second) {
                    acc + MasteryCalibrator.difficultyFactor(item.first.difficulty)
                } else {
                    acc
                }
            }
            val ratio = if (weightTotal > 0) weightCorrect / weightTotal else 0.0
            val estimate = when (verdict) {
                ConceptVerdict.MASTERED -> 0.88
                ConceptVerdict.GAP -> 0.12
                ConceptVerdict.SHAKY -> (0.25 + 0.5 * ratio).coerceIn(0.25, 0.75)
            }
            ConceptDiagnosis(concept, verdict, correct, total, estimate)
        }
        val path = buildList {
            concepts.filter { it.verdict == ConceptVerdict.GAP }.forEach {
                add(LearningPathStep(it.concept, "从零学", "诊断题未答对，先补这个前置空白"))
            }
            concepts.filter { it.verdict == ConceptVerdict.SHAKY }.forEach {
                add(
                    LearningPathStep(
                        it.concept,
                        "重点补齐",
                        "答对 ${it.correct}/${it.total}，理解还不稳固",
                    ),
                )
            }
            concepts.filter { it.verdict == ConceptVerdict.MASTERED }.forEach {
                add(LearningPathStep(it.concept, "跳过", "诊断已证明掌握，不必重讲"))
            }
        }
        val summary = buildString {
            append("「").append(plan.topic).append("」诊断完成：")
            append("答对 ").append(correctCount).append("/")
            append(plan.questions.size).append("。")
            val mastered = concepts.filter { it.verdict == ConceptVerdict.MASTERED }
            val gaps = concepts.filter { it.verdict == ConceptVerdict.GAP }
            val shaky = concepts.filter { it.verdict == ConceptVerdict.SHAKY }
            if (mastered.isNotEmpty()) {
                append("已掌握：").append(mastered.joinToString("、") { it.concept })
                append("，可跳过。")
            }
            if (gaps.isNotEmpty()) {
                append("空白：").append(gaps.joinToString("、") { it.concept })
                append("，优先补。")
            }
            if (shaky.isNotEmpty()) {
                append("不稳：").append(shaky.joinToString("、") { it.concept })
                append("，边学边稳。")
            }
        }
        return DiagnosisResult(
            topic = plan.topic,
            concepts = concepts,
            path = path,
            correctCount = correctCount,
            totalCount = plan.questions.size,
            summary = summary,
        )
    }

    /** 诊断作答转证据信号（逐题一条，喂校准器写概念证据）。 */
    fun evidenceSignals(
        plan: DiagnosisPlan,
        answers: List<Int?>,
    ): List<DiagnosisEvidence> =
        plan.questions.mapIndexed { index, question ->
            val correct = answers.getOrNull(index) == question.quiz.answerIndex
            DiagnosisEvidence(
                concept = question.concept,
                correct = correct,
                difficulty = question.difficulty,
                evidenceText = "入门诊断「${plan.topic}」${question.difficultyLabel}题" +
                    if (correct) "答对" else "答错",
            )
        }

    /** 诊断完成后发进学习会话的开场白：跳过已会、专补空白。 */
    fun learningPrompt(result: DiagnosisResult): String = buildString {
        append("我想学习「").append(result.topic).append("」，刚做完入门诊断")
        append("（答对 ").append(result.correctCount).append("/")
        append(result.totalCount).append("）。\n")
        if (result.masteredConcepts.isNotEmpty()) {
            append("已掌握、请跳过不要重讲：")
            append(result.masteredConcepts.joinToString("、")).append("。\n")
        }
        if (result.gapConcepts.isNotEmpty()) {
            append("空白、请从零重点补：")
            append(result.gapConcepts.joinToString("、")).append("。\n")
        }
        if (result.shakyConcepts.isNotEmpty()) {
            append("基本会但不稳、请边讲边用变式题验证：")
            append(result.shakyConcepts.joinToString("、")).append("。\n")
        }
        append("请按这个顺序带我学：先补空白，再稳不稳，最后进入主题本身；")
        append("每补完一个概念出一道变式题验证，答对再继续。")
    }

    // ---- 错题变式生成 ----

    /** 为一道错题生成变式题的提示词：换情境/数字/问法，考同一概念同一误解点。 */
    fun buildVariantPrompt(item: WrongAnswerEntity): String {
        val options = runCatching {
            val array = JSONArray(item.optionsJson)
            List(array.length()) { array.optString(it) }
        }.getOrDefault(emptyList())
        return buildString {
            append("下面是一道学习者做错的题。请生成一道变式题：考查同一个概念")
            append(item.concept?.takeIf { it.isNotBlank() }?.let { "「$it」" } ?: "")
            append("、针对同一个易错点，但换情境、换数字或换问法，")
            append("不能与原题雷同，难度与原题相当。\n")
            append("原题：").append(item.question).append("\n")
            options.forEachIndexed { index, option ->
                append(('A' + index).toString()).append(". ").append(option).append("\n")
            }
            if (item.answerIndex in options.indices) {
                append("正确答案：").append(('A' + item.answerIndex).toString())
                append("。学习者当时选了 ")
                append(('A' + item.selectedIndex.coerceIn(options.indices)).toString())
                append("。\n")
            }
            if (item.explanation.isNotBlank()) {
                append("原解析：").append(item.explanation).append("\n")
            }
            append("只输出一个 JSON 对象，不要解释文字，不要代码围栏：\n")
            append("{\"question\":\"题干\",\"options\":[\"选项A\",\"选项B\",")
            append("\"选项C\",\"选项D\"],\"answerIndex\":0,")
            append("\"explanation\":\"为什么对、原错法为什么错\",\"concept\":\"")
            append(item.concept?.takeIf { it.isNotBlank() } ?: "概念名")
            append("\"}")
        }
    }

    /** 为今日变式队列批量生成变式题的提示词（一题对应一道错题，顺序一致）。 */
    fun buildVariantQueuePrompt(items: List<WrongAnswerEntity>): String = buildString {
        append("请为下面 ").append(items.size)
        append(" 道错题各生成一道变式题：考同一概念、针对同一易错点，")
        append("换情境/数字/问法，难度相当，顺序与原题一一对应。\n")
        items.forEachIndexed { index, item ->
            append(index + 1).append(". 原题：").append(item.question)
            item.concept?.takeIf { it.isNotBlank() }?.let {
                append("（概念：").append(it).append("）")
            }
            if (item.explanation.isNotBlank()) {
                append(" 解析：").append(item.explanation)
            }
            append("\n")
        }
        append("只输出一个 JSON 对象，不要解释文字，不要代码围栏：\n")
        append("{\"questions\":[{\"question\":\"题干\",\"options\":[\"选项A\",")
        append("\"选项B\",\"选项C\",\"选项D\"],\"answerIndex\":0,")
        append("\"explanation\":\"解析\",\"concept\":\"概念名\"}]}")
    }

    /** 解析单道变式题（兼容纯 JSON、围栏、plenara-quiz 块）。 */
    fun parseVariant(raw: String, fallbackConcept: String?): QuizData? {
        extractJsonObject(raw)?.let { json ->
            BlockParser.parseQuiz(json)?.let { quiz ->
                return quiz.copy(
                    concept = quiz.concept?.takeIf { it.isNotBlank() }
                        ?: fallbackConcept,
                )
            }
            // 也可能是 {"questions":[...]} 包装。
            parseVariantList(raw).firstOrNull()?.let { return it }
        }
        return extractFences(raw, "plenara-quiz")
            .firstNotNullOfOrNull { BlockParser.parseQuiz(it) }
            ?.let { quiz ->
                quiz.copy(
                    concept = quiz.concept?.takeIf { it.isNotBlank() }
                        ?: fallbackConcept,
                )
            }
    }

    /** 解析批量变式题，返回顺序与生成顺序一致（可能少于请求数）。 */
    fun parseVariantList(raw: String): List<QuizData> {
        val jsonText = extractJsonObject(raw) ?: return emptyList()
        val root = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: return emptyList()
        val array = root.optJSONArray("questions") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                BlockParser.parseQuiz(obj.toString())?.let { add(it) }
            }
        }
    }
}

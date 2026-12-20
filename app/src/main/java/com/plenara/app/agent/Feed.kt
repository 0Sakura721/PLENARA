package com.plenara.app.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.18 动态页 (Feed) 核心逻辑：卡片类型、生成提示词、模型 JSON
 * 解析、去重、口味汇总与无模型时的本地兜底卡。
 *
 * 设计边界（原创的学习版动态，不是新闻流）：
 * - 卡片由模型按学习者的 brief + 本地学习数据现写，落库为
 *   feed_cards（见 data.FeedCardEntity）；本文件只做纯逻辑，
 *   不碰数据库 / 网络，方便单测。
 * - 没有模型时只用真实本地数据（到期复习 / 错题本 / 薄弱概念）
 *   拼卡，source 标 "local"，UI 明示「本地生成」，绝不伪装 AI。
 * - 口味信号来自学习者的喜欢 / 讨论 / 删除，汇总后喂回下一次
 *   生成提示词；删除是软删，标题/主题留在库里参与去重。
 */

/** 动态卡类型：id 落库，label 显示。顺序即提示词里的枚举顺序。 */
object FeedCardTypes {
    const val DAILY_QUIZ = "daily_quiz"
    const val CONCEPT = "concept"
    const val WRONG_VARIANT = "wrong_variant"
    const val EXPERIMENT = "experiment"
    const val COURSE = "course"
    const val REVIEW = "review"
    const val TRIVIA = "trivia"

    val ALL: List<String> = listOf(
        DAILY_QUIZ, CONCEPT, WRONG_VARIANT, EXPERIMENT,
        COURSE, REVIEW, TRIVIA,
    )

    fun label(type: String): String = when (type) {
        DAILY_QUIZ -> "今日一题"
        CONCEPT -> "概念小讲"
        WRONG_VARIANT -> "错题变式"
        EXPERIMENT -> "实验推荐"
        COURSE -> "课程推荐"
        REVIEW -> "复习提醒"
        TRIVIA -> "冷知识"
        else -> "概念小讲"
    }

    /**
     * 模型回的类型五花八门（id / 中文名 / 英文近义词）：统一归一到
     * [ALL] 之一，认不出的按概念小讲处理，不丢卡。
     */
    fun normalize(raw: String?): String {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text in ALL) return text
        return when {
            text.contains("今日一题") || text.contains("quiz") ||
                text.contains("question") || text == "题" -> DAILY_QUIZ
            text.contains("错题") || text.contains("variant") ||
                text.contains("wrong") -> WRONG_VARIANT
            text.contains("实验") || text.contains("experiment") ||
                text.contains("sim") -> EXPERIMENT
            text.contains("课程") || text.contains("course") ||
                text.contains("lesson") -> COURSE
            text.contains("复习") || text.contains("review") ||
                text.contains("remind") -> REVIEW
            text.contains("冷知识") || text.contains("trivia") ||
                text.contains("fact") -> TRIVIA
            else -> CONCEPT
        }
    }
}

/** 一张待落库的动态卡草稿（模型解析或本地兜底的共同形状）。 */
data class FeedCardDraft(
    val type: String,
    val title: String,
    val body: String,
    /** 主题/概念名，去重与口味统计用，可空。 */
    val topic: String = "",
    /** 生成理由，UI 点「为什么推这张」展示。 */
    val why: String = "",
    /** 点「立即开始」带进问老师的提示词，可空（按类型合成）。 */
    val actionPrompt: String = "",
    /** "model" = 模型现写；"local" = 本地数据拼卡。 */
    val source: String = FeedCards.SOURCE_MODEL,
)

/** 口味信号的最小投影（由 feed_cards 行映射，含已软删）。 */
data class FeedTasteSignal(
    val type: String,
    val topic: String = "",
    val title: String = "",
    val loved: Boolean = false,
    val discussed: Boolean = false,
    val deleted: Boolean = false,
)

/**
 * 生成提示词的输入快照：全部是调用方已裁剪好的文本行，
 * 本文件只负责拼装与截断，不读库。
 */
data class FeedContext(
    val brief: String = "",
    /** 学习者画像行（语言/篇幅/人设等偏好摘要）。 */
    val profileLines: List<String> = emptyList(),
    /** 长期记忆行。 */
    val memoryLines: List<String> = emptyList(),
    /** 进行中的目标行（含截止/每日分钟）。 */
    val goalLines: List<String> = emptyList(),
    /** 概念掌握度行（薄弱优先）。 */
    val conceptLines: List<String> = emptyList(),
    /** 未攻克错题行。 */
    val wrongLines: List<String> = emptyList(),
    /** 到期复习行（闪卡/概念）。 */
    val dueLines: List<String> = emptyList(),
    /** 最近学习会话标题行。 */
    val recentLines: List<String> = emptyList(),
    /** [FeedCards.tasteSummary] 的输出。 */
    val taste: String = "",
    /** 历史卡标题（含已删），提示模型别重复。 */
    val pastTitles: List<String> = emptyList(),
)

/** 本地兜底卡的输入：真实本地数据的最小投影。 */
data class FeedFallbackInput(
    /** 到期闪卡：(正面, 概念名?)，到期早的在前。 */
    val dueCards: List<Pair<String, String?>> = emptyList(),
    /** 到期概念名。 */
    val dueConcepts: List<String> = emptyList(),
    /** 未攻克错题：(题干, 概念名?)。 */
    val openWrong: List<Pair<String, String?>> = emptyList(),
    /** 最薄弱概念：(概念名, 掌握度 0..1)。 */
    val weakestConcepts: List<Pair<String, Double>> = emptyList(),
    val dueTotal: Int = 0,
)

object FeedCards {

    const val SOURCE_MODEL = "model"
    const val SOURCE_LOCAL = "local"

    /** brief 为空时的默认编辑方针（UI 以占位文案明示）。 */
    const val DEFAULT_BRIEF: String =
        "每天给我几张能立刻动手的学习卡：一道值得想的题、一个讲透的小概念、" +
            "错题的变式、能拖参数的实验、该复习的提醒，偶尔一条和我正在学的东西" +
            "有关的冷知识。短、具体、别重复我已经会的。"

    /** 一次生成最多落库的卡数。 */
    const val MAX_PER_GENERATION = 6

    /** 打开动态页时，距上次模型生成超过此时长才自动刷新。 */
    const val STALE_MS: Long = 6L * 60 * 60 * 1000

    fun isStale(lastGeneratedAt: Long, now: Long, hasCards: Boolean): Boolean =
        !hasCards || lastGeneratedAt <= 0L || now - lastGeneratedAt >= STALE_MS

    // ---- 生成提示词 ----

    fun buildGenerationPrompt(
        context: FeedContext,
        count: Int = MAX_PER_GENERATION,
    ): String {
        val target = count.coerceIn(3, MAX_PER_GENERATION)
        val brief = context.brief.trim().ifBlank { DEFAULT_BRIEF }
        fun section(title: String, lines: List<String>, cap: Int): String {
            val cleaned = lines.map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(cap)
            if (cleaned.isEmpty()) return ""
            return "\n## $title\n" + cleaned.joinToString("\n") { "- ${it.take(160)}" } + "\n"
        }
        val typeList = FeedCardTypes.ALL.joinToString("、") {
            "${FeedCardTypes.label(it)}($it)"
        }
        return buildString {
            append("你是 PLENARA 的学习动态编辑。为这位学习者现写 $target 张学习卡片，")
            append("像一份为他一个人编的短刊：每张都能立刻点开动手，而不是资讯标题。\n")
            append("\n## 学习者的编辑方针 (brief)\n")
            append(brief.take(500))
            append("\n")
            append(section("学习者画像", context.profileLines, 6))
            append(section("长期记忆", context.memoryLines, 8))
            append(section("进行中的目标", context.goalLines, 5))
            append(section("概念掌握度（薄弱在前）", context.conceptLines, 10))
            append(section("未攻克的错题", context.wrongLines, 6))
            append(section("到期复习", context.dueLines, 8))
            append(section("最近在学", context.recentLines, 6))
            if (context.taste.isNotBlank()) {
                append("\n## 口味（他喜欢/讨论/删掉过什么）\n")
                append(context.taste.take(600))
                append("\n")
            }
            if (context.pastTitles.isNotEmpty()) {
                append("\n## 已经推过、不要重复的标题\n")
                context.pastTitles.take(30).forEach {
                    append("- ${it.trim().take(60)}\n")
                }
            }
            append(
                """
                ## 输出格式（严格）
                只输出一个 JSON 对象，不要 Markdown 围栏，不要解释：
                {"cards":[{"type":"daily_quiz","title":"标题","body":"正文","topic":"主题概念","why":"为什么现在推这张","action":"点立即开始时发给老师的话"}]}
                type 只能取：$typeList。
                要求：
                - $target 张，类型尽量不重复；有错题/到期复习时优先错题变式与复习提醒。
                - title 不超过 24 字，具体到概念或问题，禁止「学习小贴士」这类空标题。
                - body 60~160 字：讲清一个点或抛一个好问题，本身就有收获；可用 Markdown 与 ${'$'}公式${'$'}，不要整段复制错题原题。
                - topic 写这张卡围绕的概念名（没有就写主题词），用于去重。
                - why 一句话，结合上面的数据说明为什么是现在、为什么是他。
                - action 是学习者点「立即开始」后发给 AI 老师的第一句话：今日一题/错题变式要求老师用 plenara-quiz 块出题；实验推荐要求老师用 plenara-sim 块给出可拖参数的互动实验；课程推荐要求先出大纲；其余直接进入讲解或练习。action 要自带足够上下文（概念、错因、目标），老师看不到这张卡。
                - 不要编造学习者的数据；数据里没有的就按 brief 与常识选题，并在 why 里如实说明是探索推荐。
                """.trimIndent(),
            )
        }
    }

    // ---- 模型输出解析 ----

    /**
     * 鲁棒解析模型输出：容忍围栏、前后解释文字、{"cards":[...]} /
     * 裸数组 / 单卡对象，字段名容忍常见别名。解析不出一张返回空表，
     * 调用方据此明示失败，绝不拿原文冒充卡片。
     */
    fun parseCards(raw: String): List<FeedCardDraft> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val candidates = linkedSetOf<String>()
        candidates += text
        // 围栏内容（```json ... ``` 或裸 ```）。
        Regex("```(?:json)?\\s*([\\s\\S]*?)```").findAll(text).forEach {
            candidates += it.groupValues[1].trim()
        }
        // 首个 { 到末个 } / 首个 [ 到末个 ] 的子串。
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            candidates += text.substring(firstBrace, lastBrace + 1)
        }
        val firstBracket = text.indexOf('[')
        val lastBracket = text.lastIndexOf(']')
        if (firstBracket >= 0 && lastBracket > firstBracket) {
            candidates += text.substring(firstBracket, lastBracket + 1)
        }
        for (candidate in candidates) {
            val cards = parseCandidate(candidate)
            if (cards.isNotEmpty()) return cards.take(MAX_PER_GENERATION + 2)
        }
        return emptyList()
    }

    private fun parseCandidate(candidate: String): List<FeedCardDraft> {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return emptyList()
        // 对象形：{"cards":[...]}，或单卡对象本身。
        runCatching { JSONObject(trimmed) }.getOrNull()?.let { root ->
            val array = root.optJSONArray("cards")
                ?: root.optJSONArray("items")
                ?: root.optJSONArray("feed")
            if (array != null) return parseArray(array)
            draftFrom(root)?.let { return listOf(it) }
            return emptyList()
        }
        runCatching { JSONArray(trimmed) }.getOrNull()?.let { array ->
            return parseArray(array)
        }
        return emptyList()
    }

    private fun parseArray(array: JSONArray): List<FeedCardDraft> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            draftFrom(obj)?.let { add(it) }
        }
    }

    private fun draftFrom(obj: JSONObject): FeedCardDraft? {
        fun field(vararg keys: String): String {
            for (key in keys) {
                val value = obj.opt(key)
                if (value is String && value.isNotBlank() && value != "null") {
                    return value.trim()
                }
            }
            return ""
        }
        val title = field("title", "headline", "name").take(60)
        val body = field("body", "content", "text", "summary", "detail")
            .take(800)
        if (title.isEmpty() || body.isEmpty()) return null
        return FeedCardDraft(
            type = FeedCardTypes.normalize(field("type", "kind", "category")),
            title = title,
            body = body,
            topic = field("topic", "concept", "subject").take(40),
            why = field("why", "reason", "because").take(240),
            actionPrompt = field("action", "actionPrompt", "prompt", "start")
                .take(600),
            source = SOURCE_MODEL,
        )
    }

    // ---- 去重 ----

    /** 标题归一键：小写、去空白与标点，让「二次函数！」与「二次函数」同键。 */
    fun normalizeKey(text: String): String = text.lowercase()
        .filter { it.isLetterOrDigit() }

    /**
     * 去重：与历史标题同键、或标题互为包含（短标题防误杀，至少 6 字）
     * 的丢弃；同主题同类型已推过也丢弃（换个标题重推同一概念不算新卡）。
     * 批内同样去重。结果截到 [cap]。
     */
    fun dedupe(
        drafts: List<FeedCardDraft>,
        pastTitles: List<String>,
        pastTopicTypes: List<Pair<String, String>> = emptyList(),
        cap: Int = MAX_PER_GENERATION,
    ): List<FeedCardDraft> {
        val pastKeys = pastTitles.map { normalizeKey(it) }
            .filter { it.isNotEmpty() }
        val pastTopicTypeKeys = pastTopicTypes.mapNotNull { (topic, type) ->
            val key = normalizeKey(topic)
            if (key.isEmpty()) null else "$key|${FeedCardTypes.normalize(type)}"
        }.toSet()
        val seenTitles = mutableSetOf<String>()
        val seenTopicTypes = mutableSetOf<String>()
        val out = mutableListOf<FeedCardDraft>()
        for (draft in drafts) {
            if (out.size >= cap) break
            val titleKey = normalizeKey(draft.title)
            if (titleKey.isEmpty() || titleKey in seenTitles) continue
            val repeatsPast = pastKeys.any { past ->
                past == titleKey ||
                    (minOf(past.length, titleKey.length) >= 6 &&
                        (past.contains(titleKey) || titleKey.contains(past)))
            }
            if (repeatsPast) continue
            val topicKey = normalizeKey(draft.topic)
            val topicTypeKey = if (topicKey.isEmpty()) {
                null
            } else {
                "$topicKey|${FeedCardTypes.normalize(draft.type)}"
            }
            if (topicTypeKey != null &&
                (topicTypeKey in pastTopicTypeKeys ||
                    topicTypeKey in seenTopicTypes)
            ) {
                continue
            }
            seenTitles += titleKey
            if (topicTypeKey != null) seenTopicTypes += topicTypeKey
            out += draft
        }
        return out
    }

    // ---- 口味 ----

    /**
     * 把喜欢/讨论/删除汇总成喂给模型的口味说明。没有信号返回空串
     * （提示词里整段省略），不编造偏好。
     */
    fun tasteSummary(signals: List<FeedTasteSignal>): String {
        if (signals.none { it.loved || it.discussed || it.deleted }) return ""
        fun typeCounts(pick: (FeedTasteSignal) -> Boolean): String =
            signals.filter(pick)
                .groupingBy { FeedCardTypes.label(it.type) }
                .eachCount()
                .entries.sortedByDescending { it.value }
                .joinToString("、") { "${it.key}×${it.value}" }
        fun examples(pick: (FeedTasteSignal) -> Boolean): String =
            signals.filter(pick)
                .map { it.topic.trim().ifBlank { it.title.trim() } }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(5)
                .joinToString("、")
        return buildString {
            val loved = typeCounts { it.loved }
            if (loved.isNotEmpty()) {
                append("喜欢过的类型：$loved。")
                val topics = examples { it.loved }
                if (topics.isNotEmpty()) append("喜欢的主题：$topics。")
            }
            val discussed = typeCounts { it.discussed }
            if (discussed.isNotEmpty()) {
                append("点开讨论过的类型：$discussed，多推这类能聊下去的。")
            }
            val deleted = typeCounts { it.deleted }
            if (deleted.isNotEmpty()) {
                append("删掉过的类型：$deleted，这类少推或换角度。")
                val topics = examples { it.deleted }
                if (topics.isNotEmpty()) append("删掉的主题：$topics。")
            }
        }
    }

    // ---- 本地兜底（无模型 / 生成失败且无卡时） ----

    /**
     * 只用真实本地数据拼卡：到期复习提醒、错题变式入口、闪卡今日一题、
     * 薄弱概念小讲。全部标 source=local；与历史标题去重后可能为空，
     * 调用方如实明示，不凑数编造。
     */
    fun fallbackCards(
        input: FeedFallbackInput,
        pastTitles: List<String> = emptyList(),
        cap: Int = 4,
    ): List<FeedCardDraft> {
        val drafts = mutableListOf<FeedCardDraft>()
        if (input.dueTotal > 0) {
            val fronts = input.dueCards.map { it.first.trim() }
                .filter { it.isNotEmpty() }.take(3)
            val concepts = input.dueConcepts.map { it.trim() }
                .filter { it.isNotEmpty() }.take(3)
            val detail = (fronts + concepts).joinToString("；")
            drafts += FeedCardDraft(
                type = FeedCardTypes.REVIEW,
                title = "有 ${input.dueTotal} 项复习到期了",
                body = "按遗忘曲线，这些内容现在复习收益最高。" +
                    if (detail.isNotEmpty()) "包括：$detail。" else "",
                topic = concepts.firstOrNull()
                    ?: input.dueCards.firstOrNull()?.second.orEmpty(),
                why = "本地数据：到期复习共 ${input.dueTotal} 项。",
                actionPrompt = "我有 ${input.dueTotal} 项内容到期复习" +
                    (if (detail.isNotEmpty()) "（$detail）" else "") +
                    "。请用 plenara-quiz 块逐个考我，答错的讲清并换变式再考。",
                source = SOURCE_LOCAL,
            )
        }
        input.openWrong.firstOrNull()?.let { (question, concept) ->
            val topic = concept?.trim().orEmpty()
            drafts += FeedCardDraft(
                type = FeedCardTypes.WRONG_VARIANT,
                title = if (topic.isNotEmpty()) {
                    "攻克错题：$topic"
                } else {
                    "攻克一道未掌握的错题"
                },
                body = "这道题你之前答错过：「${question.trim().take(120)}」" +
                    "换个数字/情境再做一遍，确认是真懂而不是记住了答案。",
                topic = topic,
                why = "本地数据：错题本里还有未攻克的题。",
                actionPrompt = "我之前做错过这道题：「${question.trim().take(300)}」" +
                    (if (topic.isNotEmpty()) "（概念：$topic）" else "") +
                    "。请先用 plenara-quiz 块出一道同概念的变式题考我，" +
                    "判分后讲清错因。",
                source = SOURCE_LOCAL,
            )
        }
        input.dueCards.firstOrNull()?.let { (front, concept) ->
            val topic = concept?.trim().orEmpty()
            drafts += FeedCardDraft(
                type = FeedCardTypes.DAILY_QUIZ,
                title = if (topic.isNotEmpty()) "今日一题：$topic" else "今日一题",
                body = front.trim().take(200),
                topic = topic,
                why = "本地数据：取自你到期闪卡的正面，先自己想再看答案。",
                actionPrompt = "考我这道题：「${front.trim().take(300)}」" +
                    "请用 plenara-quiz 块出成选择题，判分后讲清思路。",
                source = SOURCE_LOCAL,
            )
        }
        input.weakestConcepts.firstOrNull()?.let { (name, mastery) ->
            val percent = (mastery.coerceIn(0.0, 1.0) * 100).toInt()
            drafts += FeedCardDraft(
                type = FeedCardTypes.CONCEPT,
                title = "补一补：${name.trim()}",
                body = "「${name.trim()}」目前掌握度约 $percent%，是你的薄弱点之一。" +
                    "花五分钟把它的定义、一个例子和一个易错点过一遍。",
                topic = name.trim(),
                why = "本地数据：概念掌握度排序靠后（约 $percent%）。",
                actionPrompt = "请给我小讲「${name.trim()}」：先一句话定义，" +
                    "再一个具体例子、一个最容易错的点，最后用 plenara-quiz " +
                    "块出一道题确认我懂了。",
                source = SOURCE_LOCAL,
            )
        }
        return dedupe(drafts, pastTitles, cap = cap)
    }

    // ---- 卡片动作 ----

    /**
     * 「立即开始」带进问老师的完整提示词：优先用卡自带的 action，
     * 缺失时按类型合成；做题/实验类确保带上对应块格式要求，
     * 老师看不到卡本身，上下文必须自带。
     */
    fun startPrompt(card: FeedCardDraft): String {
        val own = card.actionPrompt.trim()
        val topic = card.topic.trim().ifBlank { card.title.trim() }
        val base = own.ifBlank {
            when (card.type) {
                FeedCardTypes.DAILY_QUIZ ->
                    "请围绕「$topic」用 plenara-quiz 块出一道题考我，" +
                        "判分后讲清思路。背景：${card.body.take(200)}"
                FeedCardTypes.WRONG_VARIANT ->
                    "请围绕「$topic」用 plenara-quiz 块出一道变式题考我，" +
                        "判分后讲清错因。背景：${card.body.take(200)}"
                FeedCardTypes.EXPERIMENT ->
                    "请用 plenara-sim 块给我一个「$topic」的互动实验，" +
                        "让我拖参数观察，并提一个让我预测的问题。" +
                        "背景：${card.body.take(200)}"
                FeedCardTypes.COURSE ->
                    "我想系统学「$topic」，请先给我整课大纲确认，" +
                        "再逐节讲。背景：${card.body.take(200)}"
                FeedCardTypes.REVIEW ->
                    "请带我复习「$topic」：先用 plenara-quiz 块考我，" +
                        "再补讲没掌握的点。背景：${card.body.take(200)}"
                else ->
                    "请给我讲讲「$topic」：${card.body.take(200)}" +
                        "讲完用一道题确认我懂了。"
            }
        }
        // 模型写的 action 可能忘了块格式：做题/实验类补一句，
        // 保证点开就是可交互的题/实验而不是纯文字。
        val needsQuiz = card.type == FeedCardTypes.DAILY_QUIZ ||
            card.type == FeedCardTypes.WRONG_VARIANT
        val needsSim = card.type == FeedCardTypes.EXPERIMENT
        return when {
            needsQuiz && !base.contains("plenara-quiz") ->
                "$base\n（请用 plenara-quiz 块出题。）"
            needsSim && !base.contains("plenara-sim") ->
                "$base\n（请用 plenara-sim 块给出可拖参数的互动实验。）"
            else -> base
        }
    }

    /** 「讨论」带卡进问老师的预填文本（学习者接着写自己的问题）。 */
    fun discussPrompt(card: FeedCardDraft): String = buildString {
        append("关于动态里这张「${FeedCardTypes.label(card.type)}」卡：\n")
        append("标题：${card.title.trim()}\n")
        append(card.body.trim().take(400))
        append("\n\n我的问题：")
    }
}

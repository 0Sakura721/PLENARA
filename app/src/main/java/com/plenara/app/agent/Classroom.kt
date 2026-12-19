package com.plenara.app.agent

/**
 * Classroom mode (v0.13.0): turns a generated deck into one immersive
 * lesson — 导入 → 讲授 → 互动 → 测验 → 总结 — with a teacher narrating
 * the spotlight stage and AI classmates chiming in sparingly.
 *
 * This file is pure logic (segment planning, classmate throttling,
 * prompt building, tolerant parsing, the after-class record) so the
 * orchestration is unit-tested; the Compose stage lives in
 * ui/ClassroomUi.kt and model calls in the ViewModel. Every model
 * touchpoint degrades: a failed classmate line is silence, a failed
 * interaction question falls back to a local prompt, a failed summary
 * falls back to a locally assembled recap. The lesson never blocks on
 * the network except where the learner is explicitly waiting (their
 * own raised-hand question).
 */

/** Lesson phases, in teaching order. */
enum class ClassroomPhase(val label: String) {
    INTRO("导入"),
    LECTURE("讲授"),
    INTERACTION("互动"),
    QUIZ("测验"),
    SUMMARY("总结"),
}

/** One beat of the lesson. [slideIndex] is -1 outside lecture beats. */
data class ClassroomSegment(
    val phase: ClassroomPhase,
    val slideIndex: Int = -1,
    val title: String = "",
)

/** An AI classmate: peer voice, never a second teacher. */
data class Classmate(
    val id: String,
    val name: String,
    /** Personality sketch injected into the line-generation prompt. */
    val persona: String,
    val colorArgb: Long,
)

/** A learner answer given during an interaction beat. */
data class ClassroomAnswer(
    val question: String,
    val answer: String,
    val feedback: String = "",
)

/** One graded quiz item inside the classroom quiz beat. */
data class ClassroomQuizOutcome(
    val question: String,
    val correct: Boolean,
    val scoreRatio: Double,
    val concept: String? = null,
)

object Classroom {

    /**
     * Classmate roster. 小满 already exists in the roundtable; the
     * classroom adds two more peers with distinct temperaments so
     * discussion does not sound like one voice repeated.
     */
    val CLASSMATES: List<Classmate> = listOf(
        Classmate(
            id = "xiaoman",
            name = "小满",
            persona = "好奇心强，喜欢追问「为什么」，偶尔把新概念和生活例子联系起来",
            colorArgb = 0xFF2AABEE,
        ),
        Classmate(
            id = "ache",
            name = "阿澈",
            persona = "沉稳爱较真，喜欢把定义抠清楚，偶尔指出容易混淆的地方",
            colorArgb = 0xFF7C6BD9,
        ),
        Classmate(
            id = "tuantuan",
            name = "团团",
            persona = "活泼直率，想到什么说什么，常用自己的话复述刚听懂的要点",
            colorArgb = 0xFFE8833A,
        ),
    )

    /** Hard cap on classmate lines per lesson (anti-spam). */
    const val MAX_CLASSMATE_LINES = 6

    /** Minimum segments between two classmate lines. */
    const val CLASSMATE_MIN_GAP = 2

    fun classmates(count: Int): List<Classmate> =
        CLASSMATES.take(count.coerceIn(1, CLASSMATES.size))

    /**
     * Builds the lesson plan from a deck: an intro, one lecture beat
     * per slide, an interaction beat after every second slide (and
     * always at least one before the quiz), then quiz and summary.
     * Empty decks still get intro/quiz/summary so the stage can open
     * and explain itself instead of crashing.
     */
    fun plan(deck: DeckData): List<ClassroomSegment> {
        val segments = mutableListOf(
            ClassroomSegment(
                ClassroomPhase.INTRO,
                title = deck.title.ifBlank { "本节课" },
            ),
        )
        var interactions = 0
        deck.slides.forEachIndexed { index, slide ->
            segments += ClassroomSegment(
                ClassroomPhase.LECTURE,
                slideIndex = index,
                title = slide.title.ifBlank { "第 ${index + 1} 页" },
            )
            val due = (index + 1) % 2 == 0 &&
                index < deck.slides.lastIndex
            if (due) {
                segments += ClassroomSegment(
                    ClassroomPhase.INTERACTION,
                    slideIndex = index,
                    title = "想一想",
                )
                interactions++
            }
        }
        if (interactions == 0 && deck.slides.isNotEmpty()) {
            segments += ClassroomSegment(
                ClassroomPhase.INTERACTION,
                slideIndex = deck.slides.lastIndex,
                title = "想一想",
            )
        }
        segments += ClassroomSegment(ClassroomPhase.QUIZ, title = "小测")
        segments += ClassroomSegment(
            ClassroomPhase.SUMMARY,
            title = "总结",
        )
        return segments
    }

    /** Phases present in [plan], in order, for the progress strip. */
    fun phasesOf(plan: List<ClassroomSegment>): List<ClassroomPhase> =
        ClassroomPhase.entries.filter { phase ->
            plan.any { it.phase == phase }
        }

    /**
     * Whether a classmate may speak at [segmentIndex]: enabled, under
     * the per-lesson cap, at least [CLASSMATE_MIN_GAP] segments since
     * the last line, and only on lecture/interaction beats (never
     * during intro, quiz or summary, where the floor is the
     * teacher's or the learner's).
     */
    fun shouldClassmateSpeak(
        plan: List<ClassroomSegment>,
        segmentIndex: Int,
        lastSpokenSegment: Int,
        spokenCount: Int,
        enabled: Boolean,
    ): Boolean {
        if (!enabled) return false
        if (spokenCount >= MAX_CLASSMATE_LINES) return false
        val segment = plan.getOrNull(segmentIndex) ?: return false
        if (segment.phase != ClassroomPhase.LECTURE &&
            segment.phase != ClassroomPhase.INTERACTION
        ) {
            return false
        }
        if (lastSpokenSegment >= 0 &&
            segmentIndex - lastSpokenSegment < CLASSMATE_MIN_GAP
        ) {
            return false
        }
        return true
    }

    /** Rotates classmates so consecutive lines change voice. */
    fun classmateFor(
        roster: List<Classmate>,
        spokenCount: Int,
    ): Classmate? =
        if (roster.isEmpty()) null
        else roster[spokenCount % roster.size]

    // ---- Local fallbacks (no model needed) ----

    fun introLine(deck: DeckData, teacherName: String): String {
        val title = deck.title.ifBlank { "这一课" }
        val pages = deck.slides.size
        return "同学们好，我是$teacherName。今天我们一起学《$title》" +
            (if (pages > 0) "，共 $pages 页讲义。" else "。") +
            "我讲到哪、激光指到哪；有问题随时举手打断我，" +
            "互动环节也请你开口说说自己的理解。"
    }

    fun interactionFallback(slide: SlideData?): String {
        val title = slide?.title?.takeIf { it.isNotBlank() }
        return if (title != null) {
            "先停一下：用你自己的话说说，刚才「$title」最核心的一点是什么？"
        } else {
            "先停一下：用你自己的话复述一下刚才最核心的一点。"
        }
    }

    fun summaryFallback(
        deck: DeckData,
        answers: List<ClassroomAnswer>,
        outcomes: List<ClassroomQuizOutcome>,
    ): String = buildString {
        appendLine("这节课我们讲了《${deck.title.ifBlank { "本节课" }}》。")
        val points = deck.slides.map { it.title }.filter { it.isNotBlank() }
        if (points.isNotEmpty()) {
            appendLine("主线是：" + points.joinToString(" → ") + "。")
        }
        if (outcomes.isNotEmpty()) {
            val right = outcomes.count { it.correct }
            appendLine("小测 $right/${outcomes.size} 题答对。")
            val wrong = outcomes.filter { !it.correct }
            if (wrong.isNotEmpty()) {
                appendLine(
                    "还要再巩固：" +
                        wrong.joinToString("；") { it.question.take(40) },
                )
            }
        }
        if (answers.isNotEmpty()) {
            appendLine("互动里你一共回答了 ${answers.size} 次，很好。")
        }
        append("课后用闪卡复习一遍，再把错题重做一次。")
    }

    // ---- Prompts (original wording; model output parsed tolerantly) ----

    private fun slideContext(slide: SlideData?): String {
        if (slide == null) return "（无讲义页）"
        return buildString {
            if (slide.title.isNotBlank()) appendLine("页标题：${slide.title}")
            if (slide.body.isNotBlank()) {
                appendLine("页内容：${slide.body.take(900)}")
            }
        }.trim()
    }

    fun classmatePrompt(
        classmate: Classmate,
        deckTitle: String,
        slide: SlideData?,
    ): String = buildString {
        appendLine(
            "你是一节课上的学生「${classmate.name}」，性格：${classmate.persona}。",
        )
        appendLine("课程：《$deckTitle》。老师刚讲完这一页：")
        appendLine(slideContext(slide))
        append(
            "以同学身份说一句话（不超过 45 字）：可以提一个真问题、" +
                "分享一句自己的理解、或指出一个易混点。" +
                "不要讲课、不要下结论、不要自称 AI。只输出这句话本身。",
        )
    }

    fun teacherAnswerPrompt(
        teacherName: String,
        deckTitle: String,
        slide: SlideData?,
        question: String,
    ): String = buildString {
        appendLine(
            "你正在上一节课《$deckTitle》，你是老师「$teacherName」，" +
                "讲授口吻亲切清楚。",
        )
        appendLine("当前讲义页：")
        appendLine(slideContext(slide))
        appendLine("学生举手提问：$question")
        append(
            "直接回答这个问题（150 字以内），紧扣当前页内容；" +
                "如果问题超出本节范围，简短回应并把话题带回课堂。" +
                "只输出回答本身，不要加称呼前缀。",
        )
    }

    fun interactionPrompt(deckTitle: String, slide: SlideData?): String =
        buildString {
            appendLine("你正在上《$deckTitle》，刚讲完这一页：")
            appendLine(slideContext(slide))
            append(
                "向学生抛一个互动问题：一句话，能用自己的话回答，" +
                    "考理解不考记忆，最好带一点思考或举例。" +
                    "只输出问题本身。",
            )
        }

    fun feedbackPrompt(
        question: String,
        answer: String,
        slide: SlideData?,
    ): String = buildString {
        appendLine("课堂互动。老师的问题：$question")
        appendLine("学生的回答：$answer")
        appendLine("相关讲义页：")
        appendLine(slideContext(slide))
        append(
            "以老师口吻点评（80 字以内）：先肯定对的部分，" +
                "再补上缺的或纠正错的，最后用一句话收束。" +
                "只输出点评本身。",
        )
    }

    fun quizPrompt(deck: DeckData, count: Int): String = buildString {
        appendLine(
            "为课堂《${deck.title.ifBlank { "本节课" }}》出 $count 道小测题，" +
                "只考讲义讲过的内容，题型混合 single/multiple/fill。",
        )
        appendLine(
            "每题一个 plenara-quiz 代码块（type、question、" +
                "options/answerIndex 或 answerIndices 或 " +
                "answer/acceptedAnswers、explanation、concept）。",
        )
        append("讲义大纲：" + deck.slides.joinToString("、") {
            it.title.ifBlank { "未命名页" }
        })
    }

    fun summaryPrompt(
        deck: DeckData,
        answers: List<ClassroomAnswer>,
        outcomes: List<ClassroomQuizOutcome>,
    ): String = buildString {
        appendLine(
            "一节课《${deck.title.ifBlank { "本节课" }}》刚上完，" +
                "你是老师，做课堂总结。",
        )
        appendLine(
            "讲义主线：" + deck.slides.joinToString("、") {
                it.title.ifBlank { "未命名页" }
            },
        )
        if (answers.isNotEmpty()) {
            appendLine("学生互动回答：")
            answers.forEach {
                appendLine("- 问：${it.question.take(80)} 答：${it.answer.take(120)}")
            }
        }
        if (outcomes.isNotEmpty()) {
            appendLine(
                "小测结果：" + outcomes.joinToString("；") {
                    "${it.question.take(40)}（${if (it.correct) "对" else "错"}）"
                },
            )
        }
        appendLine(
            "输出：1) 一段总结（200 字以内，串起主线、点出学生答得好与" +
                "要巩固的地方）；2) 一个 plenara-cards 代码块，" +
                "6 张闪卡（front/back/concept），覆盖本节要点与错题。",
        )
        append("不要输出这两部分以外的解释。")
    }

    // ---- Tolerant parsing of one-line model replies ----

    /**
     * Cleans a one-line reply: strips code fences, a leading
     * 「名字：」prefix, surrounding quotes, collapses whitespace and
     * caps length. Blank/garbage returns null so callers degrade
     * silently instead of showing junk on stage.
     */
    fun parseOneLine(raw: String?, maxChars: Int = 120): String? {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        text = text.removePrefix("```").removeSuffix("```").trim()
        // First non-blank line only: models sometimes add a preamble.
        text = text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.trim().orEmpty()
        // Strip a leading speaker label like 小满： or 老师:
        val label = Regex("^[^：:\\s]{1,8}[：:]\\s*")
        text = label.replaceFirst(text, "")
        text = text.trim().trim('「', '」', '“', '”', '"', '\'').trim()
        text = text.replace(Regex("\\s+"), " ")
        if (text.length < 2) return null
        return if (text.length > maxChars) {
            text.take(maxChars).trimEnd() + "…"
        } else {
            text
        }
    }

    // ---- After-class record ----

    /**
     * Markdown record saved into the session after class: key points,
     * the learner's own answers, wrong quiz items, and (when the
     * model produced one) the teacher summary appended verbatim so a
     * plenara-cards block inside it still becomes flashcards.
     */
    fun recordMarkdown(
        deck: DeckData,
        teacherName: String,
        answers: List<ClassroomAnswer>,
        outcomes: List<ClassroomQuizOutcome>,
        classmateLines: List<Pair<String, String>> = emptyList(),
        summaryText: String? = null,
    ): String = buildString {
        appendLine("## 课堂纪要：《${deck.title.ifBlank { "本节课" }}》")
        appendLine()
        appendLine("老师：$teacherName · 共 ${deck.slides.size} 页讲义")
        val points = deck.slides.map { it.title }.filter { it.isNotBlank() }
        if (points.isNotEmpty()) {
            appendLine()
            appendLine("**要点主线**")
            points.forEach { appendLine("- $it") }
        }
        if (answers.isNotEmpty()) {
            appendLine()
            appendLine("**我的回答**")
            answers.forEach {
                appendLine("- 问：${it.question}")
                appendLine("  答：${it.answer}")
                if (it.feedback.isNotBlank()) {
                    appendLine("  点评：${it.feedback}")
                }
            }
        }
        if (outcomes.isNotEmpty()) {
            val right = outcomes.count { it.correct }
            appendLine()
            appendLine("**小测**：$right/${outcomes.size} 题答对")
            val wrong = outcomes.filter { !it.correct }
            if (wrong.isNotEmpty()) {
                appendLine()
                appendLine("**错题**")
                wrong.forEach { appendLine("- ${it.question}") }
            }
        }
        if (classmateLines.isNotEmpty()) {
            appendLine()
            appendLine("**同学发言**")
            classmateLines.forEach { (name, line) ->
                appendLine("- $name：$line")
            }
        }
        val summary = summaryText?.trim().orEmpty()
        if (summary.isNotEmpty()) {
            appendLine()
            appendLine("**老师总结**")
            appendLine()
            append(summary)
        }
    }
}

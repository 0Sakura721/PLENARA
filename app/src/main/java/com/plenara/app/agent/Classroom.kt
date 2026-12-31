package com.plenara.app.agent

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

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
                "只输出回答本身，不要加称呼前缀。" +
                "如果用板书/仿真演示更清楚，可在回答之后附一个 " +
                "plenara-actions 代码块（board/sim/setParam 等动作），" +
                "应用会当场演示；不需要演示就不要附。",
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

    // ---- Teacher action script (v0.17.0 Block B) ----

    /**
     * Protocol text for whoever builds deck/lecture prompts
     * (coordinator wires this into SystemPrompt): how a lecture
     * segment carries a plenara-actions script the stage executes —
     * spotlight, laser, whiteboard, sim + setParam, plot, ask.
     * Actions live at the end of a slide's note; the stage strips
     * them before anything is shown or spoken, and a slide without
     * the block lectures exactly as before.
     */
    fun actionsProtocolPrompt(): String = buildString {
        appendLine(
            "课堂讲授时老师可以操作舞台：在每页讲义的 note 末尾附一个 " +
                "plenara-actions 代码块（JSON 数组），应用会逐步执行；" +
                "不附则按普通讲授进行。每页 4-10 个动作，讲授与操作交替：",
        )
        appendLine("```plenara-actions")
        appendLine(
            "[{\"type\":\"spotlight\",\"element\":1}," +
                "{\"type\":\"say\",\"text\":\"先看这个定义。\"}," +
                "{\"type\":\"laser\",\"x\":0.6,\"y\":0.35}," +
                "{\"type\":\"board\",\"kind\":\"formula\"," +
                "\"text\":\"a_n=a_1+(n-1)d\",\"x\":0.06,\"y\":0.08}," +
                "{\"type\":\"board\",\"kind\":\"arrow\",\"x\":0.3," +
                "\"y\":0.3,\"x2\":0.55,\"y2\":0.3}," +
                "{\"type\":\"sim\",\"spec\":{\"title\":\"斜抛运动\"," +
                "\"kind\":\"projectile\",\"params\":[{\"name\":\"angle\"," +
                "\"label\":\"角度\",\"min\":5,\"max\":85,\"value\":45," +
                "\"step\":1,\"unit\":\"°\"}]}}," +
                "{\"type\":\"setParam\",\"name\":\"angle\",\"value\":60}," +
                "{\"type\":\"ask\",\"question\":\"角度再大一点，" +
                "射程会怎样？\"}," +
                "{\"type\":\"pause\",\"seconds\":2}," +
                "{\"type\":\"highlight\",\"element\":2}]",
        )
        appendLine("```")
        appendLine(
            "动作类型：say 讲授（text）；spotlight 聚光到第 element 个" +
                "元素（0=标题，1 起为正文段落）；laser 激光笔（x/y 为" +
                "0~1 相对坐标）；board 白板书写（kind 为 text/formula/" +
                "shape/arrow，text 为内容或图形标注，x/y 锚点，x2/y2 " +
                "为图形对角或箭头终点，shape 可加 \"shape\":\"circle\"）；" +
                "clearBoard 擦白板；sim 打开仿真（spec 同 plenara-sim）；" +
                "setParam 老师拖动仿真参数（name/value，学生能看到滑杆" +
                "移动）；closeSim 收起仿真；plot 函数图像（spec 同 " +
                "plenara-plot）；ask 向学生提问并等回答；pause 停顿" +
                "（seconds）；highlight 高亮第 element 个元素。",
        )
        append(
            "节奏：先 spotlight 再 say，板书/仿真出现后用 say 讲解，" +
                "调参前先 ask 或预告；say 每句不超过 60 字。" +
                "动作块只放在 note 末尾，不要写进 body。",
        )
    }

    /**
     * Actions scripted for one slide: parsed from its note (the
     * protocol location) and, tolerantly, from narration script
     * lines. Empty = legacy lecture flow for this slide.
     */
    fun slideActions(slide: SlideData?): List<ClassAction> {
        if (slide == null) return emptyList()
        val fromNote = ClassActionParser.extract(slide.note).actions
        if (fromNote.isNotEmpty()) return fromNote
        return slide.script.flatMap {
            ClassActionParser.extract(it.say).actions
        }
    }

    /** Slide text with any actions block removed (safe to show/speak). */
    fun cleanSlideText(text: String): String =
        ClassActionParser.extract(text).cleanText

    /**
     * A copy of [slide] whose note and narration lines have actions
     * blocks stripped, so CoursePlayer segmentation and the 板书 card
     * never speak or display raw action JSON.
     */
    fun sanitizedSlide(slide: SlideData): SlideData = slide.copy(
        note = cleanSlideText(slide.note),
        script = slide.script.map {
            it.copy(say = cleanSlideText(it.say))
        },
    )

    /**
     * Point-and-ask prompt: the learner tapped something on stage
     * (slide element / whiteboard item / sim / plot) and asked about
     * it. [contextLabel] is what they pointed at.
     */
    fun pointAskPrompt(
        teacherName: String,
        deckTitle: String,
        slide: SlideData?,
        contextLabel: String,
        question: String,
    ): String = buildString {
        appendLine(
            "你正在上一节课《$deckTitle》，你是老师「$teacherName」，" +
                "讲授口吻亲切清楚。",
        )
        appendLine("当前讲义页：")
        appendLine(slideContext(slide))
        appendLine("学生指着$contextLabel 提问：$question")
        append(
            "紧扣他指着的内容直接回答（150 字以内），" +
                "先点明他指的是什么、为什么重要，再回答问题本身。" +
                "只输出回答本身，不要加称呼前缀。",
        )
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

// ---- Classroom progress persistence (v0.19) ----

/**
 * Snapshot of an in-progress lesson, persisted in
 * `AppPreferences.classroomResumeJson` on every segment / answer
 * change and on exit, so the lesson survives process death. Cleared
 * when the summary is reached (lesson complete).
 *
 * [deckKey] identifies the deck: `deck:<id>` when the caller knows
 * the stored deck id, otherwise a content hash (see
 * [ClassroomResumeCodec.deckKey]) because [DeckData] itself carries
 * no id (decks also arrive inline from chat messages).
 */
data class ClassroomResume(
    val deckKey: String,
    val deckTitle: String = "",
    /** Index into [Classroom.plan] for this deck. */
    val segmentIndex: Int = 0,
    /** Slide (page) the segment points at; -1 outside lecture beats. */
    val slideIndex: Int = -1,
    /** [ClassroomPhase] name at save time, for plan-drift checks. */
    val phase: String = ClassroomPhase.INTRO.name,
    /** Narration step inside the lecture segment. */
    val lectureStep: Int = 0,
    /** Quiz item index inside the quiz segment. */
    val quizIndex: Int = 0,
    val answers: List<ClassroomAnswer> = emptyList(),
    val outcomes: List<ClassroomQuizOutcome> = emptyList(),
    val classmateLines: List<Pair<String, String>> = emptyList(),
    /** Accumulated in-lesson time; paused time is not counted. */
    val elapsedMs: Long = 0L,
    val updatedAt: Long = 0L,
) {
    /** True once the learner has actually moved into the lesson. */
    val hasProgress: Boolean
        get() = segmentIndex > 0 || answers.isNotEmpty() ||
            outcomes.isNotEmpty()
}

object ClassroomResumeCodec {

    private const val VERSION = 1
    private const val MAX_ANSWERS = 20
    private const val MAX_OUTCOMES = 20
    private const val MAX_ELAPSED_MS = 24L * 60 * 60 * 1000

    /**
     * Stable identity for [deck]: the stored deck id when known
     * ([deckId] > 0), else a SHA-256 over title + slide titles and
     * bodies, so the same inline deck re-opened from chat matches
     * and an edited deck (different content) does not falsely resume.
     */
    fun deckKey(deck: DeckData, deckId: Long = 0L): String {
        if (deckId > 0L) return "deck:$deckId"
        val digest = MessageDigest.getInstance("SHA-256")
        fun feed(text: String) {
            digest.update(text.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        feed(deck.title)
        feed(deck.slides.size.toString())
        deck.slides.forEach { slide ->
            feed(slide.title)
            feed(slide.body)
        }
        val hex = digest.digest()
            .joinToString("") { byte -> "%02x".format(byte) }
        return "hash:${hex.take(24)}"
    }

    /** Bounded JSON form; oversized fields are capped, never thrown. */
    fun encode(resume: ClassroomResume): String {
        val root = JSONObject()
        root.put("v", VERSION)
        root.put("deckKey", resume.deckKey.take(64))
        root.put("deckTitle", resume.deckTitle.take(120))
        root.put("segmentIndex", resume.segmentIndex.coerceAtLeast(0))
        root.put("slideIndex", resume.slideIndex)
        root.put("phase", resume.phase.take(24))
        root.put("lectureStep", resume.lectureStep.coerceAtLeast(0))
        root.put("quizIndex", resume.quizIndex.coerceAtLeast(0))
        root.put(
            "answers",
            JSONArray().apply {
                resume.answers.take(MAX_ANSWERS).forEach { answer ->
                    put(
                        JSONObject().apply {
                            put("q", answer.question.take(500))
                            put("a", answer.answer.take(1_000))
                            put("f", answer.feedback.take(500))
                        },
                    )
                }
            },
        )
        root.put(
            "outcomes",
            JSONArray().apply {
                resume.outcomes.take(MAX_OUTCOMES).forEach { outcome ->
                    put(
                        JSONObject().apply {
                            put("q", outcome.question.take(500))
                            put("correct", outcome.correct)
                            put(
                                "ratio",
                                outcome.scoreRatio.coerceIn(0.0, 1.0),
                            )
                            outcome.concept?.takeIf { it.isNotBlank() }
                                ?.let { put("concept", it.take(80)) }
                        },
                    )
                }
            },
        )
        root.put(
            "classmateLines",
            JSONArray().apply {
                resume.classmateLines
                    .take(Classroom.MAX_CLASSMATE_LINES)
                    .forEach { (name, line) ->
                        put(
                            JSONObject().apply {
                                put("name", name.take(24))
                                put("line", line.take(240))
                            },
                        )
                    }
            },
        )
        root.put(
            "elapsedMs",
            resume.elapsedMs.coerceIn(0L, MAX_ELAPSED_MS),
        )
        root.put("updatedAt", resume.updatedAt.coerceAtLeast(0L))
        return root.toString()
    }

    /**
     * Tolerant decode: blank / malformed / keyless payloads return
     * null (no resume offered), individual bad entries are skipped,
     * counts and lengths are re-capped. Never throws.
     */
    fun decode(json: String): ClassroomResume? {
        val text = json.trim()
        if (text.isEmpty()) return null
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return null
        val deckKey = root.optString("deckKey").trim().take(64)
        if (deckKey.isEmpty()) return null
        val answers = buildList {
            val array = root.optJSONArray("answers") ?: return@buildList
            for (i in 0 until minOf(array.length(), MAX_ANSWERS)) {
                val obj = array.optJSONObject(i) ?: continue
                val question = obj.optString("q").take(500)
                val answer = obj.optString("a").take(1_000)
                if (question.isBlank() && answer.isBlank()) continue
                add(
                    ClassroomAnswer(
                        question = question,
                        answer = answer,
                        feedback = obj.optString("f").take(500),
                    ),
                )
            }
        }
        val outcomes = buildList {
            val array = root.optJSONArray("outcomes") ?: return@buildList
            for (i in 0 until minOf(array.length(), MAX_OUTCOMES)) {
                val obj = array.optJSONObject(i) ?: continue
                val question = obj.optString("q").take(500)
                if (question.isBlank()) continue
                add(
                    ClassroomQuizOutcome(
                        question = question,
                        correct = obj.optBoolean("correct", false),
                        scoreRatio = obj.optDouble("ratio", 0.0)
                            .takeIf { it.isFinite() }
                            ?.coerceIn(0.0, 1.0) ?: 0.0,
                        concept = obj.optString("concept")
                            .trim().take(80).ifBlank { null },
                    ),
                )
            }
        }
        val classmateLines = buildList {
            val array = root.optJSONArray("classmateLines")
                ?: return@buildList
            val cap = minOf(array.length(), Classroom.MAX_CLASSMATE_LINES)
            for (i in 0 until cap) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim().take(24)
                val line = obj.optString("line").trim().take(240)
                if (name.isNotEmpty() && line.isNotEmpty()) {
                    add(name to line)
                }
            }
        }
        return ClassroomResume(
            deckKey = deckKey,
            deckTitle = root.optString("deckTitle").take(120),
            segmentIndex = root.optInt("segmentIndex", 0)
                .coerceAtLeast(0),
            slideIndex = root.optInt("slideIndex", -1),
            phase = root.optString("phase")
                .takeIf { name ->
                    ClassroomPhase.entries.any { it.name == name }
                } ?: ClassroomPhase.INTRO.name,
            lectureStep = root.optInt("lectureStep", 0)
                .coerceAtLeast(0),
            quizIndex = root.optInt("quizIndex", 0).coerceAtLeast(0),
            answers = answers,
            outcomes = outcomes,
            classmateLines = classmateLines,
            elapsedMs = root.optLong("elapsedMs", 0L)
                .coerceIn(0L, MAX_ELAPSED_MS),
            updatedAt = root.optLong("updatedAt", 0L)
                .coerceAtLeast(0L),
        )
    }

    /**
     * Segment to restore into [plan], or null when the snapshot does
     * not belong to this plan shape. Exact index wins when its phase
     * still matches; otherwise the first segment with the saved
     * phase + slide is used (plan rebuilt after a deck edit); a
     * snapshot past the end clamps to the summary segment.
     */
    fun resumeSegmentIndex(
        resume: ClassroomResume,
        plan: List<ClassroomSegment>,
    ): Int? {
        if (plan.isEmpty()) return null
        val phase = ClassroomPhase.entries
            .firstOrNull { it.name == resume.phase } ?: return null
        val exact = plan.getOrNull(resume.segmentIndex)
        if (exact != null && exact.phase == phase) {
            return resume.segmentIndex
        }
        val byPhaseSlide = plan.indexOfFirst {
            it.phase == phase && it.slideIndex == resume.slideIndex
        }
        if (byPhaseSlide >= 0) return byPhaseSlide
        val byPhase = plan.indexOfFirst { it.phase == phase }
        if (byPhase >= 0) return byPhase
        return if (resume.segmentIndex >= plan.size) {
            plan.lastIndex
        } else {
            null
        }
    }
}

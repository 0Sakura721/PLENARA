package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v0.18 动态页核心逻辑：模型 JSON 解析容错、标题/主题去重、
 * 口味汇总、本地兜底卡与动作提示词。org.json 需要真实现，
 * 故走 Robolectric（与 WeeklyReportTest 同例）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FeedTest {

    // ---- 解析 ----

    @Test
    fun parseCardsReadsCardsObject() {
        val raw = """
            {"cards":[
              {"type":"daily_quiz","title":"判别式符号","body":"b 的平方减 4ac 的符号决定什么？",
               "topic":"判别式","why":"最近错过","action":"出题考我"},
              {"type":"冷知识","title":"抛物线与卫星","body":"卫星轨道是圆锥曲线。",
               "topic":"圆锥曲线","why":"探索","action":"讲讲"}
            ]}
        """.trimIndent()
        val cards = FeedCards.parseCards(raw)
        assertEquals(2, cards.size)
        assertEquals(FeedCardTypes.DAILY_QUIZ, cards[0].type)
        assertEquals("判别式", cards[0].topic)
        // 中文类型名归一到 id。
        assertEquals(FeedCardTypes.TRIVIA, cards[1].type)
        assertEquals(FeedCards.SOURCE_MODEL, cards[0].source)
    }

    @Test
    fun parseCardsToleratesFencesProseAndAliases() {
        val raw = """
            好的，这是今天的动态：
            ```json
            [{"kind":"experiment","headline":"单摆周期","content":"摆长越长周期越大。",
              "concept":"单摆","reason":"物理在学","prompt":"给我实验"}]
            ```
            希望对你有帮助！
        """.trimIndent()
        val cards = FeedCards.parseCards(raw)
        assertEquals(1, cards.size)
        assertEquals(FeedCardTypes.EXPERIMENT, cards[0].type)
        assertEquals("单摆周期", cards[0].title)
        assertEquals("单摆", cards[0].topic)
        assertEquals("给我实验", cards[0].actionPrompt)
    }

    @Test
    fun parseCardsDropsBlankAndUnknownTypeBecomesConcept() {
        val raw = """
            {"cards":[
              {"type":"mystery","title":"有标题","body":"有正文"},
              {"type":"concept","title":"","body":"没标题"},
              {"type":"concept","title":"没正文","body":""},
              {"type":"concept","title":"null","body":"x"}
            ]}
        """.trimIndent()
        val cards = FeedCards.parseCards(raw)
        // 空标题/空正文/"null" 字面量都丢弃，只剩第一张。
        assertEquals(1, cards.size)
        assertEquals(FeedCardTypes.CONCEPT, cards[0].type)
    }

    @Test
    fun parseCardsReturnsEmptyForGarbage() {
        assertTrue(FeedCards.parseCards("").isEmpty())
        assertTrue(FeedCards.parseCards("今天没有卡片，抱歉。").isEmpty())
        assertTrue(FeedCards.parseCards("{not json").isEmpty())
        assertTrue(FeedCards.parseCards("""{"cards":"nope"}""").isEmpty())
    }

    // ---- 去重 ----

    private fun draft(
        title: String,
        type: String = FeedCardTypes.CONCEPT,
        topic: String = "",
    ) = FeedCardDraft(type = type, title = title, body = "正文", topic = topic)

    @Test
    fun dedupeDropsPastTitlesIgnoringPunctuation() {
        val out = FeedCards.dedupe(
            drafts = listOf(
                draft("判别式小讲！"),
                draft("韦达定理小讲"),
            ),
            pastTitles = listOf("判别式小讲"),
        )
        assertEquals(listOf("韦达定理小讲"), out.map { it.title })
    }

    @Test
    fun dedupeDropsContainedTitlesAndSameTopicType() {
        val out = FeedCards.dedupe(
            drafts = listOf(
                // 与历史标题互为包含（换个后缀重推）。
                draft("二次函数判别式详解"),
                // 同主题同类型已推过，换标题也不算新卡。
                draft("再看单摆", FeedCardTypes.EXPERIMENT, "单摆"),
                // 同主题不同类型可以推。
                draft("单摆一题", FeedCardTypes.DAILY_QUIZ, "单摆"),
                // 批内重复标题。
                draft("单摆一题", FeedCardTypes.TRIVIA, "摆"),
            ),
            pastTitles = listOf("二次函数判别式"),
            pastTopicTypes = listOf("单摆" to FeedCardTypes.EXPERIMENT),
        )
        assertEquals(listOf("单摆一题"), out.map { it.title })
    }

    @Test
    fun dedupeCapsCount() {
        val drafts = (1..10).map { draft("卡片$it", topic = "主题$it") }
        assertEquals(6, FeedCards.dedupe(drafts, emptyList()).size)
        assertEquals(3, FeedCards.dedupe(drafts, emptyList(), cap = 3).size)
    }

    // ---- 口味 ----

    @Test
    fun tasteSummaryEmptyWithoutSignals() {
        assertEquals("", FeedCards.tasteSummary(emptyList()))
        assertEquals(
            "",
            FeedCards.tasteSummary(
                listOf(FeedTasteSignal(type = FeedCardTypes.CONCEPT)),
            ),
        )
    }

    @Test
    fun tasteSummaryCountsLovedDiscussedDeleted() {
        val summary = FeedCards.tasteSummary(
            listOf(
                FeedTasteSignal(
                    FeedCardTypes.EXPERIMENT, "单摆", loved = true,
                ),
                FeedTasteSignal(
                    FeedCardTypes.EXPERIMENT, "弹簧", loved = true,
                ),
                FeedTasteSignal(
                    FeedCardTypes.DAILY_QUIZ, "判别式", discussed = true,
                ),
                FeedTasteSignal(
                    FeedCardTypes.TRIVIA, "冷知识甲", deleted = true,
                ),
            ),
        )
        assertTrue(summary.contains("实验推荐×2"))
        assertTrue(summary.contains("单摆"))
        assertTrue(summary.contains("今日一题×1"))
        assertTrue(summary.contains("冷知识×1"))
        assertTrue(summary.contains("少推"))
    }

    // ---- 本地兜底 ----

    @Test
    fun fallbackCardsUseRealLocalDataAndLabelLocal() {
        val cards = FeedCards.fallbackCards(
            FeedFallbackInput(
                dueCards = listOf("判别式大于零说明什么？" to "判别式"),
                dueConcepts = listOf("韦达定理"),
                openWrong = listOf("x²-5x+6=0 的根是？" to "因式分解"),
                weakestConcepts = listOf("二次函数图像" to 0.32),
                dueTotal = 3,
            ),
        )
        assertEquals(4, cards.size)
        assertTrue(cards.all { it.source == FeedCards.SOURCE_LOCAL })
        assertEquals(FeedCardTypes.REVIEW, cards[0].type)
        assertTrue(cards[0].title.contains("3"))
        assertEquals(FeedCardTypes.WRONG_VARIANT, cards[1].type)
        assertTrue(cards[1].body.contains("x²-5x+6=0"))
        assertEquals(FeedCardTypes.DAILY_QUIZ, cards[2].type)
        assertEquals(FeedCardTypes.CONCEPT, cards[3].type)
        assertTrue(cards[3].body.contains("32%"))
    }

    @Test
    fun fallbackCardsEmptyWithoutDataAndDedupedAgainstPast() {
        assertTrue(
            FeedCards.fallbackCards(FeedFallbackInput()).isEmpty(),
        )
        val input = FeedFallbackInput(
            openWrong = listOf("题干" to "判别式"),
        )
        val first = FeedCards.fallbackCards(input)
        assertEquals(1, first.size)
        // 同一张本地卡推过后不再重复生成（不凑数）。
        val second = FeedCards.fallbackCards(
            input,
            pastTitles = first.map { it.title },
        )
        assertTrue(second.isEmpty())
    }

    // ---- 提示词 / 动作 ----

    @Test
    fun generationPromptCarriesBriefDataTasteAndPastTitles() {
        val prompt = FeedCards.buildGenerationPrompt(
            FeedContext(
                brief = "多推物理实验",
                goalLines = listOf("期末数学 90 分，每天 30 分钟"),
                wrongLines = listOf("[判别式] 符号判断错"),
                taste = "喜欢过的类型：实验推荐×2。",
                pastTitles = listOf("判别式小讲"),
            ),
        )
        assertTrue(prompt.contains("多推物理实验"))
        assertTrue(prompt.contains("期末数学 90 分"))
        assertTrue(prompt.contains("符号判断错"))
        assertTrue(prompt.contains("实验推荐×2"))
        assertTrue(prompt.contains("不要重复"))
        assertTrue(prompt.contains("\"cards\""))
        // brief 为空时用默认方针。
        val defaulted = FeedCards.buildGenerationPrompt(FeedContext())
        assertTrue(defaulted.contains(FeedCards.DEFAULT_BRIEF.take(20)))
    }

    @Test
    fun startPromptEnsuresQuizAndSimBlocks() {
        val quiz = FeedCards.startPrompt(
            FeedCardDraft(
                type = FeedCardTypes.DAILY_QUIZ,
                title = "一题",
                body = "正文",
                actionPrompt = "考我判别式",
            ),
        )
        assertTrue(quiz.contains("plenara-quiz"))
        val sim = FeedCards.startPrompt(
            FeedCardDraft(
                type = FeedCardTypes.EXPERIMENT,
                title = "单摆",
                body = "正文",
                topic = "单摆",
            ),
        )
        assertTrue(sim.contains("plenara-sim"))
        assertTrue(sim.contains("单摆"))
        // 已带块格式的 action 不重复追加。
        val ready = FeedCards.startPrompt(
            FeedCardDraft(
                type = FeedCardTypes.DAILY_QUIZ,
                title = "一题",
                body = "正文",
                actionPrompt = "用 plenara-quiz 块考我",
            ),
        )
        assertEquals("用 plenara-quiz 块考我", ready)
    }

    @Test
    fun discussPromptCarriesCardAndLeavesQuestionSlot() {
        val text = FeedCards.discussPrompt(
            FeedCardDraft(
                type = FeedCardTypes.CONCEPT,
                title = "判别式小讲",
                body = "符号决定根的个数。",
            ),
        )
        assertTrue(text.contains("判别式小讲"))
        assertTrue(text.contains("符号决定根的个数"))
        assertTrue(text.endsWith("我的问题："))
    }

    @Test
    fun stalenessRules() {
        val now = 100L * 60 * 60 * 1000
        assertTrue(FeedCards.isStale(0L, now, hasCards = true))
        assertTrue(FeedCards.isStale(now, now, hasCards = false))
        assertFalse(FeedCards.isStale(now - 1000L, now, hasCards = true))
        assertTrue(
            FeedCards.isStale(
                now - FeedCards.STALE_MS, now, hasCards = true,
            ),
        )
    }
}

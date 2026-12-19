package com.plenara.app

import com.plenara.app.agent.WeeklyInput
import com.plenara.app.agent.WeeklyReports
import com.plenara.app.agent.WeeklyStats
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.ConceptEvidenceEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.WrongStates
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * WeeklyReports 聚合/周界/报告文本（纯 JVM）。
 * statsToJson/statsFromJson 的有效 JSON 路径走 org.json stub，只测畸形返回 null。
 * 日期用本地 Calendar 构造，与实现同为本地时区口径，时区无关。
 * 2026-12-14 周一、12-16 周三、12-20 周日。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeeklyReportTest {

    private fun local(day: Int, hour: Int = 12, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun stats(
        messageCount: Int = 0,
        quizTotal: Int = 0,
        quizCorrect: Int = 0,
        reviewCount: Int = 0,
        activeDays: Int = 0,
        conqueredCount: Int = 0,
        wrongPending: Int = 0,
    ) = WeeklyStats(
        weekStartKey = "2026-12-14",
        weekEndKey = "2026-12-20",
        activeDays = activeDays,
        studyMinutesApprox = 30,
        messageCount = messageCount,
        quizTotal = quizTotal,
        quizCorrect = quizCorrect,
        reviewCount = reviewCount,
        newConcepts = emptyList(),
        conqueredCount = conqueredCount,
        wrongPending = wrongPending,
        forgettingRisks = emptyList(),
    )

    @Test
    fun weekStart_mondayBasedForWeekdaySundayAndMonday() {
        assertEquals(local(14, 0), WeeklyReports.weekStartMillis(local(16, 23)))
        assertEquals(local(14, 0), WeeklyReports.weekStartMillis(local(20, 1)))
        assertEquals(local(14, 0), WeeklyReports.weekStartMillis(local(14, 15)))
        assertEquals("2026-12-14", WeeklyReports.weekStartKey(local(18)))
        assertEquals("2026-12-20", WeeklyReports.dateKey(local(20)))
        assertTrue(WeeklyReports.isMonday(local(14)))
        assertFalse(WeeklyReports.isMonday(local(15)))
    }

    @Test
    fun reportRange_mondayLooksAtPreviousWeek() {
        // 周一提示看刚结束的上一周 [12-07, 12-14)。
        assertEquals(local(7, 0) to local(14, 0), WeeklyReports.reportRange(local(14, 9)))
        // 周三看本周 [12-14, 12-21)。
        assertEquals(local(14, 0) to local(21, 0), WeeklyReports.reportRange(local(16)))
        assertEquals(local(21, 0), WeeklyReports.addDays(local(14, 0), 7))
        assertEquals(local(7, 0), WeeklyReports.addDays(local(14, 0), -7))
    }

    @Test
    fun shouldHintMonday_oncePerWeekAndOnlyWhenEnabled() {
        assertTrue(WeeklyReports.shouldHintMonday(local(14), enabled = true, lastHintWeekStartKey = null))
        assertTrue(
            WeeklyReports.shouldHintMonday(local(14), enabled = true, lastHintWeekStartKey = "2026-12-07"),
        )
        assertFalse(
            WeeklyReports.shouldHintMonday(local(14), enabled = true, lastHintWeekStartKey = "2026-12-14"),
        )
        assertFalse(WeeklyReports.shouldHintMonday(local(14), enabled = false, lastHintWeekStartKey = null))
        assertFalse(WeeklyReports.shouldHintMonday(local(16), enabled = true, lastHintWeekStartKey = null))
        assertTrue(WeeklyReports.mondayHintText().contains("周报"))
    }

    @Test
    fun approxStudyMinutes_segmentsGapsAndCap() {
        val min = 60_000L
        assertEquals(0, WeeklyReports.approxStudyMinutes(emptyList()))
        assertEquals(2, WeeklyReports.approxStudyMinutes(listOf(0L)))
        // 同段：跨度 5 分钟 + 2。
        assertEquals(7, WeeklyReports.approxStudyMinutes(listOf(0L, 5 * min)))
        // 间隔恰 10 分钟仍同段：跨度 20 + 2。
        assertEquals(22, WeeklyReports.approxStudyMinutes(listOf(0L, 10 * min, 20 * min)))
        // 间隔 >10 分钟断段：两段各 2 分钟。
        assertEquals(4, WeeklyReports.approxStudyMinutes(listOf(0L, 20 * min)))
        // 长段封顶 90：每 10 分钟一条、跨度 200 分钟。
        val dense = (0..20).map { it * 10 * min }
        assertEquals(90, WeeklyReports.approxStudyMinutes(dense))
    }

    @Test
    fun aggregate_countsOnlyCurrentWeek() {
        val now = local(16) // 周三
        val input = WeeklyInput(
            messageTimestamps = listOf(
                local(14, 10), local(14, 11), local(15, 9),
                local(13, 10), // 上周日，排除
                local(21, 0), // 下周一零点，区间右开排除
            ),
            quizAttempts = listOf(
                QuizAttemptEntity(1, 0, correct = true, createdAt = local(14)),
                QuizAttemptEntity(2, 1, correct = false, createdAt = local(15)),
                QuizAttemptEntity(3, 0, correct = true, createdAt = local(13)),
            ),
            flashcards = listOf(
                FlashcardEntity(front = "f", back = "b", createdAt = local(1), nextReviewAt = local(20), lastReviewedAt = local(15)),
                FlashcardEntity(front = "f", back = "b", createdAt = local(1), nextReviewAt = local(20), lastReviewedAt = local(10)),
            ),
            concepts = listOf(
                ConceptEntity(name = "B概念", mastery = 0.5, createdAt = local(14)),
                ConceptEntity(name = "A概念", mastery = 0.2, createdAt = local(15)),
                ConceptEntity(name = "旧概念", mastery = 0.9, createdAt = local(1)),
            ),
            wrongAnswers = listOf(
                WrongAnswerEntity(question = "q1", optionsJson = "[]", selectedIndex = 0, answerIndex = 1, createdAt = local(14)),
                WrongAnswerEntity(
                    question = "q2", optionsJson = "[]", selectedIndex = 0, answerIndex = 1,
                    createdAt = local(10), mastered = true,
                    state = WrongStates.CONQUERED, conqueredAt = local(15),
                ),
            ),
            streakDays = 3,
            xpGained = 120,
        )
        val result = WeeklyReports.aggregate(input, now)
        assertEquals("2026-12-14", result.weekStartKey)
        assertEquals("2026-12-20", result.weekEndKey)
        assertEquals(3, result.messageCount)
        assertEquals(2, result.activeDays)
        assertEquals(2, result.quizTotal)
        assertEquals(1, result.quizCorrect)
        assertEquals(0.5, result.quizAccuracy!!, 1e-9)
        // 无证据时复习数退化为本周复习过的闪卡数。
        assertEquals(1, result.reviewCount)
        // 新概念按掌握度升序。
        assertEquals(listOf("A概念", "B概念"), result.newConcepts)
        assertEquals(1, result.conqueredCount)
        assertEquals(1, result.wrongPending)
        assertEquals(3, result.streakDays)
        assertEquals(120, result.xpGained)
    }

    @Test
    fun aggregate_mondayCoversPreviousWeekAndEvidenceWinsForReviews() {
        val monday = local(14, 9)
        val input = WeeklyInput(
            messageTimestamps = listOf(local(10), local(13), local(14, 8)),
            flashcards = listOf(
                FlashcardEntity(front = "f", back = "b", createdAt = local(1), nextReviewAt = local(20), lastReviewedAt = local(11)),
            ),
            evidence = listOf(
                ConceptEvidenceEntity(concept = "a", evidence = "e", confidence = 1.0, masteryAfter = 0.5, createdAt = local(11), kind = "review"),
                ConceptEvidenceEntity(concept = "b", evidence = "e", confidence = 1.0, masteryAfter = 0.5, createdAt = local(12), kind = "review"),
                ConceptEvidenceEntity(concept = "c", evidence = "e", confidence = 1.0, masteryAfter = 0.5, createdAt = local(12), kind = "quiz"),
            ),
        )
        val result = WeeklyReports.aggregate(input, monday)
        assertEquals("2026-12-07", result.weekStartKey)
        assertEquals("2026-12-13", result.weekEndKey)
        // 周一当天的消息不计入上周。
        assertEquals(2, result.messageCount)
        // 有证据时复习数按 kind=review 计，不再用闪卡近似。
        assertEquals(2, result.reviewCount)
        assertNull(result.quizAccuracy)
    }

    @Test
    fun forgettingRisks_filtersSortsAndMarksOverdue() {
        val now = local(16)
        val day = 86_400_000L
        val concepts = listOf(
            // 30 天前学、掌握 0.5：保留率 exp(-30/13.5)≈0.108，风险最高。
            ConceptEntity(name = "久未复习", mastery = 0.5, lastReviewedAt = now - 30 * day),
            // 昨天学、掌握 0.9 但复习已到期：保留率高仍因 overdue 入选。
            ConceptEntity(name = "到期未复", mastery = 0.9, lastReviewedAt = now - day, nextReviewAt = now - 1),
            // 昨天学、未到期：保留率 ≥0.65，不入选。
            ConceptEntity(name = "刚学完", mastery = 0.9, lastReviewedAt = now - day, nextReviewAt = now + day),
            // 掌握度太低（还没真正学过）：不入选。
            ConceptEntity(name = "没学过", mastery = 0.1, lastReviewedAt = now - 60 * day),
            // 无任何学习时间：不入选。
            ConceptEntity(name = "无时间", mastery = 0.8),
        )
        val risks = WeeklyReports.forgettingRisks(concepts, now)
        assertEquals(listOf("久未复习", "到期未复"), risks.map { it.concept })
        assertEquals(30, risks[0].daysSinceLearned)
        assertTrue(risks[0].retention in 0.10..0.12)
        assertFalse(risks[0].overdue)
        assertTrue(risks[1].overdue)
        assertEquals(1, WeeklyReports.forgettingRisks(concepts, now, limit = 1).size)
        assertTrue(WeeklyReports.forgettingRisks(emptyList(), now).isEmpty())
    }

    @Test
    fun buildReport_headlinesAndBody() {
        val empty = WeeklyReports.buildReport(stats())
        assertEquals("这周还没留下学习痕迹", empty.headline)
        assertTrue(empty.bodyMarkdown.contains("# 学习周报（2026-12-14 至 2026-12-20）"))
        assertTrue(empty.bodyMarkdown.contains("本周没有答题记录"))

        val conquered = WeeklyReports.buildReport(stats(messageCount = 5, conqueredCount = 3))
        assertTrue(conquered.headline.contains("攻克 3 道错题"))

        val accurate = WeeklyReports.buildReport(
            stats(messageCount = 5, quizTotal = 10, quizCorrect = 9, activeDays = 6),
        )
        assertTrue(accurate.headline.contains("正确率 90%"))
        assertTrue(accurate.bodyMarkdown.contains("答题 9/10（正确率 90%）"))

        val steady = WeeklyReports.buildReport(stats(messageCount = 5, activeDays = 5))
        assertTrue(steady.headline.contains("活跃 5 天"))
    }

    @Test
    fun buildReport_suggestionsAndShareText() {
        val report = WeeklyReports.buildReport(
            stats(messageCount = 4, quizTotal = 4, quizCorrect = 1, wrongPending = 2, activeDays = 1),
            modelComment = "  继续加油  ",
        )
        assertTrue(report.suggestions.any { it.contains("错题本还有 2 道") })
        assertTrue(report.suggestions.any { it.contains("正确率偏低") })
        assertTrue(report.suggestions.size <= 4)
        val share = report.shareText()
        assertTrue(share.contains("## 导师点评"))
        assertTrue(share.contains("继续加油"))
        assertTrue(share.endsWith("—— PLENARA 学习周报"))
        // 无点评时不出现点评段。
        assertFalse(WeeklyReports.buildReport(stats(messageCount = 1)).shareText().contains("导师点评"))
        // 模型点评提示词带上关键数据且声明不编造。
        val prompt = WeeklyReports.modelCommentPrompt(stats(messageCount = 4, quizTotal = 4, quizCorrect = 1))
        assertTrue(prompt.contains("不要编造"))
        assertTrue(prompt.contains("答题 1/4"))
    }

    @Test
    fun statsFromJson_malformedReturnsNull() {
        assertNull(WeeklyReports.statsFromJson(""))
        assertNull(WeeklyReports.statsFromJson("不是 JSON"))
        assertNull(WeeklyReports.statsFromJson("{坏掉"))
    }
}

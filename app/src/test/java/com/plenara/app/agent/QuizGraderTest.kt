package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QuizGrader 纯 JVM 判定：多选部分分、填空容错、简答结果组装。
 * 解析层（org.json）在 BlockParserTest 里测。
 */
class QuizGraderTest {

    private fun multiple(maxScore: Double = 2.0) = QuizData(
        question = "哪些是质数？",
        options = listOf("2", "4", "5", "9"),
        answerIndex = 0,
        explanation = "2 和 5 是质数",
        concept = "质数",
        type = QuizType.MULTIPLE,
        answerIndices = listOf(0, 2),
        maxScore = maxScore,
    )

    private fun fill() = QuizData(
        question = "水的化学式是____",
        options = emptyList(),
        answerIndex = -1,
        explanation = "",
        concept = "化学式",
        type = QuizType.FILL,
        acceptedAnswers = listOf("H2O", "H₂O"),
    )

    private fun short() = QuizData(
        question = "为什么天空是蓝色的？",
        options = emptyList(),
        answerIndex = -1,
        explanation = "",
        concept = "瑞利散射",
        type = QuizType.SHORT,
        referenceAnswer = "空气分子散射短波蓝光更强",
        rubric = "提到散射与波长关系",
        maxScore = 10.0,
    )

    // ---- 多选 ----

    @Test
    fun multipleExactSetIsFullScore() {
        val result = QuizGrader.gradeMultiple(multiple(), setOf(2, 0))
        assertTrue(result.correct)
        assertEquals(2.0, result.score, 1e-9)
        assertEquals(1.0, result.scoreRatio, 1e-9)
        assertEquals(listOf(0, 2), result.selectedIndices)
        assertEquals(QuizType.MULTIPLE, result.type)
        assertEquals("质数", result.concept)
    }

    @Test
    fun multipleSubsetGetsPartialScoreButNotCorrect() {
        val result = QuizGrader.gradeMultiple(multiple(), setOf(0))
        assertFalse(result.correct)
        assertEquals(1.0, result.score, 1e-9)
        assertEquals(0.5, result.scoreRatio, 1e-9)
    }

    @Test
    fun multipleWrongPickDeductsAndFloorsAtZero() {
        // 选对 1 个、选错 1 个 -> 0 分
        val mixed = QuizGrader.gradeMultiple(multiple(), setOf(0, 1))
        assertFalse(mixed.correct)
        assertEquals(0.0, mixed.score, 1e-9)
        // 全选：(2-2)/2 = 0 分，不蒙混过关
        val all = QuizGrader.gradeMultiple(multiple(), setOf(0, 1, 2, 3))
        assertFalse(all.correct)
        assertEquals(0.0, all.score, 1e-9)
        // 只选错的：钳制到 0，不出现负分
        val wrongOnly = QuizGrader.gradeMultiple(multiple(), setOf(1, 3))
        assertEquals(0.0, wrongOnly.score, 1e-9)
        // 空选 0 分
        assertEquals(
            0.0,
            QuizGrader.gradeMultiple(multiple(), emptySet()).score,
            1e-9,
        )
    }

    @Test
    fun singleLegacyConstructionStillGrades() {
        // 旧构造点只填 answerIndex，effectiveAnswerIndices 自动回退。
        val quiz = QuizData("1+1=?", listOf("1", "2"), 1, "", null)
        assertEquals(QuizType.SINGLE, quiz.type)
        assertEquals(setOf(1), quiz.effectiveAnswerIndices.toSet())
        assertEquals("B", quiz.canonicalAnswer)
        assertTrue(QuizGrader.gradeSingle(quiz, 1).correct)
        assertFalse(QuizGrader.gradeSingle(quiz, 0).correct)
        assertEquals(1.0, QuizGrader.gradeSingle(quiz, 1).score, 1e-9)
    }

    // ---- 填空容错 ----

    @Test
    fun fillToleratesCaseSpacesAndSynonyms() {
        val quiz = fill()
        assertTrue(QuizGrader.isFillCorrect(quiz, "H2O"))
        assertTrue(QuizGrader.isFillCorrect(quiz, " h2o "))
        assertTrue(QuizGrader.isFillCorrect(quiz, "H 2 O"))
        assertTrue(QuizGrader.isFillCorrect(quiz, "Ｈ２Ｏ"))
        assertTrue(QuizGrader.isFillCorrect(quiz, "H₂O。"))
        assertFalse(QuizGrader.isFillCorrect(quiz, "HO2"))
        assertFalse(QuizGrader.isFillCorrect(quiz, ""))
        assertFalse(QuizGrader.isFillCorrect(quiz, "   "))
    }

    @Test
    fun fillNormalizeStripsQuotesAndTrailingPunctuation() {
        assertEquals("光合作用", QuizGrader.normalizeFillAnswer("《光合作用》。"))
        assertEquals("hello", QuizGrader.normalizeFillAnswer(" “Hello” "))
        assertEquals("ab", QuizGrader.normalizeFillAnswer("a　b"))
        // 内部标点保留，避免误判
        assertEquals("1,000", QuizGrader.normalizeFillAnswer("1,000"))
    }

    @Test
    fun fillNumericEquivalence() {
        val quiz = QuizData(
            question = "1/2 = ____",
            options = emptyList(),
            answerIndex = -1,
            explanation = "",
            concept = null,
            type = QuizType.FILL,
            acceptedAnswers = listOf("0.5"),
        )
        assertTrue(QuizGrader.isFillCorrect(quiz, "0.50"))
        assertTrue(QuizGrader.isFillCorrect(quiz, ".5"))
        assertFalse(QuizGrader.isFillCorrect(quiz, "0.51"))
    }

    @Test
    fun fillResultCarriesTextAnswer() {
        val result = QuizGrader.gradeFill(fill(), " h2o ")
        assertTrue(result.correct)
        assertEquals("h2o", result.textAnswer)
        assertEquals(QuizGradeSource.LOCAL, result.source)
        assertTrue(result.selectedIndices.isEmpty())
    }

    // ---- 简答 ----

    @Test
    fun shortAiGradeScalesByMaxScore() {
        val result = QuizGrader.shortResult(
            short(),
            "蓝光波长短，被散射得多",
            ShortAnswerGrade(
                scoreRatio = 0.8,
                feedback = "要点齐了",
                missingPoints = listOf("没提空气分子"),
            ),
        )
        assertTrue(result.correct)
        assertEquals(8.0, result.score, 1e-9)
        assertEquals(10.0, result.maxScore, 1e-9)
        assertEquals(0.8, result.scoreRatio, 1e-9)
        assertEquals("要点齐了", result.feedback)
        assertEquals(listOf("没提空气分子"), result.missingPoints)
        assertEquals(QuizGradeSource.AI, result.source)
        assertEquals("蓝光波长短，被散射得多", result.textAnswer)
    }

    @Test
    fun shortGradeCorrectDefaultsFromRatio() {
        assertTrue(ShortAnswerGrade(scoreRatio = 0.6).correct)
        assertFalse(ShortAnswerGrade(scoreRatio = 0.59).correct)
        // 显式 correct 优先于推导
        assertFalse(ShortAnswerGrade(scoreRatio = 0.9, correct = false).correct)
    }

    @Test
    fun shortSelfGradeLevels() {
        val quiz = short()
        val full = QuizGrader.shortSelfResult(quiz, "答", 1.0)
        assertTrue(full.correct)
        assertEquals(10.0, full.score, 1e-9)
        assertEquals(QuizGradeSource.SELF, full.source)

        val partial = QuizGrader.shortSelfResult(quiz, "答", 0.5)
        assertFalse(partial.correct)
        assertEquals(5.0, partial.score, 1e-9)

        val none = QuizGrader.shortSelfResult(quiz, "答", 0.0)
        assertFalse(none.correct)
        assertEquals(0.0, none.score, 1e-9)

        // 越界 ratio 钳制
        assertEquals(
            1.0,
            QuizGrader.shortSelfResult(quiz, "答", 2.0).scoreRatio,
            1e-9,
        )
    }

    @Test
    fun canonicalAnswerPerType() {
        assertEquals("AC", multiple().canonicalAnswer)
        assertEquals("H2O", fill().canonicalAnswer)
        assertEquals("空气分子散射短波蓝光更强", short().canonicalAnswer)
    }
}

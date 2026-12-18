package com.plenara.app

import com.plenara.app.agent.ConceptVerdict
import com.plenara.app.agent.DiagnosisEngine
import com.plenara.app.agent.DiagnosisModes
import com.plenara.app.agent.DiagnosisPlan
import com.plenara.app.agent.DiagnosisQuestion
import com.plenara.app.agent.QuizData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DiagnosisEngine 的纯 JVM 部分：判定/证据/提示词。
 * parsePlan/parseVariant 的有效 JSON 路径内部走 org.json（BlockParser），
 * 在 JVM 单测里是 android stub，故只断言畸形输入返回 null/空（真机亦然）。
 */
class DiagnosisTest {

    private fun question(concept: String, difficulty: Int, answerIndex: Int) =
        DiagnosisQuestion(
            quiz = QuizData(
                question = "题-$concept-$difficulty",
                options = listOf("A", "B", "C", "D"),
                answerIndex = answerIndex,
                explanation = "解析",
                concept = concept,
            ),
            concept = concept,
            difficulty = difficulty,
        )

    @Test
    fun modes_labelAndAutoDiagnose() {
        assertEquals("总是先测", DiagnosisModes.label(DiagnosisModes.ALWAYS))
        assertEquals("关闭", DiagnosisModes.label(DiagnosisModes.OFF))
        assertEquals("手动触发", DiagnosisModes.label(DiagnosisModes.MANUAL))
        // 未知取值按手动触发兜底，且不自动打断。
        assertEquals("手动触发", DiagnosisModes.label("whatever"))
        assertTrue(DiagnosisModes.shouldAutoDiagnose(DiagnosisModes.ALWAYS, isNewTopic = true))
        assertFalse(DiagnosisModes.shouldAutoDiagnose(DiagnosisModes.ALWAYS, isNewTopic = false))
        assertFalse(DiagnosisModes.shouldAutoDiagnose(DiagnosisModes.MANUAL, isNewTopic = true))
        assertFalse(DiagnosisModes.shouldAutoDiagnose(DiagnosisModes.OFF, isNewTopic = true))
    }

    @Test
    fun difficultyLabel_clampsOutOfRange() {
        assertEquals("基础", question("c", 1, 0).difficultyLabel)
        assertEquals("核心", question("c", 2, 0).difficultyLabel)
        assertEquals("进阶", question("c", 3, 0).difficultyLabel)
        assertEquals("基础", question("c", 0, 0).difficultyLabel)
        assertEquals("进阶", question("c", 99, 0).difficultyLabel)
    }

    @Test
    fun buildPrompt_clampsCountAndDedupesKnownConcepts() {
        val many = DiagnosisEngine.buildPrompt("  分数  ", targetCount = 100)
        assertTrue(many.contains("主题「分数」"))
        assertTrue(many.contains("共 8 道"))
        val few = DiagnosisEngine.buildPrompt("分数", targetCount = 1)
        assertTrue(few.contains("共 5 道"))
        val known = DiagnosisEngine.buildPrompt(
            "分数",
            knownConcepts = listOf("通分", " ", "通分", "约分"),
        )
        assertTrue(known.contains("通分、约分"))
        assertFalse(DiagnosisEngine.buildPrompt("分数").contains("已接触过"))
    }

    @Test
    fun parse_malformedInputReturnsNullOrEmpty() {
        assertNull(DiagnosisEngine.parsePlan("", "分数"))
        assertNull(DiagnosisEngine.parsePlan("模型没有出题，只是闲聊", "分数"))
        assertNull(DiagnosisEngine.parsePlan("{坏掉的 JSON", ""))
        assertNull(DiagnosisEngine.parseVariant("不是 JSON", "分数"))
        assertNull(DiagnosisEngine.parseVariant("", null))
        assertTrue(DiagnosisEngine.parseVariantList("").isEmpty())
        assertTrue(DiagnosisEngine.parseVariantList("{坏掉").isEmpty())
        assertTrue(DiagnosisEngine.parseVariantList("[]").isEmpty())
    }

    @Test
    fun evaluate_masteredGapAndPathOrder() {
        val plan = DiagnosisPlan(
            topic = "方程",
            questions = listOf(
                question("分数", 1, 0),
                question("分数", 2, 1),
                question("移项", 2, 0),
                question("几何", 1, 0),
            ),
        )
        // 分数全对（含核心题）=已掌握；移项答错、几何未答 = 空白。
        val result = DiagnosisEngine.evaluate(plan, listOf(0, 1, 2, null))
        assertEquals(2, result.correctCount)
        assertEquals(4, result.totalCount)
        assertEquals(listOf("分数"), result.masteredConcepts)
        assertEquals(listOf("移项", "几何"), result.gapConcepts)
        assertTrue(result.shakyConcepts.isEmpty())
        val mastered = result.concepts.first { it.concept == "分数" }
        assertEquals(ConceptVerdict.MASTERED, mastered.verdict)
        assertEquals(0.88, mastered.masteryEstimate, 1e-9)
        assertEquals(0.12, result.concepts.first { it.concept == "移项" }.masteryEstimate, 1e-9)
        // 路径先补空白、已掌握最后跳过。
        assertEquals(listOf("移项", "几何", "分数"), result.path.map { it.concept })
        assertEquals("从零学", result.path[0].action)
        assertEquals("跳过", result.path[2].action)
        assertTrue(result.summary.contains("答对 2/4"))
    }

    @Test
    fun evaluate_singleBasicCorrectIsShakyNotMastered() {
        val plan = DiagnosisPlan("t", listOf(question("分数", 1, 0)))
        val result = DiagnosisEngine.evaluate(plan, listOf(0))
        assertEquals(ConceptVerdict.SHAKY, result.concepts.single().verdict)
        // ratio=1 -> 0.25+0.5=0.75（钳制上界）。
        assertEquals(0.75, result.concepts.single().masteryEstimate, 1e-9)
        assertEquals("重点补齐", result.path.single().action)
    }

    @Test
    fun evaluate_partialCorrectWeightsByDifficulty() {
        val plan = DiagnosisPlan(
            "t",
            listOf(question("分数", 1, 0), question("分数", 3, 0)),
        )
        // 基础对（权重 0.85）、进阶错（权重 1.15）：ratio=0.425。
        val result = DiagnosisEngine.evaluate(plan, listOf(0, 1))
        val concept = result.concepts.single()
        assertEquals(ConceptVerdict.SHAKY, concept.verdict)
        assertEquals(1, concept.correct)
        assertEquals(2, concept.total)
        assertEquals(0.25 + 0.5 * (0.85 / 2.0), concept.masteryEstimate, 1e-9)
    }

    @Test
    fun evaluate_missingAndOutOfRangeAnswersCountWrong() {
        val plan = DiagnosisPlan(
            "t",
            listOf(question("a", 2, 0), question("b", 2, 1), question("c", 2, 2)),
        )
        // 只答一题且答错；其余缺失按答错计。
        val result = DiagnosisEngine.evaluate(plan, listOf(3))
        assertEquals(0, result.correctCount)
        assertEquals(listOf("a", "b", "c"), result.gapConcepts)
        // 空计划不崩。
        val empty = DiagnosisEngine.evaluate(DiagnosisPlan("t", emptyList()), emptyList())
        assertEquals(0, empty.totalCount)
        assertTrue(empty.concepts.isEmpty())
        assertTrue(empty.path.isEmpty())
        assertTrue(empty.summary.contains("答对 0/0"))
    }

    @Test
    fun evidenceSignals_onePerQuestionWithVerdictText() {
        val plan = DiagnosisPlan(
            "方程",
            listOf(question("分数", 1, 0), question("移项", 3, 1)),
        )
        val signals = DiagnosisEngine.evidenceSignals(plan, listOf(0, null))
        assertEquals(2, signals.size)
        assertTrue(signals[0].correct)
        assertEquals("分数", signals[0].concept)
        assertTrue(signals[0].evidenceText.contains("基础题答对"))
        assertFalse(signals[1].correct)
        assertEquals(3, signals[1].difficulty)
        assertTrue(signals[1].evidenceText.contains("进阶题答错"))
    }

    @Test
    fun learningPrompt_listsMasteredGapAndShaky() {
        val plan = DiagnosisPlan(
            "方程",
            listOf(
                question("分数", 2, 0),
                question("移项", 2, 0),
                question("几何", 1, 0),
            ),
        )
        val result = DiagnosisEngine.evaluate(plan, listOf(0, 1, 0))
        val prompt = DiagnosisEngine.learningPrompt(result)
        assertTrue(prompt.contains("学习「方程」"))
        assertTrue(prompt.contains("答对 2/3"))
        assertTrue(prompt.contains("已掌握、请跳过不要重讲：分数"))
        assertTrue(prompt.contains("空白、请从零重点补：移项"))
        assertTrue(prompt.contains("基本会但不稳"))
        // 全空白时不应出现已掌握段落。
        val allGap = DiagnosisEngine.learningPrompt(
            DiagnosisEngine.evaluate(plan, listOf(1, 1, 1)),
        )
        assertFalse(allGap.contains("已掌握、请跳过"))
    }
}

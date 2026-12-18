package com.plenara.app.agent

import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.WrongStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Covers MasteryCalibrator and WrongConquest (both live in MasteryCalibrator.kt). */
class MasteryCalibratorTest {

    private val now = 1_700_000_000_000L
    private val day = 86_400_000L

    // ---- weights / outcome mapping ----

    @Test
    fun weightForEachEvidenceKind() {
        assertEquals(1.0, MasteryCalibrator.weightFor(MasteryEvidenceKind.QUIZ), 1e-9)
        assertEquals(1.1, MasteryCalibrator.weightFor(MasteryEvidenceKind.VARIANT), 1e-9)
        assertEquals(0.9, MasteryCalibrator.weightFor(MasteryEvidenceKind.DIAGNOSIS), 1e-9)
        assertEquals(0.8, MasteryCalibrator.weightFor(MasteryEvidenceKind.REVIEW), 1e-9)
        assertEquals(0.5, MasteryCalibrator.weightFor(MasteryEvidenceKind.MANUAL), 1e-9)
        // model signal: 0.12 + 0.18 * confidence, capped at 0.3
        assertEquals(0.21, MasteryCalibrator.weightFor(MasteryEvidenceKind.MODEL), 1e-9)
        assertEquals(0.12, MasteryCalibrator.weightFor(MasteryEvidenceKind.MODEL, 0.0), 1e-9)
        assertEquals(0.3, MasteryCalibrator.weightFor(MasteryEvidenceKind.MODEL, 1.0), 1e-9)
        // out-of-range confidence is clamped
        assertEquals(0.3, MasteryCalibrator.weightFor(MasteryEvidenceKind.MODEL, 5.0), 1e-9)
        assertEquals(0.12, MasteryCalibrator.weightFor(MasteryEvidenceKind.MODEL, -1.0), 1e-9)

        // fromId fallback
        assertEquals(MasteryEvidenceKind.QUIZ, MasteryEvidenceKind.fromId("quiz"))
        assertEquals(MasteryEvidenceKind.VARIANT, MasteryEvidenceKind.fromId("variant"))
        assertEquals(MasteryEvidenceKind.MODEL, MasteryEvidenceKind.fromId("unknown"))
        assertEquals(MasteryEvidenceKind.MODEL, MasteryEvidenceKind.fromId(null))
        assertEquals(MasteryEvidenceKind.MODEL, MasteryEvidenceKind.fromId(""))
    }

    @Test
    fun outcomeMappingsClampGrades() {
        assertEquals(1.0, MasteryCalibrator.quizOutcome(true), 1e-9)
        assertEquals(0.0, MasteryCalibrator.quizOutcome(false), 1e-9)
        assertEquals(0.0, MasteryCalibrator.reviewOutcome(0), 1e-9)
        assertEquals(0.4, MasteryCalibrator.reviewOutcome(1), 1e-9)
        assertEquals(0.75, MasteryCalibrator.reviewOutcome(2), 1e-9)
        assertEquals(1.0, MasteryCalibrator.reviewOutcome(3), 1e-9)
        assertEquals(0.0, MasteryCalibrator.reviewOutcome(-7), 1e-9)
        assertEquals(1.0, MasteryCalibrator.reviewOutcome(99), 1e-9)
        assertEquals(0.85, MasteryCalibrator.difficultyFactor(1), 1e-9)
        assertEquals(1.0, MasteryCalibrator.difficultyFactor(2), 1e-9)
        assertEquals(1.15, MasteryCalibrator.difficultyFactor(3), 1e-9)
        assertEquals(0.85, MasteryCalibrator.difficultyFactor(0), 1e-9)
        assertEquals(1.15, MasteryCalibrator.difficultyFactor(9), 1e-9)
    }

    // ---- smoothing / confidence ----

    @Test
    fun smoothedInitialShrinksToward045WithoutEvidence() {
        assertEquals(0.6975, MasteryCalibrator.smoothedInitial(0.9, 0), 1e-9)
        assertEquals(0.7875, MasteryCalibrator.smoothedInitial(0.9, 1), 1e-9)
        assertEquals(0.846, MasteryCalibrator.smoothedInitial(0.9, 2), 1e-9)
        assertEquals(0.9, MasteryCalibrator.smoothedInitial(0.9, 3), 1e-9)
        assertEquals(0.9, MasteryCalibrator.smoothedInitial(0.9, 50), 1e-9)
        // mastery itself is clamped first
        assertEquals(0.7525, MasteryCalibrator.smoothedInitial(2.0, 0), 1e-9)
        assertEquals(0.2025, MasteryCalibrator.smoothedInitial(-1.0, 0), 1e-9)
    }

    @Test
    fun confidenceSaturatesWithEvidenceCount() {
        assertEquals(0.0, MasteryCalibrator.confidence(0, now, now), 1e-9)
        assertEquals(0.0, MasteryCalibrator.confidence(-3, now, now), 1e-9)
        assertEquals(0.19926259708319194, MasteryCalibrator.confidence(1, now, now), 1e-9)
        assertEquals(0.6708070121920944, MasteryCalibrator.confidence(5, now, now), 1e-9)
        assertTrue(MasteryCalibrator.confidence(12, now, now) > 0.9)
        assertTrue(
            MasteryCalibrator.confidence(20, now, now) >
                MasteryCalibrator.confidence(5, now, now),
        )
    }

    @Test
    fun confidenceDecaysOnlyAfterThirtyStaleDays() {
        val fresh = MasteryCalibrator.confidence(5, now, now)
        // exactly 30 days: no decay yet
        assertEquals(fresh, MasteryCalibrator.confidence(5, now - 30 * day, now), 1e-9)
        // 60 days: factor 1 - 30/300 = 0.9
        assertEquals(0.603726310972885, MasteryCalibrator.confidence(5, now - 60 * day, now), 1e-9)
        // very stale: factor floors at 0.7
        assertEquals(0.46956490853446603, MasteryCalibrator.confidence(5, now - 400 * day, now), 1e-9)
        // unknown / future last-evidence time: no decay
        assertEquals(fresh, MasteryCalibrator.confidence(5, 0L, now), 1e-9)
        assertEquals(fresh, MasteryCalibrator.confidence(5, now + day, now), 1e-9)
    }

    @Test
    fun confidenceLabelAndSummaryText() {
        assertEquals("无证据", MasteryCalibrator.confidenceLabel(0, now, now))
        assertEquals("低", MasteryCalibrator.confidenceLabel(1, now, now))
        assertEquals("中", MasteryCalibrator.confidenceLabel(2, now, now))
        assertEquals("较高", MasteryCalibrator.confidenceLabel(5, now, now))
        assertEquals("高", MasteryCalibrator.confidenceLabel(12, now, now))
        assertEquals(
            "暂无答题证据 · 可信度无证据",
            MasteryCalibrator.evidenceSummaryText(0, now, now),
        )
        assertEquals(
            "证据 5 条 · 可信度较高（67%）",
            MasteryCalibrator.evidenceSummaryText(5, now, now),
        )
    }

    // ---- apply ----

    @Test
    fun applyQuizToNewConceptStartsFromPrior() {
        val correct = MasteryCalibrator.apply(
            currentMastery = null,
            priorEvidenceCount = 0,
            kind = MasteryEvidenceKind.QUIZ,
            outcome = 1.0,
            now = now,
        )
        // (0.35 * 1.6 + 1.0 * 1.0) / 2.6
        assertEquals(0.6, correct.mastery, 1e-9)
        assertEquals(1, correct.evidenceCount)
        assertEquals(1.0, correct.weight, 1e-9)
        assertEquals(0.25, correct.delta, 1e-9)
        assertEquals(MasteryCalibrator.confidence(1, now, now), correct.confidence, 1e-9)

        val wrong = MasteryCalibrator.apply(null, 0, MasteryEvidenceKind.QUIZ, 0.0, now = now)
        assertEquals(0.21538461538461537, wrong.mastery, 1e-9)
        assertTrue(wrong.delta < 0.0)
    }

    @Test
    fun applyMovesLessWhenEvidenceIsPlentiful() {
        val seasoned = MasteryCalibrator.apply(
            currentMastery = 0.8,
            priorEvidenceCount = 10,
            kind = MasteryEvidenceKind.QUIZ,
            outcome = 0.0,
            now = now,
        )
        assertEquals(0.6683887001969713, seasoned.mastery, 1e-9)
        assertEquals(11, seasoned.evidenceCount)

        val fresh = MasteryCalibrator.apply(0.8, 0, MasteryEvidenceKind.QUIZ, 0.0, now = now)
        assertTrue(abs(seasoned.delta) < abs(fresh.delta))
        assertTrue(seasoned.mastery in 0.0..1.0)
    }

    @Test
    fun applyClampsOutcomeAndWeightScale() {
        val over = MasteryCalibrator.apply(null, 0, MasteryEvidenceKind.QUIZ, 5.0, now = now)
        val exact = MasteryCalibrator.apply(null, 0, MasteryEvidenceKind.QUIZ, 1.0, now = now)
        assertEquals(exact.mastery, over.mastery, 1e-9)

        val scaledUp = MasteryCalibrator.apply(
            null, 0, MasteryEvidenceKind.QUIZ, 1.0, weightScale = 100.0, now = now,
        )
        assertEquals(2.0, scaledUp.weight, 1e-9) // scale clamped to 2.0
        assertEquals(0.7111111111111111, scaledUp.mastery, 1e-9)

        val scaledDown = MasteryCalibrator.apply(
            null, 0, MasteryEvidenceKind.QUIZ, 1.0, weightScale = 0.0, now = now,
        )
        assertEquals(0.2, scaledDown.weight, 1e-9) // scale clamped to 0.2
        assertEquals(0.4222222222222222, scaledDown.mastery, 1e-9)

        // negative prior count is treated as zero
        val negative = MasteryCalibrator.apply(null, -4, MasteryEvidenceKind.QUIZ, 1.0, now = now)
        assertEquals(1, negative.evidenceCount)
        assertEquals(exact.mastery, negative.mastery, 1e-9)
    }

    @Test
    fun modelSignalCannotPullMasteryAsFarAsRealAnswer() {
        val model = MasteryCalibrator.applyModelSignal(
            currentMastery = null,
            priorEvidenceCount = 0,
            modelMastery = 1.0,
            modelConfidence = 1.0,
            now = now,
        )
        assertEquals(0.3, model.weight, 1e-9)
        assertEquals(0.4526315789473684, model.mastery, 1e-9)
        val quiz = MasteryCalibrator.apply(null, 0, MasteryEvidenceKind.QUIZ, 1.0, now = now)
        assertTrue(model.mastery < quiz.mastery)
    }

    @Test
    fun nextReviewDaysBranches() {
        assertEquals(1, MasteryCalibrator.nextReviewDays(mastery = 0.9, outcome = 0.4))
        assertEquals(2, MasteryCalibrator.nextReviewDays(mastery = 0.4, outcome = 0.9))
        assertEquals(4, MasteryCalibrator.nextReviewDays(mastery = 0.6, outcome = 0.9))
        assertEquals(14, MasteryCalibrator.nextReviewDays(mastery = 0.9, outcome = 1.0))
        assertEquals(7, MasteryCalibrator.nextReviewDays(mastery = 0.9, outcome = 0.9))
        // boundaries: outcome 0.5 is not "< 0.5", mastery 0.5 is not "< 0.5"
        assertEquals(4, MasteryCalibrator.nextReviewDays(mastery = 0.5, outcome = 0.5))
        assertEquals(7, MasteryCalibrator.nextReviewDays(mastery = 0.75, outcome = 0.75))
    }

    // ---- WrongConquest ----

    private fun wrong(
        id: Long = 1,
        state: String = WrongStates.PENDING,
        mastered: Boolean = false,
        createdAt: Long = now - 10 * day,
        variantCount: Int = 0,
        variantCorrectCount: Int = 0,
        lastVariantAt: Long = 0,
        nextRetestAt: Long = 0,
    ) = WrongAnswerEntity(
        id = id,
        question = "q$id",
        optionsJson = "[]",
        selectedIndex = 0,
        answerIndex = 1,
        createdAt = createdAt,
        mastered = mastered,
        state = state,
        variantCount = variantCount,
        variantCorrectCount = variantCorrectCount,
        lastVariantAt = lastVariantAt,
        nextRetestAt = nextRetestAt,
    )

    @Test
    fun retestIntervalLadderAndVariantFlow() {
        assertEquals(3, WrongConquest.retestIntervalDays(0))
        assertEquals(3, WrongConquest.retestIntervalDays(1))
        assertEquals(7, WrongConquest.retestIntervalDays(2))
        assertEquals(14, WrongConquest.retestIntervalDays(3))
        assertEquals(30, WrongConquest.retestIntervalDays(4))
        assertEquals(30, WrongConquest.retestIntervalDays(99))

        // variant flow
        val started = WrongConquest.startVariant(wrong(mastered = true), now)
        assertEquals(WrongStates.VARIANT, started.state)
        assertFalse(started.mastered)
        assertEquals(now, started.lastVariantAt)

        val won = WrongConquest.onVariantAnswered(started, correct = true, now = now)
        assertEquals(WrongStates.CONQUERED, won.state)
        assertTrue(won.mastered)
        assertEquals(1, won.variantCount)
        assertEquals(1, won.variantCorrectCount)
        assertEquals(now, won.conqueredAt)
        assertEquals(now + 3 * day, won.nextRetestAt) // first conquest => 3 days

        // second win stretches the interval to 7 days
        val wonAgain = WrongConquest.onVariantAnswered(won, correct = true, now = now)
        assertEquals(2, wonAgain.variantCorrectCount)
        assertEquals(now + 7 * day, wonAgain.nextRetestAt)
    }

    @Test
    fun variantWrongAndRedoFlow() {
        val item = wrong(
            state = WrongStates.VARIANT,
            variantCount = 2,
            variantCorrectCount = 1,
            nextRetestAt = now + day,
        )
        val result = WrongConquest.onVariantAnswered(item, correct = false, now = now)
        assertEquals(WrongStates.PENDING, result.state)
        assertFalse(result.mastered)
        assertEquals(3, result.variantCount)
        assertEquals(1, result.variantCorrectCount) // wins are kept
        assertEquals(0L, result.nextRetestAt)
        assertEquals(now, result.lastAttemptAt)

        // redo / manual transitions
        val redoWon = WrongConquest.onRedoAnswered(wrong(), correct = true, now = now)
        assertEquals(WrongStates.RETESTING, redoWon.state)
        assertFalse(redoWon.mastered) // redo alone does not conquer
        assertEquals(1, redoWon.redoCount)
        assertEquals(now, redoWon.nextRetestAt)

        val redoLost = WrongConquest.onRedoAnswered(wrong(), correct = false, now = now)
        assertEquals(WrongStates.PENDING, redoLost.state)
        assertEquals(0L, redoLost.nextRetestAt)

        val manual = WrongConquest.markConquered(wrong(), now)
        assertEquals(WrongStates.CONQUERED, manual.state)
        assertTrue(manual.mastered)
        assertEquals(now + 3 * day, manual.nextRetestAt)

        val reopened = WrongConquest.reopen(manual)
        assertEquals(WrongStates.PENDING, reopened.state)
        assertFalse(reopened.mastered)
        assertEquals(0L, reopened.nextRetestAt)
    }

    @Test
    fun statsCountEffectiveStatesIncludingDueRetestAndLegacyMastered() {
        val items = listOf(
            wrong(id = 1), // pending
            wrong(id = 2, state = WrongStates.VARIANT),
            wrong(id = 3, state = WrongStates.CONQUERED, mastered = true, nextRetestAt = now + day),
            // conquered but retest due => effectively retesting
            wrong(id = 4, state = WrongStates.CONQUERED, mastered = true, nextRetestAt = now - 1000),
            // legacy row: only mastered flag set
            wrong(id = 5, state = WrongStates.PENDING, mastered = true),
            wrong(id = 6, state = WrongStates.RETESTING, nextRetestAt = now),
        )
        val stats = WrongConquest.stats(items, now)
        assertEquals(1, stats.pending)
        assertEquals(1, stats.variant)
        assertEquals(2, stats.conquered)
        assertEquals(2, stats.retesting)
        assertEquals(2, stats.dueRetest)
        assertEquals(6, stats.total)

        val empty = WrongConquest.stats(emptyList(), now)
        assertEquals(0, empty.total)
        assertEquals(0, empty.dueRetest)
    }

    @Test
    fun todayQueueOrdersDueRetestThenPendingThenStaleVariant() {
        val items = listOf(
            wrong(id = 10, state = WrongStates.CONQUERED, mastered = true, nextRetestAt = now - 1000),
            wrong(id = 11, state = WrongStates.CONQUERED, mastered = true, nextRetestAt = now - 5000),
            wrong(id = 12, createdAt = now - day),
            wrong(id = 13, createdAt = now - 10 * day),
            wrong(id = 14, state = WrongStates.VARIANT, lastVariantAt = now - 2 * day),
            // fresh variant and not-yet-due conquered stay out of the queue
            wrong(id = 15, state = WrongStates.VARIANT, lastVariantAt = now - 1000),
            wrong(id = 16, state = WrongStates.CONQUERED, mastered = true, nextRetestAt = now + day),
        )
        assertEquals(
            listOf(11L, 10L, 13L, 12L, 14L),
            WrongConquest.todayQueue(items, now).map { it.id },
        )
        assertEquals(
            listOf(11L, 10L),
            WrongConquest.todayQueue(items, now, limit = 2).map { it.id },
        )
        assertTrue(WrongConquest.todayQueue(items, now, limit = 0).isEmpty())
        assertTrue(WrongConquest.todayQueue(emptyList(), now).isEmpty())
        // duplicate rows for the same id are de-duplicated
        val dup = wrong(id = 20)
        assertEquals(1, WrongConquest.todayQueue(listOf(dup, dup), now).size)
    }
}

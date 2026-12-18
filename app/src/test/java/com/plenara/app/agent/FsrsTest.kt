package com.plenara.app.agent

import com.plenara.app.data.FlashcardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FsrsTest {

    private val now = 1_700_000_000_000L
    private val day = 86_400_000L

    private fun newCard() = FlashcardEntity(
        front = "front",
        back = "back",
        createdAt = now,
        nextReviewAt = now,
    )

    private fun reviewCard(
        stability: Double = 3.0,
        difficulty: Double = 5.0,
        repetitions: Int = 2,
        lapses: Int = 0,
        lastReviewedAt: Long = now - 3 * day,
    ) = newCard().copy(
        stability = stability,
        difficulty = difficulty,
        fsrsState = 1,
        repetitions = repetitions,
        lapses = lapses,
        lastReviewedAt = lastReviewedAt,
    )

    @Test
    fun newCardGoodUsesInitialStability() {
        val result = Fsrs.schedule(newCard(), grade = 2, now = now)
        assertEquals(3.0, result.stability, 1e-9)
        assertEquals(3.0, result.intervalDays, 1e-9)
        assertEquals(1, result.fsrsState)
        assertEquals(1, result.repetitions)
        assertEquals(0, result.lapses)
        assertEquals(now, result.lastReviewedAt)
        assertEquals(now + 3 * day, result.nextReviewAt)
        // difficulty 5.0 drifts by -0.1 * (10 - 5) / 9
        assertEquals(4.944444444444445, result.difficulty, 1e-9)
        assertEquals(2.5044444444444445, result.ease, 1e-9)
    }

    @Test
    fun newCardHardAndEasyUseTheirInitialStabilities() {
        val hard = Fsrs.schedule(newCard(), grade = 1, now = now)
        assertEquals(1.2, hard.stability, 1e-9)
        assertEquals(now + (1.2 * day).toLong(), hard.nextReviewAt)

        val easy = Fsrs.schedule(newCard(), grade = 3, now = now)
        assertEquals(7.0, easy.stability, 1e-9)
        assertEquals(7.0, easy.intervalDays, 1e-9)
        assertEquals(now + 7 * day, easy.nextReviewAt)
        // Easy lowers difficulty more than Hard raises it.
        assertTrue(easy.difficulty < 5.0)
        assertTrue(hard.difficulty > 5.0)
    }

    @Test
    fun newCardAgainRelearnsInTenMinutesWithoutLapse() {
        val result = Fsrs.schedule(newCard(), grade = 0, now = now)
        assertEquals(0.4, result.stability, 1e-9)
        assertEquals(1.0, result.intervalDays, 1e-9)
        assertEquals(2, result.fsrsState)
        assertEquals(0, result.repetitions)
        assertEquals(0, result.lapses) // first sighting is not a lapse
        assertEquals(now + 10 * 60 * 1000L, result.nextReviewAt)
    }

    @Test
    fun gradeIsClampedToZeroToThree() {
        assertEquals(
            Fsrs.schedule(newCard(), grade = 3, now = now),
            Fsrs.schedule(newCard(), grade = 99, now = now),
        )
        assertEquals(
            Fsrs.schedule(newCard(), grade = 0, now = now),
            Fsrs.schedule(newCard(), grade = -5, now = now),
        )
    }

    @Test
    fun lapseOnReviewCardShrinksStabilityAndResetsRepetitions() {
        val card = reviewCard(stability = 10.0, repetitions = 5, lapses = 1)
        val result = Fsrs.schedule(card, grade = 0, now = now)
        // difficulty 5 + 1.2 * 5 / 9; stability 10 * 0.35 * (1 + (10 - d) / 20)
        assertEquals(5.666666666666667, result.difficulty, 1e-9)
        assertEquals(4.258333333333333, result.stability, 1e-9)
        assertEquals(2, result.fsrsState)
        assertEquals(0, result.repetitions)
        assertEquals(2, result.lapses)
        assertEquals(now + 10 * 60 * 1000L, result.nextReviewAt)
    }

    @Test
    fun successfulRecallGrowsStability() {
        // stability 3, reviewed after exactly 3 days => R = 0.9
        val result = Fsrs.schedule(reviewCard(), grade = 2, now = now)
        assertEquals(3.679535923541318, result.stability, 1e-9)
        assertEquals(result.stability, result.intervalDays, 1e-9)
        assertEquals(1, result.fsrsState)
        assertEquals(3, result.repetitions)
        assertEquals(now + (result.intervalDays * day).toLong(), result.nextReviewAt)
    }

    @Test
    fun easyGrowsStabilityMoreThanHard() {
        val card = reviewCard()
        val hard = Fsrs.schedule(card, grade = 1, now = now)
        val good = Fsrs.schedule(card, grade = 2, now = now)
        val easy = Fsrs.schedule(card, grade = 3, now = now)
        assertEquals(3.449491193461734, hard.stability, 1e-9)
        assertEquals(3.9594548498441178, easy.stability, 1e-9)
        assertTrue(hard.stability < good.stability)
        assertTrue(good.stability < easy.stability)
    }

    @Test
    fun immediateReviewStillGrowsByFivePercentFloor() {
        // elapsed 0 => R = 1 => growth term is 0, floor prevStability * 1.05 applies
        val card = reviewCard(lastReviewedAt = now)
        val result = Fsrs.schedule(card, grade = 2, now = now)
        assertEquals(3.15, result.stability, 1e-9)
    }

    @Test
    fun legacyCardIsSeededFromIntervalAndEase() {
        // v2 card: stability 0 but already reviewed; interval 6, ease 2.5
        val legacy = newCard().copy(
            intervalDays = 6.0,
            ease = 2.5,
            repetitions = 2,
            fsrsState = 0,
            stability = 0.0,
        )
        val result = Fsrs.schedule(legacy, grade = 2, now = now)
        // prevDifficulty = 11 - 2.5 * 2.8 = 4.0, then -0.1 * 6 / 9 drift;
        // never reviewed (lastReviewedAt 0) => R = 1 => 6 * 1.05 floor
        assertEquals(3.933333333333333, result.difficulty, 1e-9)
        assertEquals(6.3, result.stability, 1e-9)
        assertEquals(1, result.fsrsState)
        assertEquals(3, result.repetitions)
    }

    @Test
    fun intervalIsCappedAt365Days() {
        val card = reviewCard(stability = 400.0, lastReviewedAt = now)
        val result = Fsrs.schedule(card, grade = 2, now = now)
        assertEquals(420.0, result.stability, 1e-9)
        assertEquals(365.0, result.intervalDays, 1e-9)
        assertEquals(now + 365 * day, result.nextReviewAt)
    }

    @Test
    fun difficultyAndEaseAreClamped() {
        val hardest = Fsrs.schedule(
            reviewCard(stability = 10.0, difficulty = 10.0),
            grade = 0,
            now = now,
        )
        assertEquals(10.0, hardest.difficulty, 1e-9)

        val easiest = Fsrs.schedule(
            reviewCard(difficulty = 1.0, lastReviewedAt = now),
            grade = 3,
            now = now,
        )
        assertEquals(1.0, easiest.difficulty, 1e-9)
        assertEquals(2.8, easiest.ease, 1e-9) // 2.5 + 4 * 0.08 = 2.82, capped
    }

    @Test
    fun retrievabilityDecaysWithElapsedTime() {
        val card = reviewCard(stability = 3.0, lastReviewedAt = now)
        assertEquals(1.0, Fsrs.retrievability(card, now), 1e-9)
        // after S days recall is ~0.9 by definition
        assertEquals(0.9, Fsrs.retrievability(card, now + 3 * day), 1e-9)
        // after 9S days: (1 + 1)^-1 = 0.5
        assertEquals(0.5, Fsrs.retrievability(card, now + 27 * day), 1e-9)
        assertTrue(
            Fsrs.retrievability(card, now + 30 * day) <
                Fsrs.retrievability(card, now + 10 * day),
        )
    }

    @Test
    fun retrievabilityOfNewOrUnreviewedCardIsOne() {
        assertEquals(1.0, Fsrs.retrievability(newCard(), now), 1e-9)
        val unreviewed = reviewCard(lastReviewedAt = 0L)
        assertEquals(1.0, Fsrs.retrievability(unreviewed, now), 1e-9)
        // clock before last review: elapsed clamps to 0
        val future = reviewCard(lastReviewedAt = now + day)
        assertEquals(1.0, Fsrs.retrievability(future, now), 1e-9)
    }

    @Test
    fun intervalForTargetMatchesRetrievabilityModel() {
        assertEquals(3.0, Fsrs.intervalForTarget(3.0), 1e-9) // default target 0.9
        assertEquals(90.0, Fsrs.intervalForTarget(10.0, target = 0.5), 1e-9)
        assertEquals(0.0, Fsrs.intervalForTarget(2.0, target = 1.0), 1e-9)
        // lower target recall => longer interval
        assertTrue(Fsrs.intervalForTarget(5.0, 0.8) > Fsrs.intervalForTarget(5.0, 0.95))
    }
}

package com.plenara.app.agent

import com.plenara.app.data.FlashcardEntity
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Simplified FSRS-style scheduling (original implementation of the public
 * stability/difficulty/retrievability model): each card carries a memory
 * stability S (days until recall probability drops to ~90%) and a
 * difficulty D (1..10). Retrievability after t days is
 * R = (1 + t / (9S))^-1, and the next interval targets R = 0.9, i.e.
 * interval = S days.
 *
 * Grades: 0 忘了 / 1 模糊 / 2 记得 / 3 熟练 (mapped to FSRS Again/Hard/
 * Good/Easy). Existing v2 cards (stability = 0) are seeded from their old
 * interval/ease on first review, so no data is lost.
 */
object Fsrs {

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val RELEARN_MS = 10L * 60 * 1000

    // Initial stability (days) by first grade: Again/Hard/Good/Easy.
    private val INITIAL_STABILITY = doubleArrayOf(0.4, 1.2, 3.0, 7.0)

    fun schedule(card: FlashcardEntity, grade: Int, now: Long): FlashcardEntity {
        val g = grade.coerceIn(0, 3)
        val isNew = card.fsrsState == 0 && card.stability <= 0.0 && card.repetitions == 0
        val seeded = !isNew && card.stability <= 0.0

        val prevStability = when {
            isNew -> 0.0
            seeded -> max(0.4, card.intervalDays)
            else -> card.stability
        }
        val prevDifficulty = if (seeded) {
            // Old ease 1.3..2.8 -> difficulty ~8..3.
            (11.0 - card.ease * 2.8).coerceIn(1.0, 10.0)
        } else {
            card.difficulty.coerceIn(1.0, 10.0)
        }

        val elapsedDays = if (card.lastReviewedAt > 0) {
            max(0.0, (now - card.lastReviewedAt).toDouble() / DAY_MS)
        } else {
            0.0
        }
        val retrievability = if (prevStability > 0) {
            (1.0 + elapsedDays / (9.0 * prevStability)).pow(-1.0)
        } else {
            1.0
        }

        // Difficulty drifts toward the grade-implied level, mean-reverting.
        val gradeDelta = when (g) {
            0 -> 1.2
            1 -> 0.5
            2 -> -0.1
            else -> -0.6
        }
        val difficulty = (prevDifficulty + gradeDelta * (10.0 - prevDifficulty) / 9.0)
            .coerceIn(1.0, 10.0)

        val stability: Double
        val intervalDays: Double
        val nextReviewAt: Long
        val state: Int
        when {
            g == 0 -> {
                // Lapse: stability shrinks hard, relearn in 10 minutes.
                stability = if (isNew) {
                    INITIAL_STABILITY[0]
                } else {
                    max(0.3, prevStability * 0.35 * (1.0 + (10.0 - difficulty) / 20.0))
                }
                intervalDays = 1.0
                nextReviewAt = now + RELEARN_MS
                state = 2
            }
            isNew -> {
                stability = INITIAL_STABILITY[g]
                intervalDays = stability
                nextReviewAt = now + (intervalDays * DAY_MS).toLong()
                state = 1
            }
            else -> {
                // Successful recall: growth scales with (1 - R) (reviewing
                // when almost forgotten strengthens most), lower difficulty,
                // and a grade bonus. exp/ln shaping keeps growth bounded.
                val gradeBonus = when (g) {
                    1 -> 0.7
                    3 -> 1.35
                    else -> 1.0
                }
                val growth = exp(0.9) *
                    (11.0 - difficulty) / 10.0 *
                    prevStability.pow(-0.12) *
                    (exp(1.6 * (1.0 - retrievability)) - 1.0)
                stability = max(
                    prevStability * 1.05,
                    prevStability * (1.0 + growth * gradeBonus),
                )
                intervalDays = min(365.0, stability)
                nextReviewAt = now + (intervalDays * DAY_MS).toLong()
                state = 1
            }
        }

        // Keep legacy fields roughly in sync for display / old exports.
        val ease = (2.5 + (5.0 - difficulty) * 0.08).coerceIn(1.3, 2.8)
        return card.copy(
            stability = stability,
            difficulty = difficulty,
            fsrsState = state,
            intervalDays = intervalDays,
            ease = ease,
            repetitions = if (g == 0) 0 else card.repetitions + 1,
            lapses = if (g == 0 && !isNew) card.lapses + 1 else card.lapses,
            lastReviewedAt = now,
            nextReviewAt = nextReviewAt,
        )
    }

    /** Current recall probability estimate, for display (0..1). */
    fun retrievability(card: FlashcardEntity, now: Long): Double {
        if (card.stability <= 0.0 || card.lastReviewedAt <= 0) return 1.0
        val elapsedDays = max(0.0, (now - card.lastReviewedAt).toDouble() / DAY_MS)
        return (1.0 + elapsedDays / (9.0 * card.stability)).pow(-1.0)
    }

    /** Days until retrievability would fall to [target] at stability [s]. */
    fun intervalForTarget(s: Double, target: Double = 0.9): Double =
        9.0 * s * (1.0 / target - 1.0)
}

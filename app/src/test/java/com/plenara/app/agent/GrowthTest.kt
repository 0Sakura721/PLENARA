package com.plenara.app.agent

import com.plenara.app.data.GrowthEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrowthTest {

    // ---- XP / levels ----

    @Test
    fun xpForLevelCurve() {
        assertEquals(0, Growth.xpForLevel(1))
        assertEquals(100, Growth.xpForLevel(2))
        assertEquals(300, Growth.xpForLevel(3))
        assertEquals(600, Growth.xpForLevel(4))
        assertEquals(1000, Growth.xpForLevel(5))
        assertEquals(4500, Growth.xpForLevel(10))
        // level is clamped to at least 1
        assertEquals(0, Growth.xpForLevel(0))
        assertEquals(0, Growth.xpForLevel(-5))
        // huge levels cap at Int.MAX_VALUE instead of overflowing
        assertEquals(Int.MAX_VALUE, Growth.xpForLevel(100_000))
        assertEquals(Int.MAX_VALUE, Growth.xpForLevel(Int.MAX_VALUE))
    }

    @Test
    fun levelForXpBoundaries() {
        assertEquals(1, Growth.levelForXp(0))
        assertEquals(1, Growth.levelForXp(99))
        assertEquals(2, Growth.levelForXp(100))
        assertEquals(4, Growth.levelForXp(999))
        assertEquals(5, Growth.levelForXp(1000))
        assertEquals(10, Growth.levelForXp(4500))
        assertEquals(1, Growth.levelForXp(-100))
        // round-trip: xpForLevel(level) lands exactly on that level
        for (level in 1..20) {
            assertEquals(level, Growth.levelForXp(Growth.xpForLevel(level)))
        }
    }

    @Test
    fun levelTitleClampsToKnownTitles() {
        assertEquals("初学者", Growth.levelTitle(1))
        assertEquals("思考者", Growth.levelTitle(5))
        assertEquals("大学者", Growth.levelTitle(10))
        assertEquals("大学者", Growth.levelTitle(11))
        assertEquals("大学者", Growth.levelTitle(1000))
        assertEquals("初学者", Growth.levelTitle(0))
        assertEquals("初学者", Growth.levelTitle(-3))
    }

    // ---- dates ----

    @Test
    fun dateKeyFormatsAsIsoDate() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            // 2026-12-18T12:00:00Z
            assertEquals("2026-12-18", Growth.dateKey(1_797_595_200_000L))
            assertEquals("1970-01-01", Growth.dateKey(0L))
        } finally {
            TimeZone.setDefault(original)
        }
        assertTrue(Growth.todayKey().matches(Regex("""\d{4}-\d{2}-\d{2}""")))
    }

    @Test
    fun shiftDateKeyAcrossBoundaries() {
        assertEquals("2026-12-17", Growth.shiftDateKey("2026-12-18", -1))
        assertEquals("2026-12-19", Growth.shiftDateKey("2026-12-18", 1))
        assertEquals("2026-12-18", Growth.shiftDateKey("2026-12-18", 0))
        assertEquals("2025-12-31", Growth.shiftDateKey("2026-01-01", -1))
        assertEquals("2027-01-01", Growth.shiftDateKey("2026-12-31", 1))
        assertEquals("2024-02-29", Growth.shiftDateKey("2024-03-01", -1)) // leap year
        assertEquals("2026-02-28", Growth.shiftDateKey("2026-03-01", -1))
        assertEquals("2026-12-25", Growth.shiftDateKey("2026-12-18", 7))

        // invalid input is returned unchanged
        assertEquals("not-a-date", Growth.shiftDateKey("not-a-date", -1))
        assertEquals("", Growth.shiftDateKey("", 1))
    }

    // ---- streak ----

    private fun growth(streakDays: Int, freezeCount: Int, lastActive: String) =
        GrowthEntity(
            streakDays = streakDays,
            freezeCount = freezeCount,
            lastActiveDateKey = lastActive,
        )

    @Test
    fun touchStreakSameDayIsUnchanged() {
        val before = growth(streakDays = 5, freezeCount = 2, lastActive = "2026-12-18")
        val (after, freezeUsed) = Growth.touchStreak(before, today = "2026-12-18")
        assertEquals(before, after)
        assertFalse(freezeUsed)
    }

    @Test
    fun touchStreakFirstEverAndConsecutiveDay() {
        val (first, firstFreeze) = Growth.touchStreak(
            growth(streakDays = 0, freezeCount = 1, lastActive = ""),
            today = "2026-12-18",
        )
        assertEquals(1, first.streakDays)
        assertEquals("2026-12-18", first.lastActiveDateKey)
        assertEquals(1, first.freezeCount)
        assertFalse(firstFreeze)

        val (next, nextFreeze) = Growth.touchStreak(
            growth(streakDays = 5, freezeCount = 1, lastActive = "2026-12-17"),
            today = "2026-12-18",
        )
        assertEquals(6, next.streakDays)
        assertEquals(1, next.freezeCount)
        assertFalse(nextFreeze)
    }

    @Test
    fun touchStreakOneMissedDayConsumesFreezeCard() {
        val (after, freezeUsed) = Growth.touchStreak(
            growth(streakDays = 5, freezeCount = 2, lastActive = "2026-12-16"),
            today = "2026-12-18",
        )
        assertEquals(6, after.streakDays)
        assertEquals(1, after.freezeCount)
        assertEquals("2026-12-18", after.lastActiveDateKey)
        assertTrue(freezeUsed)
    }

    @Test
    fun touchStreakResetsWithoutFreezeOrAfterLongGap() {
        // one missed day but no freeze card left
        val (noFreeze, noFreezeUsed) = Growth.touchStreak(
            growth(streakDays = 5, freezeCount = 0, lastActive = "2026-12-16"),
            today = "2026-12-18",
        )
        assertEquals(1, noFreeze.streakDays)
        assertFalse(noFreezeUsed)

        // long gap: freeze card does not help and is not consumed
        val (gap, gapFreezeUsed) = Growth.touchStreak(
            growth(streakDays = 5, freezeCount = 3, lastActive = "2026-12-10"),
            today = "2026-12-18",
        )
        assertEquals(1, gap.streakDays)
        assertEquals(3, gap.freezeCount)
        assertFalse(gapFreezeUsed)

        // last active in the future also resets
        val (future, _) = Growth.touchStreak(
            growth(streakDays = 5, freezeCount = 1, lastActive = "2026-12-20"),
            today = "2026-12-18",
        )
        assertEquals(1, future.streakDays)
        assertEquals("2026-12-18", future.lastActiveDateKey)
    }

    // ---- badges ----

    private fun stats(
        xp: Int = 0,
        streakDays: Int = 0,
        conceptsMastered: Int = 0,
        totalQuizCorrect: Int = 0,
        totalReviews: Int = 0,
        totalTasksDone: Int = 0,
        wrongCleared: Boolean = false,
        sessionsCount: Int = 0,
        sourcesCount: Int = 0,
    ) = GrowthStats(
        xp = xp,
        streakDays = streakDays,
        conceptsMastered = conceptsMastered,
        totalQuizCorrect = totalQuizCorrect,
        totalReviews = totalReviews,
        totalTasksDone = totalTasksDone,
        wrongCleared = wrongCleared,
        sessionsCount = sessionsCount,
        sourcesCount = sourcesCount,
    )

    @Test
    fun badgeDefinitionsAreUnique() {
        assertEquals(17, Growth.BADGES.size)
        assertEquals(17, Growth.BADGES.map { it.id }.toSet().size)
        assertTrue(Growth.BADGES.all { it.name.isNotEmpty() && it.icon.length == 1 })
    }

    @Test
    fun earnedBadgesEmptyForFreshLearner() {
        assertTrue(Growth.earnedBadges(stats()).isEmpty())
    }

    @Test
    fun earnedBadgesThresholdsAreInclusive() {
        assertEquals(
            setOf("first_steps"),
            Growth.earnedBadges(stats(sessionsCount = 1)),
        )
        assertEquals(
            setOf("first_quiz"),
            Growth.earnedBadges(stats(totalQuizCorrect = 1)),
        )
        // just below / exactly at the 20-quiz threshold
        assertFalse("quiz_20" in Growth.earnedBadges(stats(totalQuizCorrect = 19)))
        val at20 = Growth.earnedBadges(stats(totalQuizCorrect = 20))
        assertTrue("quiz_20" in at20)
        assertFalse("quiz_100" in at20)
        // level badges follow levelForXp: 1000 XP is level 5, 4500 is level 10
        assertFalse("level_5" in Growth.earnedBadges(stats(xp = 999)))
        val level5 = Growth.earnedBadges(stats(xp = 1000))
        assertTrue("level_5" in level5)
        assertFalse("level_10" in level5)
        assertTrue("wrong_cleared" in Growth.earnedBadges(stats(wrongCleared = true)))
        assertTrue("source_1" in Growth.earnedBadges(stats(sourcesCount = 1)))
        assertTrue("streak_7" in Growth.earnedBadges(stats(streakDays = 7)))
        assertFalse("streak_30" in Growth.earnedBadges(stats(streakDays = 29)))
    }

    @Test
    fun earnedBadgesAllMaxedEarnsEveryBadge() {
        val earned = Growth.earnedBadges(
            stats(
                xp = 4500,
                streakDays = 30,
                conceptsMastered = 30,
                totalQuizCorrect = 100,
                totalReviews = 300,
                totalTasksDone = 50,
                wrongCleared = true,
                sessionsCount = 1,
                sourcesCount = 1,
            ),
        )
        assertEquals(Growth.BADGES.map { it.id }.toSet(), earned)
    }

    // ---- badges JSON: parseBadges tolerates malformed input everywhere;
    // valid JSON needs real org.json (Android stub in JVM unit tests) ----

    @Test
    fun parseBadgesMalformedReturnsEmpty() {
        assertTrue(Growth.parseBadges("").isEmpty())
        assertTrue(Growth.parseBadges("not json").isEmpty())
        assertTrue(Growth.parseBadges("[]").isEmpty())
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun badgesJsonRoundTrip() {
        val badges = mapOf("first_steps" to 1_700_000_000_000L, "quiz_20" to 42L)
        assertEquals(badges, Growth.parseBadges(Growth.badgesToJson(badges)))
        assertEquals(
            mapOf("first_quiz" to 123L),
            Growth.parseBadges("""{"first_quiz":123}"""),
        )
        assertTrue(Growth.parseBadges("{}").isEmpty())
        assertTrue(Growth.parseBadges(Growth.badgesToJson(emptyMap())).isEmpty())
    }
}

package com.plenara.app

import com.plenara.app.data.AppLockGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** App-lock shell gating: content composes only when fully unlocked. */
class AppLockGateTest {

    @Test
    fun lockedAlwaysShowsLockAndHidesContent() {
        assertTrue(
            AppLockGate.showLock(
                appLocked = true,
                coldStartGatePending = false,
                lockEnabled = true,
            ),
        )
        // Even if prefs momentarily report the lock disabled (import /
        // reset race), a locked ViewModel state still gates content.
        assertTrue(
            AppLockGate.showLock(
                appLocked = true,
                coldStartGatePending = false,
                lockEnabled = false,
            ),
        )
        assertFalse(AppLockGate.contentVisible(showLock = true, showSplash = false))
        assertFalse(AppLockGate.showSplash(showLock = true, lockStateReady = false))
    }

    @Test
    fun coldStartGateCoversUntilFirstPrefsDecision() {
        // Lock configured but appLocked not flipped yet: lock shows.
        assertTrue(
            AppLockGate.showLock(
                appLocked = false,
                coldStartGatePending = true,
                lockEnabled = true,
            ),
        )
        // No lock configured: splash only, until ready.
        assertFalse(
            AppLockGate.showLock(
                appLocked = false,
                coldStartGatePending = true,
                lockEnabled = false,
            ),
        )
        assertTrue(AppLockGate.showSplash(showLock = false, lockStateReady = false))
        assertFalse(AppLockGate.contentVisible(showLock = false, showSplash = true))
        // Gate cleared mid-session (lock newly enabled): no surprise lock.
        assertFalse(
            AppLockGate.showLock(
                appLocked = false,
                coldStartGatePending = false,
                lockEnabled = true,
            ),
        )
    }

    @Test
    fun unlockedAndReadyShowsContent() {
        assertFalse(AppLockGate.showSplash(showLock = false, lockStateReady = true))
        assertTrue(AppLockGate.contentVisible(showLock = false, showSplash = false))
    }

    @Test
    fun relockOnBackgroundTimeout() {
        val backgroundedAt = 1_000_000L
        // 0 minutes: every return relocks.
        assertTrue(
            AppLockGate.shouldRelock(
                lockEnabled = true, pinHashBlank = false,
                backgroundedAtMs = backgroundedAt, nowMs = backgroundedAt,
                timeoutMinutes = 0,
            ),
        )
        // 5 minutes: inside the window stays unlocked, at it relocks.
        assertFalse(
            AppLockGate.shouldRelock(
                lockEnabled = true, pinHashBlank = false,
                backgroundedAtMs = backgroundedAt,
                nowMs = backgroundedAt + 4 * 60_000L,
                timeoutMinutes = 5,
            ),
        )
        assertTrue(
            AppLockGate.shouldRelock(
                lockEnabled = true, pinHashBlank = false,
                backgroundedAtMs = backgroundedAt,
                nowMs = backgroundedAt + 5 * 60_000L,
                timeoutMinutes = 5,
            ),
        )
    }

    @Test
    fun relockNeverWithoutPinOrBackgrounding() {
        assertFalse(
            AppLockGate.shouldRelock(
                lockEnabled = false, pinHashBlank = false,
                backgroundedAtMs = 1L, nowMs = Long.MAX_VALUE / 2,
                timeoutMinutes = 0,
            ),
        )
        assertFalse(
            AppLockGate.shouldRelock(
                lockEnabled = true, pinHashBlank = true,
                backgroundedAtMs = 1L, nowMs = Long.MAX_VALUE / 2,
                timeoutMinutes = 0,
            ),
        )
        assertFalse(
            AppLockGate.shouldRelock(
                lockEnabled = true, pinHashBlank = false,
                backgroundedAtMs = 0L, nowMs = 1_000_000L,
                timeoutMinutes = 0,
            ),
        )
        // Clock moved backwards: no early relock.
        assertFalse(
            AppLockGate.shouldRelock(
                lockEnabled = true, pinHashBlank = false,
                backgroundedAtMs = 2_000_000L, nowMs = 1_000_000L,
                timeoutMinutes = 0,
            ),
        )
    }
}

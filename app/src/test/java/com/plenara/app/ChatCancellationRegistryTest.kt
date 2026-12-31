package com.plenara.app

import com.plenara.app.net.RequestCancellationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Per-request cancellation: cancelling one request never hits another. */
class ChatCancellationRegistryTest {

    @Test
    fun cancelByIdOnlyCancelsThatRequest() {
        val registry = RequestCancellationRegistry()
        val foreground = registry.register("session:1")
        val background = registry.register("summary:1")
        var foregroundCalls = 0
        var backgroundCalls = 0
        foreground.attach { foregroundCalls++ }
        background.attach { backgroundCalls++ }

        assertTrue(registry.cancel("session:1"))

        assertTrue(foreground.isCancelled)
        assertEquals(1, foregroundCalls)
        assertFalse(background.isCancelled)
        assertEquals(0, backgroundCalls)
        assertFalse(registry.isCancelled("summary:1"))
    }

    @Test
    fun sharedSessionIdCancelsTogetherButNotOthers() {
        val registry = RequestCancellationRegistry()
        val first = registry.register("session:7")
        val second = registry.register("session:7")
        val other = registry.register("session:8")

        assertTrue(registry.cancel("session:7"))

        assertTrue(first.isCancelled)
        assertTrue(second.isCancelled)
        assertFalse(other.isCancelled)
        assertEquals(2, registry.activeCount("session:7"))
    }

    @Test
    fun cancelBeforeAttachFiresOnAttach() {
        // Request still queued in RequestGate when the user stops it:
        // the HTTP call created later must be cancelled immediately.
        val registry = RequestCancellationRegistry()
        val handle = registry.register("session:1")
        assertTrue(registry.cancel("session:1"))

        var calls = 0
        handle.attach { calls++ }
        assertEquals(1, calls)
    }

    @Test
    fun cancelIsIdempotentAndDetachProtectsRetryAttempt() {
        val registry = RequestCancellationRegistry()
        val handle = registry.register("session:1")
        var firstAttempt = 0
        var secondAttempt = 0
        val firstAction: () -> Unit = { firstAttempt++ }
        handle.attach(firstAction)
        handle.detach(firstAction) // attempt finished, retry attaches anew
        handle.attach { secondAttempt++ }

        handle.cancel()
        handle.cancel()

        assertEquals(0, firstAttempt)
        assertEquals(1, secondAttempt)
    }

    @Test
    fun cancelLatestAndCancelAllAndUnknownId() {
        val registry = RequestCancellationRegistry()
        val older = registry.register("a")
        val newer = registry.register("b")

        assertFalse(registry.cancel("missing"))
        assertTrue(registry.cancelLatest())
        assertFalse(older.isCancelled)
        assertTrue(newer.isCancelled)

        registry.unregister(newer)
        assertEquals(1, registry.activeCount())
        assertEquals(1, registry.cancelAll())
        assertTrue(older.isCancelled)
    }

    @Test
    fun unregisterRemovesAndReregisterIsNotPoisoned() {
        // The old global flag leaked a cancel into the next request;
        // a fresh registration under the same id starts clean.
        val registry = RequestCancellationRegistry()
        val first = registry.register("session:1")
        registry.cancel("session:1")
        registry.unregister(first)

        val second = registry.register("session:1")
        assertFalse(second.isCancelled)
        assertFalse(registry.isCancelled("session:1"))
        assertEquals(1, registry.activeCount("session:1"))

        registry.unregister(second)
        assertEquals(0, registry.activeCount())
        assertFalse(registry.cancelLatest())
    }
}

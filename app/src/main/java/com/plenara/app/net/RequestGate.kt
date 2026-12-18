package com.plenara.app.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Global FIFO gate for model requests (Operit-style request queue).
 *
 * - At most `maxConcurrency` requests run at once. The limit is per call:
 *   a waiter may start when the current running count is below *its own*
 *   limit, but strict FIFO order is preserved (head-of-line blocking), so
 *   a later request never overtakes an earlier one.
 * - Pacing: request starts are spaced by each caller's `minIntervalMs`
 *   globally. The start slot is reserved under the lock at grant time, so
 *   concurrently granted requests still start in order; the permit is held
 *   during the pacing delay, which keeps start order identical to grant
 *   order.
 * - Cancellation while waiting removes the waiter; cancellation after a
 *   grant (including during the pacing delay) releases the permit and
 *   promotes the next waiter. Permits never leak.
 *
 * All shared state is guarded by [mutex]. Waiter deferreds are completed
 * only after the lock is released, so a resumed waiter can never run user
 * code while the lock is held.
 */
object RequestGate {

    private val mutex = Mutex()
    private var running = 0
    private var lastStartAtMs = 0L
    private val waiters = ArrayDeque<Waiter>()

    private val _waiting = MutableStateFlow(0)

    /** Number of requests currently queued behind the gate. */
    val waiting: StateFlow<Int> = _waiting.asStateFlow()

    private class Waiter(
        val limit: Int,
        val intervalMs: Int,
        val deferred: CompletableDeferred<Unit> = CompletableDeferred(),
    ) {
        /** Set under the lock before [deferred] is completed. */
        var granted: Boolean = false

        /** Reserved earliest start time (epoch ms), set at grant. */
        var startAtMs: Long = 0L
    }

    /**
     * Runs [block] once a permit is granted and the pacing slot arrives.
     * [maxConcurrency] is coerced to 1..5, [minIntervalMs] to >= 0.
     * Throws [CancellationException] if the caller is cancelled while
     * waiting or pacing; the permit/queue slot is always cleaned up.
     */
    suspend fun <T> withPermit(
        maxConcurrency: Int,
        minIntervalMs: Int,
        block: suspend () -> T,
    ): T {
        acquire(maxConcurrency.coerceIn(1, 5), minIntervalMs.coerceAtLeast(0))
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(limit: Int, intervalMs: Int) {
        var queued: Waiter? = null
        var startAtMs = 0L
        mutex.withLock {
            if (waiters.isEmpty() && running < limit) {
                running++
                startAtMs = reserveStartLocked(intervalMs)
            } else {
                val waiter = Waiter(limit, intervalMs)
                waiters.addLast(waiter)
                publishWaitingLocked()
                queued = waiter
            }
        }
        val waiter = queued
        if (waiter != null) {
            try {
                waiter.deferred.await()
            } catch (e: CancellationException) {
                // Cancelled while queued, or granted but cancelled before
                // resuming. Either way, undo under the lock exactly once.
                val promoted = withContext(NonCancellable) {
                    mutex.withLock {
                        if (waiter.granted) {
                            running--
                            promoteLocked()
                        } else {
                            waiters.remove(waiter)
                            publishWaitingLocked()
                            emptyList()
                        }
                    }
                }
                completeAll(promoted)
                throw e
            }
            startAtMs = waiter.startAtMs
        }
        // Permit held from here on; pacing delay + liveness check must
        // release it if the caller goes away.
        try {
            val waitMs = startAtMs - System.currentTimeMillis()
            if (waitMs > 0) delay(waitMs)
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            release()
            throw e
        }
    }

    private suspend fun release() {
        val promoted = withContext(NonCancellable) {
            mutex.withLock {
                running--
                promoteLocked()
            }
        }
        completeAll(promoted)
    }

    /**
     * Grants permits to queued waiters in FIFO order while the head
     * waiter's own limit allows it. Caller must hold [mutex]; returns the
     * granted waiters whose deferreds must be completed after unlocking.
     */
    private fun promoteLocked(): List<Waiter> {
        val granted = mutableListOf<Waiter>()
        while (true) {
            val head = waiters.firstOrNull() ?: break
            if (running >= head.limit) break
            waiters.removeFirst()
            running++
            head.granted = true
            head.startAtMs = reserveStartLocked(head.intervalMs)
            granted += head
        }
        if (granted.isNotEmpty()) publishWaitingLocked()
        return granted
    }

    /**
     * Reserves the next start slot: at least [intervalMs] after the
     * previously reserved start. Caller must hold [mutex].
     */
    private fun reserveStartLocked(intervalMs: Int): Long {
        val now = System.currentTimeMillis()
        val startAt = maxOf(now, lastStartAtMs + intervalMs)
        lastStartAtMs = startAt
        return startAt
    }

    private fun publishWaitingLocked() {
        _waiting.value = waiters.size
    }

    private fun completeAll(granted: List<Waiter>) {
        granted.forEach { it.deferred.complete(Unit) }
    }
}

package io.github.alexmaryin.followmymus.core.network

import kotlinx.coroutines.*
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class RateLimitedApiQueueTest {


    @Test
    fun `two consecutive enqueue calls are spaced by at least intervalMs apart`() = runTest {
        val queue = RateLimitedApiQueue(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val times = mutableListOf<Long>()

        coroutineScope {
            (1..3).map {
                async {
                    queue.enqueue {
                        times += testScheduler.currentTime
                    }
                }
            }.awaitAll()
        }

        assertEquals(listOf(0L, 1000L, 2000L), times)
    }

    @Test
    fun `exception in one block is propagated to the caller and does not poison the queue`() = runTest {
        val queue = RateLimitedApiQueue(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )

        assertFailsWith<IllegalStateException> {
            queue.enqueue<Unit> { throw IllegalStateException("boom") }
        }

        val value = queue.enqueue { 42 }
        assertEquals(42, value)
    }

    @Test
    fun `cancelled waiter does not run its block and consumes no slot`() = runTest {
        val queue = RateLimitedApiQueue(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val startedAt = mutableListOf<Pair<String, Long>>()

        val first = launch {
            queue.enqueue {
                startedAt += "first" to testScheduler.currentTime
                firstStarted.complete(Unit)
                releaseFirst.await()
            }
        }
        advanceUntilIdle()
        firstStarted.await()

        val cancelledRan = CompletableDeferred<Boolean>()
        val waiter = launch {
            queue.enqueue {
                startedAt += "cancelled-waiter" to testScheduler.currentTime
                cancelledRan.complete(true)
            }
        }
        advanceUntilIdle()
        // Waiter is queued on the mutex behind the in-flight first block.
        waiter.cancel()
        advanceUntilIdle()

        releaseFirst.complete(Unit)
        first.join()

        val third = launch {
            queue.enqueue {
                startedAt += "third" to testScheduler.currentTime
            }
        }
        advanceUntilIdle()
        third.join()

        assertFalse(cancelledRan.isCompleted, "cancelled waiter must never run")
        assertEquals(listOf("first" to 0L, "third" to 1000L), startedAt)
    }

    @Test
    fun `caller cancelled during pre-request delay consumes no slot`() = runTest {
        val queue = RateLimitedApiQueue(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val startedAt = mutableListOf<Pair<String, Long>>()

        queue.enqueue { startedAt += "first" to testScheduler.currentTime }

        val cancelledRan = CompletableDeferred<Boolean>()
        val delayed = launch {
            queue.enqueue {
                startedAt += "cancelled" to testScheduler.currentTime
                cancelledRan.complete(true)
            }
        }
        advanceTimeBy(400L.milliseconds)
        delayed.cancel()
        advanceUntilIdle()

        val next = launch {
            queue.enqueue { startedAt += "next" to testScheduler.currentTime }
        }
        advanceUntilIdle()
        next.join()

        assertFalse(cancelledRan.isCompleted)
        // `next` starts at the original 1000 ms boundary, not 400 ms later.
        assertEquals(listOf("first" to 0L, "next" to 1000L), startedAt)
    }

    @Test
    fun `cancelled in-flight caller cancels its block and leaves the queue usable`() = runTest {
        val queue = RateLimitedApiQueue(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val startedAt = mutableListOf<Pair<String, Long>>()
        val inFlightCancelled = CompletableDeferred<Boolean>()
        val started = CompletableDeferred<Unit>()

        val first = launch {
            try {
                queue.enqueue {
                    startedAt += "first" to testScheduler.currentTime
                    started.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                    } catch (e: CancellationException) {
                        inFlightCancelled.complete(true)
                        throw e
                    }
                }
            } catch (_: CancellationException) {
                // expected
            }
        }
        advanceUntilIdle()
        started.await()
        advanceTimeBy(300L.milliseconds)
        first.cancel()
        first.join()
        advanceUntilIdle()

        assertTrue(inFlightCancelled.await(), "in-flight block should be cancelled")

        val next = launch {
            queue.enqueue { startedAt += "next" to testScheduler.currentTime }
        }
        advanceUntilIdle()
        next.join()

        // First stopped executing at 300 ms; next must wait until 1300 ms.
        assertEquals(listOf("first" to 0L, "next" to 1300L), startedAt)
    }

    @Test
    fun `queue remains usable after a cancellation`() = runTest {
        val queue = RateLimitedApiQueue(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )

        val cancelled = launch {
            try {
                queue.enqueue {
                    CompletableDeferred<Unit>().await()
                }
            } catch (_: CancellationException) {
                // expected
            }
        }
        advanceUntilIdle()
        cancelled.cancel()
        cancelled.join()
        advanceUntilIdle()

        val accepted = queue.enqueue { 7 }
        assertEquals(7, accepted)
    }
}

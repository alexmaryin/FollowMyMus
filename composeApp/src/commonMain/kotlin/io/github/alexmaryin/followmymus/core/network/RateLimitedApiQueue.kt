package io.github.alexmaryin.followmymus.core.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Serializes API calls with a fixed minimum spacing between consecutive
 * invocations. MusicBrainz enforces a 1 req/s source-IP limit with a documented
 * 100%-503 response on overflow, so without spacing a tight sync loop locks the
 * user out within seconds.
 *
 * The scheduler is a [Mutex]-based gate: [enqueue] runs the caller's [block] in
 * the caller's coroutine. Cancelling a waiter removes it from the mutex queue
 * without running its block; cancelling an in-flight caller cancels the block
 * itself. A mark is recorded only after a block has started (and is updated as
 * the block completes), so a caller cancelled during the pre-request delay
 * consumes no rate-limit slot.
 *
 * @param intervalMs minimum spacing between the completion of one block and
 *        the start of the next. Defaults to 1000 ms (1 req/s).
 * @param now monotonic clock used for spacing. Injectable so tests can bind it
 *        to a virtual scheduler clock. Defaults to [TimeSource.Monotonic].
 */
class RateLimitedApiQueue(
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val now: () -> Duration = monotonicNow(TimeSource.Monotonic),
) : ApiRequestLane {
    constructor(intervalMs: Long, timeSource: TimeSource) : this(intervalMs, monotonicNow(timeSource))

    private val mutex = Mutex()
    private var lastCompletedAt: Duration? = null

    override suspend fun <T> enqueue(block: suspend () -> T): T = mutex.withLock {
        lastCompletedAt?.let { previous ->
            val elapsed = now() - previous
            val remaining = intervalMs.milliseconds - elapsed
            if (remaining > Duration.ZERO) delay(remaining)
        }

        try {
            block()
        } finally {
            // Only reached once the block has actually started, so a caller
            // canceled during the pre-request delay above does not advance
            // the spacing window.
            lastCompletedAt = now()
        }
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 1000L
    }
}

internal fun monotonicNow(timeSource: TimeSource): () -> Duration {
    val origin = timeSource.markNow()
    return { origin.elapsedNow() }
}

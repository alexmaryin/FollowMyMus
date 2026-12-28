package io.github.alexmaryin.followmymus.core.network

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Default maximum number of concurrent Cover Art Archive requests shared by
 * cover metadata fetches and UI cover image downloads.
 *
 * Cover Art Archive (and archive.org, which serves its images) has no
 * documented 1 request/second limit like MusicBrainz `/ws/2`; a small
 * concurrency bound keeps requests polite while avoiding the long stalls of a
 * fully serialized 1-second lane.
 */
const val COVER_ART_MAX_CONCURRENCY = 8

/**
 * Bounded-concurrency lane for hosts without a strict request-rate limit.
 * Runs [enqueue] blocks in the caller's coroutine; cancellation while waiting
 * for a permit drops the queued work, and cancellation in flight propagates
 * into the block.
 */
class ConcurrentApiQueue(
    maxConcurrency: Int = COVER_ART_MAX_CONCURRENCY,
) : ApiRequestLane {
    init {
        require(maxConcurrency > 0) { "maxConcurrency must be positive, was $maxConcurrency" }
    }

    private val permits = Semaphore(maxConcurrency)

    override suspend fun <T> enqueue(block: suspend () -> T): T = permits.withPermit { block() }
}

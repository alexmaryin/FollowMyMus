package io.github.alexmaryin.followmymus.core.network

import org.koin.core.annotation.Single
import kotlin.time.Duration
import kotlin.time.TimeSource

const val APP_USER_AGENT = "FollowMyMus/1.0.0 (java.ul@gmail.com)"

/**
 * Shared request lanes for MetaBrainz endpoints.
 *
 * - [musicBrainz] serializes every MusicBrainz `/ws/2` request at 1 request/second.
 * - [coverArt] bounds concurrent Cover Art Archive requests (metadata fetches
 *   and UI image downloads performed by the configured Coil
 *   [coil3.ImageLoader]) to [coverArtMaxConcurrency] without the fixed 1-second
 *   MusicBrainz spacing.
 *
 * Both lanes are independent so a held Cover Art request never blocks
 * MusicBrainz metadata requests (and vice versa).
 */
@Single
class ApiThrottles(
    intervalMs: Long = RateLimitedApiQueue.DEFAULT_INTERVAL_MS,
    coverArtMaxConcurrency: Int = COVER_ART_MAX_CONCURRENCY,
    now: () -> Duration = monotonicNow(TimeSource.Monotonic),
) {
    constructor(intervalMs: Long, timeSource: TimeSource) :
        this(intervalMs, COVER_ART_MAX_CONCURRENCY, monotonicNow(timeSource))

    val musicBrainz: ApiRequestLane = RateLimitedApiQueue(intervalMs, now)
    val coverArt: ApiRequestLane = ConcurrentApiQueue(coverArtMaxConcurrency)
}

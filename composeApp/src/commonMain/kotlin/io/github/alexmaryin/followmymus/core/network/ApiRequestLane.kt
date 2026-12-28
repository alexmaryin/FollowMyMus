package io.github.alexmaryin.followmymus.core.network

/**
 * A gate around an external API request. Implementations must run [block] in
 * the caller's coroutine so cancelling the caller drops queued work and
 * cancels the in-flight request.
 */
interface ApiRequestLane {
    suspend fun <T> enqueue(block: suspend () -> T): T
}

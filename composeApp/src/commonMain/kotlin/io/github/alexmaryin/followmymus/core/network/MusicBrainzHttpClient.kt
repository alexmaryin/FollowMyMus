package io.github.alexmaryin.followmymus.core.network

import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.network.sockets.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.milliseconds

/**
 * Builds the shared MusicBrainz/Cover Art Archive HTTP client with an explicit
 * retry/backoff policy.
 *
 * Retries 429/503/504 at most 3 times with a 3/6/9 s schedule, honors a bounded
 * numeric `Retry-After` (1..30 s) when present, and retries transient transport
 * exceptions except cancellation and timeouts. Retries execute inside the
 * caller's engine throttle block, so they hold the lane and respect spacing.
 *
 * @param engine platform HTTP engine (or a test MockEngine).
 * @param retryDelay injectable backoff delay hook, defaulting to [delay].
 */
fun buildMusicBrainzClient(
    engine: HttpClientEngine,
    retryDelay: suspend (Long) -> Unit = { delay(it.milliseconds) },
    timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
): HttpClient = HttpClient(engine) {
    install(Logging) {
        logger = object : Logger {
            override fun log(message: String) {
                println("KTOR CLIENT: $message")
            }
        }
        level = LogLevel.INFO
    }
    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        })
    }
    // HttpRequestRetry MUST be installed before HttpTimeout. Ktor applies the
    // request timeout to the whole request pipeline when Timeout is installed
    // first, which would cancel multi-attempt retry backoff (3/6/9 s, or impact
    // a 30 s Retry-After) at the 15 s request timeout. Installed in this order,
    // each retry attempt gets its own timeout.
    install(HttpRequestRetry) {
        retryIf(maxRetries = MAX_RETRIES) { _, response ->
            response.status == HttpStatusCode.TooManyRequests ||
                response.status == HttpStatusCode.ServiceUnavailable ||
                response.status == HttpStatusCode.GatewayTimeout
        }
        retryOnExceptionIf(maxRetries = MAX_RETRIES) { _, cause ->
            cause !is CancellationException &&
                cause !is HttpRequestTimeoutException &&
                cause !is ConnectTimeoutException &&
                cause !is SocketTimeoutException
        }
        delayMillis(respectRetryAfterHeader = false) { retry ->
            val retryAfterSeconds = response?.headers?.get(HttpHeaders.RetryAfter)
                ?.trim()
                ?.toLongOrNull()
            if (retryAfterSeconds != null && retryAfterSeconds in 1..MAX_RETRY_AFTER_SECONDS) {
                retryAfterSeconds * 1000L
            } else {
                retry * BASE_RETRY_DELAY_MS
            }
        }
        delay(retryDelay)
    }
    install(HttpTimeout) {
        requestTimeoutMillis = timeoutMillis
        connectTimeoutMillis = timeoutMillis
        socketTimeoutMillis = timeoutMillis
    }
}

private const val DEFAULT_TIMEOUT_MILLIS = 15000L
private const val MAX_RETRIES = 3
private const val MAX_RETRY_AFTER_SECONDS = 30L
private const val BASE_RETRY_DELAY_MS = 3000L

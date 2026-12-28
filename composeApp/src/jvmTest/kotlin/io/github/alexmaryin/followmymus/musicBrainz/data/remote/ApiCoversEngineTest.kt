package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.network.APP_USER_AGENT
import io.github.alexmaryin.followmymus.core.network.ApiThrottles
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class ApiCoversEngineTest {

    @Test
    fun `cover requests use bounded Cover Art lane concurrency, no 1s spacing, and carry User-Agent`() = runTest {
        val requestTimes = mutableListOf<Long>()
        val userAgents = mutableListOf<String?>()
        var active = 0
        var maxActive = 0
        val client = HttpClient(MockEngine { request ->
            requestTimes += testScheduler.currentTime
            userAgents += request.headers[HttpHeaders.UserAgent]
            active++
            maxActive = maxOf(maxActive, active)
            try {
                delay(10.milliseconds)
                respond(
                    content = ByteReadChannel("""{"images":[],"release":"rel-1"}"""),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } finally {
                active--
            }
        }) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false })
            }
        }
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            coverArtMaxConcurrency = 2,
            now = { testScheduler.currentTime.milliseconds },
        )
        val engine = ApiCoversEngine(
            httpClient = client,
            throttles = throttles,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val results = List(4) { index ->
            async { engine.getReleaseCovers("rel-$index") }
        }.awaitAll()

        assertEquals(4, results.size)
        assertEquals(2, maxActive, "Cover Art lane must bound concurrent requests to 2")
        assertEquals(4, requestTimes.size)
        assertTrue(
            requestTimes.max() - requestTimes.min() < 1000L,
            "Cover Art requests must not wait for the MusicBrainz 1s spacing: $requestTimes",
        )
        assertTrue(userAgents.all { it == APP_USER_AGENT })
    }
}

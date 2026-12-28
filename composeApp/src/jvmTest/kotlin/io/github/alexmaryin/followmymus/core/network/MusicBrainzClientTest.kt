package io.github.alexmaryin.followmymus.core.network

import io.ktor.client.engine.mock.*
import io.ktor.client.network.sockets.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.*
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class MusicBrainzClientTest {

    @Test
    fun `429 without Retry-After backs off 3s then 6s and succeeds`() = runTest {
        val times = mutableListOf<Long>()
        val client = buildMusicBrainzClient(retryingEngine(times) { index ->
            if (index < 2) Step.Status(HttpStatusCode.TooManyRequests) else Step.Status(HttpStatusCode.OK)
        })
        val response = client.get("https://musicbrainz.org/ws/2/artist/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(0L, 3000L, 9000L), times)
    }

    @Test
    fun `503 without Retry-After retries with 3s delay`() = runTest {
        val times = mutableListOf<Long>()
        val client = buildMusicBrainzClient(retryingEngine(times) { index ->
            if (index == 0) Step.Status(HttpStatusCode.ServiceUnavailable) else Step.Status(HttpStatusCode.OK)
        })
        val response = client.get("https://musicbrainz.org/ws/2/artist/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(0L, 3000L), times)
    }

    @Test
    fun `504 without Retry-After retries with 3s delay`() = runTest {
        val times = mutableListOf<Long>()
        val client = buildMusicBrainzClient(retryingEngine(times) { index ->
            if (index == 0) Step.Status(HttpStatusCode.GatewayTimeout) else Step.Status(HttpStatusCode.OK)
        })
        val response = client.get("https://musicbrainz.org/ws/2/artist/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(0L, 3000L), times)
    }

    @Test
    fun `503 with Retry-After waits 5s and holds the shared lane until retry completes`() = runTest {
        val times = mutableListOf<Long>()
        var requestA = 0
        val client = buildMusicBrainzClient(MockEngine { request ->
            times += testScheduler.currentTime
            if (request.url.encodedPath.endsWith("/a")) {
                requestA++
                if (requestA == 1) {
                    respond(
                        content = ByteReadChannel("{}"),
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.RetryAfter, "5"),
                    )
                } else {
                    respond(content = ByteReadChannel("{}"), status = HttpStatusCode.OK, headers = jsonHeaders)
                }
            } else {
                respond(content = ByteReadChannel("{}"), status = HttpStatusCode.OK, headers = jsonHeaders)
            }
        })
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )

        val first = async {
            throttles.musicBrainz.enqueue { client.get("https://musicbrainz.org/ws/2/a") }
        }
        runCurrent()
        val second = async {
            throttles.musicBrainz.enqueue { client.get("https://musicbrainz.org/ws/2/b") }
        }
        advanceUntilIdle()
        first.await()
        second.await()

        assertEquals(listOf(0L, 5000L, 6000L), times)
    }

    @Test
    fun `oversized non-numeric negative and zero Retry-After fall back to the schedule`() = runTest {
        listOf("86400", "abc", "-5", "0", "31").forEach { header ->
            val times = mutableListOf<Long>()
            val client = buildMusicBrainzClient(retryingEngine(times) { index ->
                if (index < 2) {
                    Step.Status(HttpStatusCode.ServiceUnavailable, mapOf(HttpHeaders.RetryAfter to header))
                } else {
                    Step.Status(HttpStatusCode.OK)
                }
            })
            val start = testScheduler.currentTime
            val response = client.get("https://musicbrainz.org/ws/2/artist/")
            assertEquals(HttpStatusCode.OK, response.status, "Retry-After=$header")
            assertEquals(listOf(0L, 3000L, 9000L), times.map { it - start }, "Retry-After=$header")
        }
    }

    @Test
    fun `max retry bound is 3 retries and 4 total attempts`() = runTest {
        val times = mutableListOf<Long>()
        val client = buildMusicBrainzClient(retryingEngine(times) {
            Step.Status(HttpStatusCode.ServiceUnavailable)
        })
        val response = client.get("https://musicbrainz.org/ws/2/artist/")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals(4, times.size)
        assertEquals(listOf(0L, 3000L, 9000L, 18000L), times)
    }

    @Test
    fun `retry backoff longer than per-attempt timeout still succeeds`() = runBlocking {
        val times = mutableListOf<Long>()
        var attempts = 0
        val client = buildMusicBrainzClient(
            engine = MockEngine {
                times += System.nanoTime()
                val index = attempts++
                if (index < 2) {
                    respond(
                        content = ByteReadChannel("{}"),
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = jsonHeaders,
                    )
                } else {
                    respond(
                        content = ByteReadChannel("{}"),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
            },
            retryDelay = { delay(200.milliseconds) },
            timeoutMillis = 300L,
        )

        val response = client.get("https://musicbrainz.org/ws/2/artist/")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(3, times.size)
    }

    @Test
    fun `timeouts and connection timeouts are not retried`() = runTest {
        val failures: List<(HttpRequestData) -> Throwable> = listOf(
            { request -> HttpRequestTimeoutException(request) },
            { ConnectTimeoutException("connect timeout") },
            { SocketTimeoutException("socket timeout") },
        )
        failures.forEach { makeFailure ->
            var attempts = 0
            val client = buildMusicBrainzClient(MockEngine { request ->
                attempts++
                throw makeFailure(request)
            })
            val thrown = assertFailsWith<Throwable> {
                client.get("https://musicbrainz.org/ws/2/artist/")
            }
            assertTrue(
                thrown is HttpRequestTimeoutException ||
                    thrown is ConnectTimeoutException ||
                    thrown is SocketTimeoutException,
                "unexpected exception ${thrown::class.simpleName}",
            )
            assertEquals(1, attempts, "timeouts must not be retried")
        }
    }

    @Test
    fun `cancellation during retry backoff stops retrying`() = runTest {
        var attempts = 0
        var thrown: Throwable? = null
        val firstAttempt = CompletableDeferred<Unit>()
        val client = buildMusicBrainzClient(MockEngine {
            attempts++
            firstAttempt.complete(Unit)
            respond(
                content = ByteReadChannel("{}"),
                status = HttpStatusCode.ServiceUnavailable,
                headers = jsonHeaders,
            )
        })
        val job = launch {
            try {
                client.get("https://musicbrainz.org/ws/2/artist/")
            } catch (t: Throwable) {
                thrown = t
            }
        }
        firstAttempt.await()
        advanceTimeBy(1000L.milliseconds)
        job.cancel()
        advanceUntilIdle()

        assertEquals(1, attempts)
        assertIs<CancellationException>(thrown)
    }

    private sealed interface Step {
        data class Status(
            val status: HttpStatusCode,
            val headers: Map<String, String> = emptyMap(),
        ) : Step

        data class ThrowableStep(val throwable: Throwable) : Step
    }

    private fun TestScope.retryingEngine(
        times: MutableList<Long>,
        next: (Int) -> Step,
    ): MockEngine = MockEngine {
        val index = times.size
        times += testScheduler.currentTime
        when (val step = next(index)) {
            is Step.Status -> respond(
                content = ByteReadChannel("{}"),
                status = step.status,
                headers = if (step.headers.isEmpty()) {
                    jsonHeaders
                } else {
                    headersOf(*step.headers.map { (k, v) -> k to listOf(v) }.toTypedArray())
                },
            )
            is Step.ThrowableStep -> throw step.throwable
        }
    }

    private companion object {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    }
}

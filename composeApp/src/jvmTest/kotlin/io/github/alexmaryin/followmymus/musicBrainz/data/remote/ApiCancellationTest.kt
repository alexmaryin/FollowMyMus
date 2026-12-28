package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.network.ApiThrottles
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ApiCancellationTest {

    @Test
    fun `cancelled getArtistById propagates cancellation instead of returning null`() = runTest {
        val (engine, started) = suspendingEngine()
        assertCancelled(started) { Result.Success(engine.getArtistById("mbid-123")) }
        assertTrue(started.isCompleted)
    }

    @Test
    fun `cancelled searchArtistsByIdBatch propagates cancellation instead of empty list`() = runTest {
        val (engine, started) = suspendingEngine()
        assertCancelled(started) { Result.Success(engine.searchArtistsByIdBatch(listOf("mbid-123"))) }
        assertTrue(started.isCompleted)
    }

    @Test
    fun `cancelled Result-returning operation propagates cancellation instead of Result Error`() = runTest {
        val (engine, started) = suspendingEngine()
        val outcome = assertCancelled(started) { engine.searchReleaseGroups("q") }
        assertIs<CancellationException>(outcome)
        assertTrue(started.isCompleted)
    }

    @Test
    fun `cancellation surfacing as SerializationException still propagates`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val parentJob = Job()
        var thrown: Throwable? = null
        val job = launch(parentJob) {
            try {
                safeCall(dispatcher) {
                    parentJob.cancel()
                    throw SerializationException("masked cancellation")
                }
            } catch (t: Throwable) {
                thrown = t
            }
        }
        advanceUntilIdle()
        job.join()
        assertIs<CancellationException>(thrown)
    }

    private suspend fun TestScope.assertCancelled(
        started: CompletableDeferred<Unit>,
        block: suspend () -> Result<*>,
    ): Throwable {
        val outcome = CompletableDeferred<Throwable>()
        val job = launch {
            try {
                block()
                outcome.complete(IllegalStateException("expected cancellation, got a result"))
            } catch (t: Throwable) {
                outcome.complete(t)
            }
        }
        advanceUntilIdle()
        started.await()
        job.cancel()
        advanceUntilIdle()
        val throwable = outcome.await()
        assertIs<CancellationException>(throwable)
        return throwable
    }

    private fun TestScope.suspendingEngine(): Pair<ApiSearchEngine, CompletableDeferred<Unit>> {
        val started = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine {
            started.complete(Unit)
            awaitCancellation()
        }) {
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    coerceInputValues = true
                    explicitNulls = false
                })
            }
        }
        val engine = ApiSearchEngine(
            httpClient = client,
            throttles = ApiThrottles(intervalMs = 0L),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        return engine to started
    }
}

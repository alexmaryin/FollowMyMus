package io.github.alexmaryin.followmymus.core.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class ApiThrottlesTest {

    @Test
    fun `MusicBrainz and Cover Art lanes are independent`() = runTest {
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val coverGate = CompletableDeferred<Unit>()
        val coverStarted = CompletableDeferred<Unit>()
        val musicBrainzStarted = CompletableDeferred<Unit>()

        val coverJob = launch {
            throttles.coverArt.enqueue {
                coverStarted.complete(Unit)
                coverGate.await()
            }
        }
        advanceUntilIdle()
        coverStarted.await()

        val musicBrainzJob = launch {
            throttles.musicBrainz.enqueue {
                musicBrainzStarted.complete(Unit)
            }
        }
        advanceUntilIdle()

        assertTrue(musicBrainzStarted.isCompleted, "MusicBrainz lane must not wait for a held Cover Art request")
        coverGate.complete(Unit)
        coverJob.join()
        musicBrainzJob.join()
    }

    @Test
    fun `Cover Art lane allows bounded concurrency without the MusicBrainz 1s spacing`() = runTest {
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            coverArtMaxConcurrency = 2,
            now = { testScheduler.currentTime.milliseconds },
        )
        val gate = CompletableDeferred<Unit>()
        val startedAt = mutableListOf<Long>()

        val jobs = List(3) {
            async {
                throttles.coverArt.enqueue {
                    startedAt += testScheduler.currentTime
                    gate.await()
                }
            }
        }
        runCurrent()

        assertEquals(listOf(0L, 0L), startedAt, "first two Cover Art requests run concurrently at t=0")

        gate.complete(Unit)
        jobs.awaitAll()

        assertEquals(listOf(0L, 0L, 0L), startedAt, "Cover Art lane must not apply MusicBrainz 1s spacing")
    }

    @Test
    fun `MusicBrainz lane still serializes requests at 1 second`() = runTest {
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val startedAt = mutableListOf<Long>()

        List(2) {
            async {
                throttles.musicBrainz.enqueue {
                    startedAt += testScheduler.currentTime
                }
            }
        }.awaitAll()

        assertEquals(listOf(0L, 1000L), startedAt)
    }
}

package io.github.alexmaryin.followmymus.musicBrainz.data.repository

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.paging.PagingDefaults
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.CoverImageDto
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.CoverArtResponse
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.enums.ImageType
import io.github.alexmaryin.followmymus.musicBrainz.domain.CoversEngine
import io.github.alexmaryin.followmymus.musicBrainz.domain.models.WorkState
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

/**
 * Pagination tests for [ApiReleasesRepository.syncReleases].
 * The full ArtistDto for any artist is at most MAX_RELEASE_PAGES * API_PAGE
 * items; this covers the happy path, a mid-sync error, a cap hit and
 * cooperative cancellation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ApiReleasesRepositoryTest {

    private val dispatcher = StandardTestDispatcher()
    private val originalMaxPages = PagingDefaults.MAX_RELEASE_PAGES

    @BeforeTest
    fun setUp() {
        PagingDefaults.MAX_RELEASE_PAGES = originalMaxPages
    }

    @AfterTest
    fun tearDown() {
        PagingDefaults.MAX_RELEASE_PAGES = originalMaxPages
    }

    private fun newRepo(
        search: FakePagingSearchEngine = FakePagingSearchEngine(),
        covers: CoversEngine = FakeCoversEngine(),
        releasesDao: RecordingReleasesDao = RecordingReleasesDao(),
        resourceDao: RecordingResourceDao = RecordingResourceDao(),
        transactionalDao: RecordingTransactionalDao = RecordingTransactionalDao(),
    ): ApiReleasesRepository =
        ApiReleasesRepository(search, covers, releasesDao, resourceDao, transactionalDao)

    /**
     * Runs [body] with a background job draining repo.Errors so that
     * `Channel.send` from the repository never blocks. Without this,
     * any `forError` branch would suspend forever in tests.
     */
    private suspend fun kotlinx.coroutines.test.TestScope.runWithErrorDrain(
        repo: ApiReleasesRepository,
        body: suspend kotlinx.coroutines.test.TestScope.() -> Unit
    ) {
        backgroundScope.launch { repo.errors.collect { /* drain */ } }
        body()
    }

    @Test
    fun `sync fetches all pages when total exceeds one page`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val repo = newRepo(search = search, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(
                successReleases(index = 50, count = 137),
                successReleases(index = 50, count = 137),
                successReleases(index = 37, count = 137),
            )
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(3, search.releasesCalls.size)
            assertEquals(listOf(0, 50, 100), search.releasesCalls.map { it.offset })
            assertEquals(50, search.releasesCalls.map { it.limit }.distinct().single())
            assertEquals(137, releaseDao.insertedReleases.size)
            assertEquals(WorkState.IDLE, repo.workState.value)
            assertEquals(137, repo.totalNetworkReleases.first())
        }
    }

    @Test
    fun `sync reports PARTIAL_SYNC when a per-page error occurs after the first page`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val repo = newRepo(search = search, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(
                successReleases(index = 50, count = 137),
                errorResult("midway 503"),
            )
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(2, search.releasesCalls.size)
            assertEquals(50, releaseDao.insertedReleases.size)
            assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
            assertEquals(137, repo.totalNetworkReleases.first())
        }
    }

    @Test
    fun `sync reports IDLE on first-page error because no work was done`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val repo = newRepo(search = search, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(errorResult("initial 500"))
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(1, search.releasesCalls.size)
            assertEquals(0, releaseDao.insertedReleases.size)
            assertEquals(WorkState.IDLE, repo.workState.value)
            assertNull(repo.totalNetworkReleases.first())
        }
    }

    @Test
    fun `sync respects MAX_RELEASE_PAGES and emits PARTIAL_SYNC on cap hit`() = runTest(dispatcher) {
        PagingDefaults.MAX_RELEASE_PAGES = 2
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val repo = newRepo(search = search, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(
                successReleases(index = 50, count = 10_000),
                successReleases(index = 50, count = 10_000),
            )
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(2, search.releasesCalls.size)
            assertEquals(100, releaseDao.insertedReleases.size)
            assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
            assertEquals(10_000, repo.totalNetworkReleases.first())
        }
    }

    @Test
    fun `sync is cooperatively cancellable between pages`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val gated = GatedPagingSearchEngine(base = search, pauseOnReleaseCall = 2)
        // bypass newRepo because the gated engine isn't a FakePagingSearchEngine
        val repoGated = ApiReleasesRepository(
            gated, FakeCoversEngine(), releaseDao,
            RecordingResourceDao(), RecordingTransactionalDao(),
        )

        backgroundScope.launch { repoGated.errors.collect { /* drain */ } }
        backgroundScope.launch { repoGated.totalNetworkReleases.collect { /* keep alive */ } }

        search.enqueueReleases(
            successReleases(index = 50, count = 10_000),
            successReleases(index = 50, count = 10_000),
            successReleases(index = 50, count = 10_000),
        )

        val job = launch {
            assertFailsWith<CancellationException> { repoGated.syncReleases("artist-1") }
        }
        advanceUntilIdle()
        // first page processed, second page is now blocked on releaseGate
        job.cancel()
        advanceUntilIdle()
        // release any still-blocked coroutines so the test scope can drain
        gated.releaseGate.complete(Unit)
        advanceUntilIdle()

        assertTrue(search.releasesCalls.size <= 2, "expected at most 2 search calls, got ${search.releasesCalls.size}")
        assertTrue(releaseDao.insertedReleases.size <= 100, "expected at most 100 inserted releases, got ${releaseDao.insertedReleases.size}")
    }

    @Test
    fun `sync fetches covers for every release when none have covers yet`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val covers = FakeCoversEngine()
        val repo = newRepo(search = search, covers = covers, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(successReleases(index = 2, count = 2))
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(listOf("rel-0", "rel-1"), covers.calls.sorted())
            assertEquals(listOf("rel-0", "rel-1"), releaseDao.coverUpdates.map { it.first }.sorted())
        }
    }

    @Test
    fun `sync skips cover fetch for releases that already have a cover`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val covers = FakeCoversEngine()
        releaseDao.idsWithCovers += "rel-1"
        val repo = newRepo(search = search, covers = covers, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(successReleases(index = 3, count = 3))
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(listOf("rel-0", "rel-2"), covers.calls.sorted())
            assertEquals(listOf("rel-0", "rel-2"), releaseDao.coverUpdates.map { it.first }.sorted())
        }
    }


    @Test
    fun `cover fetch concurrency is bounded to COVER_FETCH_CONCURRENCY coroutines`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val covers = ConcurrencyTrackingCoversEngine()
        val repo = newRepo(search = search, covers = covers, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(successReleases(index = 10, count = 10))
            repo.syncReleases("artist-1")
            advanceUntilIdle()

            assertEquals(CoversEngine.COVER_FETCH_CONCURRENCY, covers.maxActive)
            assertEquals((0 until 10).map { "rel-$it" }.sorted(), covers.completed.sorted())
            assertEquals(10, releaseDao.coverUpdates.size)
        }
    }

    @Test
    fun `non-CAA and non-HTTPS cover URLs are not persisted`() = runTest(dispatcher) {
        val rejectedUrls = listOf(
            "https://evilarchive.org/release/rel-0/front.jpg",
            "https://coverartarchive.org.evil.com/release/rel-0/front.jpg",
            "https://archive.org.evil.com/release/rel-0/front.jpg",
        )
        rejectedUrls.forEach { url ->
            val search = FakePagingSearchEngine()
            val releaseDao = RecordingReleasesDao()
            val covers = FakeCoversEngine(urlFor = { url })
            val repo = newRepo(search = search, covers = covers, releasesDao = releaseDao)
            runWithErrorDrain(repo) {
                search.enqueueReleases(successReleases(index = 1, count = 1))
                repo.syncReleases("artist-1")
                advanceUntilIdle()
            }
            assertEquals<List<Triple<String, String?, String?>>>(listOf(Triple("rel-0", null, null)), releaseDao.coverUpdates, "url=$url")
        }
    }

    @Test
    fun `http coverartarchive cover URLs are upgraded to https and persisted`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val covers = FakeCoversEngine(urlFor = { "http://coverartarchive.org/release/rel-0/front.jpg" })
        val repo = newRepo(search = search, covers = covers, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(successReleases(index = 1, count = 1))
            repo.syncReleases("artist-1")
            advanceUntilIdle()
        }
        assertEquals<List<Triple<String, String?, String?>>>(
            listOf(
                Triple(
                    "rel-0",
                    "https://coverartarchive.org/release/rel-0/front.jpg",
                    "https://coverartarchive.org/release/rel-0/front.jpg",
                )
            ),
            releaseDao.coverUpdates,
        )
    }

    @Test
    fun `allowed archive-org cover URLs are persisted`() = runTest(dispatcher) {
        val search = FakePagingSearchEngine()
        val releaseDao = RecordingReleasesDao()
        val covers = FakeCoversEngine(urlFor = { "https://ia801234.us.archive.org/1/items/x/front.jpg" })
        val repo = newRepo(search = search, covers = covers, releasesDao = releaseDao)
        runWithErrorDrain(repo) {
            search.enqueueReleases(successReleases(index = 1, count = 1))
            repo.syncReleases("artist-1")
            advanceUntilIdle()
        }
        assertEquals<List<Triple<String, String?, String?>>>(
            listOf(
                Triple(
                    "rel-0",
                    "https://ia801234.us.archive.org/1/items/x/front.jpg",
                    "https://ia801234.us.archive.org/1/items/x/front.jpg",
                )
            ),
            releaseDao.coverUpdates,
        )
    }

    private class ConcurrencyTrackingCoversEngine : CoversEngine {
        var active = 0
        var maxActive = 0
        val completed = mutableListOf<String>()

        override suspend fun getReleaseCovers(releaseId: String): Result<CoverArtResponse> {
            active++
            maxActive = maxOf(maxActive, active)
            return try {
                delay(10.milliseconds)
                completed += releaseId
                Result.Success(
                    CoverArtResponse(
                        images = listOf(
                            CoverImageDto(
                                type = ImageType.FRONT,
                                url = "https://coverartarchive.org/release/$releaseId/front.jpg",
                                thumbnails = emptyList(),
                            )
                        ),
                        release = releaseId,
                    )
                )
            } finally {
                active--
            }
        }

        override suspend fun getMediaCovers(mediaId: String): Result<CoverArtResponse> =
            getReleaseCovers(mediaId)
    }
}

package io.github.alexmaryin.followmymus.musicBrainz.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.paging.PagingDefaults
import io.github.alexmaryin.followmymus.musicBrainz.data.local.model.NewReleaseState
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.BrainzApiError
import io.github.alexmaryin.followmymus.musicBrainz.domain.models.WorkState
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchReleaseGroupResponse
import io.github.alexmaryin.followmymus.musicBrainz.domain.SearchEngine
import io.github.alexmaryin.followmymus.preferences.NewReleasesSyncProgress
import io.github.alexmaryin.followmymus.preferences.PreferenceSource
import io.github.alexmaryin.followmymus.preferences.clearNewReleasesFloor
import io.github.alexmaryin.followmymus.preferences.getAppSettings
import io.github.alexmaryin.followmymus.preferences.getNewReleasesSyncProgress
import io.github.alexmaryin.followmymus.preferences.setNewReleasesFloor
import io.github.alexmaryin.followmymus.preferences.setNewReleasesSyncProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.*
import okio.Path.Companion.toPath
import java.io.File
import kotlin.test.*
import kotlin.time.Clock

class NewReleasesRepositoryTest {

    private lateinit var tempFile: File
    private lateinit var source: PreferenceSource
    private lateinit var favoriteDao: FakeFavoriteDao
    private lateinit var search: FakePagingSearchEngine
    private lateinit var newReleasesDao: FakeNewReleasesDao
    private lateinit var covers: FakeCoversEngine
    private val originalMaxPages = PagingDefaults.MAX_RELEASE_PAGES

    @BeforeTest
    fun setUp() {
        PagingDefaults.MAX_RELEASE_PAGES = originalMaxPages
        tempFile = File.createTempFile("new_releases_test", ".preferences_pb").apply { deleteOnExit() }
        val prefs = PreferenceDataStoreFactory.createWithPath(
            produceFile = { tempFile.absolutePath.toPath() }
        )
        source = PreferenceSource(prefs)
        favoriteDao = FakeFavoriteDao()
        search = FakePagingSearchEngine()
        newReleasesDao = FakeNewReleasesDao()
        covers = FakeCoversEngine()
    }

    @AfterTest
    fun tearDown() {
        PagingDefaults.MAX_RELEASE_PAGES = originalMaxPages
        tempFile.delete()
    }

    private fun newRepo(searchEngine: SearchEngine = search): ApiNewReleasesRepository = ApiNewReleasesRepository(
        searchEngine = searchEngine,
        coversEngine = covers,
        newReleasesDao = newReleasesDao,
        favoriteDao = favoriteDao,
        preferenceSource = source,
    )

    private suspend fun awaitIdle(repo: ApiNewReleasesRepository) {
        repo.workState.first { it == WorkState.IDLE || it == WorkState.PARTIAL_SYNC }
    }

    @Test
    fun `7_2_a 30 favorites and a single-page response yields one API call, 30 UNSEEN rows, IDLE, settings updated`() = runTest {
        favoriteDao.setIds((1..30).map { "artist-$it" })
        search.enqueueReleaseGroups(successReleaseGroups(ids = (1..30).map { "rg-$it" }))

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(1, search.releaseGroupsCalls.size)
        assertEquals(30, newReleasesDao.upserted.size)
        assertTrue(newReleasesDao.upserted.all { it.state == NewReleaseState.UNSEEN })
        assertEquals(WorkState.IDLE, repo.workState.value)
        val settings = source.getAppSettings().first()
        assertEquals(Clock.System.todayIn(TimeZone.currentSystemDefault()), settings.newReleasesLastOpenedDay)
    }

    @Test
    fun `7_2_b 500 favorites issue 10 API calls in 10 batches of 50`() = runTest {
        favoriteDao.setIds((1..500).map { "artist-$it" })
        repeat(10) { i ->
            search.enqueueReleaseGroups(
                successReleaseGroups(ids = (1..50).map { "rg-${i * 50 + it}" }),
            )
        }

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(10, search.releaseGroupsCalls.size)
        assertEquals(500, newReleasesDao.upserted.size)
        assertEquals(WorkState.IDLE, repo.workState.value)
    }

    @Test
    fun `7_2_c 30 favorites with a 250-result response paginates within the batch`() = runTest {
        favoriteDao.setIds(listOf("artist-1"))
        // The repo paginates at PagingDefaults.API_PAGE (50) per call, so a
        // 250-result response takes 5 pages: offsets 0, 50, 100, 150, 200.
        repeat(4) { i ->
            search.enqueueReleaseGroups(
                successReleaseGroups(ids = (1..50).map { "rg-${i * 50 + it}" }, count = 250),
            )
        }
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = (1..50).map { "rg-4-${it}" }, count = 250),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(5, search.releaseGroupsCalls.size)
        assertEquals(listOf(0, 50, 100, 150, 200), search.releaseGroupsCalls.map { it.offset })
        assertEquals(250, newReleasesDao.upserted.size)
    }

    @Test
    fun `7_2_d pre-existing SEEN row keeps its state on a re-fetch`() = runTest {
        // Pre-load the dao with a SEEN row that the sync will re-upsert.
        newReleasesDao.upserted += newReleaseEntity("rg-1", state = NewReleaseState.SEEN)
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-1", "rg-2")),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        // The original SEEN entry is still the first row, with state=SEEN.
        val seen = newReleasesDao.upserted.first { it.id == "rg-1" }
        assertEquals(NewReleaseState.SEEN, seen.state)
    }

    @Test
    fun `7_2_e one batch error yields PARTIAL_SYNC and the floor is NOT updated`() = runTest {
        favoriteDao.setIds((1..100).map { "artist-$it" })
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = (1..50).map { "rg-1-$it" }),
            // Second batch fails.
            Result.Error(BrainzApiError.NetworkError("503")),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
        val settings = source.getAppSettings().first()
        assertNull(settings.newReleasesLastOpenedDay)
        assertNull(settings.newReleasesLastSyncCompletedAt)
    }

    @Test
    fun `7_2_g zero favorites makes no API calls, no DB writes, and settings stay empty`() = runTest {
        favoriteDao.setIds(emptyList())
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(0, search.releaseGroupsCalls.size)
        assertEquals(0, newReleasesDao.upserted.size)
        assertEquals(WorkState.IDLE, repo.workState.value)
        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `7_2_h first sync ever uses today minus 30 days as the floor`() = runTest {
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-1")))

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val expectedFloor = today.minus(30, DateTimeUnit.DAY)
        val query = search.releaseGroupsCalls.single().query
        val dateMatch = Regex("""firstreleasedate:\[(\d{4}-\d{2}-\d{2}) TO \d{4}-\d{2}-\d{2}]""").find(query)
        assertTrue(dateMatch != null, "expected `firstreleasedate:[YYYY-MM-DD TO YYYY-MM-DD]` in query, got: $query")
        val floor = LocalDate.parse(dateMatch.groupValues[1])
        assertEquals(expectedFloor, floor)
    }

    @Test
    fun `7_2_i subsequent sync uses previous floor plus one day as the new floor`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val previousFloor = today.minus(7, DateTimeUnit.DAY)
        source.setNewReleasesFloor(previousFloor, Clock.System.now())

        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-1")))

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        val expectedNewFloor = previousFloor.plus(1, DateTimeUnit.DAY)
        val query = search.releaseGroupsCalls.single().query
        val dateMatch = Regex("""firstreleasedate:\[(\d{4}-\d{2}-\d{2}) TO \d{4}-\d{2}-\d{2}]""").find(query)
        assertTrue(dateMatch != null)
        val floor = LocalDate.parse(dateMatch.groupValues[1])
        assertEquals(expectedNewFloor, floor)
    }

    @Test
    fun `7_2_j same-day re-open clamps the floor to today so the range is never inverted`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        source.setNewReleasesFloor(today, Clock.System.now())

        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-1")))

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        val query = search.releaseGroupsCalls.single().query
        val dateMatch = Regex("""firstreleasedate:\[(\d{4}-\d{2}-\d{2}) TO (\d{4}-\d{2}-\d{2})]""").find(query)
        assertTrue(dateMatch != null, "expected `firstreleasedate:[YYYY-MM-DD TO YYYY-MM-DD]` in query, got: $query")
        val start = LocalDate.parse(dateMatch.groupValues[1])
        val end = LocalDate.parse(dateMatch.groupValues[2])
        assertTrue(start <= end, "range must never invert, got [$start TO $end]")
        assertEquals(today, start, "floor must be clamped to today on same-day re-open")
        assertEquals(today, end, "end must be today")
    }

    @Test
    fun `markUnseen records the release ID in the fake DAO`() = runTest {
        val repo = newRepo()
        repo.markUnseen("rg-42")
        assertEquals(listOf("rg-42"), newReleasesDao.unseenMarks)
    }

    @Test
    fun `restoreAllDismissed increments the call counter in the fake DAO`() = runTest {
        val repo = newRepo()
        repo.restoreAllDismissed()
        assertEquals(1, newReleasesDao.restoreAllCalls)
    }

    @Test
    fun `markUnseen then restoreAllDismissed records both calls in the fake DAO`() = runTest {
        val repo = newRepo()
        repo.markUnseen("rg-1")
        repo.markUnseen("rg-2")
        repo.restoreAllDismissed()
        assertEquals(listOf("rg-1", "rg-2"), newReleasesDao.unseenMarks)
        assertEquals(1, newReleasesDao.restoreAllCalls)
    }

    @Test
    fun `7_2_k sync fetches front covers and persists the preview URL on each new release row`() = runTest {
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-1", "rg-2", "rg-3")),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(listOf("rg-1", "rg-2", "rg-3"), covers.calls)
        assertEquals(3, newReleasesDao.coverUpdates.size)
        assertEquals(
            listOf(
                "rg-1" to "https://coverartarchive.org/release/rg-1/front.jpg",
                "rg-2" to "https://coverartarchive.org/release/rg-2/front.jpg",
                "rg-3" to "https://coverartarchive.org/release/rg-3/front.jpg",
            ),
            newReleasesDao.coverUpdates.toList(),
        )
    }

    @Test
    fun `7_2_l re-sync skips cover fetch for releases that already have a cover`() = runTest {
        newReleasesDao.upserted += newReleaseEntity("rg-1", coverFrontUrl = "https://coverartarchive.org/release/rg-1/front.jpg")
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-1", "rg-2")),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(listOf("rg-2"), covers.calls)
        assertEquals(listOf("rg-2" to "https://coverartarchive.org/release/rg-2/front.jpg"), newReleasesDao.coverUpdates.toList())
    }


    @Test
    fun `3_1_short page advances offset by returned item count`() = runTest {
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = (1..40).map { "rg-$it" }, count = 120),
            successReleaseGroups(ids = (41..120).map { "rg-$it" }, count = 120),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(listOf(0, 40), search.releaseGroupsCalls.map { it.offset })
        assertEquals(120, newReleasesDao.upserted.size)
        assertEquals(WorkState.IDLE, repo.workState.value)
    }

    @Test
    fun `3_1_empty page stops pagination without another request`() = runTest {
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = emptyList(), count = 100),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(1, search.releaseGroupsCalls.size)
        assertEquals(0, search.releaseGroupsCalls.single().offset)
        assertEquals(WorkState.IDLE, repo.workState.value)
    }

    @Test
    fun `3_1_cap hit reports partial sync and never records floor`() = runTest {
        PagingDefaults.MAX_RELEASE_PAGES = 2
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = (1..50).map { "rg-a-$it" }, count = 10_000),
            successReleaseGroups(ids = (1..50).map { "rg-b-$it" }, count = 10_000),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(2, search.releaseGroupsCalls.size)
        assertEquals(listOf(0, 50), search.releaseGroupsCalls.map { it.offset })
        assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `7_2_m re-sync skips cover fetch for dismissed releases`() = runTest {
        newReleasesDao.upserted += newReleaseEntity("rg-1", state = NewReleaseState.DISMISSED)
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-1", "rg-2")),
        )

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(listOf("rg-2"), covers.calls)
        assertEquals(listOf("rg-2" to "https://coverartarchive.org/release/rg-2/front.jpg"), newReleasesDao.coverUpdates.toList())
    }


    // ─── 3.2 / 3.3 partial sync progress, clearing, UI sync ownership ─────

    @Test
    fun `3_2 clearing while a batch is suspended cancels sync with no writes and next sync uses fresh window`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        source.setNewReleasesFloor(today.minus(7, DateTimeUnit.DAY), Clock.System.now())
        favoriteDao.setIds(listOf("artist-1"))
        val gated = GatedReleaseGroupsSearchEngine(search)
        val repo = newRepo(searchEngine = gated)

        val syncJob = launch {
            try {
                repo.syncNewReleases()
            } catch (_: CancellationException) {
                // cancelled by the clear below
            }
        }
        gated.started.await()
        val beforeClear = source.getNewReleasesSyncProgress().first()
        assertNotNull(beforeClear)
        assertEquals(0, newReleasesDao.upserted.size)

        repo.clearNewReleasesFloor()
        syncJob.join()

        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)
        assertNull(source.getAppSettings().first().newReleasesLastSyncCompletedAt)
        assertNull(source.getNewReleasesSyncProgress().first())
        assertEquals(0, newReleasesDao.upserted.size)
        assertTrue(covers.calls.isEmpty())

        // Next sync starts a brand-new window (today - 30) instead of the cleared floor + 1.
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-fresh")))
        repo.syncNewReleases()
        awaitIdle(repo)
        val query = search.releaseGroupsCalls.single().query
        val dateMatch = Regex("""firstreleasedate:\[(\d{4}-\d{2}-\d{2}) TO \d{4}-\d{2}-\d{2}]""").find(query)
        assertNotNull(dateMatch)
        assertEquals(today.minus(30, DateTimeUnit.DAY), LocalDate.parse(dateMatch.groupValues[1]))
        assertNull(source.getNewReleasesSyncProgress().first())
        assertEquals(today, source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `3_3 partial sync persists completed batches and resumes only the failed batch`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val ids = (1..500).map { "artist-$it" }
        favoriteDao.setIds(ids)
        val responses = buildList {
            repeat(10) { batch ->
                if (batch == 2) add(Result.Error(BrainzApiError.ServerError("503")))
                else add(successReleaseGroups(ids = (1..50).map { "rg-$batch-$it" }))
            }
        }
        search.enqueueReleaseGroups(*responses.toTypedArray())
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
        assertEquals(10, search.releaseGroupsCalls.size)
        val progress = source.getNewReleasesSyncProgress().first()
        assertNotNull(progress)
        assertEquals(today.minus(30, DateTimeUnit.DAY), progress.floor)
        assertEquals(today, progress.endDay)
        assertEquals(
            ids.filterIndexed { index, _ -> index !in 100..149 }.toSet(),
            progress.completedArtistIds,
        )
        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)

        search.releaseGroupsCalls.clear()
        search.enqueueReleaseGroups(successReleaseGroups(ids = (1..50).map { "rg-2-$it" }))
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(1, search.releaseGroupsCalls.size)
        val query = search.releaseGroupsCalls.single().query
        assertTrue(query.contains("arid:\"artist-101\""))
        assertTrue(query.contains("arid:\"artist-150\""))
        assertFalse(query.contains("arid:\"artist-1\""))
        assertEquals(WorkState.IDLE, repo.workState.value)
        assertNull(source.getNewReleasesSyncProgress().first())
        assertEquals(today, source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `3_3 progress with a different floor is ignored and all favorites are synced`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        source.setNewReleasesFloor(today.minus(5, DateTimeUnit.DAY), Clock.System.now())
        // Computed floor is today-4; stale progress points to today-3.
        source.setNewReleasesSyncProgress(
            NewReleasesSyncProgress(
                floor = today.minus(3, DateTimeUnit.DAY),
                endDay = today,
                completedArtistIds = setOf("artist-1"),
            )
        )
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-1")))

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(1, search.releaseGroupsCalls.size)
        assertTrue(search.releaseGroupsCalls.single().query.contains("arid:\"artist-1\""))
        assertNull(source.getNewReleasesSyncProgress().first())
        assertEquals(today, source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `3_3 progress from a previous end day is ignored and the new window syncs all favorites`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        source.setNewReleasesFloor(today.minus(5, DateTimeUnit.DAY), Clock.System.now())
        // Same computed floor today-4, but end day is yesterday -> stale.
        source.setNewReleasesSyncProgress(
            NewReleasesSyncProgress(
                floor = today.minus(4, DateTimeUnit.DAY),
                endDay = today.minus(1, DateTimeUnit.DAY),
                completedArtistIds = setOf("artist-1"),
            )
        )
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-new-day")))

        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(1, search.releaseGroupsCalls.size)
        val query = search.releaseGroupsCalls.single().query
        assertTrue(query.contains("[${today.minus(4, DateTimeUnit.DAY)} TO $today]"))
        assertTrue(query.contains("arid:\"artist-1\""))
        assertEquals(today, source.getAppSettings().first().newReleasesLastOpenedDay)
        assertNull(source.getNewReleasesSyncProgress().first())
    }

    @Test
    fun `3_3 new favorite added after partial sync is included with the failed batch`() = runTest {
        val firstHundred = (1..100).map { "artist-$it" }
        favoriteDao.setIds(firstHundred)
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-b1")),
            Result.Error(BrainzApiError.ServerError("503")),
        )
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)
        val progress = source.getNewReleasesSyncProgress().first()
        assertNotNull(progress)
        assertEquals(firstHundred.take(50).toSet(), progress.completedArtistIds)

        favoriteDao.setIds((1..101).map { "artist-$it" })
        search.releaseGroupsCalls.clear()
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-b2")),
            successReleaseGroups(ids = listOf("rg-b3")),
        )
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(2, search.releaseGroupsCalls.size)
        val allQueries = search.releaseGroupsCalls.joinToString(" ") { it.query }
        assertTrue(allQueries.contains("arid:\"artist-51\""))
        assertTrue(allQueries.contains("arid:\"artist-100\""))
        assertTrue(allQueries.contains("arid:\"artist-101\""))
        assertFalse(allQueries.contains("arid:\"artist-1\""))
        assertNull(source.getNewReleasesSyncProgress().first())
    }

    @Test
    fun `3_3 empty favorites writes no progress`() = runTest {
        favoriteDao.setIds(emptyList())
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertNull(source.getNewReleasesSyncProgress().first())
        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `3_3 concurrent syncs are serialized by the mutex`() = runTest {
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = listOf("rg-1")),
            successReleaseGroups(ids = listOf("rg-2")),
        )
        val gated = GatedReleaseGroupsSearchEngine(search)
        val repo = newRepo(searchEngine = gated)

        val first = async { repo.syncNewReleases() }
        gated.started.await()
        val second = async { repo.syncNewReleases() }
        advanceUntilIdle()
        // Second caller is waiting on the mutex; no overlapping API call.
        assertEquals(1, gated.maxActive)
        gated.gate.complete(Unit)
        advanceUntilIdle()

        assertIs<Result.Success<Unit>>(first.await())
        assertIs<Result.Success<Unit>>(second.await())
        assertTrue(gated.maxActive <= 1)
        assertEquals(2, search.releaseGroupsCalls.size)
    }

    @Test
    fun `3_3 single failed batch persists window keys with empty completed set`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(Result.Error(BrainzApiError.NetworkError("503")))
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
        val progress = source.getNewReleasesSyncProgress().first()
        assertNotNull(progress)
        assertEquals(today.minus(30, DateTimeUnit.DAY), progress.floor)
        assertEquals(today, progress.endDay)
        assertTrue(progress.completedArtistIds.isEmpty())
        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `3_3 cap-truncated batch is not marked completed and floor is not advanced`() = runTest {
        PagingDefaults.MAX_RELEASE_PAGES = 2
        favoriteDao.setIds(listOf("artist-1"))
        search.enqueueReleaseGroups(
            successReleaseGroups(ids = (1..50).map { "rg-a-$it" }, count = 10_000),
            successReleaseGroups(ids = (1..50).map { "rg-b-$it" }, count = 10_000),
        )
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(WorkState.PARTIAL_SYNC, repo.workState.value)
        val progress = source.getNewReleasesSyncProgress().first()
        assertNotNull(progress)
        assertTrue(progress.completedArtistIds.isEmpty())
        assertNull(source.getAppSettings().first().newReleasesLastOpenedDay)
    }

    @Test
    fun `3_3 full success clears progress and advances the floor`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val ids = (1..100).map { "artist-$it" }
        favoriteDao.setIds(ids)
        source.setNewReleasesSyncProgress(
            NewReleasesSyncProgress(
                floor = today.minus(30, DateTimeUnit.DAY),
                endDay = today,
                completedArtistIds = ids.take(50).toSet(),
            )
        )
        search.enqueueReleaseGroups(successReleaseGroups(ids = listOf("rg-rest")))
        val repo = newRepo()
        repo.syncNewReleases()
        awaitIdle(repo)

        assertEquals(1, search.releaseGroupsCalls.size)
        assertFalse(search.releaseGroupsCalls.single().query.contains("arid:\"artist-1\""))
        assertNull(source.getNewReleasesSyncProgress().first())
        assertEquals(today, source.getAppSettings().first().newReleasesLastOpenedDay)
        assertNotNull(source.getAppSettings().first().newReleasesLastSyncCompletedAt)
    }

    private class GatedReleaseGroupsSearchEngine(
        private val base: FakePagingSearchEngine,
    ) : SearchEngine by base {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        private var gated = false
        private var active = 0
        var maxActive = 0
            private set

        override suspend fun searchReleaseGroups(query: String, offset: Int, limit: Int): Result<SearchReleaseGroupResponse> {
            active++
            maxActive = maxOf(maxActive, active)
            try {
                if (!gated) {
                    gated = true
                    started.complete(Unit)
                    gate.await()
                }
                return base.searchReleaseGroups(query, offset, limit)
            } finally {
                active--
            }
        }
    }
}

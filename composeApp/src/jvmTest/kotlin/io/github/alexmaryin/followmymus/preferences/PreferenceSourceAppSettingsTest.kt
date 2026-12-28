package io.github.alexmaryin.followmymus.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.*
import okio.Path.Companion.toPath
import java.io.File
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Instant

class PreferenceSourceAppSettingsTest {

    private lateinit var tempFile: File
    private lateinit var source: PreferenceSource

    @BeforeTest
    fun setUp() {
        tempFile = File.createTempFile("app_settings_test", ".preferences_pb").apply { deleteOnExit() }
        val prefs = PreferenceDataStoreFactory.createWithPath(
            produceFile = { tempFile.absolutePath.toPath() }
        )
        source = PreferenceSource(prefs)
    }

    @AfterTest
    fun tearDown() {
        tempFile.delete()
    }

    @Test
    fun `empty DataStore yields all-null AppSettings`() = runTest {
        val settings = source.getAppSettings().first()
        assertNull(settings.newReleasesLastOpenedDay)
        assertNull(settings.newReleasesLastSyncCompletedAt)
    }

    @Test
    fun `setNewReleasesFloor writes both keys atomically and is visible on next read`() = runTest {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val now = Clock.System.now()
        source.setNewReleasesFloor(today, now)

        val settings = source.getAppSettings().first()
        assertEquals(today, settings.newReleasesLastOpenedDay)
        assertEquals(now, settings.newReleasesLastSyncCompletedAt)
    }

    @Test
    fun `setNewReleasesFloor overwrites a previous floor and timestamp`() = runTest {
        val first = Clock.System.todayIn(TimeZone.currentSystemDefault()).minus(7, DateTimeUnit.DAY)
        val firstNow = Clock.System.now()
        source.setNewReleasesFloor(first, firstNow)

        val later = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val laterNow = Clock.System.now()
        source.setNewReleasesFloor(later, laterNow)

        val settings = source.getAppSettings().first()
        assertEquals(later, settings.newReleasesLastOpenedDay)
        assertEquals(laterNow, settings.newReleasesLastSyncCompletedAt)
    }

    @Test
    fun `floor and timestamp are exposed as the right types after a round trip`() = runTest {
        val today = LocalDate(2026, 6, 28)
        val now = Instant.parse("2026-06-28T14:23:11.482Z")
        source.setNewReleasesFloor(today, now)

        val settings = source.getAppSettings().first()
        assertEquals(today, settings.newReleasesLastOpenedDay)
        assertEquals(now, settings.newReleasesLastSyncCompletedAt)
    }


    @Test
    fun `progress round-trips read set and clear`() = runTest {
        val progress = NewReleasesSyncProgress(
            floor = LocalDate(2026, 6, 1),
            endDay = LocalDate(2026, 6, 28),
            completedArtistIds = setOf("a", "b"),
        )
        source.setNewReleasesSyncProgress(progress)
        assertEquals(progress, source.getNewReleasesSyncProgress().first())

        source.clearNewReleasesSyncProgress()
        assertNull(source.getNewReleasesSyncProgress().first())
    }

    @Test
    fun `setNewReleasesFloor clears pending progress atomically with floor and timestamp`() = runTest {
        source.setNewReleasesSyncProgress(
            NewReleasesSyncProgress(
                floor = LocalDate(2026, 6, 1),
                endDay = LocalDate(2026, 6, 28),
                completedArtistIds = setOf("a"),
            )
        )
        val day = LocalDate(2026, 6, 28)
        val now = Instant.parse("2026-06-28T14:23:11.482Z")
        source.setNewReleasesFloor(day, now)

        val settings = source.getAppSettings().first()
        assertEquals(day, settings.newReleasesLastOpenedDay)
        assertEquals(now, settings.newReleasesLastSyncCompletedAt)
        assertNull(source.getNewReleasesSyncProgress().first())
    }

    @Test
    fun `clearNewReleasesFloor removes floor timestamp and all progress keys`() = runTest {
        val day = LocalDate(2026, 6, 28)
        source.setNewReleasesFloor(day, Instant.parse("2026-06-28T14:23:11.482Z"))
        source.setNewReleasesSyncProgress(
            NewReleasesSyncProgress(
                floor = LocalDate(2026, 6, 1),
                endDay = day,
                completedArtistIds = setOf("a"),
            )
        )
        source.clearNewReleasesFloor()

        val settings = source.getAppSettings().first()
        assertNull(settings.newReleasesLastOpenedDay)
        assertNull(settings.newReleasesLastSyncCompletedAt)
        assertNull(source.getNewReleasesSyncProgress().first())
    }

    @Test
    fun `cancellation during DataStore progress write propagates`() = runTest {
        val store = SuspendingDataStore()
        val source = PreferenceSource(store)
        val outcome = CompletableDeferred<Throwable>()
        val job = launch {
            try {
                source.setNewReleasesSyncProgress(
                    NewReleasesSyncProgress(
                        floor = LocalDate(2026, 6, 1),
                        endDay = LocalDate(2026, 6, 28),
                        completedArtistIds = emptySet(),
                    )
                )
                outcome.complete(IllegalStateException("expected cancellation"))
            } catch (t: Throwable) {
                outcome.complete(t)
            }
        }
        store.started.await()
        job.cancel()
        assertIs<CancellationException>(outcome.await())
    }

    private class SuspendingDataStore : DataStore<Preferences> {
        val started = CompletableDeferred<Unit>()
        override val data: Flow<Preferences> = flowOf(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            started.complete(Unit)
            CompletableDeferred<Unit>().await()
            return transform(emptyPreferences())
        }
    }
}

package io.github.alexmaryin.followmymus

import androidx.paging.PagingData
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.start
import com.arkivanov.essenty.lifecycle.stop
import io.github.alexmaryin.followmymus.core.ErrorType
import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.musicBrainz.data.local.model.NewReleaseEntity
import io.github.alexmaryin.followmymus.musicBrainz.data.repository.FakeNewReleasesRepository
import io.github.alexmaryin.followmymus.musicBrainz.domain.NewReleasesRepository
import io.github.alexmaryin.followmymus.musicBrainz.domain.models.WorkState
import io.github.alexmaryin.followmymus.preferences.PreferenceSource
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.newReleases.domain.list.ArtistGroupKey
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.newReleases.domain.list.NewReleasesList
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.newReleases.domain.list.NewReleasesListAction
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class NewReleasesListActionTest {

    private val lifecycle = LifecycleRegistry()
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var repository: FakeNewReleasesRepository
    private lateinit var component: NewReleasesList
    private val openMediaCalls = mutableListOf<Pair<String, String>>()
    private val openArtistCalls = mutableListOf<ArtistGroupKey>()
    private val mockPrefs: PreferenceSource = mockk(relaxed = true)

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        lifecycle.start()
        repository = FakeNewReleasesRepository()
        component = NewReleasesList(
            repository = repository,
            context = DefaultComponentContext(lifecycle),
            openMedia = { id, name -> openMediaCalls += id to name },
            openArtist = { key -> openArtistCalls += key },
            preferenceSource = mockPrefs,
        )
    }

    @Test
    fun `Dismiss appends ID to dismissedIds and calls repository`() = runTest {
        component(NewReleasesListAction.Dismiss("rg-1"))

        assertEquals(listOf("rg-1"), component.state.value.dismissedIds)
        assertEquals(listOf("rg-1"), repository.dismissedCalls)
        assertTrue(component.state.value.hasDismissals)
    }

    @Test
    fun `Multiple Dismiss calls accumulate in insertion order`() = runTest {
        component(NewReleasesListAction.Dismiss("rg-1"))
        component(NewReleasesListAction.Dismiss("rg-2"))
        component(NewReleasesListAction.Dismiss("rg-3"))

        assertEquals(
            listOf("rg-1", "rg-2", "rg-3"),
            component.state.value.dismissedIds,
        )
        assertEquals(
            listOf("rg-1", "rg-2", "rg-3"),
            repository.dismissedCalls,
        )
    }

    @Test
    fun `RestoreAllDismissed clears dismissedIds and calls repository`() = runTest {
        component(NewReleasesListAction.Dismiss("rg-1"))
        component(NewReleasesListAction.Dismiss("rg-2"))

        component(NewReleasesListAction.RestoreAllDismissed)

        assertTrue(component.state.value.dismissedIds.isEmpty())
        assertFalse(component.state.value.hasDismissals)
        assertEquals(1, repository.restoreAllCalls)
    }

    @Test
    fun `UndoLastDismissal pops last ID and calls markUnseen`() = runTest {
        component(NewReleasesListAction.Dismiss("rg-1"))
        component(NewReleasesListAction.Dismiss("rg-2"))
        component(NewReleasesListAction.Dismiss("rg-3"))

        component(NewReleasesListAction.UndoLastDismissal)

        assertEquals(
            listOf("rg-1", "rg-2"),
            component.state.value.dismissedIds,
        )
        assertTrue(component.state.value.hasDismissals)
        assertEquals(listOf("rg-3"), repository.unseenCalls)
    }

    @Test
    fun `UndoLastDismissal on empty history is a no-op`() = runTest {
        component(NewReleasesListAction.UndoLastDismissal)

        assertTrue(component.state.value.dismissedIds.isEmpty())
        assertFalse(component.state.value.hasDismissals)
        assertTrue(repository.unseenCalls.isEmpty())
    }

    @Test
    fun `Multiple UndoLastDismissal pops in reverse order and clears hasDismissals`() = runTest {
        component(NewReleasesListAction.Dismiss("rg-1"))
        component(NewReleasesListAction.Dismiss("rg-2"))
        component(NewReleasesListAction.Dismiss("rg-3"))

        component(NewReleasesListAction.UndoLastDismissal)
        component(NewReleasesListAction.UndoLastDismissal)
        component(NewReleasesListAction.UndoLastDismissal)

        assertTrue(component.state.value.dismissedIds.isEmpty())
        assertFalse(component.state.value.hasDismissals)
        assertEquals(listOf("rg-3", "rg-2", "rg-1"), repository.unseenCalls)
    }

    @Test
    fun `UndoLastDismissal after RestoreAllDismissed is a no-op`() = runTest {
        component(NewReleasesListAction.Dismiss("rg-1"))
        component(NewReleasesListAction.Dismiss("rg-2"))

        component(NewReleasesListAction.RestoreAllDismissed)
        component(NewReleasesListAction.UndoLastDismissal)

        assertTrue(component.state.value.dismissedIds.isEmpty())
        assertFalse(component.state.value.hasDismissals)
        assertTrue(repository.unseenCalls.isEmpty())
        assertEquals(1, repository.restoreAllCalls)
    }

    @Test
    fun `SelectRelease calls openMedia with id and name`() = runTest {
        component(NewReleasesListAction.SelectRelease("rg-1", "Test Release"))

        assertEquals(listOf("rg-1" to "Test Release"), openMediaCalls)
    }

    @Test
    fun `SelectArtist calls openArtist with the artist group key`() = runTest {
        val key = ArtistGroupKey("artist-1", "Test Artist")
        component(NewReleasesListAction.SelectArtist(key))

        assertEquals(listOf(key), openArtistCalls)
    }

    @Test
    fun `OnMediaOpened calls repository markSeen`() = runTest {
        component(NewReleasesListAction.OnMediaOpened("rg-1"))

        assertEquals(listOf("rg-1"), repository.seenCalls)
    }

    @Test
    fun `RestoreLastMonth clears floor through repository syncs and restores all dismissed`() = runTest {
        component(NewReleasesListAction.RestoreLastMonth)

        assertEquals(1, repository.clearFloorCalls)
        assertEquals(1, repository.syncCalls)
        assertEquals(1, repository.restoreAllCalls)
    }

    @Test
    fun `page deselection cancels an in-flight sync job`() = runTest {
        val localLifecycle = LifecycleRegistry().apply { start() }
        val gatedRepository = FakeNewReleasesRepository().apply {
            syncGate = CompletableDeferred()
        }
        val localComponent = NewReleasesList(
            repository = gatedRepository,
            context = DefaultComponentContext(localLifecycle),
            openMedia = { _, _ -> },
            openArtist = { },
            preferenceSource = mockPrefs,
        )

        localComponent(NewReleasesListAction.LoadFromRemote)
        advanceUntilIdle()
        assertEquals(1, gatedRepository.syncCalls)
        assertFalse(gatedRepository.syncCancelled)

        localComponent.onPageDeselected()
        advanceUntilIdle()

        assertTrue(gatedRepository.syncCancelled)
        assertEquals(0, gatedRepository.activeSyncs)
    }

    @Test
    fun `component destroy cancels an in-flight sync job`() = runTest {
        val localLifecycle = LifecycleRegistry().apply { start() }
        val gatedRepository = FakeNewReleasesRepository().apply {
            syncGate = CompletableDeferred()
        }
        val localComponent = NewReleasesList(
            repository = gatedRepository,
            context = DefaultComponentContext(localLifecycle),
            openMedia = { _, _ -> },
            openArtist = { },
            preferenceSource = mockPrefs,
        )

        localComponent(NewReleasesListAction.LoadFromRemote)
        advanceUntilIdle()
        assertEquals(1, gatedRepository.syncCalls)

        localLifecycle.destroy()
        advanceUntilIdle()

        assertTrue(gatedRepository.syncCancelled)
        assertEquals(0, gatedRepository.activeSyncs)
    }

    @Test
    fun `STOP to START keeps one set of collectors and at most one queued sync`() = runTest {
        val localLifecycle = LifecycleRegistry().apply { start() }
        val trackingRepository = TrackingNewReleasesRepository()
        val localComponent = NewReleasesList(
            repository = trackingRepository,
            context = DefaultComponentContext(localLifecycle),
            openMedia = { _, _ -> },
            openArtist = { },
            preferenceSource = mockPrefs,
        )
        advanceUntilIdle()
        assertEquals(1, trackingRepository.workCollectors.get())
        assertEquals(1, trackingRepository.errorCollectors.get())

        localComponent(NewReleasesListAction.LoadFromRemote)
        advanceUntilIdle()
        assertEquals(1, trackingRepository.syncCalls.get())
        assertEquals(1, trackingRepository.activeSyncs.get())

        localLifecycle.stop()
        advanceUntilIdle()
        assertEquals(0, trackingRepository.workCollectors.get())
        assertEquals(0, trackingRepository.errorCollectors.get())

        localLifecycle.start()
        advanceUntilIdle()
        assertEquals(1, trackingRepository.workCollectors.get())
        assertEquals(1, trackingRepository.errorCollectors.get())

        localComponent(NewReleasesListAction.LoadFromRemote)
        advanceUntilIdle()
        assertEquals(1, trackingRepository.syncCalls.get())
        assertEquals(1, trackingRepository.maxActiveSyncs.get())
    }

    private class TrackingNewReleasesRepository : NewReleasesRepository {
        private val workDelegate = MutableStateFlow(WorkState.IDLE)
        private val errorDelegate = MutableSharedFlow<ErrorType>()
        val workCollectors = AtomicInteger(0)
        val errorCollectors = AtomicInteger(0)
        val syncCalls = AtomicInteger(0)
        val activeSyncs = AtomicInteger(0)
        val maxActiveSyncs = AtomicInteger(0)
        private val gate = CompletableDeferred<Unit>()

        @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
        override val workState: StateFlow<WorkState> = object : StateFlow<WorkState> by workDelegate {
            override suspend fun collect(collector: FlowCollector<WorkState>): Nothing {
                workCollectors.incrementAndGet()
                try {
                    workDelegate.collect(collector)
                } finally {
                    workCollectors.decrementAndGet()
                }
            }
        }

        override val errors: Flow<ErrorType> = flow {
            errorCollectors.incrementAndGet()
            try {
                errorDelegate.collect { emit(it) }
            } finally {
                errorCollectors.decrementAndGet()
            }
        }

        override fun getNewReleases(): Flow<PagingData<NewReleaseEntity>> = flowOf(PagingData.empty())

        override suspend fun syncNewReleases(): Result<Unit> {
            syncCalls.incrementAndGet()
            val active = activeSyncs.incrementAndGet()
            maxActiveSyncs.updateAndGet { maxOf(it, active) }
            try {
                gate.await()
                return Result.Success(Unit)
            } finally {
                activeSyncs.decrementAndGet()
            }
        }

        override suspend fun clearNewReleasesFloor() = Unit
        override suspend fun markSeen(releaseId: String) = Unit
        override suspend fun markDismissed(releaseId: String) = Unit
        override suspend fun markUnseen(releaseId: String) = Unit
        override suspend fun restoreAllDismissed() = Unit
    }
}

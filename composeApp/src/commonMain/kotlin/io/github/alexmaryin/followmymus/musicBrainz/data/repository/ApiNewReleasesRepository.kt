package io.github.alexmaryin.followmymus.musicBrainz.data.repository

import androidx.paging.Pager
import androidx.paging.PagingData
import io.github.alexmaryin.followmymus.core.ErrorType
import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.forError
import io.github.alexmaryin.followmymus.core.forSuccess
import io.github.alexmaryin.followmymus.core.network.toAllowedCoverUrl
import io.github.alexmaryin.followmymus.core.paging.PagingDefaults
import io.github.alexmaryin.followmymus.musicBrainz.data.local.dao.FavoriteDao
import io.github.alexmaryin.followmymus.musicBrainz.data.local.dao.NewReleasesDao
import io.github.alexmaryin.followmymus.musicBrainz.data.local.model.NewReleaseEntity
import io.github.alexmaryin.followmymus.musicBrainz.data.local.model.NewReleaseState
import io.github.alexmaryin.followmymus.musicBrainz.data.mappers.selectCover
import io.github.alexmaryin.followmymus.musicBrainz.data.mappers.selectPreview
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.ReleaseGroupDto
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.BrainzApiError
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.enums.ReleaseType
import io.github.alexmaryin.followmymus.musicBrainz.domain.CoversEngine
import io.github.alexmaryin.followmymus.musicBrainz.domain.NewReleasesRepository
import io.github.alexmaryin.followmymus.musicBrainz.domain.SearchEngine
import io.github.alexmaryin.followmymus.musicBrainz.domain.models.WorkState
import io.github.alexmaryin.followmymus.preferences.NewReleasesSyncProgress
import io.github.alexmaryin.followmymus.preferences.PreferenceSource
import io.github.alexmaryin.followmymus.preferences.clearNewReleasesFloor
import io.github.alexmaryin.followmymus.preferences.getAppSettings
import io.github.alexmaryin.followmymus.preferences.getNewReleasesSyncProgress
import io.github.alexmaryin.followmymus.preferences.setNewReleasesFloor
import io.github.alexmaryin.followmymus.preferences.setNewReleasesSyncProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import org.koin.core.annotation.Single
import kotlin.time.Clock
import kotlin.time.Instant

@Single(binds = [NewReleasesRepository::class])
class ApiNewReleasesRepository(
    private val searchEngine: SearchEngine,
    private val coversEngine: CoversEngine,
    private val newReleasesDao: NewReleasesDao,
    private val favoriteDao: FavoriteDao,
    private val preferenceSource: PreferenceSource
) : NewReleasesRepository {

    private val pager = Pager(
        config = PagingDefaults.roomConfig(),
        pagingSourceFactory = { newReleasesDao.getNewReleases() },
    )

    private val _workState = MutableStateFlow(WorkState.IDLE)
    override val workState: StateFlow<WorkState> = _workState

    private val _errors = MutableSharedFlow<ErrorType>(extraBufferCapacity = 16)
    override val errors: Flow<ErrorType> = _errors.asSharedFlow()

    private val syncMutex = Mutex()
    private val syncGeneration = MutableStateFlow(0L)
    private val activeSyncJob = MutableStateFlow<Job?>(null)

    override fun getNewReleases(): Flow<PagingData<NewReleaseEntity>> = pager.flow

    override suspend fun syncNewReleases(): Result<Unit> {
        val generation = syncGeneration.value
        return syncMutex.withLock {
            if (syncGeneration.value != generation) return@withLock Result.Success(Unit)
            val currentJob = currentCoroutineContext()[Job]
            activeSyncJob.value = currentJob
            _workState.value = WorkState.LOADING
            try {
                val inputs = readSyncInputs()
                syncBatches(inputs, generation)
                Result.Success(Unit)
            } catch (e: CancellationException) {
                _workState.value = WorkState.IDLE
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                val err = BrainzApiError.Unknown(e.message)
                _errors.tryEmit(err)
                _workState.value = WorkState.PARTIAL_SYNC
                Result.Error(err, e.message)
            } finally {
                if (activeSyncJob.value === currentJob) activeSyncJob.value = null
            }
        }
    }

    override suspend fun clearNewReleasesFloor() {
        syncGeneration.update { it + 1 }
        val job = activeSyncJob.value
        job?.cancel()
        job?.join()
        syncMutex.withLock {
            preferenceSource.clearNewReleasesFloor()
            _workState.value = WorkState.IDLE
        }
    }

    private data class SyncInputs(
        val dateFloor: LocalDate,
        val syncDate: LocalDate,
        val favoriteIds: List<String>,
    )

    private suspend fun readSyncInputs(): SyncInputs {
        val syncDate = today()
        val (settings, ids) = combine(
            preferenceSource.getAppSettings(),
            favoriteDao.getFavoriteArtistsIds(),
        ) { settings, ids -> settings to ids }.first()
        val rawFloor = settings.newReleasesLastOpenedDay
            ?.plus(1, DateTimeUnit.DAY)
            ?: syncDate.minus(30, DateTimeUnit.DAY)
        return SyncInputs(
            dateFloor = rawFloor.coerceAtMost(syncDate),
            syncDate = syncDate,
            favoriteIds = ids,
        )
    }

    private suspend fun checkSyncAllowed(generation: Long) {
        currentCoroutineContext().ensureActive()
        if (syncGeneration.value != generation) {
            throw CancellationException("New Releases sync was cleared")
        }
    }

    private suspend fun syncBatches(
        inputs: SyncInputs,
        generation: Long,
    ) {
        // Empty case: early return with no API call, no DB/DataStore write.
        if (inputs.favoriteIds.isEmpty()) {
            _workState.value = WorkState.IDLE
            return
        }

        val stored = preferenceSource.getNewReleasesSyncProgress().first()
        val completedIds = if (stored != null &&
            stored.floor == inputs.dateFloor &&
            stored.endDay == inputs.syncDate
        ) {
            stored.completedArtistIds
        } else {
            emptySet()
        }

        val targets = inputs.favoriteIds.filter { it !in completedIds }
        if (targets.isEmpty()) {
            checkSyncAllowed(generation)
            preferenceSource.setNewReleasesFloor(inputs.syncDate, nowInstant())
            _workState.value = WorkState.IDLE
            return
        }

        var completed = completedIds
        // Persist the window keys before fetching so a sync where every batch
        // fails still records the window with an empty completed set.
        checkSyncAllowed(generation)
        preferenceSource.setNewReleasesSyncProgress(
            NewReleasesSyncProgress(
                floor = inputs.dateFloor,
                endDay = inputs.syncDate,
                completedArtistIds = completed,
            )
        )

        var partial = false
        for (batch in targets.chunked(BATCH_SIZE)) {
            checkSyncAllowed(generation)
            when (val outcome = fetchAndPersistBatch(batch, inputs.dateFloor, inputs.syncDate, generation)) {
                BatchOutcome.Complete -> {
                    checkSyncAllowed(generation)
                    completed = completed + batch
                    preferenceSource.setNewReleasesSyncProgress(
                        NewReleasesSyncProgress(
                            floor = inputs.dateFloor,
                            endDay = inputs.syncDate,
                            completedArtistIds = completed,
                        )
                    )
                }

                BatchOutcome.Truncated -> partial = true

                is BatchOutcome.Failed -> {
                    _errors.tryEmit(outcome.error.type)
                    partial = true
                }
            }
        }

        if (partial) {
            _workState.value = WorkState.PARTIAL_SYNC
        } else {
            checkSyncAllowed(generation)
            preferenceSource.setNewReleasesFloor(inputs.syncDate, nowInstant())
            _workState.value = WorkState.IDLE
        }
    }

    private sealed interface BatchOutcome {
        data object Complete : BatchOutcome
        data object Truncated : BatchOutcome
        data class Failed(val error: Result.Error) : BatchOutcome
    }

    private suspend fun fetchAndPersistBatch(
        batch: List<String>,
        floor: LocalDate,
        syncDate: LocalDate,
        generation: Long,
    ): BatchOutcome {
        val query = buildQuery(floor, syncDate, batch)
        var offset = 0
        var pageIndex = 0
        var totalCount = 0
        while (pageIndex < PagingDefaults.MAX_RELEASE_PAGES) {
            checkSyncAllowed(generation)
            val pageResult = searchEngine.searchReleaseGroups(query, offset, PagingDefaults.API_PAGE)
            pageIndex++
            when (pageResult) {
                is Result.Error -> return BatchOutcome.Failed(pageResult)
                is Result.Success -> {
                    val page = pageResult.value
                    totalCount = page.count
                    if (page.releaseGroups.isEmpty()) return BatchOutcome.Complete
                    checkSyncAllowed(generation)
                    newReleasesDao.upsertNewReleases(
                        page.releaseGroups.toNewReleaseEntities(nowInstant()),
                    )
                    val skipIds = newReleasesDao
                        .getIdsSkippingCoverFetch(page.releaseGroups.map { it.id })
                        .toSet()
                    fetchPageCovers(page.releaseGroups.filter { it.id !in skipIds }, generation)
                    offset += page.releaseGroups.size
                    if (offset >= page.count) return BatchOutcome.Complete
                }
            }
        }
        return if (offset >= totalCount) BatchOutcome.Complete else BatchOutcome.Truncated
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun fetchPageCovers(
        releases: List<ReleaseGroupDto>,
        generation: Long,
    ) {
        releases
            .asFlow()
            .flatMapMerge(concurrency = CoversEngine.COVER_FETCH_CONCURRENCY) { release ->
                flow { emit(coversEngine.getReleaseCovers(release.id) to release) }
            }
            .collect { (result, release) ->
                checkSyncAllowed(generation)
                result.forSuccess { coverDto ->
                    val previewUrl = coverDto.images.selectCover { selectPreview() }?.toAllowedCoverUrl()
                    newReleasesDao.updateCoverFrontUrl(release.id, previewUrl)
                }
                result.forError { error ->
                    _errors.tryEmit(error.type)
                }
            }
    }

    /**
     * The search index field is `firstreleasedate` (no hyphens); the response
     * field on the wire is `first-release-date` (kebab-case). Only the index
     * field is legal in the `query=` parameter.
     */
    private fun buildQuery(
        floor: LocalDate,
        endDay: LocalDate,
        batch: List<String>,
    ): String = batch.joinToString(
        prefix = "firstreleasedate:[$floor TO $endDay] AND (",
        separator = " OR ",
        postfix = ")",
        transform = { "arid:\"$it\"" },
    )

    /**
     * Attribute each release-group to the first `artist-credit` whose id is in
     * the user's favorites set, falling back to the first credit overall (so
     * a collaboration between a favorite and a non-favorite artist is
     * attributed to the favorite one). Releases with no artist credit at
     * all are skipped — they can't be denormalized safely.
     */
    private fun List<ReleaseGroupDto>.toNewReleaseEntities(
        now: Instant
    ): List<NewReleaseEntity> = mapNotNull { dto ->

        NewReleaseEntity(
            id = dto.id,
            artistId = dto.artistCredit.first().artist.id,
            artistName = dto.artistCredit.first().artist.name,
            title = dto.title,
            disambiguation = dto.disambiguation,
            firstReleaseDate = dto.firstReleaseDate?.toString(),
            primaryType = dto.primaryType ?: ReleaseType.OTHER,
            secondaryTypes = dto.secondaryTypes
                .joinToString(",")
                .takeIf(String::isNotEmpty),
            coverFrontUrl = null,
            state = NewReleaseState.UNSEEN,
            discoveredAt = now,
        )
    }

    override suspend fun markSeen(releaseId: String) {
        newReleasesDao.markSeen(releaseId)
    }

    override suspend fun markDismissed(releaseId: String) {
        newReleasesDao.markDismissed(releaseId)
    }

    override suspend fun markUnseen(releaseId: String) {
        newReleasesDao.markUnseen(releaseId)
    }

    override suspend fun restoreAllDismissed() {
        newReleasesDao.restoreAllDismissed()
    }

    private fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())
    private fun nowInstant(): Instant = Clock.System.now()

    companion object {
        const val BATCH_SIZE = 50
    }
}

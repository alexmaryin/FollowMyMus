package io.github.alexmaryin.followmymus.musicBrainz.data.repository

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.musicBrainz.data.local.dao.SyncDao
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.ArtistDto
import io.github.alexmaryin.followmymus.musicBrainz.domain.LocalDbRepository
import io.github.alexmaryin.followmymus.musicBrainz.domain.SearchEngine
import io.github.alexmaryin.followmymus.musicBrainz.domain.models.RemoteSyncStatus
import io.github.alexmaryin.followmymus.supabase.domain.SupabaseDb
import io.github.alexmaryin.followmymus.supabase.domain.model.ArtistRemoteEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ApiSyncRepositoryTest {

    private val syncDao = mockk<SyncDao>()
    private val supabaseDb = mockk<SupabaseDb>()
    private val searchEngine = mockk<SearchEngine>()
    private val dbRepository = mockk<LocalDbRepository>()

    private fun mbid(n: Int): String =
        "00000000-0000-0000-0000-${n.toString(16).padStart(12, '0')}"

    private fun repo() = ApiSyncRepository(syncDao, supabaseDb, searchEngine, dbRepository)

    private suspend fun stubEmptyLocal() {
        coEvery { syncDao.getArtistsIdsPendingRemove() } returns emptyList()
        coEvery { syncDao.getIdsToPushAsList() } returns emptyList()
        coEvery { syncDao.getIdsAsList() } returns emptyList()
        coEvery { syncDao.hasPendingActions() } returns false
        coEvery { dbRepository.bulkInsertArtists(any(), any()) } just runs
    }

    @Test
    fun `invalid remote artist ids are skipped before querying and reported as error`() = runTest {
        stubEmptyLocal()
        val valid = mbid(1)
        coEvery { supabaseDb.getRemoteFavoritesArtists() } returns Result.Success(
            setOf(
                ArtistRemoteEntity(valid),
                ArtistRemoteEntity("not-a-mbid"),
                ArtistRemoteEntity("00000000-0000-0000-0000-00000000000"),
            )
        )
        coEvery { searchEngine.fetchArtistsById(any()) } returns Result.Success(emptyList())

        val repository = repo()
        repository.syncRemote()

        coVerify(exactly = 1) { searchEngine.fetchArtistsById(match { it == listOf(valid) }) }
        val status = repository.syncStatus.value
        assertIs<RemoteSyncStatus.Error>(status)
        assertTrue(status.errors.isNotEmpty())
    }

    @Test
    fun `remote sync queries at most 5000 ids and reports an error for excess`() = runTest {
        stubEmptyLocal()
        val remote = (1..5001).map { ArtistRemoteEntity(mbid(it)) }.toSet()
        coEvery { supabaseDb.getRemoteFavoritesArtists() } returns Result.Success(remote)
        val requested = mutableListOf<String>()
        coEvery { searchEngine.fetchArtistsById(any()) } answers {
            requested += firstArg<List<String>>()
            Result.Success(emptyList())
        }

        val repository = repo()
        repository.syncRemote()

        assertEquals(5000, requested.size)
        assertEquals(5000, requested.distinct().size)
        assertTrue(requested.size <= 5000)
        val status = repository.syncStatus.value
        assertIs<RemoteSyncStatus.Error>(status)
        assertTrue(status.errors.isNotEmpty())
    }

    @Test
    fun `valid remote ids are fetched and inserted without error status`() = runTest {
        stubEmptyLocal()
        val valid = mbid(1)
        coEvery { supabaseDb.getRemoteFavoritesArtists() } returns Result.Success(setOf(ArtistRemoteEntity(valid)))
        val dto = ArtistDto(
            id = valid,
            type = null,
            score = null,
            name = "Artist",
            sortName = "Artist",
            area = null,
            beginArea = null,
            disambiguation = null,
            lifeSpan = null,
            releaseCount = 0,
            releases = emptyList(),
        )
        coEvery { searchEngine.fetchArtistsById(any()) } returns Result.Success(listOf(dto))

        repo().syncRemote()

        coVerify(exactly = 1) { searchEngine.fetchArtistsById(match { it == listOf(valid) }) }
        coVerify(exactly = 1) { dbRepository.bulkInsertArtists(match { it.size == 1 }, any()) }
    }
}

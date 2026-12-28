package io.github.alexmaryin.followmymus.musicBrainz.data.repository

import androidx.paging.PagingSource
import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.paging.NetworkPagingCount
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.ArtistDto
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchArtistResponse
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchMediaResponse
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchReleaseGroupResponse
import io.github.alexmaryin.followmymus.musicBrainz.domain.SearchEngine
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.artists.domain.models.Artist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertIs

class ArtistsPagingSourceTest {

    @Test
    fun `cancelled load propagates CancellationException instead of LoadResult Error`() = runTest {
        val started = CompletableDeferred<Unit>()
        val source = ArtistsPagingSource(
            searchEngine = SuspendingSearchEngine(started),
            query = "radiohead",
            count = NetworkPagingCount(),
        )
        val outcome = CompletableDeferred<Throwable>()
        val job = launch {
            try {
                source.load(PagingSource.LoadParams.Refresh(key = null, loadSize = 50, placeholdersEnabled = false))
                outcome.complete(IllegalStateException("expected cancellation"))
            } catch (t: Throwable) {
                outcome.complete(t)
            }
        }
        advanceUntilIdle()
        job.cancel()
        advanceUntilIdle()
        assertIs<CancellationException>(outcome.await())
    }

    private class SuspendingSearchEngine(
        private val started: CompletableDeferred<Unit>,
    ) : SearchEngine {
        override suspend fun searchArtists(query: String, offset: Int, limit: Int): SearchArtistResponse {
            started.complete(Unit)
            awaitCancellation()
        }

        override fun getArtistFromCache(artistId: String): ArtistDto? = null
        override suspend fun fetchArtistsById(ids: List<String>): Result<List<ArtistDto>> = error("unused")
        override suspend fun getArtistById(artistId: String): Artist? = error("unused")
        override suspend fun searchArtistsByIdBatch(ids: List<String>): List<ArtistDto> = error("unused")
        override suspend fun searchReleases(artistId: String, offset: Int, limit: Int): Result<ArtistDto> = error("unused")
        override suspend fun searchMedia(releaseId: String, offset: Int, limit: Int): Result<SearchMediaResponse> = error("unused")
        override suspend fun searchReleaseGroups(
            query: String,
            offset: Int,
            limit: Int,
        ): Result<SearchReleaseGroupResponse> = error("unused")
    }
}

package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.network.APP_USER_AGENT
import io.github.alexmaryin.followmymus.core.network.ApiThrottles
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.CoverArtResponse
import io.github.alexmaryin.followmymus.musicBrainz.domain.CoversEngine
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import org.koin.core.annotation.Single

@Single(binds = [CoversEngine::class])
class ApiCoversEngine(
    private val httpClient: HttpClient,
    private val throttles: ApiThrottles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CoversEngine {
    private suspend fun getCovers(url: String): Result<CoverArtResponse> = safeCall(ioDispatcher) {
        throttles.coverArt.enqueue {
            val response: CoverArtResponse =
                httpClient.get(url) {
                    url {
                        parameters.append("fmt", "json")
                    }
                    headers {
                        append("User-Agent", APP_USER_AGENT)
                    }
                }.body()
            response
        }
    }

    override suspend fun getReleaseCovers(releaseId: String): Result<CoverArtResponse> =
        getCovers("${CoversEngine.COVER_ART_RELEASE_URL}/$releaseId")


    override suspend fun getMediaCovers(mediaId: String): Result<CoverArtResponse> =
        getCovers("${CoversEngine.COVER_ART_MEDIA_URL}/$mediaId")
}

package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.network.APP_USER_AGENT
import io.github.alexmaryin.followmymus.core.network.ApiThrottles
import io.github.alexmaryin.followmymus.musicBrainz.data.mappers.toArtist
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.ArtistDto
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchArtistResponse
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchMediaResponse
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.SearchReleaseGroupResponse
import io.github.alexmaryin.followmymus.musicBrainz.domain.SearchEngine
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.artists.domain.models.Artist
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlinx.coroutines.*
import org.koin.core.annotation.Single

@Single(binds = [SearchEngine::class])
class ApiSearchEngine(
    private val httpClient: HttpClient,
    private val throttles: ApiThrottles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SearchEngine {

    val artistCache = mutableMapOf<String, ArtistDto>()

    private suspend fun <T> throttled(block: suspend () -> T): T =
        throttles.musicBrainz.enqueue(block)

    override suspend fun searchArtists(query: String, offset: Int, limit: Int): SearchArtistResponse {
        return withContext(ioDispatcher) {
            throttled {
                val body: SearchArtistResponse = httpClient.get("${SearchEngine.MB_BASE_URL}/artist/") {
                    url {
                        parameters.append("query", query.surroundWithQuotation())
                        parameters.append("fmt", "json")
                        parameters.append("offset", offset.toString())
                        parameters.append("limit", limit.toString())
                    }
                    headers {
                        append("User-Agent", APP_USER_AGENT)
                    }
                }.body()
                if (artistCache.size > SearchEngine.LIMIT * 2) artistCache.clear()
                artistCache.putAll(body.artists.associateBy { it.id })
                body
            }
        }
    }

    override fun getArtistFromCache(artistId: String): ArtistDto? = artistCache[artistId]

    override suspend fun fetchArtistsById(ids: List<String>) = safeCall(ioDispatcher) {
        throttled {
            val response: SearchArtistResponse = httpClient.get("${SearchEngine.MB_BASE_URL}/artist/") {
                url {
                    parameters.append("query", ids.toArtistIdsQuery())
                    parameters.append("fmt", "json")
                }
                headers {
                    append("User-Agent", APP_USER_AGENT)
                }
            }.body()
            response.artists
        }
    }

    override suspend fun searchReleases(artistId: String, offset: Int, limit: Int) = safeCall(ioDispatcher) {
        throttled {
            val response: ArtistDto = httpClient.get("${SearchEngine.MB_BASE_URL}/artist/$artistId/") {
                url {
                    parameters.append("inc", "url-rels+release-groups")
                    parameters.append("fmt", "json")
                    parameters.append("offset", offset.toString())
                    parameters.append("limit", limit.toString())
                }
                headers {
                    append("User-Agent", APP_USER_AGENT)
                }
            }.body()
            response
        }
    }

    override suspend fun searchMedia(releaseId: String, offset: Int, limit: Int): Result<SearchMediaResponse> = safeCall(ioDispatcher) {
        throttled {
            val response: SearchMediaResponse = httpClient.get("${SearchEngine.MB_BASE_URL}/release/") {
                url {
                    parameters.append("release-group", releaseId)
                    parameters.append("inc", "media+recordings+url-rels")
                    parameters.append("fmt", "json")
                    parameters.append("offset", offset.toString())
                    parameters.append("limit", limit.toString())
                }
                headers {
                    append("User-Agent", APP_USER_AGENT)
                }
            }.body()
            response
        }
    }

    override suspend fun getArtistById(artistId: String): Artist? {
        val result = safeCall(ioDispatcher) {
            throttled {
                val dto: ArtistDto = httpClient.get("${SearchEngine.MB_BASE_URL}/artist/$artistId/") {
                    url {
                        parameters.append("inc", "url-rels+release-groups")
                        parameters.append("fmt", "json")
                    }
                    headers {
                        append("User-Agent", APP_USER_AGENT)
                    }
                }.body()
                dto
            }
        }
        val dto = when (result) {
            is Result.Success -> result.value
            is Result.Error -> return null
        }
        artistCache[dto.id] = dto
        return dto.toArtist(isFavorite = false)
    }

    override suspend fun searchArtistsByIdBatch(ids: List<String>): List<ArtistDto> {
        val sorted = ids.sorted()
        val artists = try {
            withContext(ioDispatcher) {
                throttled {
                    val response: SearchArtistResponse = httpClient.get("${SearchEngine.MB_BASE_URL}/artist/") {
                        url {
                            parameters.append("query", sorted.toArtistIdsQuery())
                            parameters.append("limit", SearchEngine.BATCH_LIMIT.toString())
                            parameters.append("fmt", "json")
                        }
                        headers {
                            append("User-Agent", APP_USER_AGENT)
                        }
                    }.body()
                    response.artists
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            emptyList()
        }
        artistCache.putAll(artists.associateBy { it.id })
        return artists
    }

    override suspend fun searchReleaseGroups(
        query: String,
        offset: Int,
        limit: Int,
    ): Result<SearchReleaseGroupResponse> = safeCall(ioDispatcher) {
        throttled {
            val response: SearchReleaseGroupResponse = httpClient.get("${SearchEngine.MB_BASE_URL}/release-group/") {
                url {
                    parameters.append("query", query)
                    parameters.append("fmt", "json")
                    parameters.append("offset", offset.toString())
                    parameters.append("limit", limit.toString())
                }
                headers {
                    append("User-Agent", APP_USER_AGENT)
                }
            }.body()
            response
        }
    }

    private fun String.surroundWithQuotation() = "\"$this\""

    private fun List<String>.toArtistIdsQuery() = joinToString(
        transform = { "arid:" + it.surroundWithQuotation() },
        separator = " OR "
    )
}

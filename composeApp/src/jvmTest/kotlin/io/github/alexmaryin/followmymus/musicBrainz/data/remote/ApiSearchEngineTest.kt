package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.network.APP_USER_AGENT
import io.github.alexmaryin.followmymus.core.network.ApiThrottles
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.utils.io.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class ApiSearchEngineTest {

    @Test
    fun `getArtistById returns Artist on 200`() = runTest {
        val engine = engineFor()
        val result = engine.getArtistById("mbid-123")
        assertNotNull(result)
        assertEquals("mbid-123", result.id)
        assertEquals("Test Artist", result.name)
    }

    @Test
    fun `getArtistById returns null on 404`() = runTest {
        val result = engineFor().getArtistById("unknown-id")
        assertNull(result)
    }

    @Test
    fun `getArtistById returns null on network error`() = runTest {
        val result = engineFor().getArtistById("no-conn")
        assertNull(result)
    }

    @Test
    fun `searchArtistsByIdBatch returns dtos and caches them`() = runTest {
        val engine = engineFor()
        val mbid1 = "mbid-batch-1"
        val mbid2 = "mbid-batch-2"

        val result = engine.searchArtistsByIdBatch(listOf(mbid2, mbid1))
        assertEquals(2, result.size)
        assertEquals(mbid1, result[0].id)
        assertEquals(mbid2, result[1].id)

        val cached = engine.getArtistFromCache(mbid1)
        assertNotNull(cached)
    }

    @Test
    fun `every search engine operation is throttled through the shared lane and carries User-Agent`() = runTest {
        val requestTimes = mutableListOf<Long>()
        val userAgents = mutableListOf<String?>()
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val engine = ApiSearchEngine(
            httpClient = newClient(
                onRequest = { request ->
                    requestTimes += testScheduler.currentTime
                    userAgents += request.headers[HttpHeaders.UserAgent]
                },
            ),
            throttles = throttles,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        engine.searchArtists("radiohead")
        engine.fetchArtistsById(listOf("mbid-batch-1"))
        engine.searchReleases("mbid-123")
        engine.searchMedia("rel-1")
        engine.getArtistById("mbid-123")
        engine.searchArtistsByIdBatch(listOf("mbid-batch-1"))
        engine.searchReleaseGroups("firstreleasedate:[2026-01-01 TO 2026-02-01]")

        assertEquals(7, requestTimes.size)
        requestTimes.zipWithNext { a, b ->
            assertTrue(b - a >= 1000L, "expected >=1000ms spacing, got ${b - a}ms")
        }
        assertTrue(userAgents.all { it == APP_USER_AGENT }, "all requests must carry app User-Agent: $userAgents")
    }

    @Test
    fun `concurrent operations from different features share the lane and never overlap`() = runTest {
        val requestStarts = mutableListOf<Long>()
        val throttles = ApiThrottles(
            intervalMs = 1000L,
            now = { testScheduler.currentTime.milliseconds },
        )
        val engine = ApiSearchEngine(
            httpClient = newClient(onRequest = { requestStarts += testScheduler.currentTime }),
            throttles = throttles,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        listOf(
            async { engine.searchArtists("radiohead") },
            async { engine.searchReleaseGroups("firstreleasedate:[2026-01-01 TO 2026-02-01]") },
        ).awaitAll()

        assertEquals(2, requestStarts.size)
        assertTrue(requestStarts[1] - requestStarts[0] >= 1000L)
    }

    private fun engineFor(): ApiSearchEngine = ApiSearchEngine(
        httpClient = newClient(),
        throttles = ApiThrottles(intervalMs = 1L),
    )

    private companion object {
        private const val ARTIST_BODY = """
            {
              "id": "mbid-123",
              "name": "Test Artist",
              "sort-name": "Test Artist",
              "release-count": 0
            }
        """

        private const val BATCH_BODY = """
            {
              "created": "2026-07-01T12:00:00Z",
              "count": 2,
              "offset": 0,
              "artists": [
                { "id": "mbid-batch-1", "name": "Batch 1", "sort-name": "Batch 1", "release-count": 0 },
                { "id": "mbid-batch-2", "name": "Batch 2", "sort-name": "Batch 2", "release-count": 0 }
              ]
            }
        """

        private const val SEARCH_ARTIST_BODY = BATCH_BODY

        private const val MEDIA_BODY = """
            {
              "release-count": 0,
              "release-offset": 0,
              "releases": []
            }
        """

        private const val RELEASE_GROUP_BODY = """
            {
              "count": 0,
              "offset": 0,
              "release-groups": []
            }
        """

        private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

        fun newClient(onRequest: ((io.ktor.client.request.HttpRequestData) -> Unit)? = null): HttpClient =
            HttpClient(MockEngine { request ->
                onRequest?.invoke(request)
                when {
                    request.url.encodedPath.endsWith("/artist/mbid-123/") ||
                        request.url.encodedPath.endsWith("/artist/mbid-batch-1/") ->
                        respond(content = ByteReadChannel(ARTIST_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.endsWith("/artist/unknown-id/") ->
                        respondError(HttpStatusCode.NotFound)
                    request.url.encodedPath.endsWith("/artist/no-conn/") ->
                        respondError(HttpStatusCode.InternalServerError)
                    request.url.encodedPath.endsWith("/artist/") &&
                        request.url.parameters["limit"] == "100" ->
                        respond(content = ByteReadChannel(BATCH_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.endsWith("/artist/") &&
                        (request.url.parameters["query"] ?: "").contains("arid:") ->
                        respond(content = ByteReadChannel(BATCH_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.endsWith("/artist/") ->
                        respond(content = ByteReadChannel(SEARCH_ARTIST_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.endsWith("/artist/mbid-123/") ||
                        request.url.encodedPath.endsWith("/artist/mbid-404/") ->
                        respond(content = ByteReadChannel(ARTIST_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.contains("/artist/") &&
                        request.url.encodedPath.endsWith("/") ->
                        respond(content = ByteReadChannel(ARTIST_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.endsWith("/release/") ->
                        respond(content = ByteReadChannel(MEDIA_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    request.url.encodedPath.endsWith("/release-group/") ->
                        respond(content = ByteReadChannel(RELEASE_GROUP_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                    else -> respondError(HttpStatusCode.NotFound)
                }
            }) {
                install(ContentNegotiation) {
                    json(Json {
                        ignoreUnknownKeys = true
                        coerceInputValues = true
                        explicitNulls = false
                    })
                }
            }
    }
}

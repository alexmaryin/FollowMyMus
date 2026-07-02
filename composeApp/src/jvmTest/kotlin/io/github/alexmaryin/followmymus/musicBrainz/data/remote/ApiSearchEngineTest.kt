package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.network.RateLimitedApiQueue
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ApiSearchEngineTest {

    private val queue = RateLimitedApiQueue(intervalMs = 1L)
    private val engine = ApiSearchEngine(newClient(), queue)

    @AfterTest
    fun tearDown() {
        queue.cancel()
    }

    @Test
    fun `getArtistById returns Artist on 200`() = runBlocking<Unit> {
        val result = engine.getArtistById("mbid-123")
        assertNotNull(result)
        assertEquals("mbid-123", result.id)
        assertEquals("Test Artist", result.name)
    }

    @Test
    fun `getArtistById returns null on 404`() = runBlocking<Unit> {
        val result = engine.getArtistById("unknown-id")
        assertNull(result)
    }

    @Test
    fun `getArtistById returns null on network error`() = runBlocking<Unit> {
        val result = engine.getArtistById("no-conn")
        assertNull(result)
    }

    @Test
    fun `searchArtistsByIdBatch returns dtos and caches them`() = runBlocking<Unit> {
        val mbid1 = "mbid-batch-1"
        val mbid2 = "mbid-batch-2"

        val result = engine.searchArtistsByIdBatch(listOf(mbid2, mbid1))
        assertEquals(2, result.size)
        assertEquals(mbid1, result[0].id)
        assertEquals(mbid2, result[1].id)

        val cached = engine.getArtistFromCache(mbid1)
        assertNotNull(cached)
    }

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

        private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

        fun newClient(): HttpClient = HttpClient(MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/artist/mbid-123/") ->
                    respond(content = ByteReadChannel(ARTIST_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
                request.url.encodedPath.endsWith("/artist/unknown-id/") ->
                    respondError(HttpStatusCode.NotFound)
                request.url.encodedPath.endsWith("/artist/no-conn/") ->
                    respondError(HttpStatusCode.InternalServerError)
                request.url.encodedPath.endsWith("/artist/") ->
                    respond(content = ByteReadChannel(BATCH_BODY), status = HttpStatusCode.OK, headers = jsonHeaders)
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

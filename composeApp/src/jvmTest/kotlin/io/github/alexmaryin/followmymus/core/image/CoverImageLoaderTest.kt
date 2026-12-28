package io.github.alexmaryin.followmymus.core.image

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.compose.AsyncImage
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.github.alexmaryin.followmymus.core.network.APP_USER_AGENT
import io.github.alexmaryin.followmymus.core.network.ApiThrottles
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.ApiCoversEngine
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
class CoverImageLoaderTest {

    private val pngBytes: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAFgwJ/lZK3WQAAAABJRU5ErkJggg=="
    )

    @AfterTest
    fun tearDown() {
        SingletonImageLoader.reset()
    }

    private fun uniqueUrl(path: String): String =
        "https://coverartarchive.org/${UUID.randomUUID()}/$path"

    private fun MockRequestHandleScope.pngResponse() = respond(
        content = ByteReadChannel(pngBytes),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "image/png"),
    )

    @Test
    fun `UI cover image request carries User-Agent through the shared lane`() = runBlocking {
        val userAgents = mutableListOf<String?>()
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += request.url.toString()
            userAgents += request.headers[HttpHeaders.UserAgent]
            pngResponse()
        }
        val throttles = ApiThrottles(intervalMs = 0L)
        val loader = CoverImageLoaderFactory(throttles).create(PlatformContext.INSTANCE, engine)

        val result = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(uniqueUrl("front.png")).build())

        assertIs<SuccessResult>(result)
        assertEquals(1, requests.size)
        assertEquals(listOf<String?>(APP_USER_AGENT), userAgents)
    }

    @Test
    fun `non-CAA and non-HTTPS URLs are rejected before any request`() = runBlocking {
        val urls = listOf(
            "http://coverartarchive.org/start.png",
            "https://evilarchive.org/start.png",
            "https://coverartarchive.org.evil.com/start.png",
            "https://archive.org.evil.com/start.png",
        )
        val requested = mutableListOf<String>()
        val factory = CoverImageLoaderFactory(ApiThrottles(intervalMs = 0L))

        urls.forEach { url ->
            val loader = factory.create(
                PlatformContext.INSTANCE,
                MockEngine { request ->
                    requested += request.url.toString()
                    pngResponse()
                },
            )
            val result = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build())
            assertIs<ErrorResult>(result, "url=$url")
        }
        assertTrue(requested.isEmpty(), "no request should be issued for rejected URLs: $requested")
    }

    @Test
    fun `allowed archive-org redirects are followed up to 3 hops`() = runBlocking {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            val url = request.url.toString()
            requested += url
            when {
                url.endsWith("/start.png") -> respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://archive.org/hop1"),
                )
                url.endsWith("/hop1") -> respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://ia801234.us.archive.org/hop2"),
                )
                url.endsWith("/hop2") -> respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://archive.org/hop3"),
                )
                url.endsWith("/hop3") -> pngResponse()
                else -> respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.NotFound,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
            }
        }
        val loader = CoverImageLoaderFactory(ApiThrottles(intervalMs = 0L)).create(
            PlatformContext.INSTANCE,
            engine,
            maxRedirectHops = 3,
        )
        val startUrl = uniqueUrl("start.png")
        val result = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(startUrl).build())

        assertIs<SuccessResult>(result)
        assertEquals(
            listOf(startUrl, "https://archive.org/hop1", "https://ia801234.us.archive.org/hop2", "https://archive.org/hop3"),
            requested,
        )
    }

    @Test
    fun `redirects beyond 3 hops are not followed`() = runBlocking {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            val url = request.url.toString()
            requested += url
            val hop = url.substringAfterLast("/hop", "")
            if (url.endsWith("/start.png")) {
                respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://archive.org/hop1"),
                )
            } else if (hop.toIntOrNull() != null && hop.toInt() < 4) {
                respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://archive.org/hop${hop.toInt() + 1}"),
                )
            } else {
                pngResponse()
            }
        }
        val loader = CoverImageLoaderFactory(ApiThrottles(intervalMs = 0L)).create(
            PlatformContext.INSTANCE,
            engine,
            maxRedirectHops = 3,
        )
        val startUrl = uniqueUrl("start.png")
        val result = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(startUrl).build())

        assertIs<ErrorResult>(result)
        assertEquals(
            listOf(startUrl, "https://archive.org/hop1", "https://archive.org/hop2", "https://archive.org/hop3"),
            requested,
        )
    }

    @Test
    fun `redirect to a non-CAA host is not followed`() = runBlocking {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            val url = request.url.toString()
            requested += url
            respond(
                content = ByteReadChannel(""),
                status = HttpStatusCode.Found,
                headers = headersOf(HttpHeaders.Location, "https://attacker.example/image.jpg"),
            )
        }
        val loader = CoverImageLoaderFactory(ApiThrottles(intervalMs = 0L)).create(PlatformContext.INSTANCE, engine)
        val startUrl = uniqueUrl("start.png")
        val result = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(startUrl).build())

        assertIs<ErrorResult>(result)
        assertEquals(listOf(startUrl), requested)
    }

    @Test
    fun `release-sync cover fetches and UI cover downloads share the bounded CAA lane`() = runBlocking {
        // Bound to 2 for this test to verify the two paths share the same lane limit.
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { request ->
            requested += request.url.toString()
            val active = inFlight.incrementAndGet()
            maxInFlight.updateAndGet { maxOf(it, active) }
            try {
                delay(30.milliseconds)
                if (request.url.encodedPath.contains("/release-group/") || request.url.encodedPath.contains("/release/")) {
                    respond(
                        content = ByteReadChannel("""{"images":[],"release":"rel"}"""),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    pngResponse()
                }
            } finally {
                inFlight.decrementAndGet()
            }
        }
        val throttles = ApiThrottles(intervalMs = 0L, coverArtMaxConcurrency = 2)
        val coversClient = HttpClient(MockEngine { request -> handler(request) }) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false })
            }
        }
        val coversEngine = ApiCoversEngine(coversClient, throttles, Dispatchers.IO)
        val imageLoader = CoverImageLoaderFactory(throttles).create(
            PlatformContext.INSTANCE,
            MockEngine { request -> handler(request) },
        )

        coroutineScope {
            listOf(
                async { coversEngine.getReleaseCovers("rel-1") },
                async { coversEngine.getMediaCovers("med-1") },
                async {
                    imageLoader.execute(
                        ImageRequest.Builder(PlatformContext.INSTANCE)
                            .data(uniqueUrl("image1.png"))
                            .build()
                    )
                },
                async {
                    imageLoader.execute(
                        ImageRequest.Builder(PlatformContext.INSTANCE)
                            .data(uniqueUrl("image2.png"))
                            .build()
                    )
                },
            ).awaitAll()
        }

        assertTrue(maxInFlight.get() in 1..2, "expected at most 2 combined CAA requests, got ${maxInFlight.get()}")
        assertEquals(4, requested.size)
        assertTrue(requested.any { it.contains("/release-group/") })
        assertTrue(requested.any { it.contains("/image1.png") })
    }

    @Test
    fun `startup resolves configured Coil singleton loader before first composition`() = runBlocking {
        SingletonImageLoader.reset()
        val requests = AtomicInteger(0)
        val engine = MockEngine {
            requests.incrementAndGet()
            pngResponse()
        }
        val factory = CoverImageLoaderFactory(
            throttles = ApiThrottles(intervalMs = 0L),
            engineFactory = { engine },
        )
        val koin = koinApplication {
            modules(
                module {
                    single { factory }
                }
            )
        }.koin

        installCoverImageLoader(koin)

        val loader = SingletonImageLoader.get(PlatformContext.INSTANCE)
        assertNotNull(loader)
        val result = loader.execute(
            ImageRequest.Builder(PlatformContext.INSTANCE).data(uniqueUrl("startup.png")).build()
        )
        assertIs<SuccessResult>(result)
        assertEquals(1, requests.get())
    }

    @Test
    fun `AsyncImage resolves the configured singleton loader`() = runComposeUiTest {
        SingletonImageLoader.reset()
        val requests = AtomicInteger(0)
        val engine = MockEngine {
            requests.incrementAndGet()
            pngResponse()
        }
        val factory = CoverImageLoaderFactory(
            throttles = ApiThrottles(intervalMs = 0L),
            engineFactory = { engine },
        )
        val koin = koinApplication {
            modules(
                module {
                    single { factory }
                }
            )
        }.koin

        installCoverImageLoader(koin)

        setContent {
            AsyncImage(
                model = uniqueUrl("async.png"),
                contentDescription = null,
            )
        }
        waitUntil(timeoutMillis = 5_000L) { requests.get() > 0 }
    }
}

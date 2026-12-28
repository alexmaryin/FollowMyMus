package io.github.alexmaryin.followmymus.core.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.annotation.ExperimentalCoilApi
import coil3.intercept.Interceptor
import coil3.network.*
import io.github.alexmaryin.followmymus.core.di.getHttpEngine
import io.github.alexmaryin.followmymus.core.network.*
import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.Buffer
import org.koin.core.Koin
import org.koin.core.annotation.Single
import org.koin.mp.KoinPlatformTools

internal const val MAX_COVER_REDIRECT_HOPS = 3
private const val COVER_IMAGE_TIMEOUT_MS = 15000L
private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

/**
 * Koin-injected factory that builds the shared Coil [ImageLoader] used by the
 * app's `AsyncImage`/`SubcomposeAsyncImage` cover views. The loader routes
 * every image request through the shared Cover Art Archive throttle lane,
 * sends the app User-Agent, rejects non-CAA/non-HTTPS URLs, and follows at
 * most 3 redirect hops after validating each `Location` target.
 */
@Single
class CoverImageLoaderFactory(
    private val throttles: ApiThrottles,
    private val engineFactory: () -> HttpClientEngine = { getHttpEngine() },
) {
    fun create(context: PlatformContext): ImageLoader = create(context, engineFactory())

    fun create(
        context: PlatformContext,
        engine: HttpClientEngine,
        maxRedirectHops: Int = MAX_COVER_REDIRECT_HOPS,
    ): ImageLoader {
        val client = HttpClient(engine) {
            followRedirects = false
            install(HttpTimeout) {
                requestTimeoutMillis = COVER_IMAGE_TIMEOUT_MS
                connectTimeoutMillis = COVER_IMAGE_TIMEOUT_MS
                socketTimeoutMillis = COVER_IMAGE_TIMEOUT_MS
            }
        }
        return createCoverImageLoader(
            context = context,
            httpClient = client,
            throttle = throttles.coverArt,
            maxRedirectHops = maxRedirectHops,
        )
    }
}

@OptIn(ExperimentalCoilApi::class)
internal fun createCoverImageLoader(
    context: PlatformContext,
    httpClient: HttpClient,
    throttle: ApiRequestLane,
    maxRedirectHops: Int = MAX_COVER_REDIRECT_HOPS,
): ImageLoader {
    val networkClient = ThrottledCoverNetworkClient(
        httpClient = httpClient,
        throttle = throttle,
        maxRedirectHops = maxRedirectHops,
    )
    return ImageLoader.Builder(context)
        .components {
            // Validate before Coil consults memory/disk caches so a cached
            // non-allowlisted URL can never be loaded either.
            add(CoverUrlValidationInterceptor)
            add(NetworkFetcher.Factory(networkClient = { networkClient }))
        }
        .build()
}

private val CoverUrlValidationInterceptor = Interceptor { chain ->
    val url = when (val data = chain.request.data) {
        is String -> data
        is Uri -> data.toString()
        else -> null
    }
    if (url != null && !isValidCoverUrl(url)) {
        throw IllegalArgumentException("Blocked cover URL: $url")
    }
    chain.proceed()
}

/**
 * Installs the configured Coil singleton loader. Must be called immediately
 * after Koin starts and before the root composable is created on every
 * platform entry point.
 */
fun installCoverImageLoader(koin: Koin = KoinPlatformTools.defaultContext().get()) {
    val factory = koin.get<CoverImageLoaderFactory>()
    SingletonImageLoader.setSafe { context -> factory.create(context) }
}

internal class ThrottledCoverNetworkClient(
    private val httpClient: HttpClient,
    private val throttle: ApiRequestLane,
    private val maxRedirectHops: Int = MAX_COVER_REDIRECT_HOPS,
) : NetworkClient {

    private sealed interface HopResult<out T> {
        data class Completed<T>(val value: T) : HopResult<T>
        data class Redirect(val location: String) : HopResult<Nothing>
    }

    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (NetworkResponse) -> T,
    ): T {
        var currentUrl = request.url
        var redirectsFollowed = 0

        while (true) {
            if (!isValidCoverUrl(currentUrl)) {
                throw IllegalArgumentException("Blocked cover URL: $currentUrl")
            }

            val bodyBytes = request.body?.let { body ->
                val buffer = Buffer()
                body.writeTo(buffer)
                buffer.readByteArray()
            }

            val hop = throttle.enqueue {
                currentCoroutineContext().ensureActive()
                val builder = HttpRequestBuilder().apply {
                    url.takeFrom(currentUrl)
                    method = HttpMethod.parse(request.method)
                    request.headers.asMap().forEach { (name, values) ->
                        if (!name.equals(HttpHeaders.UserAgent, ignoreCase = true)) {
                            values.forEach { headers.append(name, it) }
                        }
                    }
                    headers.append(HttpHeaders.UserAgent, APP_USER_AGENT)
                    bodyBytes?.let { setBody(it) }
                }
                httpClient.prepareRequest(builder).execute { response ->
                    val location = response.headers[HttpHeaders.Location]
                    if (response.status.value in REDIRECT_STATUS_CODES && location != null) {
                        HopResult.Redirect(location)
                    } else {
                        HopResult.Completed(block(response.toCoverNetworkResponse()))
                    }
                }
            }

            when (hop) {
                is HopResult.Redirect -> {
                    if (redirectsFollowed >= maxRedirectHops) {
                        throw IllegalStateException("Too many redirects for cover URL: ${request.url}")
                    }
                    val nextUrl = resolveCoverRedirect(currentUrl, hop.location)
                    if (!isValidCoverUrl(nextUrl)) {
                        throw IllegalArgumentException("Blocked cover redirect target: $nextUrl")
                    }
                    currentUrl = nextUrl
                    redirectsFollowed++
                }

                is HopResult.Completed -> return hop.value
            }
        }
    }

    private suspend fun HttpResponse.toCoverNetworkResponse(): NetworkResponse {
        val bytes = bodyAsChannel().toByteArray()
        val headers = NetworkHeaders.Builder().apply {
            this@toCoverNetworkResponse.headers.entries().forEach { (name, values) ->
                this[name] = values
            }
        }.build()
        return NetworkResponse(
            code = status.value,
            requestMillis = requestTime.timestamp,
            responseMillis = responseTime.timestamp,
            headers = headers,
            body = NetworkResponseBody(Buffer().write(bytes)),
            delegate = this,
        )
    }
}

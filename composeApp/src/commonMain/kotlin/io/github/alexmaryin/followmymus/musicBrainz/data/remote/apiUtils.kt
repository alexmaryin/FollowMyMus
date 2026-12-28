package io.github.alexmaryin.followmymus.musicBrainz.data.remote

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.api.BrainzApiError
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

internal suspend fun <T> safeCall(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    call: suspend () -> T,
) = try {
        val result = withContext(dispatcher) { call() }
        Result.Success(result)
    } catch (e: CancellationException) {
        throw e
    } catch (_: HttpRequestTimeoutException) {
        currentCoroutineContext().ensureActive()
        Result.Error(BrainzApiError.Timeout)
    } catch (e: ServerResponseException) {
        currentCoroutineContext().ensureActive()
        Result.Error(BrainzApiError.ServerError(e.message))
    } catch (e: ClientRequestException) {
        currentCoroutineContext().ensureActive()
        Result.Error(BrainzApiError.NetworkError(e.message))
    } catch (_: SerializationException) {
        currentCoroutineContext().ensureActive()
        Result.Error(BrainzApiError.InvalidResponse)
    } catch (_: IllegalArgumentException) {
        currentCoroutineContext().ensureActive()
        Result.Error(BrainzApiError.MappingError)
    } catch (e: NoTransformationFoundException) {
        currentCoroutineContext().ensureActive()
        println(e.message)
        if (e.message.contains("coverart"))
            Result.Error(BrainzApiError.NoCoverError) else
            Result.Error(BrainzApiError.MappingError)
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        Result.Error(BrainzApiError.Unknown(e.message))
    }

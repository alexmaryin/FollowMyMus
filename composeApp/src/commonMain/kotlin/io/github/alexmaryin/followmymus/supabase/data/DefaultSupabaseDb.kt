package io.github.alexmaryin.followmymus.supabase.data

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models.AccountError
import io.github.alexmaryin.followmymus.supabase.domain.SupabaseDb
import io.github.alexmaryin.followmymus.supabase.domain.model.ArtistRemoteEntity
import io.github.alexmaryin.followmymus.supabase.domain.model.SupabaseError
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import org.koin.core.annotation.Factory

@Factory(binds = [SupabaseDb::class])
class DefaultSupabaseDb(
    private val supabase: SupabaseClient,
    private val auth: Auth
) : SupabaseDb {
    override suspend fun getRemoteFavoritesArtists(): Result<Set<ArtistRemoteEntity>> = safeCall {
        supabase.from(SupabaseDb.SUPABASE_NAME).select()
            .decodeList<ArtistRemoteEntity>()
            .toSet()
    }

    override suspend fun addRemoteFavoriteArtist(artist: ArtistRemoteEntity): Result<Unit> = safeCall {
        val userId = auth.retrieveUserForCurrentSession().id
        val userArtist = artist.copy(userid = userId)
        supabase.from(SupabaseDb.SUPABASE_NAME).upsert(userArtist)
    }

    override suspend fun removeRemoteFavoriteArtist(artistId: String): Result<Unit> = safeCall {
        supabase.from(SupabaseDb.SUPABASE_NAME)
            .delete {
                filter { ArtistRemoteEntity::artistId eq artistId }
            }
    }

    override suspend fun bulkRemoveFavoriteArtists(artistIds: List<String>): Result<Unit> = safeCall {
        supabase.from(SupabaseDb.SUPABASE_NAME)
            .delete {
                filter { ArtistRemoteEntity::artistId isIn artistIds }
            }
    }

    override suspend fun bulkAddFavoriteArtists(artistList: List<ArtistRemoteEntity>): Result<Unit> = safeCall {
        val userId = auth.retrieveUserForCurrentSession().id
        val userArtists = artistList.map { it.copy(userid = userId) }
        supabase.from(SupabaseDb.SUPABASE_NAME).upsert(userArtists)
    }

    override suspend fun deleteAccountRemote(): Result<Unit> = safeCall {
        withContext(Dispatchers.IO) {
            supabase.functions.invoke("delete-account")
        }
    }

    private suspend fun <T> safeCall(call: suspend () -> T) = try {
        val result = withContext(Dispatchers.IO) { call() }
        Result.Success(result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        currentCoroutineContext().ensureActive()
        if (e.statusCode == 401) Result.Error(AccountError.SessionExpired)
        else Result.Error(AccountError.RemoteError(cause = e.message ?: "Server error"))
    } catch (e: PostgrestRestException) {
        currentCoroutineContext().ensureActive()
        Result.Error(SupabaseError.SupabaseResponseError(e.message, e.hint))
    } catch (_: HttpRequestTimeoutException) {
        currentCoroutineContext().ensureActive()
        Result.Error(SupabaseError.SupabaseTimeout)
    } catch (e: HttpRequestException) {
        currentCoroutineContext().ensureActive()
        Result.Error(SupabaseError.SupabaseNetworkError(e.message))
    } catch (_: SerializationException) {
        currentCoroutineContext().ensureActive()
        Result.Error(SupabaseError.InvalidJsonResponse)
    } catch (_: IllegalArgumentException) {
        currentCoroutineContext().ensureActive()
        Result.Error(SupabaseError.MappingError)
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        Result.Error(AccountError.RemoteError(cause = e.message ?: "Network error"))
    } catch (_: HttpRequestTimeoutException) {
        currentCoroutineContext().ensureActive()
        Result.Error(AccountError.RemoteError(cause = "Request timed out"))
    }
}
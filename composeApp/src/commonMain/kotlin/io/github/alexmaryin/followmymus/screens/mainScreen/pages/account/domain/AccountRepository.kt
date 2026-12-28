package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.musicBrainz.domain.LocalDbRepository
import io.github.alexmaryin.followmymus.preferences.PreferenceSource
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models.AccountError
import io.github.alexmaryin.followmymus.sessionManager.domain.SessionManager
import io.github.alexmaryin.followmymus.supabase.domain.SupabaseDb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.koin.core.annotation.Single

@Single(binds = [AccountRepository::class])
class AccountRepository(
    private val sessionManager: SessionManager,
    private val supabaseDb: SupabaseDb,
    private val preferenceSource: PreferenceSource,
    private val localDbRepository: LocalDbRepository,
) {
    suspend fun deleteAccount(): Result<Unit> {
        val session = sessionManager.currentSession()
        if (session is Result.Error) {
            return Result.Error(AccountError.SessionExpired)
        }

        val remoteResult = supabaseDb.deleteAccountRemote()
        if (remoteResult is Result.Error) {
            return remoteResult
        }

        var localError: Throwable? = null
        try {
            preferenceSource.wipeAll()
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            if (t is CancellationException) throw t
            localError = t
        }
        try {
            localDbRepository.clearLocalData()
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            if (t is CancellationException) throw t
            localError = localError ?: t
        }
        try {
            sessionManager.signOut()
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            if (t is CancellationException) throw t
            localError = localError ?: t
        }

        return localError?.let {
            Result.Error(AccountError.LocalClearFailed(cause = it.message ?: it::class.simpleName.orEmpty()))
        } ?: Result.Success(Unit)
    }
}

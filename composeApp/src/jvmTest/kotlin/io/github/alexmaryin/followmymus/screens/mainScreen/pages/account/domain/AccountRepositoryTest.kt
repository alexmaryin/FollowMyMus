package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain

import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.musicBrainz.domain.LocalDbRepository
import io.github.alexmaryin.followmymus.preferences.PreferenceSource
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models.AccountError
import io.github.alexmaryin.followmymus.sessionManager.domain.SessionManager
import io.github.alexmaryin.followmymus.sessionManager.domain.model.SessionError
import io.github.alexmaryin.followmymus.supabase.domain.SupabaseDb
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AccountRepositoryTest {
    private val sessionManager = mockk<SessionManager>()
    private val supabaseDb = mockk<SupabaseDb>(relaxUnitFun = true)
    private val preferenceSource = mockk<PreferenceSource>(relaxUnitFun = true)
    private val localDbRepository = mockk<LocalDbRepository>(relaxUnitFun = true)

    private lateinit var repository: AccountRepository

    @BeforeTest
    fun setUp() {
        repository = AccountRepository(sessionManager, supabaseDb, preferenceSource, localDbRepository)
    }

    @Test
    fun `deleteAccount with valid session and remote success returns Success`() = runTest {
        every { sessionManager.currentSession() } returns Result.Success(mockk())
        coEvery { supabaseDb.deleteAccountRemote() } returns Result.Success(Unit)
        coEvery { sessionManager.signOut() } returns Result.Success(Unit)

        val result = repository.deleteAccount()

        assertIs<Result.Success<Unit>>(result)
        coVerify(exactly = 1) { supabaseDb.deleteAccountRemote() }
        coVerify(exactly = 1) { preferenceSource.wipeAll() }
        coVerify(exactly = 1) { localDbRepository.clearLocalData() }
        coVerify(exactly = 1) { sessionManager.signOut() }
    }

    @Test
    fun `deleteAccount with stale session returns SessionExpired and no side effects`() = runTest {
        every { sessionManager.currentSession() } returns Result.Error(SessionError.SessionExpired)

        val result = repository.deleteAccount()

        val error = assertIs<Result.Error>(result)
        assertIs<AccountError.SessionExpired>(error.type)
        coVerify(exactly = 0) { supabaseDb.deleteAccountRemote() }
        coVerify(exactly = 0) { preferenceSource.wipeAll() }
        coVerify(exactly = 0) { localDbRepository.clearLocalData() }
        coVerify(exactly = 0) { sessionManager.signOut() }
    }

    @Test
    fun `deleteAccount with remote failure returns remote error and no local side effects`() = runTest {
        every { sessionManager.currentSession() } returns Result.Success(mockk())
        coEvery { supabaseDb.deleteAccountRemote() } returns Result.Error(AccountError.RemoteError("boom"))

        val result = repository.deleteAccount()

        val error = assertIs<Result.Error>(result)
        val remoteError = assertIs<AccountError.RemoteError>(error.type)
        assertEquals("boom", remoteError.cause)
        coVerify(exactly = 0) { preferenceSource.wipeAll() }
        coVerify(exactly = 0) { localDbRepository.clearLocalData() }
        coVerify(exactly = 0) { sessionManager.signOut() }
    }

    @Test
    fun `deleteAccount with local wipe failure returns LocalClearFailed but still clears and signs out`() = runTest {
        every { sessionManager.currentSession() } returns Result.Success(mockk())
        coEvery { supabaseDb.deleteAccountRemote() } returns Result.Success(Unit)
        coEvery { preferenceSource.wipeAll() } throws RuntimeException("disk full")
        coEvery { sessionManager.signOut() } returns Result.Success(Unit)

        val result = repository.deleteAccount()

        val error = assertIs<Result.Error>(result)
        val localError = assertIs<AccountError.LocalClearFailed>(error.type)
        assertEquals("disk full", localError.cause)
        coVerify(exactly = 1) { localDbRepository.clearLocalData() }
        coVerify(exactly = 1) { sessionManager.signOut() }
    }

    @Test
    fun `deleteAccount when all local steps throw returns first error`() = runTest {
        every { sessionManager.currentSession() } returns Result.Success(mockk())
        coEvery { supabaseDb.deleteAccountRemote() } returns Result.Success(Unit)
        coEvery { preferenceSource.wipeAll() } throws RuntimeException("disk full")
        coEvery { localDbRepository.clearLocalData() } throws RuntimeException("db locked")
        coEvery { sessionManager.signOut() } throws RuntimeException("sign out failed")

        val result = repository.deleteAccount()

        val error = assertIs<Result.Error>(result)
        val localError = assertIs<AccountError.LocalClearFailed>(error.type)
        assertEquals("disk full", localError.cause)
    }

    @Test
    fun `deleteAccount cancellation propagates through wipeAll`() = runTest {
        every { sessionManager.currentSession() } returns Result.Success(mockk())
        coEvery { supabaseDb.deleteAccountRemote() } returns Result.Success(Unit)
        coEvery { preferenceSource.wipeAll() } throws CancellationException("cancelled")

        try {
            repository.deleteAccount()
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }

        coVerify(exactly = 0) { localDbRepository.clearLocalData() }
        coVerify(exactly = 0) { sessionManager.signOut() }
    }
}

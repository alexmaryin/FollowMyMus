package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.value.Value
import com.arkivanov.decompose.value.update
import com.arkivanov.essenty.lifecycle.coroutines.coroutineScope
import followmymus.composeapp.generated.resources.Res
import followmymus.composeapp.generated.resources.delete_account_error_local_clear
import followmymus.composeapp.generated.resources.delete_account_error_remote
import followmymus.composeapp.generated.resources.delete_account_error_session_expired
import io.github.alexmaryin.followmymus.core.Result
import io.github.alexmaryin.followmymus.core.data.asFlow
import io.github.alexmaryin.followmymus.core.data.saveableMutableValue
import io.github.alexmaryin.followmymus.core.system.FileHandler
import io.github.alexmaryin.followmymus.musicBrainz.domain.LocalDbRepository
import io.github.alexmaryin.followmymus.musicBrainz.domain.NewReleasesRepository
import io.github.alexmaryin.followmymus.preferences.PreferenceSource
import io.github.alexmaryin.followmymus.screens.mainScreen.domain.SnackbarMsg
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models.AccountError
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.nestedNavigation.AccountAction
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.nestedNavigation.AccountHostComponent
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.nestedNavigation.AccountPageConfig
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.ui.AccountPageSlots
import io.github.alexmaryin.followmymus.sessionManager.data.qrcode.DEEP_LINK_URL_PREFIX
import io.github.alexmaryin.followmymus.sessionManager.data.qrcode.startTransferSession
import io.github.alexmaryin.followmymus.sessionManager.domain.SessionManager
import io.github.jan.supabase.realtime.RealtimeChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.jetbrains.compose.resources.getString
import org.koin.core.annotation.Factory
import org.koin.core.annotation.InjectedParam
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.parameter.parametersOf
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
@Factory(binds = [AccountHostComponent::class])
class AccountPage(
    private val sessionManager: SessionManager,
    private val repository: LocalDbRepository,
    private val preferenceSource: PreferenceSource,
    private val accountRepository: AccountRepository,
    @InjectedParam private val componentContext: ComponentContext,
    @InjectedParam private val nickname: String,
) : AccountHostComponent, ComponentContext by componentContext, KoinComponent {
    private val _state by saveableMutableValue(
        AccountPageState.serializer(),
        init = { AccountPageState(nickname = nickname) })
    override val state get() = _state

    override val events = Channel<SnackbarMsg>()
    override val scaffoldSlots = AccountPageSlots(this)

    private val navigation = StackNavigation<AccountPageConfig>()

    private var sessionTransferJob: Job? = null
    private var transferChannel: RealtimeChannel? = null

    private val scope = componentContext.coroutineScope() + SupervisorJob()

    override val childStack: Value<ChildStack<*, AccountHostComponent.Child>> = childStack(
        source = navigation,
        serializer = AccountPageConfig.serializer(),
        initialConfiguration = AccountPageConfig.Account(nickname),
        handleBackButton = true
    ) { config, _ ->
        when (config) {
            is AccountPageConfig.Account -> AccountHostComponent.Child.Account(config.nickname)
            AccountPageConfig.About -> AccountHostComponent.Child.About
            AccountPageConfig.PrivacyPolicy -> AccountHostComponent.Child.PrivacyPolicy
        }
    }

    init {
        childStack.asFlow()
            .onEach { stack -> _state.update { it.copy(backVisible = stack.items.size > 1) } }
            .launchIn(scope)
    }

    override fun invoke(action: AccountAction) {
        when (action) {
            AccountAction.ShowAbout -> navigation.pushNew(AccountPageConfig.About)

            AccountAction.ShowPrivacyPolicy -> navigation.pushNew(AccountPageConfig.PrivacyPolicy)

            AccountAction.LogoutClick ->
                _state.update { it.copy(isLogoutDialogOpened = !state.value.isLogoutDialogOpened) }

            AccountAction.Logout -> scope.launch {
                _state.update { it.copy(sessionLogout = true) }
                get<NewReleasesRepository>().clearNewReleasesFloor()
                repository.clearLocalData()
                sessionManager.signOut()
            }

            AccountAction.ToggleQrView -> toggleTransferringSession()

            AccountAction.LanguageClick ->
                _state.update { it.copy(isLanguageModalOpened = !state.value.isLanguageModalOpened) }

            AccountAction.ThemeClick ->
                _state.update { it.copy(isThemeModalOpened = !state.value.isThemeModalOpened) }

            AccountAction.DynamicClick ->
                _state.update { it.copy(isDynamicModalOpened = !state.value.isDynamicModalOpened) }

            is AccountAction.LanguageChange -> _state.update { it.copy(language = action.language) }

            is AccountAction.ThemeChange -> _state.update { it.copy(theme = action.theme) }

            is AccountAction.DynamicChange -> _state.update { it.copy(dynamicMode = action.dynamicMode) }

            is AccountAction.DownloadQR -> scope.launch { FileHandler().saveQR(action.image) }

            AccountAction.DeleteAccountClick ->
                _state.update { it.copy(isDeleteAccountDialogOpened = !state.value.isDeleteAccountDialogOpened, deleteAccountInput = "") }

            is AccountAction.DeleteAccountInputChanged ->
                _state.update { it.copy(deleteAccountInput = action.input) }

            AccountAction.ConfirmDeleteAccount -> deleteAccount()

            is AccountAction.ExportFavoritesRequested ->
                _state.update { it.copy(isExportingFavorites = action.isExporting) }

            AccountAction.OnBack -> navigation.pop()
        }
    }

    private fun deleteAccount() = scope.launch {
        _state.update { it.copy(isDeletingAccount = true) }
        try {
            when (val result = accountRepository.deleteAccount()) {
                is Result.Success -> {
                    _state.update { it.copy(sessionLogout = true, isDeleteAccountDialogOpened = false, deleteAccountInput = "") }
                }
                is Result.Error -> {
                    when (val error = result.type) {
                        is AccountError.SessionExpired -> {
                            _state.update { it.copy(sessionLogout = true) }
                            events.send(SnackbarMsg(key = "delete.account.error", message = getString(Res.string.delete_account_error_session_expired)))
                        }
                        is AccountError.RemoteError -> events.send(
                            SnackbarMsg(
                                key = "delete.account.error",
                                message = getString(Res.string.delete_account_error_remote, error.cause)
                            )
                        )
                        is AccountError.LocalClearFailed -> events.send(
                            SnackbarMsg(
                                key = "delete.account.error",
                                message = getString(Res.string.delete_account_error_local_clear, error.cause)
                            )
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            events.send(
                SnackbarMsg(
                    key = "delete.account.error",
                    message = getString(Res.string.delete_account_error_local_clear, t.message ?: "Unexpected error")
                )
            )
        } finally {
            _state.update { it.copy(isDeletingAccount = false) }
        }
    }

    private fun toggleTransferringSession() {
        if (sessionTransferJob != null) closeQRandStopTransfer()
        else sessionTransferJob = scope.launch { showQRandStartTransfer() }
    }

    private suspend fun showQRandStartTransfer() {
        val sessionId = Uuid.random().toString()
        val deeplink = DEEP_LINK_URL_PREFIX + sessionId
        _state.update { it.copy(deepLink = deeplink) }
        transferChannel = get<RealtimeChannel> { parametersOf(sessionId) }
        transferChannel?.startTransferSession(sessionManager)
        closeQRandStopTransfer()
    }

    private fun closeQRandStopTransfer() {
        _state.update { it.copy(deepLink = null) }
        scope.launch { transferChannel?.unsubscribe() }
        sessionTransferJob?.cancel()
        sessionTransferJob = null
        transferChannel = null
    }
}
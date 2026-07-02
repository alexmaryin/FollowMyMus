package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models

import io.github.alexmaryin.followmymus.core.ErrorType

sealed class AccountError : ErrorType() {
    data object SessionExpired : AccountError()
    data class RemoteError(val cause: String) : AccountError()
    data class LocalClearFailed(val cause: String) : AccountError()
}
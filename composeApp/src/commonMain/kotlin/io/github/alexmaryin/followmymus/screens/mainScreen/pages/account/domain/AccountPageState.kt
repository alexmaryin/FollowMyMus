package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain

import io.github.alexmaryin.followmymus.preferences.DynamicMode
import io.github.alexmaryin.followmymus.preferences.Language
import io.github.alexmaryin.followmymus.preferences.ThemeMode
import kotlinx.serialization.Serializable

@Serializable
data class AccountPageState(
    val nickname: String = "",
    val language: Language = Language.SYSTEM,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicMode: DynamicMode = DynamicMode.ON,
    val version: String = "",
    val deepLink: String? = null,
    val backVisible: Boolean = false,
    val isThemeModalOpened: Boolean = false,
    val isLanguageModalOpened: Boolean = false,
    val isDynamicModalOpened: Boolean = false,
    val isLogoutDialogOpened: Boolean = false,
    val sessionLogout: Boolean = false,
    val isDeleteAccountDialogOpened: Boolean = false,
    val deleteAccountInput: String = "",
    val isDeletingAccount: Boolean = false,
    val isExportingFavorites: Boolean = false,
)

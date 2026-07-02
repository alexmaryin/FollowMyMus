package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain

import io.github.alexmaryin.followmymus.preferences.DynamicMode
import io.github.alexmaryin.followmymus.preferences.Language
import io.github.alexmaryin.followmymus.preferences.ThemeMode
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AccountPageStateTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `new fields default to expected values`() {
        val state = AccountPageState()

        assertFalse(state.isDeleteAccountDialogOpened)
        assertEquals("", state.deleteAccountInput)
        assertFalse(state.isDeletingAccount)
        assertFalse(state.isExportingFavorites)
    }

    @Test
    fun `deserialize old format without new fields uses defaults`() {
        val oldJson = """{
            "nickname": "testUser",
            "language": "SYSTEM",
            "theme": "SYSTEM",
            "dynamicMode": "ON"
        }"""

        val state = json.decodeFromString<AccountPageState>(oldJson)

        assertEquals("testUser", state.nickname)
        assertEquals(Language.SYSTEM, state.language)
        assertEquals(ThemeMode.SYSTEM, state.theme)
        assertEquals(DynamicMode.ON, state.dynamicMode)
        assertFalse(state.isDeleteAccountDialogOpened)
        assertEquals("", state.deleteAccountInput)
        assertFalse(state.isDeletingAccount)
        assertFalse(state.isExportingFavorites)
    }

    @Test
    fun `serialize and deserialize round-trip preserves all fields`() {
        val state = AccountPageState(
            nickname = "user",
            isDeleteAccountDialogOpened = true,
            deleteAccountInput = "user",
            isDeletingAccount = true,
            isExportingFavorites = true,
        )

        val serialized = json.encodeToString(AccountPageState.serializer(), state)
        val deserialized = json.decodeFromString<AccountPageState>(serialized)

        assertEquals(state.nickname, deserialized.nickname)
        assertEquals(state.isDeleteAccountDialogOpened, deserialized.isDeleteAccountDialogOpened)
        assertEquals(state.deleteAccountInput, deserialized.deleteAccountInput)
        assertEquals(state.isDeletingAccount, deserialized.isDeletingAccount)
        assertEquals(state.isExportingFavorites, deserialized.isExportingFavorites)
    }
}

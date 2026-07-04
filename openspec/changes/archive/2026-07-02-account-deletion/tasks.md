## 1. Supabase migration: `delete_own_user` SQL function

- [x] 1.1 Create `supabase/migrations/20260702180000_delete_own_user.sql` with the `public.delete_own_user(target_user uuid)` function exactly as specified in the spec. The function MUST be `language plpgsql security definer`, MUST set `set search_path = public, auth`, MUST contain a `delete from public.favorite_artists where user_id = target_user;` statement followed by a `delete from auth.users where id = target_user;` statement, MUST end with `revoke all on function public.delete_own_user(uuid) from public; grant execute on function public.delete_own_user(uuid) to service_role;`. Use the same migration-header format the supabase CLI expects (e.g. `<UTC-timestamp>_<name>.sql`).

## 2. Supabase Edge Function: `delete-account`

- [x] 2.1 Create `supabase/functions/delete-account/index.ts`. The function MUST:
  - Be a Deno handler that reads the request's `Authorization: Bearer <jwt>` header. If absent, return `new Response("Unauthorized", { status: 401 })`.
  - Decode the JWT payload (do **not** verify the signature — the supabase admin client is the actual verifier; we just need the `sub` claim for the user id). If the payload is missing the `sub` field, return `401`.
  - Construct a supabase admin client using `createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } })`.
  - Call `adminClient.rpc("delete_own_user", { target_user: userId })`. If the call throws, return `500` with a generic body.
  - On success, return `new Response(null, { status: 200 })`.
  - MUST NOT log the JWT, the user id, or the service-role key. Use `console.log` only for non-sensitive metadata (e.g. "delete-account invoked", "delete-account succeeded").
- [x] 2.2 Add a CORS preflight handler for `OPTIONS` requests so the supabase CLI's local emulator can call the function during development. The preflight response MUST include `Access-Control-Allow-Origin: *`, `Access-Control-Allow-Methods: POST, OPTIONS`, and `Access-Control-Allow-Headers: authorization, content-type`.
- [x] 2.3 Document the function in `supabase/functions/delete-account/README.md` (or similar) with deployment instructions: `supabase functions deploy delete-account` and `supabase secrets set SUPABASE_SERVICE_ROLE_KEY=<the-key>`. This README is **not** a substitute for the env var being set in CI; the env var is set once via the supabase project's secret store.

## 3. Typed error hierarchy: `AccountError`

- [x] 3.1 Create `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/domain/AccountError.kt` with the `sealed class AccountError : ErrorType()` hierarchy containing `data object SessionExpired : AccountError()`, `data class RemoteError(val cause: String) : AccountError()`, and `data class LocalClearFailed(val cause: String) : AccountError()`. Import `ErrorType` from `core/resultApi.kt`. Match the style of the existing `SupabaseError` / `SessionError` / `FavoritesImportExportError` sealed classes.

## 4. `PreferenceSource.wipeAll()`

- [x] 4.1 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/preferences/PreferenceSource.kt`, add a new `suspend fun wipeAll()` method. The implementation MUST reset every persisted key — language, theme, dynamic mode, new-releases floor, and any future key. Use the platform's preferences store's `clear()` method (e.g. `dataStore.edit { it.clear() }` for `androidx.datastore`, or the equivalent for multiplatform-datastore). The existing `clearNewReleasesFloor()` is **not** modified.
- [x] 4.2 In each platform's `PreferenceSource` actual (Android, iOS, JVM), ensure the `wipeAll()` actual is implemented. The common interface change in 4.1 makes the platform actuals required by the KMP build. Mirror the structure of the existing `clearNewReleasesFloor()` actuals.

## 5. `SupabaseDb.deleteAccountRemote()`

- [x] 5.1 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/supabase/domain/SupabaseDb.kt`, add `suspend fun deleteAccountRemote(): Result<Unit>` to the `SupabaseDb` interface. The `Result` import is the project's `core/resultApi.kt` type.
- [x] 5.2 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/supabase/data/DefaultSupabaseDb.kt`, add the implementation. Use `supabase.functions.invoke("delete-account", body = null)` (or the equivalent `invoke` overload for a no-body POST). Map:
  - HTTP `2xx` → `Result.Success(Unit)`.
  - HTTP `401`, `AuthRestException`, or a `RestException` with status `401` → `Result.Error(AccountError.SessionExpired)`.
  - Any other `RestException` or `IOException` → `Result.Error(AccountError.RemoteError(cause = e.message ?: e::class.simpleName.orEmpty()))`.
  - The implementation MUST NOT log the response body.
- [x] 5.3 Add the new `AccountError` import to `DefaultSupabaseDb.kt`.

## 6. `AccountRepository` (orchestrator)

- [x] 6.1 Create `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/domain/AccountRepository.kt` with the `AccountRepository` class. Register as `@Single(binds = [AccountRepository::class])`. Constructor: `private val sessionManager: SessionManager`, `private val supabaseDb: SupabaseDb`, `private val preferenceSource: PreferenceSource`, `private val localDbRepository: LocalDbRepository`. Inject via Koin's `@ComponentScan` on `AppModule` / `DbModule` — no new module-level provider functions.
- [x] 6.2 Implement `suspend fun deleteAccount(): Result<Unit>` per the spec's "AccountRepository.deleteAccount is the single orchestrator" requirement. The implementation MUST:
  - Call `sessionManager.currentSession`. If `null`, return `Result.Error(AccountError.SessionExpired)` immediately — no other side effects.
  - Call `supabaseDb.deleteAccountRemote()`. If `Result.Error`, return that error unchanged — **no local state is modified**.
  - Wrap the following two calls in `try { } catch (t: Throwable) { /* capture in localError */ }`:
    - `preferenceSource.wipeAll()`
    - `localDbRepository.clearLocalData()`
  - Call `sessionManager.signOut()`. Any throwable from `signOut()` is also captured into `localError`.
  - If `localError` is non-null, return `Result.Error(AccountError.LocalClearFailed(cause = localError.message ?: localError::class.simpleName.orEmpty()))`. Otherwise return `Result.Success(Unit)`.
  - Honour coroutine cancellation at each step (no swallowing of `CancellationException`).

## 7. `AccountAction` and `AccountPageState` extensions

- [x] 7.1 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/domain/nestedNavigation/AccountAction.kt`, add three new sealed-interface cases:
  - `data object DeleteAccountClick : AccountAction`
  - `data class DeleteAccountInputChanged(val input: String) : AccountAction`
  - `data object ConfirmDeleteAccount : AccountAction`
- [x] 7.2 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/domain/AccountPageState.kt`, add three new fields with defaults: `val isDeleteAccountDialogOpened: Boolean = false`, `val deleteAccountInput: String = ""`, `val isDeletingAccount: Boolean = false`. The existing fields and `@Serializable` annotation are unchanged.

## 8. `AccountPage` orchestration

- [x] 8.1 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/domain/AccountPage.kt`:
  - Add the new constructor parameter `private val accountRepository: AccountRepository` (resolved from Koin).
  - In the `invoke(action: AccountAction)` block, add three new `when` branches:
    - `AccountAction.DeleteAccountClick` → `_state.update { it.copy(isDeleteAccountDialogOpened = !state.value.isDeleteAccountDialogOpened, deleteAccountInput = "") }` (the `deleteAccountInput = ""` clears the input every time the dialog opens).
    - `is AccountAction.DeleteAccountInputChanged` → `_state.update { it.copy(deleteAccountInput = action.input) }`.
    - `AccountAction.ConfirmDeleteAccount` → call a new private function `deleteAccount()`.
  - Add a new private function `private fun deleteAccount() = scope.launch { ... }` that:
    - Sets `isDeletingAccount = true` in state.
    - Calls `accountRepository.deleteAccount()`.
    - On `forSuccess { ... }`: set `sessionLogout = true` (so the existing `LogoutShimmer` covers the transition).
    - On `forError { type, message -> ... }`: emit a snackbar via `events.send(SnackbarMsg(...))` with the appropriate `Res.string` key (mapping `SessionExpired` → `delete_account_error_session_expired`, `RemoteError` → `delete_account_error_remote` with `cause` as the `%1$s` arg, `LocalClearFailed` → `delete_account_error_local_clear`). On `SessionExpired`, also navigate to Login by setting `sessionLogout = true` (the existing nav flow handles it).
    - In a `finally` block: set `isDeletingAccount = false` and (on success) reset `isDeleteAccountDialogOpened = false, deleteAccountInput = ""`.
    - Catch any unexpected `Throwable` and emit `delete_account_error_local_clear` as a fallback.

## 9. `DeleteAccountDialog` composable

- [x] 9.1 Create `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/ui/components/DeleteAccountDialog.kt`. The composable signature MUST be:
  ```kotlin
  @Composable
  fun DeleteAccountDialog(
      nickname: String,
      input: String,
      isDeleting: Boolean,
      isExporting: Boolean,
      onInputChange: (String) -> Unit,
      onExportFavorites: () -> Unit,
      onConfirm: () -> Unit,
      onDismiss: () -> Unit,
  )
  ```
  - Use Material 3 `AlertDialog` with `onDismissRequest = onDismiss`.
  - The `title` slot MUST render a `Text` in the theme's `error` color (`MaterialTheme.colorScheme.error`) with `style = MaterialTheme.typography.titleLarge`. The text is `stringResource(Res.string.delete_account_dialog_title)`.
  - The `text` slot MUST render a `Column` with:
    - A `Text` in the theme's `errorContainer` color with `style = MaterialTheme.typography.bodyMedium` — the warning paragraph. Use the existing `stringResource(Res.string.delete_account_dialog_warning)`.
    - An `OutlinedButton` with the label `stringResource(Res.string.delete_account_export_favorites)`, an `enabled = !isExporting` flag, and `onClick = onExportFavorites`.
    - A `Spacer(8.dp)`.
    - A `Text` with `stringResource(Res.string.delete_account_dialog_instruction)`, in `bodySmall` style.
    - An `OutlinedTextField` with `value = input`, `onValueChange = onInputChange`, `singleLine = true`, `label = { Text(stringResource(Res.string.delete_account_dialog_input_label)) }`, `supportingText = { Text(nickname, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }`, `enabled = !isDeleting`.
  - The `confirmButton` slot MUST render a `TextButton` whose `onClick = onConfirm` is gated by `enabled = input.trim() == nickname && !isDeleting`. The button MUST be styled with `colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)`. The label is `stringResource(Res.string.delete_account_dialog_confirm)`. While `isDeleting == true`, show a small `CircularProgressIndicator` (size 16.dp) instead of the label.
  - The `dismissButton` slot MUST render a `TextButton(onClick = onDismiss, enabled = !isDeleting)` with the label `stringResource(Res.string.cancel_dialog_button)`.
  - The dialog MUST be `properties = DialogProperties(dismissOnBackPress = !isDeleting, dismissOnClickOutside = !isDeleting)` so the user cannot accidentally dismiss it mid-delete.

## 10. `DangerZoneGroup` composable

- [x] 10.1 Create `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/ui/components/DangerZoneGroup.kt`. The composable signature MUST be:
  ```kotlin
  @Composable
  fun DangerZoneGroup(
      isExpanded: Boolean,
      onHeaderClick: () -> Unit,
      onDeleteClick: () -> Unit,
  )
  ```
  - Render a `PreferencesGroup`-like wrapper with a clickable `Row` header. The header text is `stringResource(Res.string.account_danger_zone_title)` in `MaterialTheme.colorScheme.error` and `style = MaterialTheme.typography.titleSmall`.
  - Below the header, an `AnimatedVisibility(visible = isExpanded)` reveals a `PreferencesItem` with `text = stringResource(Res.string.account_delete_account)`, `leadingIconRes = Res.drawable.warning` (or `Res.drawable.delete` — use whichever is already in the drawable set; verify against `composeApp/src/commonMain/composeResources/drawable/`), `trailingIcon` chevron (use the existing `TrailingIconType.FORWARD` enum), and `onClick = onDeleteClick`.
  - Reuse the existing `SoftCornerBlock` and the existing `PreferencesItem` model from `screens/mainScreen/pages/account/domain/models/PreferencesItem.kt`. The composable MUST NOT introduce a new `PreferencesItem` variant — it uses the existing model.

## 11. `PreferencesUi` integration

- [x] 11.1 In `composeApp/src/commonMain/kotlin/io/github/alexmaryin/followmymus/screens/mainScreen/pages/account/ui/parts/PreferencesUi.kt`:
  - Add `DangerZoneGroup` below the existing `About` `PreferencesGroup`.
  - The `DangerZoneGroup` is wired to a `var dangerZoneExpanded by remember { mutableStateOf(false) }` local Compose state (not in `AccountPageState` — it's a transient UI affordance, not a saveable preference). The header click toggles this `mutableStateOf`.
  - The `onDeleteClick` lambda dispatches `component(AccountAction.DeleteAccountClick)`.
  - Above the `Column { ... }` body (next to the existing `ConfirmationDialog` for logout), add a `DeleteAccountDialog` when `state.isDeleteAccountDialogOpened` is true. The dialog's callbacks are:
    - `nickname = state.nickname`
    - `input = state.deleteAccountInput`
    - `isDeleting = state.isDeletingAccount`
    - `isExporting = state.isExportingFavorites` (new field on `AccountPageState` — see task 11.2)
    - `onInputChange = { component(AccountAction.DeleteAccountInputChanged(it)) }`
    - `onExportFavorites = { exportFavoritesFromAccount() }` (a new private function in `PreferencesUi.kt`, see task 11.3)
    - `onConfirm = { component(AccountAction.ConfirmDeleteAccount) }`
    - `onDismiss = { component(AccountAction.DeleteAccountClick) }`
- [x] 11.2 In `AccountPageState.kt`, add a fourth new field: `val isExportingFavorites: Boolean = false`. The `AccountPage` updates this field via a new action `AccountAction.ExportFavoritesRequested` (a `data object` in `AccountAction.kt`). The action is processed in `AccountPage.invoke` and emits the export flow (see task 11.3).
- [x] 11.3 Add a new `private fun exportFavoritesFromAccount()` in `PreferencesUi.kt` that uses `rememberCoroutineScope` to launch a coroutine calling `FavoritesImportExportRepository.serializeExport()` and `FileHandler().saveFile(...)` exactly as the `exportFavorites()` in `FavoritesHost.kt:189-223` does. The function uses `getString` (not `stringResource`) because it runs in a coroutine, and emits a `SnackbarMsg` to the existing `component.events: Channel<SnackbarMsg>` channel. While the coroutine is in flight, `state.isExportingFavorites` is set to `true` and reset to `false` in a `finally` block. The `AccountRepository` / Koin instance is obtained via `KoinComponent` + `get()` (the `PreferencesUi` composable does not take a Koin parameter directly).

## 12. String resources

- [x] 12.1 In `composeApp/src/commonMain/composeResources/values/strings.xml`, add the 11 new entries from the spec (`account_danger_zone_title`, `account_delete_account`, `delete_account_dialog_title`, `delete_account_dialog_warning`, `delete_account_dialog_instruction`, `delete_account_dialog_input_label`, `delete_account_dialog_confirm`, `delete_account_export_favorites`, `delete_account_error_session_expired`, `delete_account_error_remote` (with a `%1$s` placeholder for the cause), `delete_account_error_local_clear` (with a `%1$s` placeholder for the cause)). Use English values that match the spec's intent.
- [x] 12.2 In `composeApp/src/commonMain/composeResources/values-ru/strings.xml`, add matching Russian translations for the 11 new keys.
- [x] 12.3 In any other locale files (e.g. `values-de/strings.xml` if present), add matching entries. If a locale file is missing, leave it for a follow-up — only `values/` is required.

## 13. Unit tests

- [x] 13.1 Add unit tests for `AccountRepository.deleteAccount()` in `composeApp/src/jvmTest/`. Use MockK for `SessionManager` / `SupabaseDb` / `PreferenceSource` / `LocalDbRepository`. Test cases:
  - **Happy path**: `currentSession` is non-null, `deleteAccountRemote()` returns `Success`, `wipeAll()` and `clearLocalData()` succeed, `signOut()` succeeds → `Result.Success(Unit)`.
  - **Stale session**: `currentSession` is null → `Result.Error(SessionExpired)`; `deleteAccountRemote()`, `wipeAll()`, `clearLocalData()`, `signOut()` are **never** called (verify with MockK `verify(exactly = 0)`).
  - **Remote failure**: `deleteAccountRemote()` returns `Result.Error(RemoteError("boom"))` → `Result.Error(RemoteError("boom"))`; `wipeAll()`, `clearLocalData()`, `signOut()` are **never** called.
  - **Local wipe failure after remote success**: `wipeAll()` throws `RuntimeException("disk full")` → `Result.Error(LocalClearFailed("disk full"))`; `clearLocalData()` and `signOut()` are still called.
  - **All local steps throw, but `Result.Error(LocalClearFailed)` is still returned**: `wipeAll()` throws, `clearLocalData()` throws, `signOut()` throws → first error wins (e.g. `LocalClearFailed("disk full")`).
  - **Cancellation propagates**: if the test scope is cancelled mid-`wipeAll()`, the coroutine is cancelled (use `kotlinx-coroutines-test`).
- [x] 13.2 Add unit tests for `DefaultSupabaseDb.deleteAccountRemote()` using MockK on the supabase client's `functions` API. Test cases:
  - `invoke` returns a 2xx response → `Result.Success(Unit)`.
  - `invoke` throws `AuthRestException` (or returns 401) → `Result.Error(SessionExpired)`.
  - `invoke` throws `RestException` (or returns 5xx) → `Result.Error(RemoteError(...))` with a non-empty `cause`.
  - `invoke` throws `IOException` → `Result.Error(RemoteError(...))`.
- [x] 13.3 Add unit tests for `AccountPageState` saveable contract: the new fields default to `false / "" / false`, and an instance serialized with the OLD field set deserializes correctly (the `@Serializable` data class is forward-compatible — old saved states still load).

## 14. Build and verification

- [x] 14.1 Run `./gradlew clean :composeApp:assembleDebug` to ensure KSP processes the new `@Single` annotations, regenerates `AppModule.module` / `DbModule.module`, and compiles cleanly across all four source sets (commonMain, androidMain, iosMain, jvmMain).
- [x] 14.2 Run `./gradlew :composeApp:jvmTest` to verify the new unit tests pass and the existing tests are unaffected.
- [x] 14.3 Run `./gradlew :androidApp:lint` to check for any lint issues introduced by the change.
- [ ] 14.4 Manual smoke test on each platform:
  - **Android**: open the `Account` page → tap `Danger zone` → tap `Delete account` → dialog opens → type the nickname → tap `Delete` → shimmer covers the transition → Login screen appears. Verify that the Supabase user is actually deleted in the supabase dashboard (users table no longer has the row, `favorite_artists` is empty for that user).
  - **iOS**: same flow on the iPhone / iPad simulator. Verify the deletion in the supabase dashboard.
  - **JVM**: same flow on desktop. Verify the deletion in the supabase dashboard.
- [ ] 14.5 Manual smoke test of the inline `Export favorites` button in the dialog: open the dialog → tap `Export favorites` → standard save dialog appears → file is saved with the correct name → success snackbar. Verify the dialog stays open.
- [ ] 14.6 Manual smoke test of the stale-session path: in the supabase dashboard, delete the user manually, then in the app, open the dialog and tap `Delete`. Verify the `SessionExpired` snackbar appears, the dialog stays open, and the user is routed to Login.
- [ ] 14.7 Manual smoke test of the remote-failure path: in the supabase dashboard, temporarily revoke the `service_role` grant on `delete_own_user`, then in the app, open the dialog and tap `Delete`. Verify the `RemoteError` snackbar appears, the dialog stays open, and **local data is untouched** (favorites still in `favorite_artists`, Room cache still populated). Restore the grant.
- [ ] 14.8 Verify the existing `Logout` flow is unaffected: tap the logout icon → confirm → Login screen appears with the user's language / theme preferences preserved (the new `wipeAll()` is **not** called by Logout).

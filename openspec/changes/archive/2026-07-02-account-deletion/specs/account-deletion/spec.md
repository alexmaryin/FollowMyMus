## ADDED Requirements

### Requirement: Account page exposes a Danger zone group with a Delete account row

The Account page MUST render a `Danger zone` group at the bottom of the `PreferencesUi` (below the existing `App` and `About` groups). The group title MUST be rendered in the theme's error color. Tapping the group header MUST toggle the visibility of a single `Delete account` row inside the group (the row is hidden by default to match the GitHub danger-zone pattern). Tapping the `Delete account` row MUST open the `DeleteAccountDialog` described below.

#### Scenario: Danger zone group is visible on the Account page
- **WHEN** the user opens the `Account` page
- **THEN** the `Danger zone` group is rendered below the `About` group
- **AND** the group title is styled in the error color
- **AND** the `Delete account` row inside the group is hidden

#### Scenario: Tapping the group header reveals the delete row
- **WHEN** the user taps the `Danger zone` group header
- **THEN** the `Delete account` row becomes visible
- **AND** a second tap on the header hides the row again

#### Scenario: Tapping the delete row opens the confirmation dialog
- **WHEN** the user taps the `Delete account` row
- **THEN** the `DeleteAccountDialog` is displayed
- **AND** no local data is changed

### Requirement: DeleteAccountDialog requires the user to type their nickname to confirm

The `DeleteAccountDialog` MUST be a modal `AlertDialog` with:
- A title rendered in the theme's error color.
- A body that contains (a) a red warning paragraph stating that the account and all data will be permanently removed, (b) an inline "Export favorites" `OutlinedButton` (see the export-from-dialog requirement), and (c) a single-line `TextField` with the hint `Type your nickname to confirm` showing the user's actual nickname (rendered in monospaced type) for context.
- A `Cancel` button (dismisses the dialog without any state change).
- A `Delete` button (red, `Button` with error-container coloring) that is disabled until the trimmed text in the `TextField` exactly equals the user's `state.nickname` (case-sensitive comparison). The button MUST remain disabled on any whitespace, capitalization, or trailing/leading character mismatch.

The `TextField` value MUST be persisted in `AccountPageState.deleteAccountInput` so it survives a config change. Opening the dialog MUST clear the input.

#### Scenario: Delete button is disabled by default
- **WHEN** the dialog opens
- **THEN** the `TextField` is empty
- **AND** the `Delete` button is disabled

#### Scenario: Typing a partial nickname does not enable Delete
- **WHEN** the user types the first half of their nickname into the `TextField`
- **THEN** the `Delete` button remains disabled

#### Scenario: Typing the exact nickname enables Delete
- **WHEN** the user types their full nickname exactly as it appears on the Account page (case-sensitive, no extra whitespace)
- **THEN** the `Delete` button is enabled

#### Scenario: Adding extra whitespace disables Delete
- **WHEN** the user types their nickname with a leading or trailing space
- **THEN** the `Delete` button is disabled
- **AND** removing the whitespace re-enables the button

#### Scenario: Changing capitalization disables Delete
- **WHEN** the user types their nickname with a different case
- **THEN** the `Delete` button is disabled
- **AND** restoring the original case re-enables the button

#### Scenario: Cancelling the dialog clears the input on next open
- **WHEN** the user types into the `TextField` and then taps `Cancel`
- **THEN** the dialog is dismissed
- **AND** the next time the dialog opens, the `TextField` is empty

### Requirement: The dialog body exposes an inline "Export favorites" affordance

The `DeleteAccountDialog` body MUST contain an `OutlinedButton` labelled "Export favorites" (with the existing `Res.string.favorites_export_menu_item` text). Tapping it MUST call the same `FavoritesImportExportRepository.serializeExport()` + `FileHandler().saveFile(...)` path the Favorites page menu uses. The dialog MUST stay open during the export; the resulting snackbar (success or error) is emitted via the existing `AccountPage.events: Channel<SnackbarMsg>` channel so the user sees confirmation in the same UX as the menu-driven export.

#### Scenario: Tapping Export favorites triggers the standard export
- **WHEN** the dialog is open
- **AND** the user taps the `Export favorites` button
- **THEN** the `FavoritesImportExportRepository.serializeExport()` is invoked
- **AND** on a successful serialize, the `FileHandler().saveFile(...)` save dialog is shown with the suggested name `favorites-<YYYY-MM-DD>.json`
- **AND** on a non-null save result, the `favorites.export.success` snackbar is emitted
- **AND** on a `Result.Error` from the repository, the `favorites.export.error` snackbar is emitted
- **AND** the dialog remains open and the `Delete` button state is unchanged

### Requirement: AccountRepository.deleteAccount is the single orchestrator of the deletion flow

The system MUST provide an `AccountRepository` (Koin `@Single`) with a `suspend fun deleteAccount(): Result<Unit>` method that performs the following steps in order:

1. **Session pre-check**: call `sessionManager.currentSession`. If the session is `null`, return `Result.Error(AccountError.SessionExpired)` and stop.
2. **Remote deletion**: call `supabaseDb.deleteAccountRemote()`. If the result is `Result.Error`, return that error and stop — **no local state is modified**.
3. **Local wipe**: call `preferenceSource.wipeAll()` and `repository.clearLocalData()`. These two calls run inside a `try { } finally { isDeletingAccount = false }` block; if either throws, capture the throwable in `AccountError.LocalClearFailed(cause = e.message)` and continue to step 4 (the remote deletion is the source of truth — once the user is dropped, all local artefacts are dead).
4. **Sign out**: call `sessionManager.signOut()`. Any throwable here is also captured into `LocalClearFailed`; the `MainRootComponent.observeSessionStatus()` flow takes over and routes the user to the Login screen on `SessionStatus.NotAuthenticated`.
5. On full success, return `Result.Success(Unit)`. On any error from step 1, 2, or 3/4, return `Result.Error(AccountError.X)` with the original error type preserved.

The repository MUST be invoked from `AccountPage` inside a `scope.launch` block. The page MUST set `isDeletingAccount = true` in state before invoking the repository and MUST set `sessionLogout = true` on the success path so the existing `LogoutShimmer` covers the transition to the Login screen.

#### Scenario: Happy path deletes the user and routes to Login
- **WHEN** the user confirms deletion with a valid session
- **THEN** the `supabase.functions.invoke("delete-account")` call is made
- **AND** on a 200 response, `preferenceSource.wipeAll()` is called
- **AND** `repository.clearLocalData()` is called
- **AND** `sessionManager.signOut()` is called
- **AND** `sessionLogout` is set to `true` in `AccountPageState` (showing the `LogoutShimmer`)
- **AND** the `MainRootComponent` observes `SessionStatus.NotAuthenticated` and replaces the stack with `Config.Login()`

#### Scenario: Stale session aborts before any remote call
- **WHEN** the user confirms deletion
- **AND** `sessionManager.currentSession` is `null`
- **THEN** `deleteAccountRemote()` is **not** called
- **AND** `Result.Error(AccountError.SessionExpired)` is returned
- **AND** the dialog stays open and a snackbar tells the user their session has expired and to log in again
- **AND** the user is routed to the Login screen

#### Scenario: Remote failure leaves local state untouched
- **WHEN** the user confirms deletion
- **AND** `deleteAccountRemote()` returns `Result.Error`
- **THEN** `preferenceSource.wipeAll()` is **not** called
- **AND** `repository.clearLocalData()` is **not** called
- **AND** `sessionManager.signOut()` is **not** called
- **AND** a snackbar with the error message is emitted
- **AND** the dialog stays open so the user can retry

#### Scenario: Local wipe failure after remote success still signs the user out
- **WHEN** the user confirms deletion
- **AND** `deleteAccountRemote()` returns `Result.Success`
- **AND** `preferenceSource.wipeAll()` throws
- **THEN** `repository.clearLocalData()` is still attempted
- **AND** `sessionManager.signOut()` is still called
- **AND** the user is routed to the Login screen
- **AND** the captured error is returned as `Result.Error(AccountError.LocalClearFailed(cause))`

### Requirement: Supabase Edge Function delete-account atomically drops the user and their favorites

A Supabase Edge Function MUST be deployed at `supabase/functions/delete-account/index.ts` (Deno runtime, TypeScript). The function MUST:

1. Read the caller's JWT from the request `Authorization` header. If absent or invalid, return `401`.
2. Extract the caller's `user.id` (UUID) from the JWT. If absent, return `401`.
3. Create a supabase admin client using the `service_role` key (read from `Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")` — never logged, never returned to the caller).
4. In a **single Postgres transaction** (via the admin client's `rpc` call to `public.delete_own_user(target_user uuid)`):
   - delete all rows from `public.favorite_artists` where `user_id = target_user`;
   - delete the user from `auth.users` where `id = target_user`.
5. Return `200` on success, `500` on any Postgres / admin-API failure (with a generic error body — never include the service-role error detail in the response).

The function MUST NOT accept a target user id from the request body — the caller is identified by the JWT only, so a user can only delete their own account. The function MUST NOT log the JWT, the user id, or the service-role key. The function MUST be idempotent: a second call from the same JWT after a successful deletion returns `401` (no session) and is a no-op.

#### Scenario: Authenticated call deletes the caller's favorites and account
- **WHEN** the function is called with a valid bearer JWT for `user_id = X`
- **THEN** all rows in `favorite_artists` where `user_id = X` are deleted
- **AND** the row in `auth.users` where `id = X` is deleted
- **AND** the function returns `200`

#### Scenario: Missing or invalid JWT returns 401
- **WHEN** the function is called without a bearer header, or with an expired / malformed JWT
- **THEN** the function returns `401`
- **AND** no database writes occur

#### Scenario: Caller cannot delete a different user
- **WHEN** the function is called with a valid JWT for `user_id = X`
- **AND** the request body (if any) contains a `target_user` field of `Y ≠ X`
- **THEN** the request body's `target_user` is **ignored**
- **AND** the function uses `X` (from the JWT) as the target
- **AND** only the rows belonging to `X` are deleted

### Requirement: Postgres function delete_own_user wraps the deletion in a single transaction

A Postgres function MUST be created via a new migration at `supabase/migrations/<timestamp>_delete_own_user.sql`:

```sql
create or replace function public.delete_own_user(target_user uuid)
returns void
language plpgsql
security definer
set search_path = public, auth
as $$
begin
  delete from public.favorite_artists where user_id = target_user;
  delete from auth.users where id = target_user;
end;
$$;

revoke all on function public.delete_own_user(uuid) from public;
grant execute on function public.delete_own_user(uuid) to service_role;
```

The function MUST be `SECURITY DEFINER` so the caller (the Edge Function's `service_role` admin client) can touch `auth.users` (which is otherwise not exposed to PostgREST). The function MUST be granted only to `service_role` — no other role can invoke it. The two `delete` statements run in the same implicit transaction; a failure in either rolls both back, so partial deletion is impossible.

#### Scenario: Both deletes run atomically
- **WHEN** the function is invoked with a valid `target_user`
- **AND** the `favorite_artists` delete succeeds
- **AND** the `auth.users` delete fails (e.g. foreign-key violation)
- **THEN** neither delete is committed
- **AND** the favorites rows are still present afterwards
- **AND** the user is still present in `auth.users` afterwards

#### Scenario: Direct client invocation is rejected
- **WHEN** an `anon` or `authenticated` PostgREST role attempts to call `delete_own_user`
- **THEN** the call returns a permission error
- **AND** no data is modified

### Requirement: SupabaseDb exposes a deleteAccountRemote method

The `SupabaseDb` interface MUST gain a new method:

```kotlin
suspend fun deleteAccountRemote(): Result<Unit>
```

The `DefaultSupabaseDb` implementation MUST invoke `supabase.functions.invoke("delete-account")` with the current user's JWT (the supabase client already carries it from `AppModule.provideSupabaseClient()`). The implementation MUST map:
- HTTP `2xx` → `Result.Success(Unit)`
- HTTP `401` (or any auth error) → `Result.Error(AccountError.SessionExpired)`
- HTTP `4xx` / `5xx` / network failures → `Result.Error(AccountError.RemoteError(cause = e.message))`

The implementation MUST NOT log the response body (it may contain server diagnostics the user should not see).

#### Scenario: Successful remote deletion returns Success
- **WHEN** `deleteAccountRemote()` is called
- **AND** the Edge Function returns `200`
- **THEN** the method returns `Result.Success(Unit)`

#### Scenario: Edge Function auth failure maps to SessionExpired
- **WHEN** `deleteAccountRemote()` is called with a stale or missing JWT
- **AND** the Edge Function returns `401`
- **THEN** the method returns `Result.Error(AccountError.SessionExpired)`

#### Scenario: Edge Function server failure maps to RemoteError
- **WHEN** `deleteAccountRemote()` is called
- **AND** the Edge Function returns `500` or the call times out
- **THEN** the method returns `Result.Error(AccountError.RemoteError(cause))`
- **AND** `cause` is a non-empty human-readable string suitable for the snackbar

### Requirement: AccountError is a sealed ErrorType hierarchy

A new `sealed class AccountError : ErrorType()` MUST be created in the account domain layer, matching the existing pattern of `SupabaseError` / `SessionError` / `FavoritesImportExportError`. The hierarchy MUST contain at least:

- `AccountError.SessionExpired` — the caller's session is gone; route to Login.
- `AccountError.RemoteError(cause: String)` — the Edge Function call failed.
- `AccountError.LocalClearFailed(cause: String)` — local wipe / sign-out failed after a successful remote deletion; the user is already dropped, so the local error is best-effort cleanup.

The class MUST live in `composeApp/src/commonMain/.../screens/mainScreen/pages/account/domain/AccountError.kt`.

#### Scenario: Typed error is consumed by the AccountPage snackbar
- **WHEN** `AccountRepository.deleteAccount()` returns `Result.Error(AccountError.RemoteError("boom"))`
- **THEN** the `AccountPage` handler emits a `SnackbarMsg` whose message is `getString(Res.string.delete_account_error_remote, "boom")`

### Requirement: PreferenceSource exposes a wipeAll method

The `PreferenceSource` interface MUST gain a new method `suspend fun wipeAll(): Unit` that resets **every** persisted preference key (language, theme, dynamic mode, new-releases floor, and any other keys added in the future). The implementation MUST NOT be a no-op — it MUST call `clear()` on the underlying preferences storage or explicitly remove every known key. The existing `clearNewReleasesFloor()` method is unchanged (Logout keeps its narrow wipe). The new `wipeAll()` is invoked **only** by the account-deletion flow.

#### Scenario: wipeAll clears every key
- **WHEN** the user has language = `RU`, theme = `DARK`, dynamic mode = `OFF`, and a stored new-releases floor of `2026-06-15`
- **AND** `wipeAll()` is called
- **THEN** all four keys are removed
- **AND** the next read of any of those keys returns the default

#### Scenario: wipeAll is not called by the Logout flow
- **WHEN** the user taps `Logout` on the `Account` page
- **THEN** only `preferenceSource.clearNewReleasesFloor()` is called
- **AND** language / theme / dynamic mode preferences are preserved across the logout → re-login boundary

### Requirement: All strings are read from Compose resources

All new user-facing strings MUST be added to `composeApp/src/commonMain/composeResources/values/strings.xml` (and the `values-ru/strings.xml` translation file where it exists). The new keys MUST be at least:

- `account_danger_zone_title` — the red group title.
- `account_delete_account` — the row label.
- `delete_account_dialog_title` — the dialog title (red).
- `delete_account_dialog_warning` — the red warning paragraph.
- `delete_account_dialog_instruction` — the "Type your nickname to confirm" hint line.
- `delete_account_dialog_input_label` — the `TextField` label.
- `delete_account_dialog_confirm` — the `Delete` button label.
- `delete_account_export_favorites` — the inline "Export favorites" button label.
- `delete_account_error_session_expired` — the SessionExpired snackbar message.
- `delete_account_error_remote` — the RemoteError snackbar template (with a `%1$s` placeholder for `cause`).
- `delete_account_error_local_clear` — the LocalClearFailed snackbar template.

The English values MUST NOT be hardcoded in the dialog composable. The existing `ok_dialog_button` / `cancel_dialog_button` keys are reused for the dialog's dismiss button.

#### Scenario: All labels render from resources
- **WHEN** the Account page is opened on Android, iOS, or JVM
- **THEN** the danger zone group title, the delete-account row label, the dialog title, the warning text, the instruction, the input field label, the confirm / cancel button labels, and the export-favorites button label are all read from `Res.string` resources
- **AND** the Russian locale (if the device is set to Russian) renders the `values-ru/strings.xml` translations

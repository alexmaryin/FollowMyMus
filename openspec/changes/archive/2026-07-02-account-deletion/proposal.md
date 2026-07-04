## Why

Google Play requires every app that lets a user create an account to also let the user **delete that account from inside the app** (User Data policy, Account Deletion requirement). Today the app's only auth-state-change affordance is the small "logout" icon in the avatar block — there is no path that drops the user from `auth.users`, removes their `favorite_artists` rows from Supabase, or wipes their local state. Without it, the app cannot be published or update-listed once the rule is enforced.

## What Changes

- **Add a "Danger zone" group at the bottom of the `Account` page** with a red title. Tapping the header reveals a single row labelled `Delete account` (icon = `warning`/`delete` outline). Tapping the row opens a confirmation dialog.
- **Add a new confirmation dialog** (`DeleteAccountDialog`) — distinct from the existing `ConfirmationDialog` because it needs a `TextField`. The dialog body shows a red warning paragraph (data will be removed permanently) and instructs the user to type their nickname to confirm. The `Delete` button is enabled only when the trimmed input exactly matches `state.nickname` (case-sensitive). The dialog body also includes an inline `OutlinedButton` "Export favorites" that triggers the same `FileHandler.saveFile` path the Favorites page menu uses — reuses `FavoritesImportExportRepository.serializeExport()` and emits the existing `favorites.export.success` / `favorites.export.error` snackbar.
- **Add three new actions** to `AccountAction`:
  - `DeleteAccountClick` — toggles `isDeleteAccountDialogOpened` in `AccountPageState`.
  - `DeleteAccountInputChanged(input: String)` — updates a new `deleteAccountInput: String` field in `AccountPageState` (used by the dialog's `TextField`).
  - `ConfirmDeleteAccount` — kicks off the deletion flow (see design).
- **Extend `AccountPageState`** with `isDeleteAccountDialogOpened: Boolean = false`, `deleteAccountInput: String = ""`, and `isDeletingAccount: Boolean = false`. Defaults preserve the `@Serializable` saveable contract.
- **Add a new `SupabaseDb` method** `deleteAccountRemote(): Result<Unit>` on the existing `DefaultSupabaseDb` interface. The method calls `supabase.functions.invoke("delete-account")` with the current user's JWT. The Edge Function runs in the supabase project and uses the `service_role` key to: (i) delete all rows in `favorite_artists` where `user_id = auth.uid()`; (ii) call the supabase admin API to drop the user from `auth.users`. Both steps are wrapped in a single Postgres transaction inside the function so partial state is impossible.
- **Add a new `AccountRepository` (Koin `@Single`)** that orchestrates: pre-check `sessionManager.currentSession` → `supabaseDb.deleteAccountRemote()` → on success, `preferenceSource.wipeAll()` (NEW method) → `repository.clearLocalData()` → `sessionManager.signOut()`. On any `Result.Error` from the remote step, the local state is **left untouched** and a snackbar is emitted. On remote success, the local clear and signOut run even if one of them fails (the remote is the source of truth — once the user is dropped, all local artefacts are dead anyway).
- **Add a new typed error** `AccountError : ErrorType()` sealed class with `SessionExpired`, `RemoteError(cause: String)`, `LocalClearFailed(cause: String)` — matches the existing `SupabaseError` / `SessionError` / `FavoritesImportExportError` shape. Used by `AccountRepository.deleteAccount()`.
- **Add a new `PreferenceSource` method** `wipeAll()` that resets every persisted key (currently the only wipe is `clearNewReleasesFloor()`). The Logout flow keeps its current narrow wipe (`clearNewReleasesFloor` + Room); only account deletion wipes everything.
- **Add 9 new `Res.string` entries** for the danger-zone group title, delete-account row label, dialog title / warning / instruction / button labels, and the "Export favorites" button label. The `ok_dialog_button` / `cancel_dialog_button` defaults are reused where the labels match.
- **Add a new Supabase Edge Function** at `supabase/functions/delete-account/index.ts` and a single SQL migration at `supabase/migrations/<ts>_delete_account.sql` that grants the function caller the `service_role` privilege (and a `delete_own_user(uuid)` `SECURITY DEFINER` Postgres function the Edge Function calls to keep the drop atomic). The repo's existing `supabase/config.toml` already declares the functions directory; this is the first function.

## Capabilities

### New Capabilities

- `account-deletion`: The full set of behaviors described in the spec — the `Account` page "Danger zone" group, the new confirmation dialog with the type-your-nickname pattern, the inline "Export favorites" affordance, the orchestrating `AccountRepository`, the Supabase `delete-account` Edge Function and its `delete_own_user` SQL function, the typed `AccountError` hierarchy, the `PreferenceSource.wipeAll()` method, and the `SupabaseDb.deleteAccountRemote()` method. This is the spec being created at `openspec/specs/account-deletion/spec.md`.

### Modified Capabilities

None. The existing `favorites-import-export` spec is unaffected — the new inline export button reuses the existing `FavoritesImportExportRepository` and the existing `FileHandler.saveFile` plumbing without adding new behavior to the favorites import/export surface. The existing `account` page surface is small (logout only) and has no spec yet.

## Impact

- **New files**:
  - `supabase/functions/delete-account/index.ts` — Deno Edge Function (TS) that uses the `service_role` key to delete the caller's `favorite_artists` rows and the caller from `auth.users` atomically.
  - `supabase/migrations/<ts>_delete_own_user.sql` — creates the `public.delete_own_user(uuid)` `SECURITY DEFINER` function the Edge Function invokes.
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/domain/AccountRepository.kt` — `@Single` orchestrator: session pre-check + remote call + local wipe + signOut.
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/domain/AccountError.kt` — sealed `AccountError : ErrorType()` hierarchy.
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/ui/components/DeleteAccountDialog.kt` — new `AlertDialog` with a `TextField`, red title, body text, and an inline "Export favorites" `OutlinedButton`.
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/ui/components/DangerZoneGroup.kt` — collapsible group header (uses `AnimatedVisibility` to reveal the delete row).
  - JVM unit tests in `composeApp/src/jvmTest/`.

- **Modified files**:
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/domain/nestedNavigation/AccountAction.kt` — adds `DeleteAccountClick`, `DeleteAccountInputChanged(input: String)`, `ConfirmDeleteAccount`.
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/domain/AccountPageState.kt` — adds `isDeleteAccountDialogOpened`, `deleteAccountInput`, `isDeletingAccount` (all with defaults).
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/domain/AccountPage.kt` — wires the three new actions; injects `AccountRepository`; handles `ConfirmDeleteAccount` in a `scope.launch` with snackbar emission; sets `sessionLogout = true` on success so the existing `LogoutShimmer` covers the post-signout transition.
  - `composeApp/src/commonMain/.../screens/mainScreen/pages/account/ui/parts/PreferencesUi.kt` — adds the new `DangerZoneGroup` and the new `DeleteAccountDialog`; wires the inline export button to call the existing `FavoritesImportExportRepository.serializeExport()` via the page's existing `events` channel.
  - `composeApp/src/commonMain/.../supabase/domain/SupabaseDb.kt` — adds `suspend fun deleteAccountRemote(): Result<Unit>` to the interface.
  - `composeApp/src/commonMain/.../supabase/data/DefaultSupabaseDb.kt` — implements `deleteAccountRemote()` as `supabase.functions.invoke("delete-account")` (no payload; the JWT identifies the caller).
  - `composeApp/src/commonMain/.../preferences/PreferenceSource.kt` — adds `suspend fun wipeAll()` (clears all keys; previously the only wipe was `clearNewReleasesFloor()`).
  - `composeApp/src/commonMain/composeResources/values/strings.xml` (+ `values-ru/strings.xml` etc.) — adds 9 new `Res.string` entries.
  - `supabase/config.toml` — no change; the Edge Function is auto-discovered.

- **KSP**: no new Koin module-level providers. `AccountRepository` is `@Single` and is auto-discovered by the existing `@ComponentScan` on `AppModule` and `DbModule`.

- **iOS**: no new permissions, no new entitlements. The Edge Function call uses the existing Ktor `HttpClient` already configured for Supabase in `AppModule.provideSupabaseClient()`.

- **Android**: no new permissions. The Edge Function call uses the same path the existing `DefaultSupabaseDb.addRemoteFavoriteArtist` / `removeRemoteFavoriteArtist` use.

- **Supabase schema**: one new SQL migration (`delete_own_user` SECURITY DEFINER function) and one new Edge Function. The existing `favorite_artists` table is unchanged — its existing RLS policy already restricts reads/writes to `auth.uid()`.

- **Database migrations (Room)**: none. `RoomRepository.clearLocalData()` already drops every cached table; the new code reuses it.

- **Logout flow**: unchanged. The existing logout path keeps its narrow wipe (`clearNewReleasesFloor()` + Room clear) — the new `wipeAll()` method is **only** used by account deletion.

- **Out of scope**: rate-limiting the deletion (the user can only delete their own account once); a re-authentication step (the Edge Function trusts the JWT, which is a real account token); canceling an in-flight delete after it has been issued to Supabase; preserving an "account deletion scheduled, will be purged in N days" grace period (the deletion is immediate and irreversible, matching the GitHub UX the spec mimics); multi-account support; a "delete account" entry point on the Login screen (the spec scopes the change to authenticated users only).

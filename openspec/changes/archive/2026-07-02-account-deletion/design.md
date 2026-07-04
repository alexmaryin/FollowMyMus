## Context

The project is a Kotlin Multiplatform app (Android, iOS, JVM Desktop) backed by Supabase for auth and a remote `favorite_artists` table. Today the only auth-state-change affordance is the `Logout` icon on the avatar — it clears `Room` + `clearNewReleasesFloor()` + `sessionManager.signOut()`. Google Play's "Account Deletion" policy requires that the user can also **permanently delete their account from inside the app** (not merely log out), which means dropping the user from `auth.users` and removing their rows from the remote `favorite_artists` table.

The Supabase client in this codebase is built with the `publishableKey` (anon JWT) only — `AppModule.provideSupabaseClient()` in `core/di/apiModule.kt:69`. The anon key has zero privilege over `auth.users` (the table isn't even exposed via PostgREST), so the deletion must be performed by a privileged caller: a Supabase Edge Function holding the `service_role` key, or a `SECURITY DEFINER` Postgres function callable by `service_role`. The repo's `supabase/config.toml` exists but no `functions/` or `migrations/` directory has been authored yet — this change is the first.

The Account page is a Decompose child stack (`Account` / `PrivacyPolicy` / `About`) under `MainRootComponent` and uses the existing `saveableMutableValue` + `Channel<SnackbarMsg>` plumbing. The `Logout` action and its `ConfirmationDialog` are the natural template for the new "Delete account" affordance, with the new wrinkle of a `TextField` confirmation (the existing dialog has no input slot). After `signOut()`, the existing `MainRootComponent.observeSessionStatus()` flow already replaces the stack with `Config.Login()` — so the navigation half of "logout after delete" is free.

## Goals / Non-Goals

**Goals:**

- Ship a "Delete account" affordance on the `Account` page that is discoverable but visually separated from the rest of the preferences (red `Danger zone` group at the bottom).
- Require the user to type their nickname to confirm — the same friction the GitHub danger-zone dialog uses.
- Offer the user a one-tap "Export favorites" path from inside the dialog so they can back up before destroying the data.
- Run the remote deletion and the local wipe in the right order: **remote first, sign-out last** (the JWT must be alive when the Edge Function is called, and `signOut()` triggers the navigation to Login).
- Use a Supabase Edge Function for the privileged work — no `service_role` key is ever shipped in the APK.
- Make the remote deletion atomic: favorites and `auth.users` drop in a single Postgres transaction; partial deletion is impossible.
- Reuse the existing `Result<T>` + `ErrorType` + `saveableMutableValue` + snackbar-channel patterns.

**Non-Goals:**

- Re-authentication before the delete (the JWT is treated as a real session token; if the user is stale, the Edge Function returns 401 and we route them to Login).
- A "scheduled deletion with grace period" UX (the spec is immediate and irreversible, matching the GitHub pattern).
- A deletion entry point on the Login screen or on the splash screen.
- Multi-account / "switch user" support.
- Cancelling an in-flight delete after it has been issued to Supabase.
- Logging the user out via a new path (the existing `Logout` flow is unchanged — narrower wipe, no remote call).
- A bulk-delete of MediaBrainz cover-art cache or transient resources (the existing `RoomRepository.clearLocalData()` already handles this).

## Decisions

### D1. Edge Function over `SECURITY DEFINER` RPC exposed to clients

**Why:** The Edge Function gives us a clean place to (a) validate the JWT, (b) do logging / metrics on the privileged path, (c) keep the `service_role` key on the server, and (d) call the Postgres `delete_own_user` function inside the same Deno request. A naked RPC exposed to `authenticated` would be callable from any device with a valid JWT but with no server-side logging and no future evolution path (e.g. email the user "your account was deleted", or a 7-day grace period).

**Alternatives considered:**

- Naked `SECURITY DEFINER` RPC granted to `authenticated`. Simpler to deploy but no logging hook, no future-proofing.
- Admin client in the app (service-role key in `BuildKonfig`). Insecure — the key is extractable from the APK. Out of the question.
- Direct Postgres connection from the app. Requires a long-lived DB password in the app. Worse than admin client.

**Chosen:** Edge Function, calling a `SECURITY DEFINER` `delete_own_user(uuid)` RPC internally. The RPC is **not** exposed to anon / authenticated; only `service_role` can call it. This is the "key on the server" pattern Supabase recommends.

### D2. Single transaction inside `delete_own_user`, not two calls in the Edge Function

**Why:** If the Edge Function does `delete from favorite_artists` as one admin-client call and `admin.deleteUser(uid)` as a second, a crash between the two leaves the user with **no favorites but a live account** — they would have to re-sign-up and start over. Wrapping both in one Postgres function makes the failure mode atomic: either both commits succeed or neither does.

**Alternatives considered:**

- Two sequential admin calls in the Edge Function. No atomicity, no rollback.
- Two `service_role`-granted statements in a stored procedure invoked by the Edge Function. Equivalent in atomicity; the Edge Function's call is then a single `rpc("delete_own_user", { target_user })` which is the cleanest API.

**Chosen:** `delete_own_user(target_user uuid)` `SECURITY DEFINER` Postgres function called by the Edge Function via the admin client's `rpc(...)`. Both `delete from favorite_artists` and `delete from auth.users` run inside the function's implicit transaction; either both commit or neither does.

### D3. The Edge Function trusts the JWT and ignores any `target_user` in the body

**Why:** A user must only be able to delete their own account. If the body could carry a different `target_user`, a stolen JWT could be used to nuke arbitrary users. The JWT is the only source of truth for the target. The function reads the user id from the JWT and uses that as the target — body fields are ignored.

**Alternatives considered:**

- Read `target_user` from the body and check it matches the JWT. Adds a check that we can simply skip.
- Read `target_user` from a header. Same problem as the body.

**Chosen:** ignore the body. The function only reads the JWT.

### D4. UI reveal pattern: collapsible group → single row, not a single tappable row

**Why:** The user spec said "clicking the section header reveals an icon button with label Delete account" — that maps to a collapsible group with a single row inside, matching the GitHub pattern. The collapse is a soft friction layer: most users will never expand the danger zone, but it's discoverable in two taps.

**Alternatives considered:**

- A single tappable `PreferencesItem` at the bottom of the existing `About` group with a red icon. One less tap, but the affordance is not visually distinct enough — it looks like the privacy / about rows above it.

**Chosen:** collapsible `DangerZoneGroup` (a new `PreferencesGroup` variant with a red title) whose `AnimatedVisibility` reveals a single `Delete account` row on tap. The row uses the standard `PreferencesItem` shape so the layout matches the rest of the page.

### D5. `ConfirmationDialog` is extended, not replaced; new `DeleteAccountDialog` lives next to it

**Why:** The existing `ConfirmationDialog` is reused in two places (Account logout, Favorites remove) and has no input slot. Adding a `TextField` parameter would ripple through both call sites. A dedicated `DeleteAccountDialog` keeps the existing dialog simple and isolates the type-to-confirm UX to the one feature that needs it.

**Alternatives considered:**

- Extend `ConfirmationDialog` with an optional `textField: (@Composable () -> Unit)?` slot. Cleaner in theory; in practice it forces every call site to decide between two shapes.
- Compose a new `Dialog` from scratch in the Account page. Misses the chance to share the title/text/button structure with future similar dialogs.

**Chosen:** new `DeleteAccountDialog` composable in `screens/mainScreen/pages/account/ui/components/`, separate from the generic `ConfirmationDialog` in `screens/commonUi/`. Both share visual conventions (Material 3 `AlertDialog`, same error-color title pattern).

### D6. Case-sensitive, trimmed nickname match

**Why:** Per the user decision. Matches GitHub's behavior. The dialog trims the input before comparing, so trailing newlines from soft-keyboards don't break the comparison.

**Alternatives considered:**

- Case-insensitive match. More forgiving but lets typos slip through.
- No trim. A single trailing space disables Delete — too pedantic for soft-keyboard users.

**Chosen:** `input.trim() == state.nickname` (case-sensitive). The `TextField` is `singleLine = true` so internal whitespace is naturally absent.

### D7. `AccountRepository.deleteAccount()` is the single orchestrator; `AccountPage` invokes it from a `scope.launch`

**Why:** The orchestration has a non-trivial control flow (session pre-check → remote call → local wipe → signOut → typed error mapping). Putting it in a `@Single` repository class (auto-discovered by `@ComponentScan`) keeps the page thin and makes the flow unit-testable in `jvmTest` with MockK. The page emits snackbars and toggles `sessionLogout` / `isDeletingAccount` based on the `Result` it gets back.

**Alternatives considered:**

- All orchestration inside `AccountPage.invoke`. Couples the page to the supabase client and to `PreferenceSource`; harder to test.
- A new `viewModel` layer. The codebase uses Decompose components as its view-model layer; no need for a second one.

**Chosen:** `AccountRepository` (Koin `@Single`) is the single source of truth for the deletion flow. The page's role is to drive the dialog UI and translate the `Result` into state changes + snackbar messages.

### D8. `PreferenceSource.wipeAll()` exists only for account deletion; Logout keeps its narrow wipe

**Why:** Logout is a recoverable state — the user might re-login. The narrow wipe (`clearNewReleasesFloor()` + Room clear) is intentional: the user's language / theme preferences survive the logout. Account deletion is terminal: the user is gone, their preferences have no meaning. Wiping all keys makes the next sign-up start from a clean slate.

**Alternatives considered:**

- Reuse `wipeAll()` for Logout too. Surprising for the user; their next sign-up would not honor their saved language.
- Do nothing for preferences on account deletion. Leaves stale `nickname` / language / theme keys in storage; the next sign-up of a *different* user on the same device inherits them.

**Chosen:** `PreferenceSource.wipeAll()` exists, is **only** called by the account-deletion flow, and resets every key. The existing `clearNewReleasesFloor()` is unchanged.

### D9. The delete-account dialog stays open on stale-session and remote-failure; closes only on success

**Why:** On a stale session, the user needs to log in again — closing the dialog and re-prompting for a nickname after they log in is awkward. The dialog stays open; the page emits a snackbar ("Your session has expired") and the `MainRootComponent` route replacement takes the user to Login. On a remote error, the dialog stays open so the user can retry without re-typing. On success, the dialog is closed (state is reset) and `sessionLogout = true` triggers the shimmer → Login transition.

**Alternatives considered:**

- Auto-close the dialog on any error. User has to re-tap the row, re-type their nickname, and retry — too much friction for a transient network error.
- Auto-close the dialog only on success. Same as the chosen design.

**Chosen:** dialog closes only on success. Stale session and remote errors keep the dialog open.

### D10. `sessionLogout = true` reuses the existing `LogoutShimmer` for the post-delete transition

**Why:** The visual transition from "deleted" to "Login" is the same as "logged out" → "Login". Reusing the existing shimmer keeps the UX consistent and avoids a new loading state.

**Alternatives considered:**

- A new "Deleting account…" shimmer. Adds a new string, a new state field, and visual inconsistency.

**Chosen:** on `Result.Success(Unit)`, set `sessionLogout = true` (same flag the existing `Logout` flow sets). The `LogoutShimmer` covers the transition; `MainRootComponent.observeSessionStatus()` does the navigation.

## Risks / Trade-offs

**[Risk] The Edge Function holds the `service_role` key — a leaked function source is a leak of the key.** → **Mitigation:** the `service_role` key is read from `Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")` at runtime, never inlined in the source. The function is deployed via `supabase functions deploy`, which keeps the env var in the supabase project's secret store. Linting rule: `rg -n "service_role" supabase/` must only show the `import` statement and the env-var read, never a literal key.

**[Risk] The `delete_own_user` SQL function is `SECURITY DEFINER` and touches `auth.users`. A future migration that changes the `search_path` could let a malicious role redirect the function's writes.** → **Mitigation:** the function sets `set search_path = public, auth` explicitly (the migration script). The function is `revoke`'d from `public` and only `grant execute`'d to `service_role`. Reviewed in code review; future migrations touching this function must re-verify the grants.

**[Risk] The user types the wrong case of their nickname and is confused why the button is disabled.** → **Mitigation:** the `TextField` `supportingText` shows the exact expected nickname (in monospaced type) so the user can see what they need to type. The hint `Type your nickname to confirm` is shown above the input.

**[Risk] The deletion is irreversible. A user who taps Delete by mistake has no recourse.** → **Mitigation:** the friction is the explicit, intentional design. The text says "permanently", the warning is in the error color, and the type-your-nickname gate forces the user to read the screen. A future change could add a 5-second "undo" toast, but that complicates the spec and is explicitly out of scope.

**[Risk] `AccountRepository.deleteAccount()` is the single orchestrator and the `AccountPage` `scope.launch` block is a single point of failure if any dependency throws.** → **Mitigation:** every dependency call is wrapped in `try { } catch (t: Throwable) { ... }` and mapped to a typed `AccountError`. The page's `scope` is `componentContext.coroutineScope() + SupervisorJob()` (existing setup), so a failure in one child coroutine does not crash the parent.

**[Risk] The Edge Function call requires a live network. A user with no network who somehow reaches this dialog is stuck.** → **Mitigation:** the dialog's `Delete` button is enabled when the nickname matches. Tapping it triggers the Edge Function call; on network failure the call returns `Result.Error(AccountError.RemoteError(...))` and the dialog stays open with a snackbar. The user can wait for connectivity and retry.

**[Risk] The `deleteAccountRemote()` call must happen *before* `sessionManager.signOut()`. If the page is restarted mid-flow (process death), the deletion may be partially done.** → **Mitigation:** the Edge Function's `delete_own_user` is atomic — partial state is impossible. A second sign-in attempt by the same user fails with a "user does not exist" error. If the process dies after the remote deletion but before `signOut()`, the local app still thinks the user is authenticated; the next `MainRootComponent.observeSessionStatus()` tick will see a stale token, the `currentSession` pre-check will fail, and the user is routed to Login.

**[Risk] The Supabase anon key can see and edit `favorite_artists` rows for the current user via RLS. A user could pre-delete all their favorites via the existing `removeRemoteFavoriteArtist` call before the deletion. The Edge Function then deletes zero rows.** → **Mitigation:** this is the expected behavior. The function is idempotent in terms of "no favorites to delete is fine". The `auth.users` deletion still happens.

**[Risk] The `DangerZoneGroup` is rendered for every user, but the `Delete` button is enabled only when the typed nickname matches. A malicious overlay or accessibility tool could programmatically tap `Delete` after the user types their nickname but before they confirm.** → **Mitigation:** the dialog's `Delete` button is the only confirmation. There is no separate "are you sure" step. The screen is the user's final chance to back out via `Cancel`. This matches the GitHub pattern.

## Migration Plan

This change is additive: no schema migration, no breaking API change, no destructive upgrade path. Deploy order:

1. **Supabase migration**: apply `supabase/migrations/<timestamp>_delete_own_user.sql` via `supabase db push` (or equivalent CI). This creates the `public.delete_own_user(uuid)` function and grants it to `service_role`. Roll-forward: re-run the migration; it is `create or replace` so the function is replaced atomically.
2. **Supabase Edge Function**: deploy `supabase/functions/delete-account/index.ts` via `supabase functions deploy delete-account`. The function reads `SUPABASE_SERVICE_ROLE_KEY` from the project's secret store (added by `supabase secrets set`).
3. **App build**: bump the app to a new version. The new strings, the new dialog, the new actions, and the new repository are picked up by the existing KSP / Koin / Compose Resources pipeline — no plugin or build-config change.
4. **Verification**: see the spec scenarios. The `Account page exposes a Danger zone group with a Delete account row` scenario is the primary smoke test.

Rollback: remove the Edge Function (`supabase functions delete delete-account`) and the migration (`supabase db reset` to dev, or a follow-up migration that drops the function). Revert the app commit. The user is unaffected because no data has been deleted during the rollback window.

## Open Questions

None. All design decisions are resolved (see the proposal and the spec for the full set of resolved decisions).

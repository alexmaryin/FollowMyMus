# New Releases Capability

## Purpose

The New Releases page surfaces release-groups from the user's favorite artists released within a recent window. Each row carries a three-state lifecycle (UNSEEN, SEEN, DISMISSED) so the user can tell what's new, what they've already opened, and what they've explicitly hidden. The page is the third tab in the main pager (`PagerConfig.Releases`), and is empty for users with no favorites.

The page's two app-level settings (the sync floor and the "last updated" timestamp) are stored in DataStore preferences — not in the Room database — and follow the same `Flow<T>` getter / `suspend` setter pattern as the existing theme, language, and dynamic-mode settings.

## Requirements

### Requirement: App settings live in DataStore preferences, not in a Room table

The system MUST store the New Releases app settings in the existing DataStore-backed `PreferenceSource` as `stringPreferencesKey` entries — `new_releases_last_opened_day` and `new_releases_last_sync_completed_at` — rather than in a Room entity or DAO. The values MUST be ISO-8601 strings (`LocalDate.toString()` for the floor, `Instant.toString()` for the timestamp). The system MUST expose the settings as a `Flow<AppSettings>` from `PreferenceSource.getAppSettings()` and as a `suspend fun setNewReleasesFloor(day: LocalDate, now: Instant)` that updates both keys atomically in a single `prefs.edit { }` block. The settings file is `.preferences_pb`, distinct from the Room database file. Partial-sync progress is also stored in the same DataStore (see Requirement: Partial New Releases sync persists completed batches).

Clearing the floor MUST also remove the persisted sync-progress keys in the same `prefs.edit { }` block, and MUST cancel any in-flight New Releases sync and prevent it from writing floor, progress, Room rows, or cover URLs after the clear. The system MUST NOT update the floor or persist sync progress when the favorite artists list is empty. The settings and sync progress MUST survive the v1→v2 destructive Room migration described below, because they are stored in a separate file.

The system MUST NOT add an `app_settings` entity, an `AppSettingsDao`, or any Room column for the floor, the last-sync timestamp, or sync progress. Writing a setting or progress MUST go through the DataStore extension, not through the Room database.

#### Scenario: AppSettings has no Room presence

- **WHEN** the Room database is inspected at v2
- **THEN** there is no `app_settings` table
- **AND** there is no `AppSettingsDao` registered
- **AND** the new-releases settings and sync progress live only in `.preferences_pb`

#### Scenario: First sync ever — no DataStore floor

- **WHEN** the user opens the New Releases page for the first time
- **AND** `PreferenceSource.getAppSettings().first().newReleasesLastOpenedDay` is `null`
- **THEN** the system fetches all release-groups with `first-release-date >= today - 30 days`
- **AND** persists them in the `new_releases` table with state `UNSEEN`

#### Scenario: Subsequent sync — DataStore floor is set

- **WHEN** the user opens the New Releases page
- **AND** `PreferenceSource.getAppSettings().first().newReleasesLastOpenedDay` is set to a date D
- **THEN** the system fetches all release-groups with `first-release-date > D`
- **AND** on successful completion calls `PreferenceSource.setNewReleasesFloor(today, Clock.System.now())` — a single `prefs.edit { }` that updates both keys atomically

#### Scenario: Settings survive a destructive Room migration

- **WHEN** the v1→v2 destructive migration runs on open
- **THEN** the Room database is reset
- **AND** the DataStore `.preferences_pb` is unaffected
- **AND** the next sync uses the previously-persisted `newReleasesLastOpenedDay` (if any)

#### Scenario: Atomic write of the floor and the timestamp

- **WHEN** the sync completes successfully and the repository calls `setNewReleasesFloor(day, now)`
- **THEN** the `prefs.edit { }` block is atomic — both keys are visible to subsequent `getAppSettings().first()` callers, or neither is (if the write fails)
- **AND** no caller ever observes a half-updated state (floor updated, timestamp not yet, or vice versa)

#### Scenario: Clearing the floor removes sync progress

- **WHEN** the sync floor is cleared (e.g. Restore Last Month or logout)
- **THEN** `new_releases_last_opened_day`, `new_releases_last_sync_completed_at`, and all sync-progress keys are removed in the same `prefs.edit { }` block
- **AND** any in-flight New Releases sync is cancelled and performs no further writes

#### Scenario: Empty favorites list leaves floor and progress unchanged

- **WHEN** the user opens New Releases while following no artists
- **THEN** the floor is not updated
- **AND** no sync progress is persisted

### Requirement: New Releases page is in the main pager

The system MUST provide a New Releases page that occupies the `PagerConfig.Releases` slot in the main pager. The page MUST be reachable via the bottom navigation bar. The page MUST display a list of release-groups from the user's favorite artists, sorted by `first-release-date` descending.

#### Scenario: User opens the New Releases page

- **WHEN** the user taps the Releases tab in the bottom navigation
- **THEN** the system displays the New Releases page
- **AND** starts a sync of new releases in the background

#### Scenario: User has no favorites

- **WHEN** the user opens the New Releases page
- **AND** the favorites list is empty
- **THEN** the system displays an empty state with a "follow some artists to see new releases" message
- **AND** does not call the MusicBrainz search endpoint

### Requirement: New releases are auto-synced on page open

The system MUST trigger a sync of new releases when the New Releases page is opened. The sync MUST be triggered via `lifecycle.doOnStart` of the host, mirroring the pattern used by `FavoritesHost` and `ArtistsHost`. The sync MUST run in the host's `viewModelScope` and MUST honor coroutine cancellation when the user navigates away.

The system MUST read the sync floor by reading the `Flow<AppSettings>` from `PreferenceSource.getAppSettings().first()` — NOT by querying any Room table. The floor is `today - 30 days` on the first sync (when the floor is `null`) and `floor + 1 day` on every subsequent sync.

#### Scenario: First ever sync

- **WHEN** the user opens the New Releases page for the first time
- **AND** the DataStore-backed `AppSettings.newReleasesLastOpenedDay` is `null`
- **THEN** the system fetches all release-groups from the user's favorite artists with `first-release-date >= today - 30 days`
- **AND** persists them in the `new_releases` table with state `UNSEEN`

#### Scenario: Subsequent sync

- **WHEN** the user opens the New Releases page
- **AND** the DataStore-backed `AppSettings.newReleasesLastOpenedDay` is set to a date D
- **THEN** the system fetches all release-groups from the user's favorite artists with `first-release-date > D`
- **AND** on successful completion calls `setNewReleasesFloor(today, now)` to update the DataStore-backed `AppSettings`

#### Scenario: Sync runs in background

- **WHEN** a sync is running
- **AND** the user scrolls the list
- **THEN** the list is populated with results from already-completed batches
- **AND** the user can interact with the list (scroll, open releases) while later batches are still being fetched

### Requirement: New releases are fetched in batches respecting MusicBrainz rate limits

The system MUST fetch new releases in batches of 50 favorite-artist ids and send each batch as one `GET /ws/2/release-group?query=firstreleasedate:[startDay TO today] AND arid:(id1 OR id2 OR ... OR idN)&limit=50&offset=M&fmt=json` request (query field `firstreleasedate`; wire field `first-release-date`). It MUST paginate within a batch at `limit=50` (`PagingDefaults.API_PAGE`), advancing `offset` by the returned item count, until `offset >= count`, an empty page, or the page cap is reached.

#### Scenario: User has 30 favorite artists

- **WHEN** the user has 30 favorite artists
- **THEN** the system issues exactly one search request per sync (30 ≤ 50)
- **AND** iterates offset 0, 50, 100, ... until the response count is exhausted

#### Scenario: User has 500 favorite artists

- **WHEN** the user has 500 favorite artists
- **THEN** the system issues 10 search requests per sync (500 / 50 = 10 batches)
- **AND** serializes them through the shared throttle with at least 1 second between requests

#### Scenario: A batch returns more than 100 results

- **WHEN** a single batch query returns `count > 100`
- **THEN** the system pages through the batch with `offset=0, 50, 100, ...` until the count is exhausted
- **AND** the shared throttle spaces these page requests by 1 second as well

### Requirement: All MusicBrainz API calls go through the rate-limited queue

The system MUST route every MusicBrainz API call through one shared, cancellation-aware throttle. The throttle MUST enforce at least 1 second between any two MusicBrainz requests. Waiting for a throttle slot MUST be cancellable: cancelling a caller MUST discard its pending work and cancel its in-flight request, without leaving work queued or blocking other callers.

#### Scenario: Two consecutive API calls

- **WHEN** the repository issues two consecutive MusicBrainz API calls
- **THEN** the second call starts at least 1 second after the first call completes

#### Scenario: Existing repository is retrofitted

- **WHEN** `ApiReleasesRepository.syncReleases` issues a paginated loop of `searchReleases` calls
- **THEN** each call is throttled through the shared throttle
- **AND** the loop's total wall-clock time is at least `(pageCount - 1) * 1000ms`

#### Scenario: Cancellation mid-queue

- **WHEN** the caller's coroutine is cancelled while a request is waiting for a throttle slot
- **THEN** the pending request is not sent
- **AND** the caller's in-flight request, if any, is cancelled
- **AND** other callers' future requests still execute normally

### Requirement: New releases have a three-state lifecycle

The system MUST track each row in `new_releases` with one of three states: `UNSEEN`, `SEEN`, or `DISMISSED`. A new release-group MUST be inserted with state `UNSEEN`. When the user opens the release (the media details panel is shown), the system MUST transition the row to `SEEN`. When the user swipes the row to dismiss, the system MUST transition the row to `DISMISSED`. The transition from `UNSEEN` to `SEEN` MUST be one-way. The transition from `SEEN` to `DISMISSED` MUST be allowed.

#### Scenario: New release is marked unseen

- **WHEN** a release-group is fetched for the first time
- **THEN** the row is inserted into `new_releases` with state `UNSEEN`

#### Scenario: User opens a release

- **WHEN** the user taps a release-group
- **AND** the media details panel opens for that release
- **THEN** the row's state is updated from `UNSEEN` to `SEEN`
- **AND** the dot indicator is no longer rendered for that row

#### Scenario: User swipes to dismiss

- **WHEN** the user swipes a release-group row to dismiss
- **THEN** the row's state is updated to `DISMISSED`
- **AND** the row is no longer rendered in the list

#### Scenario: User re-opens a previously seen release

- **WHEN** the user opens a release whose state is `SEEN`
- **THEN** the state remains `SEEN` (no transition back to `UNSEEN`)

### Requirement: Unseen releases render with a dot indicator and bold title

The system MUST render rows in state `UNSEEN` with a visible dot indicator and a bold title text style. Rows in state `SEEN` MUST be rendered without the dot and with a regular (non-bold) title text style. Rows in state `DISMISSED` MUST NOT be rendered in the list at all.

#### Scenario: Unseen row in the list

- **WHEN** the user views the New Releases page
- **AND** the list contains both UNSEEN and SEEN rows
- **THEN** UNSEEN rows display a dot and a bold title
- **AND** SEEN rows do not display a dot and have a regular title weight

#### Scenario: All releases are seen

- **WHEN** every release in the list has state `SEEN`
- **THEN** no dots are rendered
- **AND** the page still shows the list (it is not empty)

### Requirement: Re-syncing preserves existing release state

The system MUST upsert fetched release-groups into `new_releases` in a way that preserves the `state` column for any row that already exists. The system MUST update the mutable fields (title, disambiguation, cover URL, first-release-date) for existing rows, but MUST NOT overwrite the `state` column with the default value on a re-fetch.

#### Scenario: Re-fetch after user has seen a release

- **WHEN** a release is in state `SEEN` in the local table
- **AND** the same release is fetched again from MusicBrainz
- **THEN** the row's `state` remains `SEEN` (it is NOT reset to `UNSEEN`)

#### Scenario: Re-fetch after user has dismissed a release

- **WHEN** a release is in state `DISMISSED` in the local table
- **AND** the same release is fetched again from MusicBrainz
- **THEN** the row's `state` remains `DISMISSED`
- **AND** the row remains hidden from the list

#### Scenario: Newly fetched release-group

- **WHEN** a release-group is fetched that does not yet exist in the table
- **THEN** the row is inserted with state `UNSEEN`

### Requirement: New releases are grouped by artist with in-line headers

The system MUST group the list of new releases by artist using the `PagingData<T>.groupedBy` extension, with a group key that carries both the artist's MusicBrainz id and name. Headers MUST be rendered in-line (non-sticky), matching the existing per-artist releases panel. Each artist group MUST show the artist name as the header. Headers MUST be tappable; a tap MUST identify the artist by both id and name.

#### Scenario: Releases span multiple artists

- **WHEN** the loaded releases include items from three different artists
- **THEN** the list shows three artist-name headers, each followed by their release-groups
- **AND** the headers are in-line with the rest of the list (they scroll with the content)

#### Scenario: Two artists share a name

- **WHEN** the loaded releases include items from two different artists with the same display name
- **THEN** each artist gets its own header with a unique list key
- **AND** tapping either header identifies the correct artist by id

### Requirement: Tap on an artist header opens the artist's page in Favorites

The system MUST navigate to the tapped artist's page when the user taps an artist group header on the New Releases list. The navigation MUST switch the main pager to the Favorites page and open that artist's releases panel via the existing `FavoritesHostAction.ShowReleases` mechanism. The bottom navigation indicator MUST reflect the Favorites page after the switch. The navigation MUST work whether or not the Favorites page has been opened before in the current session.

#### Scenario: User taps an artist header

- **WHEN** the user taps an artist group header in the New Releases list
- **THEN** the main pager switches to the Favorites page
- **AND** the tapped artist's releases panel opens with the artist's releases
- **AND** the bottom navigation bar highlights the Favorites tab

#### Scenario: Favorites page was never opened in this session

- **WHEN** the user taps an artist group header
- **AND** the Favorites page component has not been created yet in this session
- **THEN** the request is buffered until the Favorites page is created
- **AND** the tapped artist's releases panel opens once the page is available

#### Scenario: Back after navigating to the artist page

- **WHEN** the user tapped an artist header and the artist's releases panel is shown
- **AND** the user presses back
- **THEN** the artist's releases panel closes
- **AND** the main pager returns to the New Releases page
- **AND** the bottom navigation bar highlights the Releases tab

### Requirement: Tap on a new release opens the shared media details panel

The system MUST open the shared `MediaDetails` panel when the user taps a new release. The `MediaDetails` factory MUST be a single shared function used by `FavoritesHost`, `ArtistsHost`, and `NewReleasesHost`. The shared `MediaPanelUi` MUST render the media grid and the track-list dialog.

#### Scenario: User taps a new release

- **WHEN** the user taps a release-group in the New Releases list
- **THEN** the system opens the `MediaDetails` panel for that release
- **AND** marks the release as `SEEN` in the local table

#### Scenario: User closes the media details panel

- **WHEN** the user closes the media details panel
- **THEN** the New Releases list is shown again
- **AND** the previously-opened release now has no dot indicator

### Requirement: Manual refresh re-triggers the sync

The system MUST provide a pull-to-refresh action that re-runs the sync from the current `newReleasesLastOpenedDay` to today. The refresh MUST use the same batched search and rate-limited queue as the auto-sync. The refresh MUST update the DataStore-backed `AppSettings` only on successful completion (by calling `setNewReleasesFloor`).

#### Scenario: User pulls to refresh

- **WHEN** the user pulls down on the New Releases list
- **THEN** the system re-runs the sync from the DataStore-backed `AppSettings.newReleasesLastOpenedDay` to today
- **AND** any newly-fetched release-groups are added to the list with state `UNSEEN`

### Requirement: Settings are written only on successful sync completion

The system MUST update the DataStore-backed `AppSettings.newReleasesLastOpenedDay` only after the entire sync has completed without error. If the sync ends in `PARTIAL_SYNC` state (any batch failed, or the 200-page cap was hit), the system MUST NOT update the floor — the next page-open resumes the same window from the persisted pending progress without re-fetching batches that already succeeded when the window is unchanged; if the window's end date changed, stale progress is ignored and the whole current window is synced. The system MUST update the DataStore-backed `AppSettings.newReleasesLastSyncCompletedAt` to the current time on successful completion. The two updates MUST happen in a single atomic `prefs.edit { }` block (i.e. via a single `setNewReleasesFloor` call).

#### Scenario: Full successful sync

- **WHEN** the sync completes without any batch error and the cap is not hit
- **THEN** `AppSettings.newReleasesLastOpenedDay` is updated to today
- **AND** `AppSettings.newReleasesLastSyncCompletedAt` is updated to the current instant
- **AND** both updates are visible in a single `getAppSettings().first()` snapshot after `setNewReleasesFloor` returns
- **AND** any pending-sync progress is cleared

#### Scenario: Partial sync due to a batch error

- **WHEN** one of the batches returns an error
- **THEN** the sync ends in `WorkState.PARTIAL_SYNC`
- **AND** `AppSettings.newReleasesLastOpenedDay` is NOT updated
- **AND** `AppSettings.newReleasesLastSyncCompletedAt` is NOT updated
- **AND** the sync progress window (floor and end day) and the artist ids whose batches completed (possibly empty) are persisted in DataStore
- **AND** the user can see a "partial sync" snackbar

#### Scenario: Partial sync due to 200-page cap

- **WHEN** the per-batch pagination reaches the 200-page cap before exhausting the count
- **THEN** the sync ends in `WorkState.PARTIAL_SYNC`
- **AND** no more than the configured page cap (200 by default) page requests are issued for that batch
- **AND** `AppSettings.newReleasesLastOpenedDay` is NOT updated
- **AND** the sync progress floor, end day, and the artist ids of all batches completed before the cap are persisted in DataStore
- **AND** the artist ids of the capped batch are not recorded as completed
- **AND** the user can see a "partial sync" snackbar

### Requirement: Schema migration is destructive (new_releases only)

The system MUST bump the database version to 2 when the new `new_releases` table is added. The database builder MUST use `fallbackToDestructiveMigration` so that pre-existing v1 data is dropped on open. This is acceptable because the app is pre-release and the only user is the developer. The DataStore-backed app settings are NOT part of this migration — they live in `.preferences_pb`, a file separate from the Room database, and survive the destructive migration.

#### Scenario: First launch on a v2 build

- **WHEN** the user opens a v2 build for the first time
- **AND** a v1 database exists on disk
- **THEN** the v1 database is dropped
- **AND** a fresh v2 database is created
- **AND** the favorites, artists, and per-artist releases data is lost (acceptable for pre-release)
- **AND** the DataStore `.preferences_pb` file is preserved

#### Scenario: First launch on a device with no prior install

- **WHEN** the user opens a v2 build for the first time
- **AND** no database exists on disk
- **THEN** a fresh v2 database is created
- **AND** the `new_releases` table is initialized empty
- **AND** the DataStore `.preferences_pb` file is created on the first `setNewReleasesFloor` call (or not at all, if the user never opens the New Releases page)

### Requirement: The empty state is shown when no rows exist after a successful sync

The system MUST display an empty state when a sync completes without errors AND the `new_releases` table contains no rows (no favorite artists, or no new releases in the window). The empty state MUST explain that the user can follow artists to see their new releases.

#### Scenario: Sync completes with no results

- **WHEN** a sync completes successfully
- **AND** the `new_releases` table is empty
- **THEN** the system displays an empty-state message
- **AND** does NOT display a loading spinner

#### Scenario: Sync completes with results

- **WHEN** a sync completes successfully
- **AND** the `new_releases` table contains rows
- **THEN** the system displays the grouped list of new releases

### Requirement: User can restore all dismissed releases

The system MUST provide a "Restore All" action in the New Releases page top bar that resets every `DISMISSED` row in the `new_releases` table to `UNSEEN`. After the action completes, the list MUST re-query the Room PagingSource so that all previously-dismissed rows re-appear with the UNSEEN visual treatment (blue dot, bold title).

The action MUST be triggered from a `Res.drawable.tune` leading `IconButton` in the `NewReleasesPanelSlots.titleContent` row. The tune button MUST toggle an `AnimatedVisibility` popup (matching the `ReleasesListTitle` / `TitleActions` pattern) containing two `clickableItem`s: "Undo Last" and "Restore All." The "Restore All" item MUST always be clickable; its effect is a no-op when no releases have been dismissed.

#### Scenario: User restores all dismissed releases

- **WHEN** the user has dismissed one or more releases
- **AND** the user taps the "Restore All" icon in the top bar
- **THEN** every row with `state = 'DISMISSED'` in the `new_releases` table is updated to `state = 'UNSEEN'`
- **AND** the PagingSource is invalidated so the list re-queries
- **AND** all previously-dismissed rows re-appear with the UNSEEN dot indicator and bold title

#### Scenario: No dismissed releases — Restore All is a no-op

- **WHEN** no releases have been dismissed during the current session
- **AND** the user taps the "Restore All" icon
- **THEN** the database is not modified
- **AND** the UI does not change

### Requirement: User can undo the last dismissal

The system MUST track the chronological order of dismissals during a session using an in-memory stack (never persisted to disk). The system MUST provide an "Undo Last" action in the New Releases page top bar that reverts the most recent `markDismissed` call by updating the dismissed release's state back to `UNSEEN`.

The action MUST be triggered from the same `AnimatedVisibility` popup as "Restore All," using `Res.drawable.undo`. The `clickableItem` MUST be visually dimmed and non-interactive when `dismissHistory.dismissedIds` is empty.

#### Scenario: User undoes the last dismissal

- **WHEN** the user has dismissed at least one release
- **AND** the user taps the "Undo Last" icon
- **THEN** the most recently dismissed release is updated from `state = 'DISMISSED'` to `state = 'UNSEEN'`
- **AND** the PagingSource is invalidated so that release re-appears
- **AND** the dismissal stack size decreases by one
- **AND** if the stack is now empty, the "Undo Last" icon becomes visually inactive

#### Scenario: No dismissals — Undo Last is a no-op

- **WHEN** the dismissal stack is empty
- **AND** the user taps the "Undo Last" icon
- **THEN** nothing happens (the action handler checks for a non-empty stack before calling the repository)

#### Scenario: Multiple undos restore in reverse order

- **WHEN** the user dismisses releases A, B, C in that order
- **AND** the user taps "Undo Last" twice
- **THEN** release C is restored (undo #1)
- **AND** release B is restored (undo #2)
- **AND** release A remains dismissed

### Requirement: Dismissal history is session-only

The system MUST store the dismissal history as a `@Serializable` sub-data class of `NewReleasesListState`, managed by `saveableMutableValue`. The stack MUST be initialized empty. On process death the stack is lost; on config changes (rotation, theme switch) it survives.

#### Scenario: User navigates away and back

- **WHEN** the user dismisses a release
- **AND** the user navigates to another tab (e.g., Artists)
- **AND** the user returns to the New Releases tab
- **THEN** the dismissal stack is preserved (state survives via `saveableMutableValue`)
- **AND** undo actions remain available for the previous session's dismissals

#### Scenario: App process is killed

- **WHEN** the user dismisses releases
- **AND** the Android OS kills the app process
- **AND** the user re-opens the app
- **THEN** the dismissal stack is empty (process death resets the serialized state)
- **AND** previously dismissed releases remain dismissed

### Requirement: Fast-action popup uses leading tune icon in the title slot

The system MUST add a leading `Res.drawable.tune` `IconButton` in `NewReleasesPanelSlots.titleContent`. The icon button MUST toggle an `AnimatedVisibility` block (following the `ReleasesListTitle` pattern) that renders two `clickableItem`s: "Undo Last" (`Res.drawable.undo`) and "Restore All" (`Res.drawable.revert`). The popup MUST NOT appear when the media details panel is active (the host slot handles panel switching).

#### Scenario: Main list panel is active

- **WHEN** the New Releases page shows the main list
- **THEN** the title row shows the "Releases" label, the "Last synced" timestamp, and a `tune` leading icon
- **AND** tapping the `tune` icon opens an `AnimatedVisibility` popup with "Undo Last" and "Restore All"
- **AND** the "Undo Last" action is dimmed when `dismissHistory.dismissedIds` is empty

#### Scenario: Media details panel is active

- **WHEN** the user opens a release and the media details panel is shown
- **THEN** the `titleContent` is delegated to the media panel (no fast-action popup)

### Requirement: New Releases pagination advances by returned item count

When paginating a favorite-artist batch on the release-group search endpoint, the system MUST advance `offset` by the number of release groups actually returned in that page, not by the requested page size. An empty page MUST stop pagination. A per-batch request counter MUST stop pagination after at most `PagingDefaults.MAX_RELEASE_PAGES` (200) requests; reaching that cap before `offset >= count` MUST end the sync in `PARTIAL_SYNC` and MUST NOT record the batch as completed.

#### Scenario: Short page does not skip results

- **WHEN** a batch query requests `limit=50&offset=0` and the response reports `count=120` but returns only 40 release groups
- **THEN** the next request uses `offset=40`
- **AND** no release groups between indices 40 and 49 are skipped

#### Scenario: Empty page stops pagination

- **WHEN** a page response returns no release groups
- **THEN** pagination for that batch stops without issuing another request

### Requirement: Partial New Releases sync persists completed batches

After a partial sync (including one where no batch completed), the system MUST persist `new_releases_sync_progress_floor` (ISO-8601 date), `new_releases_sync_progress_end_day` (ISO-8601 date), and `new_releases_sync_completed_artist_ids` (possibly empty) in DataStore. On full success, it MUST clear that progress and advance the floor atomically with the completion timestamp.

#### Scenario: Persist completed batches after partial failure

- **WHEN** a sync of multiple batches ends partially because one batch failed
- **THEN** the floor used, the sync window end day, and the artist ids of completed batches are written to the DataStore `.preferences_pb` file under `new_releases_sync_progress_floor`, `new_releases_sync_progress_end_day`, and `new_releases_sync_completed_artist_ids`
- **AND** a new repository instance reading the same DataStore file resumes by requesting only the failed batch's artists

#### Scenario: Full success clears progress

- **WHEN** a sync completes fully
- **THEN** persisted sync progress is cleared
- **AND** the floor is advanced atomically with the completion timestamp

### Requirement: Partial sync progress is scoped to the sync window

The system MUST identify a sync window by both its start floor and its end date (`today` at sync start). Resuming a partial sync MUST reuse persisted progress only when both dates match the current window; if either differs, it MUST ignore progress and sync all current favorite artists for the current window.

#### Scenario: Resume on a later day

- **WHEN** progress was persisted on day D1 with floor F and end day D1
- **AND** the next sync computes floor F on day D2
- **THEN** persisted progress is ignored
- **AND** all current favorite artists are synced for window [F, D2]

#### Scenario: Floor changed before resume

- **WHEN** persisted progress refers to floor D1 and end day E
- **AND** the current sync computes floor D2
- **THEN** progress for D1 is ignored
- **AND** all current favorite artists are synced for D2

### Requirement: Partial New Releases sync re-fetches only unfinished artists

When resuming for the same window, the system MUST sync only favorite artists not recorded as completed. Batches recorded as completed MUST NOT be re-fetched, while failed artists and newly added favorite artists MUST be included.

#### Scenario: One failed batch resumes without re-fetching successful batches

- **WHEN** a sync with 500 favorite artists (10 batches of 50) fails in batch 3 only
- **THEN** batches 1, 2, 4–10 are recorded as completed
- **AND** the next sync issues requests only for batch 3's favorite artists
- **AND** on success the floor is advanced and pending progress is cleared

#### Scenario: New favorites added after a partial sync

- **WHEN** a partial sync completed some batches and recorded completed artist ids
- **AND** the user adds a new favorite artist before retrying
- **THEN** the next sync for the same floor includes the pending artists AND the newly added favorite artist

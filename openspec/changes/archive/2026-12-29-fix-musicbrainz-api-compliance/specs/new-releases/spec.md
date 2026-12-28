# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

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

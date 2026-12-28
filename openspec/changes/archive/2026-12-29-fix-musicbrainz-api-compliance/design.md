# Design

## Context

See `proposal.md` — Why. Current state relevant to the approach:

- `RateLimitedApiQueue` (`core/network/RateLimitedApiQueue.kt`) is a `@Single` with its own `CoroutineScope`, an `UNLIMITED` `Channel`, and a single consumer that runs each block then `delay(1000)`. Blocks run in the queue scope, so caller cancellation neither removes queued work nor cancels the in-flight HTTP call.
- Throttling is applied inconsistently at repository call sites: `ApiReleasesRepository`, `ApiNewReleasesRepository`, `getArtistById`, and `searchArtistsByIdBatch` enqueue, while `searchArtists`, `fetchArtistsById`, `searchMedia`, and all `ApiCoversEngine` calls do not.
- `apiUtils.kt` `safeCall` and `ApiSearchEngine` catch broad `Exception`, swallowing `CancellationException`. `ArtistsPagingSource.load` and `FavoritesImportExportRepository.importFromBytes` also catch broad `Exception`. `HttpClient` retry is configured globally with `maxRetries = 3` and `delayMillis { it * 3000 }` (Ktor's `delayMillis` already respects numeric `Retry-After` by default, without an upper bound).
- Cover fetches use `flatMapMerge(concurrency = PagingDefaults.API_PAGE)` (50) in `ApiReleasesRepository`, `ApiMediaRepository`, `ApiNewReleasesRepository`.
- Cover images are loaded through Coil (`AsyncImage`/`SubcomposeAsyncImage`) from stored cover URLs with no shared `ImageLoader` configuration, so image requests bypass the API engines, the app `User-Agent`, and the CAA concurrency bound.
- `ApiNewReleasesRepository.fetchAndPersistBatch` advances `offset += PagingDefaults.API_PAGE` (fixed 50) instead of returned size; its cap checks `offset < PagingDefaults.MAX_RELEASE_PAGES * PagingDefaults.MAX_SIZE` and returns `Result.Success` when the cap is hit; partial sync marks `PARTIAL_SYNC` and leaves floor unchanged, so the next sync redoes all batches.
- `AppSettings.kt` stores `new_releases_last_opened_day` and `new_releases_last_sync_completed_at` as `stringPreferencesKey` in DataStore.
- Existing tests: `RateLimitedApiQueueTest`, `ApiSearchEngineTest` (Ktor `MockEngine`), `ApiReleasesRepositoryTest`, `ApiMediaRepositoryTest`, `NewReleasesRepositoryTest` (DataStore temp file + fakes), `FavoritesImportExportRepositoryTest`.

## Goals / Non-Goals

**Goals:**

- One enforcement point per external host so future call sites cannot forget throttling.
- Cancellation-correct scheduling (pending dropped, in-flight cancelled).
- Bounded cover concurrency with deterministic testability, including UI cover image downloads and host restrictions.
- Correct New Releases pagination and resumable partial sync across app restarts.

**Non-Goals:**

- Changing MusicBrainz DTOs or preparing for the Jan 19, 2027 search migration beyond keeping current fields.
- Adding a new persistence dependency or changing Room schema/version.
- Changing UI layouts or navigation; only sync/error behavior, cover loading configuration, and settings data.
- Migrating to a self-hosted mirror or MusicBrainz collections API.

## Decisions

### D1. Replace the channel/scoped queue with a cancellation-aware mutex scheduler

Rewrite `RateLimitedApiQueue` so `enqueue` runs the caller's block in the caller's coroutine under a `Mutex`. Give `RateLimitedApiQueue` an injectable monotonic time source constructor parameter defaulting to `TimeSource.Monotonic` (for example `timeSource: TimeSource = TimeSource.Monotonic` or `now: () -> Duration`), never wall-clock `Clock.System.now()`, so scheduler tests can bind it to `testScheduler.currentTime` under `runTest` and assert exact spacing without real sleeps; production keeps the monotonic default:

1. Acquire the mutex (cancellable while waiting; cancelled waiter never runs its block and leaves no entry behind).
2. Capture `val previousMark = lastCompletedMark`; if non-null, compute remaining wait from `interval - previousMark.elapsedNow()` using `TimeSource.Monotonic` (never wall-clock `Clock.System.now()`), and `delay` it if positive (cancellable).
3. Execute `block()` directly in the caller's coroutine inside `try { ... } finally { lastCompletedMark = TimeSource.Monotonic.markNow() }` (cancelling the caller cancels the HTTP request; cancellation during steps 1-2, before any request is sent, does not advance `lastCompletedMark`).
4. Release the mutex in an outer `finally`.

This preserves the existing "second request starts at least 1s after the first completes" contract while making cancellation and cancellation cleanup automatic. Remove the `CoroutineScope`, `Channel`, and side-scoped launch; keep `cancel()` only if tests need it, otherwise drop it and adjust tests. Reset `lastCompletedMark` on scheduler-level failure is unnecessary because the inner `finally` records after failed calls too (a failed/refused request still consumed rate budget).

Alternative considered: keep the channel consumer and wrap each job in a child `Job` tied to the caller's context, removing cancelled jobs from a `LinkedHashMap`. More state and race-prone than `Mutex`; rejected.

### D2. Two throttle lanes owned by engines, plus bounded identified cover images

Add one `@Single class ApiThrottles` in `core/network/ApiThrottles.kt` that owns the two lanes (`musicBrainz` as `RateLimitedApiQueue`, `coverArt` as `ConcurrentApiQueue`) and exposes them as properties. Remove `@Single` from `RateLimitedApiQueue` so the holder is the only Koin definition, and give `ApiThrottles` constructor parameters (`intervalMs: Long = 1000L`, `coverArtMaxConcurrency: Int = 8`) so engine/repository tests can tune them. MusicBrainz remains 1000 ms; Cover Art Archive has no fixed spacing and is bounded to 8 concurrent requests (`COVER_ART_MAX_CONCURRENCY`), shared by cover metadata fetches and UI image downloads. Replace repository-level `rateLimitedApiQueue` constructor parameters/wrapping:

- `ApiSearchEngine` wraps each outgoing HTTP call inside the engine (`searchArtists`, `fetchArtistsById`, `searchReleases`, `searchMedia`, `getArtistById`, `searchArtistsByIdBatch`, `searchReleaseGroups`) using the MusicBrainz lane. This makes throttling impossible to bypass via a new caller.
- `ApiCoversEngine` wraps `getCovers` in the Cover Art lane.
- Repositories (`ApiReleasesRepository`, `ApiNewReleasesRepository`) stop enqueueing and no longer inject the queue; remove double-throttling.
- Reduce `flatMapMerge` cover concurrency in the three repositories from `PagingDefaults.API_PAGE` to the shared constant `COVER_FETCH_CONCURRENCY = COVER_ART_MAX_CONCURRENCY` (8) so cover pages run concurrently but stay bounded; the shared cover lane enforces the global concurrency cap across all callers.
- Configure the shared Coil `ImageLoader` (through a small common factory so tests can inject a `MockEngine` or test engine) to use a dedicated Ktor `HttpClient` that sends the same app `User-Agent`, routes every cover image request through the shared Cover Art Archive lane in `ApiThrottles` (injected into the ImageLoader's request execution), and rejects cover image URLs outside the allowlist before loading (including before Coil memory/disk cache lookup via an interceptor). Install the configured loader as Coil's singleton loader once per platform entry point immediately after Koin starts and before the root composable is created — Android `FollowMyMusAndroid.onCreate`, iOS `initKoin`, JVM `main` — through a Koin-injected factory, and verify in a startup test that the app's `AsyncImage`/`SubcomposeAsyncImage` path resolves that loader rather than Coil's default before the first composition. Reject cover image URLs unless the host is exactly `coverartarchive.org` or `archive.org` or ends with `.archive.org`; allowed-host `http://` URLs from CAA responses are upgraded to `https://` before persistence/loading, and plain-HTTP requests are never issued. Configure the dedicated client to follow redirects manually, validating every `Location` target against the HTTPS + host allowlist before following, with at most 3 redirect hops; allowed-host redirects are followed and a non-allowed target is never requested. Apply the same host/HTTPS validation (with allowed-host http upgrade) when mapping CAA image URLs before persisting them (`ApiReleasesRepository`, `ApiMediaRepository`, `ApiNewReleasesRepository`) so rejected URLs are never stored.
- `User-Agent` remains set in each engine request; consider extracting a shared private helper in each engine to avoid drift.

Alternative considered: Ktor plugin/interceptor on the shared `HttpClient`. Would throttle the shared Ktor client used by Supabase too unless separated, and mocking/testing per-host logic is more complex; engine-level wrapping is explicit and fits existing tests. The dedicated Coil client still enforces the same lane/host rules without throttling Supabase.

### D3. Cancellation propagation

- In `apiUtils.kt` `safeCall`, call `coroutineContext.ensureActive()` as the first statement of every catch before mapping the failure, and keep an early `catch (e: CancellationException) { throw e }` before any specific catch that would intercept it; import `kotlinx.coroutines.CancellationException` and `kotlinx.coroutines.ensureActive`. This prevents a cancellation that surfaces as a non-`CancellationException` (for example `ClosedReceiveChannelException`, `IOException`, `SerializationException`, or `NoTransformationFoundException`) from becoming `Result.Error`.
- In `ApiSearchEngine.getArtistById` and `searchArtistsByIdBatch`, call `coroutineContext.ensureActive()` as the first statement of each catch before returning `null`/`emptyList()` (and rethrow `CancellationException` before swallowing other exceptions). Prefer expressing `getArtistById` via `safeCall` so 404/network paths share behavior; keep returning `null` on non-cancellation failures as before.
- In `ArtistsPagingSource.load`, call `coroutineContext.ensureActive()` as the first statement of `catch (e: Exception) { LoadResult.Error(e) }` (with an explicit `CancellationException` rethrow before it) so a cancelled Pager load propagates cancellation instead of reporting `LoadResult.Error`.
- In `FavoritesImportExportRepository.importFromBytes`, call `coroutineContext.ensureActive()` as the first statement of the `catch (e: Exception)` around `searchArtistsByIdBatch(chunk)` and around `artistsRepository.addToFavoritesBulk` (and rethrow `CancellationException` first).
- In `AppSettings.kt`, the existing `setNewReleasesFloor`/`clearNewReleasesFloor` setters and the new sync-progress setters MUST NOT swallow `CancellationException`: call `coroutineContext.ensureActive()` before handling other exceptions (do not copy the existing `catch (e: Exception) { print }` cancellation behavior).
- Audit every `catch (Exception)` / `catch (Throwable)` between a UI/Pager caller and an HTTP call (and DataStore writes) to call `coroutineContext.ensureActive()` first, or rethrow `CancellationException` first where an earlier catch would intercept it.
- On the UI side, the New Releases sync runs in a single `Job` owned by `NewReleasesList` and is cancelled when the Releases page is deselected in `MainPagerComponent` or the component is destroyed; `childPages` keeps the page component alive across tab switches and `componentScope` cancels only on DESTROY, so tab-leave does not cancel the sync without this explicit cancellation. Replace the `lifecycle.doOnStart { scope.launch { ... } }` collectors/triggers in `NewReleasesList`/`NewReleasesHost` with a single cancellable job or lifecycle-gated collection (`repeatOnLifecycle(Lifecycle.State.STARTED)`) so STOP→START does not accumulate duplicate `workState`/`errors` collectors or queue duplicate syncs behind D6's `Mutex`.
- Ensure `RateLimitedApiQueue` never wraps `CancellationException` into a completed deferred (moot after D1 because it runs inline).

### D4. Explicit retry policy

In `AppModule.provideMusicBrainzClient`, configure `HttpRequestRetry` explicitly:

- `retryIf(maxRetries = 3) { _, response -> response.status == HttpStatusCode.TooManyRequests || response.status == HttpStatusCode.ServiceUnavailable || response.status == HttpStatusCode.GatewayTimeout }`
- `retryOnExceptionIf(maxRetries = 3) { _, cause -> cause !is CancellationException && cause !is HttpRequestTimeoutException && cause !is ConnectTimeoutException && cause !is SocketTimeoutException }` so timeouts stay surfaced as `Timeout` and are never retried; do not rely on Ktor's default exception retry.
- `delayMillis(respectRetryAfterHeader = false) { retry -> ... }` that honors a numeric `Retry-After` response header only when it is positive and at most 30 seconds, otherwise uses the 3/6/9 s schedule (`retry * 3000L`). Example:

  ```kotlin
  delayMillis(respectRetryAfterHeader = false) { retry ->
      val retryAfterSeconds = response?.headers?.get(HttpHeaders.RetryAfter)?.toLongOrNull()
      if (retryAfterSeconds != null && retryAfterSeconds in 1..30) retryAfterSeconds * 1000L
      else retry * 3000L
  }
  ```

  Do not enable `respectRetryAfterHeader = true`: Ktor uses the unbounded header value via `maxOf`, which lets an untrusted response hold the throttle lane for an arbitrary time.
- Retries execute inside the engine's throttle block, so they hold the lane and do not bypass spacing; cancellation during backoff is honoured by Ktor's cancellable delay. Install `HttpRequestRetry` before `HttpTimeout` so the 15 s request timeout applies per attempt and does not cancel retry backoff that exceeds 15 s (3/6/9 s schedule totals 18 s; `Retry-After` may be up to 30 s).

Extract the MusicBrainz client/retry configuration into a testable builder (e.g. a function taking `engine: HttpClientEngine` and an injectable retry delay/`delay` hook or virtual-time dispatcher) that `provideMusicBrainzClient` calls in production. Tests use `MockEngine` against that builder under virtual time to verify the 429/503 retry schedule (3/6/9 s without header; non-numeric, negative, and zero `Retry-After` fall back to it), `Retry-After` handling including oversized/invalid fallback and lane release within the cap, max retry bound (4 total attempts), timeout not retried, and cancellation during backoff.

### D5. New Releases pagination fix

In `ApiNewReleasesRepository.fetchAndPersistBatch`, advance `offset += page.releaseGroups.size` (after the empty-page guard). Track `pageIndex` explicitly and loop while `pageIndex < PagingDefaults.MAX_RELEASE_PAGES`; increment `pageIndex` after each request. If the loop exits because the page cap was reached before `offset >= page.count`, return a distinct truncated/partial result (do not return `Result.Success`) so `syncBatches` marks the sync `PARTIAL_SYNC`, does NOT record that batch's artist ids as completed, and does NOT update the floor. Add fake DAO/search tests for a short page (first page 40 of count 120 → next offset 40), empty page stopping, and cap hit (cap 2 with `count = 10_000` makes at most 2 page requests and reports partial).

### D6. Resumable New Releases partial sync via DataStore progress

Extend `AppSettings.kt` with:

- `new_releases_sync_progress_floor` (`stringPreferencesKey`, ISO date)
- `new_releases_sync_progress_end_day` (`stringPreferencesKey`, ISO date)
- `new_releases_sync_completed_artist_ids` (`stringSetPreferencesKey`)

Expose a typed `NewReleasesSyncProgress(floor: LocalDate, endDay: LocalDate, completedArtistIds: Set<String>)` flow and atomic setters (e.g. `setNewReleasesSyncProgress`, `clearNewReleasesSyncProgress`) in `AppSettings.kt` using the same `prefs.edit { }` pattern. Keep existing `setNewReleasesFloor` atomic for floor + timestamp and clear progress in that same edit when a full sync succeeds (so one transaction updates floor/timestamp and removes progress keys). Clearing the floor MUST cancel any in-flight New Releases sync and prevent it from writing floor, progress, Room rows, or cover URLs after the clear: route clearing through a repository method that holds the same `Mutex` as `syncNewReleases`, cancels and joins the active sync `Job` under that lock (or checks a cancellation/generation token before every DataStore/Room write), and update `AccountPage.Logout` and `NewReleasesList.RestoreLastMonth` to call that method. `clearNewReleasesFloor` MUST also remove `new_releases_sync_progress_floor`, `new_releases_sync_progress_end_day`, and `new_releases_sync_completed_artist_ids` in its single `prefs.edit { }` block so logout and Restore Last Month explicitly discard progress.

Sync algorithm in `ApiNewReleasesRepository.syncNewReleases`/`syncBatches`:

Guard `syncNewReleases` with a `Mutex` (`withLock` to serialize concurrent callers) and read progress inside the lock.

1. Compute `dateFloor` and `syncDate = today()`; read favorites as today.
2. If `favoriteIds.isEmpty()`, set `_workState` to `IDLE` and return without writing the floor or progress (preserve the existing no-favorites behaviour).
3. Read persisted progress. If `progress.floor == dateFloor && progress.endDay == syncDate`, start `completed = progress.completedArtistIds`; otherwise discard stale progress and start `completed = emptySet()`.
4. Compute `targets = favoriteIds.filter { it !in completed }`. If `targets` is empty (all current favorites are already recorded as completed for this window), the sync is complete: call `setNewReleasesFloor(syncDate, nowInstant())` to advance the floor and clear progress.
5. Before fetching batches, persist progress (`dateFloor`, `syncDate`, existing `completed` set, empty on a fresh window) inside one `prefs.edit { }` so even a sync where every batch fails has the window keys recorded. Chunk only `targets` into batches of 50. For each batch: on full success (including not hitting the page cap) merge its artist ids into the currently stored completed set and persist progress (`dateFloor`, `syncDate`, merged `completed`) inside `prefs.edit { }`; on failure or cap truncation record `partial = true` (continue remaining batches as today) and do not add that batch's artist ids to `completed`.
6. If all batches complete: `setNewReleasesFloor(syncDate, nowInstant())` which also clears progress keys. If partial: keep progress persisted (do not update floor), emit `PARTIAL_SYNC` and errors as today.

Pass the captured `syncDate` as the query upper bound to `buildQuery` for every batch in this attempt. This satisfies resume: successful batches are in `completed` and skipped next time only for the identical `(floor, endDate)` window; failed batches, newly added favorites, and any window whose end date changed are fetched; clearing the floor also clears progress; full success advances the floor to the window's end date and clears progress.

Alternative considered: store progress in Room (new table/key-value). Requires DB migration and couples sync internals to DB; DataStore already holds the floor and this state is same lifetime; rejected.

### D7. Artist identifier validation and bounds

Add a shared internal helper `fun String.isValidArtistMbid(): Boolean` validating the canonical MusicBrainz artist MBID format: 36-character hexadecimal UUID `8-4-4-4-12` (case-insensitive, matching `^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`; normalize to lowercase before querying if needed). Validate at both untrusted boundaries before any query is built:

- In `FavoritesImportExportRepository.importFromBytes`, reject files larger than 1 MiB (`bytes.size`) before decoding JSON, and reject parsed files with more than 5,000 artist entries (`artists.size`, before deduplication) before any MusicBrainz request. Validate each artist id before the existing-favorite filter and chunking. Invalid entries are skipped, never added to `newIds`, and counted in `ImportSummary.skipped` (consistent with already-existing favorites); they are never sent to `searchArtistsByIdBatch`.
- In `ApiSyncRepository.syncRemote`, validate ids from `remoteIds - localIds` before chunking for `searchEngine.fetchArtistsById`; invalid entries are dropped before building queries, and an error entry is collected for the final `RemoteSyncStatus.Error(errors)` when any were dropped. Bound a remote sync to at most 5,000 ids: validate/process at most 5,000 remote ids and collect an error entry if more were present rather than queueing further chunks.

Task 2.5 implements both boundaries and adds import/export tests for invalid ids, oversized byte size, duplicate-entry files, and a remote-sync validation test (invalid id never reaches `fetchArtistsById`, oversized remote list bounded).

## Risks / Trade-offs

- **[Mutex fairness]** A cancelled waiter releases the mutex cleanly; `Mutex` is fair (FIFO) in kotlinx.coroutines, but many concurrent callers (favorites import with 50 chunks) queue in memory. → Reduce concurrency in `FavoritesImportExportRepository` to sequential chunks or a small bound (e.g. 4), and rely on cancellation-aware lane so users can abort.
- **[Cover lane speed vs politeness]** CAA has no documented 1 req/s limit like MusicBrainz; a fixed 1-second lane made cover syncs (and the New Releases loading overlay) far too slow. → Use a bounded-concurrency lane (8 in flight, no 1s delay) shared by metadata and image downloads; covers are persisted and skipped on re-sync. A future option is background cover enrichment so the loading indicator does not wait for covers at all.
- **[Retry holds throttle lane]** A 503 with `Retry-After` keeps the lane blocked for that delay, capped at 30 s (or the 9 s schedule fallback). → This is intentional backoff against a rate-limited server and prevents other requests from hitting the same block; tests should assert cancellation releases the lane promptly and oversized/invalid headers fall back within the cap.
- **[Coil host allowlist]** Cover image requests leave the engine path. → The shared `ImageLoader` enforces the app `User-Agent`, the shared CAA lane, HTTPS host allowlisting (including redirects), is installed at platform startup, and its factory accepts a test engine.
- **[DataStore write per batch]** Persisting progress duplicates DB writes per batch. → Batches are 1s+ apart; atomic small preference writes are negligible. Store only on batch completion/failure, not per page.
- **[AppSettings data class extension]** Adding fields/getters could affect existing callers/tests. → Prefer separate `NewReleasesSyncProgress` flow/extension rather than changing the `AppSettings` constructor used by UI; keep existing `getAppSettings()` shape intact.

## Migration Plan

No database or wire migration. Existing DataStore files without progress keys read as "no progress" and sync normally. Progress keys are ignored if their floor or end day does not match the current sync window and are cleared on full success. Rollback is a code revert; leftover progress keys are harmless to old code.

## Implementation Audit (Task 4.2)

Audited all MusicBrainz / Cover Art Archive call sites:

- `httpClient.get`/`httpClient.prepareRequest` for MetaBrainz traffic exists only inside `ApiSearchEngine` (every method wraps its request in `ApiThrottles.musicBrainz`) and `ApiCoversEngine` (wraps in `ApiThrottles.coverArt`). `CoverImageLoader.kt` is the only other Ktor client; it validates the cover URL via an ImageLoader interceptor before cache lookup and wraps every cover image hop in `ApiThrottles.coverArt` (`ConcurrentApiQueue`).
- No repository enqueues directly anymore: `grep '\.enqueue'` under `commonMain` finds only the three centralized wrappers (`ApiSearchEngine`, `ApiCoversEngine`, `ThrottledCoverNetworkClient`).
- All `AsyncImage` / `SubcomposeAsyncImage` usages (`MediaPanelUi`, `ReleaseListItem`, `CoverView`) resolve the shared Coil singleton loader installed at platform startup from `CoverImageLoaderFactory`.
- `musicbrainz.org/ws/2` and `coverartarchive.org` base URLs live only in the engine interfaces; cover image URL validation (`CoverUrlPolicy`) is applied before persisting in `ApiReleasesRepository`, `ApiMediaRepository`, `ApiNewReleasesRepository` and before every Coil request/redirect hop.

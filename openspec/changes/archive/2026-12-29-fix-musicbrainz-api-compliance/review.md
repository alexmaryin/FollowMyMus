# Artifact review (light): fix-musicbrainz-api-compliance

**Verdict:** Ready
**Reviewed:** 2026-12-28, schema `spec-driven`, repo kind `code`

| Pass | Blocker | Major | Minor |
|---|---|---|---|
| Testability | 0 | 1 | 1 |
| Security | 0 | 1 | 0 |
| Hidden assumptions | 0 | 0 | 1 |
| Design contract | 1 | 2 | 1 |

## Findings
### D1: Screen-leave cancellation is not achievable with the current Decompose lifecycle, and `doOnStart` accumulates collectors/triggers
**Severity:** blocker · **Status:** applied
**Location:** `specs/musicbrainz-api-compliance/spec.md` > Requirement: Throttled work is cancellation-aware > Scenario: Leaving the New Releases screen while waiting for a throttle slot; `design.md` > D3/D6; `tasks.md` > 2.2/3.3
**Current text:** "- **AND** the user leaves the screen, cancelling the sync coroutine"
**Failure scenario:** `MainPagerComponent` uses `childPages` with all four pages kept in `Pages.items`, and `NewReleasesList` launches `repository.syncNewReleases()` in `context.coroutineScope()`. Decompose cancels a component scope on DESTROY only (not on tab switch or STOP), so leaving the Releases tab cancels nothing and queued requests keep being sent; a test that wraps the repository call in its own cancelled `Job` passes while production fails the scenario. On top of that, `NewReleasesList` and `NewReleasesHost` register `lifecycle.doOnStart { scope.launch { ... } }` handlers that are never cancelled on STOP, so each STOP→START adds duplicate `workState`/`errors` collectors (duplicate snackbars) and queues another sync behind D6's `Mutex`.
**Fix:** Make the cancellation trigger explicit. Recommended: in `design.md` D3/D6 state that the sync runs in one `Job` owned by `NewReleasesList` and is cancelled when the Releases page is deselected in `MainPagerComponent` or the component is destroyed (not merely on tab switch, because `childPages` keeps the component alive and `componentScope` cancels only on DESTROY), and replace the `doOnStart { scope.launch { ... } }` collectors/triggers with a single cancellable job or lifecycle-gated collection (`repeatOnLifecycle(Lifecycle.State.STARTED)`) so STOP→START does not leak collectors or queue duplicate syncs. Rewrite the two scenarios' WHEN clause as: "- **AND** the sync job is cancelled (the Releases page is left and cancels its sync job, or the component is destroyed)". Add task 2.2/3.3 tests driving a real lifecycle transition (page deselected / component destroyed) and asserting no further requests and no duplicate snackbars after STOP→START.

### S1: Logout / Restore Last Month clears progress while an in-flight sync keeps writing it back
**Severity:** major · **Status:** applied
**Location:** `specs/new-releases/spec.md` > Requirement: App settings live in DataStore preferences, not in a Room table > Scenario: Clearing the floor removes sync progress; `design.md` > D6; `tasks.md` > 3.2/3.3
**Current text:** "- **WHEN** the sync floor is cleared (e.g. Restore Last Month or logout)
- **THEN** `new_releases_last_opened_day`, `new_releases_last_sync_completed_at`, and all sync-progress keys are removed in the same `prefs.edit { }` block"
**Failure scenario:** A sync can run for minutes at 1 req/s across up to 10 batches. `AccountPage.Logout` (and `NewReleasesList.RestoreLastMonth`) calls `clearNewReleasesFloor()` from another component scope while the Releases page stays alive and its sync job keeps running. D6's `Mutex` serializes only `syncNewReleases` calls, not clearing: the in-flight sync merges its completed batches into progress and calls `setNewReleasesFloor` after the clear, so the next session inherits the previous account's floor/completed artist ids and writes rows after `repository.clearLocalData()`.
**Fix:** Add to the requirement: "Clearing the floor MUST cancel any in-flight New Releases sync and prevent it from writing floor, progress, Room rows, or cover URLs after the clear." Add to the scenario: "- **AND** any in-flight New Releases sync is cancelled and performs no further writes". In `design.md` D6, route clearing through a repository method that holds the same `Mutex` as `syncNewReleases`, cancels and joins the active sync `Job` under that lock (or checks a cancellation/generation token before every DataStore/Room write), and have `AccountPage.Logout` and `RestoreLastMonth` call that method. Add a task 3.2/3.3 test that suspends a batch, clears the floor, releases the batch, and asserts no keys/rows are written and the next sync starts a fresh window.

### D2: "Disable redirects or validate redirects" breaks legitimate Cover Art Archive redirects and leaves the choice open
**Severity:** major · **Status:** applied
**Location:** `design.md` > D2 (Coil bullet); `tasks.md` > 2.6; `specs/musicbrainz-api-compliance/spec.md` > Requirement: Cover image URLs are restricted to Cover Art Archive hosts
**Current text:** "configure the dedicated client not to follow redirects or to validate every redirect `Location` against the same allowlist before following" (tasks 2.6: "Disable automatic redirects or validate every redirect `Location` against the same allowlist before following.")
**Failure scenario:** Cover Art Archive image endpoints redirect (`coverartarchive.org/release/.../front-500` → an `*.archive.org` host, which is why the allowlist includes `*.archive.org`). An implementer who picks "disable automatic redirects" makes every UI cover image fail to load while passing the existing "redirect to non-CAA host is not followed" scenario; an implementer who picks validated redirects works. The spec has no allowed-host redirect scenario, so both implementations pass.
**Fix:** Replace the "or" in `design.md` D2 and task 2.6 with: "configure the dedicated client to follow redirects manually, validating every `Location` target against the same HTTPS + host allowlist before following, with at most 3 redirect hops; allowed-host redirects are followed and a non-allowed target is never requested." Add a scenario: "#### Scenario: Redirect to an allowed archive.org host is followed / - **WHEN** an allowed-host cover image URL responds with a redirect to `https://ia801234.us.archive.org/...` / - **THEN** the redirect is followed and the image loads / - **AND** at most 3 redirect hops are followed".

### D3: Cancellation handling lacks `coroutineContext.ensureActive()`, and the new DataStore progress setters would inherit the swallowing catch pattern
**Severity:** major · **Status:** applied
**Location:** `design.md` > D3; `tasks.md` > 2.2; `specs/musicbrainz-api-compliance/spec.md` > Requirement: Coroutine cancellation is never converted into an API failure
**Current text:** "In `apiUtils.kt` `safeCall`, add `catch (e: CancellationException) { throw e }` before any `Exception` catch; import `kotlinx.coroutines.CancellationException`."
**Failure scenario:** Per the kotlin-coroutines skill, a catch that maps exceptions to results must call `coroutineContext.ensureActive()` first, not only rethrow `CancellationException`. A cancelled request can surface while unwinding as `ClosedReceiveChannelException`, `IOException`, `SerializationException`, or `NoTransformationFoundException`; `safeCall`'s specific catches (and `getArtistById`/`searchArtistsByIdBatch`/`ArtistsPagingSource.load`) then report `Result.Error`, `null`, empty list, or `LoadResult.Error` although the job is cancelled. Also D3's audit only covers UI/Pager→HTTP paths, so the new progress setters copied from `AppSettings.kt`'s `catch (e: Exception) { print }` pattern would swallow cancellation during a sync write.
**Fix:** In `design.md` D3 and task 2.2 specify: "In every catch that maps an exception to `Result.Error`, `null`, an empty list, or `LoadResult.Error` in a suspend function (`safeCall`, `ApiSearchEngine.getArtistById`/`searchArtistsByIdBatch`, `ArtistsPagingSource.load`, `FavoritesImportExportRepository.importFromBytes`, and the DataStore setters in `AppSettings.kt`), call `coroutineContext.ensureActive()` as the first statement of the catch before mapping; keep an explicit `catch (e: CancellationException) { throw e }` where an earlier specific catch would intercept cancellation. The new sync-progress setters MUST NOT swallow `CancellationException`." Extend the spec requirement with: "Every exception-to-result mapping in these paths MUST check `coroutineContext.ensureActive()` before mapping, so cancellation is never reported as an error, null, or empty result even when it surfaces as a different exception type." Add task 2.2 tests where cancellation surfaces as a non-`CancellationException` and where cancellation happens during a DataStore progress write.

### T1: Throttle scheduler hardcodes `TimeSource.Monotonic` with no test clock seam
**Severity:** major · **Status:** applied
**Location:** `design.md` > D1; `tasks.md` > 1.1/4.1
**Current text:** "compute remaining wait from `interval - previousMark.elapsedNow()` using `TimeSource.Monotonic` (never wall-clock `Clock.System.now()`)"
**Failure scenario:** Under `runTest`, `delay` is virtual and returns immediately while `TimeSource.Monotonic` still measures real time, so a 1 ms lane never appears to wait and spacing assertions pass trivially; under a real dispatcher the new concurrency/cancellation tests sleep real milliseconds and flake on a loaded machine, contradicting task 4.1's "without flakiness in throttling tests".
**Fix:** In `design.md` D1 and task 1.1: "`RateLimitedApiQueue` accepts an injectable monotonic time source defaulting to `TimeSource.Monotonic` (for example a `now: () -> Duration` or `timeSource: TimeSource` constructor parameter) so tests can bind it to `testScheduler.currentTime` under `runTest` and assert exact spacing without real sleeps; production keeps the monotonic default." Update tasks 1.1/4.1 to run throttle spacing tests under `runTest` with virtual time.

### T2: "Observed shared spacing window" is not an observable assertion
**Severity:** minor · **Status:** applied
**Location:** `specs/musicbrainz-api-compliance/spec.md` > Requirement: All MusicBrainz API requests are globally throttled > Scenario: Every MusicBrainz path uses the shared throttle
**Current text:** "- **AND** no MusicBrainz request is issued outside the observed shared spacing window"
**Failure scenario:** "Observed shared spacing window" has no defined bounds, so a test cannot fail if one operation bypasses the lane or if two different operations overlap between timestamp checks.
**Fix:** Replace with: "- **AND** the recorded HTTP request timestamps across all listed operations show no overlap and at least 1 second between the completion of one request and the start of the next".

### A1: Coil singleton installation point is still presented as an either/or
**Severity:** minor · **Status:** applied
**Location:** `design.md` > D2 (Coil bullet); `tasks.md` > 2.6
**Current text:** "through a Koin-injected factory (or once in the shared Compose root via Coil's singleton factory API) before any composable renders"
**Failure scenario:** One implementer installs the loader in the platform entry points, another in the shared Compose root; the latter can run after the first image request, in previews/tests, or fail because Coil's singleton factory can only be set once, leaving production on Coil's default loader.
**Fix:** Remove the parenthetical alternative and specify one install point: "install the configured loader as Coil's singleton loader once per platform entry point immediately after Koin starts and before the root composable is created — Android `FollowMyMusAndroid.onCreate`, iOS `initKoin`, JVM `main` — and verify in a startup test that Coil resolves the configured loader before the first `AsyncImage`/`SubcomposeAsyncImage` composition."

### D4: 504 Gateway Timeout is retried in the design/tasks but missing from the spec requirement
**Severity:** minor · **Status:** applied
**Location:** `design.md` > D4; `tasks.md` > 2.4; `specs/musicbrainz-api-compliance/spec.md` > Requirement: Rate-limit retries honor server backoff
**Current text:** "For 429 and 503 responses, the system MUST retry at most 3 times after the initial attempt with delays of 3, 6, and 9 seconds..."
**Failure scenario:** The design's `retryIf` includes `GatewayTimeout` (504) while the spec only covers 429/503; an implementer following the spec omits 504 and passes all spec scenarios, while one following the design retries it — two different retry policies pass acceptance.
**Fix:** Change the requirement to "For 429, 503, and 504 responses..." and add a scenario step (or short scenario) that a 504 with no `Retry-After` retries on the same 3/6/9-second schedule and follows the same `Retry-After` rules.

## Trust boundaries
- **MusicBrainz/CAA response cover URLs and redirects into Coil:** allowlist/HTTPS check plus redirect validation; the "disable redirects or validate" ambiguity (D2) lets one implementation break legitimate CAA redirects and leaves the allowed-redirect case untested.
- **`Retry-After` response header into the shared MusicBrainz lane:** hostile or broken value could park the lane; the 30 s cap and 3/6/9 fallback stop it.
- **User-imported favorites file / remote Supabase favorite ids into MusicBrainz queries:** MBID validation, 1 MiB byte cap, 5,000-entry cap, and 5,000-remote-id bound stop query injection and oversized work.
- **Account switch/logout vs DataStore sync progress and Room data:** `AccountPage.Logout` clears while an in-flight Releases sync can keep writing progress, floor, and rows (S1); the spec's clear requirement does not stop that attack/race.
- **Coil image path vs shared lane/User-Agent/allowlist:** installing the singleton loader at platform startup closes the bypass; the remaining Compose-root alternative (A1) risks leaving production on the default loader.
- **Local DataStore progress keys:** tampering/corruption affects only the user's own window and is validated against recomputed dates; not a finding.

## Coverage
- Artifacts read: `proposal.md`, `design.md`, `tasks.md`, `specs/musicbrainz-api-compliance/spec.md`, `specs/new-releases/spec.md`, `.openspec.yaml`, `openspec/config.yaml`, `AGENTS.md`, the `new-releases` main spec, and the previous `review.md` after the passes. All prior findings were marked applied; none were rejected.
- Skills loaded: `kotlin-coroutines`, `kotlin-flows`, `decompose`.
- Requirements/scenarios checked: all 9 requirements in `musicbrainz-api-compliance` and 8 requirements in the `new-releases` delta (scenarios included).
- Source inspected for design-contract fit and skill compliance: `RateLimitedApiQueue`, `ApiSearchEngine`, `ApiCoversEngine`, `apiUtils`, `apiModule`, `ApiNewReleasesRepository`, `AppSettings`, `NewReleasesList`, `NewReleasesHost`, `MainPagerComponent`, `AccountPage`, `CoverView`, `FavoritesImportExportRepository` snippets, and Ktor 3.4.3 `HttpRequestRetry` source (`HttpRetryDelayContext.response` exists, so D4's lambda compiles).
- Missing artifacts: none (no `decisions.md`, no other non-standard artifacts). No conflicts between findings. Light review did not run builds/tests and did not read every repository/test source file.

## Applied changes
- Files changed:
  - `openspec/changes/fix-musicbrainz-api-compliance/proposal.md`
  - `openspec/changes/fix-musicbrainz-api-compliance/design.md`
  - `openspec/changes/fix-musicbrainz-api-compliance/tasks.md`
  - `openspec/changes/fix-musicbrainz-api-compliance/specs/musicbrainz-api-compliance/spec.md`
  - `openspec/changes/fix-musicbrainz-api-compliance/specs/new-releases/spec.md`
  - `openspec/changes/fix-musicbrainz-api-compliance/review.md` (this report)
- Fixes applied: D1, S1, D2, D3, T1, T2, A1, D4 (all findings resolved). Task checkboxes were left unchanged (all remain unchecked).
- D1: explicit sync Job cancellation on Releases page deselection/component destroy and lifecycle-gated collection; spec scenarios and task 2.2/3.3 tests updated.
- S1: floor clearing must cancel in-flight sync and block further writes; design D6 routes clearing through the repository Mutex and cancels/joins the active Job; tasks 3.2/3.3 tests added.
- D2: redirect handling fixed to validate-and-follow allowed hosts (max 3 hops); added allowed-redirect spec scenario and task 2.6 test.
- D3: `coroutineContext.ensureActive()` first in every exception-mapping catch, including DataStore progress setters; spec requirement extended within warning length; task 2.2 tests added.
- T1: injectable monotonic time source on `RateLimitedApiQueue`; throttle tests run under `runTest` virtual time; tasks 1.1/4.1 updated.
- T2: spacing scenario wording made observable; A1: single platform-startup Coil install point; D4: 504 added to retry requirement and a scenario added.
- Stale non-standard artifacts: none.
- Contradictions with `decisions.md`: none (`decisions.md` does not exist).
- Conflicts between accepted fixes: none.
- Accepted risks: none.
- Validation: `openspec validate fix-musicbrainz-api-compliance` passes (valid); `openspec validate fix-musicbrainz-api-compliance --strict` reports only the two pre-existing long-requirement warnings on the MODIFIED `new-releases` requirements ("App settings live in DataStore preferences..." and "Settings are written only on successful sync completion"). Two long-requirement warnings introduced by edits on ADDED requirements were resolved by tightening wording.

# Proposal

## Why

MusicBrainz refuses requests with HTTP 503 when the app exceeds its 1 req/s source-IP limit (and aggressively burst Cover Art Archive requests worsen pressure), especially during favorite releases / New Releases batch syncs. Several API paths currently bypass throttling, cancelled screens leave requests running, cancellation is swallowed by generic error handlers, New Releases pagination can skip results, and partial syncs restart the whole date range. These bugs are tracked in issue #6.

## What Changes

- Route **every** MusicBrainz API request through one shared, cancellation-aware throttle, independent of which repository or screen initiates it.
- Throttle Cover Art Archive requests separately through one shared bounded-concurrency lane (8 in flight, no fixed 1-second MusicBrainz spacing) — including UI cover image downloads through the configured Coil `ImageLoader` — instead of 50 parallel requests per page, and restrict cover image URLs (HTTPS only, including redirect targets; allowed-host `http://` URLs upgraded to `https://` before loading or persisting) to Cover Art Archive hosts.
- Make queued work cancellable: cancelling a caller removes its pending work and cancels its in-flight request; bound or eliminate unbounded backlog.
- Preserve coroutine cancellation in API error handling at every layer instead of converting it into errors/empty/null results.
- Apply explicit retry/backoff for rate-limit responses (503/429, honoring a bounded/clamped `Retry-After`), including spacing and cancellation behavior.
- Validate and bound artist identifiers from favorites import and remote sync before issuing MusicBrainz requests.
- Fix New Releases pagination to advance offsets by the returned item count so short pages never skip releases, and count the page cap in requests.
- Persist partial New Releases sync progress (including the sync window end date) so retries resume only unfinished favorite batches for the same window while keeping the floor unchanged until full success.
- Update tests covering throttling, cancellation, retries, pagination, cover host validation, and partial-sync resume.

## Capabilities

### New Capabilities

- `musicbrainz-api-compliance`: guarantees that all MusicBrainz and Cover Art Archive traffic is rate-limited, retry/backoff-aware, host-restricted, and properly cancelled across every feature that calls the API.

### Modified Capabilities

- `new-releases`: pagination advances by returned count and respects a per-batch request cap; partial sync progress is resumable within the same window; existing rate-limit requirement updated to cancellation-aware throttle behavior; DataStore-backed settings gain sync-window progress keys.

## Impact

- Affected code: `RateLimitedApiQueue` (replaced/reshaped into cancellation-aware scheduler), new `ApiThrottles` two-lane holder, `ApiSearchEngine`, `ApiCoversEngine`, `apiModule.kt` HTTP retry config, `apiUtils.kt` error handling, `ArtistsPagingSource`, `ApiReleasesRepository`, `ApiMediaRepository`, `ApiNewReleasesRepository`, `ApiSyncRepository`, `FavoritesImportExportRepository`, shared Coil `ImageLoader` configuration and singleton-loader installation at platform startup, `NewReleasesList`/`MainPagerComponent` sync-job cancellation and lifecycle-gated collection, `PreferenceSource`/app settings keys, and related unit tests.
- No Supabase schema or user-facing UI flow changes; only sync reliability/error reporting.
- External contract: remains MusicBrainz `/ws/2` JSON API and Cover Art Archive; DTOs unchanged for the Jan 19, 2027 search upgrade.

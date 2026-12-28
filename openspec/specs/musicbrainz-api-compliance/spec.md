# MusicBrainz API Compliance Capability

## Purpose

Ensures every MusicBrainz and Cover Art Archive request issued by the app respects MetaBrainz rate limits, retry expectations, cover host restrictions, and coroutine cancellation semantics across all features.

## Requirements

### Requirement: All MusicBrainz API requests are globally throttled

The system MUST route every MusicBrainz API request — artist search, batch artist lookup, artist release browse, release media browse, release-group search, artist detail lookup, favorites import fetch, and remote favorites sync fetch — through one shared throttle. At least 1 second MUST elapse between consecutive MusicBrainz requests regardless of which repository or screen originated them. No feature path may issue a MusicBrainz request outside the throttle.

#### Scenario: Paginating artist search stays under the rate limit

- **WHEN** the user scrolls artist search results and Paging requests consecutive pages
- **THEN** the second MusicBrainz request starts at least 1 second after the first completes

#### Scenario: Remote favorites sync fetch is throttled

- **WHEN** remote sync fetches missing favorite artists in multiple chunks of 50 ids
- **THEN** each chunk request is spaced at least 1 second apart

#### Scenario: Media screen fetch is throttled

- **WHEN** a release's media is fetched in multiple pages from the MusicBrainz browse endpoint
- **THEN** each page request is spaced at least 1 second apart

#### Scenario: Every MusicBrainz path uses the shared throttle

- **WHEN** each MusicBrainz operation is invoked twice in succession — artist search, batch artist lookup, artist release browse, release media browse, release-group search, artist detail lookup, favorites import fetch, and remote favorites sync fetch
- **THEN** for every operation the second request starts at least 1 second after the first request completes
- **AND** the recorded HTTP request timestamps across all listed operations show no overlap and at least 1 second between the completion of one request and the start of the next

#### Scenario: Concurrent MusicBrainz operations from different features share the throttle

- **WHEN** two MusicBrainz operations from different features (for example artist search pagination and a New Releases release-group search) are issued concurrently
- **THEN** their HTTP requests do not overlap
- **AND** the second request starts at least 1 second after the first completes

### Requirement: Cover Art Archive requests are throttled with bounded concurrency

The system MUST throttle Cover Art Archive requests separately from MusicBrainz through one shared Cover Art Archive throttle lane, and MUST NOT issue more than a small bounded number (at most 8) of concurrent Cover Art Archive requests. Cover fetches triggered by release, media, New Releases syncs, and UI cover image downloads MUST share that same lane and bound and MUST NOT create bursts of 50 parallel requests.

#### Scenario: New Releases page with 50 releases fetches covers without a burst

- **WHEN** a New Releases sync processes a page containing 50 release groups lacking cached covers
- **THEN** Cover Art Archive requests are issued with bounded concurrency (no fixed 1-second MusicBrainz spacing)
- **AND** at most 8 Cover Art Archive requests are in flight at the same time

#### Scenario: Release sync cover fetch shares the bounded throttle with another cover path

- **WHEN** an artist's releases are synced and covers are fetched for a page of more than 2 releases at the same time as another cover-fetch path (including a UI cover image download)
- **THEN** the combined number of in-flight Cover Art Archive requests across both paths is at most 8

#### Scenario: Media sync cover fetch uses the same bounded throttle

- **WHEN** a release media sync processes a page containing more than 2 media items lacking cached covers
- **THEN** at most 8 Cover Art Archive requests are in flight at the same time

#### Scenario: Cover Art Archive and MusicBrainz lanes are independent

- **WHEN** a Cover Art Archive request is in flight and held open
- **AND** a MusicBrainz request is issued
- **THEN** the MusicBrainz request starts without waiting for the Cover Art Archive request to complete

#### Scenario: UI cover image downloads are bounded and identified

- **WHEN** the UI renders more than 2 release covers needing download from `coverartarchive.org`
- **THEN** every image request includes the app `User-Agent`
- **AND** at most 8 Cover Art Archive requests are in flight at a time

#### Scenario: UI cover image downloads share the bounded throttle with sync cover fetches

- **WHEN** a release-sync cover fetch and UI cover image downloads run concurrently
- **THEN** the combined number of in-flight Cover Art Archive requests across both paths is at most 8
- **AND** every request goes through the same shared Cover Art Archive lane

### Requirement: Throttled work is cancellation-aware

When a caller is cancelled while waiting for a throttle slot, its queued request MUST NOT execute. When a caller is cancelled while its request is in flight, the request MUST be cancelled. Cancelling one caller MUST NOT block or cancel other callers' future requests, and cancelled work MUST NOT remain queued consuming rate-limit slots.

#### Scenario: Leaving the New Releases screen while waiting for a throttle slot

- **WHEN** New Releases sync has a request waiting for a throttle slot because another MusicBrainz request is in flight
- **AND** the sync job is cancelled (the Releases page is left and cancels its sync job, or the component is destroyed)
- **THEN** the waiting request is discarded without being sent
- **AND** no further MusicBrainz requests from that sync are sent

#### Scenario: Leaving the New Releases screen with an in-flight request

- **WHEN** New Releases sync has an in-flight MusicBrainz request
- **AND** the sync job is cancelled (the Releases page is left and cancels its sync job, or the component is destroyed)
- **THEN** the in-flight request is cancelled
- **AND** no further MusicBrainz requests from that sync are sent

#### Scenario: Returning to the Releases page does not leak collectors or duplicate syncs

- **WHEN** the New Releases page transitions STOP → START (for example app background/foreground)
- **THEN** exactly one `workState` collector and one `errors` collector are active
- **AND** at most one sync is queued behind the repository `Mutex`

#### Scenario: Cancelled waiter consumes no rate-limit slot

- **WHEN** request A completes at time T
- **AND** a caller waiting for a throttle slot is cancelled before its request starts
- **AND** another caller enqueues a request immediately afterwards
- **THEN** the other caller's request does not wait beyond the 1 second following T for the cancelled caller
- **AND** the cancelled caller's block never runs

#### Scenario: Cancelled in-flight caller leaves the throttle usable

- **WHEN** one caller's request is cancelled while in flight
- **AND** another caller enqueues a request afterwards
- **THEN** the other caller's request executes successfully
- **AND** it starts at least 1 second after the cancelled request stops executing

### Requirement: Coroutine cancellation is never converted into an API failure

The system MUST rethrow `CancellationException` from every layer of API error handling (API engines, `safeCall`, PagingSource `load`, import/export) instead of mapping it to an error result, empty list, or null. Every exception-to-result mapping MUST call `coroutineContext.ensureActive()` before mapping, so cancellation is never reported as an error, null, or empty result even as another exception type. A cancelled request MUST remain distinguishable from a failed or empty response.

#### Scenario: Cancelled search page does not report an error result

- **WHEN** a Pager load is cancelled while a MusicBrainz HTTP request is in flight
- **THEN** cancellation propagates to the caller
- **AND** the request is not mapped to an API error result

#### Scenario: Cancelled batch artist lookup does not report artists as missing

- **WHEN** a favorites import chunk is cancelled while its batch artist request is in flight
- **THEN** cancellation propagates
- **AND** the batch is not reported as "not found" with zero artists

#### Scenario: Cancelled artist detail lookup does not return null

- **WHEN** an artist detail lookup is cancelled while its MusicBrainz HTTP request is in flight
- **THEN** cancellation propagates to the caller
- **AND** the lookup does not return `null`

#### Scenario: Cancelled Result-returning search does not return Result.Error

- **WHEN** a `Result`-returning MusicBrainz operation (artist release browse, release-group search, release media browse, or favorites sync fetch) is cancelled while its HTTP request is in flight
- **THEN** cancellation propagates to the caller
- **AND** the call does not return `Result.Error`

#### Scenario: Cancellation surfacing as another exception type still propagates

- **WHEN** the caller's coroutine is cancelled while an HTTP call is unwinding and the failure surfaces as a non-`CancellationException` (for example `SerializationException` or a closed-channel I/O error)
- **THEN** cancellation propagates to the caller
- **AND** no `Result.Error`, `null`, empty list, or `LoadResult.Error` is returned

### Requirement: Rate-limit retries honor server backoff

For 429, 503, and 504 responses, the system MUST retry at most 3 times after the initial attempt with delays of 3, 6, and 9 seconds when no usable numeric `Retry-After` header is present. A positive numeric `Retry-After` at most 30 seconds MUST be honored; non-numeric, negative, or larger values MUST fall back to the normal backoff schedule. Retries MUST NOT bypass the shared throttle or create parallel bursts, and MUST stop immediately if the caller is cancelled.

#### Scenario: 503 with Retry-After waits before retrying

- **WHEN** MusicBrainz responds with 503 and `Retry-After: 5` while another MusicBrainz request is queued
- **THEN** the next attempt for that request occurs no earlier than 5 seconds later
- **AND** the queued request does not start until the retried request has finished and at least 1 second has elapsed after it
- **AND** at most one MusicBrainz request is in flight at any time

#### Scenario: Cancellation during retry backoff stops retrying

- **WHEN** a request is waiting to retry after a 503 and the caller is cancelled
- **THEN** no further retry attempt is made

#### Scenario: Oversized Retry-After does not hold the throttle lane

- **WHEN** a 503 response carries `Retry-After: 86400`
- **THEN** the retry uses the normal 3/6/9-second backoff schedule instead of the 86400-second value
- **AND** another caller waiting on the lane acquires it within the configured backoff maximum

#### Scenario: Non-numeric, negative, or zero Retry-After falls back to the backoff schedule

- **WHEN** MusicBrainz responds with 503 carrying a non-numeric, negative, or zero `Retry-After` header twice and then 200
- **THEN** the request is attempted 3 times in total with 3-second and 6-second delays between attempts
- **AND** the final response is returned as success

#### Scenario: 429 without Retry-After backs off and succeeds

- **WHEN** MusicBrainz responds with 429 twice and then 200 with no `Retry-After` header
- **THEN** the request is attempted 3 times in total with 3-second and 6-second delays between attempts
- **AND** the final response is returned as success

#### Scenario: 504 without Retry-After backs off and succeeds

- **WHEN** MusicBrainz responds with 504 once and then 200 with no `Retry-After` header
- **THEN** the request is attempted 2 times in total with a 3-second delay between attempts
- **AND** the final response is returned as success

#### Scenario: Retry limit bounds repeated 503 responses

- **WHEN** MusicBrainz responds with 503 to every attempt
- **THEN** the request is attempted 4 times in total (the initial attempt plus 3 retries)
- **AND** the final 503 is returned as an error

### Requirement: API requests identify the application

Every MusicBrainz and Cover Art Archive request — including cover image downloads performed by the UI image loader (Coil) — MUST include the app's identifiable `User-Agent` header with contact information and MUST go through the shared applicable throttle lane (the shared Cover Art Archive lane for all UI cover downloads, not a separate limit). Centralizing request execution MUST preserve this header for all paths.

#### Scenario: Centralized request path keeps User-Agent

- **WHEN** any MusicBrainz or Cover Art Archive request is sent
- **THEN** the request includes `User-Agent: FollowMyMus/1.0.0 (java.ul@gmail.com)`

### Requirement: Cover image URLs are restricted to Cover Art Archive hosts

The system MUST accept cover image URLs only when the host is `coverartarchive.org`, `archive.org`, or a `*.archive.org` dot-boundary subdomain. Allowed-host `http://` URLs MUST be upgraded to `https://` before loading or persisting; plain-HTTP requests MUST never be issued. Rejected URLs MUST not be loaded or persisted. Redirects MUST target an HTTPS allowed host at most 3 hops.

#### Scenario: Non-CAA cover image URL is not loaded

- **WHEN** an API response supplies a cover image URL whose host is not `coverartarchive.org`, `archive.org`, or a `*.archive.org` subdomain
- **THEN** the UI image loader does not request that URL
- **AND** the URL is not persisted as a cover URL

#### Scenario: Plain-HTTP Cover Art Archive URL is upgraded to HTTPS

- **WHEN** an API response supplies `http://coverartarchive.org/release/.../front.jpg`
- **THEN** the persisted cover URL uses `https://coverartarchive.org/release/.../front.jpg`
- **AND** no plain-HTTP request is issued

#### Scenario: Suffix-confusion hosts are rejected

- **WHEN** an API response supplies a cover image URL with host `evilarchive.org` or `coverartarchive.org.evil.com`
- **THEN** no request is made to that URL
- **AND** the URL is not persisted as a cover URL

#### Scenario: Redirect to a non-CAA host is not followed

- **WHEN** an allowed-host cover image URL responds with a redirect to `https://attacker.example/image.jpg`
- **THEN** the system makes no request to `attacker.example`
- **AND** the cover image load fails

#### Scenario: Redirect to an allowed archive.org host is followed

- **WHEN** an allowed-host cover image URL responds with a redirect to `https://ia801234.us.archive.org/...`
- **THEN** the redirect is followed and the image loads
- **AND** at most 3 redirect hops are followed

### Requirement: Untrusted artist identifiers are validated

The system MUST validate every artist identifier from a user-imported favorites file or from remote favorites sync against the canonical MusicBrainz artist MBID UUID format (8-4-4-4-12 hexadecimal UUID, case-insensitive) before issuing any MusicBrainz request. Invalid entries MUST be skipped, counted in `ImportSummary.skipped` for imports, and never used in a MusicBrainz query.

#### Scenario: Invalid artist identifiers are skipped before querying

- **WHEN** an imported favorites file or remote favorites sync contains an artist id that is not a valid MusicBrainz artist MBID UUID
- **THEN** the invalid id is skipped
- **AND** it is not used in any MusicBrainz query
- **AND** if it came from an imported file, it is counted in `ImportSummary.skipped`

### Requirement: Artist identifier inputs are bounded

An imported favorites file MUST be at most 1 MiB and is rejected before JSON parsing when larger. A parsed file MUST contain at most 5,000 artist entries before deduplication and is rejected before any MusicBrainz request when larger. A remote favorites sync MUST process at most 5,000 remote ids, reporting an error for the excess.

#### Scenario: Oversized import file is rejected

- **WHEN** a favorites import file is larger than 1 MiB
- **THEN** the import is rejected before JSON parsing and before any MusicBrainz request is issued

#### Scenario: Import file with too many entries is rejected

- **WHEN** a parsed favorites import file contains more than 5,000 artist entries before deduplication
- **THEN** the import is rejected before any MusicBrainz request is issued

#### Scenario: Oversized remote favorites list is bounded

- **WHEN** remote favorites sync receives more than 5,000 remote artist ids
- **THEN** at most 5,000 remote ids are queried
- **AND** an error is reported for the excess

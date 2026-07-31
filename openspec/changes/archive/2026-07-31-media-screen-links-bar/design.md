## Context

The media screen (`MediaPanelUi`) displays release details including media items and tracks. MusicBrainz API already returns URL relationships (`url-rels`) for releases, which are persisted in the `MediaResourceEntity` table via `ApiMediaRepository.fetchReleasesMedia()`. However, these resources are not exposed to the UI layer.

The favorite artist page already implements a horizontal scrolling resources bar using `ResourcesRowFlow` and `ResourceChip` components. These components accept a `Map<String, List<Resource>>` where resources are grouped by type (streaming, wiki, official, etc.). The same pattern can be applied to the media screen.

## Goals / Non-Goals

**Goals:**
- Display external links (streaming services, official pages, etc.) in a horizontal scrolling bar on the media screen
- Group links by resource type (same as artist page)
- Reuse existing UI components (`ResourcesRowFlow`, `ResourceChip`)
- Fetch resources from Room database (already populated during media sync)

**Non-Goals:**
- Modifying the data sync logic (resources are already fetched and stored)
- Adding new resource types or UI variations
- Changing the existing artist page resources bar

## Decisions

**1. Data flow: Room → Repository → Component → UI**
- Add `getReleaseResources(releaseId: String): Flow<List<MediaResourceEntity>>` to `MediaDao`
- Add `getReleaseResources(releaseId: String): Flow<Map<String, List<Resource>>>` to `MediaRepository`
- `MediaDetails` component collects resources and exposes them as `Value<Map<String, List<Resource>>>`
- `MediaPanelUi` renders `ResourcesRowFlow` above the media list

**Rationale**: Follows existing patterns (artist resources use the same flow). Keeps data layer clean, UI layer simple.

**2. Placement: Above the media list**
- Resources bar appears between `ListHeader` and `LazyVerticalStaggeredGrid`
- Only visible when resources are not empty

**Rationale**: Matches the artist page layout pattern. Keeps the bar visible without scrolling.

**3. Reuse existing components**
- Use `ResourcesRowFlow` directly - no modifications needed
- Use existing `Resource` model and mapper (`MediaResourceEntity.toResource()`)

**Rationale**: Proven components, consistent UX, minimal code changes.

## Risks / Trade-offs

**[Empty resources]** → Resources bar automatically hidden when `resources.isEmpty()` (handled by `ResourcesRowFlow`)

**[Performance]** → Resources are loaded from Room with a simple query, no network calls. Flow-based observation ensures UI updates automatically if data changes.

**[Data availability]** → Not all releases have URL relationships in MusicBrainz. The bar will be empty for such releases, which is acceptable (same behavior as artist page).

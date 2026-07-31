## Why

On the New Releases screen, releases are grouped under artist name headers, but those headers are inert text. Users who spot an interesting artist in their new-releases feed have no direct way to jump to that artist's page — they must manually switch to the Favorites tab and locate the artist themselves.

## What Changes

- Artist group headers on the New Releases screen become tappable.
- The group key is promoted from a plain artist-name `String` to a key carrying both `artistId` and `artistName` so a tap can identify the artist unambiguously.
- Tapping a header switches the main pager to the Favorites page and opens that artist's releases panel (the artist page) via the existing `FavoritesHostAction.ShowReleases` mechanism.
- A new cross-page navigation path is introduced at the main pager level: New Releases page → pager → Favorites page.
- The cross-page request carries a return path: pressing back from an externally-opened artist panel closes the panel and returns the user to the New Releases page (not just the Favorites list).
- The opened artist is shown as selected in the Favorites main panel list, matching the visual state of a list-initiated selection (visible on wide screens where both panels show together).

## Capabilities

### New Capabilities

- `cross-page-navigation`: How a screen deep inside one main pager page can request navigation to content owned by another pager page (pager page switch + forwarding an action to the target page's host component).

### Modified Capabilities

- `new-releases`: The "grouped by artist with in-line headers" requirement is extended — headers become interactive and navigate to the tapped artist's page in Favorites.

## Impact

- **Domain (new releases)**: `NewReleasesList` grouping key type changes (`GroupedItem<NewReleaseEntity, String>` → key with id + name); new `NewReleasesListAction.SelectArtist`; new outgoing callback alongside `openMedia`.
- **UI (new releases)**: Artist header composable in `ui/list/NewReleasesList.kt` becomes clickable.
- **Navigation**: `MainScreenAction` gains a cross-page intent; `MainPagerComponent` handles it by selecting the Favorites page and forwarding `FavoritesHostAction.ShowReleases(artistId, artistName)` to the existing `FavoritesHostComponent` instance.
- **DI wiring**: `NewReleasesHostComponent` creation in `MainPagerComponent` receives an additional lambda parameter (mirroring how `nickname` is already threaded via Koin `parametersOf`).
- **No changes required** inside `FavoritesHost` itself — `ShowReleases` / `ReleasesConfig` already implement the target artist page.
- No backend, database, or schema changes.

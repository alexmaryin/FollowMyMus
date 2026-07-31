## Context

The New Releases page (`screens/mainScreen/pages/newReleases/`) groups releases by artist using `PagingData.groupedBy { it.artistName }`, rendering in-line headers as plain, non-interactive `Text`. Each `NewReleaseEntity` already carries both `artistId` and `artistName` (MusicBrainz id space, shared with `FavoriteArtist.id`), but the group key currently discards the id.

The Favorites page already has a fully working "artist page": `FavoritesHostAction.ShowReleases(artistId, artistName)` opens the shared `ReleasesList` details panel for that artist (`FavoritesPanelConfig.ReleasesConfig`). What does not exist is any way to reach it from outside the Favorites page — page hosts are siblings in the main pager (`MainPagerComponent` `childPages`), are created by Koin with only their `ComponentContext` (+`nickname`), and have no reference to the pager or to each other. No cross-page navigation mechanism exists today.

Constraints:
- Follow the existing callback-plumbing pattern: list → host via lambda (`openMedia` in `NewReleasesList`), host created by Koin with params threaded via `parametersOf` (as `nickname` already is).
- Follow the existing within-page navigation pattern: host actions (`FavoritesHostAction`) mutate `ChildPanels` navigation state.
- Reuse `MainScreenAction.SelectPage` logic for switching pages so the bottom-nav indicator stays in sync.

## Goals / Non-Goals

**Goals:**
- Artist group headers on New Releases are tappable and carry the artist's identity (`artistId` + `artistName`).
- Tapping a header switches the main pager to the Favorites page and opens that artist's releases panel, regardless of whether the Favorites page has been created yet.
- No changes inside `FavoritesHost`'s panel navigation logic — reuse `ShowReleases` as-is.

**Non-Goals:**
- Scrolling the Favorites *list* to the artist (the artist page is the releases details panel, not the list).
- Back-button return to New Releases after the jump (back follows normal Favorites page semantics).
- Deep links from outside the app, QR codes, or notifications.
- Changes to media-details, dismissal, or sync behavior of New Releases.

## Decisions

### D1: Promote the group key to an `ArtistGroupKey` data class

Change `groupedBy { it.artistName }` in `NewReleasesList` (domain) to `groupedBy { ArtistGroupKey(it.artistId, it.artistName) }` where `ArtistGroupKey(val id: String, val name: String)` is a data class in the new-releases domain list package.

- Type ripples: `Flow<PagingData<GroupedItem<NewReleaseEntity, String>>>` → `GroupedItem<NewReleaseEntity, ArtistGroupKey>`; LazyList header key `"header_${item.key}"` → `"header_${item.key.id}"`; header text renders `item.key.name`.
- **Why over keeping a `String` key and looking up the id elsewhere:** the header is the only place the tap originates; embedding the id in the key makes the tap unambiguous (two artists can share a name) with zero extra lookups.
- **Ordering is unaffected:** the Room query (`NewReleasesDao`) still orders `artistName ASC, firstReleaseDate DESC`, so same-artist rows stay adjacent and `insertSeparators` still produces one header per artist. Data-class equality groups by (id, name), which is a refinement of name-only grouping.

### D2: Plumb an `openArtist` callback alongside `openMedia`

- `NewReleasesListAction` gains `SelectArtist(val key: ArtistGroupKey)`.
- `NewReleasesList` gains a constructor lambda `openArtist: (ArtistGroupKey) -> Unit`; `SelectArtist` is handled by invoking it (mirroring how `SelectRelease` delegates to `openMedia`).
- The header composable in `ui/list/NewReleasesList.kt` becomes `clickable { onSelectArtist(item.key) }`.
- `NewReleasesHost` takes the same lambda as a constructor param and forwards it to the list.
- **Why:** this is the established pattern in the codebase (`openMedia`, `hostAction` lambdas); no new event types or buses.

### D3: Cross-page mechanism — pager-owned channel + page select

`MainPagerComponent` owns the bridge:

1. A `Channel<FavoriteArtistRequest>(Channel.BUFFERED)` held by the pager, representing pending "open artist in Favorites" requests. The payload (`FavoriteArtistRequest(artistId, artistName, sourcePageIndex)` in `screens/mainScreen/domain/`) carries the source page index so the target can offer a return path (see D5).
2. `MainScreenAction` gains `OpenFavoriteArtist(val artistId: String, val artistName: String)`. Handling it: send the request into the channel (capturing `activePageIndex` *before* switching), then run the same select logic as `SelectPage(MainPages.FAVORITES.index)` (updates `navigation` and `activePageIndex` so the bottom-nav indicator follows).
3. `NewReleasesHostComponent` is created in `MainPagerComponent` with an added `parametersOf` lambda that dispatches `OpenFavoriteArtist` back to the pager.
4. `FavoritesHostComponent` is created with the channel as an added `parametersOf` param; `FavoritesHost` collects it in its scope and invokes `FavoritesHostAction.ShowReleases(artistId, artistName)` — the existing, unchanged path.

**Alternatives considered:**
- *Forward directly to `pages.items[FAVORITES].instance`* — the instance is `null` until the Favorites page is first created (lazy page creation), so the request would be silently dropped for users who have never opened the tab. Race-prone; rejected.
- *Shared Koin singleton event bus* — introduces global mutable state with unclear lifetime; constructor-param channel keeps the dependency explicit and scoped to the pager instance; rejected.
- *Channel (chosen)* — buffers the request until `FavoritesHost` exists and subscribes, delivers exactly once, no replay-after-consumption issues on component recreation.

### D4: Koin wiring via `@InjectedParam`

New constructor params (`openArtist` lambda on `NewReleasesHost`; requests channel and `returnToPage` lambda on `FavoritesHost`) follow the existing `@InjectedParam` + `parametersOf` convention used for `context` and `nickname` (per the `koin-annotations` spec). No new modules or qualifiers; a normal build regenerates KSP metadata.

### D5: Return path — back from an externally-opened panel returns to the source page

The request payload carries `sourcePageIndex` (captured before the pager switches). `FavoritesHost` also receives a `returnToPage: (Int) -> Unit` injected lambda that dispatches `MainScreenAction.SelectPage` on the pager.

- `FavoritesHost` stores `externalSourcePage: Int?` (in-memory, not saveable — a transient gesture context). It is set right after invoking `ShowReleases` for a channel request, and cleared by *any* `ShowReleases` handling — so once the user selects an artist directly in the Favorites list, the external origin is forgotten and back behaves normally.
- `onBack()` (UI back arrow): if `externalSourcePage` is set and no media panel is open, it closes the panel (existing deselect + pop logic, extracted into `popCurrentPanel()`) and calls `returnToPage(source)`. If a media panel is open, back closes the media panel first (existing behavior); the next back takes the return path.
- Hardware/gesture back: a `BackCallback(isEnabled = false)` is registered in `FavoritesHost`'s init — *after* `childPanels` registered its own callback, so last-registered-wins gives ours precedence while enabled. It is enabled only while an externally-opened details panel is shown with no media panel on top (`externalSourcePage != null && artistIdSelected != null && releaseIdSelected == null`), recomputed in `childPanels.onStateChanged` and after each channel request. While a media panel is open, `childPanels`' own callback pops it as usual.
- **Alternatives considered:** *pager-level interception* — the pager cannot see the target page's panel internals and would fight `childPanels(handleBackButton = true)`; rejected. *Keeping the panel open when returning* — leaving stale panel state for the next Favorites visit is surprising; back-as-undo (close + return) is cleaner; rejected.

### D6: Selection sync — opened artist is marked selected in the Favorites list

`FavoritesListAction` gains `MarkArtistSelected(artistId)`, which only updates `FavoritesListState.selectedArtist` (the field the UI already reads for the `isSelected` highlight) without triggering navigation. The channel consumer in `FavoritesHost` invokes `ShowReleases` and then sends `MarkArtistSelected` to the main panel instance.

- **Why not reuse `SelectArtist`:** it also fires `hostAction(ShowReleases)`, doubling the navigation; a state-only action keeps the external path explicit and single-purpose.
- **Why not navigate `ReleasesConfig` without touching the list:** then the highlight (visible in dual-pane wide-screen layouts) would silently diverge from list-initiated behavior — the reported bug.

## Risks / Trade-offs

- [Request sent before FavoritesHost exists] → Buffered channel holds it; `FavoritesHost` consumes on creation. Worst case the user lands on the Favorites page and the artist panel opens a beat later.
- [Pending request lost on process death] → The channel is in-memory; a killed app loses the in-flight tap. Acceptable — the tap is a transient user gesture, not state worth persisting.
- [Favorites page already showing another artist's panel] → `ShowReleases` simply navigates the details panel to the new `ReleasesConfig`; back stack semantics stay consistent with in-page artist selection.
- [Key type change ripples through paging flow types] → Confined to `NewReleasesList` (domain + UI); `PagingDataGrouping` itself is generic and untouched.
- [Two artists with identical names] → Now handled *better*: data-class key and `"header_${id}"` LazyList keys are unique per artist, fixing a latent key-collision risk.

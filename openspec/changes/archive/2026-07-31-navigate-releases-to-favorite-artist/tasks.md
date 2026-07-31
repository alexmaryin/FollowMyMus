## 1. Group key carries artist identity (D1)

- [x] 1.1 Add `ArtistGroupKey(val id: String, val name: String)` data class in the new-releases domain list package (`screens/mainScreen/pages/newReleases/domain/list/`)
- [x] 1.2 In `domain/list/NewReleasesList.kt`, change `groupedBy { it.artistName }` to `groupedBy { ArtistGroupKey(it.artistId, it.artistName) }` and update the flow type to `PagingData<GroupedItem<NewReleaseEntity, ArtistGroupKey>>`
- [x] 1.3 In `ui/list/NewReleasesList.kt`, update header rendering: LazyList key `"header_${item.key.id}"`, header text `item.key.name`

## 2. Artist tap action and callback plumbing (D2)

- [x] 2.1 Add `SelectArtist(val key: ArtistGroupKey)` to `NewReleasesListAction`
- [x] 2.2 Add `openArtist: (ArtistGroupKey) -> Unit` constructor lambda to `NewReleasesList` (next to `openMedia`) and invoke it when handling `SelectArtist`
- [x] 2.3 Make the artist header composable in `ui/list/NewReleasesList.kt` clickable, dispatching `SelectArtist(item.key)`
- [x] 2.4 Add `openArtist` constructor param to `NewReleasesHost` and forward it to `NewReleasesList`

## 3. Cross-page navigation mechanism (D3)

- [x] 3.1 Add `OpenFavoriteArtist(val artistId: String, val artistName: String)` to `MainScreenAction`
- [x] 3.2 In `MainPagerComponent`, add a `Channel<ArtistGroupKey>(Channel.BUFFERED)` (or equivalent buffered flow) for pending artist-open requests
- [x] 3.3 Handle `OpenFavoriteArtist` in `MainPagerComponent`: send the request into the channel, then run the existing select-page logic for `MainPages.FAVORITES.index` (navigation select + `activePageIndex` update)
- [x] 3.4 In `FavoritesHost`, accept the requests channel/flow as a constructor param and collect it in its scope, invoking the existing `FavoritesHostAction.ShowReleases(artistId, artistName)` for each request

## 4. Koin wiring (D4)

- [x] 4.1 In `MainPagerComponent`, pass an `openArtist` lambda (dispatching `MainScreenAction.OpenFavoriteArtist`) into `get<NewReleasesHostComponent> { parametersOf(...) }`, marking the param `@InjectedParam` on the host constructor
- [x] 4.2 In `MainPagerComponent`, pass the requests channel into `get<FavoritesHostComponent> { parametersOf(...) }`, marking the param `@InjectedParam` on the `FavoritesHost` constructor

## 5. Verification

- [x] 5.1 `./gradlew :composeApp:jvmTest` passes
- [x] 5.2 `./gradlew :androidApp:assembleDebug` builds (KSP regenerates cleanly) — task corrected to `:androidApp` (assembleDebug lives there per AGENTS.md)
- [x] 5.3 Manual check on desktop (`./gradlew :composeApp:run`): tapping an artist header on New Releases switches to Favorites and opens that artist's releases panel; back returns to the Favorites list; bottom nav highlights Favorites
- [x] 5.4 Manual check: tap an artist header before ever opening the Favorites tab in the session — the artist panel still opens (buffered delivery)

## 6. Return path and selection sync (D5, D6 — user feedback from verification)

- [x] 6.1 Add `FavoriteArtistRequest(artistId, artistName, sourcePageIndex)` in `screens/mainScreen/domain/`; change the pager channel to `Channel<FavoriteArtistRequest>`; capture `activePageIndex` as the source before switching pages in the `OpenFavoriteArtist` handler
- [x] 6.2 Add `returnToPage: (Int) -> Unit` as an `@InjectedParam` on `FavoritesHost`; pager passes a lambda dispatching `MainScreenAction.SelectPage`; wire it in `parametersOf`
- [x] 6.3 Add `FavoritesListAction.MarkArtistSelected(artistId)` (updates `selectedArtist` state only, no navigation); channel consumer in `FavoritesHost` invokes `ShowReleases`, records `externalSourcePage`, then sends `MarkArtistSelected` to the main panel instance
- [x] 6.4 `FavoritesHost` back handling: any `ShowReleases` clears `externalSourcePage`; extract `popCurrentPanel()`; `onBack()` takes the return path (pop + `returnToPage(source)`) when external and no media panel open; register a `BackCallback` enabled only while an externally-opened details panel is shown without media on top (recompute in `onStateChanged`)
- [x] 6.5 Update `RootTest` Koin factory for the new `FavoritesHost` param

## 7. Verification (refinements)

- [x] 7.1 `./gradlew :composeApp:jvmTest` passes
- [x] 7.2 `./gradlew :androidApp:assembleDebug` builds
- [x] 7.3 Manual: opened artist is highlighted as selected in the Favorites main panel list
- [x] 7.4 Manual: back from an externally opened artist panel returns to the New Releases page; back with media panel open closes media first, next back returns to New Releases

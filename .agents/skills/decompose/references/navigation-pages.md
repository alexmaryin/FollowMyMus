# Child Pages Navigation

Sources: <https://arkivanov.github.io/Decompose/navigation/pages/overview/>, <https://arkivanov.github.io/Decompose/navigation/pages/navigation/>

Use for pagers/carousels/tabs: a list of configs plus a selected index. The list may be empty.

## Steps

1. Create `PagesNavigation<Config>()`; initialize `childPages(...)`; expose `Value<ChildPages<*, PageComponent>>`.
2. Select pages via the navigator (table below).
3. In Compose use `ChildPages(...)` from `...extensions.compose.pages` and wire `onPageSelected` to `navigation.select(index)` — otherwise UI and component state drift.

```kotlin
private val navigation = PagesNavigation<PageConfig>()

override val pages: Value<ChildPages<*, PageComponent>> =
    childPages(
        source = navigation,
        serializer = PageConfig.serializer(), // null disables navigation state saving
        initialPages = {
            Pages(
                items = List(5) { index -> PageConfig(title = "Page $index") },
                selectedIndex = 0,
            )
        },
        key = "MainPages",
        handleBackButton = true, // selects previous page
    ) { config, childContext ->
        DefaultPageComponent(componentContext = childContext, title = config.title)
    }
```

## Lifecycle (`pageStatus`)

Default: selected page `RESUMED`, immediate neighbors (±1) `CREATED`, all others `DESTROYED` (not instantiated; recreated from config when selected later). To customize, pass `pageStatus = { index, pages -> ChildNavState.Status... }`. **Do not reference `getDefaultPageStatus` — it is `internal` and won't compile.**

## State

- `Pages(items, selectedIndex)`: empty allowed (`Pages()` → `selectedIndex = -1`); when non-empty, index must be in `items.indices` (constructor enforces).
- `ChildPages.items` entries may have `instance == null` for destroyed pages; Compose `ChildPages` handles this, manual rendering must check.
- Configs unique by equality.

## Navigator functions

| Call | Behavior |
|---|---|
| `select(index)` | Throws `IllegalArgumentException` if out of bounds. |
| `selectNext(circular = false)` / `selectPrev(circular = false)` | No-op at edge, or wrap if `circular = true`. |
| `selectFirst()` / `selectLast()` | Select first/last. |
| `clear()` | Removes all pages. |
| `setItems { old -> new }` | Replaces list, coerces index. `@ExperimentalDecomposeApi`. |

All accept optional `onComplete(newPages, oldPages)`.

## Pitfalls

- Large lists + serializer can exceed Android saved-state limits — keep configs small or disable saving.
- Far-away pages are destroyed by default; don't assume page N stays alive while on page 0.
- Multiple `childPages` in one parent need distinct keys.
- No automatic per-page `SaveableStateHolder` — see `compose-state-management.md`.

## Verify

- [ ] `initialPages` valid; `onPageSelected` updates the navigator.
- [ ] `pageStatus` strategy intentional; configs serializable and unique.
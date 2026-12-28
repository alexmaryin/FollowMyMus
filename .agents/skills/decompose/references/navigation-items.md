# Child Items Navigation (experimental)

Sources: <https://arkivanov.github.io/Decompose/navigation/items/overview/>, <https://arkivanov.github.io/Decompose/navigation/items/navigation/>

Use for lazy lists/grids of child components with per-item lifecycle control. `@OptIn(ExperimentalDecomposeApi::class)` everywhere (model, nav extensions, Compose controller). **Duplicate configs always throw** — even with global duplicate mode enabled.

## Steps

1. Create `ItemsNavigation<Config>()`; initialize `childItems(...)`; expose `LazyChildItems<Config, ItemComponent>` (both a `Value<ChildItems>` and a navigator).
2. In UI, observe `items` for configs; fetch each child lazily via `component.items[config]` **only inside the item render scope**, on Main.
3. Update lists with `setItems { ... }`; lifecycles with `setActiveItems { ... }`.
4. Attach `ChildItemsLifecycleController` to the lazy list/grid: viewport items → `RESUMED`, preload range → `CREATED`, outside → destroyed.
5. Huge lists: use `stateSaver = transientNavStateSaver()` instead of `serializer` (survives config change in memory, not process death; avoids Bundle limits).

```kotlin
private val navigation = ItemsNavigation<ItemConfig>()

override val items: LazyChildItems<ItemConfig, ItemComponent> =
    childItems(
        source = navigation,
        serializer = ItemConfig.serializer(), // or stateSaver = transientNavStateSaver()
        initialItems = {
            Items(items = List(100) { index -> ItemConfig(id = index, title = "Item $index") })
            // activeItems defaults to empty; children created lazily via items[config]
        },
        key = "LazyItems",
    ) { config, childContext ->
        DefaultItemComponent(componentContext = childContext, config = config)
    }
```

## State

- `Items(items: List<C>, activeItems: Map<C, ActiveLifecycleState>)`; `ActiveLifecycleState` = `CREATED` / `STARTED` / `RESUMED` (bounded by parent).
- Configs absent from `activeItems` are destroyed; re-adding recreates from config with fresh state unless persisted elsewhere.
- Keep `activeItems` keys consistent with `items` (`setItems` trims them).

| Call | Behavior |
|---|---|
| `setItems { old -> new }` | Replaces configs; trims active keys. |
| `setActiveItems { old -> new }` | Replaces the active lifecycle map. |
| `navigate { oldState -> newState }` | Raw transformer over `Items<C>`. |

`items[config]` (`get`): Main thread only, never recursively during navigation; a child must not remove itself from the list while being created (throws `IllegalStateException`).

## Compose lazy list/grid

```kotlin
@OptIn(ExperimentalDecomposeApi::class)
@Composable
fun ItemsContent(component: ItemsComponent) {
    val childItems by component.items.subscribeAsState()
    val listState = rememberLazyListState()

    LazyColumn(state = listState) {
        items(items = childItems.items, key = { it.id }) { config ->
            ItemContent(component = component.items[config]) // lazy lookup here only
        }
    }

    ChildItemsLifecycleController(
        items = component.items,
        lazyListState = listState, // grid variant: lazyGridState = ...
        itemIndexConverter = { it }, // subtract header/ad count if any
        forwardPreloadCount = 2,
        backwardPreloadCount = 2,
    )
}
```

Controller lives in `...extensions.compose.lazyitems` (stable `extensions-compose` module).

## Pitfalls

- Use stable unique IDs in configs (server ID + type).
- Eager `items[config]` for every config defeats laziness and lifecycle control.
- Without the controller (or manual `setActiveItems`), off-screen children stay alive.
- No automatic per-item `SaveableStateHolder` — keep item UI state in the child component/`StateKeeper` or keyed by config.
- Derive new IDs from the current list inside the transformer (e.g. `maxOfOrNull(::id) + 1`) — a plain `var nextId` counter resets after restoration and produces duplicate configs.

## Verify

- [ ] Opt-ins present; configs unique with stable keys.
- [ ] `get(config)` lazy, on Main, during rendering only.
- [ ] Controller attached with correct `itemIndexConverter`/preload counts.
- [ ] Saving strategy matches list size and persistence needs.
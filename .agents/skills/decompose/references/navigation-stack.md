# Child Stack Navigation

Sources: <https://arkivanov.github.io/Decompose/navigation/stack/overview/>, <https://arkivanov.github.io/Decompose/navigation/stack/navigation/>

## Steps

1. Create `StackNavigation<Config>()` in the parent.
2. Initialize `childStack(...)`; expose `Value<ChildStack<*, Child>>` (sealed `Child` wrapper).
3. In `childFactory(config, childContext)` create children with the provided context; dependencies via closures.
4. Navigate on Main via the navigator (table below). Render with `Children(stack = ...)` — see `extensions-compose.md`.

```kotlin
private val navigation = StackNavigation<Config>()

override val stack: Value<ChildStack<*, RootComponent.Child>> =
    childStack(
        source = navigation,
        serializer = Config.serializer(), // null disables navigation state saving
        initialConfiguration = Config.Catalog,
        key = "RootStack",
        handleBackButton = true,
        childFactory = ::createChild,
    )
```

Also available: `initialStack = { listOf(...) }` and manual save/restore overloads.

## State

`ChildStack(active: Child.Created, backStack: List<Child.Created>)` — never empty; `items` = `backStack + active`. `Child.Created` exposes `configuration`, `instance`, `key` (derived from config hash → configs must be unique by equality). Active child `RESUMED`; back stack capped at `CREATED` (alive); pop destroys the removed child. With a non-null serializer the config stack is saved via `StateKeeper` and components recreated bottom-to-top after process death.

## Navigator functions

| Call | Behavior |
|---|---|
| `push(config)` | Adds to top; throws if an equal config exists anywhere. `@DelicateDecomposeApi`. |
| `pushNew(config)` | Adds unless already top; throws if equal config in back stack. **Use for click handlers** (double-click safe). |
| `pushToFront(config)` | Moves equal config from back stack to top, else pushes. |
| `pop(onComplete = { isSuccess -> ... })` | Pops top if size > 1, else no-op. |
| `popWhile(predicate)` / `popTo(index)` / `popToFirst()` | Pop while predicate on top / until index / to first; first config protected. |
| `replaceCurrent(config)` | Replaces top. |
| `replaceAll(vararg configs)` | Replaces whole stack; surviving equal items not recreated. Non-empty, unique. |
| `bringToFront(config)` | Removes all configs of the same **class**, pushes provided config. Good for bottom tabs. |
| `navigate { list -> newList }` | Raw transformer; must return non-empty unique list. |

`onComplete` runs after the new state is published — reading `stack.value.active.instance` inside observes the new top. Recursive calls from lifecycle/navigation callbacks are queued.

## Result delivery to the previous screen

```kotlin
override fun onDeleteClicked(itemId: Long) {
    navigation.pop { isSuccess ->
        if (isSuccess) {
            (stack.value.active.instance as? RootComponent.Child.Catalog)
                ?.component?.onItemDeleted(itemId)
        }
    }
}
```

Alternative: shared event stream (`MutableSharedFlow`) passed to the list component. Full example: `samples/StackNavigationSample.kt`.

## Pitfalls

- Pushing an equal config twice throws — `pushNew` for repeat clicks, `pushToFront` for reuse.
- Multiple stacks in one parent need distinct keys (explicit keys recommended even for one).
- `handleBackButton = true` + a manual popping callback = two competing callbacks; the higher-priority one wins and shadows the other (not a double pop). One owner — see `back-button.md`.
- `replaceAll()` with an empty list is invalid.
- Don't navigate before the `childStack` property is initialized.

## Verify

- [ ] Configs immutable, `@Serializable`, unique; factory uses child context; calls on Main.
- [ ] Back handling has a single owner; restoration tested with serializer non-null/null as intended.
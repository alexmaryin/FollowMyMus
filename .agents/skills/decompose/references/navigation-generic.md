# Generic Navigation

Source: <https://arkivanov.github.io/Decompose/navigation/children/overview/>

Use only when no predefined model fits: custom child lists, explicit per-child statuses, custom back transitions. All predefined models are built on this API.

## Core types

- `NavState<C>` — persistent state; exposes `children: List<ChildNavState<C>>`; immutable data class with proper equality.
- `SimpleChildNavState(configuration, status)` — simple `ChildNavState` impl.
- `ChildNavState.Status`: `RESUMED`/`STARTED` (instantiated, can handle back), `CREATED` (instantiated, no back), `DESTROYED` (destroyed but still managed, state saved; remove from `children` to stop managing).
- `SimpleNavigation<E>` — event source; `navigate(event)` feeds `children(...)`.
- Configs must be unique by equality within a `NavState`.

## Steps

1. Define a `@Serializable` `NavState` data class holding configs (+ index/mode fields); derive `children` with `SimpleChildNavState` and mark the derived property `@Transient`.
2. Define events (often `typealias Event<C> = (List<C>) -> List<C>`) and create `SimpleNavigation<Event>()`.
3. Call `children(source, stateSerializer, initialState, key, navTransformer, stateMapper, backTransformer, childFactory)`:
   - `navTransformer = { state, event -> newState }`
   - `stateMapper = { state, children -> uiState }` — pure and cheap
   - `backTransformer = { state -> (() -> newState)? }` — return `null` to not intercept back
   - optional `onStateChanged` / `onEventComplete`; manual save/restore overload (`saveState`/`restoreState`) for custom persistence.
4. Expose the mapped `Value` to UI; navigate by emitting events on the source, on Main.

## Example: a stack that can be empty

```kotlin
typealias StackEvent<C> = (List<C>) -> List<C>

data class StackState<out C : Any, out T : Any>(val items: List<Child.Created<C, T>>)

@Serializable
private data class StackNavState<out C : Any>(
    val items: List<C> = emptyList(),
) : NavState<C> {
    @Transient
    override val children: List<ChildNavState<C>> =
        items.mapIndexed { index, config ->
            SimpleChildNavState(
                configuration = config,
                status = if (index == items.lastIndex) ChildNavState.Status.RESUMED
                         else ChildNavState.Status.CREATED,
            )
        }
}

fun <C : Any, T : Any> ComponentContext.emptyableStack(
    source: NavigationSource<StackEvent<C>>,
    serializer: KSerializer<C>,
    initialState: () -> List<C> = ::emptyList,
    key: String = "EmptyableStack",
    childFactory: (C, ComponentContext) -> T,
): Value<StackState<C, T>> =
    children(
        source = source,
        stateSerializer = StackNavState.serializer(serializer),
        initialState = { StackNavState(initialState()) },
        key = key,
        navTransformer = { state, event -> StackNavState(event(state.items)) },
        stateMapper = { _, children -> StackState(children.filterIsInstance<Child.Created<C, T>>()) },
        backTransformer = { state ->
            state.items.takeIf(List<*>::isNotEmpty)?.let { items ->
                { StackNavState(items.dropLast(1)) }
            }
        },
        childFactory = childFactory,
    )

// Usage:
private val nav = SimpleNavigation<StackEvent<Config>>()
override val stack = emptyableStack(source = nav, serializer = Config.serializer(), childFactory = ::createChild)
fun push(config: Config) = nav.navigate { it + config }
fun pop() = nav.navigate { it.dropLast(1) }
```

Full sample: `samples/GenericNavigationSample.kt`.

## Pitfalls

- `stateSerializer = null` disables saving; derived `children` must be `@Transient` (or computed getters).
- `restoreState` must restore the same configs in the same order; statuses may differ.
- `backTransformer` runs on init and after every navigation — an invalid/looping transition crashes or loops.
- Derive new IDs/titles from the current list inside the transformer; unsaved counters reset after restoration and create duplicate configs.
- Navigation synchronous on Main; recursive calls queued.

## Verify

- [ ] Transformations deterministic, configs unique; serialization works (or intentionally null).
- [ ] Back transformer valid or `null`; factory uses child context.
- [ ] Tests cover push/pop/empty/restoration/back.
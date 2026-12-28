# State Preservation (`StateKeeper` / `saveable`)

Source: <https://arkivanov.github.io/Decompose/component/state-preservation/>

Use when a value must survive configuration change **and process death**. Compose-local UI state is a separate topic: `compose-state-management.md`.

## Steps

1. Save only what cannot be recomputed; keep it small (Android Bundle limit) and `@Serializable` (or provide a `KSerializer`).
2. Raw API: `stateKeeper.consume(key, strategy)` during initialization, then `stateKeeper.register(key, strategy) { currentValue }` in `init`. Or use the `saveable` delegate (`@OptIn(ExperimentalStateKeeperApi::class)` in Essenty 2.7.1).
3. Use explicit string keys so renaming a property doesn't silently drop saved state.
4. Non-Android hosts can persist the serialized state to files/`NSCoder`/`localStorage` — the API is multiplatform.

| State type | Mechanism | Config change | Process death |
|---|---|---:|---:|
| Observable UI model | `MutableValue` / `Value` | only if restored | no |
| Small persistent value | `StateKeeper` / `saveable` | yes | yes (if host saves) |
| Heavy object / session | `InstanceKeeper` / `retainedInstance` | yes | no (recreated) |
| Navigation state | model `serializer` (via `StateKeeper`) | yes | yes if non-null |

## Raw StateKeeper

```kotlin
class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    private var state: State =
        stateKeeper.consume(key = "SAVED_STATE", strategy = State.serializer()) ?: State()

    init {
        stateKeeper.register(key = "SAVED_STATE", strategy = State.serializer()) { state }
    }

    @Serializable
    private data class State(val someValue: Int = 0)
}
```

`consume` returns the saved value or `null`; the `register` lambda reads the current value at save time, so reassigning `state` works.

## `saveable` delegate

```kotlin
@OptIn(ExperimentalStateKeeperApi::class)
class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    private var state: State by saveable(
        serializer = State.serializer(),
        key = "SomeComponent.state",
        init = ::State,
    )

    @Serializable
    private data class State(val someValue: Int = 0)
}
```

A holder overload exists: `saveable(serializer, key, state = Holder::state, init = { saved -> Holder(saved ?: State()) })` for objects with transient fields.

## Retained object + saved state

Survives recreation as the same object; on process death its state is restored and a fresh object created:

```kotlin
@OptIn(ExperimentalStateKeeperApi::class)
class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    private val entity by saveable(
        serializer = State.serializer(),
        key = "SomeComponent.entity",
        state = SomeStatefulEntity::state,
        init = { savedState ->
            retainedInstance(key = "SomeComponent.entity") {
                SomeStatefulEntity(savedState = savedState)
            }
        },
    )

    class SomeStatefulEntity(savedState: State?) : InstanceKeeper.Instance {
        var state: State = savedState ?: State()
        override fun onDestroy() = Unit
    }

    @Serializable
    data class State(val someValue: Int = 0)
}
```

Use the keyed `retainedInstance(key = ...)` overload — the unkeyed one is deprecated (R8/typeOf safety).

## Testing restoration

```kotlin
val stateKeeper = StateKeeperDispatcher()
val instanceKeeper = InstanceKeeperDispatcher() // reuse for config change; fresh for process death

val c1 = DefaultCounterComponent(
    DefaultComponentContext(LifecycleRegistry(), stateKeeper, instanceKeeper),
)
c1.onIncrementClicked()

val saved = stateKeeper.save()
val c2 = DefaultCounterComponent(
    DefaultComponentContext(LifecycleRegistry(), StateKeeperDispatcher(saved), InstanceKeeperDispatcher()),
)
check(c2.state.value.count == 1)
```

Imports: `com.arkivanov.decompose.DefaultComponentContext`, `com.arkivanov.essenty.statekeeper.StateKeeperDispatcher`, `com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher`, `com.arkivanov.essenty.lifecycle.LifecycleRegistry`. Also: `decompose-test-utils` provides `TestComponentContext` with `.recreate(isConfigurationChange = ...)`.

## Pitfalls

- Each context has its own scoped keeper — don't reuse keys between parent and child.
- Prefer immutable data classes; mutable saved collections must be updated/replaced correctly.
- Saved state may be persisted to disk by the OS — no secrets or large payloads.
- `serializer = null` on a navigation model disables its restoration even when component state is saved.
- If the host never saves root state, `StateKeeper` is effectively in-memory.
- Android background/foreground can re-emit `Initializing` (e.g. supabase-kt lifecycle callbacks) after the session was restored. Treat it as re-validation, not cold start: `Initializing` updates gate state only and never navigates; same-user `Authenticated` keeps the active screen and nested stack. Test `Authenticated → Initializing → Authenticated` mid-stack.

## Verify

- [ ] Saved classes `@Serializable`, small, explicit unique keys.
- [ ] Consumed before registering; registration once in `init`.
- [ ] `@OptIn(ExperimentalStateKeeperApi::class)` present for `saveable`.
- [ ] Restoration test drives the keepers as above.
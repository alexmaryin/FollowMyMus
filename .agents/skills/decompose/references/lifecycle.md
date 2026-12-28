# Lifecycle

Source: <https://arkivanov.github.io/Decompose/component/lifecycle/>

Every component has its own Essenty `Lifecycle`; a child lifecycle can never exceed its parent's. States: `INITIALIZED → CREATED → STARTED → RESUMED` and back down to `DESTROYED` (Android-like).

## Steps

1. Register callbacks in `init`, before the parent drives lifecycle events.
2. One-shot hooks: `doOnCreate { ... }` and `doOnDestroy { ... }` always run once. **`doOnStart`/`doOnResume`/`doOnPause`/`doOnStop` fire on EVERY transition by default** — pass `isOneTime = true` for one-shot. All `doOnXxx` also work directly on the component (`LifecycleOwner`).
3. Ongoing multi-transition work: `lifecycle.subscribe(...)`.
4. Start/refresh work in `onCreate`/`onStart`/`onResume`; release UI-bound resources in `onPause`/`onStop`; final cleanup in `onDestroy`.
5. Coroutines: `componentContext.coroutineScope(...)` cancels on DESTROY only — it does **not** pause on STOP. Gate back-stack work with `repeatOnLifecycle` / `Flow.withLifecycle` (see `scopes.md`).
6. Let navigation drive child lifecycles; never call lifecycle methods on navigation-managed components manually. Per-model lifecycle caps: table in `navigation-overview.md`.

## Pattern

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.lifecycle.doOnCreate
import com.arkivanov.essenty.lifecycle.subscribe

class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    init {
        lifecycle.subscribe(
            onCreate = { /* ... */ },
            onStart = { /* ... */ },
            onResume = { /* ... */ },
            onPause = { /* ... */ },
            onStop = { /* ... */ },
            onDestroy = { /* ... */ },
        )

        lifecycle.doOnCreate { /* init non-UI resources, runs once */ }
    }
}
```

A `Lifecycle.Callbacks` object overload of `subscribe` also exists.

## Root lifecycle per platform

- Android: `defaultComponentContext()` wires the Activity/Fragment lifecycle automatically.
- Desktop: `LifecycleController(lifecycle, windowState)` from Compose extensions, or manual `lifecycle.resume()`. Without it, components get no lifecycle events.
- iOS/Web/other: drive `LifecycleRegistry` from app lifecycle/visibility events.

## Pitfalls

- Back-stack children stay alive in `CREATED`: their scopes and retained instances keep running unless gated on STARTED/RESUMED.
- Registering callbacks late misses earlier events — register in `init`.
- Don't assume `Dispatchers.Main` exists in tests; inject a dispatcher.

## Verify

- [ ] Work starts/stops at the intended transition; cleanup on DESTROY.
- [ ] Repeating vs one-shot `doOnXxx` behavior is intentional.
- [ ] Root lifecycle connected on every platform target.
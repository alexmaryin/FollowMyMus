# Scoping Jobs and Subscriptions

Source: <https://arkivanov.github.io/Decompose/component/scopes/>

## Steps

1. Use `componentContext.coroutineScope(...)` from `com.arkivanov.essenty:lifecycle-coroutines`. Cancelled automatically on DESTROY — **not** on STOP/pause.
2. Pass a deliberate context, e.g. `SupervisorJob() + Dispatchers.Main.immediate`. Without `SupervisorJob`, the first uncaught child failure cancels the whole scope.
3. Work that must pause while hidden (back stack = `CREATED`, scope still active): gate with `repeatOnLifecycle(...)` or `Flow.withLifecycle(...)` — never hand-roll a `Job?`. (`flowWithLifecycle` is deprecated at ERROR level in Essenty 2.7.1.)
4. Work that must survive recreation: put the scope in an `InstanceKeeper.Instance`, cancel it in `onDestroy()`.
5. Reaktive projects: `lifecycle-reaktive`'s `DisposableScope`, disposed in the retained instance. Don't add Reaktive to modules that don't use it.

## Component scope + lifecycle gating

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.lifecycle.Lifecycle
import com.arkivanov.essenty.lifecycle.coroutines.coroutineScope
import com.arkivanov.essenty.lifecycle.coroutines.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    private val scope = componentContext.coroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate,
    )

    init {
        scope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(5_000)
                    // poll/refresh only while at least STARTED (visible)
                }
            }
        }
    }

    fun load() {
        scope.launch { /* withContext(io) for background; update state on Main */ }
    }
}
```

For a cold Flow: `flow.withLifecycle(lifecycle, minActiveState = Lifecycle.State.STARTED)`.

## Retained scope (survives recreation)

```kotlin
class SomeComponent(
    componentContext: ComponentContext,
    mainContext: CoroutineContext,
) : ComponentContext by componentContext {

    private val logic: SomeRetainedLogic =
        retainedInstance(key = "SomeRetainedLogic") { SomeRetainedLogic(mainContext) }
}

class SomeRetainedLogic(mainContext: CoroutineContext) : InstanceKeeper.Instance {
    private val scope = CoroutineScope(mainContext + SupervisorJob())

    fun doWork() { scope.launch { /* ... */ } }

    override fun onDestroy() { scope.cancel() }
}
```

## Testing

- `runTest` + test dispatcher injected into the component (accept `CoroutineContext`); hard-coded `Dispatchers.Main` fails with "Module with the Main dispatcher had failed to initialize".
- Drive `LifecycleRegistry` to DESTROYED; assert jobs cancelled.
- Recreate with the same `InstanceKeeper` → retained work continues; destroy → `onDestroy()` cancels.

## Pitfalls

- No `GlobalScope` / `rememberCoroutineScope` for business logic — UI scopes die with composition, not the component.
- Don't cancel a retained scope in the component's lifecycle `onDestroy`; cancel in `Instance.onDestroy()`.
- Tie long-running retained work to an explicit user/session lifetime.

## Verify

- [ ] Scope from component context or retained instance, never global/UI.
- [ ] Cancellation at the intended lifetime; hidden-work gated.
- [ ] `SupervisorJob`/exception handling intentional; tests cover destroy-cancellation.
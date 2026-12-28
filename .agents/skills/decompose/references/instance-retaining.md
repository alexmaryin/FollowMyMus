# Instance Retaining (`InstanceKeeper`)

Source: <https://arkivanov.github.io/Decompose/component/instance-retaining/>

Use when a heavy object/session/scope must survive recreation (e.g. rotation) but **not** process death. Multiplatform ViewModel alternative.

## Steps

1. Keep the retained object independent of Activity/Fragment/UI; never an `inner` class of the component.
2. Obtain it with `retainedInstance(key = "UniqueKey") { ... }` or `instanceKeeper.getOrCreate(key = "UniqueKey") { ... }`. Always pass an explicit key — unkeyed overloads are deprecated in Essenty 2.7.1 (R8/typeOf safety).
3. Implement `InstanceKeeper.Instance` when cleanup is needed; release resources in `onDestroy()`.
4. Need process-death survival too? Combine with `saveable` — see `state-preservation.md`.

| Mechanism | Config change | Process death | Cleanup |
|---|---:|---:|---|
| `InstanceKeeper` / `retainedInstance` | yes | no (recreated) | `Instance.onDestroy()` |
| `StateKeeper` / `saveable` | yes | yes (serialized) | on save |
| Child Stack back stack | kept `CREATED` in stack | recreated from config | DESTROY when removed |

`onDestroy()` fires when the owning component is destroyed (e.g. popped), **not** on mere recreation.

## Pattern

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.instancekeeper.InstanceKeeper
import com.arkivanov.essenty.instancekeeper.retainedInstance

class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    private val logic: SomeLogic = retainedInstance(key = "SomeLogic") { SomeLogic() }

    private class SomeLogic : InstanceKeeper.Instance {
        override fun onDestroy() {
            // Cancel jobs, close resources, clear listeners
        }
    }
}
```

Other Essenty 2.7.1 helpers:
- `retainedCloseable(key = "...") { ... }` — any `AutoCloseable`, `close()` called on destroy, no wrapper class.
- `retainedSimpleInstance(key = "...") { ... }` / `getOrCreateSimple(key = ...)` — plain value, no cleanup.
- `by retainingInstance { ... }` / `by retainingCloseable { ... }` — `@ExperimentalInstanceKeeperApi` delegates deriving safe keys from the property name.

## Retained root component (Android)

```kotlin
// Once in Activity.onCreate
val root = retainedComponent { componentContext ->
    DefaultRootComponent(componentContext) // delegation inside is fine: context is retained
}
```

- Prefer `defaultComponentContext()` + `InstanceKeeper` inside components unless the whole tree must be retained.
- Constructor dependencies must not capture Activity/Fragment/View.
- 3.7.0 signature: `ComponentActivity.retainedComponent(key = "RootRetainedComponent", handleBackButton = true, discardSavedState = false, isStateSavingAllowed = { true }, factory = ...)` (+ Fragment overload). Same key twice in one host crashes.

## Pitfalls

- Don't retain lightweight immutable values — plain properties/`StateKeeper` are simpler.
- Don't cancel a retained object's scope in the component's `doOnDestroy`; it must outlive recreation — cancel in `Instance.onDestroy()`.
- Never hold Activity/Fragment/View/Context or component `this` in retained objects.

## Verify

- [ ] Explicit unique keys; no leak-prone references.
- [ ] Cleanup in `Instance.onDestroy()`.
- [ ] Recreation returns the same instance; destruction calls `onDestroy()`.
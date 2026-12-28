# Components and ComponentContext

Source: <https://arkivanov.github.io/Decompose/component/overview/>

## Steps

1. Write a small interface: state + callbacks, no UI types.
2. Create `Default...` class taking `componentContext: ComponentContext` first; delegate `ComponentContext by componentContext`.
3. Expose state as `Value<T>` backed by private `MutableValue<T>`; mutate only inside component methods, on the main thread.
4. Create the root context once on the UI thread in the platform host (table below), before starting Compose.

## Pattern

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import com.arkivanov.decompose.value.update

interface CounterComponent {
    val state: Value<State>
    fun onIncrementClicked()
    data class State(val count: Int = 0)
}

class DefaultCounterComponent(
    componentContext: ComponentContext,
) : CounterComponent, ComponentContext by componentContext {

    private val _state = MutableValue(CounterComponent.State())
    override val state: Value<CounterComponent.State> = _state

    override fun onIncrementClicked() {
        _state.update { it.copy(count = it.count + 1) } // atomic read-modify-write
    }
}
```

`Value` needs no coroutines and is Swift/ObjC-friendly; `StateFlow` is also fine — pick one convention per codebase. In Compose: `value.subscribeAsState()`. Derived slices without coroutines: `Value.map`, `stack.active`, `slot.child` (see `version-and-imports.md`).

## Root context per platform

| Host | Create | Notes |
|---|---|---|
| Android Activity | `defaultComponentContext()` | Once in `onCreate`; twice crashes. |
| Android Fragment | `defaultComponentContext(onBackPressedDispatcher = requireActivity().onBackPressedDispatcher)` | Once in `onCreate`. |
| Android + Compose | Create context + root in `onCreate`, then `setContent { RootContent(root) }` | Inside composition only if wrapped in `remember`. |
| Desktop/JVM | `DefaultComponentContext(lifecycle)` on UI thread before `application { ... }` | Drive with `LifecycleController` — see `extensions-compose.md`. |
| iOS / other KMP | `DefaultComponentContext(LifecycleRegistry())` | Drive lifecycle from app/scene events. |
| Tests | `DefaultComponentContext(LifecycleRegistry())` | Drive `lifecycle.create()/start()/resume()/stop()/destroy()`. |

```kotlin
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = DefaultRootComponent(componentContext = defaultComponentContext())
        setContent { RootContent(root) }
    }
}
```

`ComponentContext` provides: `lifecycle`, `stateKeeper`, `instanceKeeper`, `backHandler`, `componentContextFactory` (creates child contexts of the same type).

## Rules

- Delegate `ComponentContext`; never subclass it, never pass the parent context to a child.
- Never store a Component or non-retained `defaultComponentContext()` in `InstanceKeeper`/ViewModel across Activity recreation. With `retainedComponent { ctx -> ... }` delegation is fine — Decompose supplies a retained context.
- Expose `Value`, keep `MutableValue` private.
- Test components in `commonTest` with `DefaultComponentContext(LifecycleRegistry())`; for previews, fake the interface, not the component.

## Verify

- [ ] Interface has no Compose/Android UI types.
- [ ] Root context created once, on UI thread, outside composition.
- [ ] State exposed as `Value`, mutated on main thread.
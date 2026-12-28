# Child Components (permanent children)

Source: <https://arkivanov.github.io/Decompose/component/child-components/>

Two ways to create children:
- **Navigation model** — for dynamically switched children; Decompose manages keys/contexts. See `navigation-*.md`.
- **Permanent child** — always-existing subtree (drawer, mounted feature), created in the parent constructor, destroyed with the parent.

## Steps

1. Decide: permanent vs navigation-driven. If the child is created/destroyed dynamically or joins back navigation, use navigation instead.
2. For a permanent child, call `childContext(key = "UniqueChildKey")` in the parent constructor/property initializer — once, never in recomposition or factory callbacks.
3. Optional manual lifecycle: pass a `LifecycleRegistry` to `childContext` and move it with `resume()`/`stop()` from the parent. **Never destroy it manually** — the child lifecycle is merged with the parent's and cannot outlive it.
4. Pass the child context to the child constructor; never the parent context.

## Pattern

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.childContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.lifecycle.stop

class ParentComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    val settings: SettingsComponent = DefaultSettingsComponent(
        componentContext = childContext(key = "Settings"),
    )

    private val drawerLifecycle = LifecycleRegistry()
    val drawer: DrawerComponent = DefaultDrawerComponent(
        componentContext = childContext(key = "Drawer", lifecycle = drawerLifecycle),
    )

    fun showDrawer() = drawerLifecycle.resume()
    fun hideDrawer() = drawerLifecycle.stop()
}
```

## Rules

- Keys must be unique **within the parent** only, not globally. Shared keys collide in `StateKeeper`/`InstanceKeeper`/`BackHandler` and throw.
- `childContext` returns the parent's context type — custom contexts propagate automatically (see `custom-component-context.md`).

## Verify

- [ ] Every child has its own context with a key unique in the parent.
- [ ] Permanent children created once in the constructor.
- [ ] Supplied child lifecycle registries are never destroyed directly.
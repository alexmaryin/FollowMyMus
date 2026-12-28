# Custom ComponentContext

Source: <https://arkivanov.github.io/Decompose/component/custom-component-context/>

Use when many components need the same extra dependency (logger, analytics, dispatchers) typed into their context, propagated automatically to navigation children.

## Steps

1. Define an interface extending `GenericComponentContext<YourContext>` with the extra members.
2. Implement it by delegating all four owners (`LifecycleOwner`, `StateKeeperOwner`, `InstanceKeeperOwner`, `BackHandlerOwner`) to a base `ComponentContext`.
3. Override `componentContextFactory`: call the **base context's factory** (never a bare `DefaultComponentContext` — that breaks parent scoping) and wrap the result, forwarding the same dependency instances.
4. Wrap the platform root context; components accept the custom type. Navigation factories and `childContext` then receive the custom type automatically.

## Pattern

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.ComponentContextFactory
import com.arkivanov.decompose.GenericComponentContext
import com.arkivanov.essenty.backhandler.BackHandlerOwner
import com.arkivanov.essenty.instancekeeper.InstanceKeeperOwner
import com.arkivanov.essenty.lifecycle.LifecycleOwner
import com.arkivanov.essenty.statekeeper.StateKeeperOwner

interface Logger { fun log(message: String) }

interface AppComponentContext : GenericComponentContext<AppComponentContext> {
    val logger: Logger
}

class DefaultAppComponentContext(
    componentContext: ComponentContext,
    override val logger: Logger,
) : AppComponentContext,
    LifecycleOwner by componentContext,
    StateKeeperOwner by componentContext,
    InstanceKeeperOwner by componentContext,
    BackHandlerOwner by componentContext {

    override val componentContextFactory: ComponentContextFactory<AppComponentContext> =
        ComponentContextFactory { lifecycle, stateKeeper, instanceKeeper, backHandler ->
            val childContext = componentContext.componentContextFactory(
                lifecycle, stateKeeper, instanceKeeper, backHandler,
            )
            DefaultAppComponentContext(childContext, logger)
        }
}
```

Usage — see `samples/CustomContextSample.kt` for the full navigation example:

```kotlin
class DefaultHomeComponent(
    componentContext: AppComponentContext,
) : HomeComponent, AppComponentContext by componentContext {
    fun onOpened() = logger.log("Home opened")
}

// Root creation on the platform host:
val appContext = DefaultAppComponentContext(defaultComponentContext(), logger)
val root = DefaultAppRootComponent(appContext) // childStack factories get AppComponentContext
```

## Rules

- Extra members must be immutable and shareable (logger, clock, dispatchers); no mutable UI state in the context. Pass the **same** dependency object to every child context.
- Don't mix `ComponentContext` and custom-context factories in one navigation model.
- Tests: `DefaultAppComponentContext(DefaultComponentContext(LifecycleRegistry()), FakeLogger)`.
- Only need AndroidX integration? Use `JetpackComponentContext` instead (`jetpack-component-context.md`).

## Verify

- [ ] Interface extends `GenericComponentContext<CustomType>`; all four owners delegated.
- [ ] Factory wraps the base factory and forwards dependencies.
- [ ] Navigation child factories receive the custom type.
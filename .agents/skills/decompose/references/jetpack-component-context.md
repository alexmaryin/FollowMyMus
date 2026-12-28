# JetpackComponentContext (AndroidX bridge)

Source: <https://arkivanov.github.io/Decompose/component/jetpack-component-context/>

Use when components need AndroidX `Lifecycle`, `ViewModel`, `SavedStateHandle`, or `ViewModelStoreOwner`.

## Availability

- Experimental: `@OptIn(ExperimentalDecomposeApi::class)`.
- Separate module `com.arkivanov.decompose:jetpack-component-context` — add only to the Android module that needs it.
- `SavedStateRegistry` persistence is Android-only so far; Essenty `StateKeeper` works everywhere.
- Provides: AndroidX `LifecycleOwner`, `SavedStateRegistryOwner`, `ViewModelStoreOwner`, `HasDefaultViewModelProviderFactory`. Its `lifecycle` implements both AndroidX and Essenty Lifecycle. Essenty keepers/`BackHandler` remain available.
- NOT provided: `OnBackPressedDispatcherOwner`, `NavigationEventDispatcherOwner` — keep using Essenty `BackHandler` (`back-button.md`).

## Steps

1. Convert the platform root context: `defaultComponentContext().asJetpackComponentContext()`.
2. Components accept `JetpackComponentContext` and delegate it.
3. Create ViewModels with `viewModel { ... }`; inside the initializer call `createSavedStateHandle()` (only compiles inside that `CreationExtras` receiver).
4. Coroutines: AndroidX `lifecycleScope` or Essenty `coroutineScope()` — both bound to this component.
5. In Compose, provide each child's `LifecycleOwner` via `LocalLifecycleOwner` so AndroidX-aware APIs follow the child, not the Activity.

## Pattern

```kotlin
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.getMutableStateFlow
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.jetpackcomponentcontext.JetpackComponentContext
import com.arkivanov.decompose.jetpackcomponentcontext.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

@OptIn(ExperimentalDecomposeApi::class)
class DefaultRootComponent(
    componentContext: JetpackComponentContext,
) : RootComponent, JetpackComponentContext by componentContext {

    private val viewModel = viewModel { RootViewModel(createSavedStateHandle()) }
}

class RootViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    val state: MutableStateFlow<Int> =
        savedStateHandle.getMutableStateFlow(key = "state", initialValue = 0)

    fun increment() { state.update { it + 1 } }
}
```

The ViewModel lives in the component's own `ViewModelStore`, retained for the component's lifetime. Full host example: `samples/JetpackContextSample.kt`.

## Child `LocalLifecycleOwner` in Compose

```kotlin
// childFactory: wrap child with its context as LifecycleOwner
RootComponent.Child.HomeChild(component = DefaultHomeComponent(ctx), lifecycleOwner = ctx)

// Compose:
Children(stack = component.stack) { child ->
    CompositionLocalProvider(LocalLifecycleOwner provides child.instance.lifecycleOwner) {
        // render child content
    }
}
```

Import `LocalLifecycleOwner` from `androidx.lifecycle.compose`.

## State choices

- Cross-platform persistence: `StateKeeper`/`saveable`. ViewModel-owned Android state: `SavedStateHandle`. Retained logic: `InstanceKeeper` or `viewModel {}` — never duplicate the same state in both.
- Compose-local UI state vs `SavedStateHandle`: see `compose-state-management.md`. `SavedStateHandle.saveable` is experimental.

## Pitfalls

- Don't add the module to non-AndroidX targets; keep `JetpackComponentContext` at the Android edge, out of platform-independent common code.
- Don't create component-owned ViewModels via composable `viewModel()` — use the component's store.
- Back handling still goes through Essenty `BackHandler`.

## Verify

- [ ] Dependency + opt-in only where needed; root converted with `asJetpackComponentContext()`.
- [ ] `viewModel { ... }` + `createSavedStateHandle()` used correctly.
- [ ] Children get their own `LocalLifecycleOwner` when using AndroidX lifecycle-aware APIs.
# Version, Imports, Opt-ins (Decompose 3.7.0 / Essenty 2.7.1)

Source of truth for package paths, verified against 3.7.0 source jars / GitHub tag `3.7.0`. When online snippets disagree, use this file. Project-specific dependency wiring lives in `SKILL.md`.

## Verified imports

### Core

```kotlin
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.GenericComponentContext
import com.arkivanov.decompose.ComponentContextFactory
import com.arkivanov.decompose.childContext
import com.arkivanov.decompose.defaultComponentContext // Android
import com.arkivanov.decompose.retainedComponent      // Android retained root
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.DelicateDecomposeApi
import com.arkivanov.decompose.FaultyDecomposeApi
import com.arkivanov.decompose.value.Value
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.update
```

### Navigation models

```kotlin
// Stack
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.router.stack.pushToFront
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.popWhile
import com.arkivanov.decompose.router.stack.popTo
import com.arkivanov.decompose.router.stack.popToFirst
import com.arkivanov.decompose.router.stack.replaceCurrent
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.decompose.router.stack.bringToFront

// Slot
import com.arkivanov.decompose.router.slot.ChildSlot
import com.arkivanov.decompose.router.slot.SlotNavigation
import com.arkivanov.decompose.router.slot.childSlot
import com.arkivanov.decompose.router.slot.activate
import com.arkivanov.decompose.router.slot.dismiss

// Pages
import com.arkivanov.decompose.router.pages.ChildPages
import com.arkivanov.decompose.router.pages.Pages
import com.arkivanov.decompose.router.pages.PagesNavigation
import com.arkivanov.decompose.router.pages.childPages
import com.arkivanov.decompose.router.pages.select
import com.arkivanov.decompose.router.pages.selectNext
import com.arkivanov.decompose.router.pages.selectPrev
import com.arkivanov.decompose.router.pages.selectFirst
import com.arkivanov.decompose.router.pages.selectLast
import com.arkivanov.decompose.router.pages.clear

// Panels (experimental)
import com.arkivanov.decompose.router.panels.ChildPanels
import com.arkivanov.decompose.router.panels.ChildPanelsMode
import com.arkivanov.decompose.router.panels.Panels
import com.arkivanov.decompose.router.panels.PanelsNavigation
import com.arkivanov.decompose.router.panels.childPanels
import com.arkivanov.decompose.router.panels.activateDetails
import com.arkivanov.decompose.router.panels.dismissDetails
import com.arkivanov.decompose.router.panels.setMode

// Items (experimental)
import com.arkivanov.decompose.router.items.Items
import com.arkivanov.decompose.router.items.ItemsNavigation
import com.arkivanov.decompose.router.items.LazyChildItems
import com.arkivanov.decompose.router.items.childItems
import com.arkivanov.decompose.router.items.setItems
import com.arkivanov.decompose.router.items.setActiveItems
import com.arkivanov.decompose.router.children.transientNavStateSaver

// Generic
import com.arkivanov.decompose.Child
import com.arkivanov.decompose.router.children.ChildNavState
import com.arkivanov.decompose.router.children.NavState
import com.arkivanov.decompose.router.children.SimpleChildNavState
import com.arkivanov.decompose.router.children.SimpleNavigation
import com.arkivanov.decompose.router.children.NavigationSource
import com.arkivanov.decompose.router.children.children
```

### Essenty 2.7.1

```kotlin
// Lifecycle
import com.arkivanov.essenty.lifecycle.Lifecycle
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.subscribe
import com.arkivanov.essenty.lifecycle.doOnCreate
import com.arkivanov.essenty.lifecycle.doOnStart
import com.arkivanov.essenty.lifecycle.doOnResume
import com.arkivanov.essenty.lifecycle.doOnPause
import com.arkivanov.essenty.lifecycle.doOnStop
import com.arkivanov.essenty.lifecycle.doOnDestroy

// StateKeeper
import com.arkivanov.essenty.statekeeper.StateKeeper
import com.arkivanov.essenty.statekeeper.saveable
import com.arkivanov.essenty.statekeeper.ExperimentalStateKeeperApi

// InstanceKeeper
import com.arkivanov.essenty.instancekeeper.InstanceKeeper
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.instancekeeper.retainedInstance
import com.arkivanov.essenty.instancekeeper.retainedCloseable
import com.arkivanov.essenty.instancekeeper.retainedSimpleInstance
import com.arkivanov.essenty.instancekeeper.retainingInstance // delegate, @ExperimentalInstanceKeeperApi

// BackHandler
import com.arkivanov.essenty.backhandler.BackHandler
import com.arkivanov.essenty.backhandler.BackHandlerOwner
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.backhandler.BackEvent

// lifecycle-coroutines module
import com.arkivanov.essenty.lifecycle.coroutines.coroutineScope
import com.arkivanov.essenty.lifecycle.coroutines.repeatOnLifecycle
import com.arkivanov.essenty.lifecycle.coroutines.withLifecycle
```

### Compose extensions (stable module)

```kotlin
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.fade
import com.arkivanov.decompose.extensions.compose.stack.animation.slide
import com.arkivanov.decompose.extensions.compose.stack.animation.scale
import com.arkivanov.decompose.extensions.compose.stack.animation.plus
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation
import com.arkivanov.decompose.extensions.compose.stack.animation.LocalStackAnimationProvider
import com.arkivanov.decompose.extensions.compose.stack.animation.StackAnimation
import com.arkivanov.decompose.extensions.compose.stack.animation.StackAnimationProvider
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.predictiveBackAnimation
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.materialPredictiveBackAnimatable
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.androidPredictiveBackAnimatableV1
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.androidPredictiveBackAnimatableV2
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.predictiveBackAnimatable
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.PredictiveBackGestureOverlay
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.PredictiveBackGestureIcon
import com.arkivanov.decompose.extensions.compose.pages.ChildPages             // Compose function
import com.arkivanov.decompose.extensions.compose.pages.PagesScrollAnimation
import com.arkivanov.decompose.extensions.compose.pages.defaultHorizontalPager
import com.arkivanov.decompose.extensions.compose.pages.defaultVerticalPager
import com.arkivanov.decompose.extensions.compose.lazyitems.ChildItemsLifecycleController
import com.arkivanov.decompose.extensions.compose.lifecycle.LifecycleController // JVM/Desktop
```

`ChildPages` is a type in `router.pages` AND a composable in `extensions.compose.pages` — alias when both are needed in one file.

### Compose state APIs (Compose 1.13.0)

```kotlin
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain                       // runtime-retain, 1.10+
import androidx.compose.runtime.annotation.DoNotRetain
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
```

Behavior, savers, lifespans, Bundle limits: `compose-state-management.md`. Key facts: `retain` keeps the same instance across config change only; `rememberSerializable` saves `@Serializable` types via kotlinx-serialization; custom `key` on `rememberSaveable` is deprecated in 1.13.0; `@Parcelize` and `SavedStateHandle` are Android-only.

### Experimental Compose extensions (`extensions-compose-experimental`)

```kotlin
import com.arkivanov.decompose.extensions.compose.experimental.stack.ChildStack
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.StackAnimation
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.PredictiveBackParams
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.fade
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.slide
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.scale
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.plus
import com.arkivanov.decompose.extensions.compose.experimental.stack.animation.stackAnimation
import com.arkivanov.decompose.extensions.compose.experimental.panels.ChildPanels
import com.arkivanov.decompose.extensions.compose.experimental.panels.ChildPanelsAnimators
import com.arkivanov.decompose.extensions.compose.experimental.panels.ChildPanelsLayout
import com.arkivanov.decompose.extensions.compose.experimental.panels.HorizontalChildPanelsLayout
```

### JetpackComponentContext (separate module)

```kotlin
import com.arkivanov.decompose.jetpackcomponentcontext.JetpackComponentContext
import com.arkivanov.decompose.jetpackcomponentcontext.asJetpackComponentContext
import com.arkivanov.decompose.jetpackcomponentcontext.viewModel
```

## Stale-doc corrections

| Older/online snippet | Actual 3.7.0 / 2.7.1 |
|---|---|
| `...extensions.compose.jetbrains.*` (stack/animation/pages/lifecycle) | drop `.jetbrains`: `...extensions.compose.*` |
| `Pages(pages = ..., onPageSelected = ...)` composable | `ChildPages(pages = ..., onPageSelected = ...)` |
| `...extensions.compose.PredictiveBackGestureOverlay` | `...extensions.compose.stack.animation.predictiveback.PredictiveBackGestureOverlay` |
| `androidPredictiveBackAnimatable(backEvent)` | deprecated → `androidPredictiveBackAnimatableV1/V2(...)` |
| `retainedInstance { ... }` / `getOrCreate { ... }` without key | deprecated → pass `key = "..."` (R8/typeOf safety) |
| `saveable` without opt-in | `@OptIn(ExperimentalStateKeeperApi::class)` |
| `flowWithLifecycle(...)` | deprecated at ERROR level → `Flow.withLifecycle(...)` |
| `pageStatus = ::getDefaultPageStatus` | `internal` — omit (default) or pass a custom lambda |
| `doOnStart/doOnResume/doOnPause/doOnStop` as one-shot | repeat every transition unless `isOneTime = true` |

## Opt-in requirements

- `StackNavigator.push` → `@DelicateDecomposeApi`; prefer `pushNew`.
- 3-arg `stackAnimation { child, otherChild, direction -> }` → `@FaultyDecomposeApi`.
- Child Panels (model + UI), Child Items (model + controller), predictive back APIs, `JetpackComponentContext`, `setItems` (Pages), `transientNavStateSaver()` → `@ExperimentalDecomposeApi`.
- 2-panel `childPanels` overload (`Nothing` Extra) → also `@ExperimentalSerializationApi`.
- `by retainingInstance` / `by retainingCloseable` → `@ExperimentalInstanceKeeperApi`.
- All Decompose opt-in annotations are WARNING-level; `@InternalDecomposeApi` is ERROR-level — never use.

```kotlin
@OptIn(ExperimentalDecomposeApi::class) // prefer narrow, on the declaration
@Composable
fun ItemsContent(component: ItemsComponent) { /* ... */ }
```

## Useful `Value` extensions (less boilerplate)

- `Value<T>.map { ... }` — derived read-only `Value`, no coroutines (`com.arkivanov.decompose.value.operator.map`).
- `Value<ChildStack<C, T>>.active` / `.backStack` / `.items` (`router.stack.*`) — `stack.active.instance` instead of `stack.value.active.instance`.
- `Value<ChildSlot<C, T>>.child` (`router.slot.child`).
- `Value<T>.subscribe(lifecycle, mode = ObserveLifecycleMode.START_STOP) { ... }` — lifecycle-bound observation between components.

## Artifact coordinates

```text
com.arkivanov.decompose:decompose                          # core
com.arkivanov.decompose:extensions-compose                 # stable Compose extensions
com.arkivanov.decompose:extensions-compose-experimental    # optional
com.arkivanov.decompose:jetpack-component-context          # optional, Android
com.arkivanov.decompose:decompose-test-utils               # tests: TestComponentContext
com.arkivanov.essenty:lifecycle-coroutines                 # coroutineScope/repeatOnLifecycle/withLifecycle
com.arkivanov.essenty:lifecycle-reaktive                   # optional, Reaktive projects
```

Add optional modules only to the modules that need them (repo wiring: `SKILL.md`).
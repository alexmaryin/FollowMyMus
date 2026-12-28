# Compose Extensions

Source: <https://arkivanov.github.io/Decompose/extensions/compose/>

Dependency: `com.arkivanov.decompose:extensions-compose`. Experimental APIs (`ChildStack` composable, `ChildPanels`, `PredictiveBackParams`, shared transitions) need `extensions-compose-experimental`.

Desktop ProGuard/R8 keep rule: `-keep class com.arkivanov.decompose.extensions.compose.mainthread.SwingMainThreadChecker`.

## 1. `Value` → Compose state

```kotlin
import com.arkivanov.decompose.extensions.compose.subscribeAsState

@Composable
fun SomeContent(component: SomeComponent) {
    val model by component.model.subscribeAsState()
}
```

Subscribes in `DisposableEffect`, cancels on dispose; `@Composable` only. Component state is the source of truth — don't duplicate it in `rememberSaveable` (full rules: `compose-state-management.md`). `Children` preserves per-child `rememberSaveable` state via `SaveableStateHolder(child.key)`; manual slot/pages/items UIs do not.

## 2. Child Stack: `Children`

```kotlin
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.fade
import com.arkivanov.decompose.extensions.compose.stack.animation.plus
import com.arkivanov.decompose.extensions.compose.stack.animation.scale
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation

@Composable
fun RootContent(component: RootComponent) {
    Children(
        stack = component.stack,
        animation = stackAnimation(fade() + scale()),
    ) { child ->
        when (val instance = child.instance) {
            is RootComponent.Child.Catalog -> CatalogContent(instance.component)
            is RootComponent.Child.Details -> DetailsContent(instance.component)
        }
    }
}
```

- Accepts `Value<ChildStack>` or `ChildStack`; renders the active child; `child` exposes `configuration`, `instance`, `key`.
- No `animation` argument → instant switching (or `LocalStackAnimationProvider` default if installed).

### Animations

- Animators: `fade()`, `slide(orientation = ...)`, `scale()`, custom `stackAnimator { ... }`; combine with `+` (right applies after left).
- `stackAnimation(animator, disableInputDuringAnimation = true)`; per-child: `stackAnimation { child -> ... }`; child+other+direction overload is `@FaultyDecomposeApi` (uses `movableContentOf`).
- App-wide default: provide `LocalStackAnimationProvider` with a `StackAnimationProvider`.
- Experimental `ChildStack` composable (`...extensions.compose.experimental.stack`, `@OptIn(ExperimentalDecomposeApi::class)`) gives a `StackAnimationScope` for Shared Element Transitions, incl. during predictive back. Use only when needed; stable `Children` is simpler.

## 3. Child Slot UI — manual

```kotlin
val dialog by component.dialog.subscribeAsState()
dialog.child?.instance?.let { DialogContent(it) }
```

## 4. Child Pages: `ChildPages`

```kotlin
import com.arkivanov.decompose.extensions.compose.pages.ChildPages
import com.arkivanov.decompose.extensions.compose.pages.PagesScrollAnimation

@Composable
fun PagesContent(component: PagesComponent) {
    ChildPages(
        pages = component.pages,
        onPageSelected = component::selectPage, // MUST call PagesNavigation.select(index)
        scrollAnimation = PagesScrollAnimation.Default, // or .Disabled / .Custom(spec)
        // pager = defaultVerticalPager(), // default is HorizontalPager
    ) { _, page -> PageContent(page) }
}
```

`onPageSelected` fires on swipe/settle — without wiring it to the navigator, UI and state drift. Experimental overload exposes `PagerState` in content.

## 5. Child Panels / Child Items UI

Snippets live in their navigation references: `navigation-panels.md` (experimental `ChildPanels`), `navigation-items.md` (`ChildItemsLifecycleController` from `...extensions.compose.lazyitems`).

## 6. Desktop lifecycle

The root `LifecycleRegistry` is not driven automatically on Desktop. Use `LifecycleController` from `...extensions.compose.lifecycle` (JVM/Desktop source set):

```kotlin
fun main() {
    val lifecycle = LifecycleRegistry()
    val root = runOnUiThread { // create root on UI thread BEFORE Compose
        DefaultRootComponent(DefaultComponentContext(lifecycle = lifecycle))
    }

    application {
        val windowState = rememberWindowState()
        LifecycleController(lifecycleRegistry = lifecycle, windowState = windowState)
        Window(onCloseRequest = ::exitApplication, state = windowState) {
            RootContent(root)
        }
    }
}
```

- Tracks minimize (`isMinimized`) and destroys on leaving composition. **Without `windowInfo`, the window is always treated as focused** — to track focus (`RESUMED` ↔ `STARTED`), call `LifecycleController(lifecycle, windowState, LocalWindowInfo.current)` **inside** `Window { ... }`.
- Missing lifecycle control = components never receive lifecycle events. Full sample: `samples/DesktopRootSample.kt`.

## 7. Predictive back

```kotlin
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.predictiveBackAnimation

@OptIn(ExperimentalDecomposeApi::class)
@Composable
fun RootContent(component: RootComponent) { // interface extends BackHandlerOwner
    Children(
        stack = component.stack,
        animation = predictiveBackAnimation(
            backHandler = component.backHandler,
            fallbackAnimation = stackAnimation(fade() + scale()),
            onBack = component::onBackClicked, // calls navigation.pop()
        ),
    ) { child -> /* render */ }
}
```

- Set `handleBackButton = false` on that stack; back is wired only while this content is composed.
- Animatables: `materialPredictiveBackAnimatable` (default), `androidPredictiveBackAnimatableV1/V2` (`androidPredictiveBackAnimatable` deprecated); customize via `selector = { initialBackEvent, exitChild, enterChild -> ... }`.
- Experimental API: `PredictiveBackParams(backHandler, onBack, animatable)` inside `stackAnimation(...)`.
- Non-Android overlay: `PredictiveBackGestureOverlay` / `PredictiveBackGestureIcon` in `...stack.animation.predictiveback`; pass the SAME `BackDispatcher` to root context and overlay.
- Desktop Escape: `backDispatcher.back()` in `Window(onKeyEvent = ...)` on KeyDown. Wiring details: `back-button.md`; sample: `samples/PredictiveBackSample.kt`.

## Pitfalls

- 3.7.0 imports have **no `.jetbrains` segment** — verify in `version-and-imports.md`.
- Never create root component/context inside a composable without `remember`.
- `ChildPages` name collision: type in `router.pages`, composable in `extensions.compose.pages` — alias if both needed.
- Experimental APIs need explicit opt-ins (also in tests).

## Verify

- [ ] Imports match 3.7.0 layout; opt-ins + experimental dependency where needed.
- [ ] `ChildPages.onPageSelected` updates navigation; desktop `LifecycleController` installed.
- [ ] Predictive back shares one `BackHandler`/`BackDispatcher`; one owner pops.
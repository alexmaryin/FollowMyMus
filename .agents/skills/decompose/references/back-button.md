# Back Button Handling

Source: <https://arkivanov.github.io/Decompose/component/back-button/>

## Steps

1. **Try automatic handling first** (`handleBackButton = true`):
   - Child Stack: pops when `stack.size > 1`. Child Slot: dismisses. Child Pages: selects previous page. Child Panels: dismisses details/extra, **SINGLE mode only**.
2. Custom handling: create a `BackCallback`, register in `init` with `backHandler.register(callback)`, toggle `callback.isEnabled` (prefer toggling over re-registering).
3. Ordering: higher `priority` first (`PRIORITY_MAX` > `PRIORITY_DEFAULT` = 0 > `PRIORITY_MIN`); equal priority → last registered first. Navigation-created child contexts get `PRIORITY_DEFAULT + 1`, so active children intercept back before the parent's stack callback.
4. To let UI register callbacks, expose `BackHandlerOwner` on the component interface — `ComponentContext` delegation already satisfies it.
5. Avoid activity-compose `BackHandler {}`: Decompose does not propagate `LocalOnBackPressedDispatcherOwner`, so it registers on the root dispatcher and can always intercept. Prefer an Essenty `BackCallback` mounted with `DisposableEffect` (helper below); keep any activity `BackHandler` `enabled` only when needed.

## Manual callback

```kotlin
import com.arkivanov.essenty.backhandler.BackCallback

class SomeComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext {

    private val backCallback = BackCallback(priority = BackCallback.PRIORITY_DEFAULT) {
        // handle back
    }

    init {
        backHandler.register(backCallback)
    }
}
```

## Compose helper (Essenty callback bound to composition)

```kotlin
@Composable
fun DecomposeBackHandler(
    backHandler: BackHandler,
    isEnabled: Boolean = true,
    onBack: () -> Unit,
) {
    val currentOnBack by rememberUpdatedState(onBack)
    val callback = remember { BackCallback(isEnabled = isEnabled) { currentOnBack() } }
    SideEffect { callback.isEnabled = isEnabled }
    DisposableEffect(backHandler) {
        backHandler.register(callback)
        onDispose { backHandler.unregister(callback) }
    }
}
```

## Predictive back (experimental, wired at the UI edge)

- **Stable Compose API**: `Children(animation = predictiveBackAnimation(backHandler = component.backHandler, fallbackAnimation = stackAnimation(fade() + scale()), onBack = component::onBackClicked))`. Requires `@OptIn(ExperimentalDecomposeApi::class)`. Set `handleBackButton = false` on that stack — `onBack` calls `navigation.pop()`; one owner only. Back is wired only while this content is composed.
- **Experimental animation API** (`extensions-compose-experimental`): `stackAnimation(..., predictiveBackParams = { PredictiveBackParams(backHandler, onBack, animatable = ::materialPredictiveBackAnimatable) })`.
- **Android**: works from Android T (between Activities) / U+ (in-Activity screens); enable in manifest/system settings as required.
- **iOS / other platforms**: create ONE `BackDispatcher`, pass it to the root context AND to `PredictiveBackGestureOverlay` (package `...extensions.compose.stack.animation.predictiveback`).
- **Desktop Escape**: call `backDispatcher.back()` from `Window(onKeyEvent = ...)` on `KeyEventType.KeyDown` (KeyUp can pop after a popup consumed the KeyDown).

```kotlin
val backDispatcher = BackDispatcher()
val root = DefaultRootComponent(
    componentContext = DefaultComponentContext(lifecycle = lifecycle, backHandler = backDispatcher),
)
```

## Pitfalls

- Two callbacks on one `BackHandler` (e.g. `handleBackButton = true` + a manual popping callback) **shadow** each other — the highest-priority one wins; it is NOT a double pop. Double pops only happen with two uncoordinated back sources (raw key listener + `BackDispatcher`). Keep one owner.
- Composition-registered callbacks must unregister in `onDispose`.
- Non-Android: root context without the shared `BackDispatcher` disconnects overlay/key handling from navigation.

## Verify

- [ ] Back pops/dismisses once, at the intended priority, with a single owner.
- [ ] Predictive back shares the same `BackHandler`/`BackDispatcher` as navigation.
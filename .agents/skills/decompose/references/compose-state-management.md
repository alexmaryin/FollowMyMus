# Compose State Management and Lifespans

Sources: <https://developer.android.com/develop/ui/compose/state-saving>, <https://developer.android.com/develop/ui/compose/state-lifespans>

Canonical file for "where does this state live?". Other references point here.

## Steps

1. Classify state by its true owner:
   - **Composition-only UI** (expanded flags, animation helpers, formatters): `remember`, or `retain` if the same instance must survive Activity recreation.
   - **User input that must not be lost** (drafts, scroll, toggles): `rememberSaveable` (+ `Saver`) or `rememberSerializable` for `@Serializable` types. If it drives business rules, hoist to the component.
   - **Screen/business state**: Decompose component, exposed as `Value<State>`, observed via `subscribeAsState()`. Persist the minimal part with `StateKeeper`/`saveable`; retain heavy objects with `InstanceKeeper`.
   - **AndroidX-only business state** (with `JetpackComponentContext`): ViewModel + `SavedStateHandle` (`getStateFlow`/`getMutableStateFlow`).
   - **Navigation state**: navigation configs + serializers (IDs/keys only).
   - **Persistent/large data**: repository/database/files — never saved-state APIs.
2. Choose the shortest lifespan that satisfies the requirement (matrix below).
3. One source of truth: don't mirror component state into `rememberSaveable`/`retain` without an explicit draft/commit workflow.
4. Keep saved state small — `rememberSaveable`, `StateKeeper`, navigation serializers, and `SavedStateHandle` all hit the Android `Bundle` limit (`TransactionTooLargeException`). Save IDs/keys, reload heavy data.
5. Verify restoration at both levels: Compose UI with common `androidx.compose.ui.test.StateRestorationTester` + `runComposeUiTest`; component state by driving `StateKeeperDispatcher` (snippet in `state-preservation.md`).

## Lifespan matrix

| Requirement | Compose API | Component-scoped equivalent | Notes |
|---|---|---|---|
| Survive recomposition only | `remember` | plain component field | Forgotten when leaving composition or keys change. Not for user input. |
| Config change, same instance | `retain` | `InstanceKeeper` / `retainedInstance` / ViewModel | None survive process death. `retain` is composition-local. |
| Config change + system process death | `rememberSaveable` / `rememberSerializable` | `StateKeeper` / `saveable` / `SavedStateHandle` | Restored values are equal copies (`==`), not `===`. |
| Shared screen/business state | — | component + `Value`/`StateFlow` | Multiplatform, testable without UI. |
| Large/persistent data | — | data layer | Only IDs/keys in saved state. |

User-initiated process death (back/finish) losing transient state is acceptable — don't persist it.

## APIs

### `rememberSaveable`

```kotlin
var expanded by rememberSaveable { mutableStateOf(false) }
```

- Handles primitives/`String`/common Compose types automatically; other types need `Saver`, `listSaver`, `mapSaver`, or Android `@Parcelize`.
- `rememberLazyListState()` already saves scroll internally — don't add a second saver.
- Compose 1.13.0 deprecates a custom `key` argument; rely on positional scoping / `SaveableStateHolder`.

### Custom `Saver`

```kotlin
data class DraftSelection(val start: Int, val end: Int) {
    companion object {
        val Saver: Saver<DraftSelection, Any> = listSaver(
            save = { listOf(it.start, it.end) },
            restore = { DraftSelection(start = it[0], end = it[1]) },
        )
    }
}

var selection by rememberSaveable(stateSaver = DraftSelection.Saver) {
    mutableStateOf(DraftSelection(0, 0))
}
```

### `rememberSerializable` (Compose 1.13.0, `androidx.compose.runtime.saveable`)

For `@Serializable` types; same saved-state mechanism as `rememberSaveable`. Supports `MutableState` + `by` delegation:

```kotlin
@Serializable
data class DraftFilter(val query: String = "", val categoryId: Int = 0)

var filter by rememberSerializable { mutableStateOf(DraftFilter()) }
// update: filter = filter.copy(query = newQuery)
```

### `retain` (Compose 1.10+, `androidx.compose.runtime.retain`)

- Same (`===`) instance across Activity recreation; **not** process death. Retired when content permanently leaves composition or keys change.
- Only for UI-local non-serializable plumbing (caches, players, trackers). Screen-level/shared objects → `InstanceKeeper` or ViewModel instead.
- **Never retain** Activity/Fragment/View/Context/ViewModel/Lifecycle/Decompose components or objects referencing them; protect custom types with `@DoNotRetain` (`androidx.compose.runtime.annotation`). Keys are held too — same constraint.
- One owner: don't also `remember`/`rememberSaveable` a retained object, and don't retain externally owned objects.

```kotlin
private class UiPlumbingCache { var lastRenderedKey: String? = null }

@Composable
fun CachedRenderingHost() {
    val cache = retain { UiPlumbingCache() } // no Activity/View/Context/component refs
}
```

Need both retention and saved state? Split: `StateKeeper`/`saveable` for saved data + `InstanceKeeper` for the retained object (see `state-preservation.md`).

### `retain` vs ViewModel vs Decompose component

| | `retain` | ViewModel | Decompose component |
|---|---|---|---|
| Scope | composition position | `ViewModelStore` | component tree / nav entry |
| Config change | yes (same instance) | yes | yes (retained / back stack) |
| Process death | no | no (`SavedStateHandle` for values) | `StateKeeper`/`saveable` + nav serializer |
| Best for | UI-local plumbing | Android screen logic | shared KMP logic + navigation |

## Compose state inside Decompose navigation

- `Children` (and experimental `ChildPanels`) wrap each child in `SaveableStateHolder` keyed by `child.key`: `rememberSaveable` survives per back-stack entry and is cleaned up on removal.
- **Child Slot / Pages / Items UIs do NOT do this automatically** — keep business state in the child component; key a `rememberSaveableStateHolder()` manually if per-child UI state must persist.
- Unsubmitted drafts can stay in `rememberSaveable` and be passed to the component on submit; autosaved/business drafts belong in the component.
- Adaptive layouts: `remember*`/`retain` are positional — moving composables between panes forgets state. Keep screen state in components; use stable positions or `MovableContent` for UI-local state.
- Name factory functions `rememberXxxState` / `retainXxx` and provide a non-composable constructor for tests.

## Pitfalls

- Two sources of truth (component `MutableValue` + `rememberSaveable`) drift — pick one owner.
- Wrong lifetime: `remember` loses input on rotation; `retain`/`InstanceKeeper`/ViewModel lose it on process death.
- Large objects in any saved-state API; leaks via retained Android/UI/component references; duplicate retention.
- Android-only APIs (`@Parcelize`, AndroidX ViewModel) in commonMain — use `@Serializable` + Decompose keepers for shared code.

## Verify

- [ ] Each state value has one owner and the shortest sufficient lifespan.
- [ ] Restorable input uses `rememberSaveable`/`rememberSerializable` or component `StateKeeper`.
- [ ] Retained objects hold no leak-prone references; saved payloads are small.
- [ ] UI restoration and component restoration each covered by tests.
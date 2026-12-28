# Child Slot Navigation

Sources: <https://arkivanov.github.io/Decompose/navigation/slot/overview/>, <https://arkivanov.github.io/Decompose/navigation/slot/navigation/>

Use for at most one optional child: dialog, sheet, overlay, temporary panel. The child exists only while active and is destroyed on dismiss. For a drawer that must be gesture-openable at any time, use a permanent `childContext` child instead (`child-components.md`).

## Steps

1. Create `SlotNavigation<Config>()` in the parent; initialize `childSlot(...)`; expose `Value<ChildSlot<*, Child>>`.
2. Show with `navigation.activate(Config(...))`; dismiss with `navigation.dismiss()` (child calls a parent-provided dismiss callback).
3. No dedicated composable — observe and render `slot.child?.instance` manually.

```kotlin
private val dialogNavigation = SlotNavigation<DialogConfig>()

override val dialog: Value<ChildSlot<*, DialogComponent>> =
    childSlot(
        source = dialogNavigation,
        serializer = DialogConfig.serializer(), // null disables state saving
        initialConfiguration = { null },
        key = "DialogSlot",
        handleBackButton = true, // back dismisses the active child
    ) { config, childContext ->
        DefaultDialogComponent(
            componentContext = childContext,
            message = config.message,
            onDismiss = { dialogNavigation.dismiss() },
        )
    }
```

```kotlin
@Composable
fun RootContent(component: RootComponent) {
    val dialogSlot by component.dialog.subscribeAsState()
    dialogSlot.child?.instance?.let { DialogContent(it) } // AlertDialog / ModalBottomSheet / overlay
}
```

## State and navigator

`ChildSlot(child: Child.Created? = null)`. Active child `RESUMED` (bounded by parent).

| Call | Behavior |
|---|---|
| `activate(config)` | Destroys current child, creates new; no-op if equal to current. |
| `dismiss(onComplete = { isSuccess -> ... })` | Destroys active child; `isSuccess` true if one existed. |
| `navigate { current -> new }` | Raw `Config?` transformer; `null` dismisses. |

## Pitfalls

- Child is destroyed on dismiss — keep data that must survive repeated activation in the parent or `InstanceKeeper`.
- `serializer = null` if the dialog should not be restored after recreation.
- Multiple slots in one parent need unique keys (`"DialogSlot"`, `"SheetSlot"`).
- Dialog child with its own back handling: watch callback priority (`back-button.md`).
- No automatic `SaveableStateHolder` for slot UI — see `compose-state-management.md`.

## Verify

- [ ] Dismiss path destroys the child; UI handles `child == null` via `subscribeAsState`.
- [ ] `serializer`/`initialConfiguration` match restoration needs; back has one owner.
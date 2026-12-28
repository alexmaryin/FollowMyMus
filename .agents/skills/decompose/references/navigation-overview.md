# Navigation Overview

Source: <https://arkivanov.github.io/Decompose/navigation/overview/>

## Steps

1. Pick the simplest model that fits:

   | Model | Shape | Use for | Notes |
   |---|---|---|---|
   | Child Stack | non-empty stack of unique configs | screens, back navigation | `navigation-stack.md` |
   | Child Slot | zero or one child | dialogs, sheets, optional panels | `navigation-slot.md` |
   | Child Pages | list + selected index | pagers, tabs | `navigation-pages.md` |
   | Child Panels | Main + optional Details/Extra | list-details, adaptive panes | **experimental**; `navigation-panels.md` |
   | Child Items | list + per-item lifecycle map | lazy lists/grids of children | **experimental**; `navigation-items.md` |
   | Generic | custom `NavState` + transformer | only when none fit | `navigation-generic.md` |

2. Define configs: immutable `@Serializable` data class/object (or custom serializer), correct equality, unique within the model, small (Bundle limits). Dependencies/callbacks go through factory closures, never configs.
3. Create the navigator (`StackNavigation`, `SlotNavigation`, `PagesNavigation`, `PanelsNavigation`, `ItemsNavigation`, `SimpleNavigation`) in the parent.
4. Initialize `childXxx(source, serializer, initial..., key, childFactory)`. `serializer = null` disables navigation state saving.
5. In `childFactory(config, childContext)` create the child with the **provided child context**; pass parent dependencies via closures. Factories must be pure — they also run when restoring after process death.
6. Navigate via the navigator on the **Main thread**. For shared child types expose a sealed `Child` hierarchy + `Value<Child...>`.

## Child lifecycle per model (canonical map)

| Model | Child lifecycle |
|---|---|
| Child Stack | active `RESUMED` (bounded by parent); back stack `CREATED` (alive, not destroyed); removed → destroyed |
| Child Slot | active `RESUMED`; dismissed → destroyed |
| Child Pages | selected `RESUMED`; neighbors `CREATED`; rest `DESTROYED`; custom via `pageStatus` |
| Child Panels | `SINGLE`: one resumed (Extra > Details > Main); `DUAL`: Main + Details/Extra; `TRIPLE`: all |
| Child Items | explicit `ActiveLifecycleState` map; configs absent from map destroyed |
| Generic | explicit `ChildNavState.Status` per child |

## Keys

All models register under `key` in the parent's `StateKeeper`/`InstanceKeeper`. Each kind has a distinct default key (`DefaultChildStack`, `DefaultChildSlot`, ...), so one default stack + one default slot won't collide — but two models of the same kind without explicit keys, or any two models with the same custom key, crash. Keys are unique per parent, not globally; nested models have their own namespace. Safest habit: explicit key on every model.

## Main-thread rule

Navigation is synchronous: child factories and lifecycle callbacks run on the calling thread. Recursive calls (e.g. `pop()` from a child's `onResume`) are queued until the current navigation finishes. Non-main-thread calls are reported via `onDecomposeError` (logged by default) — don't ignore those logs.

## Results when navigating back

Use `navigation.pop { isSuccess -> ... }` and read the new active child — the state `Value` is already updated when the callback runs. Snippet in `navigation-stack.md`. Alternatively pass a parent callback or shared flow.

## Pitfalls

- Duplicate config on `push` throws — use `pushNew` for clicks, `pushToFront`/`bringToFront` for reuse. `DecomposeSettings.duplicateConfigurationsEnabled` is a global opt-in (Stack/Pages/Generic only; Child Items never allows duplicates).
- Configs holding Context/lambdas/repositories break serialization and equality.
- Don't navigate before the `childXxx` property is initialized.

## Verify

- [ ] Simplest fitting model; configs immutable, serializable, unique, small.
- [ ] Explicit unique key per model; factories use the child context.
- [ ] Navigation on Main; saving (`serializer`) intentional.
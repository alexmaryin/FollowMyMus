---
name: decompose
description: Design, implement, review, or debug Kotlin Multiplatform apps using Decompose (targeting Decompose 3.7.0 / Essenty 2.7.1 in this repository). Use for component architecture, ComponentContext and root setup, Value state, child components, Lifecycle, StateKeeper, InstanceKeeper, BackHandler/predictive back, coroutine scoping, custom ComponentContext, JetpackComponentContext, Child Stack/Slot/Pages/Panels/Items/Generic navigation, Compose Multiplatform extensions, animations, and Compose state management/lifespans (remember, rememberSaveable, rememberSerializable, retain vs StateKeeper/InstanceKeeper/ViewModel). Trigger when the task mentions Decompose, ComponentContext, childStack, StackNavigation, ChildSlot, ChildPages, ChildPanels, ChildItems, Children, subscribeAsState, saving/restoring Compose UI state, or when upgrading/migrating outdated Decompose snippets and imports.
license: MIT
metadata:
  version: "1.1.0"
  target: "Decompose 3.7.0, Essenty 2.7.1, Compose Multiplatform 1.13.0"
---

# Decompose Skill

Router for Decompose work. Common rules are here; details live in `references`, copyable code in `samples/`.

## How to use

1. Find the task in the routing table; open **only** that reference file.
2. Follow its **Steps**, adapt its snippet or the listed sample from `samples`.
3. Before finishing, check imports and opt-ins against `references/version-and-imports.md`.
4. Compile/test the touched module. Do not stop at a code suggestion.

## Routing table

| Task / question | Read | Sample |
|---|---|---|
| New component, `ComponentContext`, root setup, `Value` state | `references/components.md` | `StateAndRetentionSample.kt` |
| Permanent child, `childContext` | `references/child-components.md` | inline in reference |
| Lifecycle callbacks and cleanup | `references/lifecycle.md` | `StateAndRetentionSample.kt` |
| Compose state: `remember` / `rememberSaveable` / `rememberSerializable` / `retain`, Bundle limits | `references/compose-state-management.md` | `ComposeUiStateSample.kt` |
| Survive rotation/process death (`StateKeeper`, `saveable`) | `references/state-preservation.md` | `StateAndRetentionSample.kt` |
| Retain objects/scopes across recreation (`InstanceKeeper`) | `references/instance-retaining.md` | `StateAndRetentionSample.kt`, `ScopesSample.kt` |
| Back handling, priorities, predictive back | `references/back-button.md` | `PredictiveBackSample.kt` |
| Coroutine scopes, subscription lifetimes | `references/scopes.md` | `ScopesSample.kt` |
| Custom typed component context | `references/custom-component-context.md` | `CustomContextSample.kt` |
| AndroidX Lifecycle/ViewModel/SavedState bridge | `references/jetpack-component-context.md` | `JetpackContextSample.kt` |
| Choose a navigation model / configs / keys | `references/navigation-overview.md` | `StackNavigationSample.kt` |
| Back stack screens | `references/navigation-stack.md` | `StackNavigationSample.kt` |
| Dialog/sheet/one optional child | `references/navigation-slot.md` | `SlotDialogSample.kt` |
| Pager pages | `references/navigation-pages.md` | `PagesSample.kt` |
| List-details / adaptive panels | `references/navigation-panels.md` | `PanelsSample.kt` |
| Lazy list/grid children | `references/navigation-items.md` | `ItemsSample.kt` |
| Custom navigation model | `references/navigation-generic.md` | `GenericNavigationSample.kt` |
| Compose UI, `Children`, animations, desktop lifecycle | `references/extensions-compose.md` | `ComposeExtensionsSample.kt`, `PredictiveBackSample.kt`, `DesktopRootSample.kt` |
| Wrong imports, opt-ins, deprecations | `references/version-and-imports.md` | all |

## Rules (always apply)

1. **Never pass a parent `ComponentContext` to a child.** Use navigation child factories or `parentContext.childContext(key = "UniqueKey")`.
2. **Root context: once per host, on the UI thread, outside Compose.** Android: `defaultComponentContext()` / `retainedComponent { ... }` in `onCreate`. Desktop: create before `application { ... }`.
3. **All navigation init and calls on the Main thread.** Navigation is synchronous; factories and lifecycle callbacks run on the caller thread.
4. **Configurations are small persistent arguments**: immutable `@Serializable` data class/object, unique by equality within the model. No dependencies, lambdas, or UI objects in configs — pass them via factory closures.
5. **Keys**: every navigation model registers under its `key` in the parent's keepers. Two models of the same kind with default keys, or any two models with the same custom key, crash. Give every model an explicit unique key.
6. **Pick state by lifetime**: observable UI state → `Value`/`MutableValue`; survive process death → `StateKeeper`/`saveable`; survive recreation only → `InstanceKeeper`/`retainedInstance`. Compose-local state: `remember` (ephemeral), `rememberSaveable`/`rememberSerializable` (restorable input/scroll), `retain` (same instance across recreation, UI plumbing only). One owner per state; saved data stays small (IDs/keys). Details: `references/compose-state-management.md`.
7. **Never retain leak-prone objects**: no Activity/Fragment/View/Context/ViewModel/Lifecycle/Decompose components in `retain`, `InstanceKeeper`, or ViewModel.
8. **Cleanup**: component `coroutineScope()` cancels on DESTROY only (not STOP — gate back-stack work with `repeatOnLifecycle`); retained objects clean up in `InstanceKeeper.Instance.onDestroy()`.
9. **Opt-ins are required, not suppressed globally**: `ExperimentalDecomposeApi`, `ExperimentalStateKeeperApi`, `ExperimentalSerializationApi`, `DelicateDecomposeApi`, `FaultyDecomposeApi`. Prefer `pushNew` over `push`.
10. **Use 3.7.0 package paths** — no `.jetbrains` segment in Compose extension imports. Verify in `references/version-and-imports.md`.
11. **Components never depend on UI.** Expose state + callbacks; Compose/SwiftUI observes.

## Workflow for a new feature

1. Draw the component tree: root, permanent children, navigated children.
2. Assign each state item a lifetime (rule 6) and each async job a scope.
3. Pick the navigation model (`references/navigation-overview.md`), read its reference.
4. Implement interfaces + `Default...` classes first; navigation calls stay in the parent.
5. Wire UI last: `subscribeAsState`, `Children`, `ChildPages`.
6. Verify imports/opt-ins, keys, thread rules, state restoration; run the narrowest compile/test task.

## This repository (project-specific)

- `../../../gradle/libs.versions.toml` pins **Decompose 3.7.0**, **Essenty 2.7.1**, **Compose Multiplatform 1.13.0**, **Kotlin 2.4.0**.
- `libs.bundles.decompose` = `decompose` + `extensions-compose` + `essenty:lifecycle-coroutines`. Used by `sharedUI` (commonMain) and `desktopApp`; `androidApp` uses `libs.decompose.core`.
- Optional modules (`extensions-compose-experimental`, `jetpack-component-context`, `lifecycle-reaktive`): add to `../../../gradle/libs.versions.toml` and only the module that needs them.
- Existing pattern to follow: `ComponentContext by componentContext`, `MutableValue` state, `coroutineScope(SupervisorJob() + Dispatchers.Main.immediate)`, `childStack` root navigation.
- `androidApp/.../MainActivity.kt` creates the root with `retainedComponent(key = "KtmOfficeRoot", handleBackButton = true)`. Keep that key stable; calling `retainedComponent` twice with the same key in one host crashes.
- Android auth gates: `Initializing` may re-emit after background/foreground (supabase-kt lifecycle); update state only, never navigate. Same-user `Authenticated` keeps the active screen and nested stack. See `references/state-preservation.md`.

```bash
# Narrow compile / test feedback (macOS/Linux)
./gradlew :sharedUI:compileKotlinJvm
./gradlew :sharedUI:jvmTest
```

After substantive component/navigation changes, update the matching `.agents/SPEC_*.md` via the `docs-live-update` subagent (per `../../../AGENTS.md`).

Samples are illustrative standalone files, not compiled by the project; `samples/README.md` maps each to its references and dependencies. Copy into the correct source set (`commonMain`, `androidMain`, `desktopMain`/`jvmMain`).
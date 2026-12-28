# Decompose samples

Standalone illustrative Kotlin files — **not compiled by the project**. Copy the relevant parts into the correct source set and adapt package names/DI. Artifact coordinates: `references/version-and-imports.md`; repo wiring: `SKILL.md`.

| Sample | Demonstrates | References | Requires |
|---|---|---|---|
| `StateAndRetentionSample.kt` | `MutableValue`, `saveable`/StateKeeper, `InstanceKeeper`, lifecycle hooks, `subscribeAsState` | components, lifecycle, state-preservation, instance-retaining | decompose, extensions-compose, Compose, serialization |
| `ScopesSample.kt` | `coroutineScope`, `repeatOnLifecycle` gating, retained scope + cancellation | scopes, lifecycle, instance-retaining | decompose, lifecycle-coroutines |
| `StackNavigationSample.kt` | `childStack`, `pushNew`/`pop`, result in pop callback, `Children` + fade | components, navigation-stack, extensions-compose | decompose, extensions-compose, Compose, serialization |
| `SlotDialogSample.kt` | Child Slot dialog, activate/dismiss, manual slot rendering | navigation-slot, extensions-compose | decompose, extensions-compose, Compose, serialization |
| `PagesSample.kt` | `PagesNavigation`, `select`, Compose `ChildPages` pager | navigation-pages, extensions-compose | decompose, extensions-compose, Compose, serialization |
| `PanelsSample.kt` | Child Panels list-details, adaptive mode via `BoxWithConstraints`, `ChildPanels` UI | navigation-panels, extensions-compose | + extensions-compose-experimental |
| `ItemsSample.kt` | Child Items in `LazyColumn`, lazy lookup, `ChildItemsLifecycleController` | navigation-items, extensions-compose | decompose, extensions-compose, Compose, serialization |
| `GenericNavigationSample.kt` | Custom `NavState`, `SimpleNavigation`, `children`, back transformer | navigation-generic | decompose, extensions-compose, Compose, serialization |
| `ComposeExtensionsSample.kt` | `subscribeAsState`, per-child `stackAnimation`, default animation provider | extensions-compose | decompose, extensions-compose, Compose |
| `ComposeUiStateSample.kt` | `rememberSaveable` draft, custom `Saver`, `rememberSerializable`, scroll state, `retain` plumbing | compose-state-management, state-preservation | decompose, extensions-compose, Compose 1.13.0, serialization |
| `DesktopRootSample.kt` | Root on UI thread, `LifecycleController`, `DefaultComponentContext(lifecycle)` | extensions-compose, lifecycle, components | extensions-compose, Compose Desktop (JVM source set) |
| `PredictiveBackSample.kt` | `predictiveBackAnimation`, `BackHandlerOwner`, overlay, desktop Escape helper | back-button, extensions-compose | decompose, extensions-compose, Compose |
| `CustomContextSample.kt` | Custom `GenericComponentContext` + factory propagated to navigation children | custom-component-context, navigation-overview | decompose, serialization |
| `JetpackContextSample.kt` | `asJetpackComponentContext`, `viewModel {}`, `SavedStateHandle` | jetpack-component-context, components | + jetpack-component-context, AndroidX (androidMain) |

## Notes

- Optional modules (`extensions-compose-experimental`, `jetpack-component-context`) must be added to the consuming module explicitly.
- File-level opt-ins use fully qualified annotation names to stay copy-paste friendly.
- Helper names (`RootComponent`, `RootContent`, `Logger`, ...) repeat across samples intentionally — keep packages unique when copying several into one module.
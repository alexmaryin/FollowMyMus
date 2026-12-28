# Child Panels Navigation (experimental)

Sources: <https://arkivanov.github.io/Decompose/navigation/panels/overview/>, <https://arkivanov.github.io/Decompose/navigation/panels/navigation/>

Use for adaptive list-details / multi-pane layouts: Main (required) + optional Details + optional Extra.

**Opt-ins**: `@OptIn(ExperimentalDecomposeApi::class)`; the 2-panel overload (`Nothing` Extra) also needs `@OptIn(ExperimentalSerializationApi::class)`. Compose UI requires `extensions-compose-experimental`.

## Steps

1. Decide 2-panel (Main + Details) or 3-panel (+ Extra).
2. Create `PanelsNavigation<MainConfig, DetailsConfig, ExtraConfig>()` (`Nothing` for absent Extra).
3. Initialize `childPanels(...)`: serializers as `Pair` (2-panel) / `Triple` (3-panel) or `null`; `initialPanels = { Panels(main = ...) }`; unique `key`; factories.
4. Navigate with `activateDetails` / `dismissDetails` / `activateExtra` / `dismissExtra` / `activateMain` / `pop` / `setMode`.
5. Drive `ChildPanelsMode` from available width; `setMode` changes lifecycles without recreating surviving children.
6. Compose: experimental `ChildPanels(...)` or render `panels.main/details/extra` manually.

```kotlin
@OptIn(ExperimentalDecomposeApi::class, ExperimentalSerializationApi::class)
class DefaultPanelsComponent(
    componentContext: ComponentContext,
) : PanelsComponent, ComponentContext by componentContext {

    private val nav = PanelsNavigation<Unit, DetailsConfig, Nothing>()

    override val panels: Value<ChildPanels<*, MainComponent, *, DetailsComponent, Nothing, Nothing>> =
        childPanels(
            source = nav,
            serializers = Unit.serializer() to DetailsConfig.serializer(), // null disables saving
            initialPanels = { Panels(main = Unit) },
            key = "ListDetailsPanels",
            handleBackButton = true, // effective in SINGLE mode only
            mainFactory = { _, childContext ->
                DefaultMainComponent(
                    componentContext = childContext,
                    onItemSelected = { id -> nav.activateDetails(DetailsConfig(itemId = id)) },
                )
            },
            detailsFactory = { config, childContext ->
                DefaultDetailsComponent(
                    componentContext = childContext,
                    itemId = config.itemId,
                    onFinished = { nav.dismissDetails() },
                )
            },
        )

    override fun setMode(mode: ChildPanelsMode) = nav.setMode(mode)

    @Serializable
    private data class DetailsConfig(val itemId: Long)
}
```

3-panel: `Triple(...)` serializers + `extraFactory`; `Panels(main, details, extra, mode)`.

## Modes and lifecycle

| Mode | Resumed | Others instantiated |
|---|---|---|
| `SINGLE` | Extra if present, else Details, else Main | `CREATED` (Main stays alive, not destroyed) |
| `DUAL` | Main always; Extra if present else Details | Details `CREATED` if Extra exists |
| `TRIPLE` | all existing panels | — |

`handleBackButton = true` works only in `SINGLE`.

## Navigator functions

| Call | Behavior |
|---|---|
| `navigate(main, details, extra)` / `navigate(details, extra)` / `navigate(extra)` | Set configs at each level. |
| `activateMain/Details/Extra(config)` | Replaces that panel; destroys the old one. |
| `dismissDetails()` / `dismissExtra()` | Destroys that panel if present. |
| `pop()` | Dismisses Extra, else Details, else no-op. Never dismisses Main. |
| `setMode(mode)` | Updates mode + lifecycles without destroying panels. |

## Compose

```kotlin
@OptIn(ExperimentalDecomposeApi::class)
@Composable
fun PanelsContent(component: PanelsComponent) {
    BoxWithConstraints {
        val mode = if (maxWidth >= 840.dp) ChildPanelsMode.DUAL else ChildPanelsMode.SINGLE
        DisposableEffect(mode) { component.setMode(mode); onDispose {} }

        ChildPanels(
            panels = component.panels,
            mainChild = { MainContent(it.instance) },
            detailsChild = { DetailsContent(it.instance) },
            // optional: extraChild, animators = ChildPanelsAnimators(...),
            // layout (default HorizontalChildPanelsLayout), placeholders,
            // predictiveBackParams = { ... } (SINGLE mode only)
        )
    }
}
```

Full sample: `samples/PanelsSample.kt`.

## Pitfalls

- `pop()` never dismisses Main; Main must always exist.
- Don't forget the `ExperimentalSerializationApi` opt-in on the 2-panel overload.
- Multiple `childPanels` in one parent need unique keys.

## Verify

- [ ] Both opt-ins present; serializers match panel count or deliberately `null`.
- [ ] Mode driven by width; back handling expected only in `SINGLE`.
- [ ] Compose uses the experimental module + imports.
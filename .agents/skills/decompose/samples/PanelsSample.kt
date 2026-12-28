// Sample: experimental Child Panels list-details navigation.
// Target: commonMain for logic; Compose UI requires `extensions-compose-experimental`.
// Uses a file-level opt-in for ExperimentalDecomposeApi / ExperimentalSerializationApi (2-panel overload).

@file:OptIn(
    com.arkivanov.decompose.ExperimentalDecomposeApi::class,
    kotlinx.serialization.ExperimentalSerializationApi::class,
)

package samples.decompose.panels

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.experimental.panels.ChildPanels
import com.arkivanov.decompose.router.panels.ChildPanels as ChildPanelsState
import com.arkivanov.decompose.router.panels.ChildPanelsMode
import com.arkivanov.decompose.router.panels.Panels
import com.arkivanov.decompose.router.panels.PanelsNavigation
import com.arkivanov.decompose.router.panels.activateDetails
import com.arkivanov.decompose.router.panels.childPanels
import com.arkivanov.decompose.router.panels.dismissDetails
import com.arkivanov.decompose.router.panels.setMode
import com.arkivanov.decompose.value.Value
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer

interface MainComponent {
    fun onItemClicked(id: Long)
}

class DefaultMainComponent(
    componentContext: ComponentContext,
    private val onItemSelected: (Long) -> Unit,
) : MainComponent, ComponentContext by componentContext {

    override fun onItemClicked(id: Long) = onItemSelected(id)
}

interface DetailsComponent {
    val itemId: Long

    fun onCloseClicked()
}

class DefaultDetailsComponent(
    componentContext: ComponentContext,
    override val itemId: Long,
    private val onFinished: () -> Unit,
) : DetailsComponent, ComponentContext by componentContext {

    override fun onCloseClicked() = onFinished()
}

interface PanelsComponent {
    val panels: Value<ChildPanelsState<*, MainComponent, *, DetailsComponent, Nothing, Nothing>>

    fun selectItem(id: Long)

    fun setMode(mode: ChildPanelsMode)
}

class DefaultPanelsComponent(
    componentContext: ComponentContext,
) : PanelsComponent, ComponentContext by componentContext {

    private val navigation = PanelsNavigation<Unit, DetailsConfig, Nothing>()

    private val _panels: Value<ChildPanelsState<*, MainComponent, *, DetailsComponent, Nothing, Nothing>> =
        childPanels(
            source = navigation,
            serializers = Unit.serializer() to DetailsConfig.serializer(), // null disables saving
            initialPanels = { Panels(main = Unit) },
            key = "ListDetailsPanels",
            handleBackButton = true, // effective in SINGLE mode only
            mainFactory = { _, childContext ->
                DefaultMainComponent(
                    componentContext = childContext,
                    onItemSelected = ::selectItem,
                )
            },
            detailsFactory = { config, childContext ->
                DefaultDetailsComponent(
                    componentContext = childContext,
                    itemId = config.itemId,
                    onFinished = { navigation.dismissDetails() },
                )
            },
        )
    override val panels: Value<ChildPanelsState<*, MainComponent, *, DetailsComponent, Nothing, Nothing>> =
        _panels

    override fun selectItem(id: Long) {
        navigation.activateDetails(DetailsConfig(itemId = id))
    }

    override fun setMode(mode: ChildPanelsMode) {
        navigation.setMode(mode)
    }

    @Serializable
    private data class DetailsConfig(val itemId: Long)
}

// Experimental Compose extension; add extensions-compose-experimental and keep the opt-in.
@Composable
fun PanelsContent(component: PanelsComponent) {
    BoxWithConstraints {
        // Adaptive mode: list-details on wide layouts, single-pane stack on narrow.
        val mode = if (maxWidth >= 840.dp) ChildPanelsMode.DUAL else ChildPanelsMode.SINGLE
        DisposableEffect(mode) {
            component.setMode(mode)
            onDispose {}
        }

        ChildPanels(
            panels = component.panels,
            mainChild = { MainContent(it.instance) },
            detailsChild = { DetailsContent(it.instance) },
        )
    }
}

@Composable
private fun MainContent(component: MainComponent) {
    Column {
        Text("Main panel")
        Button(onClick = { component.onItemClicked(1L) }) {
            Text("Open details #1")
        }
        Button(onClick = { component.onItemClicked(2L) }) {
            Text("Open details #2")
        }
    }
}

@Composable
private fun DetailsContent(component: DetailsComponent) {
    Column {
        Text("Details for item ${component.itemId}")
        Button(onClick = component::onCloseClicked) {
            Text("Close details")
        }
    }
}

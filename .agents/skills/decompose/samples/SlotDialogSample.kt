// Sample: Child Slot for a dialog and manual Compose rendering.
// Target: commonMain. Requires: decompose, extensions-compose, kotlinx-serialization.

package samples.decompose.slot

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.router.slot.ChildSlot
import com.arkivanov.decompose.router.slot.SlotNavigation
import com.arkivanov.decompose.router.slot.activate
import com.arkivanov.decompose.router.slot.childSlot
import com.arkivanov.decompose.router.slot.dismiss
import com.arkivanov.decompose.value.Value
import kotlinx.serialization.Serializable

interface DialogComponent {
    val message: String

    fun onDismissClicked()
}

class DefaultDialogComponent(
    componentContext: ComponentContext,
    override val message: String,
    private val onDismiss: () -> Unit,
) : DialogComponent, ComponentContext by componentContext {

    override fun onDismissClicked() = onDismiss()
}

interface RootComponent {
    val dialog: Value<ChildSlot<*, DialogComponent>>

    fun onShowMessageClicked()
}

class DefaultRootComponent(
    componentContext: ComponentContext,
) : RootComponent, ComponentContext by componentContext {

    private val dialogNavigation = SlotNavigation<DialogConfig>()

    override val dialog: Value<ChildSlot<*, DialogComponent>> = childSlot(
        source = dialogNavigation,
        serializer = DialogConfig.serializer(), // null disables state saving
        initialConfiguration = { null },
        key = "DialogSlot",
        handleBackButton = true,
    ) { config, childContext ->
        DefaultDialogComponent(
            componentContext = childContext,
            message = config.message,
            onDismiss = { dialogNavigation.dismiss() },
        )
    }

    override fun onShowMessageClicked() {
        dialogNavigation.activate(DialogConfig(message = "Hello from Child Slot"))
    }

    @Serializable
    private data class DialogConfig(val message: String)
}

@Composable
fun RootContent(component: RootComponent) {
    Button(onClick = component::onShowMessageClicked) {
        Text("Show dialog")
    }

    val dialogSlot by component.dialog.subscribeAsState()
    dialogSlot.child?.instance?.let { dialogComponent ->
        DialogContent(dialogComponent)
    }
}

@Composable
private fun DialogContent(component: DialogComponent) {
    AlertDialog(
        onDismissRequest = component::onDismissClicked,
        title = { Text("Child Slot dialog") },
        text = { Text(component.message) },
        confirmButton = {
            TextButton(onClick = component::onDismissClicked) {
                Text("OK")
            }
        },
    )
}

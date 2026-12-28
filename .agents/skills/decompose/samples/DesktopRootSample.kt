// Sample: Desktop root lifecycle with Compose Desktop LifecycleController.
// Target: Desktop/JVM source set only. Requires: extensions-compose, Compose Desktop.

package samples.decompose.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.extensions.compose.lifecycle.LifecycleController
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import javax.swing.SwingUtilities

class DesktopRootComponent(
    componentContext: ComponentContext,
) : ComponentContext by componentContext

fun main() {
    val lifecycle = LifecycleRegistry()

    // Create the root on the UI thread BEFORE starting Compose.
    lateinit var root: DesktopRootComponent
    SwingUtilities.invokeAndWait {
        root = DesktopRootComponent(
            componentContext = DefaultComponentContext(lifecycle = lifecycle),
        )
    }

    application {
        val windowState = rememberWindowState()

        // Drives lifecycle from window minimize state and destroys on leaving composition.
        // To also track focus, pass windowInfo = LocalWindowInfo.current inside Window { ... }.
        LifecycleController(lifecycleRegistry = lifecycle, windowState = windowState)

        Window(
            onCloseRequest = ::exitApplication,
            state = windowState,
            title = "Decompose Desktop sample",
        ) {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DesktopRootContent(root)
                }
            }
        }
    }
}

@Composable
private fun DesktopRootContent(component: DesktopRootComponent) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Root lifecycle is controlled by LifecycleController")
    }
}

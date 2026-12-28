// Sample: JetpackComponentContext (Android-only integration).
// Target: androidMain / Android host module.
// Requires `com.arkivanov.decompose:jetpack-component-context` in addition to the core dependency.

@file:OptIn(com.arkivanov.decompose.ExperimentalDecomposeApi::class)

package samples.decompose.jetpackcontext

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.getMutableStateFlow
import com.arkivanov.decompose.defaultComponentContext
import com.arkivanov.decompose.jetpackcomponentcontext.JetpackComponentContext
import com.arkivanov.decompose.jetpackcomponentcontext.asJetpackComponentContext
import com.arkivanov.decompose.jetpackcomponentcontext.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

interface RootComponent {
    val count: StateFlow<Int>

    fun onIncrementClicked()
}

class DefaultRootComponent(
    componentContext: JetpackComponentContext,
) : RootComponent, JetpackComponentContext by componentContext {

    // ViewModel created in this component's ViewModelStore and retained over recreation.
    private val viewModel: RootViewModel = viewModel {
        RootViewModel(savedStateHandle = createSavedStateHandle())
    }

    override val count: StateFlow<Int> = viewModel.state

    override fun onIncrementClicked() {
        viewModel.increment()
    }
}

class RootViewModel(
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val state: MutableStateFlow<Int> = savedStateHandle.getMutableStateFlow(
        key = "count",
        initialValue = 0,
    )

    fun increment() {
        state.update { it + 1 }
    }
}

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Convert the platform Decompose root context to JetpackComponentContext.
        val root = DefaultRootComponent(
            componentContext = defaultComponentContext().asJetpackComponentContext(),
        )

        setContent {
            RootContent(component = root)
        }
    }
}

@Composable
fun RootContent(component: RootComponent) {
    val count by component.count.collectAsStateWithLifecycle()

    Button(onClick = component::onIncrementClicked) {
        Text("Count: $count")
    }
}

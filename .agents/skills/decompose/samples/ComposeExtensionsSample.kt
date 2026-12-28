// Sample: Compose extensions — subscribeAsState, stack animations, custom per-child animation,
// default animation provider. Target: commonMain. Requires: decompose, extensions-compose.

package samples.decompose.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.LocalStackAnimationProvider
import com.arkivanov.decompose.extensions.compose.stack.animation.StackAnimation
import com.arkivanov.decompose.extensions.compose.stack.animation.StackAnimationProvider
import com.arkivanov.decompose.extensions.compose.stack.animation.fade
import com.arkivanov.decompose.extensions.compose.stack.animation.plus
import com.arkivanov.decompose.extensions.compose.stack.animation.scale
import com.arkivanov.decompose.extensions.compose.stack.animation.slide
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import com.arkivanov.decompose.value.update

// 1) Value -> Compose State

interface ProfileComponent {
    val state: Value<State>

    fun onRefreshClicked()

    data class State(
        val name: String = "Ada",
        val revisions: Int = 0,
    )
}

class DefaultProfileComponent(
    componentContext: ComponentContext,
) : ProfileComponent, ComponentContext by componentContext {

    private val _state = MutableValue(ProfileComponent.State())
    override val state: Value<ProfileComponent.State> = _state

    override fun onRefreshClicked() {
        _state.update { state -> state.copy(revisions = state.revisions + 1) }
    }
}

@Composable
fun ProfileContent(component: ProfileComponent) {
    val state by component.state.subscribeAsState()

    Column {
        Text("${state.name} — revisions: ${state.revisions}")
        Button(onClick = component::onRefreshClicked) {
            Text("Refresh")
        }
    }
}

// 2) Stable Children with animations and per-child animation selection

sealed interface DemoChild {
    data object First : DemoChild
    data object Second : DemoChild
}

@Composable
fun DemoStackContent(
    stack: Value<ChildStack<*, DemoChild>>,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
) {
    Children(
        stack = stack,
        modifier = modifier,
        animation = stackAnimation { child ->
            when (child.instance) {
                DemoChild.First -> fade() + scale()
                DemoChild.Second -> fade() + slide()
            }
        },
    ) { child ->
        when (child.instance) {
            DemoChild.First -> Text("First screen")
            DemoChild.Second -> Text("Second screen")
        }
    }
}

// 3) Default animation for every Children without explicit animation

private object DefaultAnimationProvider : StackAnimationProvider {
    override fun <C : Any, T : Any> provide(): StackAnimation<C, T> =
        stackAnimation(slide() + scale())
}

@Composable
fun AppWithDefaultStackAnimation(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalStackAnimationProvider provides DefaultAnimationProvider,
        content = content,
    )
}

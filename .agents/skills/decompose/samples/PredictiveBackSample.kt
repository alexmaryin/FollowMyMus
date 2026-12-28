// Sample: predictive back with stable Children + predictiveBackAnimation, overlay, and desktop key.
// Target: commonMain for stack/UI; overlay for non-Android Compose targets; key helper for desktop/JVM.
// Requires: decompose, extensions-compose, and @OptIn(ExperimentalDecomposeApi::class).

package samples.decompose.predictiveback

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.fade
import com.arkivanov.decompose.extensions.compose.stack.animation.plus
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.PredictiveBackGestureOverlay
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.predictiveBackAnimation
import com.arkivanov.decompose.extensions.compose.stack.animation.scale
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.backhandler.BackHandlerOwner
import kotlinx.serialization.Serializable

data class ScreenComponent(val title: String)

interface PredictiveBackRoot : BackHandlerOwner {
    val stack: Value<ChildStack<*, ScreenComponent>>

    fun onOpenDetailsClicked()

    fun onBackClicked()
}

class DefaultPredictiveBackRoot(
    componentContext: ComponentContext,
) : PredictiveBackRoot, ComponentContext by componentContext {

    private val navigation = StackNavigation<Config>()

    override val stack: Value<ChildStack<*, ScreenComponent>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.List,
        key = "PredictiveBackStack",
        // predictiveBackAnimation calls onBack when the gesture completes;
        // avoid also enabling automatic pop on the same stack.
        // With handleBackButton = false, back is wired only while PredictiveBackContent is composed.
        handleBackButton = false,
    ) { config, _ ->
        ScreenComponent(title = config.title)
    }

    override fun onOpenDetailsClicked() {
        navigation.pushNew(Config.Details)
    }

    override fun onBackClicked() {
        navigation.pop()
    }

    @Serializable
    private sealed interface Config {
        val title: String

        @Serializable
        data object List : Config {
            override val title: String = "List"
        }

        @Serializable
        data object Details : Config {
            override val title: String = "Details"
        }
    }
}

@OptIn(ExperimentalDecomposeApi::class)
@Composable
fun PredictiveBackContent(component: PredictiveBackRoot) {
    Children(
        stack = component.stack,
        animation = predictiveBackAnimation(
            backHandler = component.backHandler,
            fallbackAnimation = stackAnimation(fade() + scale()),
            onBack = component::onBackClicked,
        ),
    ) { child ->
        Column {
            Text(child.instance.title)
            Button(onClick = component::onOpenDetailsClicked) {
                Text("Open details")
            }
        }
    }
}

// Use on iOS/other non-Android targets where Compose has no system back gesture.
// Create ONE BackDispatcher, pass it to the root DefaultComponentContext(backHandler = dispatcher),
// and pass the same dispatcher here.
@OptIn(ExperimentalDecomposeApi::class)
@Composable
fun PredictiveBackOverlayHost(
    backDispatcher: BackDispatcher,
    content: @Composable () -> Unit,
) {
    PredictiveBackGestureOverlay(
        backDispatcher = backDispatcher,
        backIcon = null, // or { progress, _ -> PredictiveBackGestureIcon(imageVector = ..., progress = progress) }
        modifier = Modifier.fillMaxSize(),
    ) {
        content()
    }
}

// Desktop/JVM: forward Escape (or another key) to the same BackDispatcher passed to the root context.
fun handleDesktopBackKey(event: KeyEvent, backDispatcher: BackDispatcher): Boolean =
    if ((event.key == Key.Escape) && (event.type == KeyEventType.KeyDown)) {
        backDispatcher.back()
    } else {
        false
    }

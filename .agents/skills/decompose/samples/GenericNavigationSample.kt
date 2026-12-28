// Sample: custom Generic Navigation — a stack that can be empty.
// Target: commonMain. Requires: decompose, extensions-compose, kotlinx-serialization.

package samples.decompose.generic

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.Child
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.router.children.ChildNavState
import com.arkivanov.decompose.router.children.NavState
import com.arkivanov.decompose.router.children.NavigationSource
import com.arkivanov.decompose.router.children.SimpleChildNavState
import com.arkivanov.decompose.router.children.SimpleNavigation
import com.arkivanov.decompose.router.children.children
import com.arkivanov.decompose.value.Value
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

typealias StackEvent<C> = (List<C>) -> List<C>

data class StackState<out C : Any, out T : Any>(
    val items: List<Child.Created<C, T>>,
)

@Serializable
private data class EmptyableStackNavState<out C : Any>(
    val items: List<C> = emptyList(),
) : NavState<C> {

    @Transient
    override val children: List<ChildNavState<C>> =
        items.mapIndexed { index, config ->
            SimpleChildNavState(
                configuration = config,
                status = if (index == items.lastIndex) {
                    ChildNavState.Status.RESUMED
                } else {
                    ChildNavState.Status.CREATED
                },
            )
        }
}

fun <C : Any, T : Any> ComponentContext.emptyableStack(
    source: NavigationSource<StackEvent<C>>,
    serializer: KSerializer<C>,
    initialState: () -> List<C> = ::emptyList,
    key: String = "EmptyableStack",
    childFactory: (C, ComponentContext) -> T,
): Value<StackState<C, T>> =
    children(
        source = source,
        stateSerializer = EmptyableStackNavState.serializer(serializer),
        initialState = { EmptyableStackNavState(initialState()) },
        key = key,
        navTransformer = { state, event -> EmptyableStackNavState(event(state.items)) },
        stateMapper = { _, children ->
            StackState(children.filterIsInstance<Child.Created<C, T>>())
        },
        backTransformer = { state ->
            state.items.takeIf(List<*>::isNotEmpty)?.let { items ->
                { EmptyableStackNavState(items.dropLast(1)) }
            }
        },
        childFactory = childFactory,
    )

interface PageComponent {
    val title: String
}

class DefaultPageComponent(
    componentContext: ComponentContext,
    override val title: String,
) : PageComponent, ComponentContext by componentContext

interface GalleryComponent {
    val stack: Value<StackState<*, PageComponent>>

    fun onPushClicked()

    fun onPopClicked()
}

class DefaultGalleryComponent(
    componentContext: ComponentContext,
) : GalleryComponent, ComponentContext by componentContext {

    private val navigation = SimpleNavigation<StackEvent<PageConfig>>()

    override val stack: Value<StackState<*, PageComponent>> = emptyableStack(
        source = navigation,
        serializer = PageConfig.serializer(),
        key = "GalleryEmptyableStack",
    ) { config, childContext ->
        DefaultPageComponent(
            componentContext = childContext,
            title = config.title,
        )
    }

    override fun onPushClicked() {
        // Derive the next title from the current list so it stays correct after restoration.
        navigation.navigate { items ->
            items + PageConfig("Photo ${items.size + 1}")
        }
    }

    override fun onPopClicked() {
        navigation.navigate { items -> items.dropLast(1) }
    }

    @Serializable
    private data class PageConfig(val title: String)
}

@Composable
fun GalleryContent(component: GalleryComponent) {
    val stack by component.stack.subscribeAsState()
    val active = stack.items.lastOrNull()?.instance

    Column {
        Text(active?.title ?: "Stack is empty")
        Button(onClick = component::onPushClicked) {
            Text("Push photo")
        }
        Button(onClick = component::onPopClicked) {
            Text("Pop")
        }
    }
}

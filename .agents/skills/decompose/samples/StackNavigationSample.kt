// Sample: Child Stack navigation, result delivery via pop callback, and Compose Children.
// Target: commonMain. Requires: decompose, extensions-compose, kotlinx-serialization.

package samples.decompose.stack

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.fade
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import com.arkivanov.decompose.value.update
import kotlinx.serialization.Serializable

interface CatalogComponent {
    val items: Value<List<String>>

    fun onItemClicked(item: String)

    fun onItemDeleted(item: String)
}

class DefaultCatalogComponent(
    componentContext: ComponentContext,
    private val onItemSelected: (String) -> Unit,
) : CatalogComponent, ComponentContext by componentContext {

    private val _items = MutableValue(listOf("Alpha", "Beta", "Gamma"))
    override val items: Value<List<String>> = _items

    override fun onItemClicked(item: String) {
        onItemSelected(item)
    }

    override fun onItemDeleted(item: String) {
        _items.update { items -> items - item }
    }
}

interface DetailsComponent {
    val item: String

    fun onBackClicked()

    fun onDeleteClicked()
}

class DefaultDetailsComponent(
    componentContext: ComponentContext,
    override val item: String,
    private val onBack: () -> Unit,
    private val onDelete: () -> Unit,
) : DetailsComponent, ComponentContext by componentContext {

    override fun onBackClicked() = onBack()

    override fun onDeleteClicked() = onDelete()
}

interface RootComponent {
    val stack: Value<ChildStack<*, Child>>

    sealed interface Child {
        data class Catalog(val component: CatalogComponent) : Child
        data class Details(val component: DetailsComponent) : Child
    }
}

class DefaultRootComponent(
    componentContext: ComponentContext,
) : RootComponent, ComponentContext by componentContext {

    private val navigation = StackNavigation<Config>()

    // Keep a typed reference so callbacks can read the updated active child.
    private val _stack: Value<ChildStack<*, RootComponent.Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(), // null disables navigation state saving
        initialConfiguration = Config.Catalog,
        key = "RootStack",
        handleBackButton = true,
        childFactory = ::createChild,
    )
    override val stack: Value<ChildStack<*, RootComponent.Child>> = _stack

    private fun createChild(
        config: Config,
        childContext: ComponentContext,
    ): RootComponent.Child = when (config) {
        Config.Catalog -> RootComponent.Child.Catalog(
            DefaultCatalogComponent(
                componentContext = childContext,
                onItemSelected = { item ->
                    // pushNew avoids duplicate push on fast double click.
                    navigation.pushNew(Config.Details(item))
                },
            ),
        )

        is Config.Details -> RootComponent.Child.Details(
            DefaultDetailsComponent(
                componentContext = childContext,
                item = config.item,
                onBack = { navigation.pop() },
                onDelete = {
                    // The new stack is already published when pop's callback runs.
                    navigation.pop { isSuccess ->
                        if (isSuccess) {
                            val catalog =
                                (_stack.value.active.instance as? RootComponent.Child.Catalog)?.component
                            catalog?.onItemDeleted(config.item)
                        }
                    }
                },
            ),
        )
    }

    @Serializable
    private sealed interface Config {
        @Serializable
        data object Catalog : Config

        @Serializable
        data class Details(val item: String) : Config
    }
}

@Composable
fun RootContent(component: RootComponent) {
    Children(
        stack = component.stack,
        animation = stackAnimation(fade()),
    ) { child ->
        when (val instance = child.instance) {
            is RootComponent.Child.Catalog -> CatalogContent(instance.component)
            is RootComponent.Child.Details -> DetailsContent(instance.component)
        }
    }
}

@Composable
private fun CatalogContent(component: CatalogComponent) {
    val items by component.items.subscribeAsState()

    Column {
        items.forEach { item ->
            Button(onClick = { component.onItemClicked(item) }) {
                Text(item)
            }
        }
    }
}

@Composable
private fun DetailsContent(component: DetailsComponent) {
    Column {
        Text("Details: ${component.item}")
        Button(onClick = component::onDeleteClicked) {
            Text("Delete and return result")
        }
        Button(onClick = component::onBackClicked) {
            Text("Back")
        }
    }
}

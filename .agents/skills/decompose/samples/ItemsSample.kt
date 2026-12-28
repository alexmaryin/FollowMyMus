// Sample: experimental Child Items navigation in a lazy list + lifecycle controller.
// Target: commonMain. Requires: decompose, extensions-compose, kotlinx-serialization.

@file:OptIn(com.arkivanov.decompose.ExperimentalDecomposeApi::class)

package samples.decompose.items

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.lazyitems.ChildItemsLifecycleController
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.router.items.Items
import com.arkivanov.decompose.router.items.ItemsNavigation
import com.arkivanov.decompose.router.items.LazyChildItems
import com.arkivanov.decompose.router.items.childItems
import com.arkivanov.decompose.router.items.setItems
import kotlinx.serialization.Serializable

@Serializable
data class ItemConfig(
    val id: Int,
    val title: String,
)

interface ItemComponent {
    val title: String
}

class DefaultItemComponent(
    componentContext: ComponentContext,
    config: ItemConfig,
) : ItemComponent, ComponentContext by componentContext {
    override val title: String = config.title
}

interface ItemsComponent {
    val items: LazyChildItems<ItemConfig, ItemComponent>

    fun addItem()
}

class DefaultItemsComponent(
    componentContext: ComponentContext,
) : ItemsComponent, ComponentContext by componentContext {

    private val navigation = ItemsNavigation<ItemConfig>()

    override val items: LazyChildItems<ItemConfig, ItemComponent> = childItems(
        source = navigation,
        serializer = ItemConfig.serializer(), // for very large lists prefer transientNavStateSaver()
        initialItems = {
            Items(
                items = List(30) { index -> ItemConfig(id = index, title = "Item $index") },
                // activeItems is filled lazily by ItemContent and the lifecycle controller.
            )
        },
        key = "LazyItems",
    ) { config, childContext ->
        DefaultItemComponent(
            componentContext = childContext,
            config = config,
        )
    }

    override fun addItem() {
        // Derive the next ID from the current list so it stays correct after restoration.
        navigation.setItems { current ->
            val nextId = (current.maxOfOrNull(ItemConfig::id) ?: -1) + 1
            current + ItemConfig(id = nextId, title = "Item $nextId")
        }
    }
}

@Composable
fun ItemsContent(component: ItemsComponent) {
    val childItems by component.items.subscribeAsState()
    val listState = rememberLazyListState()

    LazyColumn(state = listState) {
        items(
            items = childItems.items,
            key = { config -> config.id },
        ) { config ->
            // Lazily creates/accesses the child component for the visible config on Main.
            Text(component.items[config].title)
        }
    }

    ChildItemsLifecycleController(
        items = component.items,
        lazyListState = listState,
        itemIndexConverter = { index -> index }, // adjust if there are headers/ads
        forwardPreloadCount = 2,
        backwardPreloadCount = 2,
    )
}

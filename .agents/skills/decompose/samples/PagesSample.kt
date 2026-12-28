// Sample: Child Pages navigation + Compose ChildPages pager.
// Target: commonMain. Requires: decompose, extensions-compose, kotlinx-serialization.

package samples.decompose.pages

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.pages.ChildPages
import com.arkivanov.decompose.extensions.compose.pages.PagesScrollAnimation
import com.arkivanov.decompose.router.pages.ChildPages as ChildPagesState
import com.arkivanov.decompose.router.pages.Pages
import com.arkivanov.decompose.router.pages.PagesNavigation
import com.arkivanov.decompose.router.pages.childPages
import com.arkivanov.decompose.router.pages.select
import com.arkivanov.decompose.value.Value
import kotlinx.serialization.Serializable

interface PageComponent {
    val title: String
}

class DefaultPageComponent(
    componentContext: ComponentContext,
    override val title: String,
) : PageComponent, ComponentContext by componentContext

interface PagesComponent {
    val pages: Value<ChildPagesState<*, PageComponent>>

    fun selectPage(index: Int)
}

class DefaultPagesComponent(
    componentContext: ComponentContext,
) : PagesComponent, ComponentContext by componentContext {

    private val navigation = PagesNavigation<PageConfig>()

    override val pages: Value<ChildPagesState<*, PageComponent>> = childPages(
        source = navigation,
        serializer = PageConfig.serializer(), // null disables state saving
        initialPages = {
            Pages(
                items = List(5) { index -> PageConfig(title = "Page $index") },
                selectedIndex = 0,
            )
        },
        key = "MainPages",
        handleBackButton = true,
    ) { config, childContext ->
        DefaultPageComponent(
            componentContext = childContext,
            title = config.title,
        )
    }

    override fun selectPage(index: Int) {
        navigation.select(index)
    }

    @Serializable
    private data class PageConfig(val title: String)
}

@Composable
fun PagesContent(component: PagesComponent) {
    ChildPages(
        pages = component.pages,
        onPageSelected = component::selectPage,
        scrollAnimation = PagesScrollAnimation.Default,
        // pager = defaultVerticalPager(),
    ) { _, page ->
        Text(page.title)
    }
}

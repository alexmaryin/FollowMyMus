package io.github.alexmaryin.followmymus.screens.mainScreen.pages.sharedPanels.ui.releasesPanel

import ErrorPlaceholder
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import io.github.alexmaryin.followmymus.core.ui.DeviceConfiguration
import io.github.alexmaryin.followmymus.core.ui.HandlePagingItems
import io.github.alexmaryin.followmymus.core.ui.PullToRefreshMobile
import io.github.alexmaryin.followmymus.core.ui.VinylLoadingIndicator
import io.github.alexmaryin.followmymus.musicBrainz.domain.toPagingError
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.sharedPanels.domain.releasesPanel.ReleasesList
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.sharedPanels.domain.releasesPanel.ReleasesListAction
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.sharedPanels.ui.releasesPanel.components.CoverView
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.sharedPanels.ui.releasesPanel.components.ReleasesPlaceholder

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReleasesPanelUi(component: ReleasesList) {

    val windowSize = currentWindowAdaptiveInfoV2().windowSizeClass
    val deviceConfiguration = DeviceConfiguration.fromWindowSize(windowSize)

    val resources = component.resources.collectAsStateWithLifecycle(emptyMap())
    val groupedReleases = component.releases.collectAsLazyPagingItems()

    val state by component.state.subscribeAsState()

    HandlePagingItems(
        items = groupedReleases,
        errorMapper = ::toPagingError
    ) {
        OnLoading {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                VinylLoadingIndicator()
            }
        }

        OnEmpty {
            if (state.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    VinylLoadingIndicator()
                }
            } else {
                ReleasesPlaceholder()
            }
        }

        OnError { error ->
            ErrorPlaceholder(
                text = error.toString(),
                onRestart = { component(ReleasesListAction.LoadFromRemote) }
            )
        }

        OnContent { items ->
            PullToRefreshMobile(
                isRefreshing = state.isLoading,
                onRefresh = { component(ReleasesListAction.LoadFromRemote) },
                modifier = Modifier.fillMaxWidth()
            ) {
                when (deviceConfiguration) {
                    DeviceConfiguration.MOBILE_LANDSCAPE -> {
                        ReleasesPanelLandscape(
                            resources = resources.value,
                            releases = items,
                            actionHandler = component::invoke
                        )
                    }
                    else -> {
                        ReleasesPanelTall(
                            resources = resources.value,
                            releases = items,
                            actionHandler = component::invoke
                        )
                    }
                }
            }
        }
    }

    state.openedCover?.let {
        CoverView(it) { component(ReleasesListAction.CloseFullCover) }
    }
}

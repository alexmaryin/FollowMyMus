package io.github.alexmaryin.followmymus.screens.mainScreen.domain.mainScreenPager

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.pages.Pages
import com.arkivanov.decompose.router.pages.PagesNavigation
import com.arkivanov.decompose.router.pages.childPages
import com.arkivanov.decompose.router.pages.select
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import com.arkivanov.decompose.value.update
import io.github.alexmaryin.followmymus.screens.mainScreen.domain.FavoriteArtistRequest
import io.github.alexmaryin.followmymus.screens.mainScreen.domain.MainScreenAction
import io.github.alexmaryin.followmymus.screens.mainScreen.domain.MainScreenState
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.nestedNavigation.AccountHostComponent
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.artists.domain.panelsNavigation.ArtistsHostComponent
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.favorites.domain.panelsNavigation.FavoritesHostComponent
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.newReleases.domain.list.ArtistGroupKey
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.newReleases.domain.panelsNavigation.NewReleasesHostComponent
import kotlinx.coroutines.channels.Channel
import org.koin.core.annotation.Factory
import org.koin.core.annotation.InjectedParam
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.parameter.parametersOf

@Factory(binds = [PagerComponent::class])
class MainPagerComponent(
    @InjectedParam private val componentContext: ComponentContext,
    @InjectedParam nickName: String
) : PagerComponent, ComponentContext by componentContext, KoinComponent {

    private val navigation = PagesNavigation<PagerConfig>()
    private val _state = MutableValue(MainScreenState(nickName))
    override val state: Value<MainScreenState> get() = _state

    private val favoriteArtistRequests = Channel<FavoriteArtistRequest>(Channel.BUFFERED)

    override val pages = childPages(
        source = navigation,
        serializer = PagerConfig.serializer(),
        initialPages = {
            Pages(
                items = listOf(
                    PagerConfig.Artists,
                    PagerConfig.Releases,
                    PagerConfig.Favorites,
                    PagerConfig.Account
                ),
                selectedIndex = MainPages.FAVORITES.index
            )
        },
        key = "mainPager",
        handleBackButton = true
    ) { page, context ->
        when (page) {
            PagerConfig.Artists -> get<ArtistsHostComponent> {
                parametersOf(context)
            }

            PagerConfig.Favorites -> get<FavoritesHostComponent> {
                parametersOf(context, state.value.nickname, favoriteArtistRequests, ::onReturnToPage)
            }

            PagerConfig.Releases -> get<NewReleasesHostComponent> {
                parametersOf(context, ::onOpenFavoriteArtist)
            }

            is PagerConfig.Account -> get<AccountHostComponent> {
                parametersOf(context, state.value.nickname)
            }
        }
    }

    private fun onOpenFavoriteArtist(key: ArtistGroupKey) {
        invoke(MainScreenAction.OpenFavoriteArtist(key.id, key.name))
    }

    private fun onReturnToPage(index: Int) {
        invoke(MainScreenAction.SelectPage(index))
    }

    override fun invoke(action: MainScreenAction) {
        when (action) {
            is MainScreenAction.SelectPage -> {
                if (action.index != state.value.activePageIndex) {
                    val previousIndex = state.value.activePageIndex
                    if (previousIndex == MainPages.RELEASES.index) {
                        (pages.value.items.getOrNull(previousIndex)?.instance as? NewReleasesHostComponent)
                            ?.onPageDeselected()
                    }
                    _state.update { it.copy(activePageIndex = action.index) }
                    navigation.select(action.index)
                }
            }

            is MainScreenAction.OpenFavoriteArtist -> {
                favoriteArtistRequests.trySend(
                    FavoriteArtistRequest(
                        artistId = action.artistId,
                        artistName = action.artistName,
                        sourcePageIndex = state.value.activePageIndex
                    )
                )
                invoke(MainScreenAction.SelectPage(MainPages.FAVORITES.index))
            }
        }
    }
}
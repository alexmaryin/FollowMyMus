// Sample: custom typed ComponentContext propagated through generic navigation.
// Target: commonMain. Requires: decompose, kotlinx-serialization.

package samples.decompose.customcontext

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.ComponentContextFactory
import com.arkivanov.decompose.GenericComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackHandlerOwner
import com.arkivanov.essenty.instancekeeper.InstanceKeeperOwner
import com.arkivanov.essenty.lifecycle.LifecycleOwner
import com.arkivanov.essenty.statekeeper.StateKeeperOwner
import kotlinx.serialization.Serializable

interface Logger {
    fun log(message: String)
}

interface AppComponentContext : GenericComponentContext<AppComponentContext> {
    val logger: Logger
}

class DefaultAppComponentContext(
    componentContext: ComponentContext,
    override val logger: Logger,
) : AppComponentContext,
    LifecycleOwner by componentContext,
    StateKeeperOwner by componentContext,
    InstanceKeeperOwner by componentContext,
    BackHandlerOwner by componentContext {

    override val componentContextFactory: ComponentContextFactory<AppComponentContext> =
        ComponentContextFactory { lifecycle, stateKeeper, instanceKeeper, backHandler ->
            val childBaseContext = componentContext.componentContextFactory(
                lifecycle,
                stateKeeper,
                instanceKeeper,
                backHandler,
            )
            DefaultAppComponentContext(
                componentContext = childBaseContext,
                logger = logger,
            )
        }
}

interface HomeComponent

class DefaultHomeComponent(
    componentContext: AppComponentContext,
) : HomeComponent, AppComponentContext by componentContext {

    init {
        logger.log("Home component created")
    }
}

interface AppRootComponent {
    val stack: Value<ChildStack<*, Child>>

    sealed interface Child {
        data class Home(val component: HomeComponent) : Child
    }
}

class DefaultAppRootComponent(
    componentContext: AppComponentContext,
) : AppRootComponent, AppComponentContext by componentContext {

    private val navigation = StackNavigation<Config>()

    override val stack: Value<ChildStack<*, AppRootComponent.Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.Home,
        key = "AppRoot",
    ) { config, childContext ->
        // childContext is inferred as AppComponentContext and keeps logger.
        when (config) {
            Config.Home -> AppRootComponent.Child.Home(
                component = DefaultHomeComponent(componentContext = childContext),
            )
        }
    }

    @Serializable
    private sealed interface Config {
        @Serializable
        data object Home : Config
    }
}

fun createAppRoot(
    platformContext: ComponentContext,
    logger: Logger,
): AppRootComponent {
    val appContext = DefaultAppComponentContext(
        componentContext = platformContext,
        logger = logger,
    )
    return DefaultAppRootComponent(componentContext = appContext)
}

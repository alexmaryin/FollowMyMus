// Sample: component state, StateKeeper/saveable, InstanceKeeper, lifecycle hooks.
// Target: commonMain. Requires: decompose, extensions-compose, Compose runtime/material3, kotlinx-serialization.

package samples.decompose.state

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.instancekeeper.InstanceKeeper
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.subscribe
import com.arkivanov.essenty.statekeeper.ExperimentalStateKeeperApi
import com.arkivanov.essenty.statekeeper.saveable
import kotlinx.serialization.Serializable

interface CounterComponent {
    val state: Value<State>

    fun onIncrementClicked()

    data class State(
        val count: Int,
        val sessionClicks: Int,
    )
}

@OptIn(ExperimentalStateKeeperApi::class)
class DefaultCounterComponent(
    componentContext: ComponentContext,
) : CounterComponent, ComponentContext by componentContext {

    // Survives configuration change AND process death (small serializable state).
    private var persisted: PersistedState by saveable(
        serializer = PersistedState.serializer(),
        key = "CounterComponent.persisted",
        init = ::PersistedState,
    )

    // Survives configuration change/recreation, but NOT process death.
    private val session: CounterSession =
        instanceKeeper.getOrCreate(key = "CounterComponent.session") { CounterSession() }

    private val _state = MutableValue(persisted.toUiState(sessionClicks = session.clicks))
    override val state: Value<CounterComponent.State> = _state

    init {
        lifecycle.subscribe(
            onStart = {
                // Refresh derived UI state when becoming visible again.
                publish()
            },
            onStop = {
                // Scope/retained objects intentionally stay alive while in back stack.
                // Stop only UI-bound work here if needed.
            },
        )
    }

    override fun onIncrementClicked() {
        persisted = persisted.copy(count = persisted.count + 1)
        session.onIncrement()
        publish()
    }

    private fun publish() {
        _state.value = persisted.toUiState(sessionClicks = session.clicks)
    }

    @Serializable
    private data class PersistedState(val count: Int = 0) {
        fun toUiState(sessionClicks: Int): CounterComponent.State =
            CounterComponent.State(count = count, sessionClicks = sessionClicks)
    }
}

private class CounterSession : InstanceKeeper.Instance {
    var clicks: Int = 0
        private set

    fun onIncrement() {
        clicks++
    }

    override fun onDestroy() {
        // Release resources when the component is actually destroyed (not on rotation).
    }
}

@Composable
fun CounterContent(component: CounterComponent) {
    val state by component.state.subscribeAsState()

    Column {
        Text("Persisted count: ${state.count}")
        Text("Clicks in this retained session: ${state.sessionClicks}")
        Button(onClick = component::onIncrementClicked) {
            Text("Increment")
        }
    }
}

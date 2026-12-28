// Sample: component-scoped coroutines, lifecycle gating, and retained scope.
// Target: commonMain. Requires: decompose, essenty lifecycle-coroutines.

package samples.decompose.scopes

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.instancekeeper.InstanceKeeper
import com.arkivanov.essenty.instancekeeper.retainedInstance
import com.arkivanov.essenty.lifecycle.Lifecycle
import com.arkivanov.essenty.lifecycle.coroutines.coroutineScope
import com.arkivanov.essenty.lifecycle.coroutines.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

class ScopedComponent(
    componentContext: ComponentContext,
    mainContext: CoroutineContext = Dispatchers.Main.immediate,
) : ComponentContext by componentContext {

    // Cancelled automatically when this component reaches DESTROYED.
    // Note: it does NOT pause when the component is STOPPED (e.g. in a back stack).
    private val scope = componentContext.coroutineScope(mainContext + SupervisorJob())

    // Survives configuration change; cancelled when the component is destroyed.
    private val session: Session = retainedInstance(key = "ScopedComponent.session") {
        Session(mainContext)
    }

    init {
        // Keeps UI-visible work tied to STARTED state: the loop cancels/restarts as the
        // component moves in and out of the back stack, without a hand-rolled Job.
        scope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(5_000)
                    session.refresh()
                }
            }
        }
    }

    fun loadOnce() {
        scope.launch {
            session.refresh()
        }
    }
}

private class Session(mainContext: CoroutineContext) : InstanceKeeper.Instance {
    // This scope survives component recreation; cancel it in onDestroy.
    private val scope = CoroutineScope(mainContext + SupervisorJob())

    fun refresh() {
        scope.launch {
            // Example: call repository/use case, then update component state on main.
        }
    }

    override fun onDestroy() {
        scope.cancel()
    }
}

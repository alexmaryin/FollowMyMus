// Sample: Compose UI state vs component state, saver patterns, rememberSerializable, and retain.
// Target: commonMain. Requires: decompose, extensions-compose, Compose 1.13.0, kotlinx-serialization.
// Guides: android.com/develop/ui/compose/state-saving & state-lifespans.

package samples.decompose.composeui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import kotlinx.serialization.Serializable

// 1) Business/screen state lives in the Decompose component.
//    Observed through subscribeAsState(); Compose does not duplicate/save it.

interface DraftComponent {
    val committed: Value<String>

    fun onCommitClicked(text: String)
}

class DefaultDraftComponent(
    componentContext: ComponentContext,
) : DraftComponent, ComponentContext by componentContext {

    private val _committed = MutableValue("")
    override val committed: Value<String> = _committed

    override fun onCommitClicked(text: String) {
        // In production, persist this via use case/repository; use StateKeeper/saveable
        // only if this value must also be restored across process death.
        _committed.value = text
    }
}

@Composable
fun DraftScreen(component: DraftComponent) {
    // UI-only input draft: survives rotation and system-initiated process death.
    var draft by rememberSaveable { mutableStateOf("") }
    val committed by component.committed.subscribeAsState()

    Column {
        Text("Committed: $committed")
        TextField(value = draft, onValueChange = { value -> draft = value })
        Button(
            onClick = {
                component.onCommitClicked(draft)
                draft = ""
            },
        ) {
            Text("Commit draft")
        }
    }
}

// 2) rememberLazyListState already uses rememberSaveable with LazyListState.Saver.

@Composable
fun SavedScrollList(items: List<String>) {
    val listState = rememberLazyListState()

    LazyColumn(state = listState) {
        items(items = items) { item ->
            Text(item)
        }
    }
}

// 3) Custom Saver for a non-primitive UI value.

data class DraftSelection(val start: Int, val end: Int) {
    companion object {
        val Saver: Saver<DraftSelection, Any> = listSaver(
            save = { listOf(it.start, it.end) },
            restore = { DraftSelection(start = it[0], end = it[1]) },
        )
    }
}

@Composable
fun SelectionEditor() {
    var selection by rememberSaveable(stateSaver = DraftSelection.Saver) {
        mutableStateOf(DraftSelection(start = 0, end = 0))
    }

    Column {
        Text("Selection: ${selection.start}..${selection.end}")
        Button(onClick = { selection = selection.copy(end = selection.end + 1) }) {
            Text("Extend selection")
        }
    }
}

// 4) @Serializable UI state with rememberSerializable (Compose 1.13.0).

@Serializable
data class DraftFilter(
    val query: String = "",
    val categoryId: Int = 0,
)

@Composable
fun FilterEditor() {
    var filter by rememberSerializable { mutableStateOf(DraftFilter()) }

    Column {
        TextField(
            value = filter.query,
            onValueChange = { query ->
                filter = filter.copy(query = query)
            },
        )
        Text("Category: ${filter.categoryId}")
    }
}

// 5) retain: composition-local, non-serializable UI plumbing that must keep the SAME
//    instance across configuration changes (but not process death).
//    Never retain Activity/Context/View/ViewModel/Lifecycle or a Decompose component/context.
//    For screen-level/shared objects use InstanceKeeper/retainedInstance or a ViewModel instead.

private class UiPlumbingCache {
    var lastRenderedCount: Int = 0
}

@Composable
fun RetainedUiPlumbingHost(itemCount: Int) {
    val cache = retain { UiPlumbingCache() }
    cache.lastRenderedCount = itemCount

    Text("Cached UI plumbing for $itemCount items")
}

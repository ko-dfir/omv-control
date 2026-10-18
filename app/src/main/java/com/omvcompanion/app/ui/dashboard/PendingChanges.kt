package com.omvcompanion.app.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omvcompanion.app.data.repo.SessionManager
import com.omvcompanion.app.data.rpc.awaitJob
import com.omvcompanion.app.ui.appViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class PendingChangesState(
    val dirty: Boolean = false,
    val busy: Boolean = false,
    val action: String? = null,
    val output: String = "",
    val error: String? = null,
)

/** OMV's global "pending configuration changes" state, as shown by the web UI's apply bar. */
class PendingChangesViewModel(private val serverId: String, private val sessions: SessionManager) : ViewModel() {
    private val mutable = MutableStateFlow(PendingChangesState())
    val state = mutable.asStateFlow()

    fun refresh() {
        if (serverId == "demo" || mutable.value.busy) return
        viewModelScope.launch {
            try {
                // No "modules" parameter: OMV reports whether any module is dirty.
                val dirty = (sessions.client(serverId).call("Config", "isDirty") as? JsonPrimitive)?.booleanOrNull == true
                mutable.update { it.copy(dirty = dirty) }
            } catch (e: CancellationException) { throw e }
            // Non-admin accounts and transient errors simply hide the bar.
            catch (_: Exception) { mutable.update { it.copy(dirty = false) } }
        }
    }

    /** Applies every dirty module, like the web UI's Apply button. */
    fun apply() = run("apply", "applyChangesBg", buildJsonObject { put("modules", JsonArray(emptyList())); put("force", false) })

    /** Discards all pending changes and restores the last applied configuration. */
    fun revert() = run("revert", "revertChangesBg", JsonObject(emptyMap()))

    fun dismissResult() = mutable.update { it.copy(action = null, output = "", error = null) }

    private fun run(action: String, method: String, params: JsonObject) {
        if (serverId == "demo" || mutable.value.busy) return
        mutable.update { it.copy(busy = true, action = action, output = "", error = null) }
        viewModelScope.launch {
            try {
                val client = sessions.client(serverId)
                client.awaitJob(client.call("Config", method, params)) { text -> mutable.update { it.copy(output = (it.output + text).takeLast(16_000)) } }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(error = e.message ?: "The server could not complete the request.") } }
            finally {
                mutable.update { it.copy(busy = false) }
                refresh()
            }
        }
    }
}

@Composable
fun rememberPendingChanges(serverId: String, refreshKey: Any?): PendingChangesViewModel {
    val vm = appViewModel(key = "pending-changes-$serverId") { PendingChangesViewModel(serverId, it.sessionManager) }
    // Re-check when the user switches screens, and periodically while the dashboard is open,
    // so changes made by saves, installs or the web UI show up.
    LaunchedEffect(serverId, refreshKey) {
        while (true) { vm.refresh(); delay(30_000) }
    }
    return vm
}

@Composable
fun PendingChangesBar(vm: PendingChangesViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<String?>(null) }
    if (state.dirty || state.busy) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (state.busy) (if (state.action == "revert") "Undoing pending changes…" else "Applying configuration changes…") else "Pending configuration changes",
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                if (!state.busy) Text("Saved changes are not active on the server until they are applied.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            if (state.busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else {
                TextButton({ confirm = "revert" }) { Text("Undo") }
                Button({ confirm = "apply" }) { Text("Apply") }
            }
        }
    }
    confirm?.let { action ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (action == "apply") "Apply pending changes?" else "Undo pending changes?") },
            text = { Text(if (action == "apply") "OMV deploys all saved configuration changes and restarts the affected services. Connections may be interrupted briefly."
                else "All saved changes that have not been applied are discarded and the last applied configuration is restored.") },
            confirmButton = { TextButton({ confirm = null; if (action == "apply") vm.apply() else vm.revert() }) { Text(if (action == "apply") "Apply" else "Undo changes") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
        )
    }
    // Show the server's output when the operation failed, or after it finished with output to review.
    if (!state.busy && state.action != null && (state.error != null || state.output.isNotBlank())) {
        AlertDialog(
            onDismissRequest = vm::dismissResult,
            title = { Text(when {
                state.error != null -> if (state.action == "apply") "Apply failed" else "Undo failed"
                state.dirty -> "Changes still pending"
                else -> if (state.action == "apply") "Changes applied" else "Changes undone"
            }) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (state.output.isNotBlank()) Text(state.output.takeLast(4_000), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(vm::dismissResult) { Text("Close") } },
        )
    }
}

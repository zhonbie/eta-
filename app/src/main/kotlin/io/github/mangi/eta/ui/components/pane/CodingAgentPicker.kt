package io.github.mangi.eta.ui.components.pane

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.ui.components.ChoiceChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object CodingAgentSelection {
    var installed by mutableStateOf(emptyMap<CodingAgentBackend, String>())
        private set
    var revision by mutableIntStateOf(0)
        private set

    suspend fun refresh(context: Context) {
        val terminal = withContext(Dispatchers.IO) { TerminalExecutionContext.capture(context) }
        installed = CodingAgentInstaller.installed(terminal)
    }

    fun invalidate() { revision++ }
}

@Composable
internal fun CodingAgentPicker(isCodex: Boolean, onSelectCodex: (Boolean) -> Unit) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip("Eta", selected = !isCodex, onClick = { onSelectCodex(false) })
        ChoiceChip("Codex", selected = isCodex, onClick = { onSelectCodex(true) })
    }
}

package io.github.mangi.eta.ui.components.pane

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.ui.screens.settings.CodingAgentIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.preference.ArrowPreference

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
internal fun CodingAgentPicker(enabled: Boolean, onOpenCodex: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(context, CodingAgentSelection.revision) {
        val probe = scope.launch { CodingAgentSelection.refresh(context) }
        onPauseOrDispose { probe.cancel() }
    }
    if (CodingAgentBackend.CODEX !in CodingAgentSelection.installed) return
    ArrowPreference(title = "Codex", summary = "独立编程会话", enabled = enabled,
        modifier = Modifier.padding(horizontal = 8.dp), onClick = onOpenCodex, startAction = { CodingAgentIcon() })
}

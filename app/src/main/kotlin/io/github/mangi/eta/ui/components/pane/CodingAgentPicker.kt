package io.github.mangi.eta.ui.components.pane

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.config.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object CodingAgentSelection {
    private const val KEY = "chat_coding_agent"
    var current by mutableStateOf(Prefs.localAgentPreferences()?.getString(KEY, "Eta") ?: "Eta")
        private set
    var installed by mutableStateOf(emptyMap<CodingAgentBackend, String>())
        private set
    var revision by mutableIntStateOf(0)
        private set

    suspend fun refresh(context: Context) {
        val terminal = withContext(Dispatchers.IO) { TerminalExecutionContext.capture(context) }
        installed = CodingAgentInstaller.installed(terminal)
    }

    suspend fun forChat(context: Context): String {
        val agent = CodingAgentBackend.fromId(current) ?: return "Eta"
        return if (CodingAgentInstaller.available(TerminalExecutionContext.capture(context), agent)) agent.id else "Eta"
    }

    fun invalidate() {
        revision++
    }

    fun select(id: String) {
        val preferences = Prefs.localAgentPreferences() ?: return
        preferences.edit().putString(KEY, id).apply()
        current = id
    }
}

@Composable
internal fun CodingAgentPicker(enabled: Boolean) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(context, CodingAgentSelection.revision) {
        val probe = scope.launch { CodingAgentSelection.refresh(context) }
        onPauseOrDispose { probe.cancel() }
    }
    val installed = CodingAgentSelection.installed.keys
    if (installed.isEmpty()) return
    val active = CodingAgentBackend.fromId(CodingAgentSelection.current)?.takeIf { it in installed }?.id ?: "Eta"
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)
            .horizontalScroll(rememberScrollState(), enabled = enabled).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((id, label) in listOf("Eta" to "Eta") + CodingAgentBackend.entries.filter { it in installed }.map { it.id to it.label }) {
            val selected = active == id
            val colors = MiuixTheme.colorScheme
            Text(
                label,
                color = if (selected) colors.surface else colors.onSurface,
                modifier = Modifier.clip(CircleShape)
                    .background(if (selected) colors.onSurface else colors.surface)
                    .clickable(enabled = enabled) { CodingAgentSelection.select(id) }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

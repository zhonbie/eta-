package io.github.mangi.eta.ui.components.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.config.Prefs
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object CodingAgentSelection {
    private const val KEY = "chat_coding_agent"
    val options = listOf("Eta", "Codex")
    var current by mutableStateOf(Prefs.localAgentPreferences()?.getString(KEY, "Eta")?.takeIf { it in options } ?: "Eta")
        private set

    fun select(name: String) {
        if (name !in options) return
        val preferences = Prefs.localAgentPreferences() ?: return
        preferences.edit().putString(KEY, name).apply()
        current = name
    }
}

@Composable
internal fun CodingAgentPicker() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (name in CodingAgentSelection.options) {
            val selected = CodingAgentSelection.current == name
            Text(name, color = if (selected) MiuixTheme.colorScheme.surface else MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.clip(CircleShape)
                    .background(if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.surface)
                    .clickable { CodingAgentSelection.select(name) }
                    .padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
}

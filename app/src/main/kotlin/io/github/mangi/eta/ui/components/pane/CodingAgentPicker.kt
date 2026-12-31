package io.github.mangi.eta.ui.components.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodexCli
import io.github.mangi.eta.ui.app.launchForegroundExecution
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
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

    suspend fun forChat(context: Context): String =
        if (current == "Codex" && CodexCli.available(context)) "Codex" else "Eta"

    var installationRevision by mutableIntStateOf(0)
        private set

    fun installed() {
        installationRevision++
        select("Codex")
    }

    fun select(name: String) {
        if (name !in options) return
        val preferences = Prefs.localAgentPreferences() ?: return
        preferences.edit().putString(KEY, name).apply()
        current = name
    }
}

@Composable
internal fun CodingAgentPicker(settings: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(context, CodingAgentSelection.installationRevision) {
        val probe = scope.launch { installed = CodexCli.available(context) }
        onPauseOrDispose { probe.cancel() }
    }

    fun choose(name: String) {
        if (installing) return
        if (name == "Eta" || installed) {
            CodingAgentSelection.select(name)
            return
        }
        installing = true
        failure = null
        scope.launchForegroundExecution(context, onUnavailable = {
            installing = false
            failure = "无法启动安装任务，请重试。"
        }) {
            try {
                CodexCli.install(context)
                installed = true
                CodingAgentSelection.installed()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.localizedMessage ?: "安装失败，点击重试。"
            } finally {
                installing = false
            }
        }
    }

    val active = if (installed) CodingAgentSelection.current else "Eta"
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (name in CodingAgentSelection.options) {
            if (name == "Codex" && !settings && !installed) continue
            val selected = active == name
            Text(name, color = if (selected) MiuixTheme.colorScheme.surface else MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.clip(CircleShape)
                    .background(if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.surface)
                    .clickable(enabled = !installing) { choose(name) }
                    .padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
    if (settings) {
        BasicComponent(
            title = "Codex CLI",
            summary = failure ?: when {
                installing -> "正在安装 Codex CLI 和所需依赖…"
                installed -> "已安装。首次使用请在同一 Linux 终端运行 codex login。"
                else -> "点击下载并安装到当前 PRoot Linux 环境。"
            },
            onClick = { choose("Codex") },
        )
    }
}

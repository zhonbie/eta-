package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.CodexChannelProtocol
import io.github.mangi.eta.agent.terminal.CodexChannels
import io.github.mangi.eta.data.model.ApiProtocol
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.provider.effectiveProtocol
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog

/**
 * 通道共享入口：用户主动点击并确认后，才把此供应商的地址/Key/模型
 * 同步到本机 Codex 渠道配置。订阅登录（OAuth）凭据与 Vertex 配置不参与同步。
 */
@Composable
internal fun ProviderChannelSyncSection(provider: ProviderSetting) {
    if (provider.authMode != ProviderAuthModes.API_KEY) return
    val channelProtocol = when (provider.effectiveProtocol()) {
        ApiProtocol.OPENAI_RESPONSES -> CodexChannelProtocol.RESPONSES
        ApiProtocol.OPENAI_CHAT_COMPLETIONS -> CodexChannelProtocol.CHAT_COMPLETIONS
        ApiProtocol.ANTHROPIC_MESSAGES -> CodexChannelProtocol.ANTHROPIC
        ApiProtocol.GEMINI_INTERACTIONS,
        ApiProtocol.GEMINI_GENERATE_CONTENT -> CodexChannelProtocol.GEMINI
        ApiProtocol.GEMINI_VERTEX_AI -> return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showConfirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember(provider.id) { mutableStateOf<Pair<Boolean, String>?>(null) }
    val enabledModels = remember(provider.models) {
        provider.models.filter { it.isEnabled }.map { it.modelId }
    }
    val blocker = when {
        provider.apiKey.isBlank() -> stringResource(R.string.provider_channel_sync_needs_key)
        enabledModels.isEmpty() -> stringResource(R.string.provider_channel_sync_needs_model)
        else -> null
    }

    ProviderSection(title = stringResource(R.string.provider_channel_sync_title)) {
        BasicComponent(
            title = stringResource(R.string.provider_channel_sync_action),
            summary = blocker ?: stringResource(R.string.provider_channel_sync_summary),
            enabled = !busy && blocker == null,
            onClick = { showConfirm = true },
        )
        if (channelProtocol != CodexChannelProtocol.RESPONSES) {
            Text(
                text = stringResource(R.string.provider_channel_sync_not_responses),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        status?.let { (success, message) ->
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (success) StatusSuccess else StatusError,
            )
        }
    }

    if (showConfirm) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = stringResource(R.string.provider_channel_sync_confirm_title),
            summary = stringResource(
                R.string.provider_channel_sync_confirm_summary,
                provider.name,
                provider.baseUrl,
            ),
            onDismissRequest = { if (!busy) showConfirm = false },
        ) {
            DialogActions(
                confirmText = stringResource(R.string.provider_channel_sync_action),
                cancelEnabled = !busy,
                confirmEnabled = !busy,
                destructive = false,
                onCancel = { showConfirm = false },
                onConfirm = {
                    busy = true
                    scope.launch {
                        try {
                            val created = withContext(Dispatchers.IO) {
                                CodexChannels(context).syncFromProvider(
                                    name = provider.name,
                                    protocol = channelProtocol,
                                    address = provider.baseUrl,
                                    models = enabledModels,
                                    key = provider.apiKey,
                                )
                            }
                            status = true to context.getString(
                                if (created) {
                                    R.string.provider_channel_sync_created
                                } else {
                                    R.string.provider_channel_sync_updated
                                },
                                provider.name,
                            )
                            showConfirm = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            // 校验类异常信息为固定文案，不含 Key；其余只报失败不透传细节。
                            val detail = failure.message?.takeIf {
                                failure is IllegalArgumentException || failure is IllegalStateException
                            } ?: failure.javaClass.simpleName
                            status = false to context.getString(
                                R.string.provider_channel_sync_failed,
                                detail,
                            )
                            showConfirm = false
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }
    }
}

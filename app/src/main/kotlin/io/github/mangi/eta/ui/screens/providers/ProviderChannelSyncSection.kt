@file:android.annotation.SuppressLint("LocalContextGetResourceValueCall")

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

/** 一次渠道同步实际使用的值：名称/地址/Key/协议取当前草稿，模型取已保存的启用模型。 */
internal data class ProviderChannelSyncValues(
    val name: String,
    val protocol: CodexChannelProtocol,
    val address: String,
    val models: List<String>,
    val key: String,
)

/**
 * 由当前草稿组装同步值（改了地址/Key 还没点保存时，同步的也是草稿值）。
 * 订阅登录（OAuth）凭据与 Vertex 配置不参与同步，返回 null。
 */
internal fun providerChannelSyncValues(
    provider: ProviderSetting,
    draft: ProviderConfigDraft,
): ProviderChannelSyncValues? {
    if (draft.authMode != ProviderAuthModes.API_KEY) return null
    val channelProtocol = when (draft.protocol) {
        ApiProtocol.OPENAI_RESPONSES -> CodexChannelProtocol.RESPONSES
        ApiProtocol.OPENAI_CHAT_COMPLETIONS -> CodexChannelProtocol.CHAT_COMPLETIONS
        ApiProtocol.ANTHROPIC_MESSAGES -> CodexChannelProtocol.ANTHROPIC
        ApiProtocol.GEMINI_INTERACTIONS,
        ApiProtocol.GEMINI_GENERATE_CONTENT -> CodexChannelProtocol.GEMINI
        ApiProtocol.GEMINI_VERTEX_AI -> return null
    }
    return ProviderChannelSyncValues(
        name = draft.name.trim(),
        protocol = channelProtocol,
        address = draft.baseUrl.trim(),
        models = provider.models.filter { it.isEnabled }.map { it.modelId },
        key = draft.apiKey.trim(),
    )
}

/**
 * 通道共享入口：用户主动点击并确认后，才把此供应商当前草稿的地址/Key
 * 与已启用模型同步到本机 Codex 渠道配置（未保存的草稿改动也按草稿值同步，
 * 不会偷偷用旧的已保存值）。同步失败只报失败，不显示成功。
 */
@Composable
internal fun ProviderChannelSyncSection(
    provider: ProviderSetting,
    draft: ProviderConfigDraft,
) {
    val values = providerChannelSyncValues(provider, draft) ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showConfirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 草稿一变就清掉旧的同步结果，避免拿上一次成功冒充这次已同步。
    var status by remember(
        provider.id,
        values.name,
        values.address,
        values.protocol,
        values.key.hashCode(),
    ) { mutableStateOf<Pair<Boolean, String>?>(null) }
    val draftError = runCatching { validateProviderDraft(context, draft) }
        .getOrElse { it.message ?: context.getString(R.string.provider_save_failed) }
    val blocker = when {
        draftError != null -> draftError
        values.key.isBlank() -> stringResource(R.string.provider_channel_sync_needs_key)
        values.models.isEmpty() -> stringResource(R.string.provider_channel_sync_needs_model)
        else -> null
    }

    ProviderSection(title = stringResource(R.string.provider_channel_sync_title)) {
        BasicComponent(
            title = stringResource(R.string.provider_channel_sync_action),
            summary = blocker ?: stringResource(R.string.provider_channel_sync_summary),
            enabled = !busy && blocker == null,
            onClick = { showConfirm = true },
        )
        if (values.protocol != CodexChannelProtocol.RESPONSES) {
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
                values.name,
                values.address,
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
                    // 确认时按最新草稿再组装并校验一次：弹窗期间草稿被改坏
                    // 也只报错，绝不拿旧值同步后报成功。
                    val latest = providerChannelSyncValues(provider, draft)
                    val validationError = runCatching { validateProviderDraft(context, draft) }
                        .getOrElse {
                            it.message ?: context.getString(R.string.provider_save_failed)
                        }
                    when {
                        latest == null || validationError != null -> {
                            status = false to context.getString(
                                R.string.provider_channel_sync_failed,
                                validationError
                                    ?: context.getString(R.string.provider_channel_sync_needs_key),
                            )
                            showConfirm = false
                        }
                        latest.key.isBlank() -> {
                            status = false to context.getString(
                                R.string.provider_channel_sync_failed,
                                context.getString(R.string.provider_channel_sync_needs_key),
                            )
                            showConfirm = false
                        }
                        latest.models.isEmpty() -> {
                            status = false to context.getString(
                                R.string.provider_channel_sync_failed,
                                context.getString(R.string.provider_channel_sync_needs_model),
                            )
                            showConfirm = false
                        }
                        else -> {
                            busy = true
                            status = null
                            scope.launch {
                                try {
                                    val created = withContext(Dispatchers.IO) {
                                        CodexChannels(context).syncFromProvider(
                                            name = latest.name,
                                            protocol = latest.protocol,
                                            address = latest.address,
                                            models = latest.models,
                                            key = latest.key,
                                        )
                                    }
                                    status = true to context.getString(
                                        if (created) {
                                            R.string.provider_channel_sync_created
                                        } else {
                                            R.string.provider_channel_sync_updated
                                        },
                                        latest.name,
                                    )
                                    showConfirm = false
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    // 校验类异常信息为固定文案，不含 Key；其余只报失败不透传细节。
                                    val detail = failure.message?.takeIf {
                                        failure is IllegalArgumentException ||
                                            failure is IllegalStateException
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
                        }
                    }
                },
            )
        }
    }
}

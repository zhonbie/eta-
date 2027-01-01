package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.provider.ProviderInferenceProbe
import io.github.mangi.eta.data.provider.effectiveProtocol
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun ProviderInferenceProbeSection(provider: ProviderSetting) {
    if (provider.authMode != ProviderAuthModes.API_KEY || !provider.effectiveProtocol().isOpenAi) return
    val models = remember(provider.models) { provider.models.filter { it.isEnabled } }
    if (models.isEmpty()) return
    val scope = rememberCoroutineScope()
    val activeModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    var chosenModelId by remember(provider.id) { mutableStateOf<String?>(null) }
    val model = models.firstOrNull { it.id == chosenModelId }
        ?: models.firstOrNull { it.id == activeModelId }
        ?: models.first()
    var job by remember { mutableStateOf<Job?>(null) }
    var result by remember(provider, model.id) { mutableStateOf<Result<Unit>?>(null) }
    val busy = job != null

    ProviderSection(title = stringResource(R.string.provider_inference_probe_title)) {
        // 上游已移除 GlassSpinnerPreference，改用现行 GlassDropdownPreference。
        GlassDropdownPreference(
            title = stringResource(R.string.page_model_98fd0c),
            backdrop = currentGlassOverlayBackdrop(),
            enabled = !busy,
            entry = DropdownEntry(
                models.map { item ->
                    DropdownItem(
                        text = item.displayName,
                        summary = item.modelId,
                        selected = item.id == model.id,
                        onClick = { chosenModelId = item.id },
                    )
                },
            ),
        )
        BasicComponent(
            title = stringResource(
                if (busy) R.string.provider_inference_probe_cancel else R.string.provider_inference_probe_send,
            ),
            summary = stringResource(R.string.provider_inference_probe_summary),
            onClick = {
                if (busy) {
                    job?.cancel()
                } else {
                    result = null
                    job = scope.launch {
                        try {
                            result = ProviderInferenceProbe.send(provider, model)
                        } finally {
                            job = null
                        }
                    }
                }
            },
        )
        result?.let { outcome ->
            val message = if (outcome.isSuccess) {
                stringResource(R.string.provider_inference_probe_success, model.modelId)
            } else {
                outcome.exceptionOrNull()?.message ?: stringResource(R.string.provider_inference_probe_failure)
            }
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (outcome.isSuccess) StatusSuccess else StatusError,
            )
        }
    }
}

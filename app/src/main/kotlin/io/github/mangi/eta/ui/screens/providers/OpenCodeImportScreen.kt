package io.github.mangi.eta.ui.screens.providers

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.provider.OpenCodeConfigImport
import io.github.mangi.eta.data.provider.OpenCodeImportError
import io.github.mangi.eta.data.provider.OpenCodeImportException
import io.github.mangi.eta.data.provider.OpenCodeProviderImport
import io.github.mangi.eta.data.repository.ModelRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.GlassSpinnerPreference
import io.github.mangi.eta.ui.components.PageBottomSpacer
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.StatusError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
internal fun OpenCodeImportScreen(onImported: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf(emptyList<OpenCodeProviderImport>()) }
    var providerIndex by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var fileError by remember { mutableStateOf<Int?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            providers = emptyList()
            fileError = null
            scope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val bytes = stream.readNBytes(OpenCodeConfigImport.MAX_FILE_BYTES + 1)
                            if (bytes.size > OpenCodeConfigImport.MAX_FILE_BYTES) null
                            else OpenCodeConfigImport.parse(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
                        }
                    }
                    if (imported == null) {
                        fileError = R.string.opencode_import_file_error
                    } else {
                        providerIndex = 0
                        providers = imported
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: OpenCodeImportException) {
                    fileError = failure.reason.stringRes()
                } catch (_: Exception) {
                    fileError = R.string.opencode_import_file_error
                } finally {
                    busy = false
                }
            }
        }
    }
    val source = providers.getOrNull(providerIndex)
    val apiKey = remember(source) { TextFieldState() }
    val headerNames = remember(source) {
        (source?.customHeaders.orEmpty() + source?.models.orEmpty().flatMap { it.customHeaders })
            .distinctBy { it.name.lowercase() }
            .joinToString { it.name }
    }
    var selected by remember(source) { mutableStateOf(source?.models.orEmpty().map { it.id }.toSet()) }
    var saveError by remember(source) { mutableStateOf(false) }
    val allSelected = source != null && selected.size == source.models.size

    ScaffoldPage(
        title = stringResource(R.string.opencode_import_title),
        modifier = Modifier.imePadding(),
        onBack = { if (!busy) onBack() },
    ) {
        item("file") {
            ProviderSection(title = stringResource(R.string.opencode_import_file_section)) {
                BasicComponent(
                    title = stringResource(R.string.opencode_import_choose_file),
                    summary = stringResource(R.string.opencode_import_summary),
                    enabled = !busy,
                    onClick = {
                        try {
                            filePicker.launch(arrayOf("*/*"))
                        } catch (_: ActivityNotFoundException) {
                            fileError = R.string.opencode_import_picker_error
                        } catch (_: SecurityException) {
                            fileError = R.string.opencode_import_picker_error
                        }
                    },
                )
                fileError?.let { error ->
                    Text(stringResource(error), color = StatusError, modifier = Modifier.padding(16.dp))
                }
            }
        }
        if (source != null) {
            item("connection") {
                ProviderSection(title = stringResource(R.string.ui_connection_configuration_7d057b)) {
                    if (providers.size > 1) {
                        GlassSpinnerPreference(
                            title = stringResource(R.string.route_model_providers),
                            items = providers.map { DropdownItem(text = it.name, summary = it.baseUrl) },
                            selectedIndex = providerIndex,
                            onSelectedIndexChange = { providerIndex = it },
                            enabled = !busy,
                        )
                    }
                    BasicComponent(title = source.name, summary = source.baseUrl)
                    if (headerNames.isNotEmpty()) {
                        BasicComponent(title = stringResource(R.string.provider_i18n_custom_headers), summary = headerNames)
                    }
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SecureTextField(
                            state = apiKey,
                            label = "API Key",
                            enabled = !busy,
                        )
                        Text(
                            text = stringResource(R.string.opencode_import_key_hint),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            item("selection") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        text = stringResource(
                            if (allSelected) R.string.conversation_deselect_all else R.string.conversation_select_all,
                        ),
                        enabled = !busy,
                        onClick = { selected = if (allSelected) emptySet() else source.models.map { it.id }.toSet() },
                    )
                    TextButton(
                        text = stringResource(R.string.opencode_import_save, selected.size),
                        enabled = !busy && selected.isNotEmpty() && apiKey.text.isNotBlank(),
                        onClick = {
                            val key = apiKey.text.toString().trim()
                            val selectedModels = source.models.filter { it.id in selected }
                            if (busy || key.isEmpty() || selectedModels.isEmpty()) return@TextButton
                            busy = true
                            saveError = false
                            val defaultIndex = selectedModels.indexOfFirst { it.id == source.defaultModelId }.coerceAtLeast(0)
                            val models = selectedModels.mapIndexed { index, model ->
                                model.copy(id = ModelRepository.newId(), sortOrder = index)
                            }
                            val provider = CustomProviderSetting(
                                id = ProviderRepository.newId(),
                                name = source.name,
                                baseUrl = source.baseUrl,
                                apiKey = key,
                                endpointMode = OpenAiEndpointMode.RESPONSES,
                                customHeaders = source.customHeaders,
                                models = models,
                            )
                            scope.launch {
                                try {
                                    ProviderRepository.addProvider(provider)
                                    try {
                                        RuntimeConfigRepository.setSelectedModelId(models[defaultIndex].id)
                                        RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        // Open the saved provider even if syncing the current selection fails.
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    saveError = true
                                    return@launch
                                } finally {
                                    busy = false
                                }
                                onImported(provider.id)
                            }
                        },
                    )
                }
                if (saveError) {
                    Text(
                        stringResource(R.string.provider_save_failed),
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = StatusError,
                    )
                }
            }
            items(source.models, key = { "model:${it.id}" }) { model ->
                val checked = model.id in selected
                val onToggle = {
                    selected = if (checked) selected - model.id else selected + model.id
                }
                BasicComponent(
                    title = model.displayName,
                    summary = model.modelId.takeUnless { it == model.displayName },
                    enabled = !busy,
                    onClick = onToggle,
                    endActions = {
                        Checkbox(
                            state = if (checked) ToggleableState.On else ToggleableState.Off,
                            enabled = !busy,
                            onClick = onToggle.takeUnless { busy },
                        )
                    },
                )
            }
        }
        item("bottom") { PageBottomSpacer() }
    }
}

private fun OpenCodeImportError.stringRes(): Int = when (this) {
    OpenCodeImportError.INVALID_JSON -> R.string.opencode_import_invalid_json
    OpenCodeImportError.NO_RESPONSES_PROVIDERS -> R.string.opencode_import_no_provider
    OpenCodeImportError.INVALID_PROVIDER, OpenCodeImportError.INVALID_MODEL -> R.string.opencode_import_invalid_provider
    OpenCodeImportError.CONFLICTING_MODEL -> R.string.opencode_import_conflicting_model
    OpenCodeImportError.INVALID_HEADERS -> R.string.opencode_import_invalid_headers
    OpenCodeImportError.UNSUPPORTED_STORAGE -> R.string.opencode_import_unsupported_storage
}

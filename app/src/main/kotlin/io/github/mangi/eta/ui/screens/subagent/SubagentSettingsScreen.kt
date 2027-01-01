package io.github.mangi.eta.ui.screens.subagent

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.R
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.SubagentSettings
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.OptionalModelPickerContent
import io.github.mangi.eta.ui.components.PreferenceGroupItem
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun SubagentSettingsScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val agentPrefs = remember { Prefs.localAgentPreferences() }
    val defaultEnabled = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_SUBAGENT_ENABLED)
    var subagentEnabled by remember(agentPrefs) {
        mutableStateOf(agentPrefs?.getBoolean(Prefs.Keys.AGENT_SUBAGENT_ENABLED, defaultEnabled) ?: defaultEnabled)
    }
    val commanderDefault = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_COMMANDER_ENABLED)
    var commanderEnabled by remember(agentPrefs) {
        mutableStateOf(agentPrefs?.getBoolean(Prefs.Keys.AGENT_COMMANDER_ENABLED, commanderDefault) ?: commanderDefault)
    }
    val teachingDefault = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_TEACHING_ENABLED)
    var teachingEnabled by remember(agentPrefs) {
        mutableStateOf(agentPrefs?.getBoolean(Prefs.Keys.AGENT_TEACHING_ENABLED, teachingDefault) ?: teachingDefault)
    }

    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val subagentSettings by RuntimeConfigRepository.subagentSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = SubagentSettings())

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val resolvedSecondary = remember(providers, subagentSettings.modelId) {
        subagentSettings.modelId?.takeIf { it.isNotBlank() }?.let { id ->
            providers.enabledModel(id)
        }
    }
    val primaryModelName = pickerState.selectedModel?.displayName
    val modelSummary = when {
        resolvedSecondary != null -> {
            val providerDisplayName = BuiltinProviders.defaultNameRes(
                resolvedSecondary.provider.id,
                resolvedSecondary.provider.name,
            )?.let { stringResource(it) } ?: resolvedSecondary.provider.name
            "$providerDisplayName / ${resolvedSecondary.model.displayName}"
        }
        !primaryModelName.isNullOrBlank() -> stringResource(R.string.subagent_settings_follow_primary_named, primaryModelName)
        else -> stringResource(R.string.subagent_settings_follow_primary)
    }

    val effectiveCapabilities = remember(providers, resolvedSecondary, primaryModelId) {
        val target = resolvedSecondary ?: providers.enabledModel(primaryModelId)
        target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        listOf<ReasoningEffort?>(null) + effectiveCapabilities?.selectableEfforts.orEmpty()
    }
    val followDefaultEffortLabel = stringResource(R.string.subagent_settings_reasoning_follow_default)
    val autoEffortLabel = stringResource(R.string.subagent_i18n_reasoning_auto)
    val effortLabels = remember(effortOptions, followDefaultEffortLabel, autoEffortLabel) {
        effortOptions.map { effort ->
            when (effort) {
                null -> followDefaultEffortLabel
                ReasoningEffort.DEFAULT -> autoEffortLabel
                else -> effort.displayName
            }
        }
    }
    val selectedEffortIndex = remember(effortOptions, subagentSettings.reasoningEffort) {
        effortOptions.indexOf(subagentSettings.resolvedReasoningEffort).takeIf { it >= 0 } ?: 0
    }

    val concurrentOptions = remember(subagentSettings.effectiveMaxConcurrent) {
        (SubagentSettings.CONCURRENT_CHOICES + subagentSettings.effectiveMaxConcurrent).distinct().sorted()
    }
    val concurrentLabels = concurrentOptions.map { count ->
        stringResource(R.string.subagent_settings_max_concurrent_item, count)
    }
    val selectedConcurrentIndex = remember(concurrentOptions, subagentSettings.effectiveMaxConcurrent) {
        concurrentOptions.indexOf(subagentSettings.effectiveMaxConcurrent).coerceAtLeast(0)
    }

    val maxStepsOptions = remember(subagentSettings.effectiveMaxSteps) {
        (SubagentSettings.MAX_STEPS_CHOICES + subagentSettings.effectiveMaxSteps).distinct().sorted()
    }
    val maxStepsLabels = maxStepsOptions.map { steps ->
        stringResource(R.string.subagent_settings_max_steps_item, steps)
    }
    val selectedMaxStepsIndex = remember(maxStepsOptions, subagentSettings.effectiveMaxSteps) {
        maxStepsOptions.indexOf(subagentSettings.effectiveMaxSteps).coerceAtLeast(0)
    }

    var showModelSheet by remember { mutableStateOf(false) }

    // 尚未选中可用模型时先展开选项，首次勾选时再把开关与模型一起写入。
    var pendingSelection by rememberSaveable(subagentSettings.allowModelSelection) { mutableStateOf(false) }
    val showAllowedModels = subagentSettings.allowModelSelection || pendingSelection
    val availableIds = remember(pickerState.providerGroups) {
        pickerState.providerGroups.flatMap { group -> group.models.map { it.id } }.toSet()
    }
    val allowedIds = subagentSettings.allowedModelIds.toSet()
    val availableSelection = allowedIds.intersect(availableIds)
    val unavailableIds = (allowedIds - availableIds).toList()

    fun updateSettings(transform: (SubagentSettings) -> SubagentSettings) {
        scope.launch { RuntimeConfigRepository.updateSubagentSettings(transform) }
    }

    fun selectAllowedModel(id: String, checked: Boolean) {
        updateSettings { current ->
            val ids = current.allowedModelIds.toSet()
            val next = if (checked) ids + id else ids - id
            when {
                next.isEmpty() -> current
                next.any { it in availableIds } -> current.copy(allowModelSelection = true, allowedModelIds = next.toList())
                ids.any { it in availableIds } -> current
                else -> current.copy(allowedModelIds = next.toList())
            }
        }
    }

    fun toggleAgentSwitch(key: String, checked: Boolean, apply: (Boolean) -> Unit) {
        val targetPrefs = agentPrefs
        if (targetPrefs != null && targetPrefs.edit().putBoolean(key, checked).commit()) {
            apply(checked)
            Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
            scope.launch {
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
            }
        }
    }

    val onToggleSubagent: (Boolean) -> Unit = { checked ->
        toggleAgentSwitch(Prefs.Keys.AGENT_SUBAGENT_ENABLED, checked) { subagentEnabled = it }
    }

    val onSelectModel: (String?) -> Unit = { modelId ->
        showModelSheet = false
        val target = (modelId?.takeIf { it.isNotBlank() }?.let { providers.enabledModel(it) })
            ?: providers.enabledModel(primaryModelId)
        val newCapabilities = target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        updateSettings { current ->
            val compatibleEffort = current.resolvedReasoningEffort
                ?.takeIf { newCapabilities?.selectableEfforts?.contains(it) == true }
            current.copy(modelId = modelId, reasoningEffort = compatibleEffort?.wireValue)
        }
    }

    val followPrimaryTitle = stringResource(R.string.subagent_settings_follow_primary)
    val followPrimarySubtitle = primaryModelName?.let {
        stringResource(R.string.subagent_settings_follow_primary_current, it)
    } ?: stringResource(R.string.subagent_settings_follow_primary_hint)

    ScaffoldPage(
        title = stringResource(R.string.ui_misc_route_subagents),
        onBack = onBack,
        overlay = {
            GlassBottomSheet(
                show = showModelSheet,
                backdrop = currentGlassOverlayBackdrop(),
                progressiveBlur = false,
                title = stringResource(R.string.subagent_settings_model),
                onDismissRequest = { showModelSheet = false },
                insideMargin = DpSize(0.dp, 0.dp),
            ) { _ ->
                OptionalModelPickerContent(
                    pickerState = pickerState,
                    selectedSecondaryModelId = resolvedSecondary?.model?.id,
                    followTitle = followPrimaryTitle,
                    followSubtitle = followPrimarySubtitle,
                    onSelectModel = onSelectModel,
                )
            }
        },
    ) {
        item(key = "general_group") {
            SmallTitle(stringResource(R.string.subagent_settings_group_general))
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.subagent_settings_enable),
                    checked = subagentEnabled,
                    enabled = agentPrefs != null,
                    onCheckedChange = onToggleSubagent,
                )
                SwitchPreference(
                    title = stringResource(R.string.subagent_settings_commander),
                    summary = stringResource(R.string.subagent_settings_commander_summary),
                    checked = commanderEnabled,
                    enabled = agentPrefs != null && subagentEnabled,
                    onCheckedChange = { checked ->
                        toggleAgentSwitch(Prefs.Keys.AGENT_COMMANDER_ENABLED, checked) {
                            commanderEnabled = it
                        }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.subagent_settings_teaching),
                    summary = stringResource(R.string.subagent_settings_teaching_summary),
                    checked = teachingEnabled,
                    enabled = agentPrefs != null,
                    onCheckedChange = { checked ->
                        toggleAgentSwitch(Prefs.Keys.AGENT_TEACHING_ENABLED, checked) {
                            teachingEnabled = it
                        }
                    },
                )
                ArrowPreference(
                    title = stringResource(R.string.subagent_settings_model),
                    summary = modelSummary,
                    enabled = subagentEnabled,
                    onClick = { showModelSheet = true },
                )
                if (effortOptions.size > 1) {
                    GlassDropdownPreference(
                        title = stringResource(R.string.subagent_settings_reasoning),
                        items = effortLabels,
                        selectedIndex = selectedEffortIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        enabled = subagentEnabled,
                        onSelectedIndexChange = { index ->
                            val chosen = effortOptions.getOrNull(index)
                            updateSettings { it.copy(reasoningEffort = chosen?.wireValue) }
                        },
                    )
                }
            }
        }

        item(key = "limits_group") {
            val dropdownBackdrop = currentGlassOverlayBackdrop()
            SmallTitle(stringResource(R.string.subagent_settings_group_limits))
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                GlassDropdownPreference(
                    title = stringResource(R.string.subagent_settings_depth),
                    summary = stringResource(R.string.subagent_settings_depth_hint),
                    items = (1..3).map { stringResource(R.string.subagent_settings_depth_item, it) },
                    selectedIndex = subagentSettings.effectiveMaxDepth - 1,
                    backdrop = dropdownBackdrop,
                    enabled = subagentEnabled,
                    onSelectedIndexChange = { index ->
                        updateSettings { it.copy(maxDepth = index + 1) }
                    },
                )
                GlassDropdownPreference(
                    title = stringResource(R.string.subagent_settings_max_concurrent),
                    items = concurrentLabels,
                    selectedIndex = selectedConcurrentIndex,
                    backdrop = dropdownBackdrop,
                    enabled = subagentEnabled,
                    onSelectedIndexChange = { index ->
                        val chosen = concurrentOptions.getOrNull(index) ?: SubagentSettings.DEFAULT_MAX_CONCURRENT
                        updateSettings { it.copy(maxConcurrent = chosen) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.subagent_settings_auto_steps),
                    summary = stringResource(R.string.subagent_settings_auto_steps_hint),
                    checked = subagentSettings.autoSteps,
                    enabled = subagentEnabled,
                    onCheckedChange = { checked -> updateSettings { it.copy(autoSteps = checked) } },
                )
                GlassDropdownPreference(
                    title = stringResource(R.string.subagent_settings_max_steps),
                    items = maxStepsLabels,
                    selectedIndex = selectedMaxStepsIndex,
                    backdrop = dropdownBackdrop,
                    enabled = subagentEnabled,
                    onSelectedIndexChange = { index ->
                        val chosen = maxStepsOptions.getOrNull(index) ?: SubagentSettings.DEFAULT_MAX_STEPS
                        updateSettings { it.copy(maxSteps = chosen) }
                    },
                )
            }
            FooterHint(text = stringResource(R.string.subagent_settings_footer_hint))
        }

        item(key = "allowed_models") {
            SmallTitle(stringResource(R.string.subagent_settings_allowed_models))
            GlassCard(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = stringResource(R.string.subagent_settings_choose_model),
                    summary = stringResource(R.string.subagent_settings_choose_model_hint),
                    checked = showAllowedModels,
                    enabled = subagentEnabled,
                    onCheckedChange = { checked ->
                        pendingSelection = checked && availableSelection.isEmpty()
                        if (!pendingSelection) {
                            updateSettings { it.copy(allowModelSelection = checked) }
                        }
                    },
                )
            }
            if (showAllowedModels && subagentEnabled) {
                FooterHint(
                    text = when {
                        availableIds.isEmpty() -> stringResource(R.string.subagent_settings_no_models)
                        availableSelection.isEmpty() -> stringResource(R.string.subagent_settings_pick_first)
                        else -> stringResource(R.string.subagent_settings_picked_count, availableSelection.size)
                    },
                )
            }
        }
        if (showAllowedModels && subagentEnabled) {
            pickerState.providerGroups.forEach { group ->
                item(key = "provider:${group.providerId}") {
                    val title = BuiltinProviders.defaultNameRes(group.providerId, group.providerName)
                        ?.let { stringResource(it) } ?: group.providerName
                    SmallTitle(title)
                }
                itemsIndexed(group.models, key = { _, model -> "allowed:${group.providerId}:${model.id}" }) { index, model ->
                    PreferenceGroupItem(isFirst = index == 0, isLast = index == group.models.lastIndex) {
                        CheckboxPreference(
                            title = model.displayName,
                            summary = model.modelId.takeUnless { it == model.displayName },
                            checked = model.id in allowedIds,
                            enabled = model.id != availableSelection.singleOrNull(),
                            checkboxLocation = CheckboxLocation.End,
                            onCheckedChange = { selectAllowedModel(model.id, it) },
                        )
                    }
                }
            }
            if (unavailableIds.isNotEmpty()) {
                item(key = "unavailable_models") {
                    SmallTitle(stringResource(R.string.subagent_settings_unavailable))
                }
                itemsIndexed(unavailableIds, key = { _, id -> "unavailable:$id" }) { index, id ->
                    PreferenceGroupItem(isFirst = index == 0, isLast = index == unavailableIds.lastIndex) {
                        val savedName = remember(providers, id) {
                            providers.firstNotNullOfOrNull { provider ->
                                provider.models.firstOrNull { it.id == id }?.let { model ->
                                    "${provider.name} / ${model.displayName.ifBlank { model.modelId }}"
                                }
                            }
                        }
                        CheckboxPreference(
                            title = savedName ?: id,
                            checked = true,
                            enabled = allowedIds.size > 1,
                            checkboxLocation = CheckboxLocation.End,
                            onCheckedChange = { selectAllowedModel(id, it) },
                        )
                    }
                }
            }
        }
    }
}

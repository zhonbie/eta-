package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.model.CustomPromptMerger
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.PageScaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 原词页：两条普通自定义指令，开关控制是否在下一次任务开始时注入。
 *
 * 指令一复用既有 customExecutionPrompt 存储，指令二复用既有 cleanroom 存储；
 * 旧 armor 存储不再显示、不再注入，但已存数据不删除。合并上限 4000 字符，
 * 超限时明确提示并禁止保存，避免静默截断。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CustomExecutionPromptScreen(onBack: () -> Unit, onEdit: (String) -> Unit) {
    val prefs = remember { Prefs.localAgentPreferences() }
    var savedOne by remember { mutableStateOf(Prefs.customExecutionPrompt(prefs)) }
    var savedTwo by remember { mutableStateOf(Prefs.cleanroomFramePrompt(prefs)) }
    var draftOne by rememberSaveable { mutableStateOf(savedOne) }
    var draftTwo by rememberSaveable { mutableStateOf(savedTwo) }
    var oneEnabled by remember { mutableStateOf(Prefs.customInstructionOneEnabled(prefs)) }
    var twoEnabled by remember { mutableStateOf(Prefs.customInstructionTwoEnabled(prefs)) }
    var status by remember { mutableStateOf("") }

    val maxChars = Prefs.CUSTOM_EXECUTION_PROMPT_MAX_CHARS
    val oneLength = draftOne.trim().length
    val twoLength = draftTwo.trim().length
    val combinedLength = CustomPromptMerger.combinedLength(draftOne, oneEnabled, draftTwo, twoEnabled)
    val preview = CustomPromptMerger.merge(draftOne, oneEnabled, draftTwo, twoEnabled)
    val overCombinedLimit = combinedLength > maxChars
    val overLimit = overCombinedLimit || oneLength > maxChars || twoLength > maxChars
    val dirtyOne = draftOne.trim() != savedOne
    val dirtyTwo = draftTwo.trim() != savedTwo
    val dirty = dirtyOne || dirtyTwo

    fun toggleOne(enabled: Boolean) {
        if (Prefs.setCustomInstructionOneEnabled(enabled)) {
            oneEnabled = enabled
            status = if (enabled) {
                "指令一已开启，将在下一次任务开始时注入。"
            } else {
                "指令一已关闭，文本保留但不再注入。"
            }
        } else {
            status = "开关保存失败：本地配置尚未就绪。"
        }
    }

    fun toggleTwo(enabled: Boolean) {
        if (Prefs.setCustomInstructionTwoEnabled(enabled)) {
            twoEnabled = enabled
            status = if (enabled) {
                "指令二已开启，将在下一次任务开始时注入。"
            } else {
                "指令二已关闭，文本保留但不再注入。"
            }
        } else {
            status = "开关保存失败：本地配置尚未就绪。"
        }
    }

    fun clearOne() {
        if (Prefs.setCustomExecutionPrompt("")) {
            savedOne = ""
            draftOne = ""
            status = "指令一已清空，不再注入。"
        } else {
            status = "清空失败：本地配置尚未就绪。"
        }
    }

    fun clearTwo() {
        if (Prefs.setCleanroomFramePrompt("")) {
            savedTwo = ""
            draftTwo = ""
            status = "指令二已清空，不再注入。"
        } else {
            status = "清空失败：本地配置尚未就绪。"
        }
    }

    fun save() {
        var failed = false
        if (dirtyOne) {
            val normalized = draftOne.trim()
            if (Prefs.setCustomExecutionPrompt(normalized)) {
                savedOne = normalized
                draftOne = normalized
            } else {
                failed = true
            }
        }
        if (dirtyTwo) {
            val normalized = draftTwo.trim()
            if (Prefs.setCleanroomFramePrompt(normalized)) {
                savedTwo = normalized
                draftTwo = normalized
            } else {
                failed = true
            }
        }
        status = if (failed) {
            "保存失败：本地配置尚未就绪，未保存的修改仍在输入框中。"
        } else {
            "已保存：将在下一次任务开始时按开关注入。"
        }
    }

    PageScaffold(title = "原词", onBack = onBack) { paddingValues, _, sidePadding ->
        Column(
            Modifier.fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = sidePadding)
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                "合并预览",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
                Box(
                    Modifier.fillMaxWidth()
                        .heightIn(min = 96.dp, max = 200.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = preview.ifEmpty {
                            if (!oneEnabled && !twoEnabled && (draftOne.isNotBlank() || draftTwo.isNotBlank())) {
                                "两个开关都已关闭，当前不会注入任何指令。"
                            } else {
                                "暂无注入内容：填写指令并打开开关后，这里会显示实际注入的合并内容。"
                            }
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = if (preview.isEmpty()) {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        } else {
                            MiuixTheme.colorScheme.onSurface
                        },
                    )
                }
            }

            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
                SwitchPreference(
                    title = "指令一",
                    summary = "开启后注入指令一",
                    checked = oneEnabled,
                    onCheckedChange = ::toggleOne,
                    enabled = prefs != null,
                )
                SwitchPreference(
                    title = "指令二",
                    summary = "开启后注入指令二",
                    checked = twoEnabled,
                    onCheckedChange = ::toggleTwo,
                    enabled = prefs != null,
                )
            }

            Text(
                "$combinedLength / $maxChars 字符",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.footnote2,
                color = if (overCombinedLimit) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
            )
            if (overCombinedLimit) {
                Text(
                    "合并内容超出上限 ${combinedLength - maxChars} 字符，预览只显示前 $maxChars 字符；删减后才能保存。",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            if (dirty && !overLimit) {
                Text(
                    "预览包含未保存修改，点保存后下一次任务生效。",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            InstructionInput(
                title = "指令一",
                draft = draftOne,
                length = oneLength,
                maxChars = maxChars,
                clearEnabled = prefs != null && (draftOne.isNotEmpty() || savedOne.isNotEmpty()),
                onDraftChange = { draftOne = it; status = "" },
                onClear = ::clearOne,
            )
            InstructionInput(
                title = "指令二",
                draft = draftTwo,
                length = twoLength,
                maxChars = maxChars,
                clearEnabled = prefs != null && (draftTwo.isNotEmpty() || savedTwo.isNotEmpty()),
                onDraftChange = { draftTwo = it; status = "" },
                onClear = ::clearTwo,
            )

            if (status.isNotEmpty()) {
                Text(
                    status,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MiuixTheme.textStyles.footnote2,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = "保存",
                    enabled = prefs != null && dirty && !overLimit,
                    onClick = ::save,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun InstructionInput(
    title: String,
    draft: String,
    length: Int,
    maxChars: Int,
    clearEnabled: Boolean,
    onDraftChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    val focusRequester = remember(title) { FocusRequester() }
    val exceedsLimit = length > maxChars
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MiuixTheme.textStyles.body2)
        Spacer(Modifier.weight(1f))
        Text(
            "$length / $maxChars",
            style = MiuixTheme.textStyles.footnote2,
            color = if (exceedsLimit) {
                MiuixTheme.colorScheme.error
            } else {
                MiuixTheme.colorScheme.onSurfaceVariantSummary
            },
        )
        TextButton(text = "清空", enabled = clearEnabled, onClick = onClear)
    }
    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
        Box(
            Modifier.fillMaxWidth()
                .heightIn(min = 150.dp, max = 260.dp)
                .clickable(interactionSource = null, indication = null) { focusRequester.requestFocus() }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(Modifier.fillMaxWidth()) {
                if (draft.isEmpty()) {
                    Text(
                        "填写$title（可留空）",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    textStyle = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                )
            }
        }
    }
    if (exceedsLimit) {
        Text(
            "$title 超出 $maxChars 字符上限，删减后才能保存。",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.error,
        )
    }
}

/** 旧编辑路由兼容：统一进入单页原词，不再按 id 分开编辑。 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CustomExecutionPromptEditorScreen(id: String, onBack: () -> Unit) {
    CustomExecutionPromptScreen(onBack = onBack, onEdit = {})
}

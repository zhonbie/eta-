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

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CustomExecutionPromptScreen(onBack: () -> Unit, onEdit: (String) -> Unit) {
    val prefs = remember { Prefs.localAgentPreferences() }
    var draftOne by remember { mutableStateOf(Prefs.customExecutionPrompt(prefs)) }
    var draftTwo by remember { mutableStateOf(Prefs.cleanroomFramePrompt(prefs)) }
    var triggers by remember { mutableStateOf(Prefs.triggerWords(prefs)) }
    var oneEnabled by remember { mutableStateOf(Prefs.customInstructionOneEnabled(prefs)) }
    var twoEnabled by remember { mutableStateOf(Prefs.customInstructionTwoEnabled(prefs)) }
    var status by remember { mutableStateOf("") }
    val combinedLength = CustomPromptMerger.combinedLength(draftOne, oneEnabled, draftTwo, twoEnabled)
    val triggerCount = CustomPromptMerger.triggers(triggers).count()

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
                SwitchPreference(
                    title = "原词提示词",
                    summary = "开启后注入原词提示词",
                    checked = oneEnabled,
                    onCheckedChange = { enabled ->
                        if (Prefs.setCustomInstructionOneEnabled(enabled)) oneEnabled = enabled
                        else status = "开关保存失败"
                    },
                    enabled = prefs != null,
                )
                SwitchPreference(
                    title = "天使提示词",
                    summary = "开启后注入天使提示词",
                    checked = twoEnabled,
                    onCheckedChange = { enabled ->
                        if (Prefs.setCustomInstructionTwoEnabled(enabled)) twoEnabled = enabled
                        else status = "开关保存失败"
                    },
                    enabled = prefs != null,
                )
            }

            Text(
                "$combinedLength 字符 · $triggerCount 条触发词",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            InstructionInput("原词提示词", draftOne, { draftOne = it; status = "" })
            InstructionInput("天使提示词", draftTwo, { draftTwo = it; status = "" })
            InstructionInput("触发词（每行一个）", triggers, { triggers = it; status = "" })
            Text("当前消息包含任一触发词时，使用已开启的提示词。留空不触发。",
                modifier = Modifier.padding(horizontal = 12.dp))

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
                    enabled = prefs != null && draftOne.length <= Prefs.PROMPT_LIMIT && draftTwo.length <= Prefs.PROMPT_LIMIT,
                    onClick = { status = if (Prefs.savePromptFields(draftOne, draftTwo, triggers)) "已保存" else "保存失败" },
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
    onDraftChange: (String) -> Unit,
) {
    val focusRequester = remember(title) { FocusRequester() }
    Text(if (title == "原词提示词" || title == "天使提示词") "$title  ${draft.length} / ${Prefs.PROMPT_LIMIT}" else title, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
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

}

/** 旧编辑路由兼容：统一进入单页原词，不再按 id 分开编辑。 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CustomExecutionPromptEditorScreen(id: String, onBack: () -> Unit) {
    CustomExecutionPromptScreen(onBack = onBack, onEdit = {})
}

package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.PageScaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class PromptField(
    val title: String,
    val read: (android.content.SharedPreferences?) -> String,
    val write: (String) -> Boolean,
)

private fun promptField(id: String): PromptField? = when (id) {
    "legacy" -> PromptField("自定义执行提示词", { Prefs.customExecutionPrompt(it) }, Prefs::setCustomExecutionPrompt)
    "armor" -> PromptField("破甲帧", { Prefs.armorFramePrompt(it) }, Prefs::setArmorFramePrompt)
    "cleanroom" -> PromptField("净室帧", { Prefs.cleanroomFramePrompt(it) }, Prefs::setCleanroomFramePrompt)
    else -> null
}

@Composable
internal fun CustomExecutionPromptScreen(onBack: () -> Unit, onEdit: (String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var refreshVersion by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshVersion++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val (fields, combinedLength) = remember(refreshVersion) {
        val prefs = Prefs.localAgentPreferences()
        val entries = listOf("legacy", "armor", "cleanroom").map { id ->
            val field = requireNotNull(promptField(id))
            id to (field.title to field.read(prefs))
        }
        entries to Prefs.mergedCustomExecutionPromptLength(prefs)
    }
    PageScaffold(title = "自定义提示词", onBack = onBack) { paddingValues, _, sidePadding ->
        Column(
            Modifier.fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = sidePadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                "合并长度：$combinedLength / ${Prefs.CUSTOM_EXECUTION_PROMPT_MAX_CHARS}；总长度超限会截断。",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            fields.forEach { (id, field) ->
                GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
                    Column(Modifier.fillMaxWidth().clickable { onEdit(id) }.padding(16.dp)) {
                        Text(field.first, style = MiuixTheme.textStyles.body2)
                        Text(
                            if (field.second.isBlank()) "未填写" else "已填写",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CustomExecutionPromptEditorScreen(id: String, onBack: () -> Unit) {
    val field = promptField(id)
    if (field == null) {
        PageScaffold(title = "自定义提示词", onBack = onBack) { paddingValues, _, sidePadding ->
            Column(Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = sidePadding)) {
                Text("找不到该提示词，请返回列表重新选择。")
                TextButton(text = "返回", onClick = onBack)
            }
        }
        return
    }
    val prefs = remember { Prefs.localAgentPreferences() }
    var saved by remember(id, prefs) { mutableStateOf(field.read(prefs)) }
    var draft by rememberSaveable(id) { mutableStateOf(saved) }
    var status by remember(id) { mutableStateOf("") }
    val maxChars = Prefs.CUSTOM_EXECUTION_PROMPT_MAX_CHARS
    val focusRequester = remember(id) { FocusRequester() }
    val draftLength = draft.trim().length
    val exceedsLimit = draftLength > maxChars

    fun persist(value: String) {
        val normalized = value.trim().take(maxChars)
        if (field.write(normalized)) {
            saved = normalized
            draft = normalized
            status = if (normalized.isEmpty()) "已清空：该项不再注入。" else "已保存：将在下一次任务开始时注入。"
        } else {
            status = "保存失败：本地配置尚未就绪。"
        }
    }

    PageScaffold(
        title = field.title,
        onBack = onBack,
    ) { paddingValues, _, sidePadding ->
        Column(
            Modifier.fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = sidePadding)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            GlassCard(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Box(
                    Modifier.fillMaxSize()
                        .clickable(interactionSource = null, indication = null) { focusRequester.requestFocus() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Box(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = 1.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it; status = "" },
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                            textStyle = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text(
                    "$draftLength / $maxChars",
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (exceedsLimit) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                if (exceedsLimit) Text(
                    "超出 $maxChars 字符上限，保存时将截断为前 $maxChars 字符。",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.error,
                )
                if (status.isNotEmpty()) Text(status, style = MiuixTheme.textStyles.footnote2)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        text = "清空",
                        enabled = prefs != null && (draft.isNotEmpty() || saved.isNotEmpty()),
                        onClick = { persist("") },
                    )
                    TextButton(
                        text = "保存",
                        enabled = prefs != null && draft.trim() != saved,
                        onClick = { persist(draft) },
                    )
                }
            }
        }
    }
}

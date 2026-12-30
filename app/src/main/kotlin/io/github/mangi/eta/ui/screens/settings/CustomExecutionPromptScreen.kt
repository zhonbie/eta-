package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「设置 → 内置功能 → 自定义执行提示词」。
 *
 * 用户可输入、保存、清空一段多行文本；保存后由 [Prefs.customExecutionPrompt] 提供给
 * AgentPromptBuilder，在组装系统提示词时追加为独立的「用户自定义执行提示」段落。
 * 清空即恢复默认（空串），不再注入。
 */
@Composable
internal fun CustomExecutionPromptScreen(
    onBack: () -> Unit,
) {
    val agentPrefs = remember { Prefs.localAgentPreferences() }
    var savedPrompt by remember(agentPrefs) { mutableStateOf(Prefs.customExecutionPrompt(agentPrefs)) }
    var draft by remember(savedPrompt) { mutableStateOf(savedPrompt) }
    var status by remember { mutableStateOf("") }
    val maxChars = Prefs.CUSTOM_EXECUTION_PROMPT_MAX_CHARS
    val exceedsLimit = draft.trim().length > maxChars

    fun persist(value: String) {
        val normalized = value.trim().take(maxChars)
        if (Prefs.setCustomExecutionPrompt(normalized)) {
            savedPrompt = normalized
            draft = normalized
            status = if (normalized.isEmpty()) {
                "已清空：自定义执行提示词不再注入。"
            } else {
                "已保存：将在下一次任务开始时注入系统提示词。"
            }
        } else {
            status = "保存失败：本地配置尚未就绪。"
        }
    }

    ScaffoldPage(
        title = "自定义执行提示词",
        onBack = onBack,
        modifier = Modifier.imePadding(),
    ) {
        item(key = "custom_prompt_editor") {
            SmallTitle("自定义执行提示词")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SettingsTextField(
                        label = "执行提示词",
                        value = draft,
                        singleLine = false,
                        enabled = agentPrefs != null,
                        onChange = {
                            draft = it
                            status = ""
                        },
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${draft.length} / $maxChars",
                            style = MiuixTheme.textStyles.footnote2,
                            color = if (exceedsLimit) {
                                MiuixTheme.colorScheme.error
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                text = "清空",
                                enabled = agentPrefs != null && (draft.isNotEmpty() || savedPrompt.isNotEmpty()),
                                onClick = { persist("") },
                                minHeight = 36.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            )
                            TextButton(
                                text = "保存",
                                enabled = agentPrefs != null && draft.trim() != savedPrompt,
                                onClick = { persist(draft) },
                                minHeight = 36.dp,
                                insideMargin = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                        }
                    }
                    if (exceedsLimit) {
                        Text(
                            text = "超出 $maxChars 字符上限，保存时将截断为前 $maxChars 字符。",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (status.isNotEmpty()) {
                        Text(
                            text = status,
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            FooterHint(
                text = "提示词会在模型执行任务时追加到系统提示词末尾（标题「用户自定义执行提示」），仅补充执行偏好，不会覆盖工具、权限与安全边界说明。留空或清空即不注入。",
            )
        }
    }
}

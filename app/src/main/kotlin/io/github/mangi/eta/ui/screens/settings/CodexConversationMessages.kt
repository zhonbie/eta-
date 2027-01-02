package io.github.mangi.eta.ui.screens.settings

import io.github.mangi.eta.agent.terminal.CodexItem
import io.github.mangi.eta.agent.terminal.CodexItemState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.TokenUsageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.UserMessageUi

/** Codex 只负责协议转换，排版、工具折叠、复制和滚动由 Eta 消息列表统一维护。 */
internal fun List<CodexItem>.toConversationMessages(running: Boolean): List<AgentChatMessageUi> = map { item ->
    val streaming = running && item.state == CodexItemState.Running
    when {
        item.isMessage && !item.isReply -> UserMessageUi(item.id, item.text, images = item.images)
        item.isReply -> AgentMessageUi(item.id, item.text, isStreaming = streaming, usage = item.reply?.usage?.let {
            TokenUsageUi(inputTokens = it.input, outputTokens = it.output, cachedTokens = it.cached,
                reasoningTokens = it.reasoning, cacheWriteTokens = it.cacheWrite)
        })
        item.isThinking -> ThinkingMessageUi(item.id, item.text, isStreaming = streaming, collapsed = !streaming)
        else -> ToolActivityMessageUi(
            id = item.id,
            toolName = item.toolName ?: if (item.filePayload != null) "present_file" else item.title,
            status = when (item.state) {
                CodexItemState.Running -> if (running) ToolActivityStatusUi.Running else ToolActivityStatusUi.Unknown
                CodexItemState.Completed -> ToolActivityStatusUi.Success
                CodexItemState.Failed -> ToolActivityStatusUi.Failed
                CodexItemState.Unknown -> if (item.filePayload != null) ToolActivityStatusUi.Success else ToolActivityStatusUi.Unknown
            },
            argumentsSummary = item.title,
            command = item.filePayload ?: item.command,
            resultSummary = item.text,
        )
    }
}

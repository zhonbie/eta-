package io.github.mangi.eta.ui.components.chat

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.RunTraceMessageUi
import io.github.mangi.eta.ui.model.SuggestionChipsMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi

/**
 * 对话渲染投影层（候选2增量深化）：一行消息 = 密封 [MessageRowUi]（消息本体 +
 * 展示选项）+ [MessageRowActions]（回调集合）。调用方不再给 ChatMessageItem
 * 传二十多个散参；渲染内部仍走原有分支，行为不变。
 */

/** 一行消息的展示选项，默认值与旧 ChatMessageItem 入口一致。 */
@Immutable
internal data class MessageRowOptions(
    val modifier: Modifier = Modifier,
    val compact: Boolean = false,
    val assistantOverlay: Boolean = false,
    val retainedStreamingState: StreamingMarkdownState? = null,
    val showBrowserShortcut: Boolean = false,
    val showCopyAction: Boolean = true,
    val showMessageActions: Boolean = false,
    val showBranchAction: Boolean = false,
    val messageActionsEnabled: Boolean = true,
    val isEditing: Boolean = false,
    val modelId: String? = null,
    val modelDisplayName: String? = null,
    val isFinalResult: Boolean = false,
    val showModelWithoutUsage: Boolean = false,
)

/** 一行消息可触发的回调；缺省全部无操作，与旧入口默认参数一致。 */
internal class MessageRowActions(
    val onSuggestionClick: (String) -> Unit = {},
    val onRunTraceClick: () -> Unit = {},
    val onOpenBrowser: () -> Unit = {},
    val onEditMessage: (String) -> Unit = {},
    val onDeleteMessage: (String) -> Unit = {},
    val onRegenerateMessage: (String) -> Unit = {},
    val onBranchMessage: (String) -> Unit = {},
    val onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    val onEditGeneratedImage: ((String) -> Unit)? = null,
)

/** 密封投影：每种消息一行，类型在投影时定死，渲染层可穷举分发。 */
internal sealed interface MessageRowUi {
    val message: AgentChatMessageUi
    val options: MessageRowOptions
    val id: String get() = message.id

    data class User(
        override val message: UserMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class Agent(
        override val message: AgentMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class SystemNotice(
        override val message: SystemNoticeMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class Thinking(
        override val message: ThinkingMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class RunTrace(
        override val message: RunTraceMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class ToolActivity(
        override val message: ToolActivityMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class ToolSummary(
        override val message: ToolSummaryMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi

    data class SuggestionChips(
        override val message: SuggestionChipsMessageUi,
        override val options: MessageRowOptions = MessageRowOptions(),
    ) : MessageRowUi
}

/** 把消息本体投影成一行；展示选项由调用方按当前会话状态组装。 */
internal fun AgentChatMessageUi.toMessageRowUi(
    options: MessageRowOptions = MessageRowOptions(),
): MessageRowUi = when (this) {
    is UserMessageUi -> MessageRowUi.User(this, options)
    is AgentMessageUi -> MessageRowUi.Agent(this, options)
    is SystemNoticeMessageUi -> MessageRowUi.SystemNotice(this, options)
    is ThinkingMessageUi -> MessageRowUi.Thinking(this, options)
    is RunTraceMessageUi -> MessageRowUi.RunTrace(this, options)
    is ToolActivityMessageUi -> MessageRowUi.ToolActivity(this, options)
    is ToolSummaryMessageUi -> MessageRowUi.ToolSummary(this, options)
    is SuggestionChipsMessageUi -> MessageRowUi.SuggestionChips(this, options)
}

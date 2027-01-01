package io.github.mangi.eta.ui.components.chat

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.agent.subagent.SubagentRun
import io.github.mangi.eta.agent.subagent.SubagentRunStatus
import io.github.mangi.eta.agent.subagent.SubagentStopReason
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi

/**
 * 子智能体卡片的展示投影（架构深化候选5）：行渲染只吃这一份密封结果，
 * 不再自己拿快照状态字符串与工具消息状态做交叉比对。副标题是密封描述符，
 * 本地化文案仍由 Composable 按当前语言取 stringResource。
 */
@Immutable
internal data class SubagentCardUi(
    val run: SubagentRun,
    val phase: Phase,
    val title: String,
    val subtitle: Subtitle,
) {
    enum class Phase { Queued, Running, Cancelled, Failed, Completed }

    val running: Boolean get() = phase == Phase.Queued || phase == Phase.Running
    val queued: Boolean get() = phase == Phase.Queued
    val cancelled: Boolean get() = phase == Phase.Cancelled
    val failed: Boolean get() = phase == Phase.Failed

    @Immutable
    sealed interface Subtitle {
        data class CurrentAction(val text: String) : Subtitle
        data object Queued : Subtitle
        data class ThinkingRound(val rounds: Int) : Subtitle
        data class StepsExecuted(val toolSteps: Int) : Subtitle
        data object Running : Subtitle
        data class StoppedWithTools(val toolSteps: Int) : Subtitle
        data object Stopped : Subtitle
        data class ErrorFirstLine(val text: String) : Subtitle
        data class Outcome(val text: String) : Subtitle
        data object Incomplete : Subtitle
        data object LimitReached : Subtitle
        data class CompletedWithTools(val toolSteps: Int) : Subtitle
        data object Completed : Subtitle
    }
}

/**
 * 把运行聚合 + 父工具消息状态投影成卡片。判定顺序与旧行内逻辑逐字一致：
 * 父消息 Running 优先；非运行且快照已取消、或父状态未知且快照未完成/未失败
 * 视为已停止；其余父失败或快照失败视为失败。
 */
internal fun SubagentRun.toCardUi(message: ToolActivityMessageUi): SubagentCardUi {
    val snapshot = snapshot
    val messageRunning = message.status == ToolActivityStatusUi.Running
    val phase = when {
        messageRunning && status is SubagentRunStatus.Queued -> SubagentCardUi.Phase.Queued
        messageRunning -> SubagentCardUi.Phase.Running
        status is SubagentRunStatus.Cancelled ||
            (
                message.status == ToolActivityStatusUi.Unknown &&
                    status !is SubagentRunStatus.Completed &&
                    status !is SubagentRunStatus.Failed
                ) -> SubagentCardUi.Phase.Cancelled
        message.status == ToolActivityStatusUi.Failed ||
            status is SubagentRunStatus.Failed -> SubagentCardUi.Phase.Failed
        else -> SubagentCardUi.Phase.Completed
    }
    val subtitle = when (phase) {
        SubagentCardUi.Phase.Queued ->
            snapshot.currentAction.takeIf { it.isNotBlank() }
                ?.let(SubagentCardUi.Subtitle::CurrentAction)
                ?: SubagentCardUi.Subtitle.Queued
        SubagentCardUi.Phase.Running -> when {
            snapshot.rounds > 0 -> SubagentCardUi.Subtitle.ThinkingRound(snapshot.rounds)
            snapshot.currentAction.isNotBlank() ->
                SubagentCardUi.Subtitle.CurrentAction(snapshot.currentAction)
            snapshot.toolStepCount > 0 ->
                SubagentCardUi.Subtitle.StepsExecuted(snapshot.toolStepCount)
            else -> SubagentCardUi.Subtitle.Running
        }
        SubagentCardUi.Phase.Cancelled ->
            if (snapshot.toolStepCount > 0) {
                SubagentCardUi.Subtitle.StoppedWithTools(snapshot.toolStepCount)
            } else {
                SubagentCardUi.Subtitle.Stopped
            }
        SubagentCardUi.Phase.Failed ->
            snapshot.error?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
                ?.let(SubagentCardUi.Subtitle::ErrorFirstLine)
                ?: message.outcomeLine()?.let(SubagentCardUi.Subtitle::Outcome)
                ?: SubagentCardUi.Subtitle.Incomplete
        SubagentCardUi.Phase.Completed -> when {
            stopReason is SubagentStopReason.MaxSteps -> SubagentCardUi.Subtitle.LimitReached
            snapshot.toolStepCount > 0 ->
                SubagentCardUi.Subtitle.CompletedWithTools(snapshot.toolStepCount)
            else -> message.outcomeLine()?.let(SubagentCardUi.Subtitle::Outcome)
                ?: SubagentCardUi.Subtitle.Completed
        }
    }
    return SubagentCardUi(
        run = this,
        phase = phase,
        title = snapshot.description.ifBlank {
            message.argumentsSummary.ifBlank { "子智能体" }
        },
        subtitle = subtitle,
    )
}

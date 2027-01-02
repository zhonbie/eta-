package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentModelFailure
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent

/** 管理可替换的模型上下文；持久快照先提交，运行 transcript 始终追加。 */
internal class AgentContextSession(
    private val config: AgentModelClient.ModelConfig,
    private val messages: MutableList<AgentMessage>,
    private val systemCount: Int,
    private val operationId: String,
    private val provider: AgentProviderClient,
    private val runController: AgentRunController,
    private val onEvent: (AgentEvent) -> Unit,
    private val onContextSnapshot: (AgentContextSnapshot) -> Unit,
    private val transcriptSize: () -> Int = { 0 },
    private val roleplay: Boolean = false,
    private val mainToolsProvider: () -> List<AgentToolDefinition> = ::emptyList,
    private val mainSessionId: String = operationId,
    private val toolResultImagesProvider: () -> Map<String, List<AgentModelClient.ModelImage>> = ::emptyMap,
    private val messageProjector: ((List<AgentMessage>) -> List<AgentMessage>)? = null,
    private val enableCacheReuse: Boolean = false,
    private val subagentsDigestProvider: (() -> String)? = null,
    private val onCompacted: () -> Unit = {},
    private val summaryRetry: io.github.mangi.eta.agent.model.provider.AgentModelRetry =
        AgentContextSummarizer.defaultRetry(),
) {
    private val contextWindow = config.knownContextWindow
    private var inputTokens: Int? = null
    // 上次自动压缩失败/无缩小发生时的历史量级；历史没明显长大前不再反复压。
    private var lastFailedHistoryTokens: Int? = null
    private var compacted = false
    private var consumedSupplementCount = 0
    private var consumedUserTurns = (systemCount until messages.size).sumOf { index ->
        when (val message = messages[index]) {
            is AgentMessage.User -> 1
            is AgentMessage.Assistant -> message.summaryMeta?.compactedUserTurns ?: 0
            is AgentMessage.System,
            is AgentMessage.ToolResult,
            -> 0
        }
    }
    private var committedSnapshot: AgentContextSnapshot? = null

    fun snapshot(): AgentContextSnapshot? = committedSnapshot

    fun observeInputTokens(tokens: Int?) {
        inputTokens = tokens?.takeIf { it >= 0 }
    }

    fun userAppended() {
        consumedUserTurns++
        consumedSupplementCount++
    }

    private fun publishSnapshot(candidate: List<AgentMessage> = messages) {
        if (!compacted) return
        val snapshot = createSnapshot(candidate)
        snapshot.encode()
        onContextSnapshot(snapshot)
        committedSnapshot = snapshot
    }

    private fun createSnapshot(candidate: List<AgentMessage>): AgentContextSnapshot {
        val history = durableHistory(candidate)
        return AgentContextSnapshot(
            operationId = operationId,
            messages = history,
            coveredUserTurns = history.sumOf { it.compactedUserTurns },
            consumedUserTurns = consumedUserTurns,
            consumedSupplementCount = consumedSupplementCount,
            consumedTranscriptMessages = transcriptSize(),
        )
    }

    fun compact(force: Boolean = false, final: Boolean = false, retainRecentTail: Boolean = true) {
        if (!force && !config.autoCompactionEnabled && !compacted) return
        val before = inputTokens
        if (SignedToolContext.hasPendingResponse(messages)) {
            if (force) {
                throw SignedToolContext.compactionFailure(messages)
            }
            return
        }
        // 触发看「可压缩的历史」量级，不看总输入：总输入含系统提示+工具目录
        // （普通对话就两万多），按总输入触发会让第一轮短对话就误压缩、摘要
        // 缩不小还每轮重试。历史本身攒到阈值才压：min(窗口 45%, 1.6 万)
        // （下限 8 千），窗口未知按 1.6 万；且至少要有几条完整历史。
        val triggerTokens = contextWindow
            ?.let { window -> minOf((window * TRIGGER_RATIO).toInt(), TRIGGER_MAX_TOKENS) }
            ?.coerceAtLeast(TRIGGER_MIN_TOKENS)
            ?: TRIGGER_MAX_TOKENS
        val historyTokens = if (!force && config.autoCompactionEnabled) estimatedHistoryTokens() else 0
        val historyCount = messages.size - systemCount
        val failedAt = lastFailedHistoryTokens
        val suppressedAfterFailure = failedAt != null &&
            historyTokens < failedAt + maxOf(failedAt / 2, FAILURE_RETRY_GROWTH_TOKENS)
        if (!force && (!config.autoCompactionEnabled ||
                historyTokens < triggerTokens ||
                historyCount < MIN_HISTORY_MESSAGES ||
                suppressedAfterFailure)
        ) {
            try {
                publishSnapshot()
            } catch (failure: Exception) {
                runController.throwIfCancelled()
                if (!final) throw failure
                committedSnapshot = createSnapshot(messages)
                if (!config.autoCompactionEnabled) return
                onEvent(
                    AgentEvent.ContextCompaction(
                        operationId = operationId,
                        phase = AgentEvent.ContextCompaction.PHASE_FAILED,
                        tokensBefore = before,
                        reasonCode = "CONTEXT_CHECKPOINT_FAILED",
                    ),
                )
            }
            return
        }
        val operation = java.util.UUID.randomUUID().toString()
        onEvent(AgentEvent.ContextCompaction(operation, AgentEvent.ContextCompaction.PHASE_STARTED, before))
        try {
            val outcome = AgentContextCompactor(
                config = config,
                provider = provider,
                controller = runController,
                roleplay = roleplay,
                mainTools = mainToolsProvider(),
                mainSessionId = mainSessionId,
                mainToolResultImages = toolResultImagesProvider(),
                messageProjector = messageProjector,
                enableCacheReuse = enableCacheReuse,
                subagentsDigestProvider = subagentsDigestProvider,
                summaryRetry = summaryRetry,
            ).compactWithOutcome(
                messages,
                systemCount,
                retainRecentTail = retainRecentTail,
            )
            val candidate = outcome.messages
            runController.throwIfCancelled()
            val wasCompacted = compacted
            compacted = true
            try {
                publishSnapshot(candidate)
            } catch (failure: Exception) {
                compacted = wasCompacted
                throw failure
            }
            messages.clear()
            messages.addAll(candidate)
            inputTokens = null
            lastFailedHistoryTokens = null
            onCompacted()
            onEvent(
                AgentEvent.ContextCompaction(
                    operationId = operation,
                    phase = AgentEvent.ContextCompaction.PHASE_COMPLETED,
                    tokensBefore = before,
                    usage = outcome.usage,
                    archiveId = outcome.archiveId,
                    summaryText = outcome.summaryText,
                    coveredUserTurns = outcome.coveredUserTurns,
                ),
            )
        } catch (failure: Exception) {
            runController.throwIfCancelled()
            val modelFailure = failure as? AgentModelFailure
            if (!force) {
                // 记下失败时的历史量级，历史明显长大前不反复压缩。
                lastFailedHistoryTokens = historyTokens
            }
            // 自动压缩「摘要缩不小/没有可压缩批次」是预期内的跳过，不弹红字
            // 吓用户；手动压缩（force）仍如实报告失败。
            val silentSkip = !force && modelFailure?.code in setOf(
                "CONTEXT_NO_REDUCTION",
                "CONTEXT_NOT_COMPACTABLE",
            )
            if (!silentSkip) {
                onEvent(
                    AgentEvent.ContextCompaction(
                        operationId = operation,
                        phase = AgentEvent.ContextCompaction.PHASE_FAILED,
                        tokensBefore = before,
                        reasonCode = modelFailure?.code ?: "CONTEXT_SUMMARY_FAILED",
                        errorDetail = modelFailure?.message.orEmpty(),
                    ),
                )
            }
            if (!final) throw failure
            // 已完成的回答仍成功交付；完整快照随终态 outbox 保存，不依赖先前检查点写入成功。
            committedSnapshot = createSnapshot(messages)
        }
    }

    /**
     * 可压缩历史的 token 量级估算（系统提示不计）：按正文字符数粗估，
     * 中文约 1 字 1 token、英文约 4 字符 1 token，取保守的 /1.5。
     * 只用于触发判断，不要求精确。
     */
    private fun estimatedHistoryTokens(): Int {
        var chars = 0
        for (index in systemCount until messages.size) {
            val message = messages[index]
            chars += when (message) {
                is AgentMessage.User -> message.parts.sumOf { part ->
                    (part as? AgentUserContentPart.Text)?.text?.length ?: 0
                } + message.screenContext.length
                is AgentMessage.Assistant -> message.textContent.length +
                    message.toolCalls.sumOf { it.argumentsJson.length + it.name.length }
                is AgentMessage.ToolResult -> message.content.length
                is AgentMessage.System -> message.content.length
            }
        }
        return (chars / 1.5).toInt()
    }

    private fun durableHistory(source: List<AgentMessage>): List<AgentModelClient.ConversationMessage> {
        val durable = source.subList(systemCount, source.size)
            .filterNot { it is AgentMessage.User && it.isTransientObservation }
        return AgentConversationCodec.transcript(durable, 0)
    }

    private companion object {
        const val TRIGGER_RATIO = 0.45
        const val TRIGGER_MAX_TOKENS = 16_000
        const val TRIGGER_MIN_TOKENS = 8_000
        // 历史太少（短对话）不压缩：至少几条完整往来才有可折叠内容。
        const val MIN_HISTORY_MESSAGES = 4
        // 压缩失败后，历史至少再长这么多 token 才允许自动重试。
        const val FAILURE_RETRY_GROWTH_TOKENS = 8_000
    }
}

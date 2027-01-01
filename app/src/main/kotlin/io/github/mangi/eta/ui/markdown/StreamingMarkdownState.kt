package io.github.mangi.eta.ui.markdown

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Composable 每轮喂给状态机的输入；时序编排全部在 [StreamingMarkdownState] 内。 */
internal data class StreamingMarkdownBinding(
    val content: String,
    val isStreaming: Boolean,
    val style: MarkdownInlineStyle,
    val revealEnabled: Boolean,
)

/** 列表按消息身份保留会话，条目重新挂载时接用已有解析和显现进度。 */
internal class StreamingMarkdownState {
    private var attachedContentCount by mutableIntStateOf(0)
    val isAttachedToContent: Boolean get() = attachedContentCount > 0
    var revealedContent by mutableStateOf<String?>(null)
    private val parserSession = StreamingGfmParserSession()
    val revealCoordinator = SmoothTextRevealCoordinator().apply { pauseAnimationsAndCatchUp() }
    val restoreState = StreamingMarkdownRestoreState()
    val parseTargets = Channel<StreamingMarkdownTarget>(Channel.CONFLATED)
    var snapshot by mutableStateOf<StreamingGfmSnapshot?>(null)

    private val bindingState = MutableStateFlow<StreamingMarkdownBinding?>(null)

    /** 当前全文终态快照完成排版、且显现动画排空后为 true；Composable 只订阅它。 */
    var revealComplete by mutableStateOf(false)
        private set

    fun attachContent() {
        attachedContentCount += 1
    }

    fun detachContent() {
        check(attachedContentCount > 0)
        attachedContentCount -= 1
    }

    /**
     * 绑定最新输入（架构深化候选7）：新目标覆盖未开始的旧目标；流式中立即
     * 把完成标记打回 false，与旧 LaunchedEffect(content, isStreaming) 一致。
     */
    fun bind(
        content: String,
        isStreaming: Boolean,
        style: MarkdownInlineStyle,
        revealEnabled: Boolean,
    ) {
        val next = StreamingMarkdownBinding(content, isStreaming, style, revealEnabled)
        if (bindingState.value == next) return
        bindingState.value = next
        if (isStreaming) revealComplete = false
        parseTargets.trySend(StreamingMarkdownTarget(content, isStreaming, style))
    }

    /** 页面恢复：暂停补播并以当前绑定内容为恢复基线。 */
    fun onResume() {
        revealCoordinator.pauseAnimationsAndCatchUp()
        bindingState.value?.let { restoreState.begin(it.content) }
    }

    /** 页面暂停/销毁：作废恢复基线并追平显现。 */
    fun onPause() {
        restoreState.pause()
        revealCoordinator.pauseAnimationsAndCatchUp()
    }

    /** 恢复基线对应的文档真正排版后才开放增量动画，解析耗时不受帧数限制。 */
    fun onLayout(renderedContent: String) {
        val binding = bindingState.value ?: return
        if (restoreState.completeLayout(
                generation = restoreState.generation,
                renderedContent = renderedContent,
                currentContent = binding.content,
            )
        ) {
            revealCoordinator.resumeAnimationsAfterCatchUp()
        }
    }

    /**
     * 状态机主循环：解析、逐字显现帧时钟、完成判定三条时序线收在一处。
     * Composable 只需 LaunchedEffect(state) { state.runBinding() } 并订阅
     * [snapshot] / [revealComplete]；取消即全部停下。
     */
    suspend fun runBinding(): Unit = coroutineScope {
        launch { parseUpdates() }
        launch {
            bindingState
                .map { it?.revealEnabled == true }
                .distinctUntilChanged()
                .collectLatest { revealEnabled ->
                    if (revealEnabled) revealCoordinator.runFrameClock()
                }
        }
        launch {
            combine(bindingState, snapshotFlow { snapshot }) { binding, snap ->
                binding to snap
            }.collectLatest { (binding, snap) ->
                if (binding == null) return@collectLatest
                if (!isStreamingMarkdownTargetComplete(
                        binding.content,
                        binding.isStreaming,
                        snap?.originalSource,
                        snap?.isComplete == true,
                    )
                ) {
                    revealComplete = false
                    return@collectLatest
                }
                // 等终态文档完成组合与排版后，再等待尾部字符的显现收口。
                withFrameNanos { }
                if (binding.revealEnabled && !revealCoordinator.drained.value) {
                    revealCoordinator.drained.filter { it }.first()
                }
                val current = bindingState.value
                if (current != null && isStreamingMarkdownTargetComplete(
                        current.content,
                        current.isStreaming,
                        snap?.originalSource,
                        snap?.isComplete == true,
                    )
                ) {
                    revealComplete = true
                }
            }
        }
    }

    suspend fun parseUpdates() = consumeStreamingMarkdownTargets(
        targets = parseTargets,
        parse = { target ->
            withContext(Dispatchers.Default) {
                parserSession.parse(target.content, isComplete = !target.isStreaming, style = target.style)
            }
        },
        publish = { snapshot = it },
    )
}

internal data class StreamingMarkdownTarget(
    val content: String,
    val isStreaming: Boolean,
    val style: MarkdownInlineStyle = MarkdownInlineStyle.Default,
)

internal suspend fun consumeStreamingMarkdownTargets(
    targets: ReceiveChannel<StreamingMarkdownTarget>,
    parse: suspend (StreamingMarkdownTarget) -> StreamingGfmSnapshot,
    publish: (StreamingGfmSnapshot) -> Unit,
) {
    var target = targets.receiveCatching().getOrNull() ?: return
    while (true) {
        while (true) {
            target = targets.tryReceive().getOrNull() ?: break
        }
        val parsed = parse(target)
        val newerTarget = targets.tryReceive().getOrNull()
        // 追加分片不会使已解析的前缀失效。若每次有新目标就丢弃结果，持续高速流会
        // 饿死显示端；只有上游纠正全文或重新打开终态时，才跳过不再适用的快照。
        if (newerTarget == null ||
            (newerTarget.content.startsWith(parsed.originalSource) &&
                (!parsed.isComplete || newerTarget == target))
        ) {
            publish(parsed)
        }
        target = newerTarget ?: targets.receiveCatching().getOrNull() ?: return
    }
}

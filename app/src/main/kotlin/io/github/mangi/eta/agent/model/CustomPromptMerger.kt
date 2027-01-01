package io.github.mangi.eta.agent.model

/**
 * Combines the two user-authored custom instructions in stable order.
 *
 * Only enabled instructions are included. Blank instructions are skipped, and the
 * merged result preserves both texts.
 */
internal object CustomPromptMerger {
    fun triggers(text: String) = text.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct()
    fun matches(message: String, words: String) = triggers(words).any { message.contains(it, ignoreCase = true) }

    /** Length of the merged text. */
    fun combinedLength(
        first: String,
        firstEnabled: Boolean,
        second: String,
        secondEnabled: Boolean,
    ): Int = combinedText(first, firstEnabled, second, secondEnabled).length

    fun merge(
        first: String,
        firstEnabled: Boolean,
        second: String,
        secondEnabled: Boolean,
    ): String = combinedText(first, firstEnabled, second, secondEnabled)

    private fun combinedText(
        first: String,
        firstEnabled: Boolean,
        second: String,
        secondEnabled: Boolean,
    ): String = listOfNotNull(
        first.takeIf { firstEnabled },
        second.takeIf { secondEnabled },
    )
        .map(String::trim)
        .filter(String::isNotEmpty)
        .joinToString("\n\n")
}

/**
 * 原词会话钉住：触发语义不变（本会话首次命中触发词才注入），但一旦触发，
 * 合并文本在本会话后续每一轮恒定注入，不再随消息是否含触发词时有时无。
 * 原词段位于系统提示末尾，出现/消失会改变请求前缀、击穿历史 KV Cache；
 * 钉住后同会话前缀字节恒定。用户中途改原词并再次触发时以新文本更新钉住值。
 * 内容与字数上限不改；新会话重新按触发词判定。
 */
internal object CustomPromptSessionPin {
    private const val MAX_PINNED_SESSIONS = 64
    private val pinned = LinkedHashMap<String, String>()

    fun resolve(sessionId: String, triggeredText: String): String {
        if (sessionId.isBlank()) return triggeredText
        synchronized(pinned) {
            if (triggeredText.isNotBlank()) {
                pinned[sessionId] = triggeredText
                while (pinned.size > MAX_PINNED_SESSIONS) {
                    pinned.remove(pinned.keys.first())
                }
                return triggeredText
            }
            return pinned[sessionId].orEmpty()
        }
    }
}

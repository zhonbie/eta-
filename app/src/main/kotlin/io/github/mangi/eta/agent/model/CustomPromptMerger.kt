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

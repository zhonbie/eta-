package io.github.mangi.eta.agent.model

/**
 * Combines the two user-authored custom instructions in stable order.
 *
 * Only enabled instructions are included. Blank instructions are skipped, and the
 * merged result is bounded to [MAX_CHARS] characters.
 */
internal object CustomPromptMerger {
    const val MAX_CHARS = 4000

    /** Length of the merged text before the [MAX_CHARS] bound is applied. */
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
    ): String = combinedText(first, firstEnabled, second, secondEnabled).take(MAX_CHARS)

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

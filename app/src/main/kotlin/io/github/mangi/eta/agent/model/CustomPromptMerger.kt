package io.github.mangi.eta.agent.model

/** Combines the three independent user-authored prompt fields in stable runtime order. */
internal object CustomPromptMerger {
    const val MAX_CHARS = 4000

    fun combinedLength(legacy: String, armor: String, cleanroom: String): Int =
        combinedText(legacy, armor, cleanroom).length

    fun merge(legacy: String, armor: String, cleanroom: String): String =
        combinedText(legacy, armor, cleanroom).take(MAX_CHARS)

    private fun combinedText(legacy: String, armor: String, cleanroom: String): String =
        listOf(legacy, armor, cleanroom)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString("\n\n")
}

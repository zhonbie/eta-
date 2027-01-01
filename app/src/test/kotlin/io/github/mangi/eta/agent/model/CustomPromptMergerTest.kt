package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomPromptMergerTest {
    @Test fun allEmptyReturnsEmpty() {
        assertEquals("", CustomPromptMerger.merge("", true, "  \n", true))
    }

    @Test fun trimsFiltersAndKeepsStableFirstSecondOrder() {
        assertEquals("one\n\ntwo", CustomPromptMerger.merge(" one ", true, " two ", true))
        assertEquals("one", CustomPromptMerger.merge(" one ", true, " \n ", true))
        assertEquals("two", CustomPromptMerger.merge(" \n ", true, " two ", true))
    }

    @Test fun disabledInstructionsAreExcludedWithoutDeletingTheirText() {
        assertEquals("two", CustomPromptMerger.merge("one", false, "two", true))
        assertEquals("one", CustomPromptMerger.merge("one", true, "two", false))
        assertEquals("", CustomPromptMerger.merge("one", false, "two", false))
        // Re-enabling restores the same stored text in the same order.
        assertEquals("one\n\ntwo", CustomPromptMerger.merge("one", true, "two", true))
    }

    @Test fun combinedLengthCountsOnlyEnabledInstructions() {
        assertEquals(8, CustomPromptMerger.combinedLength(" one ", true, " two ", true))
        assertEquals(3, CustomPromptMerger.combinedLength(" one ", false, " two ", true))
        assertEquals(3, CustomPromptMerger.combinedLength(" one ", true, " two ", false))
        assertEquals(0, CustomPromptMerger.combinedLength(" one ", false, " two ", false))
    }

    @Test fun sessionPinKeepsTriggeredTextForWholeSession() {
        // 未触发不注入；触发后同会话后续轮次恒定注入同一文本；新会话重新判定。
        assertEquals("", CustomPromptSessionPin.resolve("pin-a", ""))
        assertEquals("原词", CustomPromptSessionPin.resolve("pin-a", "原词"))
        assertEquals("原词", CustomPromptSessionPin.resolve("pin-a", ""))
        assertEquals("", CustomPromptSessionPin.resolve("pin-b", ""))
        // 中途改原词并再次触发，以新文本更新。
        assertEquals("新原词", CustomPromptSessionPin.resolve("pin-a", "新原词"))
        assertEquals("新原词", CustomPromptSessionPin.resolve("pin-a", ""))
        // 空 sessionId 不钉住。
        assertEquals("", CustomPromptSessionPin.resolve("", ""))
    }

    @Test fun combinedOutputPreservesLongInstructions() {
        val atBoundary = CustomPromptMerger.merge("a".repeat(3997), true, "b", true)
        assertEquals(4000, atBoundary.length)
        val overBoundary = CustomPromptMerger.merge("a".repeat(4000), true, "b", true)
        assertEquals(4003, overBoundary.length)
        // 4000 + 2 separator + 1
        assertEquals(4003, CustomPromptMerger.combinedLength("a".repeat(4000), true, "b", true))
        assertTrue(overBoundary.startsWith("a".repeat(4000)))
    }
}

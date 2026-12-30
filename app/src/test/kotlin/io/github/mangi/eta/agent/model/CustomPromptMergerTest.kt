package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomPromptMergerTest {
    @Test fun allEmptyReturnsEmpty() {
        assertEquals("", CustomPromptMerger.merge("", "  \n", ""))
    }

    @Test fun trimsFiltersAndKeepsStableLegacyArmorCleanroomOrder() {
        assertEquals("old\n\narmor\n\nclean", CustomPromptMerger.merge(" old ", " armor ", " clean "))
        assertEquals("old\n\nclean", CustomPromptMerger.merge(" old ", " \n ", " clean "))
    }

    @Test fun legacyOnlyValueIsUnchangedAfterTrim() {
        assertEquals("kept exactly", CustomPromptMerger.merge(" kept exactly ", "", ""))
    }

    @Test fun clearingOneSlotDoesNotChangeTheOtherSlots() {
        val before = CustomPromptMerger.merge("old", "armor", "clean")
        val afterArmorCleared = CustomPromptMerger.merge("old", "", "clean")
        assertEquals("old\n\narmor\n\nclean", before)
        assertEquals("old\n\nclean", afterArmorCleared)
        assertEquals("old\n\narmor\n\nclean", CustomPromptMerger.merge("old", "armor", "clean"))
    }

    @Test fun combinedOutputIsExactlyBoundedTo4000Characters() {
        val atBoundary = CustomPromptMerger.merge("a".repeat(3997), "b", "")
        assertEquals(4000, atBoundary.length)
        val overBoundary = CustomPromptMerger.merge("a".repeat(4000), "b", "c")
        assertEquals(CustomPromptMerger.MAX_CHARS, overBoundary.length)
        // 4000 + 2 + 1 + 2 + 1
        assertEquals(4006, CustomPromptMerger.combinedLength("a".repeat(4000), "b", "c"))
        assertTrue(overBoundary.startsWith("a".repeat(4000)))
    }
}

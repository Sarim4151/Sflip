package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipVisualTextHeuristicsTest {
    @Test
    fun emptyOrInvalidTextHasNoQualityScore() {
        assertEquals(0f, FlipaClipVisualTextHeuristics.qualityScore(" ", IntRect(0, 0, 20, 20)), 0f)
        assertEquals(0f, FlipaClipVisualTextHeuristics.qualityScore("Undo", IntRect(5, 5, 5, 20)), 0f)
    }

    @Test
    fun usefulTextGetsBoundedHeuristicScore() {
        val score = FlipaClipVisualTextHeuristics.qualityScore("Undo", IntRect(10, 10, 70, 35))
        assertTrue(score > 0f)
        assertTrue(score <= 0.85f)
    }

    @Test
    fun commonFlipaClipLabelsReceiveReadOnlyCategories() {
        assertEquals("EDIT_ACTION", FlipaClipVisualTextHeuristics.category("Undo"))
        assertEquals("TIMELINE", FlipaClipVisualTextHeuristics.category("Next Frame"))
        assertEquals("TOOL", FlipaClipVisualTextHeuristics.category("Eraser"))
        assertEquals("TEXT", FlipaClipVisualTextHeuristics.category("unknown label"))
    }
}

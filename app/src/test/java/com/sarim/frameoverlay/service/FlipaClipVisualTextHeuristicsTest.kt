package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun matchingRequiresAnEnabledInteractiveControlAndMatchingLabel() {
        val matching = descriptor("Undo", true, true)
        val disabled = descriptor("Undo", false, true)
        val passive = descriptor("Undo", true, false)
        val match = FlipaClipVisualTextHeuristics.matchAccessibilityLabel("UNDO", listOf(disabled, passive, matching))
        assertEquals("Undo", match?.first)
        assertEquals(0.95f, match?.second ?: 0f, 0f)
    }

    @Test
    fun unrelatedTextDoesNotInventAnAccessibilityMatch() {
        assertNull(FlipaClipVisualTextHeuristics.matchAccessibilityLabel("Unknown", listOf(descriptor("Play", true, true))))
        assertNull(FlipaClipVisualTextHeuristics.matchAccessibilityLabel("x", listOf(descriptor("X", true, true))))
    }

    private fun descriptor(label: String, enabled: Boolean, clickable: Boolean) =
        FlipaClipControlDescriptor(
            key = label, label = label, resourceId = null, className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/0",
            kind = FlipaClipControlKind.BUTTON, bounds = IntRect(0, 0, 40, 40),
            clickable = clickable, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = enabled, focusable = false, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = emptyList(), actionLabels = emptyList()
        )
}

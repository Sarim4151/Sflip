package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipUiCatalogTest {
    @Test
    fun emptyWindowListProducesEmptyNonTruncatedSnapshot() {
        val snapshot = FlipaClipUiCatalog.scanRoots(emptyList())

        assertTrue(snapshot.controls.isEmpty())
        assertEquals(0, snapshot.visitedNodeCount)
        assertFalse(snapshot.truncated)
    }

    @Test
    fun snapshotCountsInteractiveAndUnknownControlsWithoutAndroidRuntimeObjects() {
        val interactive = FlipaClipControlDescriptor(
            key = "undo", label = "Undo", resourceId = "undo", className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/0",
            kind = FlipaClipControlKind.BUTTON, bounds = IntRect(0, 0, 80, 80),
            clickable = true, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = true, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(AccessibilityActionClick),
            actionLabels = listOf("click")
        )
        val unknown = interactive.copy(
            key = "canvas", label = "Unlabelled control", resourceId = null,
            className = "android.view.View", kind = FlipaClipControlKind.UNKNOWN,
            clickable = false, focusable = false, actionIds = emptyList(), actionLabels = emptyList()
        )
        val snapshot = FlipaClipUiSnapshot(
            capturedAtEpochMs = 1L, packageName = "com.vblast.flipaclip",
            controls = listOf(interactive, unknown), visitedNodeCount = 2, truncated = false
        )

        assertEquals(1, snapshot.interactiveControlCount)
        assertEquals(1, snapshot.unknownControlCount)
        assertEquals("com.vblast.flipaclip", snapshot.packageName)
    }

    @Test
    fun toolOptionMatcherFindsOnlyVisibleEnabledActionableRequestedOption() {
        val base = FlipaClipControlDescriptor(
            key = "pencil", label = "Pencil", resourceId = null, className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/1",
            kind = FlipaClipControlKind.TOOL, bounds = IntRect(10, 20, 50, 60),
            clickable = true, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = true, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(AccessibilityActionClick),
            actionLabels = listOf("click")
        )
        fun snapshot(control: FlipaClipControlDescriptor) = FlipaClipUiSnapshot(
            capturedAtEpochMs = 1L, packageName = "com.vblast.flipaclip",
            controls = listOf(control), visitedNodeCount = 1, truncated = false
        )

        assertEquals(base, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base), "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base.copy(enabled = false)), "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base.copy(clickable = false, actionIds = emptyList())), "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base), ""))
    }

    @Test
    fun toolOptionMatcherNormalizesCaseAndSpacingButDoesNotMatchUnrelatedOptions() {
        val control = FlipaClipControlDescriptor(
            key = "soft-pencil", label = "Soft Pencil", resourceId = null, className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/1",
            kind = FlipaClipControlKind.TOOL, bounds = IntRect(10, 20, 50, 60),
            clickable = true, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = true, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(AccessibilityActionClick),
            actionLabels = listOf("click")
        )
        val snapshot = FlipaClipUiSnapshot(1L, "com.vblast.flipaclip", listOf(control), 1, false)

        assertEquals(control, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "soft pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "marker"))
    }
}

private const val AccessibilityActionClick = 16

package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipTimelineStateMatcherTest {
    private fun snapshot(selected: Boolean = false, capturedAt: Long = System.currentTimeMillis()) =
        FlipaClipUiSnapshot(
            capturedAtEpochMs = capturedAt,
            packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
            controls = listOf(
                FlipaClipControlDescriptor(
                    key = "timeline-frame", label = "Frame 1", resourceId = "timeline_frame",
                    className = "android.widget.Button", packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
                    hierarchyPath = "window[0]/timeline/frame[0]", kind = FlipaClipControlKind.FRAME_NAVIGATION,
                    bounds = IntRect(10, 10, 50, 50), clickable = true, longClickable = false,
                    checkable = true, checked = selected, scrollable = false, enabled = true,
                    focusable = true, focused = selected, selected = selected, editable = false,
                    contextClickable = false, dismissable = false, password = false, multiline = false,
                    actionIds = listOf(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK),
                    actionLabels = listOf("click")
                )
            ),
            visitedNodeCount = 1,
            truncated = false
        )

    @Test fun detectsSelectedFrameTransition() {
        val before = FlipaClipTimelineStateMatcher.signature(snapshot(selected = false))
        assertTrue(FlipaClipTimelineStateMatcher.changed(before, snapshot(selected = true)))
    }

    @Test fun rejectsUnchangedTimelineAndEmptyEvidence() {
        val before = FlipaClipTimelineStateMatcher.signature(snapshot(selected = false))
        assertFalse(FlipaClipTimelineStateMatcher.changed(before, snapshot(selected = false)))
        assertFalse(FlipaClipTimelineStateMatcher.changed(emptyList(), snapshot(selected = true)))
    }

    @Test fun rejectsStaleAndForeignSnapshotsAsEvidence() {
        val stale = snapshot(capturedAt = 1L)
        assertTrue(FlipaClipTimelineStateMatcher.signature(stale).isEmpty())
        val before = FlipaClipTimelineStateMatcher.signature(snapshot())
        assertFalse(FlipaClipTimelineStateMatcher.changed(before, stale))
    }

    private fun frame(index: Int, selected: Boolean) = FlipaClipControlDescriptor(
        key = "frame-$index", label = "Frame $index", resourceId = "timeline_frame_$index",
        className = "android.widget.Button", packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[0]/timeline/frame[$index]", kind = FlipaClipControlKind.FRAME_NAVIGATION,
        bounds = IntRect(index * 50, 10, index * 50 + 40, 50), clickable = true,
        longClickable = false, checkable = true, checked = selected, scrollable = false,
        enabled = true, focusable = true, focused = selected, selected = selected, editable = false,
        contextClickable = false, dismissable = false, password = false, multiline = false,
        actionIds = listOf(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK),
        actionLabels = listOf("click")
    )

    private fun frames(vararg controls: FlipaClipControlDescriptor) = FlipaClipUiSnapshot(
        capturedAtEpochMs = System.currentTimeMillis(),
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        controls = controls.toList(), visitedNodeCount = controls.size, truncated = false
    )

    @Test fun addFrameRequiresOneNewSequentiallySelectedFrame() {
        val before = frames(frame(1, true))
        val after = frames(frame(1, false), frame(2, true))
        assertTrue(FlipaClipTimelineStateMatcher.frameAdded(before, after))
    }

    @Test fun addFrameRejectsSelectionOnlyChangeMissingSelectionAndMultiFrameJump() {
        val before = frames(frame(1, true), frame(2, false))
        val selectionOnly = frames(frame(1, false), frame(2, true))
        val notSelected = frames(frame(1, true), frame(2, false), frame(3, false))
        val jump = frames(frame(1, false), frame(2, false), frame(3, false), frame(4, true))
        assertFalse(FlipaClipTimelineStateMatcher.frameAdded(before, selectionOnly))
        assertFalse(FlipaClipTimelineStateMatcher.frameAdded(before, notSelected))
        assertFalse(FlipaClipTimelineStateMatcher.frameAdded(before, jump))
    }

    @Test fun nextFrameNavigationChangesSelectionWithoutChangingInventory() {
        val before = frames(frame(1, true), frame(2, false))
        val after = frames(frame(1, false), frame(2, true))
        assertTrue(FlipaClipTimelineStateMatcher.selectedFrameChanged(before, after))
        assertFalse(FlipaClipTimelineStateMatcher.frameAdded(before, after))
    }

    @Test fun frameTransitionEvidenceRejectsFocusOnlyStaleAndAmbiguousSelection() {
        val focusedOnly = frames(frame(1, false).copy(focused = true), frame(2, false))
        val after = frames(frame(1, false), frame(2, true))
        assertFalse(FlipaClipTimelineStateMatcher.selectedFrameChanged(focusedOnly, after))
        val stale = after.copy(capturedAtEpochMs = 1L)
        assertFalse(FlipaClipTimelineStateMatcher.frameAdded(frames(frame(1, true)), stale))
        val ambiguous = frames(frame(1, true), frame(2, true))
        assertFalse(FlipaClipTimelineStateMatcher.selectedFrameChanged(ambiguous, after))
    }

    @Test fun selectedFrameIndexAcceptsDuplicateNodesThatAgreeOnFrame() {
        val duplicate = frames(frame(1, true), frame(1, true))
        assertEquals(1, FlipaClipTimelineStateMatcher.selectedFrameIndex(duplicate))
    }

    @Test fun selectedFrameIndexRejectsAmbiguousSelectedFrameNumbers() {
        val ambiguous = frames(frame(1, true), frame(2, true))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameIndex(ambiguous))
    }
}

package com.sarim.frameoverlay.service

import org.junit.Assert.assertFalse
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
}

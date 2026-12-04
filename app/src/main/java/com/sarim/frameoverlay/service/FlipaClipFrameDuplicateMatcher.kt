package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Strict native frame-copy/paste matchers. Only a selected final frame can be copied
 * by this workflow, so Paste After appends one frame without shifting existing indices.
 */
object FlipaClipFrameDuplicateMatcher {
    private fun normalize(value: String): String =
        value.trim().lowercase().filter(Char::isLetterOrDigit)

    fun selectedLastFrameLongClickControl(
        snapshot: FlipaClipUiSnapshot,
        expectedFrame: Int,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? {
        if (expectedFrame <= 0 ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)
        ) return null
        val frames = FlipaClipTimelineStateMatcher.numberedFrameIndices(snapshot)
        if (frames.isEmpty() || frames != (1..(frames.maxOrNull() ?: 0)).toSet() ||
            frames.maxOrNull() != expectedFrame ||
            FlipaClipTimelineStateMatcher.selectedFrameIndex(snapshot, nowEpochMs) != expectedFrame
        ) return null
        val action = AccessibilityNodeInfo.ACTION_LONG_CLICK
        return snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.kind == FlipaClipControlKind.FRAME_NAVIGATION &&
                control.enabled && action in control.actionIds &&
                normalize(control.label) == "frame$expectedFrame"
        }.singleOrNull()
    }

    fun exactMenuAction(
        snapshot: FlipaClipUiSnapshot,
        expectedLabel: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? {
        if (expectedLabel.isBlank() ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)
        ) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        val expected = normalize(expectedLabel)
        return snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && click in control.actionIds &&
                normalize(control.label) == expected &&
                control.kind in setOf(
                    FlipaClipControlKind.MENU,
                    FlipaClipControlKind.BUTTON,
                    FlipaClipControlKind.UNKNOWN
                )
        }.singleOrNull()
    }

    /**
     * Structural success only: one sequential frame was appended and selected, and
     * the selected layer remained stable. Accessibility cannot prove copied pixel data.
     */
    fun appendedFrameTransition(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        sourceFrame: Int,
        selectedLayerBefore: Int
    ): Boolean {
        if (sourceFrame <= 0 || selectedLayerBefore <= 0 ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after) ||
            FlipaClipTimelineStateMatcher.selectedFrameIndex(before) != sourceFrame ||
            FlipaClipTimelineStateMatcher.selectedLayerIndex(before) != selectedLayerBefore ||
            FlipaClipTimelineStateMatcher.selectedLayerIndex(after) != selectedLayerBefore ||
            !FlipaClipLayerRowMatcher.hasOnlySelectedLayer(after, selectedLayerBefore)
        ) return false
        val beforeFrames = FlipaClipTimelineStateMatcher.numberedFrameIndices(before)
        if (beforeFrames.isEmpty() || beforeFrames.maxOrNull() != sourceFrame) return false
        return FlipaClipTimelineStateMatcher.frameAdded(before, after) &&
            FlipaClipTimelineStateMatcher.selectedFrameIndex(after) == sourceFrame + 1
    }
}

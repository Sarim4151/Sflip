package com.sarim.frameoverlay.service

import kotlin.math.abs
import kotlin.math.roundToInt

/** Screen-space drag plan for extending one selected cel to a later timeline frame. */
data class FlipaClipExposureStretchGesturePlan(
    val celNumber: Int,
    val targetFrameNumber: Int,
    val selectedLayerIndex: Int,
    val selectedFrameNumber: Int,
    val anchorX: Int,
    val anchorY: Int,
    val targetX: Int,
    val targetY: Int,
    val originalBounds: IntRect
)

/**
 * Plans native FlipaClip exposure stretching from live accessibility geometry.
 * It deliberately refuses ambiguous, hidden, stale, or non-Studio timeline evidence.
 */
object FlipaClipExposureStretchGesturePlanner {
    fun create(
        snapshot: FlipaClipUiSnapshot,
        celNumber: Int,
        targetFrameNumber: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipExposureStretchGesturePlan? {
        if (celNumber <= 0 || targetFrameNumber <= 0 ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)
        ) return null

        val selectedCel = FlipaClipTimelineStateMatcher.selectedCelIndex(
            snapshot, nowEpochMs, maxSnapshotAgeMs
        )
        if (selectedCel != celNumber) return null
        val selectedLayer = FlipaClipLayerRowMatcher.selectedLayerIndex(
            snapshot, nowEpochMs, maxSnapshotAgeMs
        ) ?: return null
        if (!FlipaClipLayerRowMatcher.hasOnlySelectedLayer(
                snapshot, selectedLayer, nowEpochMs, maxSnapshotAgeMs
            )
        ) return null
        val selectedFrame = FlipaClipTimelineStateMatcher.selectedFrameIndex(
            snapshot, nowEpochMs, maxSnapshotAgeMs
        ) ?: return null
        val cel = FlipaClipTimelineStateMatcher.celControl(
            snapshot, celNumber, nowEpochMs, maxSnapshotAgeMs
        ) ?: return null
        val targetFrame = FlipaClipTimelineStateMatcher.frameControl(
            snapshot, targetFrameNumber, nowEpochMs, maxSnapshotAgeMs
        ) ?: return null

        val bounds = cel.bounds
        if (bounds.width < 8 || bounds.height < 8 ||
            targetFrame.bounds.width <= 0 || targetFrame.bounds.height <= 0
        ) return null
        val anchorX = bounds.right - 2
        val anchorY = bounds.centerY.roundToInt()
        val targetX = targetFrame.bounds.centerX.roundToInt()
        if (targetX <= bounds.right + 2) return null

        return FlipaClipExposureStretchGesturePlan(
            celNumber = celNumber,
            targetFrameNumber = targetFrameNumber,
            selectedLayerIndex = selectedLayer,
            selectedFrameNumber = selectedFrame,
            anchorX = anchorX,
            anchorY = anchorY,
            targetX = targetX,
            targetY = anchorY,
            originalBounds = bounds
        )
    }

    /**
     * Accepts success only when the same cel grows to the requested ruler position,
     * its leading edge/vertical bounds remain stable, and all other timeline state
     * (frame inventory, cel inventory, playhead, selected layer, and other cels) is
     * unchanged.
     */
    fun transition(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        plan: FlipaClipExposureStretchGesturePlan,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before, nowEpochMs, maxSnapshotAgeMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after, nowEpochMs, maxSnapshotAgeMs)
        ) return false
        if (FlipaClipTimelineStateMatcher.selectedCelIndex(before) != plan.celNumber ||
            FlipaClipTimelineStateMatcher.selectedCelIndex(after) != plan.celNumber ||
            FlipaClipTimelineStateMatcher.selectedFrameIndex(before) != plan.selectedFrameNumber ||
            FlipaClipTimelineStateMatcher.selectedFrameIndex(after) != plan.selectedFrameNumber ||
            FlipaClipLayerRowMatcher.selectedLayerIndex(before) != plan.selectedLayerIndex ||
            FlipaClipLayerRowMatcher.selectedLayerIndex(after) != plan.selectedLayerIndex ||
            !FlipaClipLayerRowMatcher.hasOnlySelectedLayer(after, plan.selectedLayerIndex)
        ) return false

        val beforeFrames = FlipaClipTimelineStateMatcher.numberedFrameIndices(before)
        val afterFrames = FlipaClipTimelineStateMatcher.numberedFrameIndices(after)
        val beforeCels = FlipaClipTimelineStateMatcher.numberedCelIndices(before)
        val afterCels = FlipaClipTimelineStateMatcher.numberedCelIndices(after)
        if (beforeFrames.isEmpty() || beforeFrames != afterFrames ||
            beforeCels.isEmpty() || beforeCels != afterCels ||
            plan.targetFrameNumber !in afterFrames
        ) return false

        val oldCel = FlipaClipTimelineStateMatcher.celControl(before, plan.celNumber) ?: return false
        val newCel = FlipaClipTimelineStateMatcher.celControl(after, plan.celNumber) ?: return false
        val old = oldCel.bounds
        val new = newCel.bounds
        if (abs(new.left - old.left) > 2 ||
            abs(new.top - old.top) > 2 ||
            abs(new.bottom - old.bottom) > 2 ||
            new.right <= old.right + 3 ||
            new.right < plan.targetX - 2
        ) return false

        return (beforeCels - plan.celNumber).all { other ->
            val oldOther = FlipaClipTimelineStateMatcher.celControl(before, other) ?: return@all false
            val newOther = FlipaClipTimelineStateMatcher.celControl(after, other) ?: return@all false
            oldOther.bounds == newOther.bounds
        }
    }
}

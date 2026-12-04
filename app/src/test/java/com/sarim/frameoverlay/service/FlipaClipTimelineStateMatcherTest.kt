package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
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

    @Test fun selectedRangeMutationRequiresSameContiguousSelectionAndChangedTimeline() {
        val selectedRange = frames(frame(1, true), frame(2, true), frame(3, false))
        val changedRange = frames(frame(1, true), frame(2, true), frame(3, false).copy(
            key = "frame-3-updated", hierarchyPath = "window[0]/timeline/frame[3]/grouped"
        ))
        assertFalse(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
            selectedRange, selectedRange, 1..2
        ))
        assertTrue(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
            selectedRange, changedRange, 1..2
        ))
        assertFalse(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
            selectedRange, frames(frame(1, true), frame(2, true), frame(3, false).copy(focused = true)), 1..2
        ))
        assertFalse(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
            selectedRange, frames(frame(1, true), frame(2, false), frame(3, false)), 1..2
        ))
        assertFalse(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
            selectedRange, changedRange.copy(truncated = true), 1..2
        ))
        val singleFrame = frames(frame(1, true), frame(2, false))
        val changedSingleFrame = frames(frame(1, true), frame(2, false).copy(
            resourceId = "timeline_frame_2_changed",
            hierarchyPath = "window[0]/timeline/frame[2]/changed"
        ))
        assertFalse(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
            singleFrame, changedSingleFrame, 1..1
        ))
    }


    @Test fun frameInventorySupportsGrowingTimelinesWithoutFixedFrameLimits() {
        val controls = (1..128).map { index -> frame(index, selected = index == 128) }
        val snapshot = frames(*controls.toTypedArray())
        assertEquals((1..128).toSet(), FlipaClipTimelineStateMatcher.numberedFrameIndices(snapshot))
        assertEquals(128, FlipaClipTimelineStateMatcher.selectedFrameIndex(snapshot))
    }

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

    private fun cel(index: Int, selected: Boolean) =
        frame(index, selected).copy(key = "cel-$index", label = "Cel $index")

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

    @Test fun foreignWindowTimelineNodesCannotPolluteFrameInventoryOrSelection() {
        val legitimate = frame(1, true)
        val foreignSelected = frame(2, true).copy(
            key = "foreign-frame-2",
            packageName = "com.example.overlay"
        )
        val mixed = frames(legitimate, foreignSelected)

        assertEquals(setOf(1), FlipaClipTimelineStateMatcher.numberedFrameIndices(mixed))
        assertEquals(1, FlipaClipTimelineStateMatcher.selectedFrameIndex(mixed))
        assertEquals(
            FlipaClipTimelineStateMatcher.signature(frames(legitimate)),
            FlipaClipTimelineStateMatcher.signature(mixed)
        )
        assertFalse(FlipaClipTimelineStateMatcher.frameAdded(
            frames(legitimate),
            frames(legitimate.copy(selected = false, checked = false), foreignSelected)
        ))
    }

    @Test fun foreignOnlySelectedFrameIsNotAcceptedAsSelectionEvidence() {
        val foreign = frame(7, true).copy(packageName = "com.example.overlay")
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameIndex(frames(foreign)))
        assertTrue(FlipaClipTimelineStateMatcher.numberedFrameIndices(frames(foreign)).isEmpty())
        assertTrue(FlipaClipTimelineStateMatcher.signature(frames(foreign)).isEmpty())
    }

    @Test fun selectedFrameIndexAcceptsDuplicateNodesThatAgreeOnFrame() {
        val duplicate = frames(frame(1, true), frame(1, true))
        assertEquals(1, FlipaClipTimelineStateMatcher.selectedFrameIndex(duplicate))
    }

    @Test fun selectedFrameIndexRejectsAmbiguousSelectedFrameNumbers() {
        val ambiguous = frames(frame(1, true), frame(2, true))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameIndex(ambiguous))
    }

    @Test fun frameControlResolvesOnlyFrameLabelsAndRejectsCelLabels() {
        val frameTwo = frame(2, false)
        val celTwo = cel(2, false)
        assertEquals(frameTwo, FlipaClipTimelineStateMatcher.frameControl(
            frames(frame(1, true), frameTwo, celTwo), 2
        ))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(frames(celTwo), 2))
    }

    @Test fun celControlResolvesOnlyCelLabelsAndRejectsFrameLabels() {
        val frameTwo = frame(2, false)
        val celTwo = cel(2, false)
        assertEquals(celTwo, FlipaClipTimelineStateMatcher.celControl(
            frames(frameTwo, celTwo), 2
        ))
        assertNull(FlipaClipTimelineStateMatcher.celControl(frames(frameTwo), 2))
        assertNull(FlipaClipTimelineStateMatcher.celControl(
            frames(celTwo, celTwo.copy(key = "duplicate-cel-2")), 2
        ))
    }

    @Test fun frameAndCelInventoriesAndSelectionsRemainIndependent() {
        val before = frames(frame(1, true), cel(1, true), cel(2, false))
        val after = frames(frame(1, true), cel(1, false), cel(2, true))
        assertEquals(setOf(1), FlipaClipTimelineStateMatcher.numberedFrameIndices(before))
        assertEquals(setOf(1, 2), FlipaClipTimelineStateMatcher.numberedCelIndices(before))
        assertEquals(1, FlipaClipTimelineStateMatcher.selectedFrameIndex(before))
        assertEquals(1, FlipaClipTimelineStateMatcher.selectedCelIndex(before))
        assertTrue(FlipaClipTimelineStateMatcher.selectedCelChanged(before, after))
        assertFalse(FlipaClipTimelineStateMatcher.selectedFrameChanged(before, after))
    }

    @Test fun frameControlRejectsAmbiguousDisabledNonClickableAndMissingTargets() {
        val target = frame(2, false)
        assertNull(FlipaClipTimelineStateMatcher.frameControl(
            frames(frame(1, true), target, target.copy(key = "duplicate-frame-2")), 2
        ))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(
            frames(target.copy(enabled = false)), 2
        ))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(
            frames(target.copy(clickable = false, actionIds = emptyList())), 2
        ))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(frames(frame(1, true)), 2))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(frames(target), 0))
        assertNull(FlipaClipTimelineStateMatcher.celControl(frames(cel(2, false).copy(enabled = false)), 2))
        assertNull(FlipaClipTimelineStateMatcher.celControl(
            frames(cel(2, false).copy(clickable = false, actionIds = emptyList())), 2
        ))
    }

    @Test fun frameControlRejectsStaleTruncatedAndForeignSnapshots() {
        val now = 40_000L
        val target = frame(2, false)
        val stale = frames(target).copy(capturedAtEpochMs = now - 2_001L)
        val truncated = frames(target).copy(capturedAtEpochMs = now, truncated = true)
        val foreign = frames(target).copy(capturedAtEpochMs = now, packageName = "other.package")
        assertNull(FlipaClipTimelineStateMatcher.frameControl(stale, 2, now))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(truncated, 2, now))
        assertNull(FlipaClipTimelineStateMatcher.frameControl(foreign, 2, now))
    }

    @Test fun cancelButtonDoesNotPolluteTimelineSignatureButCelStillDoes() {
        val base = frames(frame(1, true), cel(2, false))
        val cancel = frame(99, false).copy(
            key = "cancel-button",
            label = "Cancel",
            resourceId = "cancel",
            kind = FlipaClipControlKind.BUTTON
        )
        val withCancel = frames(frame(1, true), cel(2, false), cancel)
        assertEquals(
            FlipaClipTimelineStateMatcher.signature(base),
            FlipaClipTimelineStateMatcher.signature(withCancel)
        )

        val celSelected = frames(frame(1, true), cel(2, true))
        val before = FlipaClipTimelineStateMatcher.signature(base)
        assertTrue(FlipaClipTimelineStateMatcher.changed(before, celSelected))
    }

    @Test fun selectedCelIndexRejectsAmbiguousSelectedCelsAndFocusOnlyEvidence() {
        val ambiguous = frames(frame(1, true), cel(1, true), cel(2, true))
        val focusedOnly = frames(frame(1, true), cel(1, false).copy(focused = true), cel(2, false))
        assertNull(FlipaClipTimelineStateMatcher.selectedCelIndex(ambiguous))
        assertNull(FlipaClipTimelineStateMatcher.selectedCelIndex(focusedOnly))
    }

    @Test fun celSelectionRequiresStableInventoryAndIndependentFrameSelection() {
        val before = frames(frame(1, true), cel(1, true), cel(2, false))
        val after = frames(frame(1, true), cel(1, false), cel(2, true))
        val changedFrame = frames(frame(1, false), frame(2, true), cel(1, false), cel(2, true))
        val changedInventory = frames(frame(1, true), cel(1, false), cel(2, true), cel(3, false))
        assertTrue(FlipaClipTimelineStateMatcher.selectedCelChanged(before, after))
        // The cel matcher isolates cel inventory/selection; the executor separately
        // verifies that a cel click did not also change the selected frame.
        assertEquals(1, FlipaClipTimelineStateMatcher.selectedFrameIndex(after))
        assertEquals(2, FlipaClipTimelineStateMatcher.selectedFrameIndex(changedFrame))
        assertFalse(FlipaClipTimelineStateMatcher.selectedCelChanged(before, changedInventory))
    }

    @Test fun celControlRejectsStaleTruncatedAndForeignEvidence() {
        val now = 50_000L
        val target = cel(2, false)
        assertNull(FlipaClipTimelineStateMatcher.celControl(
            frames(target).copy(capturedAtEpochMs = now - 2_001L), 2, now
        ))
        assertNull(FlipaClipTimelineStateMatcher.celControl(
            frames(target).copy(capturedAtEpochMs = now, truncated = true), 2, now
        ))
        assertNull(FlipaClipTimelineStateMatcher.celControl(
            frames(target).copy(capturedAtEpochMs = now, packageName = "other.package"), 2, now
        ))
        assertNull(FlipaClipTimelineStateMatcher.celControl(
            frames(target.copy(packageName = "com.example.foreign")), 2
        ))
    }

    @Test fun celTransitionVerifierRequiresRequestedCelStableInventoryAndUnchangedFrame() {
        val before = frames(frame(1, true), cel(1, true), cel(2, false))
        val validAfter = frames(frame(1, true), cel(1, false), cel(2, true))
        assertEquals(
            null,
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before, validAfter, expectedCelNumber = 2, expectedFrameNumber = 1
            )
        )

        val frameChanged = frames(frame(1, false), frame(2, true), cel(1, false), cel(2, true))
        assertTrue(
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before, frameChanged, expectedCelNumber = 2, expectedFrameNumber = 1
            )!!.contains("selected frame")
        )

        val inventoryChanged = frames(frame(1, true), cel(1, false), cel(2, true), cel(3, false))
        assertTrue(
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before, inventoryChanged, expectedCelNumber = 2, expectedFrameNumber = 1
            )!!.contains("inventory")
        )

        val wrongCel = frames(frame(1, true), cel(1, true), cel(2, false))
        assertNotNull(
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before, wrongCel, expectedCelNumber = 2, expectedFrameNumber = 1
            )
        )
    }

    @Test fun celTransitionVerifierRejectsStaleAndAmbiguousSnapshots() {
        val now = System.currentTimeMillis()
        val before = frames(frame(1, true), cel(1, true), cel(2, false))
        val after = frames(frame(1, true), cel(1, false), cel(2, true))
        val staleAfter = after.copy(capturedAtEpochMs = 1L)
        val ambiguousAfter = frames(frame(1, true), cel(1, true), cel(2, true))

        assertNotNull(
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before, staleAfter, expectedCelNumber = 2, expectedFrameNumber = 1
            )
        )
        assertNotNull(
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before, ambiguousAfter, expectedCelNumber = 2, expectedFrameNumber = 1
            )
        )
        assertNotNull(
            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                before.copy(capturedAtEpochMs = now - 5_000L), after,
                expectedCelNumber = 2, expectedFrameNumber = 1
            )
        )
    }


    @Test fun frameRangeGesturePlannerUsesSelectedBoundaryAndOrderedSameRowBounds() {
        val valid = frames(frame(1, false), frame(2, true), frame(3, false), frame(4, false))
        val plan = FlipaClipFrameRangeGesturePlanner.create(valid, 2, 4)
        assertNotNull(plan)
        assertEquals(2, plan!!.anchorFrame)
        assertEquals(4, plan.targetFrame)
        assertTrue(plan.targetX > plan.anchorX)

        val reverseAnchor = frames(frame(1, false), frame(2, false), frame(3, false), frame(4, true))
        val reverse = FlipaClipFrameRangeGesturePlanner.create(reverseAnchor, 2, 4)
        assertNotNull(reverse)
        assertEquals(4, reverse!!.anchorFrame)
        assertEquals(2, reverse.targetFrame)
    }

    @Test fun frameRangeGesturePlannerRejectsNonBoundarySelectionMissingFramesAndAmbiguousRows() {
        val middleSelected = frames(frame(1, false), frame(2, false), frame(3, true), frame(4, false))
        assertNull(FlipaClipFrameRangeGesturePlanner.create(middleSelected, 2, 4))

        val missing = frames(frame(1, false), frame(2, true), frame(4, false))
        assertNull(FlipaClipFrameRangeGesturePlanner.create(missing, 2, 4))

        val differentRows = frames(
            frame(1, false), frame(2, true),
            frame(3, false).copy(bounds = IntRect(100, 100, 140, 140)),
            frame(4, false).copy(bounds = IntRect(150, 100, 190, 140))
        )
        assertNull(FlipaClipFrameRangeGesturePlanner.create(differentRows, 2, 4))
    }

    @Test fun selectedFrameRangeRequiresAContiguousExplicitSelection() {
        val contiguous = frames(
            frame(1, false), frame(2, true), frame(3, true), frame(4, true), frame(5, false)
        )
        assertEquals(setOf(2, 3, 4), FlipaClipTimelineStateMatcher.selectedFrameIndices(contiguous))
        assertEquals(2..4, FlipaClipTimelineStateMatcher.selectedFrameRange(contiguous))

        val gap = frames(frame(1, true), frame(2, false), frame(3, true))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameRange(gap))
        val focusOnly = frames(frame(1, false).copy(focused = true), frame(2, false))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameRange(focusOnly))
    }

    @Test fun rangeSelectionTransitionRequiresExactRangeAndStableInventory() {
        val before = frames(frame(1, true), frame(2, false), frame(3, false), frame(4, false))
        val after = frames(frame(1, false), frame(2, true), frame(3, true), frame(4, true))
        assertTrue(FlipaClipTimelineStateMatcher.rangeSelectionTransition(before, after, 2, 4))
        assertFalse(FlipaClipTimelineStateMatcher.rangeSelectionTransition(before, after, 1, 3))
        val changedInventory = frames(
            frame(1, false), frame(2, true), frame(3, true), frame(4, true), frame(5, false)
        )
        assertFalse(FlipaClipTimelineStateMatcher.rangeSelectionTransition(before, changedInventory, 2, 4))
    }

    @Test fun selectedFrameRangeRejectsStaleTruncatedAndForeignEvidence() {
        val selected = frames(frame(1, true), frame(2, true))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameRange(
            selected.copy(capturedAtEpochMs = 1L)
        ))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameRange(
            selected.copy(truncated = true)
        ))
        val foreign = frames(frame(1, true).copy(packageName = "other.package"))
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameRange(foreign))
        assertTrue(FlipaClipTimelineStateMatcher.selectedFrameIndices(foreign).isEmpty())
    }

    @Test fun selectedFrameRangeRejectsDuplicateFrameNodesAndMultiSelectionBaseline() {
        val duplicate = frames(
            frame(1, false), frame(2, true), frame(2, true).copy(key = "duplicate-frame-2"),
            frame(3, true)
        )
        assertNull(FlipaClipTimelineStateMatcher.selectedFrameRange(duplicate))

        val multipleBaseline = frames(frame(1, true), frame(2, true))
        val selectedRange = frames(frame(1, true), frame(2, true), frame(3, true))
        assertFalse(FlipaClipTimelineStateMatcher.rangeSelectionTransition(
            multipleBaseline, selectedRange, 1, 3
        ))
    }

}

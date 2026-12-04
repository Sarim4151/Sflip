package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipExposureStretchGesturePlannerTest {
    private fun control(
        label: String,
        bounds: IntRect,
        selected: Boolean = false,
        key: String = label,
        kind: FlipaClipControlKind = FlipaClipControlKind.FRAME_NAVIGATION
    ) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null, className = "android.view.View",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[0]/$key", kind = kind, bounds = bounds,
        clickable = true, longClickable = false, checkable = true, checked = selected,
        scrollable = false, enabled = true, focusable = true, focused = false,
        selected = selected, editable = false, contextClickable = false,
        dismissable = false, password = false, multiline = false,
        actionIds = listOf(AccessibilityNodeInfo.ACTION_CLICK),
        actionLabels = listOf("click")
    )

    private fun snapshot(celBounds: IntRect = IntRect(100, 300, 140, 340)): FlipaClipUiSnapshot {
        val frames = (1..4).map { index ->
            control(
                "Frame$index",
                IntRect(100 + (index - 1) * 40, 100, 140 + (index - 1) * 40, 140),
                selected = index == 1
            )
        }
        return FlipaClipUiSnapshot(
            capturedAtEpochMs = System.currentTimeMillis(),
            packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
            controls = frames + listOf(
                control("Cel1", celBounds, selected = true, kind = FlipaClipControlKind.FRAME_NAVIGATION),
                control("Layer1", IntRect(20, 300, 80, 340), selected = true, kind = FlipaClipControlKind.LAYER)
            ),
            visitedNodeCount = 6,
            truncated = false
        )
    }

    @Test fun plansOnlyFromUniqueSelectedCelLayerAndVisibleLaterFrame() {
        val before = snapshot()
        val plan = FlipaClipExposureStretchGesturePlanner.create(before, 1, 4)
        assertNotNull(plan)
        assertEquals(138, plan!!.anchorX)
        assertEquals(320, plan.anchorY)
        assertEquals(240, plan.targetX)
        assertEquals(320, plan.targetY)
        assertEquals(1, plan.selectedLayerIndex)
        assertEquals(1, plan.selectedFrameNumber)

        assertNull(FlipaClipExposureStretchGesturePlanner.create(before, 2, 4))
        assertNull(FlipaClipExposureStretchGesturePlanner.create(before, 1, 1))
        assertNull(FlipaClipExposureStretchGesturePlanner.create(
            before.copy(capturedAtEpochMs = 1L), 1, 4
        ))
        assertNull(FlipaClipExposureStretchGesturePlanner.create(
            before.copy(packageName = "com.example.other"), 1, 4
        ))
    }

    @Test fun verifiesOnlyTheSelectedCelWasStretchedToTheRequestedFrame() {
        val before = snapshot()
        val plan = FlipaClipExposureStretchGesturePlanner.create(before, 1, 4)!!
        val after = snapshot(IntRect(100, 300, 240, 340))
        assertTrue(FlipaClipExposureStretchGesturePlanner.transition(before, after, plan))
        assertFalse(FlipaClipExposureStretchGesturePlanner.transition(before, before, plan))
        assertFalse(FlipaClipExposureStretchGesturePlanner.transition(
            before, after.copy(controls = after.controls.filterNot { it.label == "Frame4" }), plan
        ))
        assertFalse(FlipaClipExposureStretchGesturePlanner.transition(
            before, after.copy(controls = after.controls.map {
                if (it.label == "Layer1") it.copy(checked = false, selected = false) else it
            }), plan
        ))
    }

    @Test fun rejectsAmbiguousCelOrLayerAndChangesToOtherCels() {
        val before = snapshot()
        val plan = FlipaClipExposureStretchGesturePlanner.create(before, 1, 4)!!
        val duplicateCel = before.copy(controls = before.controls + before.controls.first { it.label == "Cel1" }.copy(key = "cel-duplicate"))
        assertNull(FlipaClipExposureStretchGesturePlanner.create(duplicateCel, 1, 4))

        val secondCel = control("Cel2", IntRect(180, 300, 220, 340))
        val beforeWithTwo = before.copy(controls = before.controls + secondCel)
        val planWithTwo = FlipaClipExposureStretchGesturePlanner.create(beforeWithTwo, 1, 4)!!
        val afterWithOtherChanged = snapshot(IntRect(100, 300, 240, 340)).copy(
            controls = snapshot(IntRect(100, 300, 240, 340)).controls + secondCel.copy(
                bounds = IntRect(180, 300, 225, 340)
            )
        )
        assertFalse(FlipaClipExposureStretchGesturePlanner.transition(
            beforeWithTwo, afterWithOtherChanged, planWithTwo
        ))
        assertTrue(plan.targetX > plan.originalBounds.right)
    }
}

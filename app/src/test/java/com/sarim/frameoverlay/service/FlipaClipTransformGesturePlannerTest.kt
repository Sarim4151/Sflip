package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipTransformGesturePlannerTest {
    private fun overlay(anchor: FlipaClipTransformOverlayPoint? = FlipaClipTransformOverlayPoint(150f, 120f)) =
        FlipaClipTransformOverlay(
            bounds = FlipaClipTransformOverlayRect(100f, 80f, 200f, 160f),
            topMenuCenter = FlipaClipTransformOverlayPoint(150f, 40f),
            rotationHandleCenter = FlipaClipTransformOverlayPoint(150f, 205f),
            pivotCenter = FlipaClipTransformOverlayPoint(150f, 120f),
            resizeHandleCenters = listOf(
                FlipaClipTransformOverlayPoint(100f,80f), FlipaClipTransformOverlayPoint(150f,80f),
                FlipaClipTransformOverlayPoint(200f,80f), FlipaClipTransformOverlayPoint(100f,120f),
                FlipaClipTransformOverlayPoint(200f,120f), FlipaClipTransformOverlayPoint(100f,160f),
                FlipaClipTransformOverlayPoint(150f,160f), FlipaClipTransformOverlayPoint(200f,160f)
            ),
            moveAnchor = anchor
        )

    @Test fun mapsMoveCoordinatesFromDownscaledScreenshotToDisplayPixels() {
        val plan = FlipaClipTransformGesturePlanner.create(
            overlay(), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(
                FlipaClipTransformGestureType.MOVE, deltaXDisplayPx = 40f, deltaYDisplayPx = -20f
            )
        )
        assertNotNull(plan)
        assertEquals(300, plan!!.startX)
        assertEquals(240, plan.startY)
        assertEquals(340, plan.endX)
        assertEquals(220, plan.endY)
        assertEquals(120f, plan.expectedBounds.left, 0.01f)
        assertEquals(220f, plan.expectedBounds.right, 0.01f)
    }

    @Test fun plansResizeAndRotationFromRecognizedHandlesAndPivot() {
        val resize = FlipaClipTransformGesturePlanner.create(
            overlay(), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(
                FlipaClipTransformGestureType.RESIZE, scaleX = 1.5f, scaleY = 1.25f,
                resizeHandleIndex = 7
            )
        )
        assertNotNull(resize)
        assertEquals(225f, resize!!.expectedBounds.right, 0.01f)
        assertEquals(170f, resize.expectedBounds.bottom, 0.01f)

        val rotate = FlipaClipTransformGesturePlanner.create(
            overlay(), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(
                FlipaClipTransformGestureType.ROTATE, rotationDegrees = 90f
            )
        )
        assertNotNull(rotate)
        assertEquals(130, rotate!!.endX)
        assertEquals(240, rotate.endY)
        assertEquals(110f, rotate.expectedBounds.left, 0.01f)
        assertEquals(190f, rotate.expectedBounds.right, 0.01f)
    }

    @Test fun rejectsMissingAnchorsInvalidScalesAnglesAndOutOfBoundsGestures() {
        assertNull(FlipaClipTransformGesturePlanner.create(
            overlay(null), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(FlipaClipTransformGestureType.MOVE, deltaXDisplayPx = 20f)
        ))
        assertNull(FlipaClipTransformGesturePlanner.create(
            overlay(), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(FlipaClipTransformGestureType.RESIZE, scaleX = 8f, resizeHandleIndex = 0)
        ))
        assertNull(FlipaClipTransformGesturePlanner.create(
            overlay(), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(FlipaClipTransformGestureType.ROTATE, rotationDegrees = Float.NaN)
        ))
        assertNull(FlipaClipTransformGesturePlanner.create(
            overlay(FlipaClipTransformOverlayPoint(150f, 120f)), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(FlipaClipTransformGestureType.MOVE, deltaXDisplayPx = 900f)
        ))
    }

    @Test fun transitionChecksTheExpectedPostGestureSelectionBounds() {
        val plan = FlipaClipTransformGesturePlanner.create(
            overlay(), 500, 400, 1000, 800,
            FlipaClipTransformGestureRequest(FlipaClipTransformGestureType.MOVE, deltaXDisplayPx = 40f)
        )!!
        val moved = overlay(FlipaClipTransformOverlayPoint(190f,120f)).copy(
            bounds = FlipaClipTransformOverlayRect(120f,80f,220f,160f)
        )
        assertTrue(FlipaClipTransformGesturePlanner.transition(plan, moved))
        assertFalse(FlipaClipTransformGesturePlanner.transition(plan, overlay()))
    }
}

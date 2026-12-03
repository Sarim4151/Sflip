package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipTransformOverlayRecognizerTest {
    private val canvasRect = FlipaClipTransformOverlayRect(20f, 600f, 700f, 1000f)
    private val width = 720
    private val height = 1600
    private val dark = 0xFF303030.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val pink = 0xFFFE547E.toInt()

    private fun pixels(includeTopMarker: Boolean = true, includeRotationMarker: Boolean = true): IntArray {
        val data = IntArray(width * height) { dark }
        for (y in 600..1000) for (x in 20..700) data[y * width + x] = white
        for (y in 600..1000) {
            data[y * width + 220] = pink
            data[y * width + 460] = pink
        }
        for (x in 220..460) {
            data[600 * width + x] = pink
            data[1000 * width + x] = pink
        }
        drawCircle(data, 340, 650, 55, 0xFF000000.toInt())
        if (includeTopMarker) drawCircle(data, 340, 530, 28, white)
        if (includeRotationMarker) drawCircle(data, 340, 1070, 28, white)
        return data
    }

    private fun drawCircle(data: IntArray, cx: Int, cy: Int, radius: Int, color: Int) {
        for (y in cy - radius..cy + radius) for (x in cx - radius..cx + radius) {
            if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= radius * radius) {
                data[y * width + x] = color
            }
        }
    }

    @Test fun recognizesThePinkSelectionBoundsAndBothFloatingSelectionControls() {
        val overlay = FlipaClipTransformOverlayRecognizer.recognize(pixels(), width, height, canvasRect)
        assertNotNull(overlay)
        overlay!!
        assertEquals(220f, overlay.bounds.left, 2f)
        assertEquals(600f, overlay.bounds.top, 2f)
        assertEquals(460f, overlay.bounds.right, 2f)
        assertEquals(1000f, overlay.bounds.bottom, 2f)
        assertEquals(8, overlay.resizeHandleCenters.size)
        assertEquals(340f, overlay.pivotCenter.x, 1f)
        assertEquals(800f, overlay.pivotCenter.y, 1f)
        assertNotNull(overlay.moveAnchor)
        assertTrue(overlay.rotationHandleCenter.y > overlay.bounds.bottom)
    }

    @Test fun rejectsASelectionRectangleWithoutTheFloatingControls() {
        assertNull(FlipaClipTransformOverlayRecognizer.recognize(
            pixels(includeTopMarker = false, includeRotationMarker = false), width, height, canvasRect
        ))
    }

    @Test fun rejectsASelectionRectangleWhenOnlyOneFloatingControlIsVisible() {
        assertNull(FlipaClipTransformOverlayRecognizer.recognize(
            pixels(includeTopMarker = true, includeRotationMarker = false), width, height, canvasRect
        ))
    }

    @Test fun rejectsNonPinkRectanglesAndInvalidCanvasBounds() {
        val data = pixels()
        val blue = 0xFF5078FF.toInt()
        for (y in 600..1000) {
            data[y * width + 220] = blue
            data[y * width + 460] = blue
        }
        for (x in 220..460) {
            data[600 * width + x] = blue
            data[1000 * width + x] = blue
        }
        assertNull(FlipaClipTransformOverlayRecognizer.recognize(data, width, height, canvasRect))
        assertNull(FlipaClipTransformOverlayRecognizer.recognize(
            data, width, height, FlipaClipTransformOverlayRect(0f, 0f, 0f, 0f)
        ))
    }
}

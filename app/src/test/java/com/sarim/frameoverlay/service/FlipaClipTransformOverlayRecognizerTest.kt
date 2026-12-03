package com.sarim.frameoverlay.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipTransformOverlayRecognizerTest {
    private val canvasRect = RectF(20f, 600f, 700f, 1000f)

    private fun bitmap(includeTopMarker: Boolean = true, includeRotationMarker: Boolean = true): Bitmap {
        val bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(48, 48, 48))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawRect(canvasRect, paint)

        paint.color = Color.rgb(254, 84, 126)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        canvas.drawRect(RectF(220f, 600f, 460f, 1000f), paint)

        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        canvas.drawOval(RectF(280f, 650f, 400f, 950f), paint)
        paint.color = Color.WHITE
        if (includeTopMarker) canvas.drawCircle(340f, 530f, 28f, paint)
        if (includeRotationMarker) canvas.drawCircle(340f, 1070f, 28f, paint)
        return bitmap
    }

    @Test fun recognizesThePinkSelectionBoundsAndBothFloatingSelectionControls() {
        val bitmap = bitmap()
        try {
            val overlay = FlipaClipTransformOverlayRecognizer.recognize(bitmap, canvasRect)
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
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsASelectionRectangleWithoutTheFloatingControls() {
        val bitmap = bitmap(includeTopMarker = false, includeRotationMarker = false)
        try {
            assertNull(FlipaClipTransformOverlayRecognizer.recognize(bitmap, canvasRect))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsASelectionRectangleWhenOnlyOneFloatingControlIsVisible() {
        val bitmap = bitmap(includeTopMarker = true, includeRotationMarker = false)
        try {
            assertNull(FlipaClipTransformOverlayRecognizer.recognize(bitmap, canvasRect))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsNonPinkRectanglesAndInvalidCanvasBounds() {
        val bitmap = bitmap()
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val blue = Color.rgb(80, 120, 255)
            for (y in 600..1000) {
                pixels[y * bitmap.width + 220] = blue
                pixels[y * bitmap.width + 460] = blue
            }
            for (x in 220..460) {
                pixels[600 * bitmap.width + x] = blue
                pixels[1000 * bitmap.width + x] = blue
            }
            bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertNull(FlipaClipTransformOverlayRecognizer.recognize(bitmap, canvasRect))
            assertNull(FlipaClipTransformOverlayRecognizer.recognize(bitmap, RectF(0f, 0f, 0f, 0f)))
        } finally {
            bitmap.recycle()
        }
    }
}

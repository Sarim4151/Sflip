package com.sarim.frameoverlay.parser

import android.graphics.Color
import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KinetiFrameProjectImporterTest {
    @Test
    fun closedGeneratedShapeBecomesFilledEditableRasterFrame() {
        val outline = NormalizedStroke(
            points = listOf(
                PointF(0.2f, 0.2f),
                PointF(0.8f, 0.2f),
                PointF(0.8f, 0.8f),
                PointF(0.2f, 0.8f),
                PointF(0.2f, 0.2f),
            ),
            layer = StrokeLayer.FOREGROUND,
            colorRole = ColorRole.OUTLINE,
        )
        val fill = FillTarget(PointF(0.5f, 0.5f), StrokeLayer.FOREGROUND, ColorRole.CHARACTER)
        val frame = AnimationFrame(
            foregroundStrokes = listOf(outline),
            foregroundFills = listOf(fill),
        )

        assertTrue(KinetiFrameProjectImporter.containsPoint(outline.points, fill.point))
        assertNotNull(KinetiFrameProjectImporter.polygonPath(outline.points, 128, 128))

        val bitmap = KinetiFrameProjectImporter.renderFrame(frame, 128, 128)
        try {
            assertEquals(Color.rgb(245, 202, 158), bitmap.getPixel(64, 64))
            assertEquals(Color.WHITE, bitmap.getPixel(4, 4))
            assertEquals(Color.rgb(31, 34, 43), bitmap.getPixel(26, 64))
        } finally {
            bitmap.recycle()
        }
    }
}

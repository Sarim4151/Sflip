package com.sarim.frameoverlay.service

import android.graphics.PointF
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FlipaClipBrushStrokeColorizerTest {
    private val rectangle = NormalizedStroke(
        points = listOf(PointF(0.2f,0.2f),PointF(0.8f,0.2f),PointF(0.8f,0.8f),PointF(0.2f,0.8f),PointF(0.2f,0.2f)),
        layer = StrokeLayer.FOREGROUND
    )

    @Test fun createsColoredBrushPassesInsideClosedContour() {
        val fill = FillTarget(PointF(0.5f,0.5f),StrokeLayer.FOREGROUND,ColorRole.CHARACTER)
        val result = FlipaClipBrushStrokeColorizer.colorize(listOf(rectangle),listOf(fill))
        assertTrue(result.strokes.size >= 4)
        assertTrue(result.strokes.all { it.colorRole == ColorRole.CHARACTER && it.points.size == 2 })
        assertTrue(result.strokes.all { it.points.all { p -> p.x > 0.2f && p.x < 0.8f && p.y > 0.2f && p.y < 0.8f } })
        assertTrue(result.unmatchedFills.isEmpty())
    }

    @Test fun unmatchedSeedIsNeverPaintedOrGuessed() {
        val fill = FillTarget(PointF(0.9f,0.9f),StrokeLayer.FOREGROUND,ColorRole.ACCENT)
        val result = FlipaClipBrushStrokeColorizer.colorize(listOf(rectangle),listOf(fill))
        assertTrue(result.strokes.isEmpty())
        assertEquals(listOf(fill),result.unmatchedFills)
    }

    @Test fun contoursMustBelongToSameLayer() {
        val fill = FillTarget(PointF(0.5f,0.5f),StrokeLayer.BACKGROUND,ColorRole.SKY_BG)
        val result = FlipaClipBrushStrokeColorizer.colorize(listOf(rectangle),listOf(fill))
        assertTrue(result.strokes.isEmpty())
        assertEquals(1,result.unmatchedFills.size)
    }

    @Test fun supportsConcaveContourIntervals() {
        val concave = NormalizedStroke(points=listOf(
            PointF(0.1f,0.1f),PointF(0.9f,0.1f),PointF(0.9f,0.9f),PointF(0.6f,0.9f),
            PointF(0.6f,0.4f),PointF(0.4f,0.4f),PointF(0.4f,0.9f),PointF(0.1f,0.9f),PointF(0.1f,0.1f)
        ))
        val result = FlipaClipBrushStrokeColorizer.colorize(listOf(concave),listOf(
            FillTarget(PointF(0.2f,0.5f),StrokeLayer.FOREGROUND,ColorRole.GROUND_PROP)
        ))
        assertTrue(result.strokes.isNotEmpty())
        assertTrue(result.strokes.all { it.points.size == 2 })
    }
}

package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationProjectQualityGateTest {
    private fun project(stroke: NormalizedStroke = NormalizedStroke(
        listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f)),
        layer = StrokeLayer.FOREGROUND
    )) = AnimationProject(
        name = "Quality fixture",
        fps = 24,
        frames = listOf(AnimationFrame(foregroundStrokes = listOf(stroke)))
    )

    @Test
    fun acceptsFiniteNormalizedStrokeGeometry() {
        assertTrue(AnimationProjectQualityGate.validate(project()).isEmpty())
    }

    @Test
    fun rejectsCoordinatesOutsideNormalizedCanvas() {
        val invalid = project(NormalizedStroke(listOf(PointF(-0.1f, 0.2f), PointF(0.8f, 0.9f))))
        assertTrue(AnimationProjectQualityGate.validate(invalid).any { it.contains("coordinates outside 0..1") })
    }

    @Test
    fun rejectsNonFiniteCoordinates() {
        val invalid = project(NormalizedStroke(listOf(PointF(Float.NaN, 0.2f), PointF(0.8f, 0.9f))))
        assertTrue(AnimationProjectQualityGate.validate(invalid).any { it.contains("coordinates outside 0..1") })
    }

    @Test
    fun rejectsOversizedStrokePointLists() {
        val points = (0..512).map { PointF(0.5f, 0.5f) }
        val invalid = project(NormalizedStroke(points))
        assertTrue(AnimationProjectQualityGate.validate(invalid).any { it.contains("must contain 2..512 points") })
    }

    @Test
    fun requireValidFailsFastForMalformedModelOutput() {
        val invalid = project(NormalizedStroke(listOf(PointF(0.1f, 0.1f), PointF(1.2f, 0.9f))))
        val error = runCatching { AnimationProjectQualityGate.requireValid(invalid) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(true, error?.message?.contains("failed animation quality validation"))
    }
}

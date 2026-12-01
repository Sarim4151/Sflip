package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationProjectQualityGateTest {
    private fun project(fps: Int = 24, stroke: NormalizedStroke = NormalizedStroke(
        listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f))
    )) = AnimationProject(
        name = "Quality fixture",
        fps = fps,
        frames = listOf(AnimationFrame(foregroundStrokes = listOf(stroke)))
    )

    @Test
    fun acceptsFiniteNormalizedCoordinates() {
        assertTrue(AnimationProjectQualityGate.isValidNormalizedPoint(0.1f, 0.9f))
        assertTrue(AnimationProjectQualityGate.isValidNormalizedPoint(0f, 1f))
    }

    @Test
    fun rejectsCoordinatesOutsideNormalizedCanvas() {
        assertFalse(AnimationProjectQualityGate.isValidNormalizedPoint(-0.1f, 0.2f))
        assertFalse(AnimationProjectQualityGate.isValidNormalizedPoint(0.8f, 1.01f))
    }

    @Test
    fun rejectsNonFiniteCoordinates() {
        assertFalse(AnimationProjectQualityGate.isValidNormalizedPoint(Float.NaN, 0.2f))
        assertFalse(AnimationProjectQualityGate.isValidNormalizedPoint(0.8f, Float.POSITIVE_INFINITY))
    }

    @Test
    fun rejectsOversizedStrokePointLists() {
        val points = (0..512).map { PointF(0.5f, 0.5f) }
        val invalid = project(stroke = NormalizedStroke(points))
        assertTrue(AnimationProjectQualityGate.validate(invalid).any { it.contains("must contain 2..512 points") })
    }

    @Test
    fun requireValidFailsFastForMalformedProjectMetadata() {
        val error = runCatching {
            AnimationProjectQualityGate.requireValid(project(fps = 0))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message?.contains("failed animation quality validation") == true)
    }
}

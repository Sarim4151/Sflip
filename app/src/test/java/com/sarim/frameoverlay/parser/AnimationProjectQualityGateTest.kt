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
    fun rejectsProjectsWithoutDrawableBrushStrokes() {
        val empty = AnimationProject(
            name = "Empty artwork",
            fps = 24,
            frames = listOf(AnimationFrame())
        )
        assertTrue(AnimationProjectQualityGate.validate(empty).any {
            it.contains("no drawable brush strokes")
        })
    }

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
    fun rejectsOutOfRangeExplicitLayerIndicesForStrokesAndFills() {
        val badStroke = NormalizedStroke(
            listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f)),
            layerIndex = 129
        )
        assertTrue(AnimationProjectQualityGate.validate(project(stroke = badStroke)).any {
            it.contains("layerIndex outside 1..128")
        })
        val invalidFillProject = AnimationProject(
            name = "Bad fill layer",
            fps = 24,
            frames = listOf(AnimationFrame(foregroundFills = listOf(
                com.sarim.frameoverlay.model.FillTarget(PointF(0.5f, 0.5f), layerIndex = 0)
            )))
        )
        assertTrue(AnimationProjectQualityGate.validate(invalidFillProject).any {
            it.contains("fill 0 has a layerIndex outside 1..128")
        })
    }

    @Test
    fun acceptsExplicitPremiumLayerIndicesAcrossMultipleLayers() {
        val stroke = project().frames.single().foregroundStrokes.single()
        val multi = AnimationProject(
            name = "Layered",
            fps = 24,
            frames = listOf(AnimationFrame(
                backgroundStrokes = listOf(stroke.copy(layerIndex = 1)),
                foregroundStrokes = listOf(stroke.copy(layerIndex = 5))
            ))
        )
        assertTrue(AnimationProjectQualityGate.validate(multi).isEmpty())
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

package com.sarim.frameoverlay.model

import android.graphics.PointF
import org.junit.Assert.*
import org.junit.Test

class AnimationLayerRoutingTest {
    private fun stroke(index: Int? = null) = NormalizedStroke(
        listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f)),
        layerIndex = index
    )

    @Test
    fun preservesLegacyTwoGroupRoutingWhenIndicesAreAbsent() {
        val frame = AnimationFrame(backgroundStrokes = listOf(stroke()), foregroundStrokes = listOf(stroke()))
        assertFalse(AnimationLayerRouting.hasExplicitLayerRouting(listOf(frame)))
        assertEquals(2, AnimationLayerRouting.requiredLayerCount(listOf(frame)))
        assertEquals(listOf(frame.backgroundStrokes.single()), AnimationLayerRouting.contentForLayer(frame, 1).strokes)
        assertEquals(listOf(frame.foregroundStrokes.single()), AnimationLayerRouting.contentForLayer(frame, 2).strokes)
    }

    @Test
    fun routesStrokesAndFillsToTheirExplicitLayer() {
        val background = stroke(1)
        val midground = stroke(2)
        val character = stroke(3)
        val effectsFill = FillTarget(PointF(0.5f, 0.5f), layerIndex = 5)
        val frame = AnimationFrame(
            backgroundStrokes = listOf(background, midground),
            foregroundStrokes = listOf(character),
            foregroundFills = listOf(effectsFill)
        )
        assertTrue(AnimationLayerRouting.hasExplicitLayerRouting(listOf(frame)))
        assertEquals(5, AnimationLayerRouting.requiredLayerCount(listOf(frame)))
        assertEquals(listOf(background), AnimationLayerRouting.contentForLayer(frame, 1).strokes)
        assertEquals(listOf(midground), AnimationLayerRouting.contentForLayer(frame, 2).strokes)
        assertEquals(listOf(character), AnimationLayerRouting.contentForLayer(frame, 3).strokes)
        assertEquals(listOf(effectsFill), AnimationLayerRouting.contentForLayer(frame, 5).fills)
        assertTrue(AnimationLayerRouting.contentForLayer(frame, 4).strokes.isEmpty())
    }

    @Test
    fun explicitIndexOverridesLegacyArrayGroup() {
        val placedInForegroundArray = stroke(1)
        val frame = AnimationFrame(foregroundStrokes = listOf(placedInForegroundArray))
        assertEquals(listOf(placedInForegroundArray), AnimationLayerRouting.contentForLayer(frame, 1).strokes)
        assertTrue(AnimationLayerRouting.contentForLayer(frame, 2).strokes.isEmpty())
    }

    @Test
    fun invalidIndicesNeverResolveToDrawableLayerContent() {
        val frame = AnimationFrame(foregroundStrokes = listOf(stroke(129)))
        assertTrue(AnimationLayerRouting.contentForLayer(frame, 129).strokes.isEmpty())
    }
}

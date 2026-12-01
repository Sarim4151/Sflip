package com.sarim.frameoverlay.service

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.Assert.*
import org.junit.Test

class FlipaClipLayerRoutingTest {
    private fun stroke(index: Int? = null) = NormalizedStroke(
        listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f)),
        layerIndex = index
    )

    @Test
    fun preservesLegacyTwoGroupRoutingWhenIndicesAreAbsent() {
        val frame = AnimationFrame(backgroundStrokes = listOf(stroke()), foregroundStrokes = listOf(stroke()))
        assertFalse(FlipaClipLayerRouting.hasExplicitLayerRouting(listOf(frame)))
        assertEquals(2, FlipaClipLayerRouting.requiredLayerCount(listOf(frame)))
        assertEquals(listOf(frame.backgroundStrokes.single()), FlipaClipLayerRouting.contentForLayer(frame, 1).strokes)
        assertEquals(listOf(frame.foregroundStrokes.single()), FlipaClipLayerRouting.contentForLayer(frame, 2).strokes)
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
        assertTrue(FlipaClipLayerRouting.hasExplicitLayerRouting(listOf(frame)))
        assertEquals(5, FlipaClipLayerRouting.requiredLayerCount(listOf(frame)))
        assertEquals(listOf(background), FlipaClipLayerRouting.contentForLayer(frame, 1).strokes)
        assertEquals(listOf(midground), FlipaClipLayerRouting.contentForLayer(frame, 2).strokes)
        assertEquals(listOf(character), FlipaClipLayerRouting.contentForLayer(frame, 3).strokes)
        assertEquals(listOf(effectsFill), FlipaClipLayerRouting.contentForLayer(frame, 5).fills)
        assertTrue(FlipaClipLayerRouting.contentForLayer(frame, 4).strokes.isEmpty())
    }

    @Test
    fun explicitIndexOverridesLegacyArrayGroup() {
        val placedInForegroundArray = stroke(1)
        val frame = AnimationFrame(foregroundStrokes = listOf(placedInForegroundArray))
        assertEquals(listOf(placedInForegroundArray), FlipaClipLayerRouting.contentForLayer(frame, 1).strokes)
        assertTrue(FlipaClipLayerRouting.contentForLayer(frame, 2).strokes.isEmpty())
    }

    @Test
    fun invalidIndicesNeverResolveToDrawableLayerContent() {
        val frame = AnimationFrame(foregroundStrokes = listOf(stroke(129)))
        assertTrue(FlipaClipLayerRouting.contentForLayer(frame, 129).strokes.isEmpty())
    }
}

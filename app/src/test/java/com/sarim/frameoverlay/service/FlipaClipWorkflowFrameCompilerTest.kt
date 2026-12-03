package com.sarim.frameoverlay.service

import android.graphics.PointF
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipWorkflowFrameCompilerTest {
    private fun point(x: Float, y: Float) = PointF().apply { this.x = x; this.y = y }

    private fun scene(cels: List<FlipaClipCelSpec> = listOf(
        FlipaClipCelSpec("bg", 0, "sky"),
        FlipaClipCelSpec("character", 2, "pose")
    )) = FlipaClipSceneSpec(
        durationMs = 125L, fps = 24,
        layers = listOf(
            FlipaClipLayerSpec("bg", "Background", LayerRole.BACKGROUND),
            FlipaClipLayerSpec("character", "Character", LayerRole.CHARACTER)
        ),
        cels = cels
    )

    private fun artwork() = mapOf(
        "sky" to FlipaClipCelArtwork(listOf(NormalizedStroke(listOf(point(0.1f, 0.1f), point(0.9f, 0.1f))))),
        "pose" to FlipaClipCelArtwork(listOf(NormalizedStroke(listOf(point(0.4f, 0.2f), point(0.5f, 0.8f)))))
    )

    @Test fun compilesIndependentCelsIntoOrderedExplicitLayerFrames() {
        val result = FlipaClipWorkflowFrameCompiler.compile(scene(), 1, artwork())
        assertTrue(result is FlipaClipWorkflowCompileResult.Success)
        val compiled = result as FlipaClipWorkflowCompileResult.Success
        assertEquals(3, compiled.frames.size)
        assertEquals(1, compiled.frames[0].foregroundStrokes.single().layerIndex)
        assertTrue(compiled.frames[1].foregroundStrokes.isEmpty())
        assertEquals(2, compiled.frames[2].foregroundStrokes.single().layerIndex)
        assertTrue(compiled.warnings.isNotEmpty())
    }

    @Test fun duplicateCelReplaysTheSourceArtworkOnTheDestinationFrame() {
        val cels = listOf(
            FlipaClipCelSpec("character", 0, "pose"),
            FlipaClipCelSpec("character", 1, "pose", duplicateFromFrameIndex = 0)
        )
        val result = FlipaClipWorkflowFrameCompiler.compile(scene(cels), 1, artwork())
        assertTrue(result is FlipaClipWorkflowCompileResult.Success)
        val compiled = result as FlipaClipWorkflowCompileResult.Success
        assertEquals(compiled.frames[0].foregroundStrokes, compiled.frames[1].foregroundStrokes)
        assertTrue(compiled.warnings.any { it.contains("native cel duplication/exposure stretching is not performed") })
    }

    @Test fun exposureHoldReplaysTheSameArtworkAcrossEveryHeldFrame() {
        val result = FlipaClipWorkflowFrameCompiler.compile(
            scene(listOf(FlipaClipCelSpec("bg", 0, "sky", holdThroughFrame = 2))), 1, artwork()
        )
        assertTrue(result is FlipaClipWorkflowCompileResult.Success)
        val compiled = result as FlipaClipWorkflowCompileResult.Success
        assertEquals(1, compiled.frames[0].foregroundStrokes.size)
        assertEquals(compiled.frames[0].foregroundStrokes, compiled.frames[1].foregroundStrokes)
        assertEquals(compiled.frames[1].foregroundStrokes, compiled.frames[2].foregroundStrokes)
        assertTrue(compiled.warnings.any { it.contains("frame-by-frame") })
    }

    @Test fun rejectsMissingOrEmptyArtworkPayloads() {
        assertTrue(FlipaClipWorkflowFrameCompiler.compile(scene(), 1, emptyMap()) is FlipaClipWorkflowCompileResult.Invalid)
        val empty = mapOf("sky" to FlipaClipCelArtwork(emptyList()))
        val result = FlipaClipWorkflowFrameCompiler.compile(scene(listOf(FlipaClipCelSpec("bg", 0, "sky"))), 1, empty)
        assertTrue(result is FlipaClipWorkflowCompileResult.Invalid)
    }

    @Test fun rejectsAmbiguousStartingTimelineAndExcessiveFrameCount() {
        assertTrue(FlipaClipWorkflowFrameCompiler.compile(scene(), 2, artwork()) is FlipaClipWorkflowCompileResult.Invalid)
        val longScene = scene(emptyList()).copy(durationMs = 500_000L, fps = 24)
        assertTrue(FlipaClipWorkflowFrameCompiler.compile(longScene, 1, emptyMap()) is FlipaClipWorkflowCompileResult.Invalid)
    }

    @Test fun rejectsScenesWithoutDrawableCels() {
        val result = FlipaClipWorkflowFrameCompiler.compile(scene(emptyList()), 1, emptyMap())
        assertTrue(result is FlipaClipWorkflowCompileResult.Invalid)
        assertTrue((result as FlipaClipWorkflowCompileResult.Invalid).reasons.any { it.contains("at least one drawable cel") })
    }

    @Test fun rejectsMoreLayersThanTheLiveRouterCanAddress() {
        val layers = (1..129).map { FlipaClipLayerSpec("layer-$it", "Layer $it", LayerRole.FOREGROUND) }
        val oversized = FlipaClipSceneSpec(
            durationMs = 125L, fps = 24, layers = layers,
            cels = listOf(FlipaClipCelSpec("layer-129", 0, "pose"))
        )
        val result = FlipaClipWorkflowFrameCompiler.compile(oversized, 1, artwork())
        assertTrue(result is FlipaClipWorkflowCompileResult.Invalid)
        assertTrue((result as FlipaClipWorkflowCompileResult.Invalid).reasons.any { it.contains("at most 128 layers") })
    }
}

package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.FlipaClipDrawConfig
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlipaClipDrawRequestValidatorTest {
    private val validFrames = listOf(AnimationFrame())

    @Test
    fun acceptsAValidDefaultDrawRequest() {
        assertNull(FlipaClipDrawRequestValidator.failureReason(validFrames, FlipaClipDrawConfig()))
    }

    @Test
    fun rejectsNonPositiveStartingCelInsteadOfProducingAnEmptySuccessfulQueue() {
        val reason = FlipaClipDrawRequestValidator.failureReason(
            validFrames, FlipaClipDrawConfig(startFromCel = 0)
        )
        assertEquals("Starting cel must be a 1-based positive number.", reason)
    }

    @Test
    fun rejectsUnknownOrNonFiniteBrushSettings() {
        assertEquals(
            "Brush settings contain an unknown property or a non-finite value.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(brushProperties = mapOf("mystery" to 0.5f))
            )
        )
        assertEquals(
            "Brush settings contain an unknown property or a non-finite value.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(brushProperties = mapOf("opacity" to Float.NaN))
            )
        )
    }

    @Test
    fun rejectsInvalidBucketThresholds() {
        assertEquals(
            "Bucket threshold must be a finite percentage between 0 and 100.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(bucketThresholdPercent = 100.1f)
            )
        )
    }

    @Test
    fun rejectsExplicitLayerIndicesOutsideSupportedRange() {
        val frames = listOf(
            AnimationFrame(foregroundStrokes = listOf(
                NormalizedStroke(points = emptyList(), layerIndex = 129)
            ))
        )
        assertEquals(
            "An explicit FlipaClip layer index is outside the supported range 1..128.",
            FlipaClipDrawRequestValidator.failureReason(frames, FlipaClipDrawConfig())
        )
    }

    @Test
    fun rejectsEmptyProjectsBeforeEditorInspection() {
        assertEquals(
            "No animation frames were supplied.",
            FlipaClipDrawRequestValidator.failureReason(emptyList(), FlipaClipDrawConfig())
        )
    }
}

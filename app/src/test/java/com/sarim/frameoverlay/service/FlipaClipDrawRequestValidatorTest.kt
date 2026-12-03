package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.FlipaClipDrawConfig
import com.sarim.frameoverlay.model.FillTarget
import android.graphics.PointF
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlipaClipDrawRequestValidatorTest {
    private val validFrames = listOf(AnimationFrame())

    // android.graphics.PointF constructors are stubbed in local JVM tests; assign fields directly.
    private fun point(x: Float, y: Float) = PointF().apply {
        this.x = x
        this.y = y
    }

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
    fun rejectsStartingFrameOutsideTheSuppliedFrameList() {
        assertEquals(
            "Starting frame index must be between 0 and 0.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(startFromFrame = 1)
            )
        )
        assertEquals(
            "Starting frame index must be between 0 and 0.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(startFromFrame = -1)
            )
        )
    }

    @Test
    fun rejectsNonFiniteStrokePointsAndNonPositiveStrokeDurations() {
        val invalidPoint = validFrames.map { frame ->
            frame.copy(foregroundStrokes = listOf(
                NormalizedStroke(points = listOf(point(Float.NaN, 0.5f), point(0.8f, 0.8f)))
            ))
        }
        assertEquals(
            "Stroke durations must be positive and stroke coordinates must be finite.",
            FlipaClipDrawRequestValidator.failureReason(invalidPoint, FlipaClipDrawConfig())
        )
        val invalidDuration = validFrames.map { frame ->
            frame.copy(foregroundStrokes = listOf(
                NormalizedStroke(points = listOf(point(0.2f, 0.2f), PointF(0.8f, 0.8f)), durationMs = 0L)
            ))
        }
        assertEquals(
            "Stroke durations must be positive and stroke coordinates must be finite.",
            FlipaClipDrawRequestValidator.failureReason(invalidDuration, FlipaClipDrawConfig())
        )
    }

    @Test
    fun rejectsNonFiniteOrOutOfCanvasBucketFillPoints() {
        val invalid = validFrames.map { frame ->
            frame.copy(foregroundFills = listOf(FillTarget(point(1.01f, 0.5f))))
        }
        assertEquals(
            "Bucket fill points must be finite and inside the normalized canvas (0..1).",
            FlipaClipDrawRequestValidator.failureReason(invalid, FlipaClipDrawConfig())
        )
        val nonFinite = validFrames.map { frame ->
            frame.copy(foregroundFills = listOf(FillTarget(point(0.5f, Float.POSITIVE_INFINITY))))
        }
        assertEquals(
            "Bucket fill points must be finite and inside the normalized canvas (0..1).",
            FlipaClipDrawRequestValidator.failureReason(nonFinite, FlipaClipDrawConfig())
        )
    }

    @Test
    fun rejectsInvalidStrokeSpeedAndNegativeActionDelays() {
        assertEquals(
            "Stroke speed scale must be finite and greater than 0.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(strokeSpeedScale = Float.NaN)
            )
        )
        assertEquals(
            "FlipaClip action delays cannot be negative.",
            FlipaClipDrawRequestValidator.failureReason(
                validFrames, FlipaClipDrawConfig(nextFrameDelayMs = -1L)
            )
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

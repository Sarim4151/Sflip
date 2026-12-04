package com.sarim.frameoverlay.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipArtworkSimilarityVerifierTest {
    private val canvas = FlipaClipNormalizedCanvasBounds(0.1f, 0.1f, 0.9f, 0.9f)

    @Test
    fun acceptsIdenticalCanvasPixels() {
        val pixels = IntArray(100 * 100) { 0xFFB0B0B0.toInt() }
        val result = FlipaClipArtworkSimilarityVerifier.compare(
            pixels, pixels.copyOf(), 100, 100, canvas
        )
        assertNotNull(result)
        assertTrue(result!!.visuallyEquivalent)
        assertTrue(result.changedPixelRatio == 0f)
    }

    @Test
    fun rejectsAVisibleArtworkChangeInsideCanvas() {
        val before = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        val after = before.copyOf()
        for (y in 45..49) for (x in 45..49) after[y * 100 + x] = 0xFF000000.toInt()
        val result = FlipaClipArtworkSimilarityVerifier.compare(
            before, after, 100, 100, canvas
        )
        assertNotNull(result)
        assertFalse(result!!.visuallyEquivalent)
    }

    @Test
    fun ignoresTimelineAndToolbarChangesOutsideCalibratedCanvas() {
        val before = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        val after = before.copyOf()
        for (y in 0..9) for (x in 0..99) after[y * 100 + x] = 0xFF000000.toInt()
        for (y in 90..99) for (x in 0..99) after[y * 100 + x] = 0xFF000000.toInt()
        val result = FlipaClipArtworkSimilarityVerifier.compare(
            before, after, 100, 100, canvas
        )
        assertNotNull(result)
        assertTrue(result!!.visuallyEquivalent)
    }

    @Test
    fun toleratesSparseLowLevelAntialiasingNoise() {
        val before = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        val after = before.copyOf()
        after[50 * 100 + 50] = 0xFFFDFDFD.toInt()
        val result = FlipaClipArtworkSimilarityVerifier.compare(
            before, after, 100, 100, canvas
        )
        assertNotNull(result)
        assertTrue(result!!.visuallyEquivalent)
    }

    @Test
    fun rejectsMismatchedScreenshotDimensions() {
        val result = FlipaClipArtworkSimilarityVerifier.compare(
            IntArray(100), IntArray(100), 10, 10, canvas
        )
        assertTrue(result == null)
    }
}

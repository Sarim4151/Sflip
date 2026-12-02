package com.sarim.frameoverlay.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipCanvasChangeVerifierTest {
    private val canvas = FlipaClipNormalizedCanvasBounds(0.1f, 0.1f, 0.9f, 0.9f)

    @Test
    fun detectsChangesInsideCanvas() {
        val before = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        val after = before.copyOf()
        for (y in 45..54) for (x in 45..54) after[y * 100 + x] = 0xFF000000.toInt()
        assertTrue(FlipaClipCanvasChangeVerifier.hasVisibleChange(before, after, 100, 100, canvas))
    }

    @Test
    fun ignoresChangesOutsideCanvas() {
        val before = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        val after = before.copyOf()
        for (y in 0..8) for (x in 0..8) after[y * 100 + x] = 0xFF000000.toInt()
        assertFalse(FlipaClipCanvasChangeVerifier.hasVisibleChange(before, after, 100, 100, canvas))
    }

    @Test
    fun ignoresTinyAntialiasingNoise() {
        val before = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        val after = before.copyOf()
        after[50 * 100 + 50] = 0xFFFDFDFD.toInt()
        assertFalse(FlipaClipCanvasChangeVerifier.hasVisibleChange(before, after, 100, 100, canvas))
    }

    @Test
    fun rejectsInvalidImageBufferDimensions() {
        val failure = runCatching {
            FlipaClipCanvasChangeVerifier.hasVisibleChange(IntArray(10), IntArray(10), 4, 4, canvas)
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }
}

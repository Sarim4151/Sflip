package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipReferenceIconRecognizerTest {
    @Test
    fun suppliedReferenceSetHasEnoughForegroundSamplesForCoreTools() {
        assertTrue(FlipaClipReferenceIconRecognizer.templateSampleCount() >= 200)
    }

    @Test
    fun referenceScreenshotGateUsesFloatingPointAspectRatio() {
        assertTrue(FlipaClipReferenceIconRecognizer.isReferenceScreenshot(288, 640))
        assertTrue(FlipaClipReferenceIconRecognizer.isReferenceScreenshot(1080, 2400))
        assertFalse(FlipaClipReferenceIconRecognizer.isReferenceScreenshot(640, 288))
        assertFalse(FlipaClipReferenceIconRecognizer.isReferenceScreenshot(288, 600))
    }

    @Test
    fun canvasAspectLabelsSeparateTallAndWideLayouts() {
        assertEquals("Tall canvas (9:16-like)", FlipaClipReferenceIconRecognizer.canvasAspectLabel(0.56f))
        assertEquals("Wide canvas (16:9-like)", FlipaClipReferenceIconRecognizer.canvasAspectLabel(1.78f))
        assertEquals("Canvas not detected", FlipaClipReferenceIconRecognizer.canvasAspectLabel(null))
    }


    @Test
    fun largestCanvasComponentIsFoundWithoutPortraitOrientationAssumptions() {
        val width = 240
        val height = 120
        val dark = 0xff202020.toInt()
        val white = 0xfff5f5f5.toInt()
        val pixels = IntArray(width * height) { dark }
        for (y in 20 until 100) for (x in 30 until 210) pixels[y * width + x] = white
        assertEquals(
            IntRect(30, 20, 210, 100),
            FlipaClipReferenceIconRecognizer.findLargestBrightCanvasRegion(pixels, width, height)
        )
    }

    @Test
    fun competingBrightRegionsAreRejectedAsAmbiguous() {
        val width = 240
        val height = 120
        val dark = 0xff202020.toInt()
        val white = 0xfff5f5f5.toInt()
        val pixels = IntArray(width * height) { dark }
        for (y in 20 until 90) for (x in 20 until 100) pixels[y * width + x] = white
        for (y in 20 until 90) for (x in 130 until 210) pixels[y * width + x] = white
        assertEquals(
            null,
            FlipaClipReferenceIconRecognizer.findLargestBrightCanvasRegion(pixels, width, height)
        )
    }

    @Test
    fun exactForegroundMaskScoresAsFullMatch() {
        val rows = List(16) { y -> if (y == 8) "0000000110000000" else "0000000000000000" }
        val pixels = IntArray(64 * 64) { 0xff202020.toInt() }
        pixels[33 * 64 + 32] = 0xffffffff.toInt()
        pixels[33 * 64 + 33] = 0xffffffff.toInt()
        val score = FlipaClipReferenceIconRecognizer.bestTemplateScore(
            pixels = pixels,
            width = 64,
            height = 64,
            rows = rows,
            centerX = 32f,
            centerY = 32f,
            unit = 1f,
            searchRadius = 0
        ).first
        assertEquals(1f, score, 0f)
    }
}

package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.file.Files
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KinetiFrameApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RasterBrushQualityAndLayerTest {

    private fun extractPixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    @Test
    fun stylusTiltAndOrientationElongateFootprintWhileFingerNeverFabricatesTilt() {
        val engine = RasterDabBrushEngine()
        val upright = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val tilted = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val fingerRawTilt = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val fingerZeroTilt = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        try {
            val preset = RasterBrushPresets.CHARCOAL_DRY.copy(
                baseSizePx = 28f,
                tiltToScaleX = 1.8f,
                grainStrength = 0f,
                scatterFraction = 0f,
                sizeJitter = 0f,
            )
            val uprightPoint = listOf(TouchPoint(80f, 80f, pressure = 1f, tilt = 0f, orientation = 0f, timestamp = 1_000L))
            val tiltedPoint = listOf(TouchPoint(80f, 80f, pressure = 1f, tilt = 1.2f, orientation = 0f, timestamp = 1_000L))

            val uprightReceipt = engine.renderStroke(upright, RasterStrokeInput(uprightPoint, isStylus = true, Color.BLACK, preset, seed = 5L))
            val tiltedReceipt = engine.renderStroke(tilted, RasterStrokeInput(tiltedPoint, isStylus = true, Color.BLACK, preset, seed = 5L))

            val uprightPainted = extractPixels(upright).count { Color.alpha(it) > 8 }
            val tiltedPainted = extractPixels(tilted).count { Color.alpha(it) > 8 }
            assertTrue("Tilted stylus shading must cover a wider footprint ($tiltedPainted > $uprightPainted)", tiltedPainted > uprightPainted)
            assertTrue("Tilted stylus dirty width must widen (${tiltedReceipt.dirtyBounds.width()} > ${uprightReceipt.dirtyBounds.width()})", tiltedReceipt.dirtyBounds.width() > uprightReceipt.dirtyBounds.width())

            // Finger contact must ignore any raw tilt/orientation telemetry and never fabricate tilt
            engine.renderStroke(fingerRawTilt, RasterStrokeInput(tiltedPoint, isStylus = false, Color.BLACK, preset, seed = 5L))
            engine.renderStroke(fingerZeroTilt, RasterStrokeInput(uprightPoint, isStylus = false, Color.BLACK, preset, seed = 5L))
            assertArrayEquals(
                "Finger strokes must never fabricate stylus tilt",
                extractPixels(fingerZeroTilt),
                extractPixels(fingerRawTilt),
            )
        } finally {
            upright.recycle()
            tilted.recycle()
            fingerRawTilt.recycle()
            fingerZeroTilt.recycle()
            engine.release()
        }
    }

    @Test
    fun worldSpacePaperGrainModulatesStrokeAlphaDeterministically() {
        val engine = RasterDabBrushEngine()
        val smooth = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        val grained = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        try {
            val basePreset = RasterBrushPresets.SOFT_PAINT.copy(baseSizePx = 36f, opacity = 1f, flow = 1f)
            val point = listOf(TouchPoint(60f, 60f, pressure = 1f, timestamp = 1_000L))
            engine.renderStroke(smooth, RasterStrokeInput(point, isStylus = true, Color.BLACK, basePreset.copy(grainStrength = 0f), seed = 1L))
            engine.renderStroke(grained, RasterStrokeInput(point, isStylus = true, Color.BLACK, basePreset.copy(grainStrength = 0.75f), seed = 1L))

            val smoothPx = extractPixels(smooth)
            val grainedPx = extractPixels(grained)
            assertFalse("World-space grain must visibly modulate painted pixels", smoothPx.contentEquals(grainedPx))
            val smoothSum = smoothPx.sumOf { Color.alpha(it) }
            val grainedSum = grainedPx.sumOf { Color.alpha(it) }
            assertTrue("Paper grain tooth should lower total alpha deposit relative to flat solid fill", grainedSum < smoothSum)
        } finally {
            smooth.recycle()
            grained.recycle()
            engine.release()
        }
    }

    @Test
    fun alphaLockRestrictsNewPaintStrictlyToExistingOpaquePixels() {
        val engine = RasterDabBrushEngine()
        val cel = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        try {
            // Paint only the left half [0..49] opaque blue; right half [50..99] stays transparent
            for (y in 0 until 100) {
                for (x in 0 until 50) {
                    cel.setPixel(x, y, Color.BLUE)
                }
            }
            val acrossMidline = listOf(
                TouchPoint(20f, 50f, pressure = 1f, timestamp = 1_000L),
                TouchPoint(80f, 50f, pressure = 1f, timestamp = 1_020L),
            )
            engine.renderStroke(
                targetBitmap = cel,
                input = RasterStrokeInput(
                    points = acrossMidline,
                    isStylus = true,
                    color = Color.RED,
                    preset = RasterBrushPresets.INK_PEN.copy(baseSizePx = 20f),
                    seed = 12L,
                ),
                alphaLock = true,
            )

            // Left side along stroke must have picked up red paint
            assertTrue("Alpha-locked stroke must paint over existing opaque pixels", Color.red(cel.getPixel(35, 50)) > 180)
            // Right side (originally transparent) must remain 100% transparent
            assertEquals("Alpha lock must keep originally transparent pixels untouched", 0, Color.alpha(cel.getPixel(65, 50)))
        } finally {
            cel.recycle()
            engine.release()
        }
    }

    @Test
    fun layerCompositorProducesAccurateMultiplyScreenOverlayAddAndClippingMaskResults() {
        val w = 16
        val h = 16
        val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            // Left half opaque mid-gray (128, 128, 128); right half transparent
            for (y in 0 until h) {
                for (x in 0 until w / 2) setPixel(x, y, Color.rgb(128, 128, 128))
            }
        }
        val top = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(200, 100, 50))
        }
        try {
            // Multiply + Clipping Mask
            val multiplied = RasterLayerCompositor.compose(
                w, h,
                listOf(
                    RasterLayerSurface("base", zIndex = 0, bitmap = base),
                    RasterLayerSurface("shade", zIndex = 1, blendMode = RasterBlendMode.MULTIPLY, clipToBelow = true, bitmap = top),
                ),
            )
            // Screen
            val screened = RasterLayerCompositor.compose(
                w, h,
                listOf(
                    RasterLayerSurface("base", zIndex = 0, bitmap = base),
                    RasterLayerSurface("glow", zIndex = 1, blendMode = RasterBlendMode.SCREEN, clipToBelow = true, bitmap = top),
                ),
            )
            // Add
            val added = RasterLayerCompositor.compose(
                w, h,
                listOf(
                    RasterLayerSurface("base", zIndex = 0, bitmap = base),
                    RasterLayerSurface("fx", zIndex = 1, blendMode = RasterBlendMode.ADD, clipToBelow = true, bitmap = top),
                ),
            )
            // Overlay
            val overlaid = RasterLayerCompositor.compose(
                w, h,
                listOf(
                    RasterLayerSurface("base", zIndex = 0, bitmap = base),
                    RasterLayerSurface("ov", zIndex = 1, blendMode = RasterBlendMode.OVERLAY, clipToBelow = true, bitmap = top),
                ),
            )
            try {
                // Clipping mask: right half must remain completely transparent across all modes
                assertEquals(0, Color.alpha(multiplied.getPixel(12, 8)))
                assertEquals(0, Color.alpha(screened.getPixel(12, 8)))
                assertEquals(0, Color.alpha(added.getPixel(12, 8)))

                // Left half (backdrop 128/255 ≈ 0.502, source red 200/255 ≈ 0.784)
                val mulRed = Color.red(multiplied.getPixel(4, 8))
                val scrRed = Color.red(screened.getPixel(4, 8))
                val addRed = Color.red(added.getPixel(4, 8))
                val ovRed = Color.red(overlaid.getPixel(4, 8))

                assertTrue("Multiply red (~100) should darken backdrop, got $mulRed", abs(mulRed - 100) <= 2)
                assertTrue("Screen red (~228) should brighten backdrop, got $scrRed", abs(scrRed - 228) <= 2)
                assertEquals("Add red (128+200 clamped) must saturate at 255", 255, addRed)
                assertTrue("Overlay red (~200) should increase contrast, got $ovRed", abs(ovRed - 200) <= 3)
            } finally {
                multiplied.recycle()
                screened.recycle()
                added.recycle()
                overlaid.recycle()
            }
        } finally {
            base.recycle()
            top.recycle()
        }
    }

    @Test
    fun dirtyRectUndoAndRedoSurviveLayerAndFrameSwitchesWithBoundedMemory() = runBlocking {
        val tempDir = Files.createTempDirectory("sflip-undo-test").toFile()
        val cache = FrameCacheManager(tempDir, scope = this, maxRamBytes = 8 * 1024 * 1024)
        val engine = RasterDabBrushEngine()
        val undo = RasterUndoHistory(maxBytes = 4L * 1024 * 1024, maxEntries = 32)
        try {
            // Stroke 1 on layer-a, frame 0
            engine.renderStrokeToCel(
                frameCache = cache,
                layerId = "layer-a",
                frameIndex = 0,
                stageWidth = 128,
                stageHeight = 128,
                input = RasterStrokeInput(
                    points = listOf(TouchPoint(30f, 30f, pressure = 1f, timestamp = 1_000L)),
                    isStylus = true,
                    color = Color.RED,
                    preset = RasterBrushPresets.INK_PEN.copy(baseSizePx = 16f),
                    seed = 1L,
                ),
                undoHistory = undo,
            )
            // Switch to layer-b, frame 2 and draw Stroke 2
            engine.renderStrokeToCel(
                frameCache = cache,
                layerId = "layer-b",
                frameIndex = 2,
                stageWidth = 128,
                stageHeight = 128,
                input = RasterStrokeInput(
                    points = listOf(TouchPoint(80f, 80f, pressure = 1f, timestamp = 2_000L)),
                    isStylus = true,
                    color = Color.GREEN,
                    preset = RasterBrushPresets.INK_PEN.copy(baseSizePx = 16f),
                    seed = 2L,
                ),
                undoHistory = undo,
            )

            assertEquals(2, undo.undoCount)
            assertTrue("Dirty-rect diff memory must be much smaller than two full bitmaps", undo.totalRetainedBytes < 128 * 128 * 4 * 2)

            // Undo Stroke 2 (layer-b@2) while preserving Stroke 1 (layer-a@0)
            val undone2 = undo.undo(cache)
            assertNotNull(undone2)
            assertEquals("layer-b", undone2!!.layerId)
            assertEquals(2, undone2.frameIndex)
            assertEquals(0, Color.alpha(cache.getFrame("layer-b", 2)!!.getPixel(80, 80)))
            assertTrue(Color.alpha(cache.getFrame("layer-a", 0)!!.getPixel(30, 30)) > 200)

            // Undo Stroke 1 (layer-a@0) across layer/frame boundary
            val undone1 = undo.undo(cache)
            assertNotNull(undone1)
            assertEquals("layer-a", undone1!!.layerId)
            assertEquals(0, Color.alpha(cache.getFrame("layer-a", 0)!!.getPixel(30, 30)))

            // Redo both strokes and verify exact restoration
            undo.redo(cache)
            assertTrue(Color.alpha(cache.getFrame("layer-a", 0)!!.getPixel(30, 30)) > 200)
            undo.redo(cache)
            assertTrue(Color.alpha(cache.getFrame("layer-b", 2)!!.getPixel(80, 80)) > 200)
        } finally {
            engine.release()
            undo.clear()
            tempDir.deleteRecursively()
        }
    }
}

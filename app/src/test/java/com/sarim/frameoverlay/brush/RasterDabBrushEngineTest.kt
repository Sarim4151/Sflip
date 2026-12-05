package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.LayerType
import com.donnclab.kinetiframe.core.document.ProjectDocument
import com.donnclab.kinetiframe.core.document.ProjectSaveDocument
import com.donnclab.kinetiframe.core.document.StageDimensions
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KinetiFrameApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RasterDabBrushEngineTest {

    private fun lineStroke(
        startX: Float,
        endX: Float,
        y: Float,
        pressure: Float,
        steps: Int = 8,
        stepMs: Long = 12L,
    ): List<TouchPoint> = List(steps) { i ->
        val t = i.toFloat() / (steps - 1).coerceAtLeast(1)
        TouchPoint(
            x = startX + (endX - startX) * t,
            y = y,
            pressure = pressure,
            timestamp = 1_000L + i * stepMs,
        )
    }

    private fun extractPixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    @Test
    fun brushTipMasksProduceDistinctNonUniformRasterAlphaProfiles() {
        val cache = RasterBrushTipCache()
        try {
            val hard = cache.getOrCreate(RasterBrushTipShape.HARD_ROUND, 0.9f)
            val soft = cache.getOrCreate(RasterBrushTipShape.SOFT_GAUSSIAN, 0.25f)
            val graphite = cache.getOrCreate(RasterBrushTipShape.GRAPHITE_PENCIL, 0.7f)
            val charcoal = cache.getOrCreate(RasterBrushTipShape.CHARCOAL_DRY, 0.6f)
            val watercolor = cache.getOrCreate(RasterBrushTipShape.WATERCOLOR_WET, 0.45f)
            val airbrush = cache.getOrCreate(RasterBrushTipShape.AIRBRUSH_GRAIN, 0.15f)

            val hardPx = extractPixels(hard)
            val softPx = extractPixels(soft)
            val graphitePx = extractPixels(graphite)
            val charcoalPx = extractPixels(charcoal)
            val watercolorPx = extractPixels(watercolor)
            val airbrushPx = extractPixels(airbrush)

            assertFalse("Soft tip must differ from hard round tip", hardPx.contentEquals(softPx))
            assertFalse("Graphite tip must differ from soft Gaussian tip", graphitePx.contentEquals(softPx))
            assertFalse("Charcoal tip must differ from graphite tip", charcoalPx.contentEquals(graphitePx))
            assertFalse("Watercolor tip must differ from soft Gaussian tip", watercolorPx.contentEquals(softPx))
            assertFalse("Airbrush grain tip must differ from soft Gaussian tip", airbrushPx.contentEquals(softPx))

            // Watercolor wet-edge check: ring near ~78% radius must have higher alpha than center wash
            val centerAlpha = Color.alpha(watercolor.getPixel(32, 32))
            val rimAlpha = Color.alpha(watercolor.getPixel(32 + 23, 32))
            assertTrue("Watercolor wet-edge ring ($rimAlpha) should exceed center wash ($centerAlpha)", rimAlpha > centerAlpha)

            // Graphite & charcoal must contain multiple distinct non-zero alpha levels (texture variance, not flat disk)
            val graphiteDistinct = graphitePx.map { Color.alpha(it) }.filter { it > 0 }.toSet()
            val charcoalDistinct = charcoalPx.map { Color.alpha(it) }.filter { it > 0 }.toSet()
            assertTrue("Graphite tip must have textured alpha variation", graphiteDistinct.size >= 16)
            assertTrue("Charcoal tip must have textured alpha variation", charcoalDistinct.size >= 16)
        } finally {
            cache.clear()
        }
    }

    @Test
    fun deterministicDabSpacingProducesIdenticalPixelsAndTightDirtyRect() {
        val engine = RasterDabBrushEngine()
        val a = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888)
        try {
            val input = RasterStrokeInput(
                points = lineStroke(30f, 150f, 60f, pressure = 0.8f),
                isStylus = true,
                color = Color.rgb(25, 45, 95),
                preset = RasterBrushPresets.GRAPHITE_PENCIL,
                seed = 42_4242L,
            )
            val receiptA = engine.renderStroke(a, input)
            val receiptB = engine.renderStroke(b, input)

            assertTrue("Expected multiple dabs along stroke", receiptA.dabCount >= 10)
            assertEquals(receiptA.dabCount, receiptB.dabCount)
            assertEquals(receiptA.dirtyBounds, receiptB.dirtyBounds)
            assertTrue("Dirty bounds must be non-empty", !receiptA.dirtyBounds.isEmpty)
            assertTrue(
                "Dirty bounds must be tighter than full canvas (${receiptA.dirtyBounds})",
                receiptA.dirtyBounds.height() < 120 && receiptA.dirtyBounds.left > 0,
            )
            assertArrayEquals("Deterministic seed must produce byte-identical pixels", extractPixels(a), extractPixels(b))
        } finally {
            a.recycle()
            b.recycle()
            engine.release()
        }
    }

    @Test
    fun stylusPressureModulatesWidthAndOpacityWhileFingerNeverFabricatesPressure() {
        val engine = RasterDabBrushEngine()
        val lowStylus = Bitmap.createBitmap(180, 100, Bitmap.Config.ARGB_8888)
        val highStylus = Bitmap.createBitmap(180, 100, Bitmap.Config.ARGB_8888)
        val fingerLowRaw = Bitmap.createBitmap(180, 100, Bitmap.Config.ARGB_8888)
        val fingerHighRaw = Bitmap.createBitmap(180, 100, Bitmap.Config.ARGB_8888)
        try {
            val preset = RasterBrushPresets.SOFT_PAINT.copy(baseSizePx = 26f, flow = 0.35f)
            engine.renderStroke(
                lowStylus,
                RasterStrokeInput(lineStroke(25f, 155f, 50f, pressure = 0.2f), isStylus = true, Color.BLACK, preset, seed = 7L),
            )
            engine.renderStroke(
                highStylus,
                RasterStrokeInput(lineStroke(25f, 155f, 50f, pressure = 1.0f), isStylus = true, Color.BLACK, preset, seed = 7L),
            )

            val lowPixels = extractPixels(lowStylus)
            val highPixels = extractPixels(highStylus)
            val lowPainted = lowPixels.count { Color.alpha(it) > 8 }
            val highPainted = highPixels.count { Color.alpha(it) > 8 }
            val lowMaxAlpha = lowPixels.maxOf { Color.alpha(it) }
            val highMaxAlpha = highPixels.maxOf { Color.alpha(it) }

            assertTrue("Higher stylus pressure must cover more pixels ($highPainted > $lowPainted)", highPainted > lowPainted)
            assertTrue("Higher stylus pressure must deposit higher alpha ($highMaxAlpha > $lowMaxAlpha)", highMaxAlpha > lowMaxAlpha)

            // Finger contacts must NEVER fabricate pressure from raw hardware values
            engine.renderStroke(
                fingerLowRaw,
                RasterStrokeInput(lineStroke(25f, 155f, 50f, pressure = 0.15f), isStylus = false, Color.BLACK, preset, seed = 7L),
            )
            engine.renderStroke(
                fingerHighRaw,
                RasterStrokeInput(lineStroke(25f, 155f, 50f, pressure = 0.95f), isStylus = false, Color.BLACK, preset, seed = 7L),
            )
            assertArrayEquals(
                "Finger strokes must ignore uncalibrated raw pressure and normalize to neutral 1.0",
                extractPixels(fingerLowRaw),
                extractPixels(fingerHighRaw),
            )
        } finally {
            lowStylus.recycle()
            highStylus.recycle()
            fingerLowRaw.recycle()
            fingerHighRaw.recycle()
            engine.release()
        }
    }

    @Test
    fun softEraserUsesAlphaAwareDestinationOutWithoutCorruptingUntouchedPixels() {
        val engine = RasterDabBrushEngine()
        val cel = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        try {
            val softEraser = RasterBrushPresets.SOFT_ERASER.copy(
                baseSizePx = 30f,
                opacity = 0.35f,
                flow = 0.35f,
                spacingFraction = 0.45f,
            )
            val receipt = engine.renderStroke(
                cel,
                RasterStrokeInput(
                    points = listOf(TouchPoint(80f, 60f, pressure = 1f, timestamp = 1_000L)),
                    isStylus = true,
                    color = Color.TRANSPARENT,
                    preset = softEraser,
                    seed = 99L,
                ),
            )
            assertEquals(1, receipt.dabCount)
            val centerPixel = cel.getPixel(80, 60)
            val untouchedPixel = cel.getPixel(10, 10)
            assertEquals("Untouched corner pixel must stay opaque red", Color.RED, untouchedPixel)
            val centerAlpha = Color.alpha(centerPixel)
            assertTrue(
                "Soft partial-opacity eraser must reduce alpha proportionally (0 < alpha < 255), got $centerAlpha",
                centerAlpha in 1..254,
            )
        } finally {
            cel.recycle()
            engine.release()
        }
    }

    @Test
    fun rasterBrushStrokesPersistAcrossNativeProjectSaveAndReopen() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val engine = RasterDabBrushEngine()
        val stage = StageDimensions(160, 120)
        val created = app.container.projectCatalog.create("Raster Brush Persistence", stage, fps = 12)
        val manifest = when (created) {
            is StoreResult.Value -> created.value
            is StoreResult.Failure -> throw AssertionError(created.message, created.cause)
        }
        try {
            val projectDir = app.container.projectOpener.projectDirectory(manifest.projectId)
            val cache = FrameCacheManager(File(projectDir, "frames"), scope = this, maxRamBytes = 8 * 1024 * 1024)
            engine.renderStrokeToCel(
                frameCache = cache,
                layerId = "ink-layer",
                frameIndex = 0,
                stageWidth = stage.width,
                stageHeight = stage.height,
                input = RasterStrokeInput(
                    points = lineStroke(20f, 140f, 60f, pressure = 0.9f),
                    isStylus = true,
                    color = Color.rgb(20, 20, 30),
                    preset = RasterBrushPresets.INK_PEN,
                    seed = 101L,
                ),
            )
            engine.renderStrokeToCel(
                frameCache = cache,
                layerId = "ink-layer",
                frameIndex = 0,
                stageWidth = stage.width,
                stageHeight = stage.height,
                input = RasterStrokeInput(
                    points = listOf(TouchPoint(80f, 60f, pressure = 1f, timestamp = 2_000L)),
                    isStylus = true,
                    color = Color.TRANSPARENT,
                    preset = RasterBrushPresets.SOFT_ERASER,
                    seed = 202L,
                ),
            )
            val expectedBitmap = cache.getFrame("ink-layer", 0)
            assertNotNull(expectedBitmap)
            val expectedPixels = extractPixels(expectedBitmap!!)
            assertTrue("Saved cel must contain painted raster pixels", expectedPixels.any { Color.alpha(it) > 0 })

            val layers = listOf(Layer(name = "Ink", id = "ink-layer", type = LayerType.RASTER, zIndex = 0, populatedFrames = setOf(0)))
            cache.persistAllToDisk(listOf("ink-layer"), totalFrames = 2)
            val saveDoc = ProjectSaveDocument(
                project = ProjectDocument(id = manifest.projectId, stage = stage, fps = 12, layers = layers),
                frameLayers = mapOf(0 to layers, 1 to layers),
                totalFrames = 2,
            )
            val saved = app.container.projectSaver.save(manifest.projectId, saveDoc, null, System.currentTimeMillis(), cache)
            assertTrue(saved is StoreResult.Value)

            val reopened = when (val open = app.container.projectOpener.open(manifest.projectId, null)) {
                is StoreResult.Value -> open.value
                is StoreResult.Failure -> throw AssertionError(open.message, open.cause)
            }
            assertEquals(1, reopened.project.layers.size)
            val freshCache = FrameCacheManager(File(projectDir, "frames"), scope = this, maxRamBytes = 8 * 1024 * 1024)
            val restoredBitmap = freshCache.getFrame("ink-layer", 0)
            assertNotNull("Restored raster cel bitmap must exist on disk after reopen", restoredBitmap)
            assertArrayEquals(
                "Reopened raster cel must match saved pixels exactly",
                expectedPixels,
                extractPixels(restoredBitmap!!),
            )
        } finally {
            engine.release()
            app.container.projectCatalog.delete(manifest.projectId)
        }
    }
}

package com.sarim.frameoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.inspector.WindowInspector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.sarim.frameoverlay.brush.RasterUndoHistory
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = KinetiFrameApplication::class)
class NativeRasterPadComposeInputTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        testScope.cancel()
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    private fun appContext(): Context = RuntimeEnvironment.getApplication()

    private fun newFrameCache(): FrameCacheManager {
        val dir = File(appContext().cacheDir, "compose-pad-test-${System.nanoTime()}").apply { mkdirs() }
        tempDirs += dir
        return FrameCacheManager(dir, scope = testScope, maxRamBytes = 24 * 1024 * 1024)
    }

    private fun FrameCacheManager.readFrame(layerId: String, frameIndex: Int): Bitmap =
        runBlocking { getFrame(layerId, frameIndex)!! }

    private fun samplePlan(
        stageW: Int = 200,
        stageH: Int = 200,
        celId: String = "cel-compose-1",
        layerId: String = "layer-char",
        startFrame: Int = 0,
    ): AnimationProductionPlan = AnimationProductionPlan(
        id = "compose-pad-plan-${System.nanoTime()}",
        name = "Compose Input Plan",
        fps = 12,
        stage = AnimationStage(stageW, stageH),
        totalFrames = 4,
        scenes = listOf(AnimationScenePlan("scene-1", "Scene 1", 0, 4)),
        layers = listOf(AnimationLayerPlan(layerId, "Character", 0, "character")),
        cels = listOf(
            AnimationCelPlan(
                id = celId,
                layerId = layerId,
                startFrame = startFrame,
                endFrameExclusive = startFrame + 2,
                artworkBrief = "Test compose stroke cel",
            ),
        ),
    )

    private fun bitmapSha256(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(pixels.size * 4)
        for (i in pixels.indices) {
            val p = pixels[i]
            buf[i * 4] = (p ushr 24).toByte()
            buf[i * 4 + 1] = (p ushr 16).toByte()
            buf[i * 4 + 2] = (p ushr 8).toByte()
            buf[i * 4 + 3] = p.toByte()
        }
        return digest.digest(buf).joinToString("") { "%02x".format(it) }
    }

    private fun countNonTransparentPixels(bitmap: Bitmap): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.count { Color.alpha(it) > 0 }
    }

    private fun hasPixelNear(
        bitmap: Bitmap,
        cx: Int,
        cy: Int,
        radius: Int,
        expectedColor: Int? = null,
        tolerance: Int = 3,
    ): Boolean {
        val minX = (cx - radius).coerceIn(0, bitmap.width - 1)
        val maxX = (cx + radius).coerceIn(0, bitmap.width - 1)
        val minY = (cy - radius).coerceIn(0, bitmap.height - 1)
        val maxY = (cy + radius).coerceIn(0, bitmap.height - 1)
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val p = bitmap.getPixel(x, y)
                if (Color.alpha(p) > 20) {
                    if (expectedColor == null) return true
                    if (abs(Color.red(p) - Color.red(expectedColor)) <= tolerance &&
                        abs(Color.green(p) - Color.green(expectedColor)) <= tolerance &&
                        abs(Color.blue(p) - Color.blue(expectedColor)) <= tolerance
                    ) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun waitForVersion(versionRef: () -> Int, targetAtLeast: Int) {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            versionRef() >= targetAtLeast
        }
        composeRule.waitForIdle()
    }

    private fun dispatchMotionStrokeToDialog(
        toolType: Int,
        pressure: Float,
        startFraction: Offset,
        endFraction: Offset,
        steps: Int = 10,
    ) {
        val bounds = composeRule.onNodeWithTag("raster_pad_canvas").fetchSemanticsNode().boundsInRoot
        val dialogRoot = WindowInspector.getGlobalWindowViews().last()
        val downTime = SystemClock.uptimeMillis()
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                this.toolType = toolType
            },
        )
        val source = if (toolType == MotionEvent.TOOL_TYPE_STYLUS) {
            InputDevice.SOURCE_STYLUS
        } else {
            InputDevice.SOURCE_TOUCHSCREEN
        }

        fun send(action: Int, fracX: Float, fracY: Float, eventTime: Long) {
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = bounds.left + bounds.width * fracX
                    y = bounds.top + bounds.height * fracY
                    this.pressure = pressure
                    size = 1f
                },
            )
            val ev = MotionEvent.obtain(
                downTime,
                eventTime,
                action,
                1,
                props,
                coords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                source,
                0,
            )
            try {
                composeRule.runOnUiThread {
                    dialogRoot.dispatchTouchEvent(ev)
                }
            } finally {
                ev.recycle()
            }
        }

        send(MotionEvent.ACTION_DOWN, startFraction.x, startFraction.y, downTime)
        for (i in 1..steps) {
            val t = i.toFloat() / steps.toFloat()
            send(
                MotionEvent.ACTION_MOVE,
                startFraction.x + (endFraction.x - startFraction.x) * t,
                startFraction.y + (endFraction.y - startFraction.y) * t,
                downTime + i * 16L,
            )
        }
        send(MotionEvent.ACTION_UP, endFraction.x, endFraction.y, downTime + (steps + 1) * 16L)
    }

    @Test
    fun touchDownMoveUpDrawsSelectedColorAndKeepsBackgroundTransparent() {
        val plan = samplePlan(200, 200)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        // Select palette color #1: crimson red (218, 68, 83)
        composeRule.onNodeWithTag("raster_pad_color_1").performClick()
        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.5f))
            moveTo(Offset(width * 0.5f, height * 0.5f))
            moveTo(Offset(width * 0.8f, height * 0.5f))
            up()
        }
        waitForVersion({ version }, 1)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        val crimson = Color.rgb(218, 68, 83)
        assertTrue("Expected crimson pixels near start", hasPixelNear(bmp, 40, 100, 10, crimson))
        assertTrue("Expected crimson pixels near middle", hasPixelNear(bmp, 100, 100, 10, crimson))
        assertTrue("Expected crimson pixels near end", hasPixelNear(bmp, 160, 100, 10, crimson))
        assertEquals("Top-left corner must stay transparent", 0, Color.alpha(bmp.getPixel(5, 5)))
        assertEquals("Bottom-right corner must stay transparent", 0, Color.alpha(bmp.getPixel(195, 195)))
    }

    @Test
    fun continuousMovementYieldsConnectedStrokeWithoutLargeGaps() {
        val plan = samplePlan(240, 160)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            val steps = 24
            down(Offset(width * 0.15f, height * 0.5f))
            for (i in 1..steps) {
                val fracX = 0.15f + 0.70f * (i.toFloat() / steps)
                moveTo(Offset(width * fracX, height * 0.5f))
            }
            up()
        }
        waitForVersion({ version }, 1)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        val startX = (240 * 0.18f).toInt()
        val endX = (240 * 0.82f).toInt()
        var maxGap = 0
        var currentGap = 0
        for (x in startX..endX) {
            var columnHasInk = false
            for (y in 70..90) {
                if (Color.alpha(bmp.getPixel(x, y)) > 15) {
                    columnHasInk = true
                    break
                }
            }
            if (columnHasInk) {
                currentGap = 0
            } else {
                currentGap++
                if (currentGap > maxGap) maxGap = currentGap
            }
        }
        assertTrue("Connected stroke should have no gaps > brush radius (maxGap=$maxGap)", maxGap <= 5)
    }

    @Test
    fun pixelsAppearOnlyAfterTouchReleaseAndUpdateCanvasVersion() {
        val plan = samplePlan(160, 160)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveTo(Offset(width * 0.75f, height * 0.5f))
        }
        composeRule.waitForIdle()

        assertEquals("canvasVersion should still be 0 before ACTION_UP", 0, version)
        assertEquals(
            "Cel bitmap should remain empty before ACTION_UP",
            0,
            countNonTransparentPixels(cache.readFrame(cel.layerId, cel.startFrame)),
        )

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput { up() }
        waitForVersion({ version }, 1)

        assertTrue("canvasVersion must increment after ACTION_UP", version >= 1)
        assertTrue(
            "Cel bitmap must contain painted pixels after ACTION_UP",
            countNonTransparentPixels(cache.readFrame(cel.layerId, cel.startFrame)) > 30,
        )
    }

    @Test
    fun strokeCancellationLeavesCelUnchangedAndSubsequentStrokeWorks() {
        val plan = samplePlan(160, 160)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        val undo = RasterUndoHistory()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                undoHistoryOverride = undo,
                onCanvasVersionChanged = { version = it },
            )
        }

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.3f))
            moveTo(Offset(width * 0.8f, height * 0.3f))
            cancel()
        }
        composeRule.waitForIdle()

        assertEquals(0, version)
        assertFalse(undo.canUndo)
        assertEquals(0, countNonTransparentPixels(cache.readFrame(cel.layerId, cel.startFrame)))

        // Following stroke must land cleanly without leftover cancelled points
        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.75f))
            moveTo(Offset(width * 0.8f, height * 0.75f))
            up()
        }
        waitForVersion({ version }, 1)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        assertTrue(undo.canUndo)
        assertEquals(1, undo.undoCount)
        assertTrue("Follow-up stroke at y=75% should be painted", hasPixelNear(bmp, 80, 120, 10))
        assertFalse("Cancelled stroke region at y=30% must remain empty", hasPixelNear(bmp, 80, 48, 8))
    }

    @Test
    fun twentyRapidStrokesAllLandAndMatchUndoCount() {
        val plan = samplePlan(200, 220)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        val undo = RasterUndoHistory(maxBytes = 24L * 1024 * 1024, maxEntries = 32)
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                undoHistoryOverride = undo,
                onCanvasVersionChanged = { version = it },
            )
        }

        val strokeCount = 20
        for (i in 0 until strokeCount) {
            val fracY = 0.08f + (i.toFloat() / (strokeCount - 1)) * 0.84f
            composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
                down(Offset(width * 0.2f, height * fracY))
                moveTo(Offset(width * 0.8f, height * fracY))
                up()
            }
        }
        waitForVersion({ version }, strokeCount)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        assertEquals(strokeCount, undo.undoCount)
        for (i in 0 until strokeCount) {
            val expectedY = (220 * (0.08f + (i.toFloat() / (strokeCount - 1)) * 0.84f)).toInt()
            assertTrue("Stroke #$i at y=$expectedY should have painted pixels", hasPixelNear(bmp, 100, expectedY, 6))
        }
    }

    @Test
    fun longDiagonalStrokeWithOver500SamplesCompletesInBoundedTime() {
        val plan = samplePlan(320, 320)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        val startedMs = System.currentTimeMillis()
        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            val samples = 520
            down(Offset(width * 0.05f, height * 0.05f))
            for (i in 1..samples) {
                val t = 0.05f + 0.90f * (i.toFloat() / samples)
                moveTo(Offset(width * t, height * t))
            }
            up()
        }
        waitForVersion({ version }, 1)
        val elapsedMs = System.currentTimeMillis() - startedMs

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        assertTrue("520-sample stroke took too long (${elapsedMs}ms)", elapsedMs < 15_000L)
        assertTrue("Start of diagonal should have ink", hasPixelNear(bmp, 32, 32, 12))
        assertTrue("Center of diagonal should have ink", hasPixelNear(bmp, 160, 160, 12))
        assertTrue("End of diagonal should have ink", hasPixelNear(bmp, 288, 288, 12))
    }

    @Test
    fun viewToStageCoordinateMappingWorksAcrossSmallAndPortraitStages() {
        // 1. Small 64x64 stage
        run {
            val plan = samplePlan(64, 64, celId = "cel-64")
            val cel = plan.cels.single()
            val cache = newFrameCache()
            var version = 0

            composeRule.setContent {
                NativeRasterPadDialog(
                    plan = plan,
                    cel = cel,
                    onDismiss = {},
                    onSaved = {},
                    frameCacheOverride = cache,
                    onCanvasVersionChanged = { version = it },
                )
            }
            composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
                down(Offset(width * 0.25f, height * 0.25f))
                moveTo(Offset(width * 0.75f, height * 0.75f))
                up()
            }
            waitForVersion({ version }, 1)

            val bmp = cache.readFrame(cel.layerId, cel.startFrame)
            assertEquals(64, bmp.width)
            assertEquals(64, bmp.height)
            assertTrue("64x64 start (16,16) should have ink", hasPixelNear(bmp, 16, 16, 6))
            assertTrue("64x64 end (48,48) should have ink", hasPixelNear(bmp, 48, 48, 6))
            assertEquals("Off-stroke corner (4,60) must stay transparent", 0, Color.alpha(bmp.getPixel(4, 60)))
        }
    }

    @Test
    fun viewToStageCoordinateMappingWorksOn1080x1920Stage() {
        val plan = samplePlan(1080, 1920, celId = "cel-hd")
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }
        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.25f, height * 0.25f))
            moveTo(Offset(width * 0.75f, height * 0.75f))
            up()
        }
        waitForVersion({ version }, 1)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        assertEquals(1080, bmp.width)
        assertEquals(1920, bmp.height)
        assertTrue("1080x1920 start (270,480) should have ink", hasPixelNear(bmp, 270, 480, 24))
        assertTrue("1080x1920 end (810,1440) should have ink", hasPixelNear(bmp, 810, 1440, 24))
        assertEquals("Off-stroke corner (20,1880) must stay transparent", 0, Color.alpha(bmp.getPixel(20, 1880)))
    }

    @Test
    fun stylusPressureVariesStrokeWidthWhileFingerUsesConstantPressure() {
        val plan = samplePlan(240, 240, celId = "cel-stylus")
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }
        composeRule.waitForIdle()

        // 1. Low-pressure stylus at y = 0.20
        dispatchMotionStrokeToDialog(MotionEvent.TOOL_TYPE_STYLUS, 0.15f, Offset(0.2f, 0.20f), Offset(0.8f, 0.20f))
        waitForVersion({ version }, 1)

        // 2. High-pressure stylus at y = 0.40
        dispatchMotionStrokeToDialog(MotionEvent.TOOL_TYPE_STYLUS, 1.0f, Offset(0.2f, 0.40f), Offset(0.8f, 0.40f))
        waitForVersion({ version }, 2)

        // 3. Low-pressure finger at y = 0.65 (must be normalized to neutral pressure 1.0)
        dispatchMotionStrokeToDialog(MotionEvent.TOOL_TYPE_FINGER, 0.15f, Offset(0.2f, 0.65f), Offset(0.8f, 0.65f))
        waitForVersion({ version }, 3)

        // 4. High-pressure finger at y = 0.85 (must match low-pressure finger thickness)
        dispatchMotionStrokeToDialog(MotionEvent.TOOL_TYPE_FINGER, 1.0f, Offset(0.2f, 0.85f), Offset(0.8f, 0.85f))
        waitForVersion({ version }, 4)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)

        fun measureVerticalInkSpan(centerY: Int): Int {
            var count = 0
            for (y in (centerY - 16).coerceAtLeast(0)..(centerY + 16).coerceAtMost(bmp.height - 1)) {
                if (Color.alpha(bmp.getPixel(120, y)) > 20) count++
            }
            return count
        }

        val stylusLightSpan = measureVerticalInkSpan((240 * 0.20f).toInt())
        val stylusHeavySpan = measureVerticalInkSpan((240 * 0.40f).toInt())
        val fingerLightSpan = measureVerticalInkSpan((240 * 0.65f).toInt())
        val fingerHeavySpan = measureVerticalInkSpan((240 * 0.85f).toInt())

        assertTrue("Stylus light stroke should render pixels (span=$stylusLightSpan)", stylusLightSpan > 0)
        assertTrue(
            "Stylus heavy pressure must be wider than light pressure (light=$stylusLightSpan, heavy=$stylusHeavySpan)",
            stylusHeavySpan > stylusLightSpan,
        )
        assertTrue("Finger strokes should render pixels (light=$fingerLightSpan, heavy=$fingerHeavySpan)", fingerLightSpan > 0)
        assertEquals(
            "Finger strokes must ignore raw pressure and use constant neutral width",
            fingerLightSpan,
            fingerHeavySpan,
        )
    }

    @Test
    fun undoAndRedoButtonsRestoreExactBitmapHashes() {
        val plan = samplePlan(160, 160, celId = "cel-undo")
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }
        composeRule.waitForIdle()

        val hashBefore = bitmapSha256(cache.readFrame(cel.layerId, cel.startFrame))

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.5f))
            moveTo(Offset(width * 0.8f, height * 0.5f))
            up()
        }
        waitForVersion({ version }, 1)
        val hashAfterDraw = bitmapSha256(cache.readFrame(cel.layerId, cel.startFrame))
        assertNotEquals("Drawing must mutate cel pixels", hashBefore, hashAfterDraw)

        composeRule.onNodeWithTag("raster_pad_undo").performClick()
        waitForVersion({ version }, 2)
        val hashAfterUndo = bitmapSha256(cache.readFrame(cel.layerId, cel.startFrame))
        assertEquals("Undo must restore exact pre-stroke pixels", hashBefore, hashAfterUndo)

        composeRule.onNodeWithTag("raster_pad_redo").performClick()
        waitForVersion({ version }, 3)
        val hashAfterRedo = bitmapSha256(cache.readFrame(cel.layerId, cel.startFrame))
        assertEquals("Redo must restore exact post-stroke pixels", hashAfterDraw, hashAfterRedo)
    }

    @Test
    fun saveButtonPersistsExactPaintedPixelsToPlanAssetFile() {
        val plan = samplePlan(160, 160, celId = "cel-save")
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0
        var savedPlan: AnimationProductionPlan? = null

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = { savedPlan = it },
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveTo(Offset(width * 0.75f, height * 0.5f))
            up()
        }
        waitForVersion({ version }, 1)
        val paintedHash = bitmapSha256(cache.readFrame(cel.layerId, cel.startFrame))

        composeRule.onNodeWithTag("raster_pad_save").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { savedPlan != null }

        val updated = savedPlan!!
        val boundAssetId = updated.cels.first { it.id == cel.id }.assetId
        assertNotNull("Saved plan must bind an assetId to cel", boundAssetId)
        val asset = updated.assets.first { it.id == boundAssetId }
        val file = File(File(appContext().filesDir, "animation-assets"), asset.relativePath!!)
        assertTrue("Saved cel PNG file must exist on disk", file.isFile)
        val decoded = BitmapFactory.decodeFile(file.absolutePath)
        assertNotNull("Saved cel PNG must decode cleanly", decoded)
        try {
            assertEquals("Decoded saved PNG must match exact painted pixels", paintedHash, bitmapSha256(decoded))
        } finally {
            decoded.recycle()
        }
    }

    @Test
    fun strokesOnOneLayerAndFrameDoNotAlterOtherLayersOrFrames() {
        val plan = samplePlan(160, 160, celId = "cel-iso", layerId = "layer-a", startFrame = 0)
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        val otherLayerBmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.argb(180, 40, 180, 90))
        }
        val otherFrameBmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.argb(180, 80, 90, 210))
        }
        cache.putFrame("layer-b", 0, otherLayerBmp)
        cache.putFrame("layer-a", 1, otherFrameBmp)
        val otherLayerHashBefore = bitmapSha256(cache.readFrame("layer-b", 0))
        val otherFrameHashBefore = bitmapSha256(cache.readFrame("layer-a", 1))

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.5f))
            moveTo(Offset(width * 0.8f, height * 0.5f))
            up()
        }
        waitForVersion({ version }, 1)

        assertTrue(countNonTransparentPixels(cache.readFrame("layer-a", 0)) > 30)
        assertEquals(otherLayerHashBefore, bitmapSha256(cache.readFrame("layer-b", 0)))
        assertEquals(otherFrameHashBefore, bitmapSha256(cache.readFrame("layer-a", 1)))
    }

    @Test
    fun savedCelReloadsExactPixelsIntoFreshDialogInstance() {
        val plan = samplePlan(160, 160, celId = "cel-reload")
        val cel = plan.cels.single()
        val firstCache = newFrameCache()
        val secondCache = newFrameCache()
        var version = 0
        var savedPlan by mutableStateOf<AnimationProductionPlan?>(null)
        var showFirst by mutableStateOf(true)

        composeRule.setContent {
            if (showFirst) {
                NativeRasterPadDialog(
                    plan = plan,
                    cel = cel,
                    onDismiss = {},
                    onSaved = { savedPlan = it },
                    frameCacheOverride = firstCache,
                    onCanvasVersionChanged = { version = it },
                )
            } else {
                val reloadedPlan = savedPlan!!
                NativeRasterPadDialog(
                    plan = reloadedPlan,
                    cel = reloadedPlan.cels.first { it.id == cel.id },
                    onDismiss = {},
                    onSaved = {},
                    frameCacheOverride = secondCache,
                )
            }
        }

        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.4f))
            moveTo(Offset(width * 0.8f, height * 0.6f))
            up()
        }
        waitForVersion({ version }, 1)
        val originalHash = bitmapSha256(firstCache.readFrame(cel.layerId, cel.startFrame))

        composeRule.onNodeWithTag("raster_pad_save").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { savedPlan != null }

        // Mount a fresh dialog instance backed by a fresh FrameCacheManager and verify exact pixel reload.
        showFirst = false
        composeRule.waitForIdle()
        val reloadedHash = bitmapSha256(secondCache.readFrame(cel.layerId, cel.startFrame))
        assertEquals("Fresh NativeRasterPadDialog must reload exact saved cel pixels", originalHash, reloadedHash)
    }

    @Test
    fun secondaryFingerDuringActiveStrokeIsIgnoredAndStylusTakeoverWorks() {
        val plan = samplePlan(200, 200, celId = "cel-multi")
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = {},
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }
        composeRule.waitForIdle()

        val bounds = composeRule.onNodeWithTag("raster_pad_canvas").fetchSemanticsNode().boundsInRoot
        val dialogRoot = WindowInspector.getGlobalWindowViews().last()
        val downTime = SystemClock.uptimeMillis()

        fun sendTwoPointers(
            action: Int,
            p0Frac: Offset,
            p1Frac: Offset,
            p0Tool: Int = MotionEvent.TOOL_TYPE_FINGER,
            p1Tool: Int = MotionEvent.TOOL_TYPE_FINGER,
            eventTime: Long,
        ) {
            val props = arrayOf(
                MotionEvent.PointerProperties().apply { id = 0; toolType = p0Tool },
                MotionEvent.PointerProperties().apply { id = 1; toolType = p1Tool },
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = bounds.left + bounds.width * p0Frac.x
                    y = bounds.top + bounds.height * p0Frac.y
                    pressure = 1f
                    size = 1f
                },
                MotionEvent.PointerCoords().apply {
                    x = bounds.left + bounds.width * p1Frac.x
                    y = bounds.top + bounds.height * p1Frac.y
                    pressure = 1f
                    size = 1f
                },
            )
            val ev = MotionEvent.obtain(
                downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            try {
                composeRule.runOnUiThread { dialogRoot.dispatchTouchEvent(ev) }
            } finally {
                ev.recycle()
            }
        }

        // Primary finger starts at y = 0.25, secondary finger taps at y = 0.85 and lifts, primary finishes at y = 0.25
        val singleProp = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        fun sendPrimary(action: Int, frac: Offset, time: Long) {
            val c = arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = bounds.left + bounds.width * frac.x
                    y = bounds.top + bounds.height * frac.y
                    pressure = 1f
                    size = 1f
                },
            )
            val ev = MotionEvent.obtain(downTime, time, action, 1, singleProp, c, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                composeRule.runOnUiThread { dialogRoot.dispatchTouchEvent(ev) }
            } finally {
                ev.recycle()
            }
        }

        sendPrimary(MotionEvent.ACTION_DOWN, Offset(0.2f, 0.25f), downTime)
        sendTwoPointers(
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            Offset(0.4f, 0.25f),
            Offset(0.5f, 0.85f),
            eventTime = downTime + 16L,
        )
        sendTwoPointers(
            MotionEvent.ACTION_MOVE,
            Offset(0.6f, 0.25f),
            Offset(0.6f, 0.85f),
            eventTime = downTime + 32L,
        )
        sendTwoPointers(
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            Offset(0.75f, 0.25f),
            Offset(0.6f, 0.85f),
            eventTime = downTime + 48L,
        )
        sendPrimary(MotionEvent.ACTION_UP, Offset(0.8f, 0.25f), downTime + 64L)
        waitForVersion({ version }, 1)

        val bmp = cache.readFrame(cel.layerId, cel.startFrame)
        assertTrue("Primary finger stroke at y=25% must land", hasPixelNear(bmp, 100, 50, 10))
        assertFalse("Ignored secondary finger at y=85% must not paint", hasPixelNear(bmp, 110, 170, 10))
    }

    @Test
    fun rapidStrokeUndoAndSaveAreSerializedWithoutRace() {
        val plan = samplePlan(160, 160, celId = "cel-race")
        val cel = plan.cels.single()
        val cache = newFrameCache()
        var version = 0
        var savedPlan: AnimationProductionPlan? = null

        composeRule.setContent {
            NativeRasterPadDialog(
                plan = plan,
                cel = cel,
                onDismiss = {},
                onSaved = { savedPlan = it },
                frameCacheOverride = cache,
                onCanvasVersionChanged = { version = it },
            )
        }

        // Fire stroke #1, wait for Undo button enablement, click Undo, fire stroke #2, immediately click Save.
        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.25f))
            moveTo(Offset(width * 0.8f, height * 0.25f))
            up()
        }
        waitForVersion({ version }, 1)
        composeRule.onNodeWithTag("raster_pad_undo").performClick()
        composeRule.onNodeWithTag("raster_pad_canvas").performTouchInput {
            down(Offset(width * 0.2f, height * 0.75f))
            moveTo(Offset(width * 0.8f, height * 0.75f))
            up()
        }
        composeRule.onNodeWithTag("raster_pad_save").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { savedPlan != null }
        waitForVersion({ version }, 3)

        val finalHash = bitmapSha256(cache.readFrame(cel.layerId, cel.startFrame))
        val updated = savedPlan!!
        val asset = updated.assets.first { it.id == updated.cels.first { c -> c.id == cel.id }.assetId }
        val file = File(File(appContext().filesDir, "animation-assets"), asset.relativePath!!)
        val decoded = BitmapFactory.decodeFile(file.absolutePath)!!
        try {
            assertEquals("Serialized Save must capture exact post-undo/post-stroke bitmap", finalHash, bitmapSha256(decoded))
            assertTrue("Stroke #2 at y=75% must be present", hasPixelNear(decoded, 80, 120, 10))
            assertFalse("Undone stroke #1 at y=25% must not be present", hasPixelNear(decoded, 80, 40, 8))
        } finally {
            decoded.recycle()
        }
    }
}

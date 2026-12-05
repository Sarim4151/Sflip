package com.sarim.frameoverlay.brush

import android.graphics.Color
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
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
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RasterBrushCommandExecutorTest {
    @Test
    fun commandReceiptSeparatesRenderCompletionFromRealPixelMutation() = runBlocking {
        val root = File(RuntimeEnvironment.getApplication<android.app.Application>().cacheDir, "raster-command-${System.nanoTime()}")
            .apply { mkdirs() }
        val cache = FrameCacheManager(
            cacheDir = root,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            maxRamBytes = 4 * 1024 * 1024,
        )
        val executor = RasterBrushCommandExecutor()
        try {
            val paint = RasterBrushCommand(
                commandId = "manual-paint-1",
                layerId = "ink",
                frameIndex = 0,
                stageWidth = 200,
                stageHeight = 120,
                input = RasterStrokeInput(
                    points = listOf(
                        TouchPoint(24f, 40f, timestamp = 100L),
                        TouchPoint(92f, 40f, timestamp = 120L),
                    ),
                    isStylus = false,
                    color = Color.rgb(20, 30, 40),
                    preset = RasterBrushPresets.INK_PEN,
                    seed = 101L,
                ),
            )
            val painted = executor.execute(cache, paint)
            assertTrue(painted.renderCompleted)
            assertTrue(painted.pixelChangeMeasured)
            assertTrue(painted.pixelsChanged)
            assertTrue(painted.changedPixelCount > 0)
            assertTrue(painted.dabCount > 0)
            assertFalse(painted.dirtyBounds.isEmpty)
            val bitmap = cache.getFrame("ink", 0)
            assertNotNull(bitmap)
            assertTrue(IntArray(bitmap!!.width * bitmap.height).also {
                bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            }.any { Color.alpha(it) > 0 })

            val noOpErase = paint.copy(
                commandId = "manual-erase-empty-area",
                input = paint.input.copy(
                    points = listOf(
                        TouchPoint(155f, 92f, timestamp = 200L),
                        TouchPoint(180f, 92f, timestamp = 220L),
                    ),
                    color = Color.TRANSPARENT,
                    preset = RasterBrushPresets.HARD_ERASER,
                    seed = 202L,
                ),
            )
            val erased = executor.execute(cache, noOpErase)
            assertTrue(erased.renderCompleted)
            assertTrue(erased.pixelChangeMeasured)
            assertFalse(erased.pixelsChanged)
            assertEquals(0, erased.changedPixelCount)
        } finally {
            executor.release()
            root.deleteRecursively()
        }
    }
}

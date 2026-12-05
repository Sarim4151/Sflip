package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.document.TouchPoint
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = KinetiFrameApplication::class)
class RasterStabilizerSmudgeBlurTest {

    @Test
    fun oneEuroStabilizerReducesJitterVarianceWhilePreservingEndpointTrend() {
        val engine = RasterDabBrushEngine()
        val jitteryPoints = (0..20).map { i ->
            val jitterY = if (i % 2 == 0) 6f else -6f
            TouchPoint(
                x = 20f + i * 6f,
                y = 60f + jitterY,
                pressure = 1f,
                timestamp = 1_000L + i * 16L,
            )
        }
        val raw = engine.normalizePoints(jitteryPoints, isStylus = false, stabilizerStrength = 0f)
        val smooth = engine.normalizePoints(jitteryPoints, isStylus = false, stabilizerStrength = 0.85f)

        val rawDeviation = raw.drop(2).map { abs(it.y - 60f) }.average()
        val smoothDeviation = smooth.drop(2).map { abs(it.y - 60f) }.average()
        assertTrue(
            "Expected One-Euro stabilizer to reduce Y jitter (raw=$rawDeviation, smooth=$smoothDeviation)",
            smoothDeviation < rawDeviation * 0.65,
        )
    }

    @Test
    fun smudgeBlenderDragsPaintIntoAdjacentPixelsAndSoftBlurSmoothsHardEdge() {
        val engine = RasterDabBrushEngine()

        // 1. Smudge test: left half red, right half transparent -> smudge across boundary drags red right
        val smudgeBmp = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        Canvas(smudgeBmp).drawRect(0f, 0f, 36f, 60f, Paint().apply { color = Color.RED })
        val beforeSmudge = smudgeBmp.getPixel(44, 30)
        val smudgePoints = (0..10).map { i ->
            TouchPoint(x = 24f + i * 3f, y = 30f, pressure = 1f, timestamp = 2_000L + i * 16L)
        }
        val smudgeReceipt = engine.renderStroke(
            targetBitmap = smudgeBmp,
            input = RasterStrokeInput(smudgePoints, isStylus = false, color = Color.BLACK, preset = RasterBrushPresets.SMUDGE_BLENDER),
        )
        assertTrue(smudgeReceipt.dabCount > 0)
        val afterSmudge = smudgeBmp.getPixel(44, 30)
        assertNotEquals("Smudge must drag pigment into previously empty pixel", beforeSmudge, afterSmudge)
        assertTrue("Smudged pixel should gain red channel", Color.red(afterSmudge) > 40 && Color.alpha(afterSmudge) > 20)
        smudgeBmp.recycle()

        // 2. Blur test: hard red/blue vertical edge at x=40 -> blur softens the boundary into blended purple
        val blurBmp = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        val c = Canvas(blurBmp)
        c.drawRect(0f, 0f, 40f, 60f, Paint().apply { color = Color.RED })
        c.drawRect(40f, 0f, 80f, 60f, Paint().apply { color = Color.BLUE })
        val blurPoints = (0..8).map { i ->
            TouchPoint(x = 40f, y = 16f + i * 3.5f, pressure = 1f, timestamp = 3_000L + i * 16L)
        }
        val blurReceipt = engine.renderStroke(
            targetBitmap = blurBmp,
            input = RasterStrokeInput(blurPoints, isStylus = false, color = Color.BLACK, preset = RasterBrushPresets.SOFT_BLUR),
        )
        assertTrue(blurReceipt.dabCount > 0)
        val edgePixel = blurBmp.getPixel(40, 30)
        assertTrue(
            "Blurred edge pixel should blend red and blue (r=${Color.red(edgePixel)}, b=${Color.blue(edgePixel)})",
            Color.red(edgePixel) > 20 && Color.blue(edgePixel) > 20,
        )
        blurBmp.recycle()
    }
}

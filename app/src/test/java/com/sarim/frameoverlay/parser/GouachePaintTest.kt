package com.sarim.frameoverlay.parser

import android.graphics.Color
import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GouachePaintTest {
    private fun square(x0: Float) = listOf(
        PointF(x0, 0.25f), PointF(x0 + 0.5f, 0.25f), PointF(x0 + 0.5f, 0.75f), PointF(x0, 0.75f), PointF(x0, 0.25f),
    )

    private fun frame(x0: Float) = AnimationFrame(
        foregroundStrokes = listOf(NormalizedStroke(square(x0), contourId = "box")),
        foregroundFills = listOf(FillTarget(PointF(x0 + 0.25f, 0.5f), colorRole = ColorRole.WATER, targetContourId = "box")),
    )

    private fun pixels(x0: Float): IntArray {
        val bmp = KinetiFrameProjectImporter.renderFrame(frame(x0), 200, 200)
        return IntArray(200 * 200).also { bmp.getPixels(it, 0, 200, 0, 0, 200, 200); bmp.recycle() }
    }

    @Test
    fun fillIsPaintedTexturedAndKeepsItsHue() {
        val water = Color.rgb(70, 144, 194)
        val px = pixels(0.125f)
        val inside = (60 until 140).flatMap { y -> (35 until 115).map { x -> px[y * 200 + x] } }
        assertTrue("every interior pixel is a painted shade of the palette colour", inside.all { isPaintedShade(water, it) })
        assertTrue("gouache fill must not be flat (${inside.distinct().size} shades)", inside.distinct().size > 40)
    }

    @Test
    fun paintIsDeterministicAndTravelsWithTheShape() {
        assertTrue("held frames must render identical pixels (no flicker)", pixels(0.125f).contentEquals(pixels(0.125f)))
        val a = pixels(0.125f)
        val b = pixels(0.375f) // same shape moved exactly 50 px right (binary-exact coordinates)
        val same = (55 until 145).sumOf { y -> (30 until 110).count { x -> a[y * 200 + x] == b[y * 200 + x + 50] } }
        assertEquals("texture must move with the shape", 90 * 80, same)
    }

    @Test
    fun backgroundsGetDepthLayersForOutdoorAndIndoorScenes() {
        val stage = AnimationStage(1920, 1080)
        fun backgroundParts(script: String) = DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 3f)!!
            .subjects.first { it.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.BACKGROUND && it.drawingBlueprint!!.parts.any { p -> p.id == "sky" } }
            .drawingBlueprint!!.parts.map { it.id }
        val outdoor = backgroundParts("A bird flies from a tree to a rooftop.")
        assertTrue(outdoor.toString(), "far_hills" in outdoor && "near_hedge" in outdoor && outdoor.any { it.startsWith("cloud_") })
        val indoor = backgroundParts("A boy walks into a room, sees a cat, and picks it up.")
        assertTrue(indoor.toString(), "window_glass" in indoor && "wall_panel" in indoor && "far_hills" !in indoor)
    }
    @Test
    fun inkLineIsAntiAliasedAndTapersAtOpenEnds() {
        val line = NormalizedStroke((0..20).map { PointF(0.1f + it * 0.04f, 0.5037f) })
        val bmp = KinetiFrameProjectImporter.renderFrame(AnimationFrame(foregroundStrokes = listOf(line)), 1000, 200)
        fun thickness(x: Int) = (0 until 200).count { y -> Color.red(bmp.getPixel(x, y)) < 128 }
        val column = (0 until 200).map { bmp.getPixel(500, it) }
        assertTrue("soft edge pixels between ink and paper", column.any { Color.red(it) in 40..230 })
        assertTrue("middle thicker than the tapered end (${thickness(500)} vs ${thickness(104)})", thickness(500) > thickness(104))
    }
}

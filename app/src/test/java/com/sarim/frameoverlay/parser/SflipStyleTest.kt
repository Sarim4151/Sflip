package com.sarim.frameoverlay.parser

import android.graphics.Color
import android.graphics.PointF
import com.sarim.frameoverlay.generation.SflipStyle
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Both generators run the same pipeline on the same stories; only look and face design differ. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SflipStyleTest {
    private val stage = AnimationStage(1920, 1080)
    private val scripts = listOf(
        "A girl waves at a fox in the forest.",
        "A green dragon walks to a rock.",
        "A robot walks to the right and jumps.",
        "A bird flies over the river.",
    )

    @After fun reset() { KinetiFrameProjectImporter.activeStyle = SflipStyle.CINEMATIC_GOUACHE }

    private fun parts(plan: com.sarim.frameoverlay.model.AnimationProductionPlan) =
        plan.subjects.flatMap { it.drawingBlueprint?.parts.orEmpty() }

    @Test
    fun cartoonKeepsTheStoryAndMotionButDrawsBigShinyEyes() {
        for (script in scripts) {
            val base = DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 3f)
            assertNotNull(script, base)
            val gouache = StyleProfiles.apply(base!!, SflipStyle.CINEMATIC_GOUACHE)
            val cartoon = StyleProfiles.apply(base, SflipStyle.WHIMSICAL_CARTOON)
            assertEquals("gouache", SflipStyle.CINEMATIC_GOUACHE.id, gouache.styleProfile)
            assertEquals(SflipStyle.WHIMSICAL_CARTOON.id, cartoon.styleProfile)
            // Same cast, same actions: only the design differs.
            assertEquals(script, gouache.subjects.map { it.name }, cartoon.subjects.map { it.name })
            assertEquals(script, gouache.actions, cartoon.actions)
            assertEquals(script, base.subjects, gouache.subjects)
            fun eyeWidth(ps: List<com.sarim.frameoverlay.model.AnimationDrawingPartPlan>) =
                ps.filter { it.id == "eye" || it.id.endsWith("_eye") }.maxOf { p -> p.points.maxOf { it.x } - p.points.minOf { it.x } }
            assertTrue("$script: cartoon eyes are bigger", eyeWidth(parts(cartoon)) > eyeWidth(parts(gouache)) * 1.3f)
            assertTrue("$script: cartoon eyes have a highlight", parts(cartoon).any { it.id.endsWith("shine") })
        }
    }

    private fun render(style: SflipStyle, role: ColorRole): IntArray {
        KinetiFrameProjectImporter.activeStyle = style
        val sq = listOf(PointF(.25f, .25f), PointF(.75f, .25f), PointF(.75f, .75f), PointF(.25f, .75f), PointF(.25f, .25f))
        val frame = AnimationFrame(
            foregroundStrokes = listOf(NormalizedStroke(sq, contourId = "box")),
            foregroundFills = listOf(FillTarget(PointF(.5f, .5f), colorRole = role, targetContourId = "box")),
        )
        val bmp = KinetiFrameProjectImporter.renderFrame(frame, 200, 200)
        return IntArray(200 * 200).also { bmp.getPixels(it, 0, 200, 0, 0, 200, 200) }
    }

    @Test
    fun cartoonPaintsPastelFillsWithWarmBrownLinesAndGouacheStaysUntouched() {
        val g = render(SflipStyle.CINEMATIC_GOUACHE, ColorRole.FOLIAGE)
        val c = render(SflipStyle.WHIMSICAL_CARTOON, ColorRole.FOLIAGE)
        val mid = 100 * 200 + 100
        fun lum(p: Int) = Color.red(p) + Color.green(p) + Color.blue(p)
        assertTrue("cartoon fill is lighter (pastel)", lum(c[mid]) > lum(g[mid]))
        // Line: the darkest edge pixel is brown (red above blue), not black.
        val edge = c.filter { Color.alpha(it) > 0 }.minByOrNull { lum(it) }!!
        assertTrue("warm brown line", Color.red(edge) > Color.blue(edge) && lum(edge) > 60)
        // Softer surface: less pixel-to-pixel variation inside the fill than gouache.
        fun spread(a: IntArray) = (80..120).map { Color.green(a[100 * 200 + it]) }.let { it.max() - it.min() }
        assertTrue("cartoon surface is smoother", spread(c) <= spread(g))
    }
}

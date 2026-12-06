package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RedBallBouncePlanFactoryTest {
    private val script = "A small red ball falls from above, squashes on the floor, bounces once to a lower height, and settles motionless on the grey ground. Fixed camera, 2 seconds."

    @Test
    fun buildsAValidatedObjectBallAndSeparateStaticFloor() {
        val plan = RedBallBouncePlanFactory.createIfSupported(script, 24, AnimationStage(1920, 1080), 1f)
        assertNotNull(plan)
        val valid = requireNotNull(plan)
        AnimationProductionPlanValidator.requireValid(valid)
        val ball = valid.subjects.single { it.id == "red_ball" }
        val floor = valid.subjects.single { it.id == "floor" }
        assertEquals("object", ball.kind)
        assertEquals(AnimationDrawingLayerRole.BACKGROUND, floor.layerRole)
        assertEquals(48, valid.totalFrames)
        assertEquals(48, valid.actions.single().keyPoses.size)
        val body = ball.drawingBlueprint!!.parts.single { it.id == "ball_body" }
        assertEquals(24, body.points.size)
        assertTrue(body.closed)
        assertEquals(ColorRole.RED, body.fillRole)
        assertEquals(0.5f, body.fillSeed!!.x, 0f)
        assertEquals(0.5f, body.fillSeed!!.y, 0f)
    }

    @Test
    fun unsupportedOrAmbiguousSubjectsDoNotBecomePlaceholderArt() {
        assertNull(RedBallBouncePlanFactory.createIfSupported("A blue bird flies across the sky.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("A red ball bounces twice on the floor and stops.", 24, AnimationStage(1920, 1080), 2f))
    }

    @Test
    fun compilerProducesFallSquashOneReboundAndStableRestingFrames() {
        val plan = requireNotNull(RedBallBouncePlanFactory.createIfSupported(script, 24, AnimationStage(1920, 1080), 2f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        assertEquals(48, project.frames.size)
        val ballLayer = project.layerNames.entries.single { it.value.startsWith("Red ball") }.key
        val floorLayer = project.layerNames.entries.single { it.value.startsWith("Grey floor") }.key
        val firstImpact = (project.frames.size * 0.38f).toInt()
        val apex = (project.frames.size * 0.65f).toInt()
        val secondContact = (project.frames.size * 0.88f).toInt()

        fun ballOutline(frameIndex: Int) = project.frames[frameIndex].foregroundStrokes.first { it.layerIndex == ballLayer }
        fun centerY(frameIndex: Int): Float = ballOutline(frameIndex).points.map { it.y }.average().toFloat()

        assertTrue("The ball should fall toward the floor.", centerY(firstImpact - 1) > centerY(0))
        assertTrue("The rebound apex must be higher than the first impact.", centerY(apex) < centerY(firstImpact))
        assertTrue("The final landing must be below the rebound apex.", centerY(secondContact) > centerY(apex))
        assertEquals("The ball must hold its final resting pose.", centerY(47), centerY(46), 0.0001f)

        val impactPoints = ballOutline(firstImpact).points
        val width = impactPoints.maxOf { it.x } - impactPoints.minOf { it.x }
        val height = impactPoints.maxOf { it.y } - impactPoints.minOf { it.y }
        assertTrue("Impact squash should make the ball wider than it is tall.", width > height)

        assertTrue(project.frames.all { frame ->
            frame.foregroundFills.any { it.layerIndex == ballLayer && it.colorRole == ColorRole.RED }
        })
        val firstFloor = project.frames.first().foregroundStrokes.first { it.layerIndex == floorLayer }.points
        assertTrue(project.frames.all { frame ->
            frame.foregroundStrokes.first { it.layerIndex == floorLayer }.points == firstFloor
        })
    }
}

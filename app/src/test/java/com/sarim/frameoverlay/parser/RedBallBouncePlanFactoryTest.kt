package com.sarim.frameoverlay.parser

import android.graphics.Color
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
        val pixelWidth = (body.points.maxOf { it.x } - body.points.minOf { it.x }) * valid.stage.widthPx
        val pixelHeight = (body.points.maxOf { it.y } - body.points.minOf { it.y }) * valid.stage.heightPx
        assertEquals("The resting ball must be circular in raster pixels.", pixelWidth, pixelHeight, pixelWidth * 0.03f)
    }

    @Test
    fun constructorCompensatesForLandscapePortraitAndSquarePixelAspectRatios() {
        listOf(AnimationStage(1920, 1080), AnimationStage(1080, 1920), AnimationStage(1080, 1080)).forEach { stage ->
            val plan = requireNotNull(RedBallBouncePlanFactory.createIfSupported(script, 24, stage, 2f))
            val points = plan.subjects.single { it.id == "red_ball" }.drawingBlueprint!!.parts
                .single { it.id == "ball_body" }.points
            val pixelWidth = (points.maxOf { it.x } - points.minOf { it.x }) * stage.widthPx
            val pixelHeight = (points.maxOf { it.y } - points.minOf { it.y }) * stage.heightPx
            assertEquals("Ball should remain circular at " + stage.widthPx + "x" + stage.heightPx + ".", pixelWidth, pixelHeight, pixelWidth * 0.03f)
        }
    }

    @Test
    fun repeatedReferencesToTheSameBallRemainSupported() {
        val repeatedReference = "A small red ball falls from above, bounces once on the floor, and comes to rest. The same ball settles and stays still."
        assertNotNull(RedBallBouncePlanFactory.createIfSupported(repeatedReference, 24, AnimationStage(1920, 1080), 2f))
    }

    @Test
    fun unsupportedOrAmbiguousSubjectsDoNotBecomePlaceholderArt() {
        assertNull(RedBallBouncePlanFactory.createIfSupported("A blue bird flies across the sky.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("A red ball falls, bounces once on the floor, and comes to rest while a bird flies nearby.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("A red ball falls, bounces once on the floor, and comes to rest while a person watches.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("Two red balls fall, bounce once on the floor, and come to rest.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("A red ball falls, bounces once on the floor, and comes to rest beside a blue box.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("A red ball falls, bounces once on the floor, and comes to rest beside a spaceship.", 24, AnimationStage(1920, 1080), 2f))
        assertNull(RedBallBouncePlanFactory.createIfSupported("A red ball falls, bounces twice on the floor, and stops.", 24, AnimationStage(1920, 1080), 2f))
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
        val widthPx = (impactPoints.maxOf { it.x } - impactPoints.minOf { it.x }) * 1920f
        val heightPx = (impactPoints.maxOf { it.y } - impactPoints.minOf { it.y }) * 1080f
        assertTrue("Impact squash should make the ball wider than it is tall in raster pixels.", widthPx > heightPx)

        assertTrue(project.frames.all { frame ->
            frame.foregroundFills.any { it.layerIndex == ballLayer && it.colorRole == ColorRole.RED }
        })
        val firstFloor = project.frames.first().foregroundStrokes.first { it.layerIndex == floorLayer }.points
        assertTrue(project.frames.all { frame ->
            frame.foregroundStrokes.first { it.layerIndex == floorLayer }.points == firstFloor
        })
    }

    @Test
    fun generatedBouncePassesActualAxisAndArcVerification() {
        val plan = requireNotNull(RedBallBouncePlanFactory.createIfSupported(script, 24, AnimationStage(1920, 1080), 2f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project)
        assertTrue("Expected the deterministic bounce to pass: ${report.failures}", report.passed)
        assertTrue(report.checks.any { it.name == "bounce_horizontal_stability_red_ball" && it.passed })
        assertTrue(report.checks.any { it.name == "bounce_vertical_arc_red_ball" && it.passed })
    }

    @Test
    fun verifierRejectsHorizontalTravelOnAnActionNamedBounce() {
        val plan = requireNotNull(RedBallBouncePlanFactory.createIfSupported(script, 24, AnimationStage(1920, 1080), 2f))
        val action = plan.actions.single()
        val driftingAction = action.copy(
            keyPoses = action.keyPoses.mapIndexed { index, keyPose ->
                val root = keyPose.jointTransforms.getValue("root")
                keyPose.copy(
                    jointTransforms = keyPose.jointTransforms + (
                        "root" to root.copy(x = index.toFloat() / (plan.totalFrames - 1) * 0.6f)
                    )
                )
            }
        )
        val invalidPlan = plan.copy(actions = listOf(driftingAction))
        val project = NativeScriptDrawingCompiler.compile(invalidPlan)
        val report = GeneratedAnimationVerifier.verify(invalidPlan, project)
        assertTrue("Horizontal bounce should fail verification.", !report.passed)
        assertTrue(report.failures.any { it.startsWith("bounce_horizontal_stability_red_ball:") })
    }

    @Test
    fun compiledBallAndFloorRenderAsExpectedColorsOnSeparateTransparentCels() {
        val plan = requireNotNull(
            RedBallBouncePlanFactory.createIfSupported(script, 24, AnimationStage(1920, 1080), 2f)
        )
        val project = NativeScriptDrawingCompiler.compile(plan)
        val ballLayer = project.layerNames.entries.single { it.value.startsWith("Red ball") }.key
        val floorLayer = project.layerNames.entries.single { it.value.startsWith("Grey floor") }.key
        val frame = project.frames.first()
        val ballBitmap = KinetiFrameProjectImporter.renderLayer(frame, ballLayer, 640, 360)
        val floorBitmap = KinetiFrameProjectImporter.renderLayer(frame, floorLayer, 640, 360)
        try {
            assertPaintedColor(Color.rgb(220, 38, 38), ballBitmap.getPixel(320, 65))
            assertEquals(Color.TRANSPARENT, ballBitmap.getPixel(320, 295))
            assertPaintedColor(Color.rgb(130, 132, 137), floorBitmap.getPixel(320, 295))
            assertEquals(Color.TRANSPARENT, floorBitmap.getPixel(320, 65))
        } finally {
            ballBitmap.recycle()
            floorBitmap.recycle()
        }
    }

}

package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingJointPlan
import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.AnimationTransform2D
import com.sarim.frameoverlay.model.ColorRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SemanticScriptPlanRenderingTest {
    @Test
    fun semanticPlanProducesEveryFrameAndKeepsSubjectsOnSeparateLayers() {
        val project = NativeScriptDrawingCompiler.compile(samplePlan())
        assertEquals(12, project.frames.size)
        assertEquals("The forest crossing", project.frames.first().sceneTitle)
        assertTrue(project.frames.all { it.foregroundStrokes.isNotEmpty() })
        assertEquals(setOf(1, 2), project.frames.first().foregroundStrokes.mapNotNull { it.layerIndex }.toSet())
        assertEquals("Milo • subject", project.layerNames[1])
        assertEquals("Pip • subject", project.layerNames[2])
    }

    @Test
    fun semanticActionChangesOnlyItsOwnSubjectAcrossFrames() {
        val project = NativeScriptDrawingCompiler.compile(samplePlan())
        val firstMilo = project.frames.first().foregroundStrokes.filter { it.layerIndex == 1 }.flatMap { it.points }.map { it.x to it.y }
        val lastMilo = project.frames.last().foregroundStrokes.filter { it.layerIndex == 1 }.flatMap { it.points }.map { it.x to it.y }
        val firstPip = project.frames.first().foregroundStrokes.filter { it.layerIndex == 2 }.flatMap { it.points }.map { it.x to it.y }
        val lastPip = project.frames.last().foregroundStrokes.filter { it.layerIndex == 2 }.flatMap { it.points }.map { it.x to it.y }
        assertNotEquals(firstMilo, lastMilo)
        assertEquals(firstPip, lastPip)
    }

    @Test
    fun semanticPlanRoundTripsBlueprintGeometryAndSceneMembership() {
        val plan = samplePlan()
        val parsed = AnimationProductionPlanJsonParser.parse(AnimationProductionPlanJsonParser.toJson(plan).toString())
        assertEquals(plan, parsed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidBlueprintJointReferenceIsRejected() {
        val plan = samplePlan()
        val broken = plan.copy(subjects = plan.subjects.mapIndexed { index, subject ->
            if (index == 0) subject.copy(drawingBlueprint = subject.drawingBlueprint!!.copy(
                parts = subject.drawingBlueprint.parts.map { it.copy(jointId = "missing_joint") },
            )) else subject
        })
        AnimationProductionPlanValidator.requireValid(broken)
    }

    private fun samplePlan() = AnimationProductionPlan(
        id = "semantic_test",
        name = "Semantic Script Test",
        fps = 12,
        stage = AnimationStage(1920, 1080),
        totalFrames = 12,
        scenes = listOf(AnimationScenePlan(
            "scene_forest", "The forest crossing", 0, 12,
            subjectIds = listOf("subject_milo", "subject_pip"),
        )),
        shots = listOf(AnimationShotPlan(
            id = "shot_wide",
            sceneId = "scene_forest",
            startFrame = 0,
            endFrameExclusive = 12,
            description = "A wide view through a forest.",
            cameraIntent = "static wide shot",
        )),
        subjects = listOf(
            AnimationSubjectPlan(
                id = "subject_milo", name = "Milo", kind = "human", species = "human child",
                visualIdentity = "A young boy in a yellow raincoat with dark curly hair.",
                animationMethod = AnimationMethod.FRAME_BY_FRAME,
                continuityLocks = listOf("yellow raincoat", "dark curly hair"),
                drawingOrder = 0, layerRole = AnimationDrawingLayerRole.SUBJECT,
                drawingBlueprint = blueprint(0.34f, 0.68f, 0.30f, 0.54f),
            ),
            AnimationSubjectPlan(
                id = "subject_pip", name = "Pip", kind = "animal", species = "small fox",
                visualIdentity = "A small orange fox with a white chest and pointed ears.",
                animationMethod = AnimationMethod.FRAME_BY_FRAME,
                continuityLocks = listOf("orange fur", "white chest", "pointed ears"),
                drawingOrder = 1, layerRole = AnimationDrawingLayerRole.SUBJECT,
                drawingBlueprint = blueprint(0.72f, 0.76f, 0.22f, 0.34f),
            ),
        ),
        actions = listOf(
            AnimationActionPlan(
                id = "action_run", sceneId = "scene_forest", subjectId = "subject_milo",
                startFrame = 0, endFrameExclusive = 12, actionName = "cross",
                motionIntent = "moves from the left side toward the right",
                method = AnimationMethod.FRAME_BY_FRAME,
                keyPoses = listOf(
                    AnimationKeyPosePlan(0, "Milo anticipates the movement.", jointTransforms = mapOf(
                        "root" to AnimationTransform2D(-0.12f, 0f),
                        "left_leg" to AnimationTransform2D(0f, 0f, -18f),
                        "right_leg" to AnimationTransform2D(0f, 0f, 18f),
                    )),
                    AnimationKeyPosePlan(11, "Milo reaches the other side.", jointTransforms = mapOf(
                        "root" to AnimationTransform2D(0.12f, 0f),
                        "left_leg" to AnimationTransform2D(0f, 0f, 18f),
                        "right_leg" to AnimationTransform2D(0f, 0f, -18f),
                    )),
                ),
            ),
            AnimationActionPlan(
                id = "action_pip_idle", sceneId = "scene_forest", subjectId = "subject_pip",
                startFrame = 0, endFrameExclusive = 12, actionName = "watch",
                motionIntent = "holds a curious pose", method = AnimationMethod.FRAME_BY_FRAME,
                keyPoses = listOf(
                    AnimationKeyPosePlan(0, "Pip looks toward Milo.", jointTransforms = mapOf("root" to AnimationTransform2D(0f, 0f))),
                    AnimationKeyPosePlan(11, "Pip remains in place.", jointTransforms = mapOf("root" to AnimationTransform2D(0f, 0f))),
                ),
            ),
        ),
    )

    private fun blueprint(anchorX: Float, anchorY: Float, scaleX: Float, scaleY: Float) =
        AnimationDrawingBlueprint(
            anchorX, anchorY, scaleX, scaleY,
            joints = listOf(
                AnimationDrawingJointPlan("root", null, 0.5f, 0.5f),
                AnimationDrawingJointPlan("left_leg", "root", 0.40f, 0.78f),
                AnimationDrawingJointPlan("right_leg", "root", 0.60f, 0.78f),
            ),
            parts = listOf(
                AnimationDrawingPartPlan(
                    id = "body", jointId = "root",
                    points = listOf(
                        AnimationDrawingPoint(0.34f, 0.28f), AnimationDrawingPoint(0.48f, 0.20f),
                        AnimationDrawingPoint(0.66f, 0.28f), AnimationDrawingPoint(0.70f, 0.64f),
                        AnimationDrawingPoint(0.54f, 0.76f), AnimationDrawingPoint(0.32f, 0.62f),
                    ),
                    closed = true, strokeRole = ColorRole.OUTLINE, fillRole = ColorRole.FABRIC,
                    fillSeed = AnimationDrawingPoint(0.50f, 0.48f), depthOrder = 0,
                ),
                AnimationDrawingPartPlan(
                    id = "left_leg", jointId = "left_leg",
                    points = listOf(AnimationDrawingPoint(0.39f, 0.65f), AnimationDrawingPoint(0.40f, 0.82f)),
                    closed = false, strokeRole = ColorRole.OUTLINE, depthOrder = 1,
                ),
                AnimationDrawingPartPlan(
                    id = "right_leg", jointId = "right_leg",
                    points = listOf(AnimationDrawingPoint(0.60f, 0.65f), AnimationDrawingPoint(0.62f, 0.82f)),
                    closed = false, strokeRole = ColorRole.OUTLINE, depthOrder = 2,
                ),
            ),
        )
}

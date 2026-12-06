package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SemanticScriptPlanRenderingTest {

    @Test
    fun semanticPlanProducesEveryFrameWithoutAnyImageAsset() {
        val plan = samplePlan()
        val project = ScriptSceneGenerator.generateFromProductionPlan(plan)

        assertEquals(12, project.frames.size)
        assertEquals("The forest crossing", project.frames.first().sceneTitle)
        assertTrue(project.frames.all { frame ->
            frame.backgroundStrokes.isNotEmpty() || frame.backgroundFills.isNotEmpty() ||
                frame.foregroundStrokes.isNotEmpty() || frame.foregroundFills.isNotEmpty()
        })
    }

    @Test
    fun multipleSubjectsIncludingStaticPropsAreDrawnIndependently() {
        val base = samplePlan()
        val cat = AnimationSubjectPlan(
            id = "subject_cat",
            name = "Pip",
            kind = "animal",
            species = "cat",
            visualIdentity = "A small striped cat with pointed ears and a long tail.",
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            continuityLocks = listOf("striped coat", "pointed ears"),
            sceneIds = listOf("scene_forest"),
        )
        val flower = AnimationSubjectPlan(
            id = "subject_flower",
            name = "Blue Flower",
            kind = "prop",
            visualIdentity = "A small blue flower growing beside the path.",
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            sceneIds = listOf("scene_forest"),
        )
        val catAction = AnimationActionPlan(
            id = "action_cat_walk",
            sceneId = "scene_forest",
            subjectId = "subject_cat",
            startFrame = 0,
            endFrameExclusive = 12,
            actionName = "walk",
            motionIntent = "walks beside the boy from left to right",
            method = AnimationMethod.FRAME_BY_FRAME,
        )
        val singleFrame = ScriptSceneGenerator.generateFromProductionPlan(base).frames.first()
        val multiFrame = ScriptSceneGenerator.generateFromProductionPlan(
            base.copy(
                subjects = base.subjects + cat + flower,
                actions = base.actions + catAction,
            ),
        ).frames.first()

        assertTrue(multiFrame.foregroundStrokes.size > singleFrame.foregroundStrokes.size)
        assertTrue(multiFrame.foregroundFills.size > singleFrame.foregroundFills.size)
    }

    @Test
    fun semanticActionChangesCharacterDrawingAcrossFrames() {
        val project = ScriptSceneGenerator.generateFromProductionPlan(samplePlan())
        val first = project.frames.first().foregroundStrokes.flatMap { it.points }.map { it.x to it.y }
        val last = project.frames.last().foregroundStrokes.flatMap { it.points }.map { it.x to it.y }

        assertTrue(first.isNotEmpty())
        assertNotEquals(first, last)
    }

    private fun samplePlan() = AnimationProductionPlan(
        id = "semantic_test",
        name = "Semantic Script Test",
        fps = 12,
        stage = AnimationStage(1920, 1080),
        totalFrames = 12,
        scenes = listOf(
            AnimationScenePlan("scene_forest", "The forest crossing", 0, 12),
        ),
        shots = listOf(
            AnimationShotPlan(
                id = "shot_wide",
                sceneId = "scene_forest",
                startFrame = 0,
                endFrameExclusive = 12,
                description = "A wide view through a dense forest with a path.",
                cameraIntent = "static wide shot",
            ),
        ),
        subjects = listOf(
            AnimationSubjectPlan(
                id = "subject_milo",
                name = "Milo",
                kind = "human",
                species = "human child",
                visualIdentity = "A young boy with a yellow raincoat and dark curly hair.",
                animationMethod = AnimationMethod.FRAME_BY_FRAME,
                continuityLocks = listOf("yellow raincoat", "dark curly hair"),
                sceneIds = listOf("scene_forest"),
            ),
        ),
        actions = listOf(
            AnimationActionPlan(
                id = "action_run",
                sceneId = "scene_forest",
                subjectId = "subject_milo",
                startFrame = 0,
                endFrameExclusive = 12,
                actionName = "run",
                motionIntent = "runs from the left side of the path toward the right",
                method = AnimationMethod.FRAME_BY_FRAME,
            ),
        ),
    )
}

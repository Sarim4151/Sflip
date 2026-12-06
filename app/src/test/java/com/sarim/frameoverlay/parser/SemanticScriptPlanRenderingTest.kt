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

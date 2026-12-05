package com.sarim.frameoverlay.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HumanPoseLandmarkGeneratorTest {
    @Test
    fun everyActionProducesFiniteNormalizedPoseLandmarks() {
        ActionArchetype.values().forEach { action ->
            val pose = HumanPoseLandmarkGenerator.generate(action, 0.43f)
            assertEquals(14, pose.size)
            pose.values.forEach { point ->
                assertTrue(point.x.isFinite() && point.x in 0f..1f)
                assertTrue(point.y.isFinite() && point.y in 0f..1f)
            }
        }
    }

    @Test
    fun reachPoseMovesHandTowardTarget() {
        val start = HumanPoseLandmarkGenerator.generate(ActionArchetype.REACH_AND_TOUCH, 0f)
        val end = HumanPoseLandmarkGenerator.generate(ActionArchetype.REACH_AND_TOUCH, 1f)
        assertTrue(end.getValue(HumanPoseLandmarkGenerator.WRIST_R).x >
            start.getValue(HumanPoseLandmarkGenerator.WRIST_R).x)
    }

    @Test
    fun walkingAndRunningProduceDifferentPoseGuides() {
        val walk = HumanPoseLandmarkGenerator.generate(ActionArchetype.WALK_CYCLE, 0.25f)
        val run = HumanPoseLandmarkGenerator.generate(ActionArchetype.RUN_CYCLE, 0.25f)
        assertNotEquals(walk, run)
    }
}

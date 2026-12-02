package com.sarim.frameoverlay.parser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSkillGuidanceTest {
    @Test
    fun alwaysIncludesAnimationCraftAndContinuityGuidance() {
        val guidance = MotionSkillGuidance.build("A character walks through a room")
        assertTrue(guidance.contains("anticipation → main action → follow-through"))
        assertTrue(guidance.contains("HERO = the main character/action"))
        assertTrue(guidance.contains("reject identity, proportion, color or background drift"))
    }

    @Test
    fun selectsDiagramGuidanceForDiagramScripts() {
        val guidance = MotionSkillGuidance.build("Explain this flowchart")
        assertTrue(guidance.contains("DIAGRAM/INFOGRAPHIC MODE"))
        assertFalse(guidance.contains("DRAW-ON MODE"))
    }

    @Test
    fun selectsDrawOnGuidanceOnlyWhenRelevant() {
        val guidance = MotionSkillGuidance.build("A whiteboard sketch draws itself")
        assertTrue(guidance.contains("DRAW-ON MODE"))
    }

    @Test
    fun selectsNarrationGuidanceForExplainers() {
        val guidance = MotionSkillGuidance.build("Create a narrated science explainer")
        assertTrue(guidance.contains("EXPLAINER MODE"))
    }
}

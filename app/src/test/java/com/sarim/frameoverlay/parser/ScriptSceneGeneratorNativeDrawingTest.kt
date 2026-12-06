package com.sarim.frameoverlay.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScriptSceneGeneratorNativeDrawingTest {

    @Test
    fun scriptProducesDrawingContentForEveryFrameWithoutImageAssets() {
        val project = ScriptSceneGenerator.generateFromScript(
            script = "Scene 1 (12f): Aria walks into a room and picks up a ball.",
            fps = 12,
            defaultDurationSec = 1f,
        )

        assertEquals(12, project.frames.size)
        assertTrue(project.frames.all { frame ->
            frame.backgroundStrokes.isNotEmpty() || frame.backgroundFills.isNotEmpty()
        })
        assertTrue(project.frames.all { frame ->
            frame.foregroundStrokes.isNotEmpty() || frame.foregroundFills.isNotEmpty()
        })
        assertTrue(project.frames.all { frame ->
            (frame.backgroundStrokes + frame.foregroundStrokes).all { stroke ->
                stroke.points.size >= 2 && stroke.points.all { it.x.isFinite() && it.y.isFinite() }
            }
        })
    }

    @Test
    fun actionFramesContainChangingDrawingCoordinates() {
        val project = ScriptSceneGenerator.generateFromScript(
            script = "Scene 1 (16f): Kai walks from left to right through a classroom.",
            fps = 12,
            defaultDurationSec = 1f,
        )

        val firstFramePoints = project.frames.first().foregroundStrokes
            .flatMap { it.points }
            .map { it.x to it.y }
        val lastFramePoints = project.frames.last().foregroundStrokes
            .flatMap { it.points }
            .map { it.x to it.y }

        assertTrue(firstFramePoints.isNotEmpty())
        assertNotEquals(firstFramePoints, lastFramePoints)
    }

    @Test
    fun multiSceneScriptKeepsSceneFramesInOrder() {
        val project = ScriptSceneGenerator.generateFromScript(
            script = "Scene 1 (6f): Park trees and a walking boy.\n\nScene 2 (8f): Space stars and a moving atom.",
            fps = 12,
            defaultDurationSec = 1f,
        )

        assertEquals(14, project.frames.size)
        assertEquals(0, project.frames.first().sceneIndex)
        assertEquals(1, project.frames.last().sceneIndex)
        assertTrue(project.frames.all { frame ->
            frame.backgroundStrokes.isNotEmpty() || frame.backgroundFills.isNotEmpty()
        })
    }
}

package com.sarim.frameoverlay.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FrameLoaderLayerRoutingTest {
    @Test
    fun startsWithAnEmptyProjectInsteadOfProceduralPlaceholderArtwork() {
        assertEquals("Untitled Animation", FrameLoader.currentProject.name)
        assertTrue(FrameLoader.currentProject.frames.isEmpty())
    }

    @Test
    fun parsesExplicitLayerIndicesForStrokesAndFills() {
        val project = FrameLoader.parseJson(
            """{
              "name":"Layered Premium Scene",
              "fps":24,
              "frames":[{
                "sceneIndex":0,
                "sceneTitle":"Test",
                "backgroundStrokes":[{"layerIndex":1,"durationMs":180,"points":[{"x":0.1,"y":0.1},{"x":0.9,"y":0.1}]}],
                "backgroundFills":[{"layerIndex":2,"x":0.5,"y":0.5,"colorRole":"GROUND_PROP"}],
                "foregroundStrokes":[{"layerIndex":4,"durationMs":200,"points":[{"x":0.2,"y":0.2},{"x":0.8,"y":0.8}]}],
                "foregroundFills":[{"layerIndex":5,"x":0.6,"y":0.6,"colorRole":"ACCENT"}]
              }]
            }"""
        )
        val frame = project.frames.single()
        assertEquals(1, frame.backgroundStrokes.single().layerIndex)
        assertEquals(2, frame.backgroundFills.single().layerIndex)
        assertEquals(4, frame.foregroundStrokes.single().layerIndex)
        assertEquals(5, frame.foregroundFills.single().layerIndex)
    }

    @Test
    fun missingLayerIndicesRemainBackwardCompatible() {
        val project = FrameLoader.parseJson(
            """{"name":"Legacy","fps":24,"frames":[{"strokes":[{"points":[{"x":0.1,"y":0.1},{"x":0.9,"y":0.9}]}]}]}"""
        )
        assertNull(project.frames.single().foregroundStrokes.single().layerIndex)
    }

    @Test
    fun invalidExplicitLayerIndexIsPreservedForQualityGateRejection() {
        val project = FrameLoader.parseJson(
            """{"name":"Bad","fps":24,"frames":[{"strokes":[{"layerIndex":0,"points":[{"x":0.1,"y":0.1},{"x":0.9,"y":0.9}]}]}]}"""
        )
        assertEquals(0, project.frames.single().foregroundStrokes.single().layerIndex)
        assertTrue(AnimationProjectQualityGate.validate(project).any { it.contains("layerIndex outside 1..128") })
    }
}

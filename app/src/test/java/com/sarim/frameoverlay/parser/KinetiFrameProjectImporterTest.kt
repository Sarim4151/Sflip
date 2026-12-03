package com.sarim.frameoverlay.parser

import java.io.File
import android.graphics.Color
import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import com.sarim.frameoverlay.model.AnimationProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KinetiFrameProjectImporterTest {
    @Test
    fun explicitLayerImportKeepsIndependentTransparentLayerCels() {
        val background = NormalizedStroke(
            points = listOf(
                PointF(0.2f, 0.2f), PointF(0.4f, 0.2f),
                PointF(0.4f, 0.4f), PointF(0.2f, 0.4f), PointF(0.2f, 0.2f),
            ),
            layer = StrokeLayer.BACKGROUND,
            colorRole = ColorRole.OUTLINE,
            layerIndex = 1,
        )
        val character = NormalizedStroke(
            points = listOf(
                PointF(0.6f, 0.6f), PointF(0.8f, 0.6f),
                PointF(0.8f, 0.8f), PointF(0.6f, 0.8f), PointF(0.6f, 0.6f),
            ),
            layer = StrokeLayer.FOREGROUND,
            colorRole = ColorRole.OUTLINE,
            layerIndex = 3,
        )
        val frame = AnimationFrame(
            backgroundStrokes = listOf(background),
            backgroundFills = listOf(FillTarget(PointF(0.3f, 0.3f), StrokeLayer.BACKGROUND, ColorRole.SKY_BG, 1)),
            foregroundStrokes = listOf(character),
            foregroundFills = listOf(FillTarget(PointF(0.7f, 0.7f), StrokeLayer.FOREGROUND, ColorRole.CHARACTER, 3)),
        )

        val backgroundBitmap = KinetiFrameProjectImporter.renderLayer(frame, 1, 128, 128)
        val characterBitmap = KinetiFrameProjectImporter.renderLayer(frame, 3, 128, 128)
        try {
            assertEquals(Color.rgb(151, 207, 239), backgroundBitmap.getPixel(38, 38))
            assertEquals(Color.TRANSPARENT, backgroundBitmap.getPixel(90, 90))
            assertEquals(Color.rgb(245, 202, 158), characterBitmap.getPixel(90, 90))
            assertEquals(Color.TRANSPARENT, characterBitmap.getPixel(38, 38))
        } finally {
            backgroundBitmap.recycle()
            characterBitmap.recycle()
        }
    }

    @Test
    fun explicitLayerStackPreservesIndicesOrderAndSparseFrameExposure() {
        val background = NormalizedStroke(
            points = listOf(PointF(0.1f, 0.1f), PointF(0.4f, 0.4f)),
            layerIndex = 1,
        )
        val character = NormalizedStroke(
            points = listOf(PointF(0.6f, 0.6f), PointF(0.9f, 0.9f)),
            layerIndex = 3,
        )
        val project = AnimationProject(
            name = "Layered import",
            fps = 24,
            frames = listOf(
                AnimationFrame(backgroundStrokes = listOf(background), foregroundStrokes = listOf(character)),
                AnimationFrame(backgroundStrokes = listOf(background)),
            ),
        )

        val layers = KinetiFrameProjectImporter.buildImportLayerStack(project)
        assertEquals(listOf("main", "sflip-layer-1", "sflip-layer-3"), layers.map { it.id })
        assertEquals(listOf(0, 1, 3), layers.map { it.zIndex })
        assertEquals(setOf(0, 1), layers[0].populatedFrames)
        assertEquals(setOf(0, 1), layers[1].populatedFrames)
        assertEquals(setOf(0), layers[2].populatedFrames)
        assertEquals("Character", layers[2].name)
    }

    @Test
    fun legacyProjectsKeepTheSingleMainLayerImportContract() {
        val project = AnimationProject(
            name = "Legacy",
            fps = 24,
            frames = listOf(AnimationFrame(foregroundStrokes = listOf(
                NormalizedStroke(listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f)))
            ))),
        )
        val layers = KinetiFrameProjectImporter.buildImportLayerStack(project)
        assertEquals(1, layers.size)
        assertEquals("main", layers.single().id)
        assertEquals("Main Layer", layers.single().name)
    }


    @Test
    fun importLayerStackRejectsOutOfRangeStrokeAndFillLayerIndices() {
        val validPoints = listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f))
        listOf(0, 129).forEach { invalidIndex ->
            val invalidStrokeProject = AnimationProject(
                name = "Invalid stroke layer",
                fps = 24,
                frames = listOf(AnimationFrame(backgroundStrokes = listOf(
                    NormalizedStroke(validPoints, layerIndex = invalidIndex)
                ))),
            )
            assertImportRejected(invalidStrokeProject)

            val invalidFillProject = AnimationProject(
                name = "Invalid fill layer",
                fps = 24,
                frames = listOf(AnimationFrame(backgroundFills = listOf(
                    FillTarget(PointF(0.5f, 0.5f), layerIndex = invalidIndex)
                ))),
            )
            assertImportRejected(invalidFillProject)
        }
    }


    @Test
    fun generatedNarrationIsCopiedAsAnEditableAudioTrackStartingAtFrameZero() {
        val root = java.nio.file.Files.createTempDirectory("sflip-narration-import").toFile()
        val source = File(root, "preview.wav")
        val audioDirectory = File(root, "project-assets/audio")
        try {
            com.sarim.frameoverlay.narration.Pcm16WavWriter.write(
                source,
                FloatArray(24_000) { index -> if (index % 2 == 0) 0.5f else -0.5f },
                24_000
            )
            val imported = KinetiFrameProjectImporter.createNarrationAudioTrack(source, audioDirectory, fps = 24)
            assertEquals(com.donnclab.kinetiframe.core.document.AssetKind.AUDIO, imported.asset.kind)
            assertEquals(imported.asset.id, imported.placement.assetId)
            assertEquals(0, imported.placement.trackIndex)
            assertEquals(0, imported.placement.startFrame)
            assertEquals(24, imported.placement.durationFrames)
            assertEquals("Narration", imported.placement.label)
            assertTrue(imported.copiedFile.isFile)
            assertEquals(source.length(), imported.copiedFile.length())
            assertEquals(120, imported.placement.waveformPeaks.size)
            assertEquals(imported.copiedFile.absolutePath, imported.asset.sourcePath)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun multipleNarrationSegmentsBecomeSeparateAdjacentTimelineClips() {
        val root = java.nio.file.Files.createTempDirectory("sflip-narration-segments").toFile()
        val first = File(root, "first.wav")
        val second = File(root, "second.wav")
        try {
            com.sarim.frameoverlay.narration.Pcm16WavWriter.write(first, FloatArray(24_000) { 0.25f }, 24_000)
            com.sarim.frameoverlay.narration.Pcm16WavWriter.write(second, FloatArray(12_000) { -0.25f }, 24_000)
            val tracks = KinetiFrameProjectImporter.createNarrationAudioTracks(
                listOf(
                    com.sarim.frameoverlay.narration.NarrationSegmentFile("First sentence.", first),
                    com.sarim.frameoverlay.narration.NarrationSegmentFile("Second sentence.", second)
                ), File(root, "project-audio"), fps = 24
            )
            assertEquals(2, tracks.size)
            assertEquals(listOf(0, 24), tracks.map { it.placement.startFrame })
            assertEquals(listOf(24, 12), tracks.map { it.placement.durationFrames })
            assertEquals(2, tracks.map { it.asset.id }.distinct().size)
            assertEquals(2, tracks.map { it.placement.clipId }.distinct().size)
            assertEquals("Narration 1: First sentence.", tracks.first().placement.label)
            assertTrue(tracks.all { it.copiedFile.isFile })
        } finally { root.deleteRecursively() }
    }

    @Test
    fun fractionalDurationSegmentsAreNotShortenedBySharedFrameRounding() {
        val root = java.nio.file.Files.createTempDirectory("sflip-narration-fractional").toFile()
        val first = File(root, "first.wav")
        val second = File(root, "second.wav")
        try {
            com.sarim.frameoverlay.narration.Pcm16WavWriter.write(first, FloatArray(2_400) { 0.2f }, 24_000)
            com.sarim.frameoverlay.narration.Pcm16WavWriter.write(second, FloatArray(3_600) { 0.2f }, 24_000)
            val tracks = KinetiFrameProjectImporter.createNarrationAudioTracks(
                listOf(
                    com.sarim.frameoverlay.narration.NarrationSegmentFile("First.", first),
                    com.sarim.frameoverlay.narration.NarrationSegmentFile("Second.", second)
                ), File(root, "project-audio"), fps = 24
            )
            assertEquals(listOf(0, 3), tracks.map { it.placement.startFrame })
            assertEquals(listOf(3, 4), tracks.map { it.placement.durationFrames })
        } finally { root.deleteRecursively() }
    }

    private fun assertImportRejected(project: AnimationProject) {
        try {
            KinetiFrameProjectImporter.buildImportLayerStack(project)
            fail("Expected invalid layer metadata to be rejected before import")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("layerIndex"))
        }
    }

    @Test
    fun everyMaterialColorRoleRendersToItsStablePaletteColor() {
        val outline = NormalizedStroke(
            points = listOf(
                PointF(0.2f, 0.2f), PointF(0.8f, 0.2f),
                PointF(0.8f, 0.8f), PointF(0.2f, 0.8f), PointF(0.2f, 0.2f)
            ),
            colorRole = ColorRole.OUTLINE
        )
        val expected = linkedMapOf(
            ColorRole.SKIN to Color.rgb(245, 202, 158),
            ColorRole.HAIR to Color.rgb(69, 48, 43),
            ColorRole.FABRIC to Color.rgb(75, 112, 151),
            ColorRole.SHADOW to Color.rgb(77, 72, 93),
            ColorRole.HIGHLIGHT to Color.rgb(255, 231, 170),
            ColorRole.WOOD to Color.rgb(139, 90, 58),
            ColorRole.METAL to Color.rgb(156, 165, 176),
            ColorRole.WATER to Color.rgb(70, 144, 194),
            ColorRole.FOLIAGE to Color.rgb(84, 145, 78),
            ColorRole.STONE to Color.rgb(130, 132, 137)
        )
        expected.forEach { (role, color) ->
            val frame = AnimationFrame(
                foregroundStrokes = listOf(outline),
                foregroundFills = listOf(FillTarget(PointF(0.5f, 0.5f), colorRole = role))
            )
            val bitmap = KinetiFrameProjectImporter.renderFrame(frame, 128, 128)
            try {
                assertEquals("Unexpected render color for $role", color, bitmap.getPixel(64, 64))
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test
    fun closedGeneratedShapeBecomesFilledEditableRasterFrame() {
        val outline = NormalizedStroke(
            points = listOf(
                PointF(0.2f, 0.2f),
                PointF(0.8f, 0.2f),
                PointF(0.8f, 0.8f),
                PointF(0.2f, 0.8f),
                PointF(0.2f, 0.2f),
            ),
            layer = StrokeLayer.FOREGROUND,
            colorRole = ColorRole.OUTLINE,
        )
        val fill = FillTarget(PointF(0.5f, 0.5f), StrokeLayer.FOREGROUND, ColorRole.CHARACTER)
        val frame = AnimationFrame(
            foregroundStrokes = listOf(outline),
            foregroundFills = listOf(fill),
        )

        assertTrue(KinetiFrameProjectImporter.containsPoint(outline.points, fill.point))
        assertNotNull(KinetiFrameProjectImporter.polygonPath(outline.points, 128, 128))

        val bitmap = KinetiFrameProjectImporter.renderFrame(frame, 128, 128)
        try {
            assertEquals(Color.rgb(245, 202, 158), bitmap.getPixel(64, 64))
            assertEquals(Color.WHITE, bitmap.getPixel(4, 4))
            assertEquals(Color.rgb(31, 34, 43), bitmap.getPixel(26, 64))
        } finally {
            bitmap.recycle()
        }
    }
}

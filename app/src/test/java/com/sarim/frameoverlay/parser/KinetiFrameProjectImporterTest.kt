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
            assertPaintedColor(Color.rgb(151, 207, 239), backgroundBitmap.getPixel(38, 38))
            assertEquals(Color.TRANSPARENT, backgroundBitmap.getPixel(90, 90))
            assertPaintedColor(Color.rgb(245, 202, 158), characterBitmap.getPixel(90, 90))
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
    fun backgroundMusicAndSoundEffectsBecomeSeparateEditableTimelineLanes() {
        val music = AudioTrackImport("content://audio/music", "theme.mp3", AudioTrackKind.BACKGROUND_MUSIC, 0, 0)
        val effect = AudioTrackImport("content://audio/effect", "impact.wav", AudioTrackKind.SOUND_EFFECT, 3, 48)
        val musicClip = KinetiFrameProjectImporter.createAudioClipPlacement(music, "music-asset", "music-clip", 2_500, 24)
        val effectClip = KinetiFrameProjectImporter.createAudioClipPlacement(effect, "effect-asset", "effect-clip", 101, 24)
        assertEquals(0, musicClip.trackIndex)
        assertEquals(0, musicClip.startFrame)
        assertEquals(60, musicClip.durationFrames)
        assertEquals("Background Music: theme.mp3", musicClip.label)
        assertEquals(3, effectClip.trackIndex)
        assertEquals(48, effectClip.startFrame)
        assertEquals(3, effectClip.durationFrames)
        assertEquals("Sound Effect: impact.wav", effectClip.label)
        assertTrue(musicClip.waveformPeaks.isEmpty())
        assertEquals(2_500_000L, musicClip.sourceDurationMicros)
    }

    @Test
    fun importedAudioClipPreservesWaveformPeaksForTimelineRendering() {
        val music = AudioTrackImport(
            uri = "content://audio/music",
            displayName = "theme.mp3",
            kind = AudioTrackKind.BACKGROUND_MUSIC,
            trackIndex = 0,
            startFrame = 0
        )
        val peaks = listOf(0.1f, 0.75f, 0.35f, 1f)
        val clip = KinetiFrameProjectImporter.createAudioClipPlacement(
            audioImport = music,
            assetId = "music-asset",
            clipId = "music-clip",
            durationMillis = 2_000,
            fps = 24,
            waveformPeaks = peaks
        )
        assertEquals(peaks, clip.waveformPeaks)
    }

    @Test
    fun audioClipDurationRoundsUpToAvoidCuttingOffTheSource() {
        val effect = AudioTrackImport("content://audio/effect", "short-effect.ogg", AudioTrackKind.SOUND_EFFECT, 1, 12)
        val clip = KinetiFrameProjectImporter.createAudioClipPlacement(effect, "asset", "clip", 101, 24)
        assertEquals(3, clip.durationFrames)
        assertEquals(12, clip.startFrame)
    }

    @Test
    fun audioClipPlacementRejectsInvalidDurationAndTimelineRate() {
        val music = AudioTrackImport("content://audio/music", "music.m4a", AudioTrackKind.BACKGROUND_MUSIC, 0, 0)
        try {
            KinetiFrameProjectImporter.createAudioClipPlacement(music, "asset", "clip", 0, 24)
            fail("Expected zero-duration audio to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("duration"))
        }
        try {
            KinetiFrameProjectImporter.createAudioClipPlacement(music, "asset", "clip", 1_000, 0)
            fail("Expected invalid FPS to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("FPS"))
        }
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
                assertPaintedColor("Unexpected render color for $role", color, bitmap.getPixel(64, 64))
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
            assertPaintedColor(Color.rgb(245, 202, 158), bitmap.getPixel(64, 64))
            assertEquals(Color.WHITE, bitmap.getPixel(4, 4))
            assertPaintedColor(Color.rgb(31, 34, 43), bitmap.getPixel(26, 64))
        } finally {
            bitmap.recycle()
        }
    }
}

package com.sarim.frameoverlay.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationAudioClipPlan
import com.sarim.frameoverlay.model.AnimationCapabilityStatus
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationFeature
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.parser.AnimationAssetResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class FlipaClipProductionPlanAdapterTest {

    private fun basePlan(fps: Int = 12, totalFrames: Int = 12) = AnimationProductionPlan(
        id = "flipaclip-plan-1",
        name = "Rooftop Sprint",
        fps = fps,
        stage = AnimationStage(1920, 1080),
        totalFrames = totalFrames,
        scenes = listOf(
            AnimationScenePlan("scene-1", "Opening", 0, totalFrames / 2),
            AnimationScenePlan("scene-2", "Landing", totalFrames / 2, totalFrames),
        ),
        subjects = listOf(
            AnimationSubjectPlan(
                id = "fox-1",
                name = "Kitsune",
                kind = "animal",
                species = "fox",
                visualIdentity = "Rust coat, twin tails, dark ear tips.",
                animationMethod = AnimationMethod.FRAME_BY_FRAME,
            )
        ),
        assets = listOf(
            AnimationAssetPlan("bg-png", "background-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "cels/bg.png"),
            AnimationAssetPlan("fox-pose-a", "character-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "cels/fox-a.png"),
        ),
        layers = listOf(
            AnimationLayerPlan("layer-char", "Fox", 1, "character", "fox-1"),
            AnimationLayerPlan("layer-bg", "Skyline", 0, "background"),
        ),
        cels = listOf(
            AnimationCelPlan("cel-bg", "layer-bg", 0, totalFrames, assetId = "bg-png"),
            AnimationCelPlan("cel-fox-1", "layer-char", 0, 4, "fox-1", assetId = "fox-pose-a"),
            AnimationCelPlan("cel-fox-2", "layer-char", 6, 10, "fox-1", assetId = "fox-pose-a"),
        ),
        actions = listOf(
            AnimationActionPlan(
                id = "leap-1",
                sceneId = "scene-1",
                subjectId = "fox-1",
                startFrame = 0,
                endFrameExclusive = totalFrames / 2,
                actionName = "leap",
                motionIntent = "Crouch anticipation into clean arc.",
                method = AnimationMethod.FRAME_BY_FRAME,
            )
        ),
    )

    @Test
    fun mapsOrderedLayersExposureHoldsAndRepeatedAssetDuplicationDeterministically() {
        val adapted = FlipaClipProductionPlanAdapter.planWorkflow(basePlan(fps = 24, totalFrames = 12), existingFrameCount = 1)
        assertEquals(12, adapted.workflowPlan.requiredFrameCount)
        assertEquals(listOf("layer-bg", "layer-char"), adapted.sceneSpec.layers.map { it.id })
        val ops = adapted.workflowPlan.operations
        assertTrue(ops.contains(FlipaClipWorkflowOperation.AddTimelineFrames(11)))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.DrawCel("layer-char", 0, "fox-pose-a")))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.ExtendExposure("layer-char", 0, 3)))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.DuplicateCel("layer-char", 0, 6, "fox-pose-a")))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.ExtendExposure("layer-char", 6, 9)))
        assertEquals(
            AnimationCapabilityStatus.NOT_IMPLEMENTED,
            adapted.capabilityReport.statusOf(AnimationFeature.AUDIO_TRACKS),
        )
    }

    @Test
    fun preservesExactFrameCountsAcrossNonDivisibleFrameRates() {
        listOf(7 to 5, 12 to 13, 24 to 1, 24 to 25, 30 to 25).forEach { (fps, frames) ->
            val singleScenePlan = basePlan(fps = fps, totalFrames = frames).copy(
                scenes = listOf(AnimationScenePlan("scene-1", "Single", 0, frames)),
                cels = listOf(AnimationCelPlan("cel-bg", "layer-bg", 0, frames, assetId = "bg-png")),
                actions = emptyList(),
            )
            val adapted = FlipaClipProductionPlanAdapter.planWorkflow(singleScenePlan, existingFrameCount = 1)
            assertEquals("Expected exact frame count for ${fps}fps", frames, adapted.workflowPlan.requiredFrameCount)
        }
    }

    @Test
    fun refusesToSilentlyDropAudioClipsPendingBriefsOrRiggedActions() {
        val withAudio = basePlan().copy(
            assets = basePlan().assets + AnimationAssetPlan("sfx-1", "sfx", "audio/wav", AnimationAssetOrigin.USER_CREATED, relativePath = "audio/sfx.wav"),
            audioClips = listOf(AnimationAudioClipPlan("clip-1", "sfx-1", 0, 6, 1, "SFX")),
        )
        try {
            FlipaClipProductionPlanAdapter.validateSupportedFeatures(withAudio)
            fail("Expected FlipaClip adapter to reject audioClips rather than dropping them.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("audio"))
        }

        val withPendingBrief = basePlan().copy(
            cels = listOf(AnimationCelPlan("cel-pending", "layer-bg", 0, 6, artworkBrief = "Pending sky"))
        )
        try {
            FlipaClipProductionPlanAdapter.validateSupportedFeatures(withPendingBrief)
            fail("Expected pending artwork brief to fail closed.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("materialized artwork asset"))
        }

        val withRigged = basePlan().copy(
            subjects = basePlan().subjects.map { it.copy(animationMethod = AnimationMethod.HYBRID) },
            actions = basePlan().actions.map { it.copy(method = AnimationMethod.RIGGED) },
        )
        try {
            FlipaClipProductionPlanAdapter.validateSupportedFeatures(withRigged)
            fail("Expected rigged action to fail closed.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("rigged"))
        }
    }

    @Test
    fun compilesTransparentRasterAssetsIntoMultiLayerSceneTaggedFlipaClipProject() = runBlocking {
        val root = Files.createTempDirectory("sflip-flipaclip-plan").toFile()
        try {
            val bgFile = File(root, "bg.png")
            val charFile = File(root, "fox.png")
            writeLineArtPng(bgFile, transparentBackground = false)
            writeLineArtPng(charFile, transparentBackground = true)

            val resolver = AnimationAssetResolver { asset ->
                when (asset.id) {
                    "bg-png" -> bgFile
                    "fox-pose-a" -> charFile
                    else -> error("Unexpected asset: ${asset.id}")
                }
            }
            val compiled = FlipaClipProductionPlanAdapter.compileFromAssets(
                context = RuntimeEnvironment.getApplication(),
                plan = basePlan(fps = 12, totalFrames = 12),
                assetResolver = resolver,
            )
            assertEquals(12, compiled.project.frames.size)
            assertEquals(12, compiled.project.fps)
            assertEquals("Opening", compiled.project.frames[0].sceneTitle)
            assertEquals("Landing", compiled.project.frames[6].sceneTitle)
            // Frame 0 has both layer 1 (bg) and layer 2 (fox); frame 5 has only layer 1 (bg)
            val frame0Layers = compiled.project.frames[0].foregroundStrokes.mapNotNull { it.layerIndex }.toSet()
            val frame5Layers = compiled.project.frames[5].foregroundStrokes.mapNotNull { it.layerIndex }.toSet()
            assertEquals(setOf(1, 2), frame0Layers)
            assertEquals(setOf(1), frame5Layers)
            assertTrue(compiled.warnings.any { it.contains("Sobel contour-traced") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun compileForQueueValidatesStrokeGeometryAndPreservesLayerStackOrder() {
        val artwork = mapOf(
            "bg-png" to FlipaClipCelArtwork(listOf(NormalizedStroke(listOf(PointF(0.1f, 0.2f), PointF(0.9f, 0.2f))))),
            "fox-pose-a" to FlipaClipCelArtwork(listOf(NormalizedStroke(listOf(PointF(0.3f, 0.5f), PointF(0.6f, 0.7f))))),
        )
        val compiled = FlipaClipProductionPlanAdapter.compileForQueue(basePlan(), artwork)
        assertEquals(12, compiled.project.frames.size)
        assertEquals(1, compiled.project.frames[4].foregroundStrokes.single().layerIndex)
    }

    private fun writeLineArtPng(destination: File, transparentBackground: Boolean) {
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(if (transparentBackground) Color.TRANSPARENT else Color.WHITE)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRect(24f, 24f, 96f, 96f, paint)
        canvas.drawCircle(60f, 60f, 22f, paint)
        FileOutputStream(destination).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}

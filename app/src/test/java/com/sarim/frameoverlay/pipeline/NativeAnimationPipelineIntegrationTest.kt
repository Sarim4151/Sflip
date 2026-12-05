package com.sarim.frameoverlay.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.actor.document.ActorManifest
import com.donnclab.kinetiframe.core.actor.motion.CurveInterpolation
import com.donnclab.kinetiframe.core.actor.motion.PerformancePlayback
import com.donnclab.kinetiframe.export.data.ExportTimeline
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationAudioClipPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.AnimationTransform2D
import com.sarim.frameoverlay.parser.AnimationAssetResolver
import com.sarim.frameoverlay.parser.KinetiFrameRigBoneSpec
import com.sarim.frameoverlay.parser.KinetiFrameRigDefinition
import com.sarim.frameoverlay.parser.KinetiFrameRigDefinitionParser
import com.sarim.frameoverlay.parser.KinetiFrameRigPlacementSpec
import com.sarim.frameoverlay.parser.KinetiFrameRiggedActorAdapter
import com.sarim.frameoverlay.parser.Pcm16WavWriter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KinetiFrameApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeAnimationPipelineIntegrationTest {

    private fun writePng(file: File, width: Int, height: Int, color: Int) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        try {
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun endToEndMixedScenePipelineSchedulesImportsCompositesValidatesAndCheckpoints() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val root = Files.createTempDirectory("sflip-e2e-pipeline").toFile()
        val bgPng = File(root, "bg.png").also { writePng(it, 160, 120, Color.rgb(40, 80, 130)) }
        val hero1Png = File(root, "hero1.png").also { writePng(it, 160, 120, Color.rgb(60, 100, 150)) }
        val rigPartPng = File(root, "bird.png").also { writePng(it, 32, 32, Color.rgb(210, 180, 90)) }
        val rigJson = File(root, "bird-rig.json").also {
            val def = KinetiFrameRigDefinition(
                templateId = ActorManifest.CUSTOM_TEMPLATE_ID,
                displayName = "Sky Bird",
                bones = listOf(
                    KinetiFrameRigBoneSpec(
                        id = "bird_root",
                        name = "Bird Root",
                        parentId = null,
                        length = 40f,
                        x = 80f,
                        y = 50f,
                        artworkAssetId = "bird-body",
                        pivotX = 16f,
                        pivotY = 16f,
                    ),
                ),
                placement = KinetiFrameRigPlacementSpec(
                    zIndex = 3,
                    playback = PerformancePlayback.END_HOLD,
                    poseInterpolation = CurveInterpolation.LINEAR,
                ),
            )
            it.writeText(KinetiFrameRigDefinitionParser.toJson(def).toString(2), Charsets.UTF_8)
        }
        val wavFile = File(root, "bgm.wav").also { Pcm16WavWriter.write(it, FloatArray(8_000) { 0.05f }, 16_000) }

        val plan = AnimationProductionPlan(
            id = "e2e-mixed-1",
            name = "Mixed Native Pipeline",
            fps = 12,
            stage = AnimationStage(160, 120),
            totalFrames = 6,
            scenes = listOf(AnimationScenePlan("scene-1", "Morning Flight", 0, 6)),
            shots = listOf(AnimationShotPlan("shot-1", "scene-1", 0, 6, "Wide shot")),
            subjects = listOf(
                AnimationSubjectPlan("hero", "Kaito", "character", visualIdentity = "Blue coat", animationMethod = AnimationMethod.FRAME_BY_FRAME),
                AnimationSubjectPlan("bird", "Pip", "animal", species = "sparrow", visualIdentity = "Warm gold feathers", animationMethod = AnimationMethod.RIGGED, rigDefinitionAssetId = "bird-rig"),
            ),
            assets = listOf(
                AnimationAssetPlan("bg-sky", "background-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "bg.png"),
                AnimationAssetPlan("hero-f0", "character-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "hero1.png"),
                AnimationAssetPlan("bird-rig", "rig-definition", "application/json", AnimationAssetOrigin.USER_CREATED, relativePath = "bird-rig.json"),
                AnimationAssetPlan("bird-body", "rig-part", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "bird.png"),
                AnimationAssetPlan("bgm-wav", "background-music", "audio/wav", AnimationAssetOrigin.USER_CREATED, relativePath = "bgm.wav"),
            ),
            layers = listOf(
                AnimationLayerPlan("layer-bg", "Sky", 0, "background"),
                AnimationLayerPlan("layer-hero", "Kaito", 1, "character", "hero"),
            ),
            cels = listOf(
                AnimationCelPlan("cel-bg", "layer-bg", 0, 6, assetId = "bg-sky"),
                AnimationCelPlan("cel-hero", "layer-hero", 0, 6, "hero", assetId = "hero-f0"),
            ),
            actions = listOf(
                AnimationActionPlan(
                    id = "bird-fly",
                    sceneId = "scene-1",
                    shotId = "shot-1",
                    subjectId = "bird",
                    startFrame = 0,
                    endFrameExclusive = 6,
                    actionName = "glide",
                    motionIntent = "Smooth flight across sky",
                    method = AnimationMethod.RIGGED,
                    keyPoses = listOf(
                        AnimationKeyPosePlan(0, "Start glide", jointTransforms = mapOf("bird_root" to AnimationTransform2D(0f, 0f, 0f))),
                        AnimationKeyPosePlan(5, "End glide", jointTransforms = mapOf("bird_root" to AnimationTransform2D(30f, -6f, 5f))),
                    ),
                ),
            ),
            audioClips = listOf(
                AnimationAudioClipPlan("clip-bgm", "bgm-wav", 0, 6, 0, "Background Music: Morning"),
            ),
        )

        val resolver = AnimationAssetResolver { asset ->
            when (asset.id) {
                "bg-sky" -> bgPng
                "hero-f0" -> hero1Png
                "bird-rig" -> rigJson
                "bird-body" -> rigPartPng
                "bgm-wav" -> wavFile
                else -> error("Unexpected asset ${asset.id}")
            }
        }

        var projectId: String? = null
        val createdActorIds = mutableListOf<String>()
        val checkpoints = SceneCheckpointStore(app)
        try {
            val runResult = NativeAnimationPipelineRunner.run(
                context = app,
                plan = plan,
                scope = this,
                assetResolver = resolver,
            )
            assertFalse(runResult.blockedByMissingArtwork)
            assertNotNull(runResult.importResult)
            assertNotNull(runResult.continuityReport)
            projectId = runResult.importResult!!.projectId
            val reopened = (app.container.projectOpener.open(projectId, null) as com.donnclab.kinetiframe.core.contracts.StoreResult.Value).value
            reopened.project.actorPlacements.values.forEach { createdActorIds += it.actorId }

            val qa = runResult.continuityReport!!
            assertTrue("Technical checks must pass: ${qa.issues}", qa.automatedTechnicalChecksPassed)
            assertTrue("Visual continuity checks must pass: ${qa.issues}", qa.automatedVisualChecksPassed)
            assertFalse("Manual visual review must never be auto-marked complete", qa.manualVisualReviewCompleted)
            assertFalse("Physical device validation must never be auto-marked complete", qa.physicalDeviceValidationCompleted)
            assertEquals(6, qa.analyzedFrames)
            assertEquals(ExportTimeline.timeUs(6L, 12), qa.expectedDurationMicros)
            assertEquals(setOf("scene-1"), checkpoints.completedSceneIds(plan.id))
        } finally {
            projectId?.let { app.container.projectCatalog.delete(it) }
            KinetiFrameRiggedActorAdapter.rollbackActors(app.container, createdActorIds)
            checkpoints.delete(plan.id)
            root.deleteRecursively()
        }
    }

    @Test
    fun continuityAnalyzerDetectsInjectedBlankFrameBrokenExposureAndSuddenPaletteFlicker() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val root = Files.createTempDirectory("sflip-qa-defects").toFile()
        val bluePng = File(root, "blue.png").also { writePng(it, 64, 64, Color.rgb(20, 40, 200)) }
        val yellowFlashPng = File(root, "flash.png").also { writePng(it, 64, 64, Color.rgb(250, 240, 20)) }

        val plan = AnimationProductionPlan(
            id = "qa-defect-plan",
            name = "Defect Injection Test",
            fps = 12,
            stage = AnimationStage(64, 64),
            totalFrames = 4,
            scenes = listOf(AnimationScenePlan("scene-1", "Test", 0, 4)),
            assets = listOf(
                AnimationAssetPlan("f0", "cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "blue.png"),
                AnimationAssetPlan("f1", "cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "flash.png"),
            ),
            layers = listOf(AnimationLayerPlan("main-layer", "Main", 0, "character")),
            cels = listOf(
                AnimationCelPlan("c0", "main-layer", 0, 2, assetId = "f0"),
                AnimationCelPlan("c1", "main-layer", 2, 4, assetId = "f1"),
            ),
        )
        val resolver = AnimationAssetResolver { asset ->
            if (asset.id == "f0") bluePng else yellowFlashPng
        }
        var projectId: String? = null
        try {
            val imported = com.sarim.frameoverlay.parser.KinetiFrameProductionPlanImporter.importPlan(app, plan, resolver)
            projectId = imported.projectId

            // 1. Verify sudden palette flash between frame 1 (blue) and frame 2 (bright yellow) is detected
            val flashReport = NativeContinuityQualityAnalyzer.analyze(app.container, projectId, scope = this)
            assertFalse("Sudden palette shift must fail visual QA", flashReport.automatedVisualChecksPassed)
            assertTrue(
                "Expected SUDDEN_PALETTE_SHIFT issue, got ${flashReport.issues}",
                flashReport.issues.any { it.code == "SUDDEN_PALETTE_SHIFT" && it.frameIndex == 2 },
            )

            // 2. Delete a persisted frame PNG on disk to inject a broken exposure hold + blank frame
            val framesDir = File(app.container.projectOpener.projectDirectory(projectId), "frames")
            framesDir.listFiles().orEmpty().first().delete()
            val brokenReport = NativeContinuityQualityAnalyzer.analyze(app.container, projectId, scope = this)
            assertFalse("Deleted cel PNG must fail technical QA", brokenReport.automatedTechnicalChecksPassed)
            assertFalse("Deleted cel PNG must produce blank expected frame", brokenReport.automatedVisualChecksPassed)
            assertTrue(brokenReport.issues.any { it.code == "BROKEN_EXPOSURE_HOLD" })
            assertTrue(brokenReport.issues.any { it.code == "BLANK_EXPECTED_FRAME" })
        } finally {
            projectId?.let { app.container.projectCatalog.delete(it) }
            root.deleteRecursively()
        }
    }

    @Test
    fun sceneCheckpointStorePreservesCompletedScenesWhenLaterSceneFailsAndResumesCleanly() {
        val app = RuntimeEnvironment.getApplication()
        val store = SceneCheckpointStore(app)
        val planId = "resume-plan-1"
        try {
            store.recordSceneStage(
                planId,
                SceneCheckpointRecord(
                    sceneId = "scene-1",
                    segmentIndex = 0,
                    stage = ProductionPipelineStage.CONTINUITY_QA,
                    status = SceneCheckpointStatus.COMPLETED,
                    nativeProjectId = "project-scene-1",
                    updatedAtEpochMs = 1_000L,
                ),
            )
            store.recordSceneStage(
                planId,
                SceneCheckpointRecord(
                    sceneId = "scene-2",
                    segmentIndex = 1,
                    stage = ProductionPipelineStage.ASSET_BINDING,
                    status = SceneCheckpointStatus.FAILED,
                    errorMessage = "Missing cel-s2-f0 artwork",
                    updatedAtEpochMs = 2_000L,
                ),
            )

            assertEquals(setOf("scene-1"), store.completedSceneIds(planId))
            assertEquals(listOf("scene-2", "scene-3"), store.pendingOrFailedSceneIds(planId, listOf("scene-1", "scene-2", "scene-3")))
            val reloaded = store.load(planId)
            assertEquals("project-scene-1", reloaded?.scenes?.get("scene-1")?.nativeProjectId)
        } finally {
            store.delete(planId)
        }
    }
}

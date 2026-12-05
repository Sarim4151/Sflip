package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.pipeline.AnimationActionPlanner
import com.sarim.frameoverlay.pipeline.NativeAnimationPipelineRunner
import com.sarim.frameoverlay.pipeline.TimingCadence
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = KinetiFrameApplication::class)
class FrameByFrameMaterializerAndSegmentationTest {

    private fun testContext(): Context = RuntimeEnvironment.getApplication()

    private fun framePng(width: Int, height: Int, shiftX: Float, fillColor: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        canvas.drawCircle(width * 0.35f + shiftX, height * 0.55f, width * 0.14f, paint)
        return try {
            ByteArrayOutputStream().use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun geminiImageJson(pngBytes: ByteArray): String = JSONObject().put(
        "candidates",
        JSONArray().put(
            JSONObject().put(
                "content",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", "image/png")
                                .put("data", Base64.encodeToString(pngBytes, Base64.NO_WRAP)),
                        ),
                    ),
                ),
            ),
        ),
    ).toString()

    @Test
    fun endToEndTextBriefToCharacterEnvironmentMaterializedCelsAndNativeStudioQa() = runBlocking {
        val context = testContext()
        val consent = SharedPrefsGenerationConsentStore(context)
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_GEMINI, consented = true, allowReferenceImageUpload = true)

        val capturedBodies = mutableListOf<String>()
        var frameCounter = 0
        val provider = CloudGeminiImageProvider(
            apiKeyProvider = { "AIzaSyPhaseDIntegrationKey123456" },
            consentPolicy = consent,
            transport = JsonHttpTransport { _, _, body ->
                capturedBodies += body
                val shift = (frameCounter++ % 6) * 1.5f
                val png = framePng(96, 64, shift, Color.rgb(60, 120 + (frameCounter % 4) * 5, 210))
                HttpPostResponse(200, geminiImageJson(png))
            },
        )
        val router = ArtworkGenerationRouter(context, listOf(provider))
        val charStore = CharacterIdentityStore(context)
        val envStore = EnvironmentLibraryStore(context)

        val charRecord = CharacterCreationPipeline.createCharacter(
            spec = CharacterDesignSpec(
                id = "ren-phase-d",
                name = "Ren",
                hair = "messy black hair",
                facialFeatures = "bright dark eyes",
                clothing = "off-white lab coat over blue shirt",
            ),
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            store = charStore,
            stageSizePx = 256,
        ).getOrThrow()

        val envKit = EnvironmentCreationPipeline.createEnvironment(
            spec = EnvironmentDesignSpec(
                id = "forest-phase-d",
                name = "Magical Forest",
                layers = listOf(
                    EnvironmentLayerSpec("sky", "Forest Sky", EnvironmentLayerRole.SKY, 0, "Twilight sky", false, EnvironmentMotionType.STATIC),
                ),
            ),
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            store = envStore,
            widthPx = 256,
            heightPx = 256,
        ).getOrThrow()

        val planned = AnimationActionPlanner.buildProductionPlan(
            planId = "phase-d-e2e",
            title = "Ren in Magical Forest",
            brief = "He walks towards a glowing flower and kneels down.",
            character = charRecord,
            environment = envKit,
            fps = 12,
            totalFrames = 16,
            stage = AnimationStage(96, 64),
            cadence = TimingCadence.THREES,
        )

        val bodiesBeforeCels = capturedBodies.size
        val materialized = FrameByFrameCelMaterializer.materializePendingCels(
            context = context,
            plan = planned.plan,
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            characterStore = charStore,
            environmentId = envKit.spec.id,
            environmentStore = envStore,
        )

        assertTrue("All pending cels should materialize cleanly", materialized.allSucceeded)
        assertTrue("Expected materialized character cels", materialized.materializedCelIds.isNotEmpty())
        assertTrue("Checkpoint file must exist", materialized.checkpointFile.isFile)

        // Verify character cels received inline reference images (model sheet + previous frame)
        val celBodies = capturedBodies.drop(bodiesBeforeCels)
        assertTrue(celBodies.all { it.contains("inlineData") })

        // Verify single-cel regeneration replaces only the target cel asset
        val targetCelId = materialized.materializedCelIds.first()
        val oldAssetId = materialized.updatedPlan.cels.first { it.id == targetCelId }.assetId
        val regenerated = FrameByFrameCelMaterializer.regenerateCel(
            context = context,
            plan = materialized.updatedPlan,
            celId = targetCelId,
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            characterStore = charStore,
            extraDirection = "Raise leading knee slightly higher",
        ).getOrThrow()
        assertNotEquals(oldAssetId, regenerated.cels.first { it.id == targetCelId }.assetId)

        // Run through native KinetiFrame importer + ProjectFrameCompositor + Continuity QA
        val pipelineResult = NativeAnimationPipelineRunner.run(
            context = context,
            plan = regenerated,
            scope = this,
            cadence = TimingCadence.THREES,
        )
        assertFalse(pipelineResult.blockedByMissingArtwork)
        assertNotNull(pipelineResult.importResult)
        assertNotNull(pipelineResult.continuityReport)
        assertEquals(1, pipelineResult.segmentResults.size)
        assertTrue(pipelineResult.continuityReport!!.automatedTechnicalChecksPassed)
        assertFalse(pipelineResult.continuityReport!!.manualVisualReviewCompleted)
        assertFalse(pipelineResult.continuityReport!!.physicalDeviceValidationCompleted)
    }

    @Test
    fun nativePipelineRunnerExecutesAndResumesMultiSegmentPlanOverThousandFrames() = runBlocking {
        val context = testContext()
        val assetsRoot = File(context.filesDir, "animation-assets").canonicalFile
        val relPath = "imported/multi-seg-plan/bg.png"
        val pngFile = File(assetsRoot, relPath).apply {
            parentFile?.mkdirs()
            FileOutputStream(this).use { it.write(framePng(64, 64, 0f, Color.rgb(70, 150, 190))) }
        }
        val sha = sha256Hex(pngFile.readBytes())

        val longPlan = AnimationProductionPlan(
            id = "multi-seg-plan-${System.nanoTime()}",
            name = "Two-Segment Long Animation",
            fps = 12,
            stage = AnimationStage(64, 64),
            totalFrames = 1_200,
            scenes = listOf(
                AnimationScenePlan("scene-1", "Act 1", 0, 600),
                AnimationScenePlan("scene-2", "Act 2", 600, 1_200),
            ),
            assets = listOf(
                AnimationAssetPlan(
                    id = "bg-asset",
                    role = "background",
                    mimeType = "image/png",
                    origin = AnimationAssetOrigin.IMPORTED,
                    relativePath = relPath,
                    sha256 = sha,
                    incorporated = true,
                ),
            ),
            layers = listOf(AnimationLayerPlan("layer-bg", "Background", 0, "background")),
            cels = listOf(
                AnimationCelPlan("cel-seg-1", "layer-bg", 0, 600, assetId = "bg-asset"),
                AnimationCelPlan("cel-seg-2", "layer-bg", 600, 1_200, assetId = "bg-asset"),
            ),
        )

        // First run: executes both 600-frame segments cleanly within KinetiFrame's 1,000-frame limit
        val firstRun = NativeAnimationPipelineRunner.run(
            context = context,
            plan = longPlan,
            scope = this,
            resumeFromCheckpoints = false,
        )
        assertFalse(firstRun.blockedByMissingArtwork)
        assertEquals(2, firstRun.segmentResults.size)
        assertTrue(firstRun.segmentResults.all { !it.resumedFromCheckpoint })
        assertTrue(firstRun.segmentResults.all { it.continuityReport.automatedTechnicalChecksPassed })
        assertTrue(firstRun.segmentResults.all { it.continuityReport.automatedVisualChecksPassed })

        // Second run with resumeFromCheckpoints = true: resumes both completed segments without re-importing
        val resumedRun = NativeAnimationPipelineRunner.run(
            context = context,
            plan = longPlan,
            scope = this,
            resumeFromCheckpoints = true,
        )
        assertEquals(2, resumedRun.segmentResults.size)
        assertTrue(resumedRun.segmentResults.all { it.resumedFromCheckpoint })
        assertEquals(
            firstRun.segmentResults.map { it.importResult.projectId },
            resumedRun.segmentResults.map { it.importResult.projectId },
        )
    }
}

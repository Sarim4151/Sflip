package com.sarim.frameoverlay.parser

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = KinetiFrameApplication::class)
class ProductionPlanArtworkMaterializerTest {

    private fun pendingPlan(id: String = "mat-plan-1") = AnimationProductionPlan(
        id = id,
        name = "Starlight Owl",
        fps = 12,
        stage = AnimationStage(256, 256),
        totalFrames = 8,
        styleProfile = "2D hand-drawn anime, watercolor night sky",
        scenes = listOf(AnimationScenePlan("scene-1", "Observatory Roof", 0, 8)),
        shots = listOf(AnimationShotPlan("shot-1", "scene-1", 0, 8, "Medium shot of owl perching", "static")),
        subjects = listOf(
            AnimationSubjectPlan(
                id = "owl-1",
                name = "Sora",
                kind = "animal",
                species = "barn owl",
                visualIdentity = "Cream facial disc, speckled gold feathers, dark eyes.",
                animationMethod = AnimationMethod.FRAME_BY_FRAME,
                continuityLocks = listOf("facial disc", "wing speckles"),
            )
        ),
        layers = listOf(
            AnimationLayerPlan("layer-bg", "Night Sky", 0, "background"),
            AnimationLayerPlan("layer-owl", "Sora", 1, "character", "owl-1"),
        ),
        cels = listOf(
            AnimationCelPlan("cel-bg", "layer-bg", 0, 8, artworkBrief = "Starry observatory rooftop"),
            AnimationCelPlan("cel-owl-1", "layer-owl", 0, 4, "owl-1", artworkBrief = "Owl wings folded"),
            AnimationCelPlan("cel-owl-2", "layer-owl", 4, 8, "owl-1", artworkBrief = "Owl tilts head"),
        ),
        actions = listOf(
            AnimationActionPlan(
                id = "tilt-1",
                sceneId = "scene-1",
                shotId = "shot-1",
                subjectId = "owl-1",
                startFrame = 0,
                endFrameExclusive = 8,
                actionName = "head-tilt",
                motionIntent = "Curious head tilt with feather settle.",
                method = AnimationMethod.FRAME_BY_FRAME,
                keyPoses = listOf(AnimationKeyPosePlan(4, "Head tilted 15 degrees", expression = "curious")),
            )
        ),
    )

    private fun samplePngBytes(color: Int = Color.CYAN): ByteArray {
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun materializesPendingBriefsWithSha256AiDisclosureAndImportsCleanlyIntoNativeStudio() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val plan = pendingPlan("mat-native-ready")
        var projectId: String? = null
        try {
            val result = ProductionPlanArtworkMaterializer.materializePendingCels(
                context = app,
                plan = plan,
                generator = { _, _ ->
                    GeneratedCelImage(
                        bytes = samplePngBytes(),
                        mimeType = "image/png",
                        generatorDisclosure = "Test Image Model v1",
                    )
                },
            )
            assertTrue(result.isComplete)
            assertEquals(3, result.materializedCelIds.size)
            assertTrue(result.remainingPendingCelIds.isEmpty())
            assertNotNull(result.checkpointFile)
            assertTrue(result.updatedPlan.assets.all {
                it.origin == AnimationAssetOrigin.AI_GENERATED &&
                    it.sha256?.length == 64 &&
                    it.aiDisclosure.orEmpty().contains("Test Image Model v1") &&
                    it.aiDisclosure.orEmpty().contains("review required")
            })

            val imported = KinetiFrameProductionPlanImporter.importPlan(app, result.updatedPlan)
            projectId = imported.projectId
            assertEquals(3, imported.importedCels)
            assertEquals(13, imported.heldExposureFrames)
        } finally {
            projectId?.let { app.container.projectCatalog.delete(it) }
            File(app.filesDir, "animation-assets/generated/mat-native-ready").deleteRecursively()
        }
    }

    @Test
    fun preservesCompletedCelAssetsAndCheckpointWhenLaterCelGenerationFailsThenResumesCleanly() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val plan = pendingPlan("mat-resume-test")
        try {
            var calls = 0
            val firstRun = ProductionPlanArtworkMaterializer.materializePendingCels(
                context = app,
                plan = plan,
                generator = { _, _ ->
                    calls++
                    if (calls == 2) error("Transient rate limit")
                    GeneratedCelImage(samplePngBytes(Color.BLUE), "image/png", "Test Model")
                },
            )
            assertFalse(firstRun.isComplete)
            assertEquals(listOf("cel-bg"), firstRun.materializedCelIds)
            assertEquals(listOf("cel-owl-1", "cel-owl-2"), firstRun.remainingPendingCelIds)
            assertTrue(firstRun.failureMessage.orEmpty().contains("Transient rate limit"))
            assertNotNull(firstRun.checkpointFile)

            // Resume from checkpointed plan: only the 2 remaining cels should be generated
            var resumeCalls = 0
            val resumed = ProductionPlanArtworkMaterializer.materializePendingCels(
                context = app,
                plan = firstRun.updatedPlan,
                generator = { _, _ ->
                    resumeCalls++
                    GeneratedCelImage(samplePngBytes(Color.GREEN), "image/png", "Test Model")
                },
            )
            assertTrue(resumed.isComplete)
            assertEquals(2, resumeCalls)
            assertEquals(3, resumed.updatedPlan.assets.size)
            assertTrue(resumed.updatedPlan.cels.all { !it.assetId.isNullOrBlank() })
        } finally {
            File(app.filesDir, "animation-assets/generated/mat-resume-test").deleteRecursively()
        }
    }

    @Test
    fun rejectsCorruptNonImageBytesWithoutMutatingPlan() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val plan = pendingPlan("mat-corrupt-test")
        try {
            val result = ProductionPlanArtworkMaterializer.materializePendingCels(
                context = app,
                plan = plan,
                generator = { _, _ ->
                    GeneratedCelImage("not-a-png".toByteArray(), "image/png", "Broken Generator")
                },
            )
            assertFalse(result.isComplete)
            assertTrue(result.materializedCelIds.isEmpty())
            assertTrue(result.updatedPlan.assets.isEmpty())
            assertTrue(result.failureMessage.orEmpty().contains("not a valid decodable raster image"))
        } finally {
            File(app.filesDir, "animation-assets/generated/mat-corrupt-test").deleteRecursively()
        }
    }

    @Test
    fun promptIncludesSubjectContinuityLocksAndDistinguishesBackgroundFromTransparentCharacterLayers() {
        val plan = pendingPlan()
        val bgPrompt = ProductionPlanArtworkMaterializer.buildCelArtworkPrompt(plan, plan.cels[0])
        val charPrompt = ProductionPlanArtworkMaterializer.buildCelArtworkPrompt(plan, plan.cels[1])

        assertTrue(bgPrompt.contains("full-bleed painted 2D environment background"))
        assertTrue(charPrompt.contains("clean transparent background"))
        assertTrue(charPrompt.contains("barn owl"))
        assertTrue(charPrompt.contains("facial disc, wing speckles"))
        assertTrue(charPrompt.contains("no text, subtitles, UI chrome"))
    }

    @Test
    fun bindUserImageToCelRecordsImportedProvenanceAndSha256() {
        val app = RuntimeEnvironment.getApplication()
        val tmpDir = Files.createTempDirectory("sflip-user-cel").toFile()
        try {
            val source = File(tmpDir, "user-owl.png")
            FileOutputStream(source).use { it.write(samplePngBytes(Color.MAGENTA)) }
            val updated = ProductionPlanArtworkMaterializer.bindUserImageToCel(
                context = app,
                plan = pendingPlan("mat-import-test"),
                celId = "cel-owl-1",
                sourceFile = source,
                author = "Sarim",
                license = "CC-BY-4.0",
            )
            val asset = updated.assets.single()
            assertEquals(AnimationAssetOrigin.IMPORTED, asset.origin)
            assertEquals("Sarim", asset.author)
            assertEquals("CC-BY-4.0", asset.license)
            assertEquals(64, asset.sha256?.length)
            assertEquals(asset.id, updated.cels.first { it.id == "cel-owl-1" }.assetId)
        } finally {
            tmpDir.deleteRecursively()
            File(app.filesDir, "animation-assets/imported/mat-import-test").deleteRecursively()
        }
    }
}

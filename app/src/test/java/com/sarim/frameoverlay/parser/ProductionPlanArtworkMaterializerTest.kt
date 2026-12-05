package com.sarim.frameoverlay.parser

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.contracts.StoreResult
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    private fun sampleImageBytes(
        color: Int = Color.CYAN,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
    ): ByteArray {
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val out = ByteArrayOutputStream()
        bmp.compress(format, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun bindUserImageToCelRecordsImportedProvenanceSha256AndResumableCheckpoint() {
        val app = RuntimeEnvironment.getApplication()
        val tmpDir = Files.createTempDirectory("sflip-user-cel").toFile()
        val planId = "mat-import-test"
        try {
            val source = File(tmpDir, "user-owl.png")
            FileOutputStream(source).use { it.write(sampleImageBytes(Color.MAGENTA)) }
            val updated = ProductionPlanArtworkMaterializer.bindUserImageToCel(
                context = app,
                plan = pendingPlan(planId),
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
            assertEquals(listOf("cel-bg", "cel-owl-2"), ProductionPlanArtworkMaterializer.pendingArtworkBriefs(updated).map { it.id })

            val restored = ProductionPlanArtworkMaterializer.loadCheckpointPlan(app, planId)
            assertNotNull(restored)
            assertEquals(asset.sha256, restored!!.assets.single().sha256)
            assertEquals(asset.id, restored.cels.first { it.id == "cel-owl-1" }.assetId)
        } finally {
            tmpDir.deleteRecursively()
            File(app.filesDir, "animation-assets/imported/$planId").deleteRecursively()
        }
    }

    @Test
    fun userImportedCelsImportCleanlyIntoNativeStudioAndSurviveSaveReopen() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val tmpDir = Files.createTempDirectory("sflip-user-native").toFile()
        val planId = "mat-native-import"
        var projectId: String? = null
        try {
            val bgFile = File(tmpDir, "bg.png").apply { writeBytes(sampleImageBytes(Color.BLUE)) }
            val owl1File = File(tmpDir, "owl1.png").apply { writeBytes(sampleImageBytes(Color.CYAN)) }
            val owl2File = File(tmpDir, "owl2.jpg").apply {
                writeBytes(sampleImageBytes(Color.GREEN, Bitmap.CompressFormat.JPEG))
            }

            var plan = pendingPlan(planId)
            plan = ProductionPlanArtworkMaterializer.bindUserImageToCel(app, plan, "cel-bg", bgFile, "image/png", "Sarim", "User-owned")
            plan = ProductionPlanArtworkMaterializer.bindUserImageToCel(app, plan, "cel-owl-1", owl1File, "image/png", "Sarim", "User-owned")
            plan = ProductionPlanArtworkMaterializer.bindUserImageToCel(app, plan, "cel-owl-2", owl2File, "image/jpeg", "Sarim", "User-owned")
            assertTrue(ProductionPlanArtworkMaterializer.pendingArtworkBriefs(plan).isEmpty())

            val imported = KinetiFrameProductionPlanImporter.importPlan(app, plan)
            projectId = imported.projectId
            assertEquals(3, imported.importedCels)
            assertEquals(13, imported.heldExposureFrames)

            val reopened = when (val open = app.container.projectOpener.open(imported.projectId, null)) {
                is StoreResult.Value -> open.value
                is StoreResult.Failure -> throw AssertionError(open.message, open.cause)
            }
            assertEquals(256, reopened.project.stage.width)
            assertEquals(256, reopened.project.stage.height)
            assertEquals(12, reopened.project.fps)
            assertEquals(8, reopened.totalFrames)
            assertEquals(setOf(0, 1, 2, 3, 4, 5, 6, 7), reopened.linkedCels["layer-bg"]?.keys)
        } finally {
            projectId?.let { app.container.projectCatalog.delete(it) }
            tmpDir.deleteRecursively()
            File(app.filesDir, "animation-assets/imported/$planId").deleteRecursively()
        }
    }

    @Test
    fun bindUserImageToCelRejectsCorruptBytesUnsupportedMimeAndUnknownCel() {
        val app = RuntimeEnvironment.getApplication()
        val tmpDir = Files.createTempDirectory("sflip-user-invalid").toFile()
        val planId = "mat-invalid-test"
        val basePlan = pendingPlan(planId)
        try {
            val corrupt = File(tmpDir, "corrupt.png").apply { writeText("not-a-png") }
            try {
                ProductionPlanArtworkMaterializer.bindUserImageToCel(app, basePlan, "cel-bg", corrupt, "image/png")
                fail("Expected corrupt PNG bytes to be rejected.")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("not a valid decodable raster image"))
            }

            val validPng = File(tmpDir, "valid.png").apply { writeBytes(sampleImageBytes(Color.RED)) }
            try {
                ProductionPlanArtworkMaterializer.bindUserImageToCel(app, basePlan, "cel-bg", validPng, "image/gif")
                fail("Expected unsupported MIME type to be rejected.")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("Unsupported image MIME type"))
            }

            try {
                ProductionPlanArtworkMaterializer.bindUserImageToCel(app, basePlan, "unknown-cel", validPng, "image/png")
                fail("Expected unknown cel ID to be rejected.")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("Unknown cel ID"))
            }
        } finally {
            tmpDir.deleteRecursively()
            File(app.filesDir, "animation-assets/imported/$planId").deleteRecursively()
        }
    }
}

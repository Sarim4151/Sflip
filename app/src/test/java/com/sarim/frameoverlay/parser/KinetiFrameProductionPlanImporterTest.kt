package com.sarim.frameoverlay.parser

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.StageDimensions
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = KinetiFrameApplication::class)
class KinetiFrameProductionPlanImporterTest {
    private fun validPlan() = AnimationProductionPlan(
        id = "native-plan-1", name = "Native plan import test", fps = 24,
        stage = AnimationStage(320, 480), totalFrames = 4,
        scenes = listOf(AnimationScenePlan("scene-1", "Portrait test scene", 0, 4)),
        shots = listOf(AnimationShotPlan("shot-1", "scene-1", 0, 4, "Single subject shot")),
        subjects = listOf(AnimationSubjectPlan(
            id = "subject-1", name = "Nori", kind = "animal", species = "cat",
            visualIdentity = "Approved grey coat, white muzzle and amber eyes.",
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
        )),
        assets = listOf(
            AnimationAssetPlan("cel-image", "original-character-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "images/cel.png"),
            AnimationAssetPlan("impact-sfx", "impact-sfx", "audio/wav", AnimationAssetOrigin.USER_CREATED, relativePath = "audio/impact.wav"),
        ),
        layers = listOf(AnimationLayerPlan("character-layer", "Character", 0, "character", "subject-1")),
        cels = listOf(AnimationCelPlan("cel-1", "character-layer", 0, 3, "subject-1", "cel-image")),
        actions = listOf(AnimationActionPlan(
            id = "blink-1", sceneId = "scene-1", shotId = "shot-1", subjectId = "subject-1",
            startFrame = 0, endFrameExclusive = 4, actionName = "blink",
            motionIntent = "A soft blink with a small head settle.", method = AnimationMethod.FRAME_BY_FRAME,
            keyPoses = listOf(AnimationKeyPosePlan(0, "Eyes open", artworkAssetId = "cel-image")),
        )),
        audioClips = listOf(AnimationAudioClipPlan("impact-sfx-clip", "impact-sfx", 0, 4, 1, "Sound Effect: impact")),
    )

    @Test
    fun createsPortraitNativeProjectWithRasterCelExposureAudioAndReopenVerification() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val root = Files.createTempDirectory("sflip-native-plan").toFile()
        val image = File(root, "cel.png")
        val audio = File(root, "impact.wav")
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        FileOutputStream(image).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        Pcm16WavWriter.write(audio, FloatArray(4_000) { 0.1f }, 24_000)
        val resolver = AnimationAssetResolver { asset ->
            when (asset.id) {
                "cel-image" -> image
                "impact-sfx" -> audio
                else -> error("Unexpected asset: " + asset.id)
            }
        }
        var projectId: String? = null
        try {
            val imported = KinetiFrameProductionPlanImporter.importPlan(app, validPlan(), resolver)
            projectId = imported.projectId
            val reopened = app.container.projectOpener.open(imported.projectId, null)
            val document = when (reopened) {
                is StoreResult.Value -> reopened.value
                is StoreResult.Failure -> throw AssertionError(reopened.message, reopened.cause)
            }
            assertEquals(320, document.project.stage.width)
            assertEquals(480, document.project.stage.height)
            assertEquals(24, document.project.fps)
            assertEquals(4, document.totalFrames)
            assertEquals(setOf(0, 1, 2), document.linkedCels["character-layer"]?.keys)
            assertEquals(1, document.project.audioClips.size)
            assertEquals(4, document.project.audioClips.values.single().durationFrames)
            assertEquals(1, document.project.audioClips.values.single().trackIndex)
            assertEquals("Sound Effect: impact", document.project.audioClips.values.single().label)
            assertEquals(1, imported.importedCels)
            assertEquals(2, imported.heldExposureFrames)
            assertEquals(1, imported.importedAudioClips)
            val projectDirectory = app.container.projectOpener.projectDirectory(imported.projectId)
            assertTrue(File(projectDirectory, "sflip-animation-plan.json").isFile)
            assertEquals(
                com.sarim.frameoverlay.model.AnimationCapabilityStatus.SUPPORTED,
                imported.capabilityReport.statusOf(com.sarim.frameoverlay.model.AnimationFeature.RIGGED_ACTORS),
            )
            assertEquals(
                com.sarim.frameoverlay.model.AnimationCapabilityStatus.SUPPORTED,
                imported.capabilityReport.statusOf(com.sarim.frameoverlay.model.AnimationFeature.MIXED_RIG_AND_DRAWN_SCENES),
            )
            assertEquals(
                com.sarim.frameoverlay.model.AnimationCapabilityStatus.NOT_IMPLEMENTED,
                imported.capabilityReport.statusOf(com.sarim.frameoverlay.model.AnimationFeature.SEMANTIC_VISUAL_QA),
            )
        } finally {
            projectId?.let { app.container.projectCatalog.delete(it) }
            root.deleteRecursively()
        }
    }

    @Test
    fun refusesRiggedActionsWithoutRigDefinitionBeforeCreatingANativeProject() {
        val plan = validPlan()
        val invalid = plan.copy(
            subjects = plan.subjects.map { it.copy(animationMethod = AnimationMethod.HYBRID) },
            actions = plan.actions.map { it.copy(method = AnimationMethod.RIGGED) },
        )
        try {
            KinetiFrameProductionPlanImporter.validateSupportedFeatures(invalid)
            fail("Rigged action without rig definition must fail closed.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("rigDefinitionAssetId"))
        }
    }

    @Test
    fun privateAssetResolverRejectsTraversalOutsideItsRoot() {
        val resolver = AppPrivateAnimationAssetResolver(RuntimeEnvironment.getApplication())
        val unsafe = AnimationAssetPlan("unsafe", "image", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "../outside.png")
        try {
            resolver.resolve(unsafe)
            fail("Expected path traversal to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("outside"))
        }
    }

    @Test
    fun stageFitPreservesTransparentLetterboxingWithoutDistortingTheImage() {
        val root = Files.createTempDirectory("sflip-stage-fit").toFile()
        val source = File(root, "wide.png")
        val bitmap = Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        FileOutputStream(source).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val fitted = KinetiFrameProductionPlanImporter.decodeImageToStage(source, StageDimensions(100, 100))
        try {
            assertEquals(Color.TRANSPARENT, fitted.getPixel(50, 10))
            assertEquals(Color.RED, fitted.getPixel(50, 50))
        } finally {
            fitted.recycle()
            root.deleteRecursively()
        }
    }
}

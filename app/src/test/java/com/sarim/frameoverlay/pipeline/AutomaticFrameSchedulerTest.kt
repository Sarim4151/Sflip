package com.sarim.frameoverlay.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.parser.KinetiFrameProductionPlanImporter
import com.sarim.frameoverlay.parser.ProductionPlanArtworkMaterializer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [34], application = KinetiFrameApplication::class)
class AutomaticFrameSchedulerTest {

    private fun walkCyclePlan(
        totalFrames: Int = 12,
        includeBoundAssets: Boolean = false,
    ): AnimationProductionPlan {
        val assets = if (includeBoundAssets) {
            listOf(
                AnimationAssetPlan("pose-contact", "character-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "walk/contact.png"),
                AnimationAssetPlan("pose-passing", "character-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "walk/passing.png"),
            )
        } else {
            emptyList()
        }
        return AnimationProductionPlan(
            id = "walk-cycle-1",
            name = "Character Walk Cycle",
            fps = 12,
            stage = AnimationStage(256, 256),
            totalFrames = totalFrames,
            scenes = listOf(AnimationScenePlan("scene-1", "Sidewalk Walk", 0, totalFrames)),
            shots = listOf(AnimationShotPlan("shot-1", "scene-1", 0, totalFrames, "Full body walk")),
            subjects = listOf(
                AnimationSubjectPlan(
                    id = "hero-1",
                    name = "Ren",
                    kind = "character",
                    visualIdentity = "Blue jacket, dark spiky hair, white sneakers.",
                    animationMethod = AnimationMethod.FRAME_BY_FRAME,
                ),
            ),
            assets = assets,
            layers = listOf(
                AnimationLayerPlan("layer-hero", "Ren", 0, "character", "hero-1"),
            ),
            actions = listOf(
                AnimationActionPlan(
                    id = "walk-1",
                    sceneId = "scene-1",
                    shotId = "shot-1",
                    subjectId = "hero-1",
                    startFrame = 0,
                    endFrameExclusive = totalFrames,
                    actionName = "walk",
                    motionIntent = "Confident stride with contact, passing, and coat follow-through.",
                    method = AnimationMethod.FRAME_BY_FRAME,
                    keyPoses = listOf(
                        AnimationKeyPosePlan(0, "Left foot contact pose", expression = "focused", artworkAssetId = if (includeBoundAssets) "pose-contact" else null),
                        AnimationKeyPosePlan(6, "Right foot contact pose", expression = "determined", artworkAssetId = if (includeBoundAssets) "pose-passing" else null),
                    ),
                ),
            ),
        )
    }

    private fun writePng(file: File, color: Int) {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        try {
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun schedulesKeyPosesBreakdownsInBetweensSecondaryMotionAndExposureHoldsOnTwos() {
        val result = AutomaticFrameScheduler.schedule(
            plan = walkCyclePlan(totalFrames = 12),
            cadence = TimingCadence.TWOS,
            includeSecondaryMotion = true,
        )
        val byFrame = result.slots.associateBy { it.frameIndex }

        assertEquals(ScheduledFrameRole.KEY_POSE, byFrame.getValue(0).role)
        assertEquals(ScheduledFrameRole.HOLD, byFrame.getValue(1).role)
        assertEquals(0, byFrame.getValue(1).holdSourceFrame)
        assertEquals(ScheduledFrameRole.IN_BETWEEN, byFrame.getValue(2).role)
        assertEquals(ScheduledFrameRole.KEY_POSE, byFrame.getValue(6).role)
        assertEquals(ScheduledFrameRole.SECONDARY_MOTION, byFrame.getValue(8).role)
        assertEquals(ScheduledFrameRole.HOLD, byFrame.getValue(9).role)
        assertEquals(8, byFrame.getValue(9).holdSourceFrame)

        // Coalesced cels must cover 0 until 12 with zero gaps or overlaps
        assertEquals(0, result.generatedCels.first().startFrame)
        assertEquals(12, result.generatedCels.last().endFrameExclusive)
        result.generatedCels.zipWithNext().forEach { (prev, next) ->
            assertEquals(prev.endFrameExclusive, next.startFrame)
        }

        // Missing artwork must be reported explicitly, never silently fabricated
        assertFalse(result.isReadyForNativeImport)
        assertEquals(result.generatedCels.size, result.missingArtworkRequirements.size)
    }

    @Test
    fun easeInOutCadenceSchedulesDenserDrawingsNearKeysAndMidpointBreakdown() {
        val result = AutomaticFrameScheduler.schedule(
            plan = walkCyclePlan(totalFrames = 10),
            cadence = TimingCadence.EASE_IN_OUT,
            includeSecondaryMotion = false,
        )
        val byFrame = result.slots.associateBy { it.frameIndex }
        assertEquals(ScheduledFrameRole.KEY_POSE, byFrame.getValue(0).role)
        assertEquals(ScheduledFrameRole.IN_BETWEEN, byFrame.getValue(1).role)
        assertEquals(ScheduledFrameRole.BREAKDOWN, byFrame.getValue(3).role)
        assertEquals(ScheduledFrameRole.IN_BETWEEN, byFrame.getValue(5).role)
        assertEquals(ScheduledFrameRole.KEY_POSE, byFrame.getValue(6).role)
    }

    @Test
    fun scheduledCelsBindUserArtworkAndImportCleanlyIntoNativeKinetiFrameTimeline() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val tmpDir = Files.createTempDirectory("sflip-sched-native").toFile()
        var projectId: String? = null
        try {
            val scheduled = AutomaticFrameScheduler.schedule(
                plan = walkCyclePlan(totalFrames = 8),
                cadence = TimingCadence.THREES,
                includeSecondaryMotion = false,
            )
            var workingPlan = scheduled.updatedPlan
            val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.CYAN)
            scheduled.missingArtworkRequirements.forEachIndexed { idx, req ->
                val file = File(tmpDir, "cel-$idx.png")
                writePng(file, colors[idx % colors.size])
                workingPlan = ProductionPlanArtworkMaterializer.bindUserImageToCel(
                    context = app,
                    plan = workingPlan,
                    celId = req.celId,
                    sourceFile = file,
                    author = "Sarim",
                    license = "User-owned",
                )
            }
            assertTrue(ProductionPlanArtworkMaterializer.pendingArtworkBriefs(workingPlan).isEmpty())

            val imported = KinetiFrameProductionPlanImporter.importPlan(app, workingPlan)
            projectId = imported.projectId
            assertEquals(scheduled.generatedCels.size, imported.importedCels)
            assertTrue("Expected held exposure frames from THREES cadence", imported.heldExposureFrames > 0)

            val reopened = when (val open = app.container.projectOpener.open(imported.projectId, null)) {
                is StoreResult.Value -> open.value
                is StoreResult.Failure -> throw AssertionError(open.message, open.cause)
            }
            assertEquals(8, reopened.totalFrames)
            assertTrue("Linked exposure holds must survive native save/reopen", reopened.linkedCels["layer-hero"]?.isNotEmpty() == true)
        } finally {
            projectId?.let { app.container.projectCatalog.delete(it) }
            tmpDir.deleteRecursively()
            File(app.filesDir, "animation-assets/imported/walk-cycle-1").deleteRecursively()
        }
    }

    @Test
    fun longFormPlanExceeding1000FramesSplitsSafelyAtSceneBoundariesAndEnforcesImporterCap() {
        val longPlan = AnimationProductionPlan(
            id = "long-film-1",
            name = "Two-Scene Short",
            fps = 24,
            stage = AnimationStage(640, 360),
            totalFrames = 1_600,
            scenes = listOf(
                AnimationScenePlan("scene-1", "Opening", 0, 800),
                AnimationScenePlan("scene-2", "Climax", 800, 1_600),
            ),
            subjects = listOf(
                AnimationSubjectPlan("s1", "Mina", "character", visualIdentity = "Red scarf", animationMethod = AnimationMethod.FRAME_BY_FRAME),
            ),
            layers = listOf(AnimationLayerPlan("l1", "Character", 0, "character", "s1")),
        )

        // Direct import of >1000 frames must fail closed before creating any project
        try {
            KinetiFrameProductionPlanImporter.validateSupportedFeatures(longPlan)
            fail("Expected >1000 frame plan to be rejected before single-project import.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("1000") || expected.message.orEmpty().contains("1,000"))
        }

        val segments = AutomaticFrameScheduler.planTimelineSegments(longPlan)
        assertEquals(2, segments.size)
        assertEquals(0, segments[0].startFrame)
        assertEquals(800, segments[0].endFrameExclusive)
        assertEquals(800, segments[1].startFrame)
        assertEquals(1_600, segments[1].endFrameExclusive)

        val seg1Plan = AutomaticFrameScheduler.extractSegmentPlan(longPlan, segments[0])
        val seg2Plan = AutomaticFrameScheduler.extractSegmentPlan(longPlan, segments[1])
        assertEquals(800, seg1Plan.totalFrames)
        assertEquals(800, seg2Plan.totalFrames)
        assertEquals("scene-1", seg1Plan.scenes.single().id)
        assertEquals("scene-2", seg2Plan.scenes.single().id)
        assertEquals(0, seg2Plan.scenes.single().startFrame)
        assertEquals(800, seg2Plan.scenes.single().endFrameExclusive)
    }
}

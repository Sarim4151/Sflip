package com.sarim.frameoverlay

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.sarim.frameoverlay.brush.RasterBrushPresets
import com.sarim.frameoverlay.brush.RasterDabBrushEngine
import com.sarim.frameoverlay.brush.RasterStrokeInput
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.pipeline.AutomaticFrameScheduler
import com.sarim.frameoverlay.pipeline.NativeAnimationPipelineRunner
import com.sarim.frameoverlay.pipeline.SceneCheckpointStore
import com.sarim.frameoverlay.pipeline.TimingCadence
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KinetiFrameApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeRasterPadBindingTest {

    @Test
    fun paintedRasterPadCelsBindWithSha256AndPassFullNativePipelineAndQa() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val planId = "pad-e2e-1"
        val basePlan = AnimationProductionPlan(
            id = planId,
            name = "Hand-Painted Cel Pipeline",
            fps = 12,
            stage = AnimationStage(128, 128),
            totalFrames = 4,
            scenes = listOf(AnimationScenePlan("scene-1", "Sketch Test", 0, 4)),
            subjects = listOf(
                AnimationSubjectPlan("sub-1", "Kiri", "character", visualIdentity = "Dark blue ink linework", animationMethod = AnimationMethod.FRAME_BY_FRAME),
            ),
            layers = listOf(AnimationLayerPlan("layer-1", "Kiri", 0, "character", "sub-1")),
            actions = listOf(
                AnimationActionPlan(
                    id = "wave-1",
                    sceneId = "scene-1",
                    subjectId = "sub-1",
                    startFrame = 0,
                    endFrameExclusive = 4,
                    actionName = "wave",
                    motionIntent = "Simple hand wave",
                    method = AnimationMethod.FRAME_BY_FRAME,
                    keyPoses = listOf(
                        AnimationKeyPosePlan(0, "Hand raised"),
                        AnimationKeyPosePlan(2, "Hand tilted"),
                    ),
                ),
            ),
        )

        val engine = RasterDabBrushEngine()
        val checkpoints = SceneCheckpointStore(app)
        var projectId: String? = null
        try {
            val scheduled = AutomaticFrameScheduler.schedule(basePlan, cadence = TimingCadence.TWOS, includeSecondaryMotion = false)
            assertEquals(2, scheduled.missingArtworkRequirements.size)

            var workingPlan = scheduled.updatedPlan
            scheduled.missingArtworkRequirements.forEachIndexed { idx, req ->
                val canvasBitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                try {
                    engine.renderStroke(
                        canvasBitmap,
                        RasterStrokeInput(
                            points = listOf(
                                TouchPoint(20f + idx * 10f, 30f, pressure = 0.85f, timestamp = 1_000L),
                                TouchPoint(90f + idx * 10f, 90f, pressure = 0.9f, timestamp = 1_040L),
                            ),
                            isStylus = true,
                            color = Color.rgb(30, 50, 120),
                            preset = RasterBrushPresets.GRAPHITE_PENCIL,
                            seed = 10L + idx,
                        ),
                    )
                    workingPlan = NativeRasterCelSaver.saveCanvasBitmapToCel(
                        context = app,
                        plan = workingPlan,
                        celId = req.celId,
                        bitmap = canvasBitmap,
                    )
                } finally {
                    canvasBitmap.recycle()
                }
            }

            assertTrue(workingPlan.assets.all { it.origin == AnimationAssetOrigin.IMPORTED && it.sha256?.length == 64 })
            val result = NativeAnimationPipelineRunner.run(app, workingPlan, scope = this, cadence = TimingCadence.TWOS)
            assertFalse(result.blockedByMissingArtwork)
            assertNotNull(result.importResult)
            assertNotNull(result.continuityReport)
            projectId = result.importResult!!.projectId
            assertTrue(result.continuityReport!!.automatedTechnicalChecksPassed)
            assertTrue(result.continuityReport!!.automatedVisualChecksPassed)
            assertFalse(result.continuityReport!!.manualVisualReviewCompleted)
            assertFalse(result.continuityReport!!.physicalDeviceValidationCompleted)
        } finally {
            engine.release()
            projectId?.let { app.container.projectCatalog.delete(it) }
            checkpoints.delete(planId)
            File(app.filesDir, "animation-assets/imported/$planId").deleteRecursively()
        }
    }
}

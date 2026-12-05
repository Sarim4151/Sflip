package com.sarim.frameoverlay.pipeline

import android.content.Context
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.parser.AnimationAssetResolver
import com.sarim.frameoverlay.parser.AppPrivateAnimationAssetResolver
import com.sarim.frameoverlay.parser.KinetiFrameProductionPlanImporter
import com.sarim.frameoverlay.parser.NativeAnimationImportResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Complete outcome of running Sflip's integrated native animation production pipeline. */
data class NativePipelineRunResult(
    val schedule: FrameScheduleResult,
    val importResult: NativeAnimationImportResult?,
    val continuityReport: ContinuityQualityReport?,
    val checkpointManifest: ProductionCheckpointManifest,
    val blockedByMissingArtwork: Boolean,
)

/**
 * End-to-end native animation pipeline orchestrator connecting:
 * `AnimationProductionPlan` -> [AutomaticFrameScheduler] -> [KinetiFrameProductionPlanImporter]
 * (raster cels, exposure holds, rigged actors, performances, WAV audio, save/reopen)
 * -> [NativeContinuityQualityAnalyzer] (`ProjectFrameCompositor` + `ExportTimeline`)
 * -> [SceneCheckpointStore] recovery checkpoints.
 *
 * Never generates AI images; if scheduled cels lack user-imported or studio-drawn artwork,
 * returns cleanly with `blockedByMissingArtwork = true` and explicit materialization requirements.
 */
object NativeAnimationPipelineRunner {

    suspend fun run(
        context: Context,
        plan: AnimationProductionPlan,
        scope: CoroutineScope,
        cadence: TimingCadence = TimingCadence.TWOS,
        includeSecondaryMotion: Boolean = true,
        assetResolver: AnimationAssetResolver = AppPrivateAnimationAssetResolver(context),
    ): NativePipelineRunResult = withContext(Dispatchers.IO) {
        val checkpoints = SceneCheckpointStore(context)
        val now = System.currentTimeMillis()
        val schedule = AutomaticFrameScheduler.schedule(
            plan = plan,
            cadence = cadence,
            includeSecondaryMotion = includeSecondaryMotion,
        )

        var manifest = ProductionCheckpointManifest(plan.id, emptyMap())
        schedule.updatedPlan.scenes.forEach { scene ->
            manifest = checkpoints.recordSceneStage(
                plan.id,
                SceneCheckpointRecord(
                    sceneId = scene.id,
                    segmentIndex = 0,
                    stage = ProductionPipelineStage.CEL_SCHEDULING,
                    status = if (schedule.isReadyForNativeImport) SceneCheckpointStatus.PENDING else SceneCheckpointStatus.FAILED,
                    errorMessage = if (schedule.isReadyForNativeImport) null else "Missing ${schedule.missingArtworkRequirements.size} cel artwork asset(s).",
                    updatedAtEpochMs = now,
                ),
            )
        }

        if (!schedule.isReadyForNativeImport) {
            return@withContext NativePipelineRunResult(
                schedule = schedule,
                importResult = null,
                continuityReport = null,
                checkpointManifest = manifest,
                blockedByMissingArtwork = true,
            )
        }

        val app = context.applicationContext as? KinetiFrameApplication
            ?: error("Native KinetiFrameApplication container is unavailable.")
        val importResult = KinetiFrameProductionPlanImporter.importPlan(
            context = context,
            plan = schedule.updatedPlan,
            assetResolver = assetResolver,
        )

        val sceneCutFrames = schedule.updatedPlan.scenes.drop(1).mapTo(mutableSetOf()) { it.startFrame }
        val qaReport = NativeContinuityQualityAnalyzer.analyze(
            container = app.container,
            projectId = importResult.projectId,
            scope = scope,
            sceneCutFrames = sceneCutFrames,
        )

        val finalStatus = if (qaReport.automatedTechnicalChecksPassed && qaReport.automatedVisualChecksPassed) {
            SceneCheckpointStatus.COMPLETED
        } else {
            SceneCheckpointStatus.FAILED
        }
        val qaError = qaReport.issues.firstOrNull { it.severity == ContinuityIssueSeverity.ERROR }?.message
        schedule.updatedPlan.scenes.forEach { scene ->
            manifest = checkpoints.recordSceneStage(
                plan.id,
                SceneCheckpointRecord(
                    sceneId = scene.id,
                    segmentIndex = 0,
                    stage = ProductionPipelineStage.CONTINUITY_QA,
                    status = finalStatus,
                    nativeProjectId = importResult.projectId,
                    errorMessage = qaError,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }

        NativePipelineRunResult(
            schedule = schedule,
            importResult = importResult,
            continuityReport = qaReport,
            checkpointManifest = manifest,
            blockedByMissingArtwork = false,
        )
    }
}

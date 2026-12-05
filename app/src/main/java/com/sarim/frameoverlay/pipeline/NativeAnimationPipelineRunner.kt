package com.sarim.frameoverlay.pipeline

import android.content.Context
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.parser.AnimationAssetResolver
import com.sarim.frameoverlay.parser.AppPrivateAnimationAssetResolver
import com.sarim.frameoverlay.parser.KinetiFrameProductionPlanImporter
import com.sarim.frameoverlay.parser.NativeAnimationImportResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class NativeSegmentExecutionResult(
    val segmentIndex: Int,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val importResult: NativeAnimationImportResult,
    val continuityReport: ContinuityQualityReport,
    val resumedFromCheckpoint: Boolean = false,
)

data class NativePipelineRunResult(
    val schedule: FrameScheduleResult,
    val importResult: NativeAnimationImportResult?,
    val continuityReport: ContinuityQualityReport?,
    val checkpointManifest: ProductionCheckpointManifest,
    val blockedByMissingArtwork: Boolean,
    val segmentResults: List<NativeSegmentExecutionResult> = emptyList(),
)

/**
 * End-to-end native animation pipeline orchestrator connecting:
 * `AnimationProductionPlan` -> [AutomaticFrameScheduler] -> segment-by-segment
 * [KinetiFrameProductionPlanImporter] (raster cels, exposure holds, rigged actors, performances,
 * WAV audio, save/reopen) -> [NativeContinuityQualityAnalyzer] (`ProjectFrameCompositor` +
 * `ExportTimeline`) -> [SceneCheckpointStore] per-segment recovery checkpoints.
 *
 * Supports long-form animations (> 1,000 frames) by slicing each [TimelineSegmentPlan] into a
 * local `0 until segment.frameCount` KinetiFrame project within `CelExposureIndex`'s 1,000-frame limit.
 */
object NativeAnimationPipelineRunner {

    suspend fun run(
        context: Context,
        plan: AnimationProductionPlan,
        scope: CoroutineScope,
        cadence: TimingCadence = TimingCadence.TWOS,
        includeSecondaryMotion: Boolean = true,
        assetResolver: AnimationAssetResolver = AppPrivateAnimationAssetResolver(context),
        resumeFromCheckpoints: Boolean = false,
    ): NativePipelineRunResult = withContext(Dispatchers.IO) {
        val checkpoints = SceneCheckpointStore(context)
        val now = System.currentTimeMillis()
        val schedule = AutomaticFrameScheduler.schedule(
            plan = plan,
            cadence = cadence,
            includeSecondaryMotion = includeSecondaryMotion,
        )

        var manifest = checkpoints.load(plan.id) ?: ProductionCheckpointManifest(plan.id, emptyMap())
        schedule.updatedPlan.scenes.forEach { scene ->
            val segIdx = schedule.timelineSegments.firstOrNull {
                scene.startFrame >= it.startFrame && scene.startFrame < it.endFrameExclusive
            }?.segmentIndex ?: 0
            val existing = manifest.scenes[scene.id]
            val alreadyCompleted = resumeFromCheckpoints &&
                existing != null &&
                existing.segmentIndex == segIdx &&
                existing.stage == ProductionPipelineStage.CONTINUITY_QA &&
                existing.status == SceneCheckpointStatus.COMPLETED &&
                !existing.nativeProjectId.isNullOrBlank()
            if (!alreadyCompleted) {
                manifest = checkpoints.recordSceneStage(
                    plan.id,
                    SceneCheckpointRecord(
                        sceneId = scene.id,
                        segmentIndex = segIdx,
                        stage = ProductionPipelineStage.CEL_SCHEDULING,
                        status = if (schedule.isReadyForNativeImport) SceneCheckpointStatus.PENDING else SceneCheckpointStatus.FAILED,
                        errorMessage = if (schedule.isReadyForNativeImport) null else "Missing ${schedule.missingArtworkRequirements.size} cel artwork asset(s).",
                        updatedAtEpochMs = now,
                    ),
                )
            }
        }

        if (!schedule.isReadyForNativeImport) {
            return@withContext NativePipelineRunResult(
                schedule = schedule,
                importResult = null,
                continuityReport = null,
                checkpointManifest = manifest,
                blockedByMissingArtwork = true,
                segmentResults = emptyList(),
            )
        }

        val app = context.applicationContext as? KinetiFrameApplication
            ?: error("Native KinetiFrameApplication container is unavailable.")

        val segments = schedule.timelineSegments.ifEmpty {
            listOf(
                TimelineSegmentPlan(
                    segmentIndex = 0,
                    startFrame = 0,
                    endFrameExclusive = schedule.updatedPlan.totalFrames,
                    frameCount = schedule.updatedPlan.totalFrames,
                    celCount = schedule.updatedPlan.cels.size,
                    estimatedSingleFrameBytes = 0L,
                ),
            )
        }

        val segmentResults = mutableListOf<NativeSegmentExecutionResult>()
        segments.forEach { segment ->
            val segmentPlan = if (segments.size == 1 && segment.startFrame == 0 && segment.endFrameExclusive == schedule.updatedPlan.totalFrames) {
                schedule.updatedPlan
            } else {
                slicePlanForSegment(schedule.updatedPlan, segment)
            }
            val segmentScenes = schedule.updatedPlan.scenes.filter {
                it.startFrame < segment.endFrameExclusive && it.endFrameExclusive > segment.startFrame
            }

            if (resumeFromCheckpoints && segmentScenes.isNotEmpty() &&
                segmentScenes.all { sc ->
                    val prev = manifest.scenes[sc.id]
                    prev != null &&
                        prev.segmentIndex == segment.segmentIndex &&
                        prev.stage == ProductionPipelineStage.CONTINUITY_QA &&
                        prev.status == SceneCheckpointStatus.COMPLETED &&
                        !prev.nativeProjectId.isNullOrBlank()
                }
            ) {
                val existingProjectId = manifest.scenes[segmentScenes.first().id]!!.nativeProjectId!!
                val qaReport = NativeContinuityQualityAnalyzer.analyze(
                    container = app.container,
                    projectId = existingProjectId,
                    scope = scope,
                    sceneCutFrames = segmentPlan.scenes.drop(1).mapTo(mutableSetOf()) { it.startFrame },
                )
                segmentResults += NativeSegmentExecutionResult(
                    segmentIndex = segment.segmentIndex,
                    startFrame = segment.startFrame,
                    endFrameExclusive = segment.endFrameExclusive,
                    importResult = NativeAnimationImportResult(
                        projectId = existingProjectId,
                        importedCels = segmentPlan.cels.size,
                        heldExposureFrames = segmentPlan.cels.sumOf { (it.endFrameExclusive - it.startFrame - 1).coerceAtLeast(0) },
                        importedAudioClips = segmentPlan.audioClips.size,
                        capabilityReport = KinetiFrameProductionPlanImporter.capabilityReport(),
                    ),
                    continuityReport = qaReport,
                    resumedFromCheckpoint = true,
                )
                return@forEach
            }

            val importResult = KinetiFrameProductionPlanImporter.importPlan(
                context = context,
                plan = segmentPlan,
                assetResolver = assetResolver,
            )
            val sceneCutFrames = segmentPlan.scenes.drop(1).mapTo(mutableSetOf()) { it.startFrame }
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
            segmentScenes.forEach { scene ->
                manifest = checkpoints.recordSceneStage(
                    plan.id,
                    SceneCheckpointRecord(
                        sceneId = scene.id,
                        segmentIndex = segment.segmentIndex,
                        stage = ProductionPipelineStage.CONTINUITY_QA,
                        status = finalStatus,
                        nativeProjectId = importResult.projectId,
                        errorMessage = qaError,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
            }

            segmentResults += NativeSegmentExecutionResult(
                segmentIndex = segment.segmentIndex,
                startFrame = segment.startFrame,
                endFrameExclusive = segment.endFrameExclusive,
                importResult = importResult,
                continuityReport = qaReport,
                resumedFromCheckpoint = false,
            )
        }

        NativePipelineRunResult(
            schedule = schedule,
            importResult = segmentResults.firstOrNull()?.importResult,
            continuityReport = segmentResults.firstOrNull()?.continuityReport,
            checkpointManifest = manifest,
            blockedByMissingArtwork = false,
            segmentResults = segmentResults,
        )
    }

    /**
     * Slices a long-form [AnimationProductionPlan] into a self-contained native segment with local
     * frame indices `[0, segment.frameCount)` so it satisfies KinetiFrame's `CelExposureIndex` limit.
     */
    internal fun slicePlanForSegment(
        plan: AnimationProductionPlan,
        segment: TimelineSegmentPlan,
    ): AnimationProductionPlan {
        val segStart = segment.startFrame
        val segEnd = segment.endFrameExclusive
        val segLen = segment.frameCount

        val slicedScenes = plan.scenes.mapNotNull { sc ->
            val clippedStart = sc.startFrame.coerceAtLeast(segStart)
            val clippedEnd = sc.endFrameExclusive.coerceAtMost(segEnd)
            if (clippedEnd <= clippedStart) null else sc.copy(
                startFrame = clippedStart - segStart,
                endFrameExclusive = clippedEnd - segStart,
            )
        }
        val sceneIds = slicedScenes.mapTo(mutableSetOf()) { it.id }

        val slicedShots = plan.shots.mapNotNull { sh ->
            if (sh.sceneId !in sceneIds) return@mapNotNull null
            val clippedStart = sh.startFrame.coerceAtLeast(segStart)
            val clippedEnd = sh.endFrameExclusive.coerceAtMost(segEnd)
            if (clippedEnd <= clippedStart) null else sh.copy(
                startFrame = clippedStart - segStart,
                endFrameExclusive = clippedEnd - segStart,
            )
        }
        val shotIds = slicedShots.mapTo(mutableSetOf()) { it.id }

        val slicedCels = plan.cels.mapNotNull { cel ->
            val clippedStart = cel.startFrame.coerceAtLeast(segStart)
            val clippedEnd = cel.endFrameExclusive.coerceAtMost(segEnd)
            if (clippedEnd <= clippedStart) null else cel.copy(
                startFrame = clippedStart - segStart,
                endFrameExclusive = clippedEnd - segStart,
            )
        }

        val slicedActions = plan.actions.mapNotNull { act ->
            if (act.sceneId !in sceneIds) return@mapNotNull null
            val clippedStart = act.startFrame.coerceAtLeast(segStart)
            val clippedEnd = act.endFrameExclusive.coerceAtMost(segEnd)
            if (clippedEnd <= clippedStart) null else act.copy(
                shotId = act.shotId?.takeIf { it in shotIds },
                startFrame = clippedStart - segStart,
                endFrameExclusive = clippedEnd - segStart,
                keyPoses = act.keyPoses.mapNotNull { kp ->
                    if (kp.frameIndex !in clippedStart until clippedEnd) null
                    else kp.copy(frameIndex = kp.frameIndex - segStart)
                },
            )
        }

        val slicedAudio = plan.audioClips.mapNotNull { clip ->
            if (clip.startFrame !in segStart until segEnd) null
            else clip.copy(startFrame = clip.startFrame - segStart)
        }

        val sliced = plan.copy(
            id = "${plan.id}-seg-${segment.segmentIndex}",
            name = "${plan.name} (Segment ${segment.segmentIndex + 1})",
            totalFrames = segLen,
            scenes = slicedScenes,
            shots = slicedShots,
            cels = slicedCels,
            actions = slicedActions,
            audioClips = slicedAudio,
        )
        AnimationProductionPlanValidator.requireValid(sliced)
        return sliced
    }
}

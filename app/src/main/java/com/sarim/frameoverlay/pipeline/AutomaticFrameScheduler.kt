package com.sarim.frameoverlay.pipeline

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import kotlin.math.min

/** Animation role of an individual scheduled frame slot on an editable raster layer. */
enum class ScheduledFrameRole {
    KEY_POSE,
    BREAKDOWN,
    IN_BETWEEN,
    HOLD,
    SECONDARY_MOTION,
}

/** Exposure cadence governing how often new drawings are scheduled between key poses. */
enum class TimingCadence {
    ONES,
    TWOS,
    THREES,
    EASE_IN_OUT,
}

/** Per-frame scheduling decision emitted by [AutomaticFrameScheduler]. */
data class ScheduledFrameSlot(
    val frameIndex: Int,
    val layerId: String,
    val actionId: String,
    val subjectId: String,
    val role: ScheduledFrameRole,
    val holdSourceFrame: Int? = null,
    val artworkAssetId: String? = null,
    val artworkBrief: String? = null,
    val expression: String? = null,
    val poseDescription: String,
    val requiresNewDrawing: Boolean,
)

/** Explicit materialization requirement for a scheduled drawing that has no bound raster asset yet. */
data class MissingArtworkRequirement(
    val celId: String,
    val layerId: String,
    val frameIndex: Int,
    val subjectId: String,
    val role: ScheduledFrameRole,
    val brief: String,
)

/**
 * Safe native project segment fitting within KinetiFrame's verified `CelExposureIndex` 1,000-frame
 * ceiling and CMF Phone 1's 6 GB RAM envelope.
 */
data class TimelineSegmentPlan(
    val segmentIndex: Int,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val frameCount: Int,
    val celCount: Int,
    val estimatedSingleFrameBytes: Long,
)

/** Complete output of [AutomaticFrameScheduler.schedule]. */
data class FrameScheduleResult(
    val slots: List<ScheduledFrameSlot>,
    val generatedCels: List<AnimationCelPlan>,
    val missingArtworkRequirements: List<MissingArtworkRequirement>,
    val timelineSegments: List<TimelineSegmentPlan>,
    val updatedPlan: AnimationProductionPlan,
) {
    val isReadyForNativeImport: Boolean get() = missingArtworkRequirements.isEmpty()
}

/**
 * Converts action and key-pose plans into an editable frame-by-frame timeline schedule:
 * - Preserves key poses (`KEY_POSE`) and their bound raster artwork/expressions.
 * - Schedules midpoint `BREAKDOWN`s, cadence-driven `IN_BETWEEN`s, trailing `SECONDARY_MOTION`
 *   settle frames, and `HOLD` exposures coalesced into half-open [AnimationCelPlan] ranges.
 * - Never invents or generates missing artwork; every unmaterialized drawing is surfaced in
 *   [FrameScheduleResult.missingArtworkRequirements].
 * - Slices long-form plans (> 1,000 frames) into memory-bounded segments matching KinetiFrame's
 *   verified `CelExposureIndex` limit (`1..1000` frames per native project).
 */
object AutomaticFrameScheduler {
    /** Matches KinetiFrame `CelExposureIndex.validate(links, totalFrames)` (`1..1000`). */
    const val NATIVE_CEL_EXPOSURE_MAX_FRAMES = 1_000

    fun schedule(
        plan: AnimationProductionPlan,
        cadence: TimingCadence = TimingCadence.TWOS,
        includeSecondaryMotion: Boolean = true,
    ): FrameScheduleResult {
        AnimationProductionPlanValidator.requireValid(plan)

        val layersBySubject = plan.layers
            .filter { !it.subjectId.isNullOrBlank() }
            .groupBy { it.subjectId!! }
            .mapValues { (_, list) -> list.minBy { it.order } }
        val existingCelIds = plan.cels.mapTo(mutableSetOf()) { it.id }

        val allSlots = mutableListOf<ScheduledFrameSlot>()
        val newlyGeneratedCels = mutableListOf<AnimationCelPlan>()
        val missingRequirements = mutableListOf<MissingArtworkRequirement>()

        val fbfActions = plan.actions
            .filter { it.method == AnimationMethod.FRAME_BY_FRAME || it.method == AnimationMethod.HYBRID }
            .sortedWith(compareBy({ it.startFrame }, { it.id }))

        fbfActions.forEach { action ->
            val targetLayer = layersBySubject[action.subjectId]
                ?: throw IllegalArgumentException(
                    "Frame-by-frame/hybrid action '${action.id}' references subject '${action.subjectId}' which has no assigned raster layer.",
                )

            // Skip scheduling if explicit cels already cover this layer inside the action range.
            val hasExplicitCoverage = plan.cels.any { cel ->
                cel.layerId == targetLayer.id &&
                    cel.startFrame < action.endFrameExclusive &&
                    cel.endFrameExclusive > action.startFrame
            }
            if (hasExplicitCoverage) return@forEach

            val actionSlots = buildActionSlots(
                action = action,
                layerId = targetLayer.id,
                cadence = cadence,
                includeSecondaryMotion = includeSecondaryMotion,
            )
            allSlots += actionSlots

            val cels = coalesceSlotsIntoCels(action, targetLayer.id, actionSlots, existingCelIds)
            newlyGeneratedCels += cels
            cels.forEach { cel ->
                if (cel.assetId.isNullOrBlank()) {
                    val slot = actionSlots.first { it.frameIndex == cel.startFrame }
                    missingRequirements += MissingArtworkRequirement(
                        celId = cel.id,
                        layerId = cel.layerId,
                        frameIndex = cel.startFrame,
                        subjectId = action.subjectId,
                        role = slot.role,
                        brief = cel.artworkBrief ?: slot.poseDescription,
                    )
                }
            }
        }

        val updatedPlan = plan.copy(
            cels = (plan.cels + newlyGeneratedCels).sortedWith(compareBy({ it.layerId }, { it.startFrame })),
        )
        AnimationProductionPlanValidator.requireValid(updatedPlan)

        val segments = planTimelineSegments(updatedPlan)
        return FrameScheduleResult(
            slots = allSlots,
            generatedCels = newlyGeneratedCels,
            missingArtworkRequirements = missingRequirements,
            timelineSegments = segments,
            updatedPlan = updatedPlan,
        )
    }

    /**
     * Partitions [plan] into contiguous native-compatible segments (`<= maxFramesPerSegment`),
     * preferring scene boundaries when possible so actions stay intact.
     */
    fun planTimelineSegments(
        plan: AnimationProductionPlan,
        maxFramesPerSegment: Int = NATIVE_CEL_EXPOSURE_MAX_FRAMES,
    ): List<TimelineSegmentPlan> {
        require(maxFramesPerSegment in 1..NATIVE_CEL_EXPOSURE_MAX_FRAMES) {
            "Segment length must be between 1 and $NATIVE_CEL_EXPOSURE_MAX_FRAMES frames."
        }
        val singleFrameBytes = plan.stage.widthPx.toLong() * plan.stage.heightPx.toLong() * 4L *
            plan.layers.size.coerceAtLeast(1)
        if (plan.totalFrames <= maxFramesPerSegment) {
            return listOf(
                TimelineSegmentPlan(
                    segmentIndex = 0,
                    startFrame = 0,
                    endFrameExclusive = plan.totalFrames,
                    frameCount = plan.totalFrames,
                    celCount = plan.cels.size,
                    estimatedSingleFrameBytes = singleFrameBytes,
                ),
            )
        }

        val sceneBoundaries = plan.scenes.map { it.endFrameExclusive }.filter { it in 1 until plan.totalFrames }.sorted()
        val segments = mutableListOf<TimelineSegmentPlan>()
        var cursor = 0
        var segIdx = 0
        while (cursor < plan.totalFrames) {
            val hardEnd = min(plan.totalFrames, cursor + maxFramesPerSegment)
            val end = if (hardEnd == plan.totalFrames) {
                hardEnd
            } else {
                sceneBoundaries.lastOrNull { it in (cursor + 1)..hardEnd } ?: hardEnd
            }
            val celCount = plan.cels.count { it.startFrame < end && it.endFrameExclusive > cursor }
            segments += TimelineSegmentPlan(
                segmentIndex = segIdx++,
                startFrame = cursor,
                endFrameExclusive = end,
                frameCount = end - cursor,
                celCount = celCount,
                estimatedSingleFrameBytes = singleFrameBytes,
            )
            cursor = end
        }
        return segments
    }

    /**
     * Extracts a standalone, re-indexed `[0, segment.frameCount)` [AnimationProductionPlan]
     * ready for native KinetiFrame import without exceeding `CelExposureIndex`'s 1,000-frame cap.
     */
    fun extractSegmentPlan(plan: AnimationProductionPlan, segment: TimelineSegmentPlan): AnimationProductionPlan {
        val start = segment.startFrame
        val end = segment.endFrameExclusive
        require(start >= 0 && end > start && end <= plan.totalFrames) { "Invalid segment range [$start, $end)." }
        val duration = end - start

        val clippedScenes = plan.scenes.mapNotNull { scene ->
            val s = maxOf(scene.startFrame, start)
            val e = minOf(scene.endFrameExclusive, end)
            if (e <= s) null else scene.copy(startFrame = s - start, endFrameExclusive = e - start)
        }
        val validSceneIds = clippedScenes.mapTo(mutableSetOf()) { it.id }

        val clippedShots = plan.shots.mapNotNull { shot ->
            if (shot.sceneId !in validSceneIds) return@mapNotNull null
            val s = maxOf(shot.startFrame, start)
            val e = minOf(shot.endFrameExclusive, end)
            if (e <= s) null else shot.copy(startFrame = s - start, endFrameExclusive = e - start)
        }
        val validShotIds = clippedShots.mapTo(mutableSetOf()) { it.id }

        val clippedCels = plan.cels.mapNotNull { cel ->
            val s = maxOf(cel.startFrame, start)
            val e = minOf(cel.endFrameExclusive, end)
            if (e <= s) null else cel.copy(startFrame = s - start, endFrameExclusive = e - start)
        }
        val clippedActions = plan.actions.mapNotNull { action ->
            if (action.sceneId !in validSceneIds) return@mapNotNull null
            val s = maxOf(action.startFrame, start)
            val e = minOf(action.endFrameExclusive, end)
            if (e <= s) return@mapNotNull null
            action.copy(
                startFrame = s - start,
                endFrameExclusive = e - start,
                shotId = action.shotId?.takeIf { it in validShotIds },
                keyPoses = action.keyPoses
                    .filter { it.frameIndex in s until e }
                    .map { it.copy(frameIndex = it.frameIndex - start) },
            )
        }
        val clippedAudio = plan.audioClips.mapNotNull { clip ->
            val s = maxOf(clip.startFrame, start)
            val e = minOf(clip.endFrameExclusive, end)
            if (e <= s) null else clip.copy(startFrame = s - start, endFrameExclusive = e - start)
        }

        return plan.copy(
            id = "${plan.id}-seg-${segment.segmentIndex + 1}",
            name = "${plan.name} (Part ${segment.segmentIndex + 1})",
            totalFrames = duration,
            scenes = clippedScenes,
            shots = clippedShots,
            cels = clippedCels,
            actions = clippedActions,
            audioClips = clippedAudio,
        ).also(AnimationProductionPlanValidator::requireValid)
    }

    private fun buildActionSlots(
        action: AnimationActionPlan,
        layerId: String,
        cadence: TimingCadence,
        includeSecondaryMotion: Boolean,
    ): List<ScheduledFrameSlot> {
        val orderedKeys = action.keyPoses.sortedBy { it.frameIndex }
        val keysByFrame = orderedKeys.associateBy { it.frameIndex }

        if (orderedKeys.isEmpty()) {
            // Even without explicit key poses, schedule an opening key drawing + hold across the action.
            return (action.startFrame until action.endFrameExclusive).map { frame ->
                val isFirst = frame == action.startFrame
                ScheduledFrameSlot(
                    frameIndex = frame,
                    layerId = layerId,
                    actionId = action.id,
                    subjectId = action.subjectId,
                    role = if (isFirst) ScheduledFrameRole.KEY_POSE else ScheduledFrameRole.HOLD,
                    holdSourceFrame = if (isFirst) null else action.startFrame,
                    artworkAssetId = null,
                    artworkBrief = if (isFirst) "${action.actionName}: ${action.motionIntent}" else null,
                    expression = null,
                    poseDescription = action.motionIntent,
                    requiresNewDrawing = isFirst,
                )
            }
        }

        val plannedDrawFrames = linkedMapOf<Int, Pair<ScheduledFrameRole, String>>()
        orderedKeys.forEach { key ->
            plannedDrawFrames[key.frameIndex] = ScheduledFrameRole.KEY_POSE to key.description
        }

        // Schedule breakdowns & in-betweens between each adjacent pair of key poses.
        orderedKeys.zipWithNext().forEach { (startKey, endKey) ->
            val gap = endKey.frameIndex - startKey.frameIndex
            if (gap <= 1) return@forEach
            val activeOffsets = activeBetweenOffsets(gap, cadence)
            val midpoint = startKey.frameIndex + gap / 2
            activeOffsets.forEach { offset ->
                val frame = startKey.frameIndex + offset
                if (frame !in plannedDrawFrames) {
                    val isBreakdown = gap >= 4 && frame == midpoint
                    val role = if (isBreakdown) ScheduledFrameRole.BREAKDOWN else ScheduledFrameRole.IN_BETWEEN
                    val brief = if (isBreakdown) {
                        "Breakdown pose between '${startKey.description}' and '${endKey.description}' (${action.motionIntent})"
                    } else {
                        "In-between frame $frame transitioning from '${startKey.description}' to '${endKey.description}'"
                    }
                    plannedDrawFrames[frame] = role to brief
                }
            }
        }

        // Schedule a follow-through / secondary-motion settle drawing after the final key pose if room exists.
        if (includeSecondaryMotion) {
            val lastKey = orderedKeys.last()
            val settleFrame = lastKey.frameIndex + 2
            if (settleFrame < action.endFrameExclusive && settleFrame !in plannedDrawFrames) {
                plannedDrawFrames[settleFrame] = ScheduledFrameRole.SECONDARY_MOTION to
                    "Secondary-motion settle / follow-through after '${lastKey.description}'"
            }
        }

        // Ensure the action's opening frame always has an explicit drawing if the first key starts later.
        if (action.startFrame !in plannedDrawFrames) {
            val firstKey = orderedKeys.first()
            plannedDrawFrames[action.startFrame] = ScheduledFrameRole.KEY_POSE to
                "Anticipation / lead-in before '${firstKey.description}'"
        }

        val slots = mutableListOf<ScheduledFrameSlot>()
        var lastDrawnFrame = action.startFrame
        var lastDescription = plannedDrawFrames.getValue(action.startFrame).second
        var lastExpression: String? = keysByFrame[action.startFrame]?.expression

        for (frame in action.startFrame until action.endFrameExclusive) {
            val keyPose = keysByFrame[frame]
            val planned = plannedDrawFrames[frame]
            if (planned != null) {
                lastDrawnFrame = frame
                lastDescription = planned.second
                if (keyPose?.expression != null) lastExpression = keyPose.expression
                val assetId = keyPose?.artworkAssetId
                slots += ScheduledFrameSlot(
                    frameIndex = frame,
                    layerId = layerId,
                    actionId = action.id,
                    subjectId = action.subjectId,
                    role = planned.first,
                    holdSourceFrame = null,
                    artworkAssetId = assetId,
                    artworkBrief = if (assetId == null) planned.second else null,
                    expression = keyPose?.expression ?: lastExpression,
                    poseDescription = planned.second,
                    requiresNewDrawing = true,
                )
            } else {
                slots += ScheduledFrameSlot(
                    frameIndex = frame,
                    layerId = layerId,
                    actionId = action.id,
                    subjectId = action.subjectId,
                    role = ScheduledFrameRole.HOLD,
                    holdSourceFrame = lastDrawnFrame,
                    artworkAssetId = null,
                    artworkBrief = null,
                    expression = lastExpression,
                    poseDescription = lastDescription,
                    requiresNewDrawing = false,
                )
            }
        }
        return slots
    }

    private fun activeBetweenOffsets(gap: Int, cadence: TimingCadence): List<Int> {
        if (gap <= 1) return emptyList()
        return when (cadence) {
            TimingCadence.ONES -> (1 until gap).toList()
            TimingCadence.TWOS -> (2 until gap step 2).toList()
            TimingCadence.THREES -> (3 until gap step 3).toList()
            TimingCadence.EASE_IN_OUT -> buildList {
                // Denser on ones near start/end keys, wider on twos/threes through the middle.
                add(1)
                if (gap >= 4) add(gap / 2)
                if (gap >= 3 && gap - 1 != 1 && gap - 1 != gap / 2) add(gap - 1)
            }.distinct().sorted()
        }
    }

    private fun coalesceSlotsIntoCels(
        action: AnimationActionPlan,
        layerId: String,
        slots: List<ScheduledFrameSlot>,
        usedCelIds: MutableSet<String>,
    ): List<AnimationCelPlan> {
        if (slots.isEmpty()) return emptyList()
        val cels = mutableListOf<AnimationCelPlan>()
        var idx = 0
        while (idx < slots.size) {
            val head = slots[idx]
            var endIdx = idx + 1
            while (endIdx < slots.size && slots[endIdx].role == ScheduledFrameRole.HOLD) {
                endIdx++
            }
            val startFrame = head.frameIndex
            val endFrameExclusive = slots[endIdx - 1].frameIndex + 1
            val celId = uniqueCelId("sched-${action.id}-f$startFrame", usedCelIds)
            cels += AnimationCelPlan(
                id = celId,
                layerId = layerId,
                startFrame = startFrame,
                endFrameExclusive = endFrameExclusive,
                subjectId = action.subjectId,
                assetId = head.artworkAssetId,
                artworkBrief = if (head.artworkAssetId.isNullOrBlank()) head.artworkBrief ?: head.poseDescription else null,
            )
            idx = endIdx
        }
        return cels
    }

    private fun uniqueCelId(base: String, used: MutableSet<String>): String {
        val clean = base.replace(Regex("[^A-Za-z0-9._-]"), "-").take(96)
        if (used.add(clean)) return clean
        var suffix = 2
        while (!used.add("$clean-$suffix")) suffix++
        return "$clean-$suffix"
    }
}

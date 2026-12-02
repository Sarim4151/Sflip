package com.sarim.frameoverlay.service

/** Deterministic side-effect-free scene plan; a runner must verify each postcondition. */
data class FlipaClipLayerSpec(val id: String, val name: String, val role: LayerRole, val initiallyVisible: Boolean = true, val lockedWhileDrawing: Boolean = false)
enum class LayerRole { BACKGROUND, MIDGROUND, CHARACTER, FOREGROUND, EFFECTS }
data class FlipaClipCelSpec(
    val layerId: String,
    val frameIndex: Int,
    val drawingId: String,
    val holdThroughFrame: Int = frameIndex,
    /** Explicitly duplicate an existing cel; never infer duplication from matching drawing IDs. */
    val duplicateFromFrameIndex: Int? = null
)
data class FlipaClipSceneSpec(val durationMs: Long, val fps: Int, val layers: List<FlipaClipLayerSpec>, val cels: List<FlipaClipCelSpec>)
sealed interface FlipaClipWorkflowOperation {
    data object EnterClassicForLayerSetup : FlipaClipWorkflowOperation
    data class EnsureLayer(val layer: FlipaClipLayerSpec) : FlipaClipWorkflowOperation
    data class VerifyLayerInventory(val expectedLayerIdsInStackOrder: List<String>) : FlipaClipWorkflowOperation
    data class AddTimelineFrames(val additionalFrameCount: Int) : FlipaClipWorkflowOperation
    data object EnterStudioForAnimation : FlipaClipWorkflowOperation
    data class VerifyTimelineCapacity(val requiredFrameCount: Int) : FlipaClipWorkflowOperation
    data class DrawCel(val layerId: String, val frameIndex: Int, val drawingId: String) : FlipaClipWorkflowOperation
    /** Duplicate a source cel into a destination frame; distinct from adding frames and extending exposure. */
    data class DuplicateCel(val layerId: String, val sourceFrameIndex: Int, val destinationFrameIndex: Int, val drawingId: String) : FlipaClipWorkflowOperation
    data class ExtendExposure(val layerId: String, val startFrame: Int, val endFrameInclusive: Int) : FlipaClipWorkflowOperation
    data class VerifyCelExposure(val layerId: String, val startFrame: Int, val endFrameInclusive: Int) : FlipaClipWorkflowOperation
    data class CompleteScene(val requiredFrameCount: Int) : FlipaClipWorkflowOperation
}
data class FlipaClipWorkflowPlan(val requiredFrameCount: Int, val operations: List<FlipaClipWorkflowOperation>)
sealed interface FlipaClipPlanResult {
    data class Success(val plan: FlipaClipWorkflowPlan) : FlipaClipPlanResult
    data class Invalid(val reasons: List<String>) : FlipaClipPlanResult
}
object FlipaClipHybridWorkflowPlanner {
    private fun frameCount(durationMs: Long, fps: Int): Int {
        if (durationMs <= 0L || fps !in 1..30) return 0
        // Split seconds and remainder to avoid overflowing durationMs * fps.
        val wholeSeconds = durationMs / 1000L
        val remainingMs = durationMs % 1000L
        val wholeFrames = wholeSeconds * fps.toLong()
        val partialFrames = (remainingMs * fps.toLong() + 999L) / 1000L
        return (wholeFrames + partialFrames).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun plan(scene: FlipaClipSceneSpec, existingFrameCount: Int): FlipaClipPlanResult {
        val errors = mutableListOf<String>()
        if (scene.durationMs <= 0L) errors += "Scene duration must be positive."
        if (scene.fps !in 1..30) errors += "FlipaClip FPS must be between 1 and 30."
        if (existingFrameCount < 0) errors += "Existing frame count cannot be negative."
        if (scene.layers.isEmpty()) errors += "At least one layer is required."
        val ids = scene.layers.map { it.id }
        if (ids.any(String::isBlank)) errors += "Layer IDs must not be blank."
        if (ids.distinct().size != ids.size) errors += "Layer IDs must be unique."
        if (scene.layers.any { it.name.isBlank() }) errors += "Layer names must not be blank."
        val required = frameCount(scene.durationMs, scene.fps)
        val known = ids.toSet()
        val celByLayerAndFrame = scene.cels.associateBy { it.layerId to it.frameIndex }
        if (celByLayerAndFrame.size != scene.cels.size) errors += "A layer cannot contain multiple cels at the same frame."
        scene.cels.forEachIndexed { i, cel ->
            if (cel.layerId !in known) errors += "Cel $i refers to an unknown layer."
            if (cel.drawingId.isBlank()) errors += "Cel $i has a blank drawing ID."
            if (cel.frameIndex !in 0 until required) errors += "Cel $i starts outside the scene."
            if (cel.holdThroughFrame !in cel.frameIndex until required) errors += "Cel $i has an invalid exposure end."
            cel.duplicateFromFrameIndex?.let { sourceFrame ->
                val source = celByLayerAndFrame[cel.layerId to sourceFrame]
                if (sourceFrame !in 0 until cel.frameIndex || source == null || source.drawingId != cel.drawingId) {
                    errors += "Cel $i has an invalid duplicate source."
                }
            }
        }
        // Exposure intervals on one layer must never overlap another cel on that layer.
        // FlipaClip cels are mutually exclusive timeline contents; an earlier hold cannot
        // silently cover a later drawing/duplicate operation.
        scene.cels.asSequence()
            .filter { it.layerId in known && it.frameIndex in 0 until required &&
                it.holdThroughFrame in it.frameIndex until required }
            .groupBy { it.layerId }
            .forEach { (layerId, layerCels) ->
                val ordered = layerCels.sortedBy { it.frameIndex }
                ordered.zipWithNext().forEach { (current, next) ->
                    if (current.holdThroughFrame >= next.frameIndex) {
                        errors += "Layer $layerId has overlapping cel exposures at frames ${current.frameIndex}.. ${current.holdThroughFrame} and ${next.frameIndex}."
                    }
                }
            }
        if (errors.isNotEmpty()) return FlipaClipPlanResult.Invalid(errors.distinct())

        val ops = mutableListOf<FlipaClipWorkflowOperation>()
        ops += FlipaClipWorkflowOperation.EnterClassicForLayerSetup
        scene.layers.forEach { ops += FlipaClipWorkflowOperation.EnsureLayer(it) }
        ops += FlipaClipWorkflowOperation.VerifyLayerInventory(ids)
        val missing = (required - existingFrameCount).coerceAtLeast(0)
        if (missing > 0) ops += FlipaClipWorkflowOperation.AddTimelineFrames(missing)
        ops += FlipaClipWorkflowOperation.EnterStudioForAnimation
        ops += FlipaClipWorkflowOperation.VerifyTimelineCapacity(required)
        scene.cels.sortedWith(compareBy<FlipaClipCelSpec> { it.frameIndex }.thenBy { ids.indexOf(it.layerId) }).forEach { cel ->
            val sourceFrame = cel.duplicateFromFrameIndex
            if (sourceFrame == null) {
                ops += FlipaClipWorkflowOperation.DrawCel(cel.layerId, cel.frameIndex, cel.drawingId)
            } else {
                ops += FlipaClipWorkflowOperation.DuplicateCel(cel.layerId, sourceFrame, cel.frameIndex, cel.drawingId)
            }
            if (cel.holdThroughFrame > cel.frameIndex) {
                ops += FlipaClipWorkflowOperation.ExtendExposure(cel.layerId, cel.frameIndex, cel.holdThroughFrame)
                ops += FlipaClipWorkflowOperation.VerifyCelExposure(cel.layerId, cel.frameIndex, cel.holdThroughFrame)
            }
        }
        ops += FlipaClipWorkflowOperation.CompleteScene(required)
        return FlipaClipPlanResult.Success(FlipaClipWorkflowPlan(required, ops))
    }
}

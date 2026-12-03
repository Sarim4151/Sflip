package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke

data class FlipaClipCelArtwork(
    val strokes: List<NormalizedStroke>,
    val fills: List<FillTarget> = emptyList()
)

sealed interface FlipaClipWorkflowCompileResult {
    data class Success(
        val plan: FlipaClipWorkflowPlan,
        val frames: List<AnimationFrame>,
        val warnings: List<String>
    ) : FlipaClipWorkflowCompileResult
    data class Invalid(val reasons: List<String>) : FlipaClipWorkflowCompileResult
}

/**
 * Compiles planner cels into the existing frame-by-frame runner.
 *
 * Native linked-cel duplication and exposure-edge stretching are not dispatched by
 * this runner. Their visual result is preserved by replaying the same artwork into
 * each destination frame. This is intentionally explicit in warnings: it does not
 * create a native held exposure or linked duplicate inside FlipaClip.
 */
object FlipaClipWorkflowFrameCompiler {
    const val MAX_COMPILED_FRAMES = 10_000
    const val MAX_ROUTED_LAYERS = 128

    fun compile(
        scene: FlipaClipSceneSpec,
        existingFrameCount: Int,
        artworkByDrawingId: Map<String, FlipaClipCelArtwork>
    ): FlipaClipWorkflowCompileResult {
        val planned = FlipaClipHybridWorkflowPlanner.plan(scene, existingFrameCount)
        if (planned is FlipaClipPlanResult.Invalid) return FlipaClipWorkflowCompileResult.Invalid(planned.reasons)
        val plan = (planned as FlipaClipPlanResult.Success).plan
        val errors = mutableListOf<String>()
        if (existingFrameCount != 1) errors += "The current sequential frame runner requires exactly one existing starting frame."
        if (plan.requiredFrameCount > MAX_COMPILED_FRAMES) errors += "The current workflow compiler is limited to $MAX_COMPILED_FRAMES frames per run."
        if (scene.cels.isEmpty()) errors += "A workflow scene must contain at least one drawable cel."
        if (scene.layers.size > MAX_ROUTED_LAYERS) errors += "The live FlipaClip layer router supports at most $MAX_ROUTED_LAYERS layers per scene."
        val layerIndexById = scene.layers.mapIndexed { index, layer -> layer.id to (index + 1) }.toMap()
        scene.cels.forEachIndexed { index, cel ->
            val artwork = artworkByDrawingId[cel.drawingId]
            if (artwork == null) errors += "Cel $index has no stroke/fill artwork payload for drawing ID '${cel.drawingId}'."
            else if (artwork.strokes.isEmpty() && artwork.fills.isEmpty()) errors += "Cel $index has an empty artwork payload."
            if (cel.layerId !in layerIndexById) errors += "Cel $index cannot be mapped to an ordered FlipaClip layer."
        }
        if (errors.isNotEmpty()) return FlipaClipWorkflowCompileResult.Invalid(errors.distinct())

        val strokesByFrame = Array(plan.requiredFrameCount) { mutableListOf<NormalizedStroke>() }
        val fillsByFrame = Array(plan.requiredFrameCount) { mutableListOf<FillTarget>() }
        val warnings = mutableListOf(
            "Layer IDs map to stack positions only; FlipaClip layer names, visibility, and lock settings are not changed.",
            "Timeline expansion is performed incrementally by the live frame runner, not by a separate Classic-mode frame-expansion operation."
        )
        scene.cels.forEach { cel ->
            val layerIndex = layerIndexById.getValue(cel.layerId)
            val artwork = artworkByDrawingId.getValue(cel.drawingId)
            // Planner validation guarantees this interval is within the scene and does not
            // overlap another cel on the same layer. Replaying preserves the visible result.
            for (frameIndex in cel.frameIndex..cel.holdThroughFrame) {
                strokesByFrame[frameIndex] += artwork.strokes.map { it.copy(layerIndex = layerIndex) }
                fillsByFrame[frameIndex] += artwork.fills.map { it.copy(layerIndex = layerIndex) }
            }
            if (cel.duplicateFromFrameIndex != null || cel.holdThroughFrame > cel.frameIndex) {
                warnings += "Cel '${cel.drawingId}' on layer '${cel.layerId}' is replayed frame-by-frame; native cel duplication/exposure stretching is not performed."
            }
        }
        val frames = (0 until plan.requiredFrameCount).map { frameIndex ->
            AnimationFrame(
                sceneIndex = 0,
                sceneTitle = "Scene 1",
                foregroundStrokes = strokesByFrame[frameIndex],
                foregroundFills = fillsByFrame[frameIndex]
            )
        }
        return FlipaClipWorkflowCompileResult.Success(plan, frames, warnings.distinct())
    }
}

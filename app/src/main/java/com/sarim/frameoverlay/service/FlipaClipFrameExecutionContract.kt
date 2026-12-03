package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.FlipaClipTool

enum class FlipaClipFrameActionType {
    STROKE,
    ERASER_STROKE,
    SMUDGE_STROKE,
    BLUR_STROKE,
    LASSO_SELECTION,
    BUCKET_FILL
}

enum class FlipaClipFrameActionOutcome {
    PENDING,
    DISPATCH_ACCEPTED,
    GESTURE_COMPLETED,
    BLOCKED,
    DISPATCH_REJECTED,
    GESTURE_CANCELLED,
    SKIPPED
}

enum class FlipaClipPostDrawVisualVerificationState {
    NOT_RUN,
    NOT_IMPLEMENTED,
    VERIFIED,
    FAILED,
    UNAVAILABLE
}

/** One action's expected target; project indices are zero-based, FlipaClip frame labels one-based. */
data class FlipaClipFrameExecutionContract(
    val projectFrameIndex: Int,
    val expectedFrameNumber: Int,
    val expectedLayerIndex: Int,
    val drawingId: String,
    val actionType: FlipaClipFrameActionType
) {
    init {
        require(projectFrameIndex >= 0)
        require(expectedFrameNumber == projectFrameIndex + 1)
        require(expectedLayerIndex in 1..128)
        require(drawingId.isNotBlank())
    }
}

data class FlipaClipFrameExecutionResult(
    val contract: FlipaClipFrameExecutionContract,
    val actionOutcome: FlipaClipFrameActionOutcome,
    val postDrawVisualVerificationState: FlipaClipPostDrawVisualVerificationState,
    val detail: String? = null
)

object FlipaClipFrameExecutionContractFactory {
    fun forStroke(
        projectFrameIndex: Int,
        layerIndex: Int,
        strokeIndex: Int,
        scope: String = "layer",
        tool: FlipaClipTool = FlipaClipTool.BRUSH
    ): FlipaClipFrameExecutionContract {
        val actionType = when (tool) {
            FlipaClipTool.BRUSH -> FlipaClipFrameActionType.STROKE
            FlipaClipTool.ERASER -> FlipaClipFrameActionType.ERASER_STROKE
            FlipaClipTool.SMUDGE -> FlipaClipFrameActionType.SMUDGE_STROKE
            FlipaClipTool.BLUR -> FlipaClipFrameActionType.BLUR_STROKE
            FlipaClipTool.LASSO -> FlipaClipFrameActionType.LASSO_SELECTION
            else -> throw IllegalArgumentException("Unsupported FlipaClip path drawing tool: $tool")
        }
        val strokeKind = if (tool == FlipaClipTool.BRUSH) "stroke" else "stroke-${tool.name.lowercase()}"
        return create(projectFrameIndex, layerIndex, scope, strokeKind, strokeIndex, actionType)
    }

    fun forFill(projectFrameIndex: Int, layerIndex: Int, fillIndex: Int, scope: String = "layer") =
        create(projectFrameIndex, layerIndex, scope, "fill", fillIndex, FlipaClipFrameActionType.BUCKET_FILL)

    private fun create(
        projectFrameIndex: Int,
        layerIndex: Int,
        scope: String,
        kind: String,
        ordinal: Int,
        actionType: FlipaClipFrameActionType
    ): FlipaClipFrameExecutionContract {
        require(projectFrameIndex >= 0 && ordinal >= 0 && scope.isNotBlank())
        val frameNumber = projectFrameIndex + 1
        val id = "frame-" + frameNumber + "-layer-" + layerIndex + "-" + scope + "-" + kind + "-" + (ordinal + 1)
        return FlipaClipFrameExecutionContract(
            projectFrameIndex = projectFrameIndex,
            expectedFrameNumber = frameNumber,
            expectedLayerIndex = layerIndex,
            drawingId = id,
            actionType = actionType
        )
    }
}

/** Fail-closed proof that a fresh snapshot exposes exactly the intended frame and layer. */
object FlipaClipFrameExecutionTargetVerifier {
    fun failureReason(
        contract: FlipaClipFrameExecutionContract,
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): String? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)) {
            return "A fresh FlipaClip accessibility snapshot is unavailable."
        }
        val selectedFrame = FlipaClipTimelineStateMatcher.selectedFrameIndex(snapshot, nowEpochMs)
            ?: return "The selected FlipaClip frame is not uniquely exposed."
        if (selectedFrame != contract.expectedFrameNumber) {
            return "Expected frame " + contract.expectedFrameNumber + " but found frame " + selectedFrame + "."
        }
        if (!FlipaClipLayerRowMatcher.hasOnlySelectedLayer(snapshot, contract.expectedLayerIndex, nowEpochMs)) {
            return "Expected only FlipaClip layer " + contract.expectedLayerIndex + " to be selected."
        }
        val requiredTool = when (contract.actionType) {
            FlipaClipFrameActionType.STROKE -> FlipaClipControlRole.BRUSH
            FlipaClipFrameActionType.ERASER_STROKE -> FlipaClipControlRole.ERASER
            FlipaClipFrameActionType.SMUDGE_STROKE -> FlipaClipControlRole.SMUDGE
            FlipaClipFrameActionType.BLUR_STROKE -> FlipaClipControlRole.BLUR
            FlipaClipFrameActionType.LASSO_SELECTION -> FlipaClipControlRole.LASSO
            FlipaClipFrameActionType.BUCKET_FILL -> FlipaClipControlRole.FILL
        }
        if (!FlipaClipToolSelectionMatcher.isSelected(snapshot, requiredTool, "Studio", nowEpochMs)) {
            return "Expected the " + requiredTool.name.lowercase() +
                " tool to be selected immediately before the canvas action."
        }
        return null
    }
}

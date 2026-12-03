package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.FlipaClipTool

/**
 * Verifies both the automation's cached intent and FlipaClip's live selected toolbar state.
 * A canvas mutation is never authorized by the cached tool alone.
 */
object FlipaClipDrawingToolGuard {
    fun failureReason(
        tool: FlipaClipTool,
        activeTool: FlipaClipTool?,
        editorMode: String?,
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): String? {
        val role = when (tool) {
            FlipaClipTool.BRUSH -> FlipaClipControlRole.BRUSH
            FlipaClipTool.ERASER -> FlipaClipControlRole.ERASER
            FlipaClipTool.BUCKET -> FlipaClipControlRole.FILL
            FlipaClipTool.SMUDGE -> FlipaClipControlRole.SMUDGE
            FlipaClipTool.BLUR -> FlipaClipControlRole.BLUR
            FlipaClipTool.LASSO -> FlipaClipControlRole.LASSO
            else -> return "Unsupported drawing tool verification request."
        }
        if (activeTool != tool) {
            return "Cached tool state does not match the requested canvas operation."
        }
        if (editorMode != "Studio") {
            return "FlipaClip Studio mode could not be verified immediately before the canvas operation."
        }
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)) {
            return "A fresh FlipaClip accessibility snapshot was unavailable immediately before the canvas operation."
        }
        return if (FlipaClipToolSelectionMatcher.isSelected(snapshot, role, "Studio", nowEpochMs)) null
        else "The live FlipaClip toolbar does not confirm that the requested tool is selected."
    }
}

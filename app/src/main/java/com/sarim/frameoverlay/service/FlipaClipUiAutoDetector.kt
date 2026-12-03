package com.sarim.frameoverlay.service

import android.graphics.PointF
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.sarim.frameoverlay.model.FlipaClipUiTargets

/**
 * Automatically inspects FlipaClip's live UI hierarchy via AccessibilityNodeInfo
 * to detect exact coordinates of Brush, Eraser, Bucket, Color, Size, Copy, Paste,
 * Undo, Layer, and '+' Next Frame buttons—falling back to calibrated defaults
 * if a button is custom-drawn without accessibility labels.
 */
object FlipaClipUiAutoDetector {

    fun detectAndMerge(
        roots: List<AccessibilityNodeInfo>,
        fallback: FlipaClipUiTargets
    ): Pair<FlipaClipUiTargets, Int> {
        if (roots.isEmpty()) return fallback to 0

        var targets = fallback
        var detectedCount = 0

        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            try {
                val label = buildString {
                node.text?.let { append(it.toString()).append(" ") }
                node.contentDescription?.let { append(it.toString()).append(" ") }
                node.viewIdResourceName?.let { append(it).append(" ") }
            }.lowercase().trim()

            if (label.isNotEmpty() && node.isVisibleToUser) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.width() in 20..420 && rect.height() in 20..300) {
                    val center = PointF(rect.exactCenterX(), rect.exactCenterY())
                    when {
                        label.contains("copy") -> { targets = targets.copy(copyButton = center); detectedCount++ }
                        label.contains("paste") -> { targets = targets.copy(pasteButton = center); detectedCount++ }
                        label.contains("undo") -> { targets = targets.copy(undoButton = center); detectedCount++ }
                        label.contains("layer") -> { targets = targets.copy(layerButton = center); detectedCount++ }
                        label.contains("brush") && center.y < fallback.canvasRect.top -> {
                            targets = targets.copy(brushTool = center); detectedCount++
                        }
                        label.contains("eraser") -> { targets = targets.copy(eraserTool = center); detectedCount++ }
                        label.contains("fill") || label.contains("bucket") -> {
                            targets = targets.copy(bucketTool = center); detectedCount++
                        }
                        label.contains("smudge") -> { targets = targets.copy(smudgeTool = center); detectedCount++ }
                        label.contains("blur") -> { targets = targets.copy(blurTool = center); detectedCount++ }
                        label.contains("color") && center.x > fallback.canvasRect.right * 0.75f -> {
                            // Right floating properties panel Color button
                            targets = targets.copy(brushColorBtn = center, bucketColorBtn = center)
                            detectedCount++
                        }
                        label.contains("size") && center.x > fallback.canvasRect.right * 0.75f -> {
                            targets = targets.copy(brushSizeBtn = center); detectedCount++
                        }
                        label.contains("add frame") || label.contains("new frame") ||
                            label.contains("next frame") || label == "+" || label.contains("add_frame") -> {
                            targets = targets.copy(nextFramePlus = center); detectedCount++
                        }
                    }
                }
            }

                for (i in 0 until node.childCount) {
                    visit(node.getChild(i))
                }
            } finally {
                node.recycle()
            }
        }

        roots.forEach { root ->
            if (root.packageName?.toString() == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE) {
                try {
                    visit(root)
                } catch (_: RuntimeException) {
                    // Ignore detached hierarchy nodes; visit() recycles its current node.
                }
            } else {
                root.recycle()
            }
        }
        return targets to detectedCount
    }
}

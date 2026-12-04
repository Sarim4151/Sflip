package com.sarim.frameoverlay.service

import android.graphics.PointF
import android.graphics.RectF
import com.sarim.frameoverlay.model.FlipaClipUiTargets

/**
 * Resolves drawing geometry from one fresh screenshot-derived visual profile.
 * Canvas and common drawing tools are mapped from screenshot pixels to display
 * pixels; missing or ambiguous evidence never falls back to guessed screen ratios.
 */
object FlipaClipVisualTargetResolver {
    fun resolve(
        profile: FlipaClipVisualUiProfile?,
        bitmapWidth: Int,
        bitmapHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
        fallback: FlipaClipUiTargets
    ): FlipaClipUiTargets? {
        if (profile == null || !profile.toolbarDetected ||
            bitmapWidth <= 0 || bitmapHeight <= 0 ||
            displayWidth <= 0 || displayHeight <= 0
        ) return null

        val canvas = FlipaClipCanvasBoundsMatcher.toDisplayRect(
            profile.canvasBounds, bitmapWidth, bitmapHeight, displayWidth, displayHeight
        ) ?: return null
        val brush = uniqueControl(profile, "brush") ?: return null
        val fill = uniqueControl(profile, "fill") ?: return null
        val eraser = uniqueControl(profile, "eraser")

        fun mapPoint(control: FlipaClipVisualControlDetection): PointF {
            val sx = displayWidth.toFloat() / bitmapWidth
            val sy = displayHeight.toFloat() / bitmapHeight
            return PointF(control.bounds.centerX * sx, control.bounds.centerY * sy)
        }

        return fallback.copy(
            canvasRect = RectF(canvas.left, canvas.top, canvas.right, canvas.bottom),
            brushTool = mapPoint(brush),
            bucketTool = mapPoint(fill),
            eraserTool = eraser?.let(::mapPoint) ?: fallback.eraserTool
        )
    }

    private fun uniqueControl(
        profile: FlipaClipVisualUiProfile,
        id: String
    ): FlipaClipVisualControlDetection? {
        val matches = profile.controls.filter { it.id == id && it.category == "TOOL" && it.confidence >= 0.52f }
        return matches.singleOrNull()
    }
}

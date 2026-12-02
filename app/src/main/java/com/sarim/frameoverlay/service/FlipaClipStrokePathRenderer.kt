package com.sarim.frameoverlay.service

import android.graphics.Path
import android.graphics.RectF

/** Converts normalized cubic geometry into a canvas-bounded Android gesture path. */
object FlipaClipStrokePathRenderer {
    fun toPath(geometry: FlipaClipStrokeGeometry, canvasRect: RectF): Path {
        val path = Path()
        val first = geometry.startPoint ?: return path
        path.moveTo(x(first, canvasRect), y(first, canvasRect))
        geometry.segments.forEach { segment ->
            path.cubicTo(
                x(segment.control1, canvasRect),
                y(segment.control1, canvasRect),
                x(segment.control2, canvasRect),
                y(segment.control2, canvasRect),
                x(segment.end, canvasRect),
                y(segment.end, canvasRect)
            )
        }
        geometry.sealPoint?.let { path.lineTo(x(it, canvasRect), y(it, canvasRect)) }
        return path
    }

    private fun x(point: FlipaClipStrokePoint, bounds: RectF) = bounds.left + point.x * bounds.width()
    private fun y(point: FlipaClipStrokePoint, bounds: RectF) = bounds.top + point.y * bounds.height()
}

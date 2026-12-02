package com.sarim.frameoverlay.service

import android.graphics.PointF
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class BrushStrokeColorizationResult(
    val strokes: List<NormalizedStroke>,
    val unmatchedFills: List<FillTarget>
)

/** Turns enclosed fill seeds into real brush gestures; never guesses an unbounded region. */
object FlipaClipBrushStrokeColorizer {
    fun colorize(
        contours: List<NormalizedStroke>,
        fills: List<FillTarget>,
        preferredSpacing: Float = 0.018f,
        maxStrokesPerFill: Int = 180
    ): BrushStrokeColorizationResult {
        require(preferredSpacing.isFinite() && preferredSpacing > 0f)
        require(maxStrokesPerFill > 0)
        val painted = mutableListOf<NormalizedStroke>()
        val unmatched = mutableListOf<FillTarget>()
        fills.forEach { fill ->
            val polygon = contours.mapNotNull { stroke ->
                if (stroke.layer != fill.layer || stroke.layerIndex != fill.layerIndex) return@mapNotNull null
                val points = stroke.points
                if (points.size < 4) return@mapNotNull null
                val first = points.first()
                val last = points.last()
                val isClosed = abs(first.x - last.x) <= 0.025f && abs(first.y - last.y) <= 0.025f
                if (!isClosed) return@mapNotNull null
                val candidate = points.dropLast(1)
                if (candidate.size < 3 || !contains(candidate, fill.point)) return@mapNotNull null
                val area = abs(signedArea(candidate))
                if (area <= 0.00001f) return@mapNotNull null
                candidate to area
            }.minByOrNull { it.second }?.first
            if (polygon == null) unmatched += fill
            else painted += scanlineBrushStrokes(polygon, fill, preferredSpacing, maxStrokesPerFill)
        }
        return BrushStrokeColorizationResult(painted, unmatched)
    }

    private fun scanlineBrushStrokes(
        polygon: List<PointF>,
        fill: FillTarget,
        preferredSpacing: Float,
        maxStrokes: Int
    ): List<NormalizedStroke> {
        val minY = polygon.minOf { it.y }
        val maxY = polygon.maxOf { it.y }
        val height = maxY - minY
        if (height <= 0.002f) return emptyList()
        val spacing = min(preferredSpacing, max(height / 5f, 0.0025f))
        val result = mutableListOf<NormalizedStroke>()
        var y = minY + spacing * 0.5f
        var row = 0
        while (y < maxY && result.size < maxStrokes) {
            val intersections = mutableListOf<Float>()
            polygon.indices.forEach { index ->
                val a = polygon[index]
                val b = polygon[(index + 1) % polygon.size]
                if ((a.y <= y && b.y > y) || (b.y <= y && a.y > y)) {
                    intersections += a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y)
                }
            }
            intersections.sort()
            var index = 0
            while (index + 1 < intersections.size && result.size < maxStrokes) {
                val left = intersections[index]
                val right = intersections[index + 1]
                val inset = min(spacing * 0.22f, (right - left) * 0.18f)
                val startX = left + inset
                val endX = right - inset
                if (endX - startX >= 0.006f) {
                    // A tiny alternating offset keeps adjacent passes from reading as one rigid vector fill.
                    val offset = if (row % 2 == 0) 0f else spacing * 0.035f
                    val strokeY = (y + offset).coerceIn(minY + 0.001f, maxY - 0.001f)
                    result += NormalizedStroke(
                        points = listOf(PointF(startX, strokeY), PointF(endX, strokeY)),
                        durationMs = 170L,
                        layer = fill.layer,
                        colorRole = fill.colorRole,
                        layerIndex = fill.layerIndex
                    )
                }
                index += 2
            }
            y += spacing
            row++
        }
        return result
    }

    /** Standard even/odd ray cast with explicit edge indices. */
    private fun contains(polygon: List<PointF>, point: PointF): Boolean {
        var inside = false
        for (index in polygon.indices) {
            val a = polygon[index]
            val b = polygon[(index + 1) % polygon.size]
            if ((a.y > point.y) != (b.y > point.y)) {
                val intersectionX = a.x.toDouble() +
                    (point.y - a.y).toDouble() * (b.x - a.x).toDouble() /
                    (b.y - a.y).toDouble()
                if (point.x.toDouble() < intersectionX) inside = !inside
            }
        }
        return inside
    }

    private fun signedArea(points: List<PointF>): Float {
        var area = 0f
        points.indices.forEach { index ->
            val a = points[index]
            val b = points[(index + 1) % points.size]
            area += a.x * b.y - b.x * a.y
        }
        return area * 0.5f
    }

}

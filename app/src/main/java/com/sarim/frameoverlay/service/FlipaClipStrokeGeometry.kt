package com.sarim.frameoverlay.service

import kotlin.math.hypot
import kotlin.math.roundToLong

data class FlipaClipStrokePoint(val x: Float, val y: Float)

data class FlipaClipCubicSegment(
    val start: FlipaClipStrokePoint,
    val control1: FlipaClipStrokePoint,
    val control2: FlipaClipStrokePoint,
    val end: FlipaClipStrokePoint
) {
    fun pointAt(t: Float): FlipaClipStrokePoint {
        val u = 1f - t
        val u2 = u * u
        val t2 = t * t
        val x = u2 * u * start.x +
            3f * u2 * t * control1.x +
            3f * u * t2 * control2.x +
            t2 * t * end.x
        val y = u2 * u * start.y +
            3f * u2 * t * control1.y +
            3f * u * t2 * control2.y +
            t2 * t * end.y
        return FlipaClipStrokePoint(x, y)
    }
}

data class FlipaClipStrokeGeometry(
    val segments: List<FlipaClipCubicSegment>,
    val isClosed: Boolean,
    val sealPoint: FlipaClipStrokePoint?
) {
    val startPoint: FlipaClipStrokePoint?
        get() = segments.firstOrNull()?.start

    val endPoint: FlipaClipStrokePoint?
        get() = segments.lastOrNull()?.end

    fun approximateLength(
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        samplesPerSegment: Int = 12
    ): Float {
        if (segments.isEmpty()) return 0f
        val width = canvasWidthPx.coerceAtLeast(1f)
        val height = canvasHeightPx.coerceAtLeast(1f)
        val samples = samplesPerSegment.coerceAtLeast(1)
        fun toPixels(point: FlipaClipStrokePoint) =
            FlipaClipStrokePoint(point.x * width, point.y * height)
        var previous = toPixels(segments.first().start)
        var length = 0f
        segments.forEach { segment ->
            for (sample in 1..samples) {
                val current = toPixels(segment.pointAt(sample.toFloat() / samples))
                length += distance(previous, current)
                previous = current
            }
        }
        sealPoint?.let { length += distance(previous, toPixels(it)) }
        return length
    }
}

object FlipaClipStrokeGeometryBuilder {
    private const val DUPLICATE_EPSILON = 0.0001f

    fun build(
        input: List<FlipaClipStrokePoint>,
        closedContourTolerance: Float = 0.02f
    ): FlipaClipStrokeGeometry {
        if (input.size < 2) return FlipaClipStrokeGeometry(emptyList(), false, null)
        val bounded = input.map(::clampToCanvas)
        val compact = ArrayList<FlipaClipStrokePoint>(bounded.size)
        bounded.forEach { point ->
            if (compact.isEmpty() || distance(compact.last(), point) > DUPLICATE_EPSILON) {
                compact += point
            }
        }
        if (compact.size < 2) return FlipaClipStrokeGeometry(emptyList(), false, null)

        val closedCandidate = bounded.size >= 4 &&
            distance(bounded.first(), bounded.last()) < closedContourTolerance
        val closedPoints = if (closedCandidate) compact.dropLast(1) else compact
        val isClosed = closedCandidate && closedPoints.size >= 3
        val points = if (isClosed) closedPoints else compact
        if (points.size < 2) return FlipaClipStrokeGeometry(emptyList(), false, null)

        val segments = if (isClosed) buildClosedSegments(points) else buildOpenSegments(points)
        val seal = if (isClosed) interpolate(points.first(), points[1], 0.25f) else null
        return FlipaClipStrokeGeometry(segments, isClosed, seal)
    }

    private fun buildOpenSegments(points: List<FlipaClipStrokePoint>): List<FlipaClipCubicSegment> =
        (0 until points.lastIndex).map { index ->
            val p0 = points.getOrElse(index - 1) { points[index] }
            val p1 = points[index]
            val p2 = points[index + 1]
            val p3 = points.getOrElse(index + 2) { p2 }
            toCubic(p0, p1, p2, p3)
        }

    private fun buildClosedSegments(points: List<FlipaClipStrokePoint>): List<FlipaClipCubicSegment> =
        points.indices.map { index ->
            val p0 = points[(index - 1 + points.size) % points.size]
            val p1 = points[index]
            val p2 = points[(index + 1) % points.size]
            val p3 = points[(index + 2) % points.size]
            toCubic(p0, p1, p2, p3)
        }

    private fun toCubic(
        p0: FlipaClipStrokePoint,
        p1: FlipaClipStrokePoint,
        p2: FlipaClipStrokePoint,
        p3: FlipaClipStrokePoint
    ): FlipaClipCubicSegment {
        // Uniform Catmull-Rom converted to cubic Bezier; every original point remains an endpoint.
        val control1 = clampToCanvas(
            FlipaClipStrokePoint(
                p1.x + (p2.x - p0.x) / 6f,
                p1.y + (p2.y - p0.y) / 6f
            )
        )
        val control2 = clampToCanvas(
            FlipaClipStrokePoint(
                p2.x - (p3.x - p1.x) / 6f,
                p2.y - (p3.y - p1.y) / 6f
            )
        )
        return FlipaClipCubicSegment(p1, control1, control2, p2)
    }

    private fun clampToCanvas(point: FlipaClipStrokePoint) =
        FlipaClipStrokePoint(point.x.coerceIn(0f, 1f), point.y.coerceIn(0f, 1f))

    private fun interpolate(a: FlipaClipStrokePoint, b: FlipaClipStrokePoint, t: Float) =
        clampToCanvas(FlipaClipStrokePoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))

    private fun distance(a: FlipaClipStrokePoint, b: FlipaClipStrokePoint) =
        hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()
}

object FlipaClipStrokeTiming {
    private const val TARGET_SPEED_PX_PER_MS = 1.35f
    const val MIN_DURATION_MS = 220L
    const val MAX_DURATION_MS = 1_600L

    fun durationMs(
        geometry: FlipaClipStrokeGeometry,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        requestedDurationMs: Long,
        speedScale: Float
    ): Long {
        val measuredLength = geometry.approximateLength(canvasWidthPx, canvasHeightPx)
        val distanceDrivenMs = (measuredLength / TARGET_SPEED_PX_PER_MS).roundToLong()
        val requestedDrivenMs = (requestedDurationMs.coerceAtLeast(1L) * 1.45f).roundToLong()
        val scaled = maxOf(distanceDrivenMs, requestedDrivenMs) /
            speedScale.coerceIn(0.4f, 2.5f)
        return scaled.roundToLong().coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
    }
}

private fun distance(a: FlipaClipStrokePoint, b: FlipaClipStrokePoint) =
    hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()


/** Validates a closed, non-degenerate normalized polygon before sending it to Lasso. */
object FlipaClipLassoPathValidator {
    private const val EPSILON = 0.0001f
    fun isValidPolygon(points: List<FlipaClipStrokePoint>): Boolean {
        if (points.size < 3 || points.any { !it.x.isFinite() || !it.y.isFinite() }) return false
        val compact = ArrayList<FlipaClipStrokePoint>(points.size)
        points.forEach { raw ->
            val point = FlipaClipStrokePoint(raw.x.coerceIn(0f,1f), raw.y.coerceIn(0f,1f))
            if (compact.lastOrNull()?.let { distance(it,point) > EPSILON } != false) compact += point
        }
        if (compact.size > 1 && distance(compact.first(),compact.last()) <= EPSILON) compact.removeAt(compact.lastIndex)
        if (compact.distinct().size < 3) return false
        var area=0.0
        compact.indices.forEach { i -> val a=compact[i]; val b=compact[(i+1)%compact.size]; area += a.x.toDouble()*b.y-b.x.toDouble()*a.y }
        return kotlin.math.abs(area) > 0.00001
    }
    private fun distance(a: FlipaClipStrokePoint,b: FlipaClipStrokePoint) = hypot((a.x-b.x).toDouble(),(a.y-b.y).toDouble()).toFloat()
}

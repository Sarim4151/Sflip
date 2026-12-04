package com.sarim.frameoverlay.service

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class FlipaClipTransformGestureType { MOVE, RESIZE, ROTATE }

data class FlipaClipTransformGestureRequest(
    val type: FlipaClipTransformGestureType,
    val deltaXDisplayPx: Float = 0f,
    val deltaYDisplayPx: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDegrees: Float = 0f,
    /** Clockwise perimeter order: TL, top, TR, left, right, BL, bottom, BR. */
    val resizeHandleIndex: Int = -1
)

data class FlipaClipTransformGesturePlan(
    val startX: Int,
    val startY: Int,
    val endX: Int,
    val endY: Int,
    val expectedBounds: FlipaClipTransformOverlayRect
)

/**
 * Converts recognized screenshot geometry to display-space gestures. No fixed or
 * fallback coordinates are used: missing/ambiguous anchors and out-of-display paths
 * are rejected before dispatch.
 */
object FlipaClipTransformGesturePlanner {
    fun create(
        overlay: FlipaClipTransformOverlay,
        bitmapWidth: Int,
        bitmapHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
        request: FlipaClipTransformGestureRequest
    ): FlipaClipTransformGesturePlan? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || displayWidth <= 0 || displayHeight <= 0 ||
            overlay.resizeHandleCenters.size != 8
        ) return null
        val sx = displayWidth.toFloat() / bitmapWidth
        val sy = displayHeight.toFloat() / bitmapHeight
        val bounds = overlay.bounds
        if (!listOf(bounds.left, bounds.top, bounds.right, bounds.bottom).all { it.isFinite() } ||
            bounds.width < 12f || bounds.height < 12f ||
            bounds.left < 0f || bounds.top < 0f ||
            bounds.right > bitmapWidth || bounds.bottom > bitmapHeight
        ) return null

        val start: FlipaClipTransformOverlayPoint
        val end: FlipaClipTransformOverlayPoint
        val expected: FlipaClipTransformOverlayRect
        when (request.type) {
            FlipaClipTransformGestureType.MOVE -> {
                val anchor = overlay.moveAnchor ?: return null
                if (!inside(anchor, bounds) || !request.deltaXDisplayPx.isFinite() ||
                    !request.deltaYDisplayPx.isFinite() ||
                    (request.deltaXDisplayPx == 0f && request.deltaYDisplayPx == 0f)
                ) return null
                start = anchor
                end = FlipaClipTransformOverlayPoint(
                    anchor.x + request.deltaXDisplayPx / sx,
                    anchor.y + request.deltaYDisplayPx / sy
                )
                expected = bounds.copy(
                    left = bounds.left + request.deltaXDisplayPx / sx,
                    right = bounds.right + request.deltaXDisplayPx / sx,
                    top = bounds.top + request.deltaYDisplayPx / sy,
                    bottom = bounds.bottom + request.deltaYDisplayPx / sy
                )
            }
            FlipaClipTransformGestureType.RESIZE -> {
                val index = request.resizeHandleIndex
                if (index !in 0..7 || !request.scaleX.isFinite() || !request.scaleY.isFinite() ||
                    request.scaleX !in 0.2f..5f || request.scaleY !in 0.2f..5f ||
                    request.scaleX == 1f && request.scaleY == 1f
                ) return null
                start = overlay.resizeHandleCenters[index]
                val pivot = overlay.pivotCenter
                if (!inside(start, bounds) || !inside(pivot, bounds)) return null
                end = FlipaClipTransformOverlayPoint(
                    pivot.x + (start.x - pivot.x) * request.scaleX,
                    pivot.y + (start.y - pivot.y) * request.scaleY
                )
                expected = transformedBounds(bounds, pivot, request.scaleX, request.scaleY, 0f)
            }
            FlipaClipTransformGestureType.ROTATE -> {
                if (!request.rotationDegrees.isFinite() ||
                    request.rotationDegrees !in -180f..180f || request.rotationDegrees == 0f
                ) return null
                start = overlay.rotationHandleCenter
                val pivot = overlay.pivotCenter
                if (!inside(pivot, bounds) || start.x !in 0f..bitmapWidth.toFloat() ||
                    start.y !in 0f..bitmapHeight.toFloat()
                ) return null
                val radians = Math.toRadians(request.rotationDegrees.toDouble())
                val dx = start.x - pivot.x
                val dy = start.y - pivot.y
                end = FlipaClipTransformOverlayPoint(
                    pivot.x + (dx * cos(radians) - dy * sin(radians)).toFloat(),
                    pivot.y + (dx * sin(radians) + dy * cos(radians)).toFloat()
                )
                expected = transformedBounds(bounds, pivot, 1f, 1f, request.rotationDegrees)
            }
        }
        val sx0 = (start.x * sx).roundToInt()
        val sy0 = (start.y * sy).roundToInt()
        val ex = (end.x * sx).roundToInt()
        val ey = (end.y * sy).roundToInt()
        if (sx0 !in 0 until displayWidth || sy0 !in 0 until displayHeight ||
            ex !in 0 until displayWidth || ey !in 0 until displayHeight ||
            expected.left < 0f || expected.top < 0f ||
            expected.right > bitmapWidth || expected.bottom > bitmapHeight ||
            expected.width < 8f || expected.height < 8f
        ) return null
        return FlipaClipTransformGesturePlan(sx0, sy0, ex, ey, expected)
    }

    fun transition(
        plan: FlipaClipTransformGesturePlan,
        after: FlipaClipTransformOverlay,
        tolerancePx: Float = 10f
    ): Boolean {
        if (!tolerancePx.isFinite() || tolerancePx < 0f) return false
        val actual = after.bounds
        val expected = plan.expectedBounds
        val toleranceX = max(tolerancePx, expected.width * 0.07f)
        val toleranceY = max(tolerancePx, expected.height * 0.07f)
        return abs(actual.left - expected.left) <= toleranceX &&
            abs(actual.right - expected.right) <= toleranceX &&
            abs(actual.top - expected.top) <= toleranceY &&
            abs(actual.bottom - expected.bottom) <= toleranceY
    }

    private fun inside(point: FlipaClipTransformOverlayPoint, rect: FlipaClipTransformOverlayRect) =
        point.x.isFinite() && point.y.isFinite() &&
            point.x >= rect.left && point.x <= rect.right &&
            point.y >= rect.top && point.y <= rect.bottom

    private fun transformedBounds(
        rect: FlipaClipTransformOverlayRect,
        pivot: FlipaClipTransformOverlayPoint,
        scaleX: Float,
        scaleY: Float,
        degrees: Float
    ): FlipaClipTransformOverlayRect {
        val radians = Math.toRadians(degrees.toDouble())
        val points = listOf(
            FlipaClipTransformOverlayPoint(rect.left, rect.top),
            FlipaClipTransformOverlayPoint(rect.right, rect.top),
            FlipaClipTransformOverlayPoint(rect.right, rect.bottom),
            FlipaClipTransformOverlayPoint(rect.left, rect.bottom)
        ).map { point ->
            val x = (point.x - pivot.x) * scaleX
            val y = (point.y - pivot.y) * scaleY
            FlipaClipTransformOverlayPoint(
                pivot.x + (x * cos(radians) - y * sin(radians)).toFloat(),
                pivot.y + (x * sin(radians) + y * cos(radians)).toFloat()
            )
        }
        return FlipaClipTransformOverlayRect(
            points.minOf { it.x }, points.minOf { it.y },
            points.maxOf { it.x }, points.maxOf { it.y }
        )
    }
}

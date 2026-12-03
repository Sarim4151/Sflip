package com.sarim.frameoverlay.service

import android.graphics.Bitmap
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class FlipaClipTransformOverlayPoint(val x: Float, val y: Float)
data class FlipaClipTransformOverlayRect(
    val left: Float, val top: Float, val right: Float, val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Screenshot-derived evidence for FlipaClip's lasso transform overlay.
 * A pink rectangle alone can be a transient drag preview; require both floating
 * controls above/below it before a transform action may proceed.
 */
data class FlipaClipTransformOverlay(
    val bounds: FlipaClipTransformOverlayRect,
    val topMenuCenter: FlipaClipTransformOverlayPoint,
    val rotationHandleCenter: FlipaClipTransformOverlayPoint,
    val pivotCenter: FlipaClipTransformOverlayPoint,
    val resizeHandleCenters: List<FlipaClipTransformOverlayPoint>,
    val moveAnchor: FlipaClipTransformOverlayPoint?
)

object FlipaClipTransformOverlayRecognizer {
    private data class Candidate(
        val bounds: FlipaClipTransformOverlayRect,
        val topMenu: FlipaClipTransformOverlayPoint,
        val rotationHandle: FlipaClipTransformOverlayPoint,
        val score: Float
    )

    /** Convenience adapter for the private, downscaled screenshot used by the service. */
    fun recognize(bitmap: Bitmap, canvasRect: RectF): FlipaClipTransformOverlay? {
        if (bitmap.isRecycled) return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return recognize(
            pixels, bitmap.width, bitmap.height,
            FlipaClipTransformOverlayRect(canvasRect.left, canvasRect.top, canvasRect.right, canvasRect.bottom)
        )
    }

    /** Pure pixel-array entry point so the recognizer can be tested without Android graphics runtime. */
    fun recognize(
        pixels: IntArray,
        width: Int,
        height: Int,
        canvasRect: FlipaClipTransformOverlayRect
    ): FlipaClipTransformOverlay? {
        if (width < 64 || height < 64 || pixels.size != width * height ||
            !canvasRect.left.isFinite() || !canvasRect.top.isFinite() ||
            !canvasRect.right.isFinite() || !canvasRect.bottom.isFinite() ||
            canvasRect.width < 40f || canvasRect.height < 40f
        ) return null

        val left = canvasRect.left.roundToInt().coerceIn(0, width - 1)
        val right = canvasRect.right.roundToInt().coerceIn(left + 1, width)
        val top = (canvasRect.top - canvasRect.height * 0.22f).roundToInt().coerceIn(0, height - 1)
        val bottom = (canvasRect.bottom + canvasRect.height * 0.22f).roundToInt().coerceIn(top + 1, height)
        val canvasWidth = (right - left).toFloat()
        val canvasHeight = canvasRect.height

        val pink = BooleanArray(width * height)
        val xCounts = IntArray(width)
        val yCounts = IntArray(height)
        for (y in top until bottom) {
            val row = y * width
            for (x in left until right) {
                val index = row + x
                if (isSelectionPink(pixels[index])) {
                    pink[index] = true
                    xCounts[x]++
                    yCounts[y]++
                }
            }
        }

        val xCandidates = cluster(
            (left until right).filter { xCounts[it] >= max(30, (canvasHeight * 0.45f).roundToInt()) }
        )
        val yCandidates = cluster(
            (top until bottom).filter { yCounts[it] >= max(25, (canvasWidth * 0.20f).roundToInt()) }
        )
        if (xCandidates.size < 2 || yCandidates.size < 2) return null

        val candidates = mutableListOf<Candidate>()
        for (xIndex in 0 until xCandidates.lastIndex) {
            for (rightXIndex in xIndex + 1 until xCandidates.size) {
                val x1 = xCandidates[xIndex]
                val x2 = xCandidates[rightXIndex]
                val rectWidth = (x2 - x1).toFloat()
                if (rectWidth < max(48f, canvasWidth * 0.15f)) continue

                for (yIndex in 0 until yCandidates.lastIndex) {
                    for (bottomYIndex in yIndex + 1 until yCandidates.size) {
                        val y1 = yCandidates[yIndex]
                        val y2 = yCandidates[bottomYIndex]
                        val rectHeight = (y2 - y1).toFloat()
                        if (rectHeight < max(48f, canvasHeight * 0.20f)) continue
                        if (rectWidth / rectHeight !in 0.25f..2.5f) continue
                        if (x1 < left - canvasWidth * 0.15f || x2 > right + canvasWidth * 0.15f ||
                            y1 < canvasRect.top - canvasHeight * 0.20f ||
                            y2 > canvasRect.bottom + canvasHeight * 0.20f
                        ) continue

                        val coverage = listOf(
                            verticalCoverage(pink, width, x1, y1, y2),
                            verticalCoverage(pink, width, x2, y1, y2),
                            horizontalCoverage(pink, width, x1, x2, y1),
                            horizontalCoverage(pink, width, x1, x2, y2)
                        )
                        if (coverage.minOrNull()!! < 0.45f) continue

                        val centerX = (x1 + x2) / 2f
                        val topMarker = findWhiteMarker(
                            pixels, width, height, centerX, y1, -1, canvasHeight
                        ) ?: continue
                        val rotationMarker = findWhiteMarker(
                            pixels, width, height, centerX, y2, 1, canvasHeight
                        ) ?: continue
                        candidates += Candidate(
                            FlipaClipTransformOverlayRect(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat()),
                            FlipaClipTransformOverlayPoint(centerX, topMarker.first),
                            FlipaClipTransformOverlayPoint(centerX, rotationMarker.first),
                            coverage.sum() + topMarker.second + rotationMarker.second
                        )
                    }
                }
            }
        }
        if (candidates.isEmpty()) return null
        val ranked = candidates.sortedByDescending { it.score }
        if (ranked.size > 1 && ranked[0].score - ranked[1].score < 0.12f) return null
        val best = ranked.first()
        val bounds = best.bounds
        val cx = bounds.centerX
        val cy = bounds.centerY
        val handles = listOf(
            FlipaClipTransformOverlayPoint(bounds.left, bounds.top),
            FlipaClipTransformOverlayPoint(cx, bounds.top),
            FlipaClipTransformOverlayPoint(bounds.right, bounds.top),
            FlipaClipTransformOverlayPoint(bounds.left, cy),
            FlipaClipTransformOverlayPoint(bounds.right, cy),
            FlipaClipTransformOverlayPoint(bounds.left, bounds.bottom),
            FlipaClipTransformOverlayPoint(cx, bounds.bottom),
            FlipaClipTransformOverlayPoint(bounds.right, bounds.bottom)
        )
        return FlipaClipTransformOverlay(
            bounds, best.topMenu, best.rotationHandle,
            FlipaClipTransformOverlayPoint(cx, cy), handles,
            findMoveAnchor(pixels, width, height, bounds, canvasRect)
        )
    }

    private fun isSelectionPink(color: Int): Boolean {
        val red = (color shr 16) and 0xFF
        val green = (color shr 8) and 0xFF
        val blue = color and 0xFF
        return red > 170 && green in 35..160 && blue in 65..210 &&
            red > green * 1.35f && blue > green * 1.05f
    }

    private fun cluster(values: List<Int>): List<Int> {
        if (values.isEmpty()) return emptyList()
        val result = mutableListOf<Int>()
        var sum = values.first()
        var count = 1
        var previous = values.first()
        for (value in values.drop(1)) {
            if (value - previous <= 2) {
                sum += value
                count++
            } else {
                result += (sum.toFloat() / count).roundToInt()
                sum = value
                count = 1
            }
            previous = value
        }
        result += (sum.toFloat() / count).roundToInt()
        return result
    }

    private fun verticalCoverage(mask: BooleanArray, width: Int, x: Int, top: Int, bottom: Int): Float {
        var count = 0
        for (y in top..bottom) if (mask[y * width + x]) count++
        return count.toFloat() / (bottom - top + 1).coerceAtLeast(1)
    }

    private fun horizontalCoverage(mask: BooleanArray, width: Int, left: Int, right: Int, y: Int): Float {
        var count = 0
        val row = y * width
        for (x in left..right) if (mask[row + x]) count++
        return count.toFloat() / (right - left + 1).coerceAtLeast(1)
    }

    private fun findWhiteMarker(
        pixels: IntArray, width: Int, height: Int, centerX: Float,
        edgeY: Int, direction: Int, canvasHeight: Float
    ): Pair<Float, Float>? {
        val radius = min(18f, canvasHeight * 0.045f).roundToInt().coerceAtLeast(6)
        val minOffset = max(24, (canvasHeight * 0.08f).roundToInt())
        val maxOffset = max(minOffset + 12, (canvasHeight * 0.30f).roundToInt())
        val step = max(2, (canvasHeight * 0.01f).roundToInt())
        val cx = centerX.roundToInt()
        var bestScore = 0f
        val scored = mutableListOf<Pair<Int, Float>>()
        var offset = minOffset
        while (offset <= maxOffset) {
            val cy = edgeY + direction * offset
            val score = whitePatchScore(pixels, width, height, cx, cy, radius)
            scored += cy to score
            if (score > bestScore) bestScore = score
            offset += step
        }
        if (bestScore < 0.70f) return null
        val plateau = scored.filter { it.second >= bestScore - 0.025f }
        return plateau.map { it.first }.average().toFloat() to bestScore
    }

    private fun whitePatchScore(
        pixels: IntArray, width: Int, height: Int, centerX: Int, centerY: Int, radius: Int
    ): Float {
        if (centerX - radius < 0 || centerX + radius >= width ||
            centerY - radius < 0 || centerY + radius >= height
        ) return 0f
        var white = 0
        var total = 0
        for (y in centerY - radius..centerY + radius) {
            val row = y * width
            for (x in centerX - radius..centerX + radius) {
                val color = pixels[row + x]
                val red = (color shr 16) and 0xFF
                val green = (color shr 8) and 0xFF
                val blue = color and 0xFF
                if (red > 210 && green > 210 && blue > 210) white++
                total++
            }
        }
        return white.toFloat() / total.coerceAtLeast(1)
    }

    private fun findMoveAnchor(
        pixels: IntArray, width: Int, height: Int,
        bounds: FlipaClipTransformOverlayRect, canvas: FlipaClipTransformOverlayRect
    ): FlipaClipTransformOverlayPoint? {
        val patches = listOf(
            FlipaClipTransformOverlayRect(canvas.left + 4f, canvas.top + 4f, canvas.left + canvas.width * 0.12f, canvas.top + canvas.height * 0.12f),
            FlipaClipTransformOverlayRect(canvas.right - canvas.width * 0.12f, canvas.top + 4f, canvas.right - 4f, canvas.top + canvas.height * 0.12f),
            FlipaClipTransformOverlayRect(canvas.left + 4f, canvas.bottom - canvas.height * 0.12f, canvas.left + canvas.width * 0.12f, canvas.bottom - 4f),
            FlipaClipTransformOverlayRect(canvas.right - canvas.width * 0.12f, canvas.bottom - canvas.height * 0.12f, canvas.right - 4f, canvas.bottom - 4f)
        )
        val samples = mutableListOf<Int>()
        patches.forEach { patch ->
            val l = patch.left.roundToInt().coerceIn(0, width - 1)
            val r = patch.right.roundToInt().coerceIn(l + 1, width)
            val t = patch.top.roundToInt().coerceIn(0, height - 1)
            val b = patch.bottom.roundToInt().coerceIn(t + 1, height)
            for (y in t until b step 2) for (x in l until r step 2) samples += pixels[y * width + x]
        }
        if (samples.size < 40) return null
        val background = intArrayOf(channelMedian(samples, 16), channelMedian(samples, 8), channelMedian(samples, 0))
        val l = (bounds.left + 6f).roundToInt().coerceIn(0, width - 1)
        val r = (bounds.right - 6f).roundToInt().coerceIn(l + 1, width)
        val t = (bounds.top + 6f).roundToInt().coerceIn(0, height - 1)
        val b = (bounds.bottom - 6f).roundToInt().coerceIn(t + 1, height)
        var totalX = 0.0
        var totalY = 0.0
        var count = 0
        for (y in t until b step 2) {
            for (x in l until r step 2) {
                val color = pixels[y * width + x]
                val red = (color shr 16) and 0xFF
                val green = (color shr 8) and 0xFF
                val blue = color and 0xFF
                if (isSelectionPink(color) || (red > 210 && green > 210 && blue > 210)) continue
                val distance = abs(red - background[0]) + abs(green - background[1]) + abs(blue - background[2])
                if (distance >= 90) {
                    totalX += x
                    totalY += y
                    count++
                }
            }
        }
        if (count < 30) return null
        return FlipaClipTransformOverlayPoint((totalX / count).toFloat(), (totalY / count).toFloat())
    }

    private fun channelMedian(colors: List<Int>, shift: Int): Int {
        val values = colors.map { (it shr shift) and 0xFF }.sorted()
        return values[values.size / 2]
    }
}

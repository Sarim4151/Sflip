package com.sarim.frameoverlay.service

/**
 * Compares only the explicitly calibrated canvas crop from two screenshots.
 * It is intentionally strict: a frame is accepted as a duplicate only when its
 * rendered artwork is visually equivalent, not merely because the timeline changed.
 */
data class FlipaClipArtworkSimilarityResult(
    val visuallyEquivalent: Boolean,
    val sampledPixels: Int,
    val changedPixelRatio: Float,
    val meanColorDistance: Float
)

object FlipaClipArtworkSimilarityVerifier {
    fun compare(
        before: IntArray,
        after: IntArray,
        imageWidth: Int,
        imageHeight: Int,
        canvas: FlipaClipNormalizedCanvasBounds
    ): FlipaClipArtworkSimilarityResult? {
        if (imageWidth <= 0 || imageHeight <= 0 ||
            imageWidth.toLong() * imageHeight.toLong() > Int.MAX_VALUE ||
            before.size != imageWidth * imageHeight || after.size != before.size
        ) return null

        val left = (canvas.left * imageWidth).toInt().coerceIn(0, imageWidth - 1)
        val top = (canvas.top * imageHeight).toInt().coerceIn(0, imageHeight - 1)
        val right = (canvas.right * imageWidth).toInt().coerceIn(left + 1, imageWidth)
        val bottom = (canvas.bottom * imageHeight).toInt().coerceIn(top + 1, imageHeight)
        val cropWidth = right - left
        val cropHeight = bottom - top
        if (cropWidth < 16 || cropHeight < 16) return null

        var sampled = 0
        var changed = 0
        var totalDistance = 0L
        for (y in top until bottom) {
            val row = y * imageWidth
            for (x in left until right) {
                val index = row + x
                val first = before[index]
                val second = after[index]
                val distance =
                    kotlin.math.abs(((first shr 16) and 0xFF) - ((second shr 16) and 0xFF)) +
                    kotlin.math.abs(((first shr 8) and 0xFF) - ((second shr 8) and 0xFF)) +
                    kotlin.math.abs((first and 0xFF) - (second and 0xFF))
                sampled++
                totalDistance += distance
                if (distance > MAX_CHANGED_PIXEL_DISTANCE) changed++
            }
        }
        if (sampled == 0) return null
        val changedRatio = changed.toFloat() / sampled
        val meanDistance = totalDistance.toFloat() / sampled
        return FlipaClipArtworkSimilarityResult(
            visuallyEquivalent = changedRatio <= MAX_CHANGED_PIXEL_RATIO &&
                meanDistance <= MAX_MEAN_COLOR_DISTANCE,
            sampledPixels = sampled,
            changedPixelRatio = changedRatio,
            meanColorDistance = meanDistance
        )
    }

    private const val MAX_CHANGED_PIXEL_DISTANCE = 48
    private const val MAX_CHANGED_PIXEL_RATIO = 0.0015f
    private const val MAX_MEAN_COLOR_DISTANCE = 1.5f
}

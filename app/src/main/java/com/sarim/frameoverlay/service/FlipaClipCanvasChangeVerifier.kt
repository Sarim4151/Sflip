package com.sarim.frameoverlay.service

data class FlipaClipNormalizedCanvasBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f)
        require(right > left && bottom > top)
    }
}

/**
 * Detects whether a completed gesture produced a measurable pixel change inside the canvas.
 * This is intentionally a write-detection check, not an image-quality or correctness metric.
 */
object FlipaClipCanvasChangeVerifier {
    fun hasVisibleChange(
        before: IntArray,
        after: IntArray,
        imageWidth: Int,
        imageHeight: Int,
        canvas: FlipaClipNormalizedCanvasBounds,
        sampleStep: Int = 2,
        minimumChangedSamples: Int = 4
    ): Boolean {
        require(imageWidth > 0 && imageHeight > 0)
        require(before.size == imageWidth * imageHeight && after.size == before.size)
        require(sampleStep > 0 && minimumChangedSamples > 0)
        val left = (canvas.left * imageWidth).toInt().coerceIn(0, imageWidth - 1)
        val top = (canvas.top * imageHeight).toInt().coerceIn(0, imageHeight - 1)
        val right = (canvas.right * imageWidth).toInt().coerceIn(left + 1, imageWidth)
        val bottom = (canvas.bottom * imageHeight).toInt().coerceIn(top + 1, imageHeight)
        var changed = 0
        var sampled = 0
        for (y in top until bottom step sampleStep) {
            val row = y * imageWidth
            for (x in left until right step sampleStep) {
                sampled++
                val index = row + x
                if (colorDistance(before[index], after[index]) >= MIN_RGB_DISTANCE) {
                    changed++
                    if (changed >= minimumChangedSamples) return true
                }
            }
        }
        return sampled > 0 && changed >= minimumChangedSamples
    }

    private fun colorDistance(first: Int, second: Int): Int {
        val red = kotlin.math.abs(((first shr 16) and 0xFF) - ((second shr 16) and 0xFF))
        val green = kotlin.math.abs(((first shr 8) and 0xFF) - ((second shr 8) and 0xFF))
        val blue = kotlin.math.abs((first and 0xFF) - (second and 0xFF))
        return red + green + blue
    }

    private const val MIN_RGB_DISTANCE = 48
}

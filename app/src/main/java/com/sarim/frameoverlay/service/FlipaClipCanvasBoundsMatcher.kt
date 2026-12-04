package com.sarim.frameoverlay.service

/**
 * Validates screenshot-derived canvas bounds and maps them into real display pixels.
 * A bright region touching the screenshot edge is treated as app/background chrome,
 * not a canvas. Ambiguous, tiny, or implausibly shaped regions fail closed.
 */
data class FlipaClipDisplayRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

object FlipaClipCanvasBoundsMatcher {
    fun toDisplayRect(
        bounds: IntRect?,
        bitmapWidth: Int,
        bitmapHeight: Int,
        displayWidth: Int,
        displayHeight: Int
    ): FlipaClipDisplayRect? {
        if (bounds == null || bitmapWidth <= 0 || bitmapHeight <= 0 ||
            displayWidth <= 0 || displayHeight <= 0
        ) return null

        val width = bounds.width
        val height = bounds.height
        if (width <= 0 || height <= 0 ||
            bounds.left < 0 || bounds.top < 0 ||
            bounds.right > bitmapWidth || bounds.bottom > bitmapHeight
        ) return null

        val marginX = (bitmapWidth * 0.008f).coerceAtLeast(3f)
        val marginY = (bitmapHeight * 0.008f).coerceAtLeast(3f)
        if (bounds.left < marginX || bounds.top < marginY ||
            bounds.right > bitmapWidth - marginX ||
            bounds.bottom > bitmapHeight - marginY
        ) return null

        val areaFraction = width.toFloat() * height / (bitmapWidth.toFloat() * bitmapHeight)
        val aspect = width.toFloat() / height
        if (areaFraction !in 0.06f..0.88f ||
            width < bitmapWidth * 0.18f ||
            height < bitmapHeight * 0.08f ||
            aspect !in 0.20f..4.5f
        ) return null

        val sx = displayWidth.toFloat() / bitmapWidth
        val sy = displayHeight.toFloat() / bitmapHeight
        return FlipaClipDisplayRect(
            bounds.left * sx,
            bounds.top * sy,
            bounds.right * sx,
            bounds.bottom * sy
        ).takeIf { it.width >= displayWidth * 0.18f && it.height >= displayHeight * 0.08f }
    }
}

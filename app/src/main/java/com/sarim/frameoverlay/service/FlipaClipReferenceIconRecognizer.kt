package com.sarim.frameoverlay.service

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A screenshot-derived icon match. Confidence is a visual similarity heuristic, not a probability. */
data class FlipaClipVisualControlDetection(
    val id: String,
    val label: String,
    val category: String,
    val bounds: IntRect,
    val confidence: Float,
    val selected: Boolean
)

data class FlipaClipVisualUiProfile(
    val toolbarDetected: Boolean,
    val editorMode: String,
    val canvasAspectRatio: Float?,
    val canvasAspectLabel: String,
    val canvasBounds: IntRect?,
    val controls: List<FlipaClipVisualControlDetection>
)

/**
 * Read-only recognition against the user's supplied FlipaClip reference screenshots.
 *
 * The supplied captures are 1080x2400 phone screenshots. Tool glyphs are sampled from
 * the six-slot toolbar and scaled by screen width, so both tall and wide project canvases
 * remain recognisable without assuming that the phone itself rotated.
 */
object FlipaClipReferenceIconRecognizer {
    private const val REFERENCE_WIDTH = 1080f
    private const val REFERENCE_HEIGHT = 2400f
    private const val TOOLBAR_CENTER_Y = 330f
    private const val TEMPLATE_UNIT = 3f // 48px reference crop represented by a 16x16 mask.

    private data class IconTemplate(
        val id: String,
        val label: String,
        val category: String,
        val centerX: Float,
        val rows: List<String>
    )

    private val templates = listOf(
        IconTemplate("brush", "Brush", "TOOL", 267f, listOf(
            "0000000000001000","0000000000110000","0000000001100000","0000000010000000",
            "0000000100000000","0000001000000001","0000010000000010","0000111000000100",
            "0011001100001100","0010000010001000","0100000011110000","0100000011000000",
            "0100000010000000","0100000010000000","1000000100000000","1111111000000000"
        )),
        IconTemplate("eraser", "Eraser", "TOOL", 402f, listOf(
            "0000000101000000","0000001000100000","0000010000010000","0000100000001000",
            "0001000000000100","0011000000001100","0100100000011000","1000010000110000",
            "0000001001100000","0000000111000000","0000000110000000","0000001100000000",
            "0000011000000000","0000110000000000","1111111111111000","0000000000000000"
        )),
        IconTemplate("lasso", "Lasso / Select", "TOOL", 520f, listOf(
            "0000011111110000","0011100000001100","0100000000000010","1000000000000001",
            "0000000000000000","0000000000000000","0000000000000000","1000110000000000",
            "1001001000000001","0110000100000110","0001110110111000","0000000110000000",
            "0000000010000000","0000000100000000","0000001100000000","0111110000000000"
        )),
        IconTemplate("fill", "Fill bucket", "TOOL", 650f, listOf(
            "1001000010000000","0110000001000000","0110000000100000","1001000000010000",
            "0000111100001000","0000010100000100","0000100010000010","0000011100000011",
            "0000000000001100","0000000000011000","1000000000110001","0100000001100011",
            "0010000011000010","0001000110000010","0000111100000010","0000000000000000"
        )),
        IconTemplate("text", "Text tool", "TOOL", 772f, listOf(
            "0000000000000000","0011111111111100","0010000010000010","0010000010000010",
            "0000000010000000","0000000010000000","0000000010000000","0000000010000000",
            "0000000010000000","0000000010000000","0000000010000000","0000000010000000",
            "0000000110000000","0000001111100000","0000000000000000","0000000000000000"
        ))
    )

    fun recognize(bitmap: Bitmap?): FlipaClipVisualUiProfile {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return FlipaClipVisualUiProfile(false, "Unknown", null, "Canvas not detected", null, emptyList())
        }
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val screenScale = width / REFERENCE_WIDTH
        val matches = if (isReferenceScreenshot(width, height)) {
            templates.mapNotNull { template ->
                val centerX = template.centerX * screenScale
                val centerY = TOOLBAR_CENTER_Y * screenScale
                val best = bestTemplateScore(
                    pixels, width, height, template.rows, centerX, centerY,
                    TEMPLATE_UNIT * screenScale, max(1, (12f * screenScale).roundToInt())
                )
                if (best.first < 0.52f) null else {
                    val radius = max(2, (21f * screenScale).roundToInt())
                    val selected = pinkFraction(pixels, width, height, centerX, centerY, radius) >= 0.18f
                    val half = max(2, (24f * screenScale).roundToInt())
                    FlipaClipVisualControlDetection(
                        id = template.id,
                        label = template.label,
                        category = template.category,
                        bounds = IntRect(
                            (centerX - half).roundToInt(), (centerY - half).roundToInt(),
                            (centerX + half).roundToInt(), (centerY + half).roundToInt()
                        ),
                        confidence = best.first,
                        selected = selected
                    )
                }
            }
        } else emptyList()

        val canvas = findLargestBrightCanvasRegion(pixels, width, height)
        val ratio = canvas?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }
        val areaFraction = canvas?.let { it.width.toLong() * it.height / (width.toLong() * height).toFloat() } ?: 0f
        val validCanvas = canvas != null && areaFraction >= 0.06f
        val canvasRatio = if (validCanvas) ratio else null
        val canvasLabel = when {
            canvasRatio == null -> "Canvas not detected"
            canvasRatio > 1.2f -> "Wide canvas (16:9-like)"
            canvasRatio < 0.9f -> "Tall canvas (9:16-like)"
            else -> "Other canvas ratio"
        }
        val toolbarDetected = matches.size >= 4
        return FlipaClipVisualUiProfile(
            toolbarDetected = toolbarDetected,
            editorMode = "Unknown",
            canvasAspectRatio = canvasRatio,
            canvasAspectLabel = canvasLabel,
            canvasBounds = if (validCanvas) canvas else null,
            controls = if (toolbarDetected) matches else emptyList()
        )
    }

    /** Returns the best fraction of template foreground samples found as neutral bright pixels. */
    internal fun bestTemplateScore(
        pixels: IntArray,
        width: Int,
        height: Int,
        rows: List<String>,
        centerX: Float,
        centerY: Float,
        unit: Float,
        searchRadius: Int
    ): Pair<Float, Pair<Int, Int>> {
        val points = rows.flatMapIndexed { y, row ->
            row.mapIndexedNotNull { x, value -> if (value == '1') x to y else null }
        }
        if (points.isEmpty()) return 0f to (0 to 0)
        var bestScore = 0f
        var bestOffset = 0 to 0
        for (dy in -searchRadius..searchRadius) {
            for (dx in -searchRadius..searchRadius) {
                var hits = 0
                var valid = 0
                for ((x, y) in points) {
                    val px = (centerX + dx + (x - 7.5f) * unit).roundToInt()
                    val py = (centerY + dy + (y - 7.5f) * unit).roundToInt()
                    if (px !in 0 until width || py !in 0 until height) continue
                    val color = pixels[py * width + px]
                    val red = (color shr 16) and 0xff
                    val green = (color shr 8) and 0xff
                    val blue = color and 0xff
                    val low = min(red, min(green, blue))
                    val high = max(red, max(green, blue))
                    if (low >= 125 && high - low <= 75) hits++
                    valid++
                }
                val score = if (valid == 0) 0f else hits.toFloat() / valid
                if (score > bestScore) {
                    bestScore = score
                    bestOffset = dx to dy
                }
            }
        }
        return bestScore to bestOffset
    }

    private fun pinkFraction(
        pixels: IntArray, width: Int, height: Int,
        centerX: Float, centerY: Float, radius: Int
    ): Float {
        var pink = 0
        var total = 0
        for (y in (centerY.roundToInt() - radius)..(centerY.roundToInt() + radius)) {
            for (x in (centerX.roundToInt() - radius)..(centerX.roundToInt() + radius)) {
                if (x !in 0 until width || y !in 0 until height) continue
                val color = pixels[y * width + x]
                val r = (color shr 16) and 0xff
                val g = (color shr 8) and 0xff
                val b = color and 0xff
                if (r > 180 && g < 130 && b in 100..210 && r - g > 60) pink++
                total++
            }
        }
        return if (total == 0) 0f else pink.toFloat() / total
    }

    /** Finds the largest connected neutral-white region, which is the canvas in these references. */
    internal fun findLargestBrightCanvasRegion(
        pixels: IntArray, width: Int, height: Int
    ): IntRect? {
        val count = width * height
        val bright = BooleanArray(count)
        for (i in 0 until count) {
            val color = pixels[i]
            val r = (color shr 16) and 0xff
            val g = (color shr 8) and 0xff
            val b = color and 0xff
            bright[i] = min(r, min(g, b)) > 180 && max(r, max(g, b)) - min(r, min(g, b)) < 55
        }
        val visited = BooleanArray(count)
        val queue = IntArray(count)
        var bestArea = 0
        var secondBestArea = 0
        var best: IntRect? = null
        for (start in 0 until count) {
            if (!bright[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var minX = width
            var minY = height
            var maxX = 0
            var maxY = 0
            while (head < tail) {
                val current = queue[head++]
                val x = current % width
                val y = current / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height) continue
                        val next = ny * width + nx
                        if (bright[next] && !visited[next]) {
                            visited[next] = true
                            queue[tail++] = next
                        }
                    }
                }
            }
            if (tail > bestArea) {
                secondBestArea = bestArea
                bestArea = tail
                best = IntRect(minX, minY, maxX + 1, maxY + 1)
            } else if (tail > secondBestArea) {
                secondBestArea = tail
            }
        }
        if (bestArea <= 0 || secondBestArea >= bestArea * 0.70f) return null
        return best
    }

    internal fun isReferenceScreenshot(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= width) return false
        val aspect = height.toFloat() / width.toFloat()
        return kotlin.math.abs(aspect - REFERENCE_HEIGHT / REFERENCE_WIDTH) < 0.12f
    }

    internal fun canvasAspectLabel(ratio: Float?): String = when {
        ratio == null || ratio <= 0f -> "Canvas not detected"
        ratio > 1.2f -> "Wide canvas (16:9-like)"
        ratio < 0.9f -> "Tall canvas (9:16-like)"
        else -> "Other canvas ratio"
    }

    internal fun templateSampleCount(): Int = templates.sumOf { template ->
        template.rows.sumOf { row -> row.count { it == '1' } }
    }
}

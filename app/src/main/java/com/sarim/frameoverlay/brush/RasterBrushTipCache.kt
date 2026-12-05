package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bounded LRU cache of white-with-alpha `ARGB_8888` raster brush tip masks.
 *
 * Canonical tip size is 64x64 (~16 KB per entry, ~384 KB at full 24-entry capacity),
 * keeping memory negligible on 6 GB phones while providing genuine textured raster dabs
 * tinted at draw time via `PorterDuffColorFilter(color, SRC_IN)` or erased via `DST_OUT`.
 */
class RasterBrushTipCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val tipSizePx: Int = DEFAULT_TIP_SIZE_PX,
) {
    private data class TipKey(val shape: RasterBrushTipShape, val hardnessBucket: Int)

    private val cache = object : LinkedHashMap<TipKey, Bitmap>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TipKey, Bitmap>?): Boolean {
            if (size > maxEntries) {
                eldest?.value?.let { if (!it.isRecycled) it.recycle() }
                return true
            }
            return false
        }
    }

    @Synchronized
    fun getOrCreate(shape: RasterBrushTipShape, hardness: Float): Bitmap {
        val bucket = (hardness.coerceIn(0f, 1f) * 20f).roundToInt()
        val key = TipKey(shape, bucket)
        val existing = cache[key]
        if (existing != null && !existing.isRecycled) return existing
        val generated = generateTipMask(shape, bucket / 20f, tipSizePx)
        cache[key] = generated
        return generated
    }

    @Synchronized
    fun clear() {
        cache.values.forEach { if (!it.isRecycled) it.recycle() }
        cache.clear()
    }

    @Synchronized
    fun size(): Int = cache.size

    companion object {
        const val DEFAULT_MAX_ENTRIES = 24
        const val DEFAULT_TIP_SIZE_PX = 64

        internal fun generateTipMask(shape: RasterBrushTipShape, hardness: Float, sizePx: Int): Bitmap {
            val clampedHardness = hardness.coerceIn(0f, 1f)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(sizePx * sizePx)
            val half = (sizePx - 1) * 0.5f
            val invRadius = 1f / (sizePx * 0.48f)

            for (y in 0 until sizePx) {
                val ny = (y - half) * invRadius
                for (x in 0 until sizePx) {
                    val nx = (x - half) * invRadius
                    val alpha = sampleTipAlpha(shape, nx, ny, clampedHardness, x, y)
                    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    pixels[y * sizePx + x] = Color.argb(a, 255, 255, 255)
                }
            }
            bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            return bitmap
        }

        private fun sampleTipAlpha(
            shape: RasterBrushTipShape,
            nx: Float,
            ny: Float,
            hardness: Float,
            px: Int,
            py: Int,
        ): Float {
            val r = hypot(nx, ny)
            if (r >= 1f && shape != RasterBrushTipShape.INK_NIB) return 0f
            return when (shape) {
                RasterBrushTipShape.HARD_ROUND -> {
                    val edgeStart = 0.55f + hardness * 0.40f
                    1f - smoothstep(edgeStart, 1f, r)
                }

                RasterBrushTipShape.SOFT_GAUSSIAN -> {
                    val sigma = 0.34f + (1f - hardness) * 0.14f
                    val gauss = exp(-(r * r) / (2f * sigma * sigma))
                    val edgeFade = 1f - smoothstep(0.82f, 1f, r)
                    (gauss * edgeFade).coerceIn(0f, 1f)
                }

                RasterBrushTipShape.GRAPHITE_PENCIL -> {
                    val envelope = 1f - smoothstep(0.42f + hardness * 0.30f, 1f, r)
                    val fineTooth = valueNoise2D(px * 0.45f, py * 0.45f, 101)
                    val paperGrain = valueNoise2D(px * 0.18f, py * 0.18f, 211)
                    val tooth = (0.35f + fineTooth * 0.45f + paperGrain * 0.35f).coerceIn(0f, 1f)
                    val threshold = if (tooth < 0.42f) tooth * 0.35f else tooth
                    (envelope * threshold).coerceIn(0f, 1f)
                }

                RasterBrushTipShape.CHARCOAL_DRY -> {
                    val angle = atan2(ny, nx)
                    val raggedRadius = 0.88f + 0.12f * sin(angle * 5f + 0.7f) * cos(angle * 3f)
                    if (r >= raggedRadius) return 0f
                    val envelope = 1f - smoothstep(0.30f, raggedRadius, r)
                    val clump = valueNoise2D(px * 0.22f, py * 0.22f, 307)
                    val drySpeck = valueNoise2D(px * 0.65f, py * 0.65f, 409)
                    val combined = clump * 0.62f + drySpeck * 0.38f
                    val dryMask = if (combined < 0.40f) 0f else ((combined - 0.40f) / 0.60f)
                    (envelope * sqrt(dryMask)).coerceIn(0f, 1f)
                }

                RasterBrushTipShape.INK_NIB -> {
                    // Subtle elliptical nib (aspect 1.0 : 0.74) with crisp anti-aliased rim.
                    val er = hypot(nx, ny / 0.74f)
                    if (er >= 1f) return 0f
                    val edgeStart = 0.70f + hardness * 0.26f
                    1f - smoothstep(edgeStart, 1f, er)
                }

                RasterBrushTipShape.WATERCOLOR_WET -> {
                    val angle = atan2(ny, nx)
                    val organicRim = 0.90f + 0.08f * sin(angle * 4f) + 0.04f * cos(angle * 7f + 1.1f)
                    if (r >= organicRim) return 0f
                    val rimRatio = (r / organicRim).coerceIn(0f, 1f)
                    // Translucent interior wash with a slightly denser pigment-accumulating wet edge.
                    val washInterior = 0.56f + 0.10f * valueNoise2D(px * 0.16f, py * 0.16f, 521)
                    val wetRing = exp(-((rimRatio - 0.78f) * (rimRatio - 0.78f)) / (2f * 0.11f * 0.11f)) * 0.42f
                    val outerFade = 1f - smoothstep(0.86f, 1f, rimRatio)
                    ((washInterior + wetRing) * outerFade).coerceIn(0f, 1f)
                }

                RasterBrushTipShape.AIRBRUSH_GRAIN -> {
                    val gauss = exp(-(r * r) / (2f * 0.36f * 0.36f))
                    val edgeFade = 1f - smoothstep(0.80f, 1f, r)
                    val grain = 0.55f + 0.45f * valueNoise2D(px * 0.85f, py * 0.85f, 619)
                    (gauss * edgeFade * grain).coerceIn(0f, 1f)
                }
            }
        }

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val span = (edge1 - edge0).coerceAtLeast(0.0001f)
            val t = ((x - edge0) / span).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun valueNoise2D(x: Float, y: Float, seed: Int): Float {
            val xi = kotlin.math.floor(x).toInt()
            val yi = kotlin.math.floor(y).toInt()
            val xf = x - xi
            val yf = y - yi
            val u = xf * xf * (3f - 2f * xf)
            val v = yf * yf * (3f - 2f * yf)
            val n00 = hashUnit(xi, yi, seed)
            val n10 = hashUnit(xi + 1, yi, seed)
            val n01 = hashUnit(xi, yi + 1, seed)
            val n11 = hashUnit(xi + 1, yi + 1, seed)
            val nx0 = n00 + (n10 - n00) * u
            val nx1 = n01 + (n11 - n01) * u
            return nx0 + (nx1 - nx0) * v
        }

        private fun hashUnit(x: Int, y: Int, seed: Int): Float {
            var h = x * 374761393 + y * 668265263 + seed * 1442695041
            h = (h xor (h ushr 13)) * 1274126177
            h = h xor (h ushr 16)
            return (h and 0xFFFF).toFloat() / 65535f
        }
    }
}

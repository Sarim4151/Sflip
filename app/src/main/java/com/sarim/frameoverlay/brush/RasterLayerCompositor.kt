package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.min
import kotlin.math.roundToInt

/** Standard 2D animation compositing blend modes. */
enum class RasterBlendMode {
    NORMAL,
    MULTIPLY,
    SCREEN,
    OVERLAY,
    ADD,
}

/** One raster layer surface participating in a frame composite. */
data class RasterLayerSurface(
    val id: String,
    val zIndex: Int,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val blendMode: RasterBlendMode = RasterBlendMode.NORMAL,
    val alphaLock: Boolean = false,
    val clipToBelow: Boolean = false,
    val bitmap: Bitmap?,
)

/**
 * Deterministic per-pixel raster layer compositor supporting opacity, blend modes
 * (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `ADD`), and clipping masks (`clipToBelow`).
 *
 * Implements W3C Compositing & Blending Level 1 equations directly on `ARGB_8888` pixel arrays
 * so output is bit-consistent across Android versions and Robolectric tests.
 */
object RasterLayerCompositor {

    fun compose(
        width: Int,
        height: Int,
        layers: List<RasterLayerSurface>,
        backgroundColor: Int = Color.TRANSPARENT,
    ): Bitmap {
        require(width > 0 && height > 0) { "Composite dimensions must be positive." }
        val count = width * height
        val dst = IntArray(count) { backgroundColor }
        val srcBuf = IntArray(count)
        var clipMaskAlpha: IntArray? = null

        layers.sortedBy { it.zIndex }.forEach { layer ->
            if (!layer.visible || layer.opacity <= 0f) {
                if (!layer.clipToBelow) clipMaskAlpha = null
                return@forEach
            }
            val bitmap = layer.bitmap?.takeUnless(Bitmap::isRecycled)
            if (bitmap == null) {
                if (!layer.clipToBelow) clipMaskAlpha = null
                return@forEach
            }
            require(bitmap.width == width && bitmap.height == height) {
                "Layer '${layer.id}' dimensions (${bitmap.width}x${bitmap.height}) do not match composite (${width}x${height})."
            }
            bitmap.getPixels(srcBuf, 0, width, 0, 0, width, height)
            val layerOpacity = layer.opacity.coerceIn(0f, 1f)

            val activeClipMask = if (layer.clipToBelow) clipMaskAlpha else null
            if (!layer.clipToBelow) {
                clipMaskAlpha = IntArray(count) { i ->
                    (Color.alpha(srcBuf[i]) * layerOpacity).roundToInt().coerceIn(0, 255)
                }
            }
            if (layer.clipToBelow && activeClipMask == null) {
                // Clipped layer with no visible base layer below produces no pixels.
                return@forEach
            }

            for (i in 0 until count) {
                val sPx = srcBuf[i]
                val rawSa = (Color.alpha(sPx) / 255f) * layerOpacity
                val maskFactor = if (activeClipMask != null) activeClipMask[i] / 255f else 1f
                val sa = rawSa * maskFactor
                if (sa <= 0f) continue

                val sr = Color.red(sPx) / 255f
                val sg = Color.green(sPx) / 255f
                val sb = Color.blue(sPx) / 255f

                val dPx = dst[i]
                val da = Color.alpha(dPx) / 255f
                val dr = Color.red(dPx) / 255f
                val dg = Color.green(dPx) / 255f
                val db = Color.blue(dPx) / 255f

                val outA = sa + da * (1f - sa)
                if (outA <= 0f) {
                    dst[i] = Color.TRANSPARENT
                    continue
                }

                val br = blendChannel(dr, sr, layer.blendMode)
                val bg = blendChannel(dg, sg, layer.blendMode)
                val bb = blendChannel(db, sb, layer.blendMode)

                // W3C Porter-Duff source-over with separable blend function B(Cb, Cs):
                // Co * Ao = (1 - As) * Ab * Cb + (1 - Ab) * As * Cs + As * Ab * B(Cb, Cs)
                val outR = (((1f - sa) * da * dr) + ((1f - da) * sa * sr) + (sa * da * br)) / outA
                val outG = (((1f - sa) * da * dg) + ((1f - da) * sa * sg) + (sa * da * bg)) / outA
                val outB = (((1f - sa) * da * db) + ((1f - da) * sa * sb) + (sa * da * bb)) / outA

                dst[i] = Color.argb(
                    (outA.coerceIn(0f, 1f) * 255f).roundToInt(),
                    (outR.coerceIn(0f, 1f) * 255f).roundToInt(),
                    (outG.coerceIn(0f, 1f) * 255f).roundToInt(),
                    (outB.coerceIn(0f, 1f) * 255f).roundToInt(),
                )
            }
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(dst, 0, width, 0, 0, width, height)
        }
    }

    private fun blendChannel(backdrop: Float, source: Float, mode: RasterBlendMode): Float = when (mode) {
        RasterBlendMode.NORMAL -> source
        RasterBlendMode.MULTIPLY -> backdrop * source
        RasterBlendMode.SCREEN -> 1f - (1f - backdrop) * (1f - source)
        RasterBlendMode.OVERLAY -> if (backdrop <= 0.5f) {
            2f * backdrop * source
        } else {
            1f - 2f * (1f - backdrop) * (1f - source)
        }
        RasterBlendMode.ADD -> min(1f, backdrop + source)
    }
}

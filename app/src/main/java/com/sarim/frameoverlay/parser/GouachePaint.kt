package com.sarim.frameoverlay.parser

import android.graphics.Color

/**
 * Deterministic gouache surface for polygon fills: opaque base colour modulated by pigment
 * mottling, brush streaks that follow the shape (along tall shapes, across wide ones, diagonal otherwise), paper grain, top-left form light and darker pooled edges.
 * The texture is anchored to each shape's bounding box, so it travels with the shape and a held
 * shape renders identical pixels on every frame (no flicker, verifier's held-frame dedupe intact).
 */
internal object GouachePaint {
    private const val TILE = 512
    private const val MASK = TILE - 1

    /** Signed brightness offsets per texel, built once (~1 MB). */
    private val texture: FloatArray by lazy { buildTexture() }
    /** Horizontal streak field; other directions read it through a swap or shear of (x, y). */
    private val streaks: FloatArray by lazy { FloatArray(TILE * TILE) { i -> valueNoise(i and MASK, i / TILE, 128, 8, 37) * 0.022f } }

    class Span(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int, val seed: Int, val skyLike: Boolean, val stroke: Int = ACROSS)

    const val ACROSS = 0
    const val ALONG = 1
    const val DIAGONAL_DOWN = 2
    const val DIAGONAL_UP = 3

    fun span(minX: Int, maxX: Int, minY: Int, maxY: Int, color: Int, skyLike: Boolean): Span {
        val h = mix(color * 0x9E3779B1.toInt())
        val w = maxX - minX
        val ht = maxY - minY
        val stroke = when {
            skyLike || w > ht * 2 -> ACROSS
            ht > w * 1.6f -> ALONG
            (h ushr 8) and 1 == 0 -> DIAGONAL_DOWN
            else -> DIAGONAL_UP
        }
        return Span(minX, maxX, minY, maxY, h, skyLike, stroke)
    }

    internal fun streakAt(px: Int, py: Int, stroke: Int): Float {
        val x = px and MASK
        val y = py and MASK
        return when (stroke) {
            ALONG -> streaks[x * TILE + y]
            DIAGONAL_DOWN -> streaks[((y + x) and MASK) * TILE + x]
            DIAGONAL_UP -> streaks[((y - x) and MASK) * TILE + x]
            else -> streaks[y * TILE + x]
        }
    }

    /** Fills row[left..right] at pixel row [y] with painted [color]. */
    fun paintRow(row: IntArray, left: Int, right: Int, y: Int, color: Int, s: Span, grain: Float = 1f) {
        val h = (s.maxY - s.minY).coerceAtLeast(1).toFloat()
        val w = (s.maxX - s.minX).coerceAtLeast(1).toFloat()
        val v = (y - s.minY) / h
        // Sky gets lighter toward the horizon; solid forms are lit from the top.
        val rowLight = if (s.skyLike) 0.08f * (v - 0.5f) else 0.09f * (0.5f - v)
        val sy = y - s.minY + (s.seed ushr 16)
        val ty = (sy and MASK) * TILE
        val ox = s.seed and 0xFFFF
        val rim = ((right - left) * 0.08f).coerceIn(2f, 14f)
        val r0 = Color.red(color)
        val g0 = Color.green(color)
        val b0 = Color.blue(color)
        for (x in left..right) {
            val u = (x - s.minX) / w
            var f = 1f + rowLight + 0.035f * (0.5f - u) + (texture[ty + ((x - s.minX + ox) and MASK)] + streakAt(x - s.minX + ox, sy, s.stroke)) * grain
            val edge = minOf(x - left, right - x)
            if (!s.skyLike && edge < rim) f -= 0.07f * grain * (1f - edge / rim)
            row[x] = Color.rgb(
                (r0 * f).toInt().coerceIn(0, 255),
                (g0 * f).toInt().coerceIn(0, 255),
                (b0 * f).toInt().coerceIn(0, 255),
            )
        }
    }

    private fun buildTexture(): FloatArray {
        val t = FloatArray(TILE * TILE)
        for (y in 0 until TILE) for (x in 0 until TILE) {
            val mottle = valueNoise(x, y, 256, 256, 5) * 0.03f + valueNoise(x, y, 128, 128, 11) * 0.045f +
                valueNoise(x, y, 32, 32, 23) * 0.03f
            val grain = ((mix(x * 73856093 xor y * 19349663) and 0xFF) / 255f - 0.5f) * 0.025f
            t[y * TILE + x] = mottle + grain
        }
        return t
    }

    /** Tileable bilinear value noise in [-1, 1]; cell sizes must divide [TILE]. */
    private fun valueNoise(x: Int, y: Int, cellW: Int, cellH: Int, salt: Int): Float {
        val cx = TILE / cellW
        val cy = TILE / cellH
        val gx = x / cellW
        val gy = y / cellH
        val fx = smooth((x % cellW) / cellW.toFloat())
        val fy = smooth((y % cellH) / cellH.toFloat())
        fun n(i: Int, j: Int) = (mix((i % cx) * 374761393 + (j % cy) * 668265263 + salt * 1442695041) and 0xFFFF) / 32767.5f - 1f
        val top = n(gx, gy) + (n(gx + 1, gy) - n(gx, gy)) * fx
        val bottom = n(gx, gy + 1) + (n(gx + 1, gy + 1) - n(gx, gy + 1)) * fx
        return top + (bottom - top) * fy
    }

    private fun smooth(t: Float) = t * t * (3f - 2f * t)

    private fun mix(value: Int): Int {
        var h = value
        h = h xor (h ushr 16)
        h *= 0x7FEB352D
        h = h xor (h ushr 15)
        h *= -0x7B1F2F35
        return h xor (h ushr 16)
    }
}

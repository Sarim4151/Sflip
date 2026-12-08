package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import android.net.Uri
import java.io.File
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.PremadeVectorAsset
import com.sarim.frameoverlay.model.StrokeLayer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * On-device Image (PNG/JPG) to Vector Strokes converter using Sobel edge detection,
 * 8-connected contour tracing, and Douglas-Peucker polyline simplification.
 * Zero external native libraries required.
 */
object ImageToStrokesConverter {

    fun convertUriToProject(context: Context, uri: Uri, name: String = "Image Trace"): Result<AnimationProject> = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: error("Unable to decode image")
        val strokes = try {
            extractStrokesFromBitmap(raw)
        } finally {
            raw.recycle()
        }

        val stampId = name.lowercase().replace(Regex("[^a-z0-9_]"), "_").take(24).ifBlank { "image_trace" }
        AssetBank.autoSaveStamp(PremadeVectorAsset(stampId, name, strokes, emptyList()))

        val project = AnimationProject(
            name = "$name (${strokes.size} strokes)",
            fps = 24,
            frames = listOf(AnimationFrame(0, name, foregroundStrokes = strokes))
        )
        FrameLoader.setProject(project)
        project
    }

    fun extractStrokesFromFile(file: File): List<NormalizedStroke> {
        val raw = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalArgumentException("Could not decode image file: ${file.name}")
        return try {
            extractStrokesFromBitmap(raw)
        } finally {
            raw.recycle()
        }
    }

    fun extractStrokesFromBitmap(raw: Bitmap): List<NormalizedStroke> {
        val maxDim = 180
        val scale = maxDim.toFloat() / max(raw.width, raw.height).coerceAtLeast(1)
        val w = (raw.width * scale).toInt().coerceAtLeast(16)
        val h = (raw.height * scale).toInt().coerceAtLeast(16)
        val bmp = Bitmap.createScaledBitmap(raw, w, h, true)

        val pixels = IntArray(w * h)
        try {
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            if (bmp !== raw) bmp.recycle()
        }

        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            val r = (((c shr 16) and 0xFF) * a + 255 * (255 - a)) / 255
            val g = (((c shr 8) and 0xFF) * a + 255 * (255 - a)) / 255
            val b = ((c and 0xFF) * a + 255 * (255 - a)) / 255
            gray[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // Sobel edge magnitude
        val edge = BooleanArray(w * h)
        val threshold = 68f
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val gx = -gray[(y - 1) * w + (x - 1)] + gray[(y - 1) * w + (x + 1)] -
                    2f * gray[y * w + (x - 1)] + 2f * gray[y * w + (x + 1)] -
                    gray[(y + 1) * w + (x - 1)] + gray[(y + 1) * w + (x + 1)]
                val gy = -gray[(y - 1) * w + (x - 1)] - 2f * gray[(y - 1) * w + x] - gray[(y - 1) * w + (x + 1)] +
                    gray[(y + 1) * w + (x - 1)] + 2f * gray[(y + 1) * w + x] + gray[(y + 1) * w + (x + 1)]
                if (sqrt(gx * gx + gy * gy) > threshold) {
                    edge[y * w + x] = true
                }
            }
        }

        // Trace connected edge chains
        val visited = BooleanArray(w * h)
        val dx = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val dy = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
        val rawChains = mutableListOf<List<PointF>>()

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val startIdx = y * w + x
                if (!edge[startIdx] || visited[startIdx]) continue
                val chain = mutableListOf<PointF>()
                var cx = x
                var cy = y
                while (true) {
                    visited[cy * w + cx] = true
                    chain.add(PointF(cx.toFloat() / w, cy.toFloat() / h))
                    var foundNext = false
                    for (dir in 0..7) {
                        val nx = cx + dx[dir]
                        val ny = cy + dy[dir]
                        if (nx in 1 until w - 1 && ny in 1 until h - 1) {
                            val nIdx = ny * w + nx
                            if (edge[nIdx] && !visited[nIdx]) {
                                cx = nx
                                cy = ny
                                foundNext = true
                                break
                            }
                        }
                    }
                    if (!foundNext || chain.size > 140) break
                }
                if (chain.size >= 6) {
                    rawChains.add(simplify(chain, 0.008f))
                }
            }
        }

        // Keep top 45 longest strokes for clean, fast native studio drawing
        return rawChains
            .sortedByDescending { it.size }
            .take(45)
            .map { pts ->
                NormalizedStroke(
                    points = pts.map { PointF(it.x.coerceIn(0.03f, 0.97f), it.y.coerceIn(0.03f, 0.97f)) },
                    durationMs = (pts.size * 16L).coerceIn(120L, 420L),
                    layer = StrokeLayer.FOREGROUND,
                    colorRole = ColorRole.OUTLINE
                )
            }
    }

    private fun simplify(points: List<PointF>, epsilon: Float): List<PointF> {
        if (points.size <= 2) return points
        var maxDist = 0f
        var index = 0
        val start = points.first()
        val end = points.last()
        for (i in 1 until points.lastIndex) {
            val d = perpDist(points[i], start, end)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }
        return if (maxDist > epsilon) {
            val left = simplify(points.subList(0, index + 1), epsilon)
            val right = simplify(points.subList(index, points.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    private fun perpDist(p: PointF, a: PointF, b: PointF): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val denom = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (denom < 1e-6f) return hypot((p.x - a.x).toDouble(), (p.y - a.y).toDouble()).toFloat()
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / denom
    }
}

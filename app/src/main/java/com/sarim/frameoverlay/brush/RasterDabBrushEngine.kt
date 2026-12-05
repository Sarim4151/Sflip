package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.studio.drawing.PressureResponse
import com.donnclab.kinetiframe.studio.drawing.StrokeGeometry
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Deterministic native raster dab brush engine operating directly on `ARGB_8888` cel bitmaps.
 *
 * Guarantees:
 * - Uses cached bitmap alpha-mask tips ([RasterBrushTipCache]), never flat geometric stroke fallbacks.
 * - Uses real stylus pressure only when [RasterStrokeInput.isStylus] is true; never fabricates finger pressure.
 * - Uses `PorterDuff.Mode.DST_OUT` for alpha-aware soft/textured erasing.
 * - Returns tight dirty-rectangle bounds so callers only invalidate/composite touched pixels.
 */
class RasterDabBrushEngine(
    private val tipCache: RasterBrushTipCache = RasterBrushTipCache(),
) {

    /**
     * Normalizes raw [TouchPoint]s honestly:
     * - Stylus contacts keep clamped real hardware pressure.
     * - Non-stylus (finger) contacts always receive neutral `1f` pressure.
     * - Velocity is preserved when already present, or derived from real positive timestamp deltas.
     */
    fun normalizePoints(points: List<TouchPoint>, isStylus: Boolean): List<TouchPoint> {
        if (points.isEmpty()) return emptyList()
        val result = ArrayList<TouchPoint>(points.size)
        for (index in points.indices) {
            val current = points[index]
            if (!current.x.isFinite() || !current.y.isFinite()) continue
            val pressure = PressureResponse.contactPressure(current.pressure, isStylus)
            val velocity = when {
                current.velocity.isFinite() && current.velocity > 0f -> current.velocity
                result.isEmpty() -> 0f
                else -> {
                    val prev = result.last()
                    val dtMs = current.timestamp - prev.timestamp
                    if (dtMs > 0L) {
                        hypot(current.x - prev.x, current.y - prev.y) * 1000f / dtMs.toFloat()
                    } else {
                        0f
                    }
                }
            }
            result += current.copy(
                pressure = pressure,
                tilt = if (current.tilt.isFinite()) current.tilt else 0f,
                orientation = if (current.orientation.isFinite()) current.orientation else 0f,
                velocity = velocity,
            )
        }
        return result
    }

    /**
     * Computes deterministic dab placements along the Catmull-Rom interpolated stroke path.
     * Spacing is arc-length driven so dab density stays consistent across digitizer polling rates.
     */
    fun planDabs(input: RasterStrokeInput): List<RasterDabPlacement> {
        val normalized = normalizePoints(input.points, input.isStylus)
        if (normalized.isEmpty()) return emptyList()
        val preset = input.preset

        val sampled = mutableListOf<TouchPoint>()
        sampled += normalized.first()
        if (normalized.size >= 2) {
            StrokeGeometry.forEachSegment(normalized) { _, _, current ->
                sampled += current
            }
        }

        val cumulativeDistances = FloatArray(sampled.size)
        var totalLength = 0f
        for (i in 1 until sampled.size) {
            totalLength += hypot(sampled[i].x - sampled[i - 1].x, sampled[i].y - sampled[i - 1].y)
            cumulativeDistances[i] = totalLength
        }

        val dabs = mutableListOf<RasterDabPlacement>()
        var dabIndex = 0

        fun emitDab(point: TouchPoint, distanceAlong: Float, tangentX: Float, tangentY: Float) {
            val taperFactor = computeTaperFactor(distanceAlong, totalLength, preset)
            val pressureSize = lerp(1f - preset.pressureToSize, 1f, point.pressure)
            val velocityFactor = 1f - ((point.velocity / MAX_TAPER_VELOCITY_PX_PER_SEC).coerceIn(0f, 1f) * preset.velocityToTaper)
            val jitter = 1f + symmetricNoise(input.seed, dabIndex, 1) * preset.sizeJitter
            val diameter = (preset.baseSizePx * pressureSize * velocityFactor * taperFactor * jitter).coerceAtLeast(1f)

            val pressureOpacity = lerp(1f - preset.pressureToOpacity, 1f, point.pressure)
            val alphaFloat = preset.opacity * preset.flow * pressureOpacity * (0.65f + 0.35f * taperFactor)
            val dabAlpha = (alphaFloat * 255f).roundToInt().coerceIn(0, 255)
            if (dabAlpha <= 0) {
                dabIndex++
                return
            }

            val nx = -tangentY
            val ny = tangentX
            val scatter = if (preset.scatterFraction > 0f) {
                symmetricNoise(input.seed, dabIndex, 2) * diameter * preset.scatterFraction
            } else {
                0f
            }
            val rotationDegrees = Math.toDegrees(atan2(tangentY.toDouble(), tangentX.toDouble())).toFloat()

            dabs += RasterDabPlacement(
                x = point.x + nx * scatter,
                y = point.y + ny * scatter,
                diameterPx = diameter,
                dabAlpha = dabAlpha,
                rotationDegrees = rotationDegrees,
            )
            dabIndex++
        }

        if (sampled.size == 1 || totalLength <= 0.001f) {
            emitDab(sampled.first(), 0f, 1f, 0f)
            return dabs
        }

        val initialDx = sampled[1].x - sampled[0].x
        val initialDy = sampled[1].y - sampled[0].y
        val initialDist = hypot(initialDx, initialDy).coerceAtLeast(0.0001f)
        emitDab(sampled.first(), 0f, initialDx / initialDist, initialDy / initialDist)

        var distanceSinceLastDab = 0f
        for (i in 1 until sampled.size) {
            val prev = sampled[i - 1]
            val curr = sampled[i]
            val dx = curr.x - prev.x
            val dy = curr.y - prev.y
            val segLen = hypot(dx, dy)
            if (segLen <= 0.0001f) continue
            val tx = dx / segLen
            val ty = dy / segLen
            val prevCum = cumulativeDistances[i - 1]

            var offsetInSeg = 0f
            while (offsetInSeg < segLen) {
                val tMid = (offsetInSeg / segLen).coerceIn(0f, 1f)
                val pressureMid = prev.pressure + (curr.pressure - prev.pressure) * tMid
                val approxDiameter = max(1f, preset.baseSizePx * lerp(1f - preset.pressureToSize, 1f, pressureMid))
                val stepSize = max(MIN_DAB_STEP_PX, approxDiameter * preset.spacingFraction)
                val needed = stepSize - distanceSinceLastDab
                if (offsetInSeg + needed <= segLen) {
                    offsetInSeg += needed
                    val t = (offsetInSeg / segLen).coerceIn(0f, 1f)
                    val interpolated = TouchPoint(
                        x = prev.x + dx * t,
                        y = prev.y + dy * t,
                        pressure = prev.pressure + (curr.pressure - prev.pressure) * t,
                        tilt = prev.tilt + (curr.tilt - prev.tilt) * t,
                        orientation = prev.orientation + (curr.orientation - prev.orientation) * t,
                        velocity = prev.velocity + (curr.velocity - prev.velocity) * t,
                        timestamp = prev.timestamp + ((curr.timestamp - prev.timestamp) * t).toLong(),
                    )
                    emitDab(interpolated, prevCum + offsetInSeg, tx, ty)
                    distanceSinceLastDab = 0f
                } else {
                    distanceSinceLastDab += (segLen - offsetInSeg)
                    offsetInSeg = segLen
                }
            }
        }
        return dabs
    }

    /**
     * Stamps [input] onto [targetBitmap] and returns a [RasterRenderReceipt] with tight dirty bounds.
     * Uses `PorterDuff.Mode.DST_OUT` when `input.preset.isEraser` is true for alpha-aware erasing.
     */
    fun renderStroke(targetBitmap: Bitmap, input: RasterStrokeInput): RasterRenderReceipt {
        require(!targetBitmap.isRecycled) { "Target cel bitmap is recycled." }
        require(targetBitmap.isMutable) { "Target cel bitmap must be mutable." }
        val dabs = planDabs(input)
        if (dabs.isEmpty()) {
            return RasterRenderReceipt(0, Rect(), input.isStylus)
        }

        val tipBitmap = tipCache.getOrCreate(input.preset.tipShape, input.preset.hardness)
        val tipHalf = tipBitmap.width * 0.5f
        val canvas = Canvas(targetBitmap)
        val matrix = Matrix()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (input.preset.isEraser) {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            } else {
                val opaqueColor = Color.rgb(Color.red(input.color), Color.green(input.color), Color.blue(input.color))
                colorFilter = PorterDuffColorFilter(opaqueColor, PorterDuff.Mode.SRC_IN)
            }
        }

        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        var maxY = Int.MIN_VALUE

        dabs.forEach { dab ->
            val scale = dab.diameterPx / tipBitmap.width.toFloat()
            matrix.reset()
            matrix.postTranslate(-tipHalf, -tipHalf)
            matrix.postScale(scale, scale)
            if (input.preset.tipShape == RasterBrushTipShape.INK_NIB) {
                matrix.postRotate(dab.rotationDegrees)
            }
            matrix.postTranslate(dab.x, dab.y)
            paint.alpha = dab.dabAlpha
            canvas.drawBitmap(tipBitmap, matrix, paint)

            val halfExtent = dab.diameterPx * 0.5f + 2f
            minX = min(minX, floor(dab.x - halfExtent).toInt())
            minY = min(minY, floor(dab.y - halfExtent).toInt())
            maxX = max(maxX, ceil(dab.x + halfExtent).toInt())
            maxY = max(maxY, ceil(dab.y + halfExtent).toInt())
        }

        val dirty = Rect(
            minX.coerceIn(0, targetBitmap.width),
            minY.coerceIn(0, targetBitmap.height),
            maxX.coerceIn(0, targetBitmap.width),
            maxY.coerceIn(0, targetBitmap.height),
        )
        return RasterRenderReceipt(
            dabCount = dabs.size,
            dirtyBounds = dirty,
            usedRealStylusPressure = input.isStylus,
        )
    }

    /**
     * Renders [input] onto the specified cel inside KinetiFrame's [FrameCacheManager],
     * creating a transparent stage-sized `ARGB_8888` bitmap if the cel is currently empty.
     */
    suspend fun renderStrokeToCel(
        frameCache: FrameCacheManager,
        layerId: String,
        frameIndex: Int,
        stageWidth: Int,
        stageHeight: Int,
        input: RasterStrokeInput,
    ): RasterRenderReceipt {
        val existing = frameCache.getFrame(layerId, frameIndex)
        val mutable = if (existing != null && !existing.isRecycled) {
            existing.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            Bitmap.createBitmap(stageWidth, stageHeight, Bitmap.Config.ARGB_8888)
        }
        val receipt = renderStroke(mutable, input)
        frameCache.putFrame(layerId, frameIndex, mutable)
        return receipt
    }

    fun release() {
        tipCache.clear()
    }

    private fun computeTaperFactor(distanceAlong: Float, totalLength: Float, preset: RasterBrushPreset): Float {
        if (totalLength <= 1f) return 1f
        val progress = (distanceAlong / totalLength).coerceIn(0f, 1f)
        val startFactor = if (preset.taperStartFraction > 0f && progress < preset.taperStartFraction) {
            0.25f + 0.75f * (progress / preset.taperStartFraction)
        } else {
            1f
        }
        val remaining = 1f - progress
        val endFactor = if (preset.taperEndFraction > 0f && remaining < preset.taperEndFraction) {
            0.25f + 0.75f * (remaining / preset.taperEndFraction)
        } else {
            1f
        }
        return min(startFactor, endFactor)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    private fun symmetricNoise(seed: Long, index: Int, channel: Int): Float {
        val mixed = seed xor ((index.toLong() * 31L + channel.toLong()) * -7046029254386353131L)
        val unit = ((mixed xor (mixed ushr 33)) and 0xFFFF).toFloat() / 65535f
        return unit * 2f - 1f
    }

    companion object {
        private const val MIN_DAB_STEP_PX = 0.75f
        private const val MAX_TAPER_VELOCITY_PX_PER_SEC = 3_000f
    }
}

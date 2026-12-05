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
                tilt = if (isStylus && current.tilt.isFinite()) current.tilt.coerceIn(0f, HALF_PI) else 0f,
                orientation = if (isStylus && current.orientation.isFinite()) current.orientation else 0f,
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
            val usedTilt = input.isStylus && point.tilt > 0.01f && preset.tiltToScaleX > 0f
            val tiltNormalized = if (usedTilt) (point.tilt / HALF_PI).coerceIn(0f, 1f) else 0f
            val dabScaleX = 1f + tiltNormalized * preset.tiltToScaleX
            val rotationDegrees = if (usedTilt) {
                Math.toDegrees(point.orientation.toDouble()).toFloat()
            } else {
                Math.toDegrees(atan2(tangentY.toDouble(), tangentX.toDouble())).toFloat()
            }

            dabs += RasterDabPlacement(
                x = point.x + nx * scatter,
                y = point.y + ny * scatter,
                diameterPx = diameter,
                dabAlpha = dabAlpha,
                rotationDegrees = rotationDegrees,
                scaleX = dabScaleX,
                scaleY = 1f,
                usedTilt = usedTilt,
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
     * - Uses `PorterDuff.Mode.DST_OUT` when `input.preset.isEraser` is true for alpha-aware erasing.
     * - When [alphaLock] is true (and not erasing), uses `PorterDuff.Mode.SRC_ATOP` so paint only
     *   colors existing non-transparent pixels.
     * - When `preset.grainStrength > 0f` (and not erasing), modulates stroke alpha by world-space
     *   tileable paper grain inside the tight dirty rect before compositing onto [targetBitmap].
     */
    fun renderStroke(
        targetBitmap: Bitmap,
        input: RasterStrokeInput,
        alphaLock: Boolean = false,
    ): RasterRenderReceipt {
        require(!targetBitmap.isRecycled) { "Target cel bitmap is recycled." }
        require(targetBitmap.isMutable) { "Target cel bitmap must be mutable." }
        val dabs = planDabs(input)
        if (dabs.isEmpty()) {
            return RasterRenderReceipt(0, Rect(), input.isStylus)
        }

        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        var maxY = Int.MIN_VALUE
        dabs.forEach { dab ->
            val halfExtent = dab.diameterPx * max(dab.scaleX, dab.scaleY) * 0.5f + 2f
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
        if (dirty.isEmpty) {
            return RasterRenderReceipt(dabs.size, dirty, input.isStylus)
        }

        val tipBitmap = tipCache.getOrCreate(input.preset.tipShape, input.preset.hardness)
        val tipHalf = tipBitmap.width * 0.5f
        val matrix = Matrix()
        val useGrainBuffer = !input.preset.isEraser && input.preset.grainStrength > 0f

        if (useGrainBuffer) {
            val scratch = Bitmap.createBitmap(dirty.width(), dirty.height(), Bitmap.Config.ARGB_8888)
            try {
                val scratchCanvas = Canvas(scratch)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    val opaqueColor = Color.rgb(Color.red(input.color), Color.green(input.color), Color.blue(input.color))
                    colorFilter = PorterDuffColorFilter(opaqueColor, PorterDuff.Mode.SRC_IN)
                }
                dabs.forEach { dab ->
                    val baseScale = dab.diameterPx / tipBitmap.width.toFloat()
                    matrix.reset()
                    matrix.postTranslate(-tipHalf, -tipHalf)
                    matrix.postScale(baseScale * dab.scaleX, baseScale * dab.scaleY)
                    if (dab.usedTilt || input.preset.tipShape == RasterBrushTipShape.INK_NIB) {
                        matrix.postRotate(dab.rotationDegrees)
                    }
                    matrix.postTranslate(dab.x - dirty.left, dab.y - dirty.top)
                    paint.alpha = dab.dabAlpha
                    scratchCanvas.drawBitmap(tipBitmap, matrix, paint)
                }
                applyWorldPaperGrain(scratch, dirty.left, dirty.top, input.preset.grainStrength, input.preset.grainScale)
                val compositePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    if (alphaLock) xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                }
                Canvas(targetBitmap).drawBitmap(scratch, dirty.left.toFloat(), dirty.top.toFloat(), compositePaint)
            } finally {
                scratch.recycle()
            }
        } else {
            val canvas = Canvas(targetBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                when {
                    input.preset.isEraser -> xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    else -> {
                        val opaqueColor = Color.rgb(Color.red(input.color), Color.green(input.color), Color.blue(input.color))
                        colorFilter = PorterDuffColorFilter(opaqueColor, PorterDuff.Mode.SRC_IN)
                        if (alphaLock) xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                    }
                }
            }
            dabs.forEach { dab ->
                val baseScale = dab.diameterPx / tipBitmap.width.toFloat()
                matrix.reset()
                matrix.postTranslate(-tipHalf, -tipHalf)
                matrix.postScale(baseScale * dab.scaleX, baseScale * dab.scaleY)
                if (dab.usedTilt || input.preset.tipShape == RasterBrushTipShape.INK_NIB) {
                    matrix.postRotate(dab.rotationDegrees)
                }
                matrix.postTranslate(dab.x, dab.y)
                paint.alpha = dab.dabAlpha
                canvas.drawBitmap(tipBitmap, matrix, paint)
            }
        }

        return RasterRenderReceipt(
            dabCount = dabs.size,
            dirtyBounds = dirty,
            usedRealStylusPressure = input.isStylus,
        )
    }

    /**
     * Renders [input] onto the specified cel inside KinetiFrame's [FrameCacheManager],
     * creating a transparent stage-sized `ARGB_8888` bitmap if the cel is currently empty.
     * When [undoHistory] is supplied, records a bounded dirty-rect pixel diff that survives
     * layer and frame switches.
     */
    suspend fun renderStrokeToCel(
        frameCache: FrameCacheManager,
        layerId: String,
        frameIndex: Int,
        stageWidth: Int,
        stageHeight: Int,
        input: RasterStrokeInput,
        alphaLock: Boolean = false,
        undoHistory: RasterUndoHistory? = null,
    ): RasterRenderReceipt {
        val existing = frameCache.getFrame(layerId, frameIndex)
        val mutable = if (existing != null && !existing.isRecycled) {
            existing.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            Bitmap.createBitmap(stageWidth, stageHeight, Bitmap.Config.ARGB_8888)
        }
        val beforeSnapshot = if (undoHistory != null) {
            mutable.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            null
        }
        val receipt = renderStroke(mutable, input, alphaLock = alphaLock)
        if (undoHistory != null && beforeSnapshot != null) {
            try {
                if (!receipt.dirtyBounds.isEmpty) {
                    undoHistory.recordDiff(
                        layerId = layerId,
                        frameIndex = frameIndex,
                        bounds = receipt.dirtyBounds,
                        beforeBitmap = beforeSnapshot,
                        afterBitmap = mutable,
                    )
                }
            } finally {
                beforeSnapshot.recycle()
            }
        }
        frameCache.putFrame(layerId, frameIndex, mutable)
        return receipt
    }

    private fun applyWorldPaperGrain(
        scratch: Bitmap,
        originX: Int,
        originY: Int,
        grainStrength: Float,
        grainScale: Float,
    ) {
        val w = scratch.width
        val h = scratch.height
        val pixels = IntArray(w * h)
        scratch.getPixels(pixels, 0, w, 0, 0, w, h)
        val invScale = 1f / grainScale.coerceIn(0.25f, 4f)
        for (y in 0 until h) {
            val wy = (originY + y) * invScale
            val rowOffset = y * w
            for (x in 0 until w) {
                val px = pixels[rowOffset + x]
                val a = Color.alpha(px)
                if (a == 0) continue
                val wx = (originX + x) * invScale
                val grain = worldPaperGrain(wx, wy)
                val factor = 1f - grainStrength + grainStrength * grain
                val newAlpha = (a * factor).roundToInt().coerceIn(0, 255)
                pixels[rowOffset + x] = Color.argb(newAlpha, Color.red(px), Color.green(px), Color.blue(px))
            }
        }
        scratch.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /** Deterministic tileable world-space paper tooth in [0, 1] locked to canvas coordinates. */
    internal fun worldPaperGrain(worldX: Float, worldY: Float): Float {
        val coarse = valueNoise2D(worldX * 0.16f, worldY * 0.16f, 701)
        val fine = valueNoise2D(worldX * 0.52f, worldY * 0.52f, 919)
        return (coarse * 0.65f + fine * 0.35f).coerceIn(0f, 1f)
    }

    private fun valueNoise2D(x: Float, y: Float, seed: Int): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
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
        private const val HALF_PI = (Math.PI / 2.0).toFloat()
    }
}

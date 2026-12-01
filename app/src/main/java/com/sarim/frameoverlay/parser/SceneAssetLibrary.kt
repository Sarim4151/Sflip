package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object SceneAssetLibrary {

    fun addEverydayBackgroundProps(
        text: String,
        groundY: Float,
        t: Float,
        strokes: MutableList<NormalizedStroke>,
        fills: MutableList<FillTarget>
    ) {
        if (text.contains("village") || text.contains("cottage") || text.contains("hut") || text.contains("farm")) {
            listOf(0.14f to 0.34f, 0.66f to 0.86f).forEach { (l, r) ->
                val mid = (l + r) / 2f
                val roofY = groundY - 0.16f
                strokes.add(bgStroke(rectPoints(l, roofY, r, groundY), 190L))
                fills.add(FillTarget(PointF(mid, (roofY + groundY) / 2f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP))
                strokes.add(
                    bgStroke(
                        listOf(PointF(l - 0.03f, roofY), PointF(mid, roofY - 0.12f), PointF(r + 0.03f, roofY), PointF(l - 0.03f, roofY)),
                        190L
                    )
                )
                fills.add(FillTarget(PointF(mid, roofY - 0.05f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
                strokes.add(bgStroke(rectPoints(mid - 0.025f, groundY - 0.09f, mid + 0.025f, groundY), 130L))
            }
            strokes.add(bgStroke(listOf(PointF(0.35f, groundY - 0.05f), PointF(0.65f, groundY - 0.05f)), 130L))
            listOf(0.38f, 0.46f, 0.54f, 0.62f).forEach { fx ->
                strokes.add(bgStroke(listOf(PointF(fx, groundY - 0.08f), PointF(fx, groundY)), 90L))
            }
        }

        if (text.contains("park") || text.contains("bench") || text.contains("garden")) {
            strokes.add(bgStroke(rectPoints(0.34f, groundY - 0.09f, 0.60f, groundY - 0.05f), 160L))
            fills.add(FillTarget(PointF(0.47f, groundY - 0.07f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
            strokes.add(bgStroke(listOf(PointF(0.37f, groundY - 0.05f), PointF(0.37f, groundY)), 100L))
            strokes.add(bgStroke(listOf(PointF(0.57f, groundY - 0.05f), PointF(0.57f, groundY)), 100L))
            strokes.add(bgStroke(listOf(PointF(0.76f, groundY), PointF(0.76f, 0.34f), PointF(0.71f, 0.34f)), 160L))
            strokes.add(bgStroke(circlePoints(0.71f, 0.37f, 0.025f, 10), 120L))
            fills.add(FillTarget(PointF(0.71f, 0.37f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
        }

        if (text.contains("cafe") || text.contains("shop") || text.contains("store") || text.contains("market")) {
            strokes.add(bgStroke(rectPoints(0.12f, 0.34f, 0.88f, groundY), 220L))
            strokes.add(bgStroke(rectPoints(0.10f, 0.30f, 0.90f, 0.40f), 180L))
            fills.add(FillTarget(PointF(0.50f, 0.35f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
            strokes.add(bgStroke(rectPoints(0.20f, 0.46f, 0.52f, 0.68f), 160L))
            fills.add(FillTarget(PointF(0.36f, 0.57f), StrokeLayer.BACKGROUND, ColorRole.SKY_BG))
        }

        if (text.contains("desert") || text.contains("dune") || text.contains("cactus")) {
            val dune = (0..12).map { i ->
                PointF(0.02f + (i / 12f) * 0.96f, groundY - 0.06f * sin(i * 0.55f))
            }
            strokes.add(bgStroke(dune, 190L))
            strokes.add(bgStroke(rectPoints(0.80f, 0.50f, 0.84f, groundY), 150L))
            strokes.add(bgStroke(listOf(PointF(0.80f, 0.62f), PointF(0.75f, 0.62f), PointF(0.75f, 0.54f)), 120L))
            strokes.add(bgStroke(listOf(PointF(0.84f, 0.58f), PointF(0.89f, 0.58f), PointF(0.89f, 0.52f)), 120L))
        }

        if (text.contains("space") || text.contains("galaxy") || text.contains("cosmos") || text.contains("stars")) {
            listOf(0.12f to 0.16f, 0.28f to 0.30f, 0.72f to 0.22f, 0.86f to 0.42f, 0.18f to 0.66f, 0.84f to 0.74f).forEach { (sx, sy) ->
                strokes.add(bgStroke(listOf(PointF(sx - 0.015f, sy), PointF(sx + 0.015f, sy)), 80L))
                strokes.add(bgStroke(listOf(PointF(sx, sy - 0.015f), PointF(sx, sy + 0.015f)), 80L))
            }
            if (!text.contains("atom") && !text.contains("dna") && !text.contains("solar")) {
                strokes.add(bgStroke(circlePoints(0.82f, 0.22f, 0.065f, 14), 160L))
                fills.add(FillTarget(PointF(0.82f, 0.22f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
                strokes.add(bgStroke(ellipsePoints(0.82f, 0.22f, 0.11f, 0.025f, -0.35f, 16), 160L))
            }
        }
    }

    fun buildScienceSubjectIfMatched(
        text: String,
        rawT: Float
    ): Pair<List<NormalizedStroke>, List<FillTarget>>? {
        val strokes = mutableListOf<NormalizedStroke>()
        val fills = mutableListOf<FillTarget>()
        val angle = rawT * 2f * PI.toFloat()

        return when {
            text.contains("atom") || text.contains("electron") || text.contains("quantum") -> {
                val cx = 0.50f; val cy = 0.50f
                strokes.add(fgStroke(circlePoints(cx, cy, 0.065f, 16), 170L))
                fills.add(FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
                listOf(0f, (PI / 3.0).toFloat(), (-PI / 3.0).toFloat()).forEachIndexed { idx, tilt ->
                    strokes.add(fgStroke(ellipsePoints(cx, cy, 0.28f, 0.10f, tilt, 24), 210L))
                    val eTheta = angle + idx * (2f * PI.toFloat() / 3f)
                    val ex = cx + 0.28f * cos(eTheta) * cos(tilt) - 0.10f * sin(eTheta) * sin(tilt)
                    val ey = cy + 0.28f * cos(eTheta) * sin(tilt) + 0.10f * sin(eTheta) * cos(tilt)
                    strokes.add(fgStroke(circlePoints(ex, ey, 0.028f, 10), 120L))
                    fills.add(FillTarget(PointF(ex, ey), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))
                }
                ObjectCatalog.appendMatchedObjects(text, rawT, strokes, fills)
                strokes to fills
            }

            text.contains("dna") || text.contains("helix") || text.contains("gene") -> {
                val strandA = mutableListOf<PointF>()
                val strandB = mutableListOf<PointF>()
                for (i in 0..16) {
                    val f = i / 16f
                    val x = 0.14f + f * 0.72f
                    val phase = f * 2.5f * PI.toFloat() + angle
                    val yA = 0.50f + 0.16f * sin(phase)
                    val yB = 0.50f - 0.16f * sin(phase)
                    strandA.add(PointF(x, yA))
                    strandB.add(PointF(x, yB))
                    if (i % 2 == 1) strokes.add(fgStroke(listOf(PointF(x, yA), PointF(x, yB)), 110L))
                }
                strokes.add(fgStroke(strandA, 220L))
                strokes.add(fgStroke(strandB, 220L))
                strokes to fills
            }

            text.contains("solar") || text.contains("planet") -> {
                val cx = 0.50f; val cy = 0.50f
                strokes.add(fgStroke(circlePoints(cx, cy, 0.08f, 16), 180L))
                fills.add(FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
                listOf(Triple(0.18f, 0.09f, 1.0f), Triple(0.28f, 0.14f, 0.7f), Triple(0.38f, 0.19f, 0.45f)).forEachIndexed { idx, (rx, ry, speed) ->
                    strokes.add(fgStroke(ellipsePoints(cx, cy, rx, ry, 0f, 22), 200L))
                    val theta = angle * speed + idx * 1.9f
                    val px = cx + rx * cos(theta); val py = cy + ry * sin(theta)
                    strokes.add(fgStroke(circlePoints(px, py, 0.026f + idx * 0.005f, 10), 120L))
                    fills.add(FillTarget(PointF(px, py), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))
                }
                strokes to fills
            }

            text.contains("cell") || text.contains("biology") -> {
                val pulse = 0.015f * sin(angle)
                strokes.add(fgStroke(ellipsePoints(0.50f, 0.50f, 0.30f + pulse, 0.22f - pulse, 0f, 24), 230L))
                fills.add(FillTarget(PointF(0.32f, 0.50f), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))
                strokes.add(fgStroke(circlePoints(0.52f, 0.48f, 0.085f, 16), 180L))
                fills.add(FillTarget(PointF(0.52f, 0.48f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
                strokes.add(fgStroke(ellipsePoints(0.34f, 0.42f, 0.055f, 0.026f, 0.4f, 12), 140L))
                strokes.add(fgStroke(ellipsePoints(0.66f, 0.58f, 0.055f, 0.026f, -0.5f, 12), 140L))
                strokes to fills
            }

            text.contains("rocket") || text.contains("spaceship") -> {
                val yBase = 0.72f - 0.44f * rawT; val cx = 0.50f
                strokes.add(fgStroke(listOf(PointF(cx, yBase - 0.22f), PointF(cx + 0.07f, yBase - 0.08f), PointF(cx + 0.07f, yBase + 0.10f), PointF(cx - 0.07f, yBase + 0.10f), PointF(cx - 0.07f, yBase - 0.08f), PointF(cx, yBase - 0.22f)), 220L))
                fills.add(FillTarget(PointF(cx, yBase), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))
                strokes.add(fgStroke(circlePoints(cx, yBase - 0.03f, 0.03f, 10), 120L))
                fills.add(FillTarget(PointF(cx, yBase - 0.03f), StrokeLayer.FOREGROUND, ColorRole.SKY_BG))
                val flameLen = 0.08f + 0.05f * sin(angle * 3f)
                strokes.add(fgStroke(listOf(PointF(cx - 0.045f, yBase + 0.10f), PointF(cx, (yBase + 0.10f + flameLen).coerceAtMost(0.96f)), PointF(cx + 0.045f, yBase + 0.10f), PointF(cx - 0.045f, yBase + 0.10f)), 140L))
                fills.add(FillTarget(PointF(cx, (yBase + 0.14f).coerceAtMost(0.94f)), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
                strokes to fills
            }

            else -> null
        }
    }

    private fun rectPoints(l: Float, t: Float, r: Float, b: Float): List<PointF> = listOf(
        PointF(l, t), PointF(r, t), PointF(r, b), PointF(l, b), PointF(l, t)
    )

    private fun circlePoints(cx: Float, cy: Float, r: Float, steps: Int): List<PointF> =
        (0..steps).map { i ->
            val a = (2.0 * PI * i) / steps.toDouble()
            PointF((cx + r * cos(a).toFloat()).coerceIn(0.02f, 0.98f), (cy + r * sin(a).toFloat()).coerceIn(0.02f, 0.98f))
        }

    private fun ellipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, tilt: Float, steps: Int): List<PointF> =
        (0..steps).map { i ->
            val a = (2.0 * PI * i) / steps.toDouble()
            val x = rx * cos(a).toFloat(); val y = ry * sin(a).toFloat()
            PointF((cx + x * cos(tilt) - y * sin(tilt)).coerceIn(0.02f, 0.98f), (cy + x * sin(tilt) + y * cos(tilt)).coerceIn(0.02f, 0.98f))
        }

    private fun bgStroke(pts: List<PointF>, durationMs: Long): NormalizedStroke =
        NormalizedStroke(pts.map { PointF(it.x.coerceIn(0.02f, 0.98f), it.y.coerceIn(0.02f, 0.98f)) }, durationMs, StrokeLayer.BACKGROUND, ColorRole.OUTLINE)

    private fun fgStroke(pts: List<PointF>, durationMs: Long): NormalizedStroke =
        NormalizedStroke(pts.map { PointF(it.x.coerceIn(0.02f, 0.98f), it.y.coerceIn(0.02f, 0.98f)) }, durationMs, StrokeLayer.FOREGROUND, ColorRole.OUTLINE)
}

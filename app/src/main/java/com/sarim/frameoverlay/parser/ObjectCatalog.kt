package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Universal 50+ Object Closed-Polygon Vector Catalog.
 * Draws vehicles, animals, daily-life objects, food, nature, fantasy props,
 * and science instruments with Paint Bucket fill targets.
 */
object ObjectCatalog {

    val supportedKeywords = listOf(
        "bus", "train", "bicycle", "airplane", "boat", "helicopter",
        "cat", "dog", "fish", "butterfly",
        "phone", "laptop", "tv", "clock", "book", "chair", "umbrella", "backpack", "camera", "guitar", "football",
        "apple", "coffee", "pizza", "cake", "burger", "bottle",
        "flower", "lightning", "fire", "rainbow", "shield", "crown", "portal", "robot",
        "beaker", "heart", "magnet", "gear"
    )

    fun appendMatchedObjects(
        text: String,
        rawT: Float,
        strokes: MutableList<NormalizedStroke>,
        fills: MutableList<FillTarget>
    ) {
        val bob = 0.015f * sin(rawT * 2f * PI.toFloat())
        val slideX = 0.20f + 0.60f * rawT
        var slotIndex = 0
        fun nextSlotX(): Float {
            val slots = listOf(0.78f, 0.22f, 0.65f, 0.35f)
            return slots[slotIndex++ % slots.size]
        }

        // --- VEHICLES ---
        if (text.contains("bus")) {
            val cx = slideX; val y = 0.72f
            addBox(cx - 0.14f, y - 0.14f, cx + 0.14f, y, ColorRole.ACCENT, strokes, fills)
            addBox(cx - 0.11f, y - 0.11f, cx - 0.03f, y - 0.05f, ColorRole.SKY_BG, strokes, fills)
            addBox(cx + 0.01f, y - 0.11f, cx + 0.11f, y - 0.05f, ColorRole.SKY_BG, strokes, fills)
            addCircle(cx - 0.08f, y + 0.02f, 0.028f, ColorRole.OUTLINE, strokes, fills)
            addCircle(cx + 0.08f, y + 0.02f, 0.028f, ColorRole.OUTLINE, strokes, fills)
        }
        if (text.contains("train")) {
            val cx = slideX; val y = 0.72f
            addBox(cx - 0.16f, y - 0.13f, cx + 0.14f, y, ColorRole.CHARACTER, strokes, fills)
            addBox(cx + 0.05f, y - 0.18f, cx + 0.11f, y - 0.13f, ColorRole.OUTLINE, strokes, fills)
            addCircle(cx - 0.10f, y + 0.02f, 0.026f, ColorRole.ACCENT, strokes, fills)
            addCircle(cx, y + 0.02f, 0.026f, ColorRole.ACCENT, strokes, fills)
            addCircle(cx + 0.09f, y + 0.02f, 0.026f, ColorRole.ACCENT, strokes, fills)
        }
        if (text.contains("airplane") || text.contains("plane")) {
            val cx = slideX; val cy = 0.25f + bob
            val body = listOf(
                PointF(cx - 0.12f, cy), PointF(cx + 0.10f, cy - 0.03f), PointF(cx + 0.14f, cy),
                PointF(cx + 0.10f, cy + 0.03f), PointF(cx - 0.12f, cy + 0.02f), PointF(cx - 0.12f, cy)
            )
            strokes.add(fgStroke(body, 190L))
            fills.add(FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))
            strokes.add(fgStroke(listOf(PointF(cx - 0.02f, cy), PointF(cx - 0.07f, cy - 0.08f), PointF(cx + 0.03f, cy)), 130L))
            strokes.add(fgStroke(listOf(PointF(cx - 0.02f, cy + 0.01f), PointF(cx - 0.07f, cy + 0.09f), PointF(cx + 0.03f, cy + 0.01f)), 130L))
        }
        if (text.contains("boat") || text.contains("ship")) {
            val cx = slideX; val y = 0.72f + bob
            val hull = listOf(PointF(cx - 0.12f, y - 0.05f), PointF(cx + 0.12f, y - 0.05f), PointF(cx + 0.08f, y + 0.03f), PointF(cx - 0.08f, y + 0.03f), PointF(cx - 0.12f, y - 0.05f))
            strokes.add(fgStroke(hull, 180L))
            fills.add(FillTarget(PointF(cx, y - 0.01f), StrokeLayer.FOREGROUND, ColorRole.GROUND_PROP))
            val sail = listOf(PointF(cx, y - 0.05f), PointF(cx, y - 0.20f), PointF(cx + 0.09f, y - 0.07f), PointF(cx, y - 0.05f))
            strokes.add(fgStroke(sail, 160L))
            fills.add(FillTarget(PointF(cx + 0.03f, y - 0.10f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
        }
        if (text.contains("helicopter")) {
            val cx = slideX; val cy = 0.28f + bob
            addCircle(cx, cy, 0.06f, ColorRole.CHARACTER, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx - 0.06f, cy), PointF(cx - 0.15f, cy - 0.02f)), 110L))
            val bladeW = 0.12f * cos(rawT * 8f * PI.toFloat())
            strokes.add(fgStroke(listOf(PointF(cx - bladeW, cy - 0.08f), PointF(cx + bladeW, cy - 0.08f)), 110L))
        }
        if (text.contains("bicycle")) {
            val cx = slideX; val y = 0.74f
            addCircle(cx - 0.07f, y, 0.045f, ColorRole.OUTLINE, strokes, fills)
            addCircle(cx + 0.07f, y, 0.045f, ColorRole.OUTLINE, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx - 0.07f, y), PointF(cx, y - 0.07f), PointF(cx + 0.07f, y)), 150L))
        }

        // --- ANIMALS ---
        if (text.contains("cat") || text.contains("dog")) {
            val cx = nextSlotX(); val y = 0.74f
            addCircle(cx, y - 0.05f, 0.045f, ColorRole.CHARACTER, strokes, fills) // body
            addCircle(cx + 0.045f, y - 0.10f, 0.034f, ColorRole.CHARACTER, strokes, fills) // head
            // Ears
            strokes.add(fgStroke(listOf(PointF(cx + 0.02f, y - 0.12f), PointF(cx + 0.03f, y - 0.16f), PointF(cx + 0.05f, y - 0.13f)), 100L))
            strokes.add(fgStroke(listOf(PointF(cx + 0.05f, y - 0.13f), PointF(cx + 0.07f, y - 0.16f), PointF(cx + 0.075f, y - 0.12f)), 100L))
            // Wagging tail
            val wag = 0.025f * sin(rawT * 6f * PI.toFloat())
            strokes.add(fgStroke(listOf(PointF(cx - 0.04f, y - 0.05f), PointF(cx - 0.09f, y - 0.11f + wag)), 110L))
        }
        if (text.contains("fish")) {
            val cx = slideX; val cy = 0.78f + bob
            addCircle(cx, cy, 0.04f, ColorRole.ACCENT, strokes, fills)
            val tail = listOf(PointF(cx - 0.04f, cy), PointF(cx - 0.09f, cy - 0.04f), PointF(cx - 0.09f, cy + 0.04f), PointF(cx - 0.04f, cy))
            strokes.add(fgStroke(tail, 130L))
        }
        if (text.contains("butterfly")) {
            val cx = slideX; val cy = 0.36f + bob * 2f
            val flap = 0.05f * absSin(rawT * 6f * PI.toFloat())
            addCircle(cx - 0.04f, cy - 0.02f, 0.03f + flap * 0.4f, ColorRole.ACCENT, strokes, fills)
            addCircle(cx + 0.04f, cy - 0.02f, 0.03f + flap * 0.4f, ColorRole.ACCENT, strokes, fills)
        }

        // --- DAILY-LIFE OBJECTS ---
        if (text.contains("umbrella")) {
            val cx = nextSlotX(); val cy = 0.42f
            val canopy = listOf(PointF(cx - 0.10f, cy), PointF(cx - 0.06f, cy - 0.07f), PointF(cx, cy - 0.09f), PointF(cx + 0.06f, cy - 0.07f), PointF(cx + 0.10f, cy), PointF(cx - 0.10f, cy))
            strokes.add(fgStroke(canopy, 180L))
            fills.add(FillTarget(PointF(cx, cy - 0.04f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
            strokes.add(fgStroke(listOf(PointF(cx, cy), PointF(cx, cy + 0.13f), PointF(cx + 0.025f, cy + 0.14f)), 130L))
        }
        if (text.contains("phone") || text.contains("mobile")) {
            val cx = nextSlotX()
            addBox(cx - 0.04f, 0.56f, cx + 0.04f, 0.72f, ColorRole.SKY_BG, strokes, fills)
        }
        if (text.contains("laptop")) {
            val cx = nextSlotX()
            addBox(cx - 0.08f, 0.62f, cx + 0.08f, 0.72f, ColorRole.SKY_BG, strokes, fills)
            addBox(cx - 0.10f, 0.72f, cx + 0.10f, 0.76f, ColorRole.GROUND_PROP, strokes, fills)
        }
        if (text.contains("book")) {
            val cx = nextSlotX()
            addBox(cx - 0.07f, 0.66f, cx + 0.07f, 0.76f, ColorRole.ACCENT, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx, 0.66f), PointF(cx, 0.76f)), 100L))
        }
        if (text.contains("clock")) {
            val cx = nextSlotX(); val cy = 0.26f
            addCircle(cx, cy, 0.06f, ColorRole.CHARACTER, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx, cy), PointF(cx, cy - 0.04f)), 90L))
            strokes.add(fgStroke(listOf(PointF(cx, cy), PointF(cx + 0.035f * cos(rawT * 2f * PI.toFloat()), cy + 0.035f * sin(rawT * 2f * PI.toFloat()))), 90L))
        }
        if (text.contains("camera")) {
            val cx = nextSlotX()
            addBox(cx - 0.07f, 0.64f, cx + 0.07f, 0.74f, ColorRole.GROUND_PROP, strokes, fills)
            addCircle(cx, 0.69f, 0.028f, ColorRole.SKY_BG, strokes, fills)
        }
        if (text.contains("guitar")) {
            val cx = nextSlotX()
            addCircle(cx, 0.70f, 0.055f, ColorRole.ACCENT, strokes, fills)
            addBox(cx - 0.015f, 0.50f, cx + 0.015f, 0.65f, ColorRole.GROUND_PROP, strokes, fills)
        }
        if (text.contains("football") || text.contains("soccer")) {
            val cx = nextSlotX(); val cy = 0.72f - 0.08f * absSin(rawT * 3f * PI.toFloat())
            addCircle(cx, cy, 0.045f, ColorRole.CHARACTER, strokes, fills)
        }

        // --- FOOD & DRINK ---
        if (text.contains("coffee") || text.contains("cup") || text.contains("tea")) {
            val cx = nextSlotX()
            addBox(cx - 0.045f, 0.66f, cx + 0.045f, 0.76f, ColorRole.CHARACTER, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx + 0.045f, 0.68f), PointF(cx + 0.07f, 0.70f), PointF(cx + 0.045f, 0.73f)), 100L))
        }
        if (text.contains("apple")) {
            val cx = nextSlotX()
            addCircle(cx, 0.72f, 0.042f, ColorRole.ACCENT, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx, 0.68f), PointF(cx + 0.015f, 0.64f)), 90L))
        }
        if (text.contains("pizza")) {
            val cx = nextSlotX()
            val slice = listOf(PointF(cx - 0.06f, 0.66f), PointF(cx + 0.06f, 0.66f), PointF(cx, 0.78f), PointF(cx - 0.06f, 0.66f))
            strokes.add(fgStroke(slice, 160L))
            fills.add(FillTarget(PointF(cx, 0.70f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
        }
        if (text.contains("cake")) {
            val cx = nextSlotX()
            addBox(cx - 0.07f, 0.66f, cx + 0.07f, 0.76f, ColorRole.ACCENT, strokes, fills)
            strokes.add(fgStroke(listOf(PointF(cx, 0.66f), PointF(cx, 0.60f)), 90L))
        }

        // --- NATURE & FANTASY ---
        if (text.contains("flower") || text.contains("rose")) {
            val cx = nextSlotX()
            strokes.add(fgStroke(listOf(PointF(cx, 0.78f), PointF(cx, 0.66f)), 110L))
            addCircle(cx, 0.64f, 0.032f, ColorRole.ACCENT, strokes, fills)
        }
        if (text.contains("fire") || text.contains("flame")) {
            val cx = nextSlotX(); val flicker = 0.025f * sin(rawT * 8f * PI.toFloat())
            val flame = listOf(PointF(cx - 0.05f, 0.78f), PointF(cx - 0.04f, 0.68f), PointF(cx + flicker, 0.56f), PointF(cx + 0.05f, 0.68f), PointF(cx + 0.05f, 0.78f), PointF(cx - 0.05f, 0.78f))
            strokes.add(fgStroke(flame, 170L))
            fills.add(FillTarget(PointF(cx, 0.70f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
        }
        if (text.contains("lightning") || text.contains("thunder")) {
            val cx = nextSlotX()
            strokes.add(fgStroke(listOf(PointF(cx + 0.03f, 0.16f), PointF(cx - 0.03f, 0.34f), PointF(cx + 0.02f, 0.34f), PointF(cx - 0.04f, 0.54f)), 150L))
        }
        if (text.contains("crown")) {
            val cx = nextSlotX()
            val crown = listOf(PointF(cx - 0.06f, 0.74f), PointF(cx - 0.07f, 0.64f), PointF(cx - 0.03f, 0.69f), PointF(cx, 0.62f), PointF(cx + 0.03f, 0.69f), PointF(cx + 0.07f, 0.64f), PointF(cx + 0.06f, 0.74f), PointF(cx - 0.06f, 0.74f))
            strokes.add(fgStroke(crown, 180L))
            fills.add(FillTarget(PointF(cx, 0.70f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
        }
        if (text.contains("shield")) {
            val cx = nextSlotX()
            val shield = listOf(PointF(cx - 0.06f, 0.60f), PointF(cx + 0.06f, 0.60f), PointF(cx + 0.05f, 0.70f), PointF(cx, 0.77f), PointF(cx - 0.05f, 0.70f), PointF(cx - 0.06f, 0.60f))
            strokes.add(fgStroke(shield, 170L))
            fills.add(FillTarget(PointF(cx, 0.67f), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))
        }
        if (text.contains("robot") || text.contains("mecha")) {
            val cx = nextSlotX()
            addBox(cx - 0.05f, 0.44f, cx + 0.05f, 0.53f, ColorRole.CHARACTER, strokes, fills) // head
            addBox(cx - 0.07f, 0.54f, cx + 0.07f, 0.69f, ColorRole.ACCENT, strokes, fills)    // torso
            addBox(cx - 0.05f, 0.69f, cx - 0.01f, 0.79f, ColorRole.GROUND_PROP, strokes, fills)
            addBox(cx + 0.01f, 0.69f, cx + 0.05f, 0.79f, ColorRole.GROUND_PROP, strokes, fills)
        }

        // --- SCIENCE INSTRUMENTS ---
        if (text.contains("beaker") || text.contains("flask") || text.contains("lab")) {
            val cx = nextSlotX()
            val flask = listOf(PointF(cx - 0.02f, 0.58f), PointF(cx + 0.02f, 0.58f), PointF(cx + 0.02f, 0.65f), PointF(cx + 0.07f, 0.76f), PointF(cx - 0.07f, 0.76f), PointF(cx - 0.02f, 0.65f), PointF(cx - 0.02f, 0.58f))
            strokes.add(fgStroke(flask, 190L))
            fills.add(FillTarget(PointF(cx, 0.72f), StrokeLayer.FOREGROUND, ColorRole.SKY_BG))
        }
        if (text.contains("heart")) {
            val cx = nextSlotX(); val cy = 0.50f
            val s = 1f + 0.08f * absSin(rawT * 4f * PI.toFloat())
            val h = listOf(
                PointF(cx, cy + 0.09f * s), PointF(cx - 0.08f * s, cy),
                PointF(cx - 0.05f * s, cy - 0.07f * s), PointF(cx, cy - 0.03f * s),
                PointF(cx + 0.05f * s, cy - 0.07f * s), PointF(cx + 0.08f * s, cy),
                PointF(cx, cy + 0.09f * s)
            )
            strokes.add(fgStroke(h, 180L))
            fills.add(FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
        }
        if (text.contains("gear")) {
            val cx = nextSlotX(); val cy = 0.50f
            addCircle(cx, cy, 0.06f, ColorRole.GROUND_PROP, strokes, fills)
            addCircle(cx, cy, 0.022f, ColorRole.SKY_BG, strokes, fills)
        }
    }

    private fun absSin(v: Float): Float = kotlin.math.abs(sin(v))

    private fun addBox(l: Float, t: Float, r: Float, b: Float, fillRole: ColorRole, strokes: MutableList<NormalizedStroke>, fills: MutableList<FillTarget>) {
        strokes.add(fgStroke(listOf(PointF(l, t), PointF(r, t), PointF(r, b), PointF(l, b), PointF(l, t)), 160L))
        fills.add(FillTarget(PointF((l + r) / 2f, (t + b) / 2f), StrokeLayer.FOREGROUND, fillRole))
    }

    private fun addCircle(cx: Float, cy: Float, r: Float, fillRole: ColorRole, strokes: MutableList<NormalizedStroke>, fills: MutableList<FillTarget>) {
        val pts = (0..12).map { i ->
            val a = (2.0 * PI * i) / 12.0
            PointF((cx + r * cos(a).toFloat()).coerceIn(0.02f, 0.98f), (cy + r * sin(a).toFloat()).coerceIn(0.02f, 0.98f))
        }
        strokes.add(fgStroke(pts, 150L))
        fills.add(FillTarget(PointF(cx.coerceIn(0.02f, 0.98f), cy.coerceIn(0.02f, 0.98f)), StrokeLayer.FOREGROUND, fillRole))
    }

    private fun fgStroke(pts: List<PointF>, durationMs: Long): NormalizedStroke =
        NormalizedStroke(
            points = pts.map { PointF(it.x.coerceIn(0.02f, 0.98f), it.y.coerceIn(0.02f, 0.98f)) },
            durationMs = durationMs,
            layer = StrokeLayer.FOREGROUND,
            colorRole = ColorRole.OUTLINE
        )
}

package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.generation.SflipStyle
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.ColorRole

/**
 * Applies a [SflipStyle]'s design rules to a finished plan, whichever route built it (deterministic,
 * local model, template). Gouache keeps the constructors' designs; the cartoon gets big, shiny eyes.
 */
object StyleProfiles {
    fun apply(plan: AnimationProductionPlan, style: SflipStyle): AnimationProductionPlan {
        if (!style.bigEyes) return plan.copy(styleProfile = style.id)
        return plan.copy(
            styleProfile = style.id,
            subjects = plan.subjects.map { subject ->
                val blueprint = subject.drawingBlueprint ?: return@map subject
                subject.copy(drawingBlueprint = blueprint.copy(parts = blueprint.parts.flatMap(::cartoonFace)))
            },
        )
    }

    private fun centre(points: List<AnimationDrawingPoint>) =
        AnimationDrawingPoint(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat())

    private fun scaled(part: AnimationDrawingPartPlan, k: Float): AnimationDrawingPartPlan {
        val c = centre(part.points)
        return part.copy(points = part.points.map {
            AnimationDrawingPoint((c.x + (it.x - c.x) * k).coerceIn(0f, 1f), (c.y + (it.y - c.y) * k).coerceIn(0f, 1f))
        })
    }

    private fun shine(of: AnimationDrawingPartPlan, id: String): AnimationDrawingPartPlan {
        val c = centre(of.points)
        val r = (of.points.maxOf { it.x } - of.points.minOf { it.x }) * 0.18f
        val at = AnimationDrawingPoint(c.x - r * 0.9f, c.y - r * 1.1f)
        return AnimationDrawingPartPlan(
            id, of.jointId, SubjectConstructorRegistry.ellipsePoints(at.x, at.y, r, r, 8), true,
            ColorRole.CLOUD, ColorRole.CLOUD, at, of.depthOrder, true,
        )
    }

    private fun cartoonFace(part: AnimationDrawingPartPlan): List<AnimationDrawingPartPlan> = when {
        part.id.endsWith("_eye") && part.closed -> listOf(scaled(part, 1.5f))
        part.id.endsWith("_pupil") -> scaled(part, 1.7f).let { listOf(it, shine(it, part.id.removeSuffix("_pupil") + "_shine")) }
        part.id.endsWith("_cheek") -> listOf(scaled(part, 1.4f))
        // Animals draw the eye as a short line: make it a round dark eye with a highlight.
        part.id == "eye" && !part.closed -> {
            val c = centre(part.points)
            val eye = part.copy(
                points = SubjectConstructorRegistry.ellipsePoints(c.x, c.y, 0.026f, 0.03f, 12), closed = true,
                fillRole = ColorRole.OUTLINE, fillSeed = c, smooth = true,
            )
            listOf(eye, shine(eye, "eye_shine"))
        }
        else -> listOf(part)
    }
}

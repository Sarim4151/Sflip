package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationPlanIssueSeverity
import com.sarim.frameoverlay.model.AnimationStage

/**
 * Stories with several scenes on the built-in parser: split at scene markers, build each scene with
 * [DeterministicSceneCardFallback], then join them into one plan with back-to-back scene ranges.
 *
 * - Markers: a line starting "Scene <n>", "Cut to", "Meanwhile", "Later", "Next scene", "Fade to", or a blank line.
 * - A scene that starts with he/she/it/they gets the first being (has eyes) of the scene before it.
 * - A character that comes back keeps the colours it had when first seen (same name -> same look).
 * - If any scene cannot be built, returns null (Start then uses the local model and says so).
 */
object MultiSceneStoryPlanner {
    private val marker = Regex(
        """(?im)^\s*(?:scene\s*\d+\s*[:.\-–—]?|cut\s+to\s*[:,]?|meanwhile\s*,?|later\s*,?|next\s+scene\s*[:.,]?|fade\s+to\s*[:,]?)""",
    )
    private val leadingPronoun = Regex("""^\s*(he|she|it|they)\b""", RegexOption.IGNORE_CASE)

    fun splitScenes(script: String): List<String> {
        val withBreaks = marker.replace(script.trim()) { "\n\n" }
        return withBreaks.split(Regex("""\n\s*\n""")).map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun tryBuildPlan(script: String, fps: Int, stage: AnimationStage, defaultDurationSec: Float): AnimationProductionPlan? {
        if (script.length > 8000) return null
        val parts = splitScenes(script)
        if (parts.size < 2 || parts.size > 24) return null
        val plans = mutableListOf<AnimationProductionPlan>()
        var previousLead: String? = null
        for (raw in parts) {
            val text = previousLead?.let { lead -> leadingPronoun.replace(raw) { "The $lead" } } ?: raw
            val plan = DeterministicSceneCardFallback.tryBuildPlan(text, fps, stage, defaultDurationSec) ?: return null
            plans += plan
            // The lead is the first being (it has eyes) in the scene; props like trees never take a pronoun.
            previousLead = plan.subjects.firstOrNull { s -> s.drawingBlueprint?.joints?.any { it.id == "eyes" } == true }
                ?.name?.lowercase() ?: previousLead
        }
        return join(plans).takeIf { joined ->
            AnimationProductionPlanValidator.validate(joined).none { it.severity == AnimationPlanIssueSeverity.ERROR }
        }
    }

    fun join(plans: List<AnimationProductionPlan>): AnimationProductionPlan {
        val firstLook = HashMap<String, Map<String, com.sarim.frameoverlay.model.ColorRole?>>()
        var offset = 0
        val scenes = mutableListOf<com.sarim.frameoverlay.model.AnimationScenePlan>()
        val shots = mutableListOf<com.sarim.frameoverlay.model.AnimationShotPlan>()
        val subjects = mutableListOf<com.sarim.frameoverlay.model.AnimationSubjectPlan>()
        val actions = mutableListOf<com.sarim.frameoverlay.model.AnimationActionPlan>()
        plans.forEachIndexed { k, p ->
            val pre = "s${k + 1}_"
            fun sid(id: String) = pre + id
            p.scenes.forEach { sc ->
                scenes += sc.copy(
                    id = sid(sc.id), title = "Scene ${k + 1}: ${sc.title}",
                    startFrame = sc.startFrame + offset, endFrameExclusive = sc.endFrameExclusive + offset,
                    subjectIds = sc.subjectIds.map(::sid),
                    spatialRelations = sc.spatialRelations.map { it.copy(subjectId = sid(it.subjectId), targetId = sid(it.targetId)) },
                )
            }
            p.shots.forEach { sh ->
                shots += sh.copy(id = sid(sh.id), sceneId = sid(sh.sceneId), startFrame = sh.startFrame + offset, endFrameExclusive = sh.endFrameExclusive + offset)
            }
            p.subjects.forEach { s ->
                val key = s.name.lowercase()
                val bp = s.drawingBlueprint
                val kept = if (bp != null && firstLook.containsKey(key)) {
                    val look = firstLook.getValue(key)
                    bp.copy(parts = bp.parts.map { part -> if (part.id in look) part.copy(fillRole = look[part.id]) else part })
                } else bp
                if (bp != null && !firstLook.containsKey(key)) firstLook[key] = bp.parts.associate { it.id to it.fillRole }
                subjects += s.copy(id = sid(s.id), drawingBlueprint = kept)
            }
            p.actions.forEach { a ->
                actions += a.copy(
                    id = sid(a.id), sceneId = sid(a.sceneId), subjectId = sid(a.subjectId), shotId = a.shotId?.let(::sid),
                    startFrame = a.startFrame + offset, endFrameExclusive = a.endFrameExclusive + offset,
                    keyPoses = a.keyPoses.map { it.copy(frameIndex = it.frameIndex + offset) },
                )
            }
            offset += p.totalFrames
        }
        val first = plans.first()
        return first.copy(
            id = first.id + "_multi", name = "${plans.size}-scene story", totalFrames = offset,
            scenes = scenes, shots = shots, subjects = subjects, actions = actions,
            layers = emptyList(), cels = emptyList(), assets = plans.flatMap { it.assets }.distinctBy { it.id },
        )
    }
}

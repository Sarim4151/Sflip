package com.sarim.frameoverlay.pipeline

import com.sarim.frameoverlay.generation.CharacterIdentityRecord
import com.sarim.frameoverlay.generation.EnvironmentKitRecord
import com.sarim.frameoverlay.generation.EnvironmentMotionType
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationTransform2D

enum class AnimationPrincipleTag {
    ANTICIPATION,
    CONTACT,
    DOWN,
    PASSING,
    UP,
    EXPRESSION_BEAT,
    WEIGHT_SHIFT,
    ARC,
    FOLLOW_THROUGH,
    OVERLAPPING_ACTION,
    SECONDARY_MOTION,
    HOLD_SETTLE,
}

enum class ActionArchetype {
    WALK_CYCLE,
    RUN_CYCLE,
    KNEEL_DOWN,
    EXAMINE_AND_REACT,
    REACH_AND_TOUCH,
    TURN_AROUND,
    JUMP_AND_LAND,
    CUSTOM_ACTING,
}

data class PlannedPoseBeat(
    val frameIndex: Int,
    val principle: AnimationPrincipleTag,
    val poseDescription: String,
    val expression: String? = null,
    val secondaryMotionNote: String? = null,
    val footContactNote: String? = null,
    val jointTransforms: Map<String, AnimationTransform2D> = emptyMap(),
)

data class EnvironmentAnimationBeat(
    val layerId: String,
    val motionType: EnvironmentMotionType,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val cycleFrames: Int,
    val artworkBrief: String,
)

data class ActionBeatSpec(
    val id: String,
    val archetype: ActionArchetype,
    val description: String,
    val durationFrames: Int,
    val expression: String? = null,
)

data class PlannedSceneMotionResult(
    val plan: AnimationProductionPlan,
    val poseBeats: List<PlannedPoseBeat>,
    val environmentBeats: List<EnvironmentAnimationBeat>,
    val timelineSegments: List<TimelineSegmentPlan>,
)

/**
 * Deterministic animation action & motion planner (Phase C).
 *
 * Converts natural-language story briefs + reusable [CharacterIdentityRecord]s + [EnvironmentKitRecord]s
 * into structured scenes, shots, principle-tagged key poses (e.g., full 8-pose walk cycle with
 * Contact/Down/Passing/Up, anticipation, weight shift, follow-through, and hair/clothing secondary motion),
 * animated environment layer cels, and a validated [AnimationProductionPlan] ready for
 * [AutomaticFrameScheduler] and frame-by-frame raster materialization.
 */
object AnimationActionPlanner {

    /**
     * Parses a natural-language story brief into ordered [ActionBeatSpec]s.
     * Detects concrete 2D acting & locomotion verbs without requiring a cloud LLM call.
     */
    fun parseBriefIntoActionBeats(
        brief: String,
        fps: Int = 12,
        targetTotalFrames: Int = 96,
    ): List<ActionBeatSpec> {
        require(brief.isNotBlank()) { "Animation brief must not be blank." }
        val resolvedFps = fps.coerceIn(1, 30)
        val total = targetTotalFrames.coerceAtLeast(16)
        val lower = brief.lowercase()

        val detected = mutableListOf<Pair<ActionArchetype, String>>()
        if ("walk" in lower || "enter" in lower || "approach" in lower || "step" in lower) {
            detected += ActionArchetype.WALK_CYCLE to "Walk forward along a natural arc with alternating arm/leg swing and coat sway"
        }
        if ("run" in lower || "sprint" in lower || "dash" in lower) {
            detected += ActionArchetype.RUN_CYCLE to "Run forward with leaning torso, airborne stride, and trailing hair/clothing"
        }
        if ("turn" in lower || "look back" in lower) {
            detected += ActionArchetype.TURN_AROUND to "Turn head and torso smoothly with delayed hair and coat follow-through"
        }
        if ("jump" in lower || "leap" in lower) {
            detected += ActionArchetype.JUMP_AND_LAND to "Anticipation crouch, upward arc launch, apex stretch, and cushioned landing settle"
        }
        if ("kneel" in lower || "crouch" in lower || "squat" in lower) {
            detected += ActionArchetype.KNEEL_DOWN to "Shift weight downward, bend knees with balanced torso, and settle onto one knee"
        }
        if ("examin" in lower || "inspect" in lower || "surpris" in lower || "amaze" in lower || "gasp" in lower || "react" in lower) {
            detected += ActionArchetype.EXAMINE_AND_REACT to "Lean closer to examine subject, widen eyes in genuine surprise, brows lifted"
        }
        if ("touch" in lower || "reach" in lower || "grab" in lower || "hold" in lower) {
            detected += ActionArchetype.REACH_AND_TOUCH to "Anticipate shoulder shift, extend hand along a gentle arc, make soft contact, and settle"
        }
        if (detected.isEmpty()) {
            detected += ActionArchetype.CUSTOM_ACTING to brief.trim().take(160)
        }

        val perBeat = (total / detected.size).coerceAtLeast(resolvedFps.coerceAtMost(8))
        return detected.mapIndexed { idx, (archetype, desc) ->
            val duration = if (idx == detected.lastIndex) {
                (total - perBeat * idx).coerceAtLeast(8)
            } else {
                perBeat
            }
            val expr = when (archetype) {
                ActionArchetype.EXAMINE_AND_REACT -> if ("surpris" in lower || "gasp" in lower) "surprised" else "curious"
                ActionArchetype.REACH_AND_TOUCH -> "gentle awe"
                ActionArchetype.KNEEL_DOWN -> "focused curiosity"
                else -> "curious"
            }
            ActionBeatSpec(
                id = "beat-${idx + 1}",
                archetype = archetype,
                description = desc,
                durationFrames = duration,
                expression = expr,
            )
        }
    }

    /**
     * Expands an [ActionBeatSpec] into principle-tagged successive pose beats.
     * Walk cycles expand into full Contact -> Down -> Passing -> Up -> Opposite Contact/Down/Passing/Up
     * poses rather than sliding a static character image.
     */
    fun expandActionBeatPoses(
        beat: ActionBeatSpec,
        startFrame: Int,
        characterName: String,
    ): List<PlannedPoseBeat> {
        val endExclusive = startFrame + beat.durationFrames.coerceAtLeast(4)
        val span = (endExclusive - startFrame).coerceAtLeast(4)

        fun frameAt(fraction: Float): Int =
            (startFrame + (span - 1) * fraction).toInt().coerceIn(startFrame, endExclusive - 1)

        val templates: List<Triple<Float, AnimationPrincipleTag, Triple<String, String, String>>> = when (beat.archetype) {
            ActionArchetype.WALK_CYCLE -> listOf(
                Triple(0.00f, AnimationPrincipleTag.CONTACT, Triple("$characterName walk contact: left heel forward, right toe pushing off, right arm forward", "hair settles forward, coat hem trails back", "left-heel-strike")),
                Triple(0.14f, AnimationPrincipleTag.DOWN, Triple("$characterName walk down: weight drops onto front knee, hips lowest, head dips slightly", "hair bounces down, coat flares slightly", "left-foot-planted")),
                Triple(0.28f, AnimationPrincipleTag.PASSING, Triple("$characterName walk passing: body passes over planted left leg, right knee swings through", "coat swings behind hip", "left-mid-stance")),
                Triple(0.42f, AnimationPrincipleTag.UP, Triple("$characterName walk up: pushing off left ball of foot, head at highest point, right leg reaching forward", "hair lifts slightly at apex", "left-toe-off")),
                Triple(0.56f, AnimationPrincipleTag.CONTACT, Triple("$characterName walk opposite contact: right heel forward, left toe back, left arm forward", "hair trails slightly, coat swings opposite", "right-heel-strike")),
                Triple(0.70f, AnimationPrincipleTag.DOWN, Triple("$characterName walk opposite down: weight cushioned on right knee, shoulders relax downward", "coat hem dips with knee", "right-foot-planted")),
                Triple(0.84f, AnimationPrincipleTag.PASSING, Triple("$characterName walk opposite passing: left leg passes right knee cleanly along arc", "hair and sleeves overlap motion", "right-mid-stance")),
                Triple(0.96f, AnimationPrincipleTag.UP, Triple("$characterName walk opposite up: rising off right foot into next step settle", "soft overlapping settle in bangs and coat", "right-toe-off")),
            )
            ActionArchetype.RUN_CYCLE -> listOf(
                Triple(0.00f, AnimationPrincipleTag.CONTACT, Triple("$characterName run contact: strong forward torso lean, front foot strikes beneath center of mass", "hair streams back", "front-strike")),
                Triple(0.25f, AnimationPrincipleTag.DOWN, Triple("$characterName run squash/down: deep knee compression absorbing momentum", "coat whips behind", "compressed-stance")),
                Triple(0.50f, AnimationPrincipleTag.UP, Triple("$characterName run drive-off: powerful push-off with outstretched stride", "hair and coat fully extended backward", "airborne-launch")),
                Triple(0.80f, AnimationPrincipleTag.FOLLOW_THROUGH, Triple("$characterName run opposite contact: opposite knee drives forward into next stride", "secondary fabric ripple", "opposite-strike")),
            )
            ActionArchetype.KNEEL_DOWN -> listOf(
                Triple(0.00f, AnimationPrincipleTag.ANTICIPATION, Triple("$characterName anticipation before kneeling: slight upward breath and weight shift back onto heel", "coat hangs vertical", "both-feet-planted")),
                Triple(0.35f, AnimationPrincipleTag.WEIGHT_SHIFT, Triple("$characterName descending into kneel: torso leans forward for balance, front knee bends, back heel lifts", "coat hem sweeps downward, hair falls forward", "front-foot-back-toe")),
                Triple(0.72f, AnimationPrincipleTag.CONTACT, Triple("$characterName kneeling contact: back knee touches ground softly, hand rests near front thigh", "coat folds drape over ground", "one-knee-contact")),
                Triple(0.95f, AnimationPrincipleTag.HOLD_SETTLE, Triple("$characterName kneeling settle: balanced attentive posture leaning slightly toward subject", "hair strands settle around cheek", "stable-kneel")),
            )
            ActionArchetype.EXAMINE_AND_REACT -> listOf(
                Triple(0.00f, AnimationPrincipleTag.ARC, Triple("$characterName leaning closer to examine subject carefully, narrowed curious gaze", "bangs drift slightly forward", "stable-base")),
                Triple(0.38f, AnimationPrincipleTag.ANTICIPATION, Triple("$characterName tiny recoil anticipation as subject glows brighter", "shoulders tense subtly", "stable-base")),
                Triple(0.65f, AnimationPrincipleTag.EXPRESSION_BEAT, Triple("$characterName genuine surprise: eyes wide with bright highlights, eyebrows lifted, slight head tilt back", "loose hair locks lift slightly from quick recoil", "stable-base")),
                Triple(0.94f, AnimationPrincipleTag.FOLLOW_THROUGH, Triple("$characterName softened wonder expression, shoulders relax while staying attentive", "hair and collar settle softly", "stable-base")),
            )
            ActionArchetype.REACH_AND_TOUCH -> listOf(
                Triple(0.00f, AnimationPrincipleTag.ANTICIPATION, Triple("$characterName anticipation: shoulder draws back slightly, fingers relax open before reaching", "sleeve cuff shifts", "stable-base")),
                Triple(0.42f, AnimationPrincipleTag.ARC, Triple("$characterName arm extends forward along a graceful curved arc toward target, fingers gently parted", "sleeve folds lag behind wrist motion", "stable-base")),
                Triple(0.75f, AnimationPrincipleTag.CONTACT, Triple("$characterName fingertips make delicate contact with target, subtle warm bounce light on hand and face", "hair frames smiling/awed face", "fingertip-contact")),
                Triple(0.96f, AnimationPrincipleTag.HOLD_SETTLE, Triple("$characterName gentle held settle with calm breathing motion and soft expression", "subtle sleeve and hair settle", "fingertip-contact")),
            )
            ActionArchetype.TURN_AROUND -> listOf(
                Triple(0.00f, AnimationPrincipleTag.ANTICIPATION, Triple("$characterName anticipation: eyes and chin lead turn slightly", "hair still facing prior direction", "pivoting-foot")),
                Triple(0.45f, AnimationPrincipleTag.ARC, Triple("$characterName mid-turn three-quarter silhouette pivoting smoothly on ball of foot", "coat tails and hair swing behind turn", "pivoting-foot")),
                Triple(0.90f, AnimationPrincipleTag.FOLLOW_THROUGH, Triple("$characterName completed turn with overlapping hair and coat settle", "bangs swing past and settle", "both-feet-planted")),
            )
            ActionArchetype.JUMP_AND_LAND -> listOf(
                Triple(0.00f, AnimationPrincipleTag.ANTICIPATION, Triple("$characterName crouch anticipation: knees bent, arms swung back", "coat bunches slightly", "both-feet-planted")),
                Triple(0.30f, AnimationPrincipleTag.UP, Triple("$characterName launch upward with stretched line of action", "hair and coat trail downward", "airborne")),
                Triple(0.62f, AnimationPrincipleTag.ARC, Triple("$characterName apex hang at top of parabolic arc, knees tucked", "hair floats at apex", "airborne")),
                Triple(0.92f, AnimationPrincipleTag.FOLLOW_THROUGH, Triple("$characterName cushioned landing squash and recovery to balanced stance", "coat settles downward", "both-feet-planted")),
            )
            ActionArchetype.CUSTOM_ACTING -> listOf(
                Triple(0.00f, AnimationPrincipleTag.ANTICIPATION, Triple("$characterName opening anticipation pose for: ${beat.description}", "soft hair/clothing readiness", "planted")),
                Triple(0.50f, AnimationPrincipleTag.ARC, Triple("$characterName main expressive action peak: ${beat.description}", "overlapping hair and sleeve motion", "active")),
                Triple(0.92f, AnimationPrincipleTag.FOLLOW_THROUGH, Triple("$characterName follow-through and balanced settle: ${beat.description}", "gentle secondary settle", "settled")),
            )
        }

        val emittedFrames = mutableSetOf<Int>()
        return templates.mapNotNull { (frac, principle, details) ->
            var f = frameAt(frac)
            while (f in emittedFrames && f < endExclusive - 1) f++
            if (!emittedFrames.add(f)) return@mapNotNull null
            PlannedPoseBeat(
                frameIndex = f,
                principle = principle,
                poseDescription = details.first,
                expression = beat.expression,
                secondaryMotionNote = details.second,
                footContactNote = details.third,
                jointTransforms = HumanPoseLandmarkGenerator.generate(beat.archetype, frac),
            )
        }
    }

    /**
     * Builds a complete, validated [AnimationProductionPlan] combining:
     * - Character identity record & model-sheet assets
     * - Layered environment & prop assets + animated environment cels for non-STATIC layers
     * - Multi-beat character action plans with principle-tagged key poses
     * - Long-form 1,000-frame native timeline segmentation
     */
    fun buildProductionPlan(
        planId: String,
        title: String,
        brief: String,
        character: CharacterIdentityRecord,
        environment: EnvironmentKitRecord,
        fps: Int = 12,
        totalFrames: Int = 96,
        stage: AnimationStage = AnimationStage(1280, 720),
        cadence: TimingCadence = TimingCadence.TWOS,
    ): PlannedSceneMotionResult {
        val resolvedFps = fps.coerceIn(1, 30)
        val resolvedFrames = totalFrames.coerceAtLeast(16)
        val beats = parseBriefIntoActionBeats(brief, resolvedFps, resolvedFrames)

        val scenes = mutableListOf<AnimationScenePlan>()
        val shots = mutableListOf<AnimationShotPlan>()
        val actions = mutableListOf<AnimationActionPlan>()
        val allPoseBeats = mutableListOf<PlannedPoseBeat>()

        var cursor = 0
        beats.forEachIndexed { idx, beat ->
            val start = cursor
            val end = if (idx == beats.lastIndex) resolvedFrames else (cursor + beat.durationFrames).coerceAtMost(resolvedFrames)
            if (end <= start) return@forEachIndexed
            val sceneId = "scene-${idx + 1}"
            val shotId = "shot-${idx + 1}"
            scenes += AnimationScenePlan(
                id = sceneId,
                title = beat.archetype.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
                startFrame = start,
                endFrameExclusive = end,
            )
            shots += AnimationShotPlan(
                id = shotId,
                sceneId = sceneId,
                startFrame = start,
                endFrameExclusive = end,
                description = beat.description,
                cameraIntent = if (beat.archetype == ActionArchetype.EXAMINE_AND_REACT) "medium close-up" else "medium full shot",
            )
            val expanded = expandActionBeatPoses(
                beat = beat.copy(durationFrames = end - start),
                startFrame = start,
                characterName = character.spec.name,
            )
            allPoseBeats += expanded
            actions += AnimationActionPlan(
                id = "action-${idx + 1}",
                sceneId = sceneId,
                shotId = shotId,
                subjectId = character.spec.id,
                startFrame = start,
                endFrameExclusive = end,
                actionName = beat.archetype.name.lowercase(),
                motionIntent = beat.description,
                method = AnimationMethod.FRAME_BY_FRAME,
                keyPoses = expanded.map { pose ->
                    AnimationKeyPosePlan(
                        frameIndex = pose.frameIndex,
                        description = "${pose.poseDescription} [${pose.principle.name}; secondary: ${pose.secondaryMotionNote}; contact: ${pose.footContactNote}]",
                        expression = pose.expression,
                        jointTransforms = pose.jointTransforms,
                    )
                },
            )
            cursor = end
        }

        val envLayers = environment.toAnimationLayerPlans()
        val charLayerOrder = (envLayers.maxOfOrNull { it.order } ?: 0) + 1
        val charLayer = AnimationLayerPlan(
            id = "layer-char-${character.spec.id}",
            name = character.spec.name,
            order = charLayerOrder,
            role = "character",
            subjectId = character.spec.id,
        )
        val allLayers = envLayers + charLayer

        val envBeats = mutableListOf<EnvironmentAnimationBeat>()
        val envCels = mutableListOf<AnimationCelPlan>()
        environment.spec.layers.forEach { layerSpec ->
            val storedAsset = environment.layerAssets[layerSpec.layerId]
            if (layerSpec.motionType == EnvironmentMotionType.STATIC) {
                envCels += AnimationCelPlan(
                    id = "cel-env-${layerSpec.layerId}-hold",
                    layerId = layerSpec.layerId,
                    startFrame = 0,
                    endFrameExclusive = resolvedFrames,
                    assetId = storedAsset?.assetId,
                    artworkBrief = if (storedAsset == null) layerSpec.description else null,
                )
            } else {
                // Emit actual animated environment cycle cels (not a single static held image)
                val cycleStep = (resolvedFps / 2).coerceIn(4, 12)
                var f = 0
                var cycleIdx = 0
                while (f < resolvedFrames) {
                    val end = (f + cycleStep).coerceAtMost(resolvedFrames)
                    val phase = cycleIdx % 4
                    val briefText = "${layerSpec.name} animated phase ${phase + 1}/4 (${layerSpec.motionType.name.lowercase().replace('_', ' ')}): ${layerSpec.description}"
                    envBeats += EnvironmentAnimationBeat(
                        layerId = layerSpec.layerId,
                        motionType = layerSpec.motionType,
                        startFrame = f,
                        endFrameExclusive = end,
                        cycleFrames = cycleStep * 4,
                        artworkBrief = briefText,
                    )
                    envCels += AnimationCelPlan(
                        id = "cel-env-${layerSpec.layerId}-f$f",
                        layerId = layerSpec.layerId,
                        startFrame = f,
                        endFrameExclusive = end,
                        assetId = if (phase == 0) storedAsset?.assetId else null,
                        artworkBrief = briefText,
                    )
                    f = end
                    cycleIdx++
                }
            }
        }

        val allAssets = (character.toAnimationAssetPlans() + environment.toAnimationAssetPlans()).distinctBy { it.id }
        val basePlan = AnimationProductionPlan(
            id = planId,
            name = title,
            fps = resolvedFps,
            stage = stage,
            totalFrames = resolvedFrames,
            styleProfile = character.spec.artStyle,
            scenes = scenes,
            shots = shots,
            subjects = listOf(character.toAnimationSubjectPlan(AnimationMethod.FRAME_BY_FRAME)),
            assets = allAssets,
            layers = allLayers,
            cels = envCels,
            actions = actions,
        )
        AnimationProductionPlanValidator.requireValid(basePlan)

        val scheduled = AutomaticFrameScheduler.schedule(
            plan = basePlan,
            cadence = cadence,
            includeSecondaryMotion = true,
        )
        return PlannedSceneMotionResult(
            plan = scheduled.updatedPlan,
            poseBeats = allPoseBeats,
            environmentBeats = envBeats,
            timelineSegments = scheduled.timelineSegments,
        )
    }
}

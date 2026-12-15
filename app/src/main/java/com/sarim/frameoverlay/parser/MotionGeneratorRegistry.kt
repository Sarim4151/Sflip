package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationTransform2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Supported interpolation / easing curves for deterministic 2D motion generation. */
enum class MotionEasing {
    LINEAR,
    EASE_IN,
    EASE_OUT,
    EASE_IN_OUT,
    EASE_IN_CUBIC,
    EASE_OUT_CUBIC,
    EASE_IN_OUT_CUBIC,
    GRAVITY,
    DECELERATE_STOP,
    OVERSHOOT;

    fun evaluate(rawT: Float): Float {
        val t = rawT.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> t
            EASE_IN, GRAVITY -> t * t
            EASE_OUT -> 1f - (1f - t) * (1f - t)
            EASE_IN_OUT -> if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f).pow(2) / 2f
            EASE_IN_CUBIC -> t * t * t
            EASE_OUT_CUBIC, DECELERATE_STOP -> 1f - (1f - t).pow(3)
            EASE_IN_OUT_CUBIC -> if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f
            OVERSHOOT -> {
                val c1 = 1.35f
                val c3 = c1 + 1f
                1f + c3 * (t - 1f).pow(3) + c1 * (t - 1f).pow(2)
            }
        }
    }

    companion object {
        fun parseOrNull(raw: String?): MotionEasing? {
            if (raw.isNullOrBlank()) return null
            val normalized = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
            return when (normalized) {
                "LINEAR", "CONSTANT" -> LINEAR
                "EASE_IN", "ACCELERATE", "SLOW_START" -> EASE_IN
                "EASE_OUT", "DECELERATE", "SLOW_STOP", "SMOOTH_STOP" -> EASE_OUT
                "EASE_IN_OUT", "SMOOTH", "SMOOTHSTEP" -> EASE_IN_OUT
                "EASE_IN_CUBIC" -> EASE_IN_CUBIC
                "EASE_OUT_CUBIC" -> EASE_OUT_CUBIC
                "EASE_IN_OUT_CUBIC" -> EASE_IN_OUT_CUBIC
                "GRAVITY" -> GRAVITY
                "DECELERATE_STOP", "SLIDE_STOP" -> DECELERATE_STOP
                "OVERSHOOT", "FOLLOW_THROUGH" -> OVERSHOOT
                else -> runCatching { valueOf(normalized) }.getOrNull()
            }
        }
    }
}

/** Named deterministic motion generator families. */
enum class MotionKind {
    MOVE,
    SLIDE,
    WALK,
    RUN,
    CHASE,
    FALL,
    BOUNCE,
    ROLL,
    FLY,
    SWIM,
    ROTATE,
    TURN,
    SCALE,
    GROW,
    JUMP,
    WAVE,
    DANCE,
    SWAY,
    OPEN_CLOSE,
    PICK_UP,
    PLACE,
    CONVERSE,
    REACT,
    FALL_RAIN,
    MORPH,
    FOLLOW_PATH,
    STOP_AND_HOLD,
    SQUASH_AND_STRETCH,
    ANTICIPATION_FOLLOW_THROUGH;

    companion object {
        fun infer(text: String): MotionKind {
            val lower = text.lowercase()
            return when {
                Regex("""\b(bounce|bounces|bouncing|rebound|rebounds)\b""").containsMatchIn(lower) -> BOUNCE
                Regex("""\b(jump|jumps|jumping|hop|hops|hopping|leap|leaps|leaping)\b""").containsMatchIn(lower) -> JUMP
                Regex("""\b(fly|flies|flying|flap|flaps|flapping|soar|soars)\b""").containsMatchIn(lower) -> FLY
                Regex("""\b(swim|swims|swimming)\b""").containsMatchIn(lower) -> SWIM
                Regex("""\b(dance|dances|dancing|danced|twirl|twirls|twirling|boogie|boogies)\b""").containsMatchIn(lower) -> DANCE
                Regex("""\b(wave|waves|waving)\b""").containsMatchIn(lower) -> WAVE
                Regex("""\b(sway|sways|swaying|wind)\b""").containsMatchIn(lower) -> SWAY
                Regex("""\b(open|opens|opening|close|closes|closing|open_close|shut|shuts)\b""").containsMatchIn(lower) -> OPEN_CLOSE
                Regex("""\b(morph|morphs|morphing|transform|transforms|transforming|turns?\s+into|changes?\s+into)\b""").containsMatchIn(lower) -> MORPH
                Regex("""\b(pick\s+up|picks\s+up|picking\s+up|lift|lifts|lifting|grab|grabs|grabbing)\b""").containsMatchIn(lower) -> PICK_UP
                Regex("""\b(place|places|placing|put\s+down|puts\s+down|set\s+down|sets\s+down)\b""").containsMatchIn(lower) -> PLACE
                Regex("""\b(converse|converses|conversing|talk|talks|talking|chat|chats|chatting|speak|speaks|speaking|says?|said|asks?|asked|shouts?|shouted|replies|replied|whispers?|whispered|tells?|told|gesture|gestures)\b""").containsMatchIn(lower) -> CONVERSE
                Regex("""\b(react|reacts|reacting|startle|startles|startled|surprised|flinch|flinches|gasp|gasps)\b""").containsMatchIn(lower) -> REACT
                Regex("""\b(fall_rain|rain\s+falls|raining|drizzle|downpour)\b""").containsMatchIn(lower) -> FALL_RAIN
                Regex("""\b(chase|chases|chasing|pursue|pursues|pursuing|follows?\s+(?:after|it|him|her|them))\b""").containsMatchIn(lower) -> CHASE
                Regex("""\b(grow|grows|growing|bloom|blooms|sprout|sprouts)\b""").containsMatchIn(lower) -> GROW
                Regex("""\b(run|runs|running|sprint|sprints|dash|dashes|gallops?|galloping|trots?|trotting|jogs?|jogging)\b""").containsMatchIn(lower) -> RUN
                Regex("""\b(walk|walks|walking|stroll|strolls|march|marches|enter|enters)\b""").containsMatchIn(lower) -> WALK
                Regex("""\b(roll|rolls|rolling)\b""").containsMatchIn(lower) -> ROLL
                Regex("""\b(fall|falls|falling|drop|drops|dropping)\b""").containsMatchIn(lower) -> FALL
                Regex("""\b(anticipate|anticipation|overshoot|follow[\s_-]?through)\b""").containsMatchIn(lower) -> ANTICIPATION_FOLLOW_THROUGH
                Regex("""\b(squash|stretch|squish|pulse)\b""").containsMatchIn(lower) -> SQUASH_AND_STRETCH
                Regex("""\b(follow[\s_-]?path|path|arc|curve|orbit|zigzag|waypoint)\b""").containsMatchIn(lower) -> FOLLOW_PATH
                Regex("""\b(turn|turns|turning)\b""").containsMatchIn(lower) -> TURN
                Regex("""\b(rotate|rotates|rotating|spin|spins|spinning|tilt)\b""").containsMatchIn(lower) -> ROTATE
                Regex("""\b(scale|scales|scaling|shrink|shrinks|shrinking|expand|zoom)\b""").containsMatchIn(lower) -> SCALE
                Regex("""\b(slide|slides|sliding|glide|glides|gliding|skid|skids)\b""").containsMatchIn(lower) -> SLIDE
                Regex("""\b(move|moves|moving|drive|drives|driving|sail|sails|sailing|ride|rides|riding|cruise|cruises|steam|steams|speed|speeds|travel|cross|drift|push|drag|shift|launch|launches|rise|rises|float|floats)\b""").containsMatchIn(lower) -> MOVE
                Regex("""\b(stop[_\s-]?and[_\s-]?hold|hold|holds|holding|stop|stops|stopped|rest|rests|resting|still|stationary|idle|motionless|wait|freeze|watch|watches|watching)\b""").containsMatchIn(lower) -> STOP_AND_HOLD
                else -> MOVE
            }
        }
    }
}

/** Semantic direction constants for motion generation and script reconciliation. */
enum class MotionDirection {
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
    UP,
    DOWN,
    UP_RIGHT,
    UP_LEFT,
    DOWN_RIGHT,
    DOWN_LEFT,
    CLOCKWISE,
    COUNTER_CLOCKWISE,
    STATIONARY;

    companion object {
        fun parseOrNull(raw: String?): MotionDirection? {
            if (raw.isNullOrBlank()) return null
            val key = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
            return when (key) {
                "LEFT_TO_RIGHT", "RIGHT", "RIGHTWARD", "EAST", "FORWARD" -> LEFT_TO_RIGHT
                "RIGHT_TO_LEFT", "LEFT", "LEFTWARD", "WEST", "BACKWARD" -> RIGHT_TO_LEFT
                "UP", "UPWARD", "BOTTOM_TO_TOP", "NORTH", "RISE" -> UP
                "DOWN", "DOWNWARD", "TOP_TO_BOTTOM", "SOUTH", "FALL" -> DOWN
                "UP_RIGHT", "DIAGONAL_UP_RIGHT" -> UP_RIGHT
                "UP_LEFT", "DIAGONAL_UP_LEFT" -> UP_LEFT
                "DOWN_RIGHT", "DIAGONAL_DOWN_RIGHT" -> DOWN_RIGHT
                "DOWN_LEFT", "DIAGONAL_DOWN_LEFT" -> DOWN_LEFT
                "CLOCKWISE", "CW" -> CLOCKWISE
                "COUNTER_CLOCKWISE", "ANTICLOCKWISE", "CCW" -> COUNTER_CLOCKWISE
                "STATIONARY", "NONE", "HOLD", "STILL" -> STATIONARY
                else -> runCatching { valueOf(key) }.getOrNull()
            }
        }
    }
}

/** Evaluated stage-space pose sample for a single frame. */
data class SampledStagePose(
    val frameIndex: Int,
    val x: Float,
    val y: Float,
    val rotationDegrees: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val description: String = "Motion sample",
    val secondaryJointRotations: Map<String, Float> = emptyMap(),
    val secondaryJointScaleX: Map<String, Float> = emptyMap(),
)

/** Parameter bag passed to any [MotionGenerator]. */
data class MotionSpec(
    val kind: MotionKind,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val fps: Int,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val startRotationDegrees: Float = 0f,
    val endRotationDegrees: Float = 0f,
    val startScaleX: Float = 1f,
    val startScaleY: Float = 1f,
    val endScaleX: Float = 1f,
    val endScaleY: Float = 1f,
    val easing: MotionEasing = MotionEasing.EASE_IN_OUT,
    val direction: MotionDirection? = null,
    val speed: Float = 1f,
    val holdFraction: Float = 0f,
    val groundY: Float? = null,
    val subjectScaleX: Float = 0.20f,
    val subjectScaleY: Float = 0.14f,
    val bottomLocalY: Float = 0.95f,
    val stage: AnimationStage = AnimationStage(1920, 1080),
    val bounceCount: Int = 1,
    val jumpHeight: Float = 0.22f,
    val squashIntensity: Float = 0.24f,
    val anticipationFraction: Float = 0.12f,
    val followThroughFraction: Float = 0.14f,
    val waypoints: List<AnimationDrawingPoint> = emptyList(),
    val secondaryJointIds: List<String> = emptyList(),
    val holdSecondaryRotations: Map<String, Float> = emptyMap(),
    val holdSecondaryScaleX: Map<String, Float> = emptyMap(),
    val intent: String = "Follow the described motion.",
    /** Quoted words being spoken; empty = generic lip flap. */
    val speech: String = "",
    /** Mirrored subjects face screen-left; articulated poses flip their forward direction. */
    val facingLeft: Boolean = false,
) {
    val facingSign: Float get() = if (facingLeft) -1f else 1f

    /** Travel direction when the subject moves horizontally, otherwise the facing direction. */
    val forwardSign: Float get() = when {
        endX - startX > 0.01f -> 1f
        endX - startX < -0.01f -> -1f
        else -> facingSign
    }
}

/** Extensible motion generator contract producing frame-indexed stage poses. */
fun interface MotionGenerator {
    fun generate(spec: MotionSpec): List<SampledStagePose>
}

/**
 * Reusable registry of deterministic 2D animation motion generators.
 *
 * All 12 core motion families emit actual intermediate frame poses (not repeated metadata),
 * preserving exact frame timing, deceleration, ground contact and final holds.
 */
object MotionGeneratorRegistry {
    private val generators = LinkedHashMap<MotionKind, MotionGenerator>()

    init {
        registerDefaults()
    }

    fun register(kind: MotionKind, generator: MotionGenerator) {
        synchronized(generators) {
            generators[kind] = generator
        }
    }

    fun generatorFor(kind: MotionKind): MotionGenerator =
        synchronized(generators) {
            generators[kind]
                ?: throw IllegalArgumentException("No motion generator registered for kind: ${kind.name}")
        }

    fun supportedKinds(): Set<MotionKind> =
        synchronized(generators) { generators.keys.toSet() }

    fun generate(spec: MotionSpec): List<SampledStagePose> {
        require(spec.endFrameExclusive > spec.startFrame) { "Motion frame range must be non-empty." }
        return generatorFor(spec.kind).generate(spec)
    }

    /** Eyes close for 3 frames about every 3 s (at 24 fps); characters start out of step by stage position. */
    const val BLINK_PERIOD = 74
    const val BLINK_SCALE = 0.12f
    private val SITS = Regex("""\bsits?\b|\bsitting\b""", RegexOption.IGNORE_CASE)
    /** Hip drop for sitting on the ground, as a share of the subject's height (hip-to-foot of the human rig). */
    const val SIT_DROP = 0.29f
    /** Cape degrees per stage-width moved in one frame (walk ≈ 0.005/frame → ≈ 7°), capped. */
    const val CAPE_TRAIL = 1500f
    const val CAPE_MAX = 16f
    const val TAIL_STIFFNESS = 0.22f
    /** Hair/ear sway: degrees per stage-height moved in one frame (a jump bounces them), capped. */
    const val HAIR_BOUNCE = 600f
    const val SWAY_MAX = 14f
    const val TAIL_DAMPING = 0.78f
    /** Atoms turn once every 2 s at 24 fps. */
    const val SPIN_DEGREES_PER_FRAME = 7.5f
    /** Dance tempo (120 bpm), hop height (share of body height) and side step (share of body width). */
    const val DANCE_BEATS_PER_SECOND = 2f
    const val DANCE_HOP = 0.10f
    const val DANCE_STEP = 0.18f
    /** Quick happy tail wag (about 3 beats a second at 24 fps) on frames where nothing else moves the tail. */
    fun withTailWag(poses: List<AnimationKeyPosePlan>, blueprint: AnimationDrawingBlueprint): List<AnimationKeyPosePlan> {
        if (blueprint.joints.none { it.id == "tail" }) return poses
        // Only a held tail wags (e.g. sitting); a tail the stride is swinging is left alone.
        val held = poses.map { it.jointTransforms["tail"]?.rotationDegrees ?: 0f }.distinct().size <= 1
        if (!held) return poses
        return poses.map { p ->
            val base = p.jointTransforms["tail"]?.rotationDegrees ?: 0f
            p.copy(jointTransforms = p.jointTransforms + ("tail" to AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = base + sin(p.frameIndex * 0.8f) * 18f)))
        }
    }

    /** Pupils shift toward [side] (+1 right, -1 left) for the whole shot. */
    fun withGaze(poses: List<AnimationKeyPosePlan>, side: Float): List<AnimationKeyPosePlan> =
        poses.map { it.copy(jointTransforms = it.jointTransforms + ("gaze" to AnimationTransform2D(x = side * GAZE_SHIFT, y = 0f))) }

    const val GAZE_SHIFT = 0.007f

    /**
     * Mouth shape per frame from the spoken words (no audio): the classic 2D mouth set read from letters.
     * Returns (jaw opening in degrees, mouth width 1 = normal, < 1 = rounded) for each of [count] frames.
     * The words are spread evenly over the shot; each frame eases 60% toward its letter's shape.
     */
    fun mouthShapes(speech: String, count: Int): List<Pair<Float, Float>> {
        val letters = speech.lowercase().filter { it.isLetter() || it == ' ' }.trim()
        if (letters.isEmpty() || count <= 0) return List(count.coerceAtLeast(0)) { 0f to 1f }
        var open = 0f
        var width = 1f
        return (0 until count).map { i ->
            // The last frames close the mouth after the line ends.
            val c = if (i >= count - 2) ' ' else letters[(i * letters.length / max(1, count - 2)).coerceAtMost(letters.length - 1)]
            val (o, w) = when (c) {
                'm', 'b', 'p', ' ' -> 0f to 1f
                'f', 'v' -> 6f to 1f
                'a', 'e', 'i', 'y' -> 30f to 1f
                'o', 'u', 'w', 'q' -> 22f to 0.7f
                else -> 12f to 1f
            }
            open += (o - open) * 0.6f
            width += (w - width) * 0.6f
            open to width
        }
    }

    fun isBlinkFrame(frame: Int, anchorX: Float): Boolean =
        frame >= 12 && (frame + (anchorX * 40f).toInt()) % BLINK_PERIOD in 0..2

    /**
     * Converts stage-space [SampledStagePose] entries into validated [AnimationKeyPosePlan]
     * records referencing the blueprint's local coordinate frame (`root` plus any secondary joints).
     */
    fun toKeyPosePlans(
        samples: List<SampledStagePose>,
        blueprint: AnimationDrawingBlueprint,
    ): List<AnimationKeyPosePlan> {
        val validJointIds = blueprint.joints.map { it.id }.toSet()
        // Deduplicate by frameIndex keeping the latest sample to satisfy unique key-pose frame constraint.
        val byFrame = LinkedHashMap<Int, SampledStagePose>(samples.size)
        samples.forEach { sample -> byFrame[sample.frameIndex] = sample }
        var lastX: Float? = null
        var lastY: Float? = null
        var capeAngle = 0f
        var tailAngle = 0f
        var tailVel = 0f
        var swayAngle = 0f
        var swayVel = 0f
        return byFrame.values.sortedBy { it.frameIndex }.map { sample ->
            val transforms = LinkedHashMap<String, AnimationTransform2D>()
            // Follow-through: the cape eases toward trailing behind the travel direction, and settles back when the body stops.
            val dx = lastX?.let { sample.x - it } ?: 0f
            lastX = sample.x
            capeAngle += ((dx * CAPE_TRAIL).coerceIn(-CAPE_MAX, CAPE_MAX) - capeAngle) * 0.3f
            // Hair and ears: a spring pulled toward trailing the travel, so they lag on starts and overshoot on stops.
            val dy = sample.y - (lastY ?: sample.y)
            lastY = sample.y
            swayVel = swayVel * TAIL_DAMPING + ((dx * CAPE_TRAIL + dy * HAIR_BOUNCE).coerceIn(-SWAY_MAX, SWAY_MAX) - swayAngle) * TAIL_STIFFNESS
            swayAngle += swayVel
            transforms["root"] = AnimationTransform2D(
                x = (sample.x - blueprint.anchorX) / blueprint.scaleX,
                y = (sample.y - blueprint.anchorY) / blueprint.scaleY,
                rotationDegrees = sample.rotationDegrees,
                scaleX = sample.scaleX.coerceIn(0.1f, 4f),
                scaleY = sample.scaleY.coerceIn(0.1f, 4f),
            )
            val secondaryIds = (sample.secondaryJointRotations.keys + sample.secondaryJointScaleX.keys)
            secondaryIds.forEach { jointId ->
                if (jointId != "root" && jointId in validJointIds) {
                    val angle = sample.secondaryJointRotations[jointId] ?: 0f
                    val sx = (sample.secondaryJointScaleX[jointId] ?: 1f).coerceIn(0.12f, 4f)
                    if (angle.isFinite() && sx.isFinite()) {
                        transforms[jointId] = AnimationTransform2D(
                            x = 0f,
                            y = 0f,
                            rotationDegrees = angle,
                            scaleX = sx,
                            scaleY = 1f,
                        )
                    }
                }
            }
            // Follow-through: when the stride stops driving the tail, it overshoots and settles like a spring.
            val drivenTail = sample.secondaryJointRotations["tail"]
            if (drivenTail != null) {
                tailVel = drivenTail - tailAngle
                tailAngle = drivenTail
            } else if ("tail" in validJointIds && (abs(tailAngle) > 0.05f || abs(tailVel) > 0.05f)) {
                tailVel = tailVel * TAIL_DAMPING - tailAngle * TAIL_STIFFNESS
                tailAngle += tailVel
                transforms["tail"] = AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = tailAngle)
            }
            if (abs(swayAngle) > 0.05f) {
                // Hanging parts (pivot on top) trail with +angle; upright ears (pivot at the base) with -angle.
                listOf("hair" to 1f, "flop_ear" to 1f, "ears" to -1f).forEach { (id, sign) ->
                    if (id in validJointIds && id !in transforms) transforms[id] = AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = swayAngle * sign)
                }
            }
            if ("cape" in validJointIds && abs(capeAngle) > 0.05f) {
                transforms["cape"] = AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = capeAngle)
            }
            if ("flame" in validJointIds) { // fire flickers: two out-of-step waves so it never looks like a loop
                val f = sample.frameIndex.toFloat()
                transforms["flame"] = AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = sin(f * 0.53f) * 3f, scaleX = 1f + sin(f * 1.3f) * 0.05f, scaleY = 1f + sin(f * 0.9f) * 0.09f + sin(f * 2.1f) * 0.04f)
            }
            if ("helix" in validJointIds) { // DNA turns: width swings like a twisting ribbon
                transforms["helix"] = AnimationTransform2D(x = 0f, y = 0f, scaleX = 0.3f + 0.7f * abs(kotlin.math.cos(sample.frameIndex * 0.08f)))
            }
            if ("rotor" in validJointIds) { // blades blur: width swings fast between full and thin
                transforms["rotor"] = AnimationTransform2D(x = 0f, y = 0f, scaleX = 0.15f + 0.85f * abs(kotlin.math.cos(sample.frameIndex * 1.1f)))
            }
            if ("ripples" in validJointIds) { // water: ripples drift side to side and stretch, slow and out of step
                val f = sample.frameIndex.toFloat()
                transforms["ripples"] = AnimationTransform2D(x = sin(f * 0.11f) * 0.03f, y = 0f, scaleX = 1f + sin(f * 0.17f) * 0.10f)
            }
            if ("spin" in validJointIds) {
                transforms["spin"] = AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = (sample.frameIndex * SPIN_DEGREES_PER_FRAME) % 360f)
            }
            if ("eyes" in validJointIds && isBlinkFrame(sample.frameIndex, blueprint.anchorX)) {
                transforms["eyes"] = AnimationTransform2D(x = 0f, y = 0f, scaleY = BLINK_SCALE)
            }
            AnimationKeyPosePlan(
                frameIndex = sample.frameIndex,
                description = sample.description.ifBlank { "Motion frame ${sample.frameIndex}" },
                jointTransforms = transforms,
            )
        }
    }

    /**
     * Builds per-frame [AnimationKeyPosePlan]s for a scene-card subject using:
     * 1. Explicit sequential [AnimationSceneCardSubject.actions] if provided, else
     * 2. Explicit [AnimationSceneCardSubject.keyframes] enriched with the inferred [MotionKind]
     *    and easing curve so moving segments produce genuinely eased intermediate frames and flat
     *    trailing segments produce rock-steady holds.
     */
    fun buildSubjectKeyPoses(
        subject: AnimationSceneCardSubject,
        blueprint: AnimationDrawingBlueprint,
        sceneStartFrame: Int,
        frameCount: Int,
        fps: Int,
        groundY: Float?,
        stage: AnimationStage,
        bottomLocalY: Float,
        secondaryJointIds: List<String>,
    ): List<AnimationKeyPosePlan> {
        require(frameCount >= 2) { "A scene needs at least 2 frames." }
        val sceneEnd = sceneStartFrame + frameCount

        if (subject.actions.isNotEmpty()) {
            val composed = composeSequentialActions(
                subject = subject,
                sceneStartFrame = sceneStartFrame,
                frameCount = frameCount,
                fps = fps,
                groundY = groundY,
                stage = stage,
                blueprint = blueprint,
                bottomLocalY = bottomLocalY,
                secondaryJointIds = secondaryJointIds,
            )
            return toKeyPosePlans(composed, blueprint)
        }

        val kind = MotionKind.infer("${subject.motionName} ${subject.motionIntent}")
        val explicitEasing = MotionEasing.parseOrNull(subject.easing)
        val keys = subject.keyframes.ifEmpty {
            listOf(
                AnimationSceneCardKeyframe(0f, subject.x, subject.y, 0f, 1f, 1f),
                AnimationSceneCardKeyframe(1f, subject.x, subject.y, 0f, 1f, 1f),
            )
        }

        // Map each keyframe progress cleanly to strictly increasing frame offsets inside [0, frameCount - 1].
        val mappedFrames = resolveDistinctFrameIndices(keys.map { it.progress }, sceneStartFrame, frameCount)

        val isThreeKeyTrailingHold = keys.size == 3 &&
            abs(keys[2].x - keys[1].x) < 0.0005f &&
            abs(keys[2].y - keys[1].y) < 0.0005f &&
            abs(keys[2].rotationDegrees - keys[1].rotationDegrees) < 0.05f &&
            abs(keys[2].scaleX - keys[1].scaleX) < 0.0005f &&
            abs(keys[2].scaleY - keys[1].scaleY) < 0.0005f &&
            kind in setOf(
                MotionKind.BOUNCE, MotionKind.JUMP, MotionKind.FALL,
                MotionKind.WALK, MotionKind.RUN, MotionKind.CHASE,
                MotionKind.FLY, MotionKind.SWIM, MotionKind.WAVE, MotionKind.DANCE,
                MotionKind.SWAY, MotionKind.OPEN_CLOSE, MotionKind.GROW,
                MotionKind.PICK_UP, MotionKind.PLACE, MotionKind.CONVERSE,
                MotionKind.REACT, MotionKind.FALL_RAIN, MotionKind.MORPH,
                MotionKind.SQUASH_AND_STRETCH, MotionKind.ANTICIPATION_FOLLOW_THROUGH,
            )

        // When 2 coarse keyframes (or a 3-keyframe coarse move + trailing flat hold on a physics/articulation kind)
        // are supplied, route to the dedicated procedural generator instead of linear segment interpolation.
        if (keys.size == 2 || isThreeKeyTrailingHold) {
            val first = keys.first()
            val last = if (isThreeKeyTrailingHold) keys[1] else keys.last()
            val holdFrac = if (isThreeKeyTrailingHold) {
                (1f - keys[1].progress).coerceIn(0.05f, 0.50f)
            } else if (subject.holdAtEnd == true) {
                0.20f
            } else {
                0f
            }
            val dx = last.x - first.x
            val dy = last.y - first.y
            val dr = last.rotationDegrees - first.rotationDegrees
            val dsx = last.scaleX - first.scaleX
            val dsy = last.scaleY - first.scaleY
            val hasSpatialChange = hypot(dx.toDouble(), dy.toDouble()) > 0.002
            val hasAnyChange = hasSpatialChange || abs(dr) > 0.1f || abs(dsx) > 0.005f || abs(dsy) > 0.005f

            val chosenKind = when {
                !hasAnyChange && kind in setOf(MotionKind.STOP_AND_HOLD, MotionKind.MOVE, MotionKind.SLIDE) ->
                    MotionKind.STOP_AND_HOLD
                kind in setOf(
                    MotionKind.BOUNCE, MotionKind.JUMP, MotionKind.FALL, MotionKind.ROLL,
                    MotionKind.WALK, MotionKind.RUN, MotionKind.CHASE, MotionKind.FLY, MotionKind.SWIM,
                    MotionKind.WAVE, MotionKind.DANCE, MotionKind.SWAY, MotionKind.OPEN_CLOSE, MotionKind.GROW,
                    MotionKind.PICK_UP, MotionKind.PLACE, MotionKind.CONVERSE, MotionKind.REACT,
                    MotionKind.FALL_RAIN, MotionKind.MORPH,
                    MotionKind.TURN, MotionKind.SQUASH_AND_STRETCH,
                    MotionKind.ANTICIPATION_FOLLOW_THROUGH, MotionKind.ROTATE,
                    MotionKind.SCALE, MotionKind.SLIDE, MotionKind.STOP_AND_HOLD,
                ) -> kind
                else -> MotionKind.MOVE
            }
            val defaultEasing = explicitEasing ?: when (chosenKind) {
                MotionKind.SLIDE -> MotionEasing.EASE_OUT
                MotionKind.FALL, MotionKind.BOUNCE -> MotionEasing.GRAVITY
                MotionKind.ROLL -> MotionEasing.EASE_IN_OUT
                MotionKind.ROTATE, MotionKind.SCALE -> MotionEasing.EASE_IN_OUT
                MotionKind.STOP_AND_HOLD -> MotionEasing.LINEAR
                else -> MotionEasing.EASE_IN_OUT
            }
            val samples = generate(
                MotionSpec(
                    kind = chosenKind,
                    startFrame = sceneStartFrame,
                    endFrameExclusive = sceneEnd,
                    fps = fps,
                    startX = first.x,
                    startY = first.y,
                    endX = last.x,
                    endY = last.y,
                    startRotationDegrees = first.rotationDegrees,
                    endRotationDegrees = last.rotationDegrees,
                    startScaleX = first.scaleX,
                    startScaleY = first.scaleY,
                    endScaleX = last.scaleX,
                    endScaleY = last.scaleY,
                    easing = defaultEasing,
                    direction = MotionDirection.parseOrNull(subject.direction),
                    holdFraction = holdFrac,
                    groundY = groundY,
                    subjectScaleX = blueprint.scaleX,
                    subjectScaleY = blueprint.scaleY,
                    bottomLocalY = bottomLocalY,
                    stage = stage,
                    bounceCount = subject.bounceCount ?: 1,
                    secondaryJointIds = secondaryJointIds,
                    intent = subject.motionIntent,
                    facingLeft = subject.facingLeft,
                ),
            )
            return toKeyPosePlans(reachIfReaching(sitIfSitting(samples, subject, secondaryJointIds, blueprint.scaleY), subject, secondaryJointIds), blueprint)
        }

        // For 3+ explicit keyframes (including slide + trailing hold: 0.0 -> 0.8 -> 1.0),
        // sample each segment cleanly with appropriate easing and exact flat holds.
        val samples = ArrayList<SampledStagePose>(frameCount)
        var cumulativeRollDegrees = keys.first().rotationDegrees
        for (segment in 0 until keys.lastIndex) {
            val a = keys[segment]
            val b = keys[segment + 1]
            val fStart = mappedFrames[segment]
            val fEnd = mappedFrames[segment + 1]
            val isLastSegment = segment == keys.lastIndex - 1
            val isHoldSegment = abs(b.x - a.x) < 0.0005f &&
                abs(b.y - a.y) < 0.0005f &&
                abs(b.rotationDegrees - a.rotationDegrees) < 0.05f &&
                abs(b.scaleX - a.scaleX) < 0.0005f &&
                abs(b.scaleY - a.scaleY) < 0.0005f

            val segmentEasing = explicitEasing ?: when {
                isHoldSegment -> MotionEasing.LINEAR
                kind == MotionKind.SLIDE -> if (segment == 0 && keys.size == 3) MotionEasing.EASE_OUT else MotionEasing.EASE_IN_OUT
                kind == MotionKind.FALL && b.y > a.y -> MotionEasing.GRAVITY
                kind == MotionKind.BOUNCE && b.y > a.y -> MotionEasing.GRAVITY
                kind == MotionKind.BOUNCE && b.y < a.y -> MotionEasing.EASE_OUT
                else -> MotionEasing.EASE_IN_OUT
            }

            val autoRollDelta = if (kind == MotionKind.ROLL && abs(b.rotationDegrees - a.rotationDegrees) < 0.1f && abs(b.x - a.x) > 0.002f) {
                computeRollDegrees(b.x - a.x, blueprint.scaleX, stage)
            } else {
                0f
            }
            val startRot = if (autoRollDelta != 0f) cumulativeRollDegrees else a.rotationDegrees
            val endRot = if (autoRollDelta != 0f) cumulativeRollDegrees + autoRollDelta else b.rotationDegrees

            val rangeEnd = if (isLastSegment) fEnd else (fEnd - 1)
            val span = max(1, fEnd - fStart)
            for (frame in fStart..rangeEnd) {
                val rawT = ((frame - fStart).toFloat() / span.toFloat()).coerceIn(0f, 1f)
                val eased = segmentEasing.evaluate(rawT)
                val x = if (isHoldSegment) b.x else lerp(a.x, b.x, eased)
                val y = if (isHoldSegment) b.y else lerp(a.y, b.y, eased)
                val rot = if (isHoldSegment) endRot else lerp(startRot, endRot, eased)
                val sx = if (isHoldSegment) b.scaleX else lerp(a.scaleX, b.scaleX, eased)
                val sy = if (isHoldSegment) b.scaleY else lerp(a.scaleY, b.scaleY, eased)
                val secondary = if (isHoldSegment) {
                    emptyMap()
                } else {
                    computeSecondaryJointRotations(
                        secondaryJointIds = secondaryJointIds,
                        travelDeltaX = b.x - a.x,
                        progress = eased,
                        subjectScaleX = blueprint.scaleX,
                        stage = stage,
                    )
                }
                samples += SampledStagePose(
                    frameIndex = frame,
                    x = x,
                    y = y,
                    rotationDegrees = rot,
                    scaleX = sx,
                    scaleY = sy,
                    description = if (isHoldSegment) "Holding resting position" else subject.motionIntent,
                    secondaryJointRotations = secondary,
                )
            }
            cumulativeRollDegrees = endRot
        }
        if ((kind == MotionKind.PICK_UP || kind == MotionKind.PLACE) && ArticulatedPoseLibrary.hasKnees(secondaryJointIds)) {
            val travel = keys.last().x - keys.first().x
            val facing = if (abs(travel) > 0.01f) (if (travel < 0f) -1f else 1f) else if (subject.facingLeft) -1f else 1f
            overlayArticulatedPickUp(samples, secondaryJointIds, facing, kind == MotionKind.PLACE, blueprint.scaleY)
        }
        return toKeyPosePlans(reachIfReaching(sitIfSitting(samples, subject, secondaryJointIds, blueprint.scaleY), subject, secondaryJointIds), blueprint)
    }

    /** "Reaches up/forward": the front arm rises with ease-in-out over the first 40% of the shot, then holds (eyes follow). */
    private fun reachIfReaching(samples: List<SampledStagePose>, subject: AnimationSceneCardSubject, ids: List<String>): List<SampledStagePose> {
        val up = "reaches up" in subject.motionIntent.lowercase()
        if (!up && "reaches forward" !in subject.motionIntent.lowercase()) return samples
        val arm = ArticulatedPoseLibrary.RIGHT_ARM
        if (arm !in ids || samples.isEmpty()) return samples
        val f = if (subject.facingLeft) -1f else 1f
        val first = samples.first().frameIndex
        val span = ((samples.last().frameIndex - first) * 0.4f).coerceAtLeast(1f)
        return samples.map { s ->
            val t = MotionEasing.EASE_IN_OUT.evaluate(((s.frameIndex - first) / span).coerceIn(0f, 1f))
            val pose = buildMap {
                put(arm, -f * (if (up) 160f else 82f) * t)
                if (ArticulatedPoseLibrary.RIGHT_FOREARM in ids) put(ArticulatedPoseLibrary.RIGHT_FOREARM, -f * 8f * t)
                if (ArticulatedPoseLibrary.HEAD in ids) put(ArticulatedPoseLibrary.HEAD, -f * (if (up) 10f else 3f) * t)
            }
            s.copy(secondaryJointRotations = s.secondaryJointRotations + pose)
        }
    }

    /** Sitting on the ground: thighs forward, legs out, hips lowered to the ground, hands resting back. */
    private fun sitIfSitting(samples: List<SampledStagePose>, subject: AnimationSceneCardSubject, ids: List<String>, scaleY: Float): List<SampledStagePose> {
        if (!SITS.containsMatchIn(subject.motionIntent)) return samples
        val f = if (subject.facingLeft) -1f else 1f
        if (ArticulatedPoseLibrary.BACK_LOWER in ids) {
            // Four-legged sit: body tips rear-down, back legs fold under, front legs stay upright.
            val P = ArticulatedPoseLibrary
            val pose = buildMap {
                put(P.BACK_LEG, f * 62f); put(P.BACK_LOWER, -f * 120f)
                if (P.BACK_LEG_FAR in ids) put(P.BACK_LEG_FAR, f * 58f)
                if (P.BACK_LOWER_FAR in ids) put(P.BACK_LOWER_FAR, -f * 116f)
                if (P.FRONT_LEG in ids) put(P.FRONT_LEG, f * 24f)
                if (P.FRONT_LEG_FAR in ids) put(P.FRONT_LEG_FAR, f * 24f)
                if (P.TAIL in ids) put(P.TAIL, f * 30f)
            }
            return samples.map { it.copy(y = (it.y + 0.06f * scaleY).coerceIn(0.05f, 0.95f), rotationDegrees = it.rotationDegrees - f * 24f, secondaryJointRotations = it.secondaryJointRotations + pose) }
        }
        if (ArticulatedPoseLibrary.LEFT_SHIN !in ids) return samples
        val pose = buildMap {
            put(ArticulatedPoseLibrary.LEFT_LEG, -f * 84f); put(ArticulatedPoseLibrary.RIGHT_LEG, -f * 78f)
            put(ArticulatedPoseLibrary.LEFT_SHIN, f * 6f); put(ArticulatedPoseLibrary.RIGHT_SHIN, f * 10f)
            if (ArticulatedPoseLibrary.LEFT_ARM in ids) put(ArticulatedPoseLibrary.LEFT_ARM, f * 22f)
            if (ArticulatedPoseLibrary.RIGHT_ARM in ids) put(ArticulatedPoseLibrary.RIGHT_ARM, f * 18f)
        }
        return samples.map { it.copy(y = (it.y + SIT_DROP * scaleY).coerceIn(0.05f, 0.95f), secondaryJointRotations = it.secondaryJointRotations + pose) }
    }

    /**
     * Multi-keyframe pick-up/place plans usually encode the approach walk only. Overlay the knee-bend
     * grasp onto the closing window (last 40% of the action) so the interaction is actually visible.
     */
    private fun overlayArticulatedPickUp(
        samples: MutableList<SampledStagePose>,
        ids: List<String>,
        facing: Float,
        placing: Boolean,
        subjectScaleY: Float,
    ) {
        if (samples.size < 4) return
        val windowStart = (samples.size * 0.6f).roundToInt().coerceIn(1, samples.size - 2)
        val span = (samples.size - 1 - windowStart).coerceAtLeast(1)
        for (i in windowStart until samples.size) {
            val t = (i - windowStart).toFloat() / span.toFloat()
            val pose = articulatedPickUpPose(ids, t, facing, placing)
            val base = samples[i]
            samples[i] = base.copy(
                y = (base.y + pose.drop * subjectScaleY).coerceIn(0.05f, 0.95f),
                description = if (placing) "Crouching to place the object" else "Bending knees to grasp and lift",
                secondaryJointRotations = base.secondaryJointRotations.filterKeys { it !in pose.rotations } + pose.rotations,
            )
        }
    }

    private fun composeSequentialActions(
        subject: AnimationSceneCardSubject,
        sceneStartFrame: Int,
        frameCount: Int,
        fps: Int,
        groundY: Float?,
        stage: AnimationStage,
        blueprint: AnimationDrawingBlueprint,
        bottomLocalY: Float,
        secondaryJointIds: List<String>,
    ): List<SampledStagePose> {
        val sorted = subject.actions.sortedBy { it.startProgress }
        val result = ArrayList<SampledStagePose>(frameCount)
        var currentX = subject.x
        var currentY = subject.y
        var currentRot = 0f
        var currentSx = 1f
        var currentSy = 1f
        var currentSecRot: Map<String, Float> = emptyMap()
        var currentSecScaleX: Map<String, Float> = emptyMap()
        var cursorFrame = sceneStartFrame
        val sceneEnd = sceneStartFrame + frameCount

        sorted.forEachIndexed { index, action ->
            val targetStart = (sceneStartFrame + (action.startProgress * (frameCount - 1)).roundToInt())
                .coerceIn(cursorFrame, sceneEnd - 1)
            if (targetStart > cursorFrame) {
                for (f in cursorFrame until targetStart) {
                    result += SampledStagePose(f, currentX, currentY, currentRot, currentSx, currentSy, "Hold before ${action.action}")
                }
            }
            val isLast = index == sorted.lastIndex
            val targetEndExclusive = if (isLast) {
                sceneEnd
            } else {
                (sceneStartFrame + (action.endProgress * frameCount).roundToInt())
                    .coerceIn(targetStart + 1, sceneEnd)
            }
            val kind = MotionKind.infer(action.action)
            val fromX = action.fromX ?: currentX
            val fromY = action.fromY ?: currentY
            val dir = MotionDirection.parseOrNull(action.direction)
            val toX = action.toX ?: defaultTargetX(fromX, dir, blueprint.scaleX)
            val toY = action.toY ?: defaultTargetY(fromY, dir, groundY, blueprint.scaleY, bottomLocalY)
            val toRot = action.rotationDegrees ?: currentRot
            val toSx = action.scaleX ?: currentSx
            val toSy = action.scaleY ?: currentSy
            val easing = MotionEasing.parseOrNull(action.easing) ?: when (kind) {
                MotionKind.SLIDE -> MotionEasing.EASE_OUT
                MotionKind.FALL, MotionKind.BOUNCE -> MotionEasing.GRAVITY
                MotionKind.STOP_AND_HOLD -> MotionEasing.LINEAR
                else -> MotionEasing.EASE_IN_OUT
            }
            val samples = generate(
                MotionSpec(
                    kind = kind,
                    startFrame = targetStart,
                    endFrameExclusive = targetEndExclusive,
                    fps = fps,
                    startX = fromX,
                    startY = fromY,
                    endX = toX,
                    endY = toY,
                    startRotationDegrees = currentRot,
                    endRotationDegrees = toRot,
                    startScaleX = currentSx,
                    startScaleY = currentSy,
                    endScaleX = toSx,
                    endScaleY = toSy,
                    easing = easing,
                    direction = dir,
                    speed = action.speed ?: 1f,
                    holdFraction = if (action.holdAtEnd) 0.20f else 0f,
                    groundY = groundY,
                    subjectScaleX = blueprint.scaleX,
                    subjectScaleY = blueprint.scaleY,
                    bottomLocalY = bottomLocalY,
                    stage = stage,
                    bounceCount = action.bounceCount ?: 1,
                    jumpHeight = action.jumpHeight ?: 0.22f,
                    waypoints = action.waypoints,
                    secondaryJointIds = secondaryJointIds,
                    holdSecondaryRotations = currentSecRot,
                    holdSecondaryScaleX = currentSecScaleX,
                    intent = action.action,
                    speech = action.speech.orEmpty(),
                    facingLeft = subject.facingLeft,
                ),
            )
            result += samples
            val lastSample = samples.last()
            currentX = lastSample.x
            currentY = lastSample.y
            currentRot = lastSample.rotationDegrees
            currentSx = lastSample.scaleX
            currentSy = lastSample.scaleY
            currentSecRot = lastSample.secondaryJointRotations
            currentSecScaleX = lastSample.secondaryJointScaleX
            cursorFrame = targetEndExclusive
        }
        if (cursorFrame < sceneEnd) {
            for (f in cursorFrame until sceneEnd) {
                result += SampledStagePose(f, currentX, currentY, currentRot, currentSx, currentSy, "Final hold", currentSecRot, currentSecScaleX)
            }
        }
        return result
    }

    private fun registerDefaults() {
        register(MotionKind.STOP_AND_HOLD) { spec ->
            (spec.startFrame until spec.endFrameExclusive).map { frame ->
                SampledStagePose(
                    frameIndex = frame,
                    x = spec.startX,
                    y = spec.startY,
                    rotationDegrees = spec.startRotationDegrees,
                    scaleX = spec.startScaleX,
                    scaleY = spec.startScaleY,
                    description = "Static hold",
                    secondaryJointRotations = spec.holdSecondaryRotations,
                    secondaryJointScaleX = spec.holdSecondaryScaleX,
                )
            }
        }

        register(MotionKind.MOVE) { spec ->
            sampleTravelWithOptionalHold(spec, spec.easing, "Linear/eased movement")
        }

        register(MotionKind.SLIDE) { spec ->
            val easing = if (spec.easing == MotionEasing.LINEAR) MotionEasing.LINEAR else MotionEasing.EASE_OUT
            sampleTravelWithOptionalHold(spec, easing, "Smooth surface slide")
        }

        register(MotionKind.WALK) { spec ->
            sampleGaitMotion(spec, cycles = 2.5f, legSwingDeg = 22f, armSwingDeg = 18f, bobAmp = 0.012f, leanDeg = 0f, label = "Walking cycle", kneeFlexDeg = 38f, elbowBaseDeg = 12f)
        }

        register(MotionKind.RUN) { spec ->
            sampleGaitMotion(spec, cycles = 4.0f, legSwingDeg = 36f, armSwingDeg = 30f, bobAmp = 0.022f, leanDeg = 6f, label = "Running cycle", kneeFlexDeg = 72f, elbowBaseDeg = 70f)
        }

        register(MotionKind.CHASE) { spec ->
            sampleGaitMotion(spec, cycles = 4.5f, legSwingDeg = 40f, armSwingDeg = 32f, bobAmp = 0.026f, leanDeg = 9f, label = "Energetic pursuit cycle", kneeFlexDeg = 78f, elbowBaseDeg = 75f)
        }

        register(MotionKind.PICK_UP) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            if (ArticulatedPoseLibrary.hasKnees(spec.secondaryJointIds)) return@register sampleArticulatedPickUp(spec, placing = false)
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val bend = sin(t * PI.toFloat())
                val sy = lerp(1f, 0.86f, bend * 0.7f)
                val sx = (1f / sy).coerceIn(0.95f, 1.18f)
                val armDeg = if (t < 0.5f) lerp(0f, 52f, t * 2f) else lerp(52f, -38f, (t - 0.5f) * 2f)
                val sec = buildMap {
                    if ("right_arm" in spec.secondaryJointIds) put("right_arm", armDeg)
                    if ("left_arm" in spec.secondaryJointIds) put("left_arm", armDeg * 0.6f)
                }
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = lerp(spec.startX, spec.endX, MotionEasing.EASE_IN_OUT.evaluate(t)),
                    y = pinBottomY(lerp(spec.startY, spec.endY, t), sy, spec),
                    rotationDegrees = bend * 8f,
                    scaleX = sx,
                    scaleY = sy,
                    description = if (t < 0.5f) "Reaching down to grasp" else "Lifting object",
                    secondaryJointRotations = sec,
                )
            }
        }

        register(MotionKind.PLACE) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            if (ArticulatedPoseLibrary.hasKnees(spec.secondaryJointIds)) return@register sampleArticulatedPickUp(spec, placing = true)
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val bend = sin(t * PI.toFloat())
                val sy = lerp(1f, 0.88f, bend * 0.65f)
                val sx = (1f / sy).coerceIn(0.95f, 1.16f)
                val armDeg = if (t < 0.55f) lerp(-38f, 48f, t / 0.55f) else lerp(48f, 0f, (t - 0.55f) / 0.45f)
                val sec = buildMap {
                    if ("right_arm" in spec.secondaryJointIds) put("right_arm", armDeg)
                    if ("left_arm" in spec.secondaryJointIds) put("left_arm", armDeg * 0.5f)
                }
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = lerp(spec.startX, spec.endX, MotionEasing.EASE_IN_OUT.evaluate(t)),
                    y = pinBottomY(lerp(spec.startY, spec.endY, t), sy, spec),
                    rotationDegrees = bend * 6f,
                    scaleX = sx,
                    scaleY = sy,
                    description = if (t < 0.55f) "Lowering object gently" else "Recovering upright stance",
                    secondaryJointRotations = sec,
                )
            }
        }

        register(MotionKind.CONVERSE) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val mouth = if (spec.speech.isBlank()) null else mouthShapes(spec.speech, count)
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val gesture = sin(t * 6f * PI.toFloat())
                val nod = sin(t * 4f * PI.toFloat()) * 4.5f
                val sec = buildMap {
                    if ("right_arm" in spec.secondaryJointIds) put("right_arm", -32f + gesture * 26f)
                    if ("left_arm" in spec.secondaryJointIds) put("left_arm", -18f - gesture * 18f)
                    if ("head" in spec.secondaryJointIds) put("head", nod)
                    // Lip flap: about 5 syllables a second at 24 fps, mouth opens then closes.
                    if ("jaw" in spec.secondaryJointIds) put("jaw", mouth?.get(i)?.first ?: (abs(sin(i * PI.toFloat() / 2.4f)) * 32f))
                }
                val round = mouth?.get(i)?.second?.takeIf { it < 1f && "jaw" in spec.secondaryJointIds }
                val subtleBob = abs(sin(t * 4f * PI.toFloat())) * 0.005f
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX,
                    y = (spec.startY - subtleBob).coerceIn(0.06f, 0.94f),
                    rotationDegrees = nod * 0.4f,
                    description = "Expressive conversational gesture",
                    secondaryJointRotations = sec,
                    secondaryJointScaleX = if (round != null) mapOf("jaw" to round) else emptyMap(),
                )
            }
        }

        register(MotionKind.REACT) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val hop = when {
                    t < 0.18f -> 0f
                    t < 0.55f -> sin(((t - 0.18f) / 0.37f) * PI.toFloat()) * 0.07f
                    else -> 0f
                }
                val sy = when {
                    t < 0.18f -> lerp(1f, 0.86f, t / 0.18f)
                    t < 0.42f -> lerp(0.86f, 1.15f, (t - 0.18f) / 0.24f)
                    t < 0.72f -> lerp(1.15f, 0.94f, (t - 0.42f) / 0.30f)
                    else -> lerp(0.94f, 1f, (t - 0.72f) / 0.28f)
                }
                val sx = (1f / sy).coerceIn(0.84f, 1.20f)
                val arms = sin(min(1f, t * 2.5f) * PI.toFloat()) * -78f
                val sec = buildMap {
                    if ("left_arm" in spec.secondaryJointIds) put("left_arm", -arms)
                    if ("right_arm" in spec.secondaryJointIds) put("right_arm", arms)
                }
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX,
                    y = (pinBottomY(spec.startY, sy, spec) - hop).coerceIn(0.06f, 0.94f),
                    scaleX = sx,
                    scaleY = sy,
                    description = "Startled anticipation and reaction",
                    secondaryJointRotations = sec,
                )
            }
        }

        register(MotionKind.FALL_RAIN) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val cycle = (t * 2.37f) % 1f
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = (spec.startX - cycle * 0.04f).coerceIn(0.05f, 0.95f),
                    y = (spec.startY + (cycle - 0.5f) * 0.18f).coerceIn(0.06f, 0.94f),
                    description = "Continuous diagonal rain streaks",
                )
            }
        }

        register(MotionKind.MORPH) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val pulse = 1f + sin(t * PI.toFloat()) * 0.10f
                val invPulse = (1f / pulse).coerceIn(0.85f, 1.15f)
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = lerp(spec.startX, spec.endX, MotionEasing.EASE_IN_OUT.evaluate(t)),
                    y = lerp(spec.startY, spec.endY, MotionEasing.EASE_IN_OUT.evaluate(t)),
                    scaleX = pulse,
                    scaleY = invPulse,
                    description = "Smooth shape morph transition",
                )
            }
        }

        register(MotionKind.FLY) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val activeEnd = max(1, ((count - 1) * (1f - spec.holdFraction.coerceIn(0f, 0.45f))).roundToInt())
            val arcLift = 0.14f
            (0 until count).map { i ->
                val frame = spec.startFrame + i
                val landed = i >= activeEnd && spec.holdFraction > 0f
                val rawT = if (i >= activeEnd) 1f else i.toFloat() / activeEnd.toFloat()
                val eased = MotionEasing.EASE_IN_OUT.evaluate(rawT)
                val arc = 4f * rawT * (1f - rawT)
                val flapPhase = rawT * 10f * PI.toFloat()
                // Wings always articulate (legacy behaviour); wingtips lag each stroke when the rig has them.
                val wingIds = spec.secondaryJointIds + listOf(ArticulatedPoseLibrary.LEFT_WING, ArticulatedPoseLibrary.RIGHT_WING, ArticulatedPoseLibrary.WINGS)
                val sec = if (landed) emptyMap() else ArticulatedPoseLibrary.wingFlap(wingIds, flapPhase, 34f)
                // Each downstroke lifts the body slightly.
                val strokeLift = if (landed) 0f else sin(flapPhase) * 0.006f
                SampledStagePose(
                    frameIndex = frame,
                    x = lerp(spec.startX, spec.endX, eased),
                    y = (lerp(spec.startY, spec.endY, eased) - arcLift * arc - strokeLift).coerceIn(0.06f, 0.94f),
                    rotationDegrees = if (landed) 0f else (spec.endY - spec.startY) * 18f,
                    description = if (landed) "Landed and perched" else "Flapping flight arc",
                    secondaryJointRotations = sec,
                )
            }
        }

        register(MotionKind.SWIM) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val waveY = sin(t * 4f * PI.toFloat()) * 0.03f
                val tail = sin(t * 10f * PI.toFloat()) * 24f
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = lerp(spec.startX, spec.endX, t),
                    y = (lerp(spec.startY, spec.endY, t) + waveY).coerceIn(0.06f, 0.94f),
                    description = "Undulating swimming motion",
                    secondaryJointRotations = mapOf("tail" to tail),
                )
            }
        }

        register(MotionKind.WAVE) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val raise = sin(min(1f, t * 4f) * PI.toFloat() * 0.5f)
                val osc = sin(t * 6f * PI.toFloat()) * 22f
                val hasElbow = ArticulatedPoseLibrary.RIGHT_FOREARM in spec.secondaryJointIds
                // With an elbow the forearm does the waving and the upper arm only settles slightly.
                val armAngle = if (hasElbow) -125f * raise + osc * 0.35f * raise else -125f * raise + osc * raise
                val sec = buildMap {
                    put("right_arm", armAngle)
                    if (hasElbow) put(ArticulatedPoseLibrary.RIGHT_FOREARM, (-25f + osc * 1.4f) * raise)
                }
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX,
                    y = spec.startY,
                    description = "Waving arm gesture",
                    secondaryJointRotations = sec,
                )
            }
        }

        // Dance on the spot: a bounce on every beat (squash on the ground), hips and a small side step swing every
        // two beats, arms pump in turn, knees lift, a tail swishes.
        register(MotionKind.DANCE) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val beats = max(2f, count.toFloat() / spec.fps.coerceAtLeast(1) * DANCE_BEATS_PER_SECOND * spec.speed.coerceIn(0.5f, 2f))
            val ids = spec.secondaryJointIds
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val beat = t * beats * PI.toFloat()
                val bob = abs(sin(beat))
                val swing = sin(beat * 0.5f)
                val sec = buildMap {
                    if (ArticulatedPoseLibrary.RIGHT_ARM in ids) put(ArticulatedPoseLibrary.RIGHT_ARM, -95f - 35f * swing)
                    if (ArticulatedPoseLibrary.LEFT_ARM in ids) put(ArticulatedPoseLibrary.LEFT_ARM, 95f - 35f * swing)
                    if (ArticulatedPoseLibrary.RIGHT_FOREARM in ids) put(ArticulatedPoseLibrary.RIGHT_FOREARM, -30f * bob)
                    if (ArticulatedPoseLibrary.LEFT_FOREARM in ids) put(ArticulatedPoseLibrary.LEFT_FOREARM, 30f * bob)
                    if (ArticulatedPoseLibrary.LEFT_LEG in ids) put(ArticulatedPoseLibrary.LEFT_LEG, 16f * max(0f, swing))
                    if (ArticulatedPoseLibrary.RIGHT_LEG in ids) put(ArticulatedPoseLibrary.RIGHT_LEG, 16f * max(0f, -swing))
                    if (ArticulatedPoseLibrary.LEFT_SHIN in ids) put(ArticulatedPoseLibrary.LEFT_SHIN, -28f * max(0f, swing))
                    if (ArticulatedPoseLibrary.RIGHT_SHIN in ids) put(ArticulatedPoseLibrary.RIGHT_SHIN, -28f * max(0f, -swing))
                    if (ArticulatedPoseLibrary.TAIL in ids) put(ArticulatedPoseLibrary.TAIL, 22f * swing)
                }
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX + swing * DANCE_STEP * spec.subjectScaleX,
                    y = spec.startY - bob * DANCE_HOP * spec.subjectScaleY,
                    rotationDegrees = swing * 6f,
                    scaleX = 1f + (1f - bob) * 0.03f,
                    scaleY = 1f - (1f - bob) * 0.04f,
                    description = "Dancing on the spot",
                    secondaryJointRotations = sec,
                )
            }
        }

        register(MotionKind.SWAY) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val angle = sin(t * 2f * PI.toFloat() * spec.speed.coerceIn(0.5f, 4f)) * 7.5f
                val hasCanopy = "canopy" in spec.secondaryJointIds
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX,
                    y = spec.startY,
                    rotationDegrees = if (hasCanopy) angle * 0.25f else angle,
                    description = "Gentle wind sway",
                    // Lower canopy keeps the legacy angle; an upper crown (if rigged) lags behind it.
                    secondaryJointRotations = if (hasCanopy) {
                        ArticulatedPoseLibrary.canopySway(spec.secondaryJointIds, t, spec.speed.coerceIn(0.5f, 4f), 7.5f)
                    } else {
                        emptyMap()
                    },
                )
            }
        }

        register(MotionKind.OPEN_CLOSE) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val closing = Regex("""\b(close|closes|closing|shut|shuts)\b""", RegexOption.IGNORE_CASE).containsMatchIn(spec.intent)
            val fromScale = if (closing) 0.18f else 1.0f
            val toScale = if (closing) 1.0f else 0.18f
            val hasDoorPanel = "door_panel" in spec.secondaryJointIds
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val s = lerp(fromScale, toScale, MotionEasing.EASE_IN_OUT.evaluate(t))
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX,
                    y = spec.startY,
                    scaleX = if (hasDoorPanel) 1f else s,
                    description = if (closing) "Closing door" else "Opening door",
                    secondaryJointScaleX = if (hasDoorPanel) mapOf("door_panel" to s) else emptyMap(),
                )
            }
        }

        register(MotionKind.GROW) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val holdEnd = max(1, ((count - 1) * (1f - spec.holdFraction.coerceIn(0f, 0.35f))).roundToInt())
            (0 until count).map { i ->
                val rawT = if (i >= holdEnd) 1f else i.toFloat() / holdEnd.toFloat()
                val e = MotionEasing.EASE_OUT.evaluate(rawT)
                val sx = lerp(0.28f, spec.endScaleX.coerceAtLeast(0.8f), e)
                val sy = lerp(0.18f, spec.endScaleY.coerceAtLeast(0.8f), e)
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = spec.startX,
                    y = pinBottomY(spec.startY, sy, spec),
                    scaleX = sx,
                    scaleY = sy,
                    description = "Ground-pinned growth",
                )
            }
        }

        register(MotionKind.TURN) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val towardBg = Regex("""\b(background|away|distance|recede|far)\b""", RegexOption.IGNORE_CASE).containsMatchIn(spec.intent)
            (0 until count).map { i ->
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                val e = MotionEasing.EASE_IN_OUT.evaluate(t)
                val sx = if (towardBg) lerp(spec.startScaleX, 0.58f, e) else lerp(spec.startScaleX, 0.45f, sin(e * PI.toFloat()))
                val sy = if (towardBg) lerp(spec.startScaleY, 0.62f, e) else spec.startScaleY
                val y = if (towardBg) lerp(spec.startY, (spec.startY - 0.10f).coerceIn(0.15f, 0.88f), e) else lerp(spec.startY, spec.endY, e)
                SampledStagePose(
                    frameIndex = spec.startFrame + i,
                    x = lerp(spec.startX, spec.endX, e),
                    y = y,
                    rotationDegrees = if (towardBg) lerp(0f, -8f, e) else lerp(spec.startRotationDegrees, spec.endRotationDegrees, e),
                    scaleX = sx.coerceIn(0.2f, 4f),
                    scaleY = sy.coerceIn(0.2f, 4f),
                    description = if (towardBg) "Turning toward background with depth scaling" else "Turning orientation",
                )
            }
        }

        register(MotionKind.FALL) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            if (count == 1) {
                return@register listOf(SampledStagePose(spec.startFrame, spec.endX, spec.endY, description = "Fall end"))
            }
            val restY = computeRestY(spec)
            val targetY = if (spec.endY > spec.startY + 0.01f) spec.endY else restY
            val fallEndIdx = (count * (1f - spec.holdFraction.coerceIn(0f, 0.5f)) * 0.86f)
                .roundToInt().coerceIn(1, count - 1)
            val squashFrames = if (count >= 12) max(1, count / 24) else 0
            (0 until count).map { i ->
                val frame = spec.startFrame + i
                when {
                    i < fallEndIdx -> {
                        val t = i.toFloat() / fallEndIdx.toFloat()
                        val eased = MotionEasing.GRAVITY.evaluate(t)
                        SampledStagePose(
                            frameIndex = frame,
                            x = lerp(spec.startX, spec.endX, t),
                            y = lerp(spec.startY, targetY, eased),
                            description = "Accelerating vertical fall",
                        )
                    }
                    squashFrames > 0 && i < fallEndIdx + squashFrames -> {
                        val sy = (1f - spec.squashIntensity * 0.75f).coerceIn(0.6f, 0.98f)
                        val sx = (1f / sy).coerceIn(1.02f, 1.45f)
                        SampledStagePose(
                            frameIndex = frame,
                            x = spec.endX,
                            y = pinBottomY(targetY, sy, spec),
                            scaleX = sx,
                            scaleY = sy,
                            description = "Landing contact squash",
                        )
                    }
                    else -> SampledStagePose(
                        frameIndex = frame,
                        x = spec.endX,
                        y = targetY,
                        description = "Settled after fall",
                    )
                }
            }
        }

        register(MotionKind.BOUNCE) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            if (count <= 2) return@register sampleTravelWithOptionalHold(spec, MotionEasing.GRAVITY, "Short bounce")
            val restY = computeRestY(spec)
            val startY = min(spec.startY, restY - 0.12f).coerceIn(0.08f, restY)
            val initialDrop = (restY - startY).coerceAtLeast(0.16f)
            val activeFrames = (count * (1f - spec.holdFraction.coerceIn(0.08f, 0.35f)))
                .roundToInt().coerceIn(min(4, count - 1), count - 1)
            val maxBounces = max(1, (activeFrames - 1) / 2)
            val bounces = spec.bounceCount.coerceIn(1, min(4, maxBounces))

            // Partition activeFrames into: initial fall + N diminishing rebounds.
            val weights = ArrayList<Float>(bounces + 1)
            weights += 1.0f
            var amp = 0.55f
            repeat(bounces) {
                weights += amp * 1.45f
                amp *= 0.55f
            }
            val totalWeight = weights.sum()
            val boundaries = ArrayList<Int>(weights.size + 1)
            boundaries += 0
            var acc = 0f
            weights.forEachIndexed { idx, w ->
                acc += w
                val remaining = weights.size - 1 - idx
                val minNext = min(boundaries.last() + 1, activeFrames - remaining).coerceAtLeast(boundaries.last())
                val maxNext = max(minNext, activeFrames - remaining)
                boundaries += ((acc / totalWeight) * activeFrames).roundToInt().coerceIn(minNext, maxNext)
            }
            boundaries[boundaries.lastIndex] = activeFrames

            (0 until count).map { i ->
                val frame = spec.startFrame + i
                val progressX = (i.toFloat() / max(1, activeFrames)).coerceIn(0f, 1f)
                val x = lerp(spec.startX, spec.endX, progressX)
                when {
                    i >= activeFrames -> SampledStagePose(frame, spec.endX, restY, description = "Final resting pose after bounce")
                    i < boundaries[1] -> {
                        val t = i.toFloat() / max(1, boundaries[1]).toFloat()
                        val y = lerp(startY, restY, t * t)
                        SampledStagePose(frame, x, y, description = "Initial accelerating fall")
                    }
                    else -> {
                        val seg = (1 until boundaries.lastIndex).firstOrNull { i in boundaries[it] until boundaries[it + 1] }
                            ?: (boundaries.lastIndex - 1)
                        val segStart = boundaries[seg]
                        val segEnd = boundaries[seg + 1]
                        val localI = i - segStart
                        val segLen = max(1, segEnd - segStart)
                        val damping = 0.52f.pow(seg)
                        if (localI == 0 && segLen >= 3) {
                            val sy = (1f - spec.squashIntensity * damping * 1.4f).coerceIn(0.62f, 0.96f)
                            val sx = (1f / sy).coerceIn(1.04f, 1.38f)
                            SampledStagePose(
                                frameIndex = frame,
                                x = x,
                                y = pinBottomY(restY, sy, spec),
                                scaleX = sx,
                                scaleY = sy,
                                description = "Bounce impact squash $seg",
                            )
                        } else {
                            val t = localI.toFloat() / segLen.toFloat()
                            val height = initialDrop * damping
                            // Smooth parabola 4*t*(1-t) peaks at t=0.5 with zero height at contact ends.
                            val arc = 4f * t * (1f - t)
                            val stretchY = if (t < 0.25f) lerp(1.08f, 1f, t / 0.25f) else 1f
                            val stretchX = (1f / stretchY).coerceIn(0.88f, 1.08f)
                            SampledStagePose(
                                frameIndex = frame,
                                x = x,
                                y = (restY - height * arc).coerceIn(0.05f, 0.95f),
                                scaleX = stretchX,
                                scaleY = stretchY,
                                description = "Diminishing rebound $seg",
                            )
                        }
                    }
                }
            }
        }

        register(MotionKind.ROLL) { spec ->
            val dx = spec.endX - spec.startX
            val targetRot = if (abs(spec.endRotationDegrees - spec.startRotationDegrees) > 1f) {
                spec.endRotationDegrees
            } else {
                spec.startRotationDegrees + computeRollDegrees(dx, spec.subjectScaleX, spec.stage)
            }
            sampleTravelWithOptionalHold(
                spec.copy(endRotationDegrees = targetRot),
                if (spec.easing == MotionEasing.LINEAR) MotionEasing.LINEAR else MotionEasing.EASE_OUT,
                "Rolling motion with coupled rotation",
            )
        }

        register(MotionKind.ROTATE) { spec ->
            val explicitDelta = spec.endRotationDegrees - spec.startRotationDegrees
            val defaultDelta = when (spec.direction) {
                MotionDirection.COUNTER_CLOCKWISE -> -360f
                else -> 360f
            }
            val targetRot = if (abs(explicitDelta) > 0.5f) spec.endRotationDegrees else spec.startRotationDegrees + defaultDelta
            sampleTravelWithOptionalHold(
                spec.copy(endRotationDegrees = targetRot),
                spec.easing,
                "Smooth angular rotation",
            )
        }

        register(MotionKind.SCALE) { spec ->
            val hasDelta = abs(spec.endScaleX - spec.startScaleX) > 0.01f || abs(spec.endScaleY - spec.startScaleY) > 0.01f
            val endSx = if (hasDelta) spec.endScaleX else spec.startScaleX * 1.35f
            val endSy = if (hasDelta) spec.endScaleY else spec.startScaleY * 1.35f
            sampleTravelWithOptionalHold(
                spec.copy(endScaleX = endSx, endScaleY = endSy),
                spec.easing,
                "Smooth scale change",
            )
        }

        register(MotionKind.JUMP) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            if (count <= 3) return@register sampleTravelWithOptionalHold(spec, MotionEasing.EASE_IN_OUT, "Short jump")
            val active = (count * (1f - spec.holdFraction.coerceIn(0f, 0.35f))).roundToInt().coerceIn(4, count)
            val crouchEnd = max(1, (active * 0.16f).roundToInt())
            val landStart = max(crouchEnd + 2, (active * 0.84f).roundToInt())
            val apexHeight = spec.jumpHeight.coerceIn(0.08f, 0.55f)
            val baseStartY = spec.startY
            val baseEndY = spec.endY
            val articulated = ArticulatedPoseLibrary.hasKnees(spec.secondaryJointIds)
            val ids = spec.secondaryJointIds
            val fwd = spec.forwardSign
            // Articulated rigs crouch with real knee bends, so the whole-body squash is gentler.
            val crouchSquash = if (articulated) 0.92f else 0.80f
            val landSquash = if (articulated) 0.92f else 0.78f
            fun crouchY(baseY: Float, sy: Float, amount: Float): Float {
                val drop = if (articulated) ArticulatedPoseLibrary.crouchDrop(amount, ArticulatedPoseLibrary.QUADRUPED_LEG_LENGTH) * spec.subjectScaleY else 0f
                return (pinBottomY(baseY, sy, spec) + drop).coerceIn(0.05f, 0.95f)
            }

            (0 until count).map { i ->
                val frame = spec.startFrame + i
                when {
                    i < crouchEnd -> {
                        val t = i.toFloat() / crouchEnd.toFloat()
                        val amount = sin(t * PI.toFloat() * 0.5f)
                        val sy = lerp(1f, crouchSquash, amount)
                        val sx = 1f / sy
                        SampledStagePose(
                            frameIndex = frame,
                            x = spec.startX,
                            y = crouchY(baseStartY, sy, amount * 0.8f),
                            scaleX = sx,
                            scaleY = sy,
                            description = "Jump anticipation crouch",
                            secondaryJointRotations = if (articulated) ArticulatedPoseLibrary.crouch(ids, amount * 0.8f, fwd, leanDeg = 12f) else emptyMap(),
                        )
                    }
                    i < landStart -> {
                        val t = (i - crouchEnd).toFloat() / max(1, landStart - crouchEnd).toFloat()
                        val arc = 4f * t * (1f - t)
                        val baseY = lerp(baseStartY, baseEndY, t)
                        val stretch = 1f + 0.14f * (1f - arc)
                        SampledStagePose(
                            frameIndex = frame,
                            x = lerp(spec.startX, spec.endX, t),
                            y = (baseY - apexHeight * arc).coerceIn(0.05f, 0.95f),
                            scaleX = (1f / stretch).coerceIn(0.84f, 1.0f),
                            scaleY = stretch.coerceIn(1.0f, 1.16f),
                            description = "Airborne parabolic jump arc",
                            secondaryJointRotations = if (articulated) ArticulatedPoseLibrary.jumpAir(ids, arc, fwd) else emptyMap(),
                        )
                    }
                    i < active -> {
                        val t = (i - landStart).toFloat() / max(1, active - landStart).toFloat()
                        val squash = sin((1f - t) * PI.toFloat() * 0.5f)
                        val sy = lerp(1f, landSquash, squash)
                        val sx = 1f / sy
                        SampledStagePose(
                            frameIndex = frame,
                            x = spec.endX,
                            y = crouchY(baseEndY, sy, squash * 0.7f),
                            scaleX = sx,
                            scaleY = sy,
                            description = "Jump landing recovery",
                            secondaryJointRotations = if (articulated) ArticulatedPoseLibrary.crouch(ids, squash * 0.7f, fwd, leanDeg = 8f) else emptyMap(),
                        )
                    }
                    else -> SampledStagePose(
                        frameIndex = frame,
                        x = spec.endX,
                        y = baseEndY,
                        description = "Holding after jump",
                    )
                }
            }
        }

        register(MotionKind.FOLLOW_PATH) { spec ->
            val pts = if (spec.waypoints.size >= 2) {
                spec.waypoints
            } else {
                listOf(
                    AnimationDrawingPoint(spec.startX, spec.startY),
                    AnimationDrawingPoint(
                        (spec.startX + spec.endX) * 0.5f,
                        (min(spec.startY, spec.endY) - 0.15f).coerceIn(0.08f, 0.92f),
                    ),
                    AnimationDrawingPoint(spec.endX, spec.endY),
                )
            }
            val count = spec.endFrameExclusive - spec.startFrame
            val activeEnd = max(1, ((count - 1) * (1f - spec.holdFraction.coerceIn(0f, 0.5f))).roundToInt())
            // Arc-length parameterization across polyline segments for smooth speed along the path.
            val segLengths = pts.zipWithNext { a, b -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat() }
            val totalLen = segLengths.sum().coerceAtLeast(0.0001f)
            (0 until count).map { i ->
                val frame = spec.startFrame + i
                val rawT = if (i >= activeEnd) 1f else (i.toFloat() / activeEnd.toFloat()).coerceIn(0f, 1f)
                val eased = spec.easing.evaluate(rawT)
                val targetDist = eased * totalLen
                var acc = 0f
                var px = pts.last().x
                var py = pts.last().y
                for (s in segLengths.indices) {
                    val len = segLengths[s]
                    if (acc + len >= targetDist || s == segLengths.lastIndex) {
                        val localT = if (len <= 0.0001f) 1f else ((targetDist - acc) / len).coerceIn(0f, 1f)
                        px = lerp(pts[s].x, pts[s + 1].x, localT)
                        py = lerp(pts[s].y, pts[s + 1].y, localT)
                        break
                    }
                    acc += len
                }
                SampledStagePose(
                    frameIndex = frame,
                    x = px.coerceIn(0.05f, 0.95f),
                    y = py.coerceIn(0.05f, 0.95f),
                    rotationDegrees = lerp(spec.startRotationDegrees, spec.endRotationDegrees, eased),
                    description = if (i > activeEnd) "Holding at end of path" else "Following path",
                )
            }
        }

        register(MotionKind.SQUASH_AND_STRETCH) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            val intensity = spec.squashIntensity.coerceIn(0.06f, 0.42f)
            (0 until count).map { i ->
                val frame = spec.startFrame + i
                val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
                // One complete squash -> stretch -> settle cycle.
                val wave = sin(t * 2f * PI.toFloat()) * (1f - 0.35f * t)
                val sy = (1f - intensity * wave).coerceIn(0.55f, 1.55f)
                val sx = (1f / sy).coerceIn(0.62f, 1.75f)
                val baseY = lerp(spec.startY, spec.endY, t)
                SampledStagePose(
                    frameIndex = frame,
                    x = lerp(spec.startX, spec.endX, t),
                    y = pinBottomY(baseY, sy, spec),
                    scaleX = sx,
                    scaleY = sy,
                    description = "Volume-preserving squash and stretch",
                )
            }
        }

        register(MotionKind.ANTICIPATION_FOLLOW_THROUGH) { spec ->
            val count = spec.endFrameExclusive - spec.startFrame
            if (count <= 4) return@register sampleTravelWithOptionalHold(spec, MotionEasing.EASE_OUT, "Move")
            val active = (count * (1f - spec.holdFraction.coerceIn(0f, 0.4f))).roundToInt().coerceIn(5, count)
            val antiEnd = max(1, (active * spec.anticipationFraction.coerceIn(0.08f, 0.25f)).roundToInt())
            val followStart = max(antiEnd + 2, (active * (1f - spec.followThroughFraction.coerceIn(0.08f, 0.25f))).roundToInt())
            val dx = spec.endX - spec.startX
            val dy = spec.endY - spec.startY
            val pullX = (spec.startX - dx * 0.08f).coerceIn(0.05f, 0.95f)
            val pullY = (spec.startY - dy * 0.08f).coerceIn(0.05f, 0.95f)
            val overX = (spec.endX + dx * 0.05f).coerceIn(0.05f, 0.95f)
            val overY = (spec.endY + dy * 0.05f).coerceIn(0.05f, 0.95f)

            (0 until count).map { i ->
                val frame = spec.startFrame + i
                when {
                    i < antiEnd -> {
                        val t = i.toFloat() / antiEnd.toFloat()
                        val e = sin(t * PI.toFloat() * 0.5f)
                        SampledStagePose(
                            frameIndex = frame,
                            x = lerp(spec.startX, pullX, e),
                            y = lerp(spec.startY, pullY, e),
                            scaleX = lerp(1f, 0.92f, e),
                            scaleY = lerp(1f, 1.06f, e),
                            description = "Anticipation pullback",
                        )
                    }
                    i < followStart -> {
                        val t = (i - antiEnd).toFloat() / max(1, followStart - antiEnd).toFloat()
                        val e = MotionEasing.EASE_OUT.evaluate(t)
                        SampledStagePose(
                            frameIndex = frame,
                            x = lerp(pullX, overX, e),
                            y = lerp(pullY, overY, e),
                            scaleX = lerp(1.07f, 1f, t),
                            scaleY = lerp(0.94f, 1f, t),
                            description = "Primary travel with stretch",
                        )
                    }
                    i < active -> {
                        val t = (i - followStart).toFloat() / max(1, active - followStart).toFloat()
                        val e = MotionEasing.EASE_OUT.evaluate(t)
                        SampledStagePose(
                            frameIndex = frame,
                            x = lerp(overX, spec.endX, e),
                            y = lerp(overY, spec.endY, e),
                            description = "Follow-through settle",
                        )
                    }
                    else -> SampledStagePose(
                        frameIndex = frame,
                        x = spec.endX,
                        y = spec.endY,
                        description = "Holding final resting pose",
                    )
                }
            }
        }
    }

    private fun sampleTravelWithOptionalHold(
        spec: MotionSpec,
        easing: MotionEasing,
        label: String,
    ): List<SampledStagePose> {
        val count = spec.endFrameExclusive - spec.startFrame
        if (count == 1) {
            return listOf(
                SampledStagePose(
                    frameIndex = spec.startFrame,
                    x = spec.endX,
                    y = spec.endY,
                    rotationDegrees = spec.endRotationDegrees,
                    scaleX = spec.endScaleX,
                    scaleY = spec.endScaleY,
                    description = label,
                ),
            )
        }
        val effectiveHold = spec.holdFraction.coerceIn(0f, 0.65f)
        val speedFactor = spec.speed.coerceIn(0.25f, 4f)
        val moveSpan = max(1, (((count - 1) * (1f - effectiveHold)) / speedFactor).roundToInt().coerceIn(1, count - 1))
        val dx = spec.endX - spec.startX
        return (0 until count).map { i ->
            val frame = spec.startFrame + i
            val holding = i >= moveSpan && (effectiveHold > 0f || speedFactor > 1f)
            val rawT = if (i >= moveSpan) 1f else (i.toFloat() / moveSpan.toFloat()).coerceIn(0f, 1f)
            val eased = easing.evaluate(rawT)
            val secondary = if (holding) {
                emptyMap()
            } else {
                computeSecondaryJointRotations(
                    secondaryJointIds = spec.secondaryJointIds,
                    travelDeltaX = dx,
                    progress = eased,
                    subjectScaleX = spec.subjectScaleX,
                    stage = spec.stage,
                )
            }
            SampledStagePose(
                frameIndex = frame,
                x = if (i >= moveSpan) spec.endX else lerp(spec.startX, spec.endX, eased),
                y = if (i >= moveSpan) spec.endY else lerp(spec.startY, spec.endY, eased),
                rotationDegrees = if (i >= moveSpan) spec.endRotationDegrees else lerp(spec.startRotationDegrees, spec.endRotationDegrees, eased),
                scaleX = if (i >= moveSpan) spec.endScaleX else lerp(spec.startScaleX, spec.endScaleX, eased),
                scaleY = if (i >= moveSpan) spec.endScaleY else lerp(spec.startScaleY, spec.endScaleY, eased),
                description = if (holding) "Holding final position" else label,
                secondaryJointRotations = secondary,
            )
        }
    }

    private fun sampleGaitMotion(
        spec: MotionSpec,
        cycles: Float,
        legSwingDeg: Float,
        armSwingDeg: Float,
        bobAmp: Float,
        leanDeg: Float,
        label: String,
        kneeFlexDeg: Float = 0f,
        elbowBaseDeg: Float = 0f,
    ): List<SampledStagePose> {
        val count = spec.endFrameExclusive - spec.startFrame
        val activeEnd = max(1, ((count - 1) * (1f - spec.holdFraction.coerceIn(0f, 0.5f))).roundToInt())
        val dirSign = if (spec.endX >= spec.startX) 1f else -1f
        return (0 until count).map { i ->
            val frame = spec.startFrame + i
            val holding = i >= activeEnd && spec.holdFraction > 0f
            val rawT = if (i >= activeEnd) 1f else i.toFloat() / activeEnd.toFloat()
            val eased = MotionEasing.EASE_IN_OUT.evaluate(rawT)
            val phase = rawT * cycles * 2f * PI.toFloat() * dirSign
            val bob = if (holding) 0f else abs(sin(phase)) * bobAmp
            val sec = if (holding) {
                emptyMap()
            } else {
                // Two-joint stride: thighs/arms swing, knees flex on the swing leg, elbows bend forward.
                ArticulatedPoseLibrary.gait(
                    ids = spec.secondaryJointIds,
                    phase = phase,
                    travelSign = dirSign,
                    legSwingDeg = legSwingDeg,
                    armSwingDeg = armSwingDeg,
                    kneeFlexDeg = kneeFlexDeg,
                    elbowBaseDeg = elbowBaseDeg,
                )
            }
            SampledStagePose(
                frameIndex = frame,
                x = if (holding) spec.endX else lerp(spec.startX, spec.endX, eased),
                y = (lerp(spec.startY, spec.endY, eased) - bob).coerceIn(0.06f, 0.94f),
                rotationDegrees = if (holding) 0f else leanDeg * dirSign,
                description = if (holding) "Stopped after $label" else label,
                secondaryJointRotations = sec,
            )
        }
    }

    /**
     * Knee-bend pick-up (or place, when [placing]) for rigs with shins: crouch with a forward torso
     * lean, reach both arms down, then stand while the elbows fold to carry the object at the chest.
     * Feet stay planted because the hip drops by [ArticulatedPoseLibrary.crouchDrop].
     */
    private fun sampleArticulatedPickUp(spec: MotionSpec, placing: Boolean): List<SampledStagePose> {
        val count = spec.endFrameExclusive - spec.startFrame
        val split = if (placing) 0.55f else 0.5f
        return (0 until count).map { i ->
            val t = if (count <= 1) 1f else i.toFloat() / (count - 1).toFloat()
            val pose = articulatedPickUpPose(spec.secondaryJointIds, t, spec.facingSign, placing)
            val sy = lerp(1f, 0.97f, pose.bend)
            val drop = pose.drop * spec.subjectScaleY
            SampledStagePose(
                frameIndex = spec.startFrame + i,
                x = lerp(spec.startX, spec.endX, MotionEasing.EASE_IN_OUT.evaluate(t)),
                y = (pinBottomY(lerp(spec.startY, spec.endY, t), sy, spec) + drop).coerceIn(0.05f, 0.95f),
                scaleX = (1f / sy).coerceIn(1f, 1.04f),
                scaleY = sy,
                description = when {
                    placing && t < split -> "Crouching to set the object down"
                    placing -> "Standing back up after placing"
                    t < split -> "Bending knees and reaching down to grasp"
                    else -> "Standing up and lifting the object to the chest"
                },
                secondaryJointRotations = pose.rotations,
            )
        }
    }

    private class ArticulatedPickUpPose(val rotations: Map<String, Float>, val bend: Float, val drop: Float)

    /**
     * Knee-bend pick-up/place pose at progress [t] (0..1): crouch with forward lean, arm reach to the
     * floor, then carry folded at the chest (reversed for placing). [drop] is in subject-local units.
     */
    private fun articulatedPickUpPose(ids: List<String>, t: Float, facing: Float, placing: Boolean): ArticulatedPickUpPose {
        val f = if (facing < 0f) -1f else 1f
        val split = if (placing) 0.55f else 0.5f
        val bend = sin(t.coerceIn(0f, 1f) * PI.toFloat())
        // reach: 0 = arms relaxed, 1 = arms extended to the floor; carry: 0 = open, 1 = folded at chest.
        val (reach, carry) = if (!placing) {
            if (t < split) Pair(t / split, 0f) else Pair(1f - (t - split) / (1f - split), (t - split) / (1f - split))
        } else {
            if (t < split) Pair(t / split, 1f - t / split) else Pair(1f - (t - split) / (1f - split), 0f)
        }
        val sec = LinkedHashMap(ArticulatedPoseLibrary.crouch(ids, bend * 0.9f, f, leanDeg = 38f))
        val armRel = -f * (55f * reach + 45f * carry)
        val elbow = -f * (10f * reach + 85f * carry)
        if (ArticulatedPoseLibrary.RIGHT_ARM in ids) sec[ArticulatedPoseLibrary.RIGHT_ARM] = armRel
        if (ArticulatedPoseLibrary.LEFT_ARM in ids) sec[ArticulatedPoseLibrary.LEFT_ARM] = armRel * 0.85f
        if (ArticulatedPoseLibrary.RIGHT_FOREARM in ids) sec[ArticulatedPoseLibrary.RIGHT_FOREARM] = elbow
        if (ArticulatedPoseLibrary.LEFT_FOREARM in ids) sec[ArticulatedPoseLibrary.LEFT_FOREARM] = elbow
        val drop = ArticulatedPoseLibrary.crouchDrop(bend * 0.9f, ArticulatedPoseLibrary.HUMAN_LEG_LENGTH)
        return ArticulatedPickUpPose(sec, bend, drop)
    }

    /** Physically couples rotation degrees to horizontal travel distance: deltaTheta = dx / r. */
    internal fun computeRollDegrees(deltaXNorm: Float, subjectScaleX: Float, stage: AnimationStage): Float {
        val distancePx = deltaXNorm * stage.widthPx
        val radiusPx = (subjectScaleX * 0.46f * stage.widthPx).coerceAtLeast(8f)
        return (distancePx / radiusPx) * (180f / PI.toFloat())
    }

    private fun computeSecondaryJointRotations(
        secondaryJointIds: List<String>,
        travelDeltaX: Float,
        progress: Float,
        subjectScaleX: Float,
        stage: AnimationStage,
    ): Map<String, Float> {
        if (secondaryJointIds.isEmpty() || abs(travelDeltaX) < 0.01f) return emptyMap()
        val result = LinkedHashMap<String, Float>()
        val stridePhase = progress * 4f * PI.toFloat() * if (travelDeltaX >= 0f) 1f else -1f
        val wheelAngle = computeRollDegrees(travelDeltaX * progress, subjectScaleX * 0.28f, stage)
        val articulated = ArticulatedPoseLibrary.gait(
            ids = secondaryJointIds,
            phase = stridePhase,
            travelSign = if (travelDeltaX >= 0f) 1f else -1f,
            legSwingDeg = 20f,
            armSwingDeg = 16f,
            kneeFlexDeg = 34f,
            elbowBaseDeg = 10f,
        )
        secondaryJointIds.forEach { jointId ->
            when (jointId) {
                ArticulatedPoseLibrary.LEFT_SHIN, ArticulatedPoseLibrary.RIGHT_SHIN,
                ArticulatedPoseLibrary.LEFT_FOREARM, ArticulatedPoseLibrary.RIGHT_FOREARM,
                ArticulatedPoseLibrary.FRONT_LEG_FAR, ArticulatedPoseLibrary.BACK_LEG_FAR,
                ArticulatedPoseLibrary.FRONT_LOWER, ArticulatedPoseLibrary.BACK_LOWER,
                ArticulatedPoseLibrary.FRONT_LOWER_FAR, ArticulatedPoseLibrary.BACK_LOWER_FAR,
                -> articulated[jointId]?.let { result[jointId] = it }
                "front_wheel", "rear_wheel" -> result[jointId] = wheelAngle
                "left_leg", "front_leg" -> result[jointId] = sin(stridePhase) * 20f
                "right_leg", "back_leg" -> result[jointId] = -sin(stridePhase) * 20f
                "left_arm" -> result[jointId] = -sin(stridePhase) * 16f
                "right_arm" -> result[jointId] = sin(stridePhase) * 16f
                "tail" -> result[jointId] = sin(stridePhase * 1.5f) * 12f
                "canopy" -> result[jointId] = sin(progress * 2f * PI.toFloat()) * 4f
                // Wings beat while the body travels (a walking dragon folds them with a gentle sway).
                ArticulatedPoseLibrary.WINGS -> result[jointId] = ArticulatedPoseLibrary.wingFlap(listOf(jointId), progress * 10f * PI.toFloat(), 34f)[jointId] ?: 0f
            }
        }
        return result
    }

    private fun computeRestY(spec: MotionSpec): Float {
        val floor = spec.groundY ?: 0.78f
        val halfBelow = (spec.bottomLocalY - 0.5f) * spec.subjectScaleY
        return (floor - halfBelow).coerceIn(0.10f, 0.94f)
    }

    /** Keeps a subject's bottom contact edge anchored while vertical scale changes. */
    private fun pinBottomY(baseCenterY: Float, scaleY: Float, spec: MotionSpec): Float {
        val halfBelow = (spec.bottomLocalY - 0.5f) * spec.subjectScaleY
        return (baseCenterY + halfBelow * (1f - scaleY)).coerceIn(0.05f, 0.95f)
    }

    private fun defaultTargetX(fromX: Float, direction: MotionDirection?, scaleX: Float): Float {
        val margin = (scaleX * 0.48f + 0.04f).coerceIn(0.10f, 0.35f)
        val leftX = max(margin, 0.20f)
        val rightX = min(1f - margin, 0.80f)
        return when (direction) {
            MotionDirection.LEFT_TO_RIGHT, MotionDirection.UP_RIGHT, MotionDirection.DOWN_RIGHT -> rightX
            MotionDirection.RIGHT_TO_LEFT, MotionDirection.UP_LEFT, MotionDirection.DOWN_LEFT -> leftX
            else -> fromX
        }
    }

    private fun defaultTargetY(
        fromY: Float,
        direction: MotionDirection?,
        groundY: Float?,
        scaleY: Float,
        bottomLocalY: Float,
    ): Float {
        val restY = ((groundY ?: 0.78f) - (bottomLocalY - 0.5f) * scaleY).coerceIn(0.12f, 0.92f)
        return when (direction) {
            MotionDirection.DOWN, MotionDirection.DOWN_LEFT, MotionDirection.DOWN_RIGHT -> restY
            MotionDirection.UP, MotionDirection.UP_LEFT, MotionDirection.UP_RIGHT -> (fromY - 0.30f).coerceIn(0.15f, 0.85f)
            else -> fromY
        }
    }

    /**
     * Rewrites a child subject's root key poses inside `[startFrame..endFrame]` so the child
     * travels solidly with its parent subject during pick-up / carry / place interactions.
     */
    fun applyAttachmentConstraint(
        childPoses: List<AnimationKeyPosePlan>,
        childBlueprint: AnimationDrawingBlueprint,
        parentPoses: List<AnimationKeyPosePlan>,
        parentBlueprint: AnimationDrawingBlueprint,
        constraint: AttachmentConstraint,
        sceneStartFrame: Int,
        frameCount: Int,
    ): List<AnimationKeyPosePlan> {
        if (childPoses.isEmpty() || parentPoses.isEmpty() || frameCount < 2) return childPoses
        val attachStart = sceneStartFrame + (constraint.startProgress.coerceIn(0f, 1f) * (frameCount - 1)).roundToInt()
        val attachEnd = sceneStartFrame + (constraint.endProgress.coerceIn(0f, 1f) * (frameCount - 1)).roundToInt()
        if (attachEnd < attachStart) return childPoses
        val parentByFrame = parentPoses.associateBy { it.frameIndex }
        var lastCarriedStageX: Float? = null
        return childPoses.map { pose ->
            val f = pose.frameIndex
            when {
                f in attachStart..attachEnd -> {
                    val pPose = parentByFrame[f]
                        ?: parentPoses.minByOrNull { abs(it.frameIndex - f) }
                        ?: return@map pose
                    val pRoot = pPose.jointTransforms["root"] ?: AnimationTransform2D(0f, 0f)
                    val pStageX = parentBlueprint.anchorX + pRoot.x * parentBlueprint.scaleX
                    val pStageY = parentBlueprint.anchorY + pRoot.y * parentBlueprint.scaleY
                    val targetStageX = (pStageX + constraint.offsetX).coerceIn(0.05f, 0.95f)
                    val targetStageY = (pStageY + constraint.offsetY).coerceIn(0.05f, 0.95f)
                    lastCarriedStageX = targetStageX
                    val cRoot = pose.jointTransforms["root"] ?: AnimationTransform2D(0f, 0f)
                    val updatedRoot = cRoot.copy(
                        x = (targetStageX - childBlueprint.anchorX) / childBlueprint.scaleX,
                        y = (targetStageY - childBlueprint.anchorY) / childBlueprint.scaleY,
                    )
                    pose.copy(
                        description = "Carried by ${constraint.parentId}",
                        jointTransforms = pose.jointTransforms + ("root" to updatedRoot),
                    )
                }
                f > attachEnd -> {
                    val carriedX = lastCarriedStageX
                    if (carriedX != null) {
                        val cRoot = pose.jointTransforms["root"] ?: AnimationTransform2D(0f, 0f)
                        val curStageX = childBlueprint.anchorX + cRoot.x * childBlueprint.scaleX
                        // If child had no separate post-release motion, keep it resting where the parent placed it.
                        if (abs(curStageX - childBlueprint.anchorX) < 0.005f) {
                            val placedRoot = cRoot.copy(
                                x = (carriedX - childBlueprint.anchorX) / childBlueprint.scaleX,
                            )
                            pose.copy(jointTransforms = pose.jointTransforms + ("root" to placedRoot))
                        } else {
                            pose
                        }
                    } else {
                        pose
                    }
                }
                else -> pose
            }
        }
    }

    /**
     * Converts normalized progress values [0..1] into strictly increasing absolute frame indices.
     * Avoids crashing on short scenes when adjacent model progress values round to the same frame.
     */
    internal fun resolveDistinctFrameIndices(
        progressValues: List<Float>,
        sceneStartFrame: Int,
        frameCount: Int,
    ): List<Int> {
        require(progressValues.size <= frameCount) {
            "Subject has ${progressValues.size} keyframes, which exceeds the $frameCount available frames in the scene."
        }
        val lastFrame = sceneStartFrame + frameCount - 1
        val indices = progressValues.map { p ->
            sceneStartFrame + (p * (frameCount - 1)).roundToInt().coerceIn(0, frameCount - 1)
        }.toMutableList()
        indices[0] = sceneStartFrame
        indices[indices.lastIndex] = lastFrame
        for (i in 1 until indices.lastIndex) {
            val minAllowed = indices[i - 1] + 1
            val maxAllowed = lastFrame - (indices.lastIndex - i)
            indices[i] = indices[i].coerceIn(minAllowed, maxAllowed)
        }
        return indices
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

package com.sarim.frameoverlay.parser

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Deterministic two-joint pose math shared by the motion generators.
 *
 * Upper bones keep their legacy joint IDs (`left_leg`, `right_arm`, `front_leg`, `left_wing`,
 * `canopy`, ...) so older plans and tests keep working. Lower bones are optional children
 * (`left_shin`, `right_forearm`, `front_lower`, `left_wingtip`, `canopy_top`, ...); every helper
 * only emits rotations for joint IDs the subject's rig actually declares.
 *
 * Sign convention: stage Y points down, so a positive rotation turns a hanging limb toward
 * screen-left. A character facing/travelling right therefore swings a limb *forward* with a
 * negative angle; [facing] / `travelSign` flips that for left-facing subjects.
 */
internal object ArticulatedPoseLibrary {
    const val TORSO = "torso"
    const val HEAD = "head"
    const val LEFT_ARM = "left_arm"
    const val RIGHT_ARM = "right_arm"
    const val LEFT_FOREARM = "left_forearm"
    const val RIGHT_FOREARM = "right_forearm"
    const val LEFT_LEG = "left_leg"
    const val RIGHT_LEG = "right_leg"
    const val LEFT_SHIN = "left_shin"
    const val RIGHT_SHIN = "right_shin"

    const val FRONT_LEG = "front_leg"
    const val BACK_LEG = "back_leg"
    const val FRONT_LEG_FAR = "front_leg_far"
    const val BACK_LEG_FAR = "back_leg_far"
    const val FRONT_LOWER = "front_lower"
    const val BACK_LOWER = "back_lower"
    const val FRONT_LOWER_FAR = "front_lower_far"
    const val BACK_LOWER_FAR = "back_lower_far"
    const val TAIL = "tail"

    /** Stride swing (degrees) from which four-legged animals gallop instead of walking. */
    const val GALLOP_SWING = 30f
    const val GALLOP_FAR_LAG = 0.35f
    /** Side-on beasts (dragons) beat both wings together on one hinge. */
    const val WINGS = "wings"
    const val LEFT_WING = "left_wing"
    const val RIGHT_WING = "right_wing"
    const val LEFT_WINGTIP = "left_wingtip"
    const val RIGHT_WINGTIP = "right_wingtip"

    const val CANOPY = "canopy"
    const val CANOPY_TOP = "canopy_top"

    /** Upper + lower leg length (hip to ankle) in subject-local units for the built-in rigs. */
    const val HUMAN_LEG_LENGTH = 0.27f
    const val QUADRUPED_LEG_LENGTH = 0.27f

    fun hasKnees(ids: Collection<String>): Boolean =
        LEFT_SHIN in ids || RIGHT_SHIN in ids || FRONT_LOWER in ids || BACK_LOWER in ids

    /**
     * Walk/run cycle. [phase] is the gait phase in radians (already signed by travel direction,
     * matching the legacy gait). Knees flex only during each leg's swing so the planted foot
     * stays straight; elbows carry a base bend plus extra bend on the forward swing.
     */
    fun gait(
        ids: Collection<String>,
        phase: Float,
        travelSign: Float,
        legSwingDeg: Float,
        armSwingDeg: Float,
        kneeFlexDeg: Float,
        elbowBaseDeg: Float,
    ): Map<String, Float> = buildMap {
        val s = if (travelSign < 0f) -1f else 1f
        val sinP = sin(phase)
        val cosP = cos(phase)
        // Biped legs (legacy upper-leg swing preserved exactly).
        if (LEFT_LEG in ids) put(LEFT_LEG, sinP * legSwingDeg)
        if (RIGHT_LEG in ids) put(RIGHT_LEG, -sinP * legSwingDeg)
        if (LEFT_SHIN in ids) put(LEFT_SHIN, s * kneeFlexDeg * (max(0f, -cosP) + 0.10f))
        if (RIGHT_SHIN in ids) put(RIGHT_SHIN, s * kneeFlexDeg * (max(0f, cosP) + 0.10f))
        // Arms swing opposite to legs; elbows bend forward.
        if (LEFT_ARM in ids) put(LEFT_ARM, -sinP * armSwingDeg)
        if (RIGHT_ARM in ids) put(RIGHT_ARM, sinP * armSwingDeg)
        if (LEFT_FOREARM in ids) put(LEFT_FOREARM, -s * (elbowBaseDeg + armSwingDeg * 0.8f * max(0f, s * sinP)))
        if (RIGHT_FOREARM in ids) put(RIGHT_FOREARM, -s * (elbowBaseDeg + armSwingDeg * 0.8f * max(0f, -s * sinP)))
        // Quadruped: walking is a diagonal gait (near-front pairs with far-back); running is a gallop
        // (both fronts reach together, both hinds push together, far leg a beat behind its partner).
        val gallop = legSwingDeg >= GALLOP_SWING
        val farLag = if (gallop) GALLOP_FAR_LAG else PI.toFloat()
        val sinFar = sin(phase - farLag)
        val cosFar = cos(phase - farLag)
        if (FRONT_LEG in ids) put(FRONT_LEG, sinP * legSwingDeg)
        if (BACK_LEG in ids) put(BACK_LEG, -sinP * legSwingDeg)
        if (FRONT_LEG_FAR in ids) put(FRONT_LEG_FAR, sinFar * legSwingDeg)
        if (BACK_LEG_FAR in ids) put(BACK_LEG_FAR, -sinFar * legSwingDeg)
        if (FRONT_LOWER in ids) put(FRONT_LOWER, s * kneeFlexDeg * (max(0f, -cosP) + 0.10f))
        if (FRONT_LOWER_FAR in ids) put(FRONT_LOWER_FAR, s * kneeFlexDeg * (max(0f, -cosFar) + 0.10f))
        // Hind hocks fold the other way, giving the characteristic dog-leg silhouette.
        if (BACK_LOWER in ids) put(BACK_LOWER, -s * kneeFlexDeg * (max(0f, cosP) + 0.10f))
        if (BACK_LOWER_FAR in ids) put(BACK_LOWER_FAR, -s * kneeFlexDeg * (max(0f, cosFar) + 0.10f))
        // Secondary motion: tail follow-through lags the stride; head counter-bobs.
        if (TAIL in ids) put(TAIL, sin(phase * 1.4f) * 16f)
        if (HEAD in ids) put(HEAD, sin(phase * 2f) * 2.5f)
    }

    /** Wing flap with a lagging wingtip (follow-through / overlapping action). */
    fun wingFlap(ids: Collection<String>, flapPhase: Float, amplitudeDeg: Float): Map<String, Float> = buildMap {
        val flap = sin(flapPhase) * amplitudeDeg
        val tip = sin(flapPhase - 0.9f) * amplitudeDeg * 0.65f
        if (WINGS in ids) put(WINGS, flap)
        if (LEFT_WING in ids) put(LEFT_WING, -flap)
        if (RIGHT_WING in ids) put(RIGHT_WING, flap)
        if (LEFT_WINGTIP in ids) put(LEFT_WINGTIP, -tip)
        if (RIGHT_WINGTIP in ids) put(RIGHT_WINGTIP, tip)
    }

    /**
     * Knee-bend crouch with planted feet: thighs rotate forward by alpha and shins back by 2*alpha
     * so the ankle stays under the hip. [amount] in 0..1. Torso leans forward by [leanDeg] * amount.
     */
    fun crouch(ids: Collection<String>, amount: Float, facing: Float, leanDeg: Float = 0f): Map<String, Float> = buildMap {
        val a = amount.coerceIn(0f, 1f)
        val f = if (facing < 0f) -1f else 1f
        val alpha = 50f * a
        if (LEFT_SHIN in ids || RIGHT_SHIN in ids) {
            if (LEFT_LEG in ids) put(LEFT_LEG, -f * alpha)
            if (RIGHT_LEG in ids) put(RIGHT_LEG, -f * alpha)
            if (LEFT_SHIN in ids) put(LEFT_SHIN, f * 2f * alpha)
            if (RIGHT_SHIN in ids) put(RIGHT_SHIN, f * 2f * alpha)
        }
        if (FRONT_LOWER in ids || BACK_LOWER in ids) {
            if (FRONT_LEG in ids) put(FRONT_LEG, -f * alpha)
            if (FRONT_LEG_FAR in ids) put(FRONT_LEG_FAR, -f * alpha)
            if (FRONT_LOWER in ids) put(FRONT_LOWER, f * 2f * alpha)
            if (FRONT_LOWER_FAR in ids) put(FRONT_LOWER_FAR, f * 2f * alpha)
            if (BACK_LEG in ids) put(BACK_LEG, f * alpha)
            if (BACK_LEG_FAR in ids) put(BACK_LEG_FAR, f * alpha)
            if (BACK_LOWER in ids) put(BACK_LOWER, -f * 2f * alpha)
            if (BACK_LOWER_FAR in ids) put(BACK_LOWER_FAR, -f * 2f * alpha)
        }
        if (leanDeg != 0f && TORSO in ids) {
            put(TORSO, f * leanDeg * a)
            // Head counter-rotates so the eyes stay on the target.
            if (HEAD in ids) put(HEAD, -f * leanDeg * a * 0.45f)
        }
    }

    /** Local-unit hip drop that keeps feet planted during [crouch]. */
    fun crouchDrop(amount: Float, legLength: Float): Float {
        val alpha = 50f * amount.coerceIn(0f, 1f) * (PI.toFloat() / 180f)
        return legLength * (1f - cos(alpha))
    }

    /** Airborne leg tuck/extension for jumps. [arc] is 0 at take-off/landing and 1 at the apex. */
    fun jumpAir(ids: Collection<String>, arc: Float, facing: Float): Map<String, Float> = buildMap {
        val f = if (facing < 0f) -1f else 1f
        val tuck = arc.coerceIn(0f, 1f)
        val extend = 1f - tuck
        // Biped: knees tuck at the apex, arms swing up on take-off.
        if (LEFT_LEG in ids) put(LEFT_LEG, -f * 35f * tuck)
        if (RIGHT_LEG in ids) put(RIGHT_LEG, -f * 20f * tuck)
        if (LEFT_SHIN in ids) put(LEFT_SHIN, f * 70f * tuck)
        if (RIGHT_SHIN in ids) put(RIGHT_SHIN, f * 55f * tuck)
        if (LEFT_ARM in ids) put(LEFT_ARM, -f * (40f + 60f * extend))
        if (RIGHT_ARM in ids) put(RIGHT_ARM, -f * (40f + 60f * extend))
        // Quadruped: stretch at take-off/landing (front reaches forward, hind pushes back), tuck at apex.
        if (FRONT_LEG in ids) put(FRONT_LEG, -f * (40f * extend + 10f * tuck))
        if (FRONT_LEG_FAR in ids) put(FRONT_LEG_FAR, -f * (34f * extend + 6f * tuck))
        if (FRONT_LOWER in ids) put(FRONT_LOWER, f * 55f * tuck)
        if (FRONT_LOWER_FAR in ids) put(FRONT_LOWER_FAR, f * 50f * tuck)
        if (BACK_LEG in ids) put(BACK_LEG, f * (40f * extend - 15f * tuck))
        if (BACK_LEG_FAR in ids) put(BACK_LEG_FAR, f * (34f * extend - 10f * tuck))
        if (BACK_LOWER in ids) put(BACK_LOWER, -f * 50f * tuck)
        if (BACK_LOWER_FAR in ids) put(BACK_LOWER_FAR, -f * 45f * tuck)
        if (TAIL in ids) put(TAIL, f * (18f * extend - 10f * tuck))
    }

    /**
     * Two-tier foliage sway: the upper canopy lags the lower canopy (follow-through), so wind reads
     * as a travelling wave instead of one rigid tilt.
     */
    fun canopySway(ids: Collection<String>, t: Float, cycles: Float, amplitudeDeg: Float): Map<String, Float> = buildMap {
        val w = 2f * PI.toFloat() * cycles
        if (CANOPY in ids) put(CANOPY, sin(t * w) * amplitudeDeg)
        if (CANOPY_TOP in ids) put(CANOPY_TOP, sin(t * w - 0.7f) * amplitudeDeg * 0.6f)
    }
}

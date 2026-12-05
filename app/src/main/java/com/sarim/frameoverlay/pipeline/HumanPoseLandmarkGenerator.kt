package com.sarim.frameoverlay.pipeline

import com.sarim.frameoverlay.model.AnimationTransform2D
import kotlin.math.abs
import kotlin.math.sin

/**
 * Produces a first-pass 2D human pose guide for the native drawing workflow.
 *
 * These normalized semantic landmarks describe pose construction only. They are not a rig,
 * mesh, final character drawing, or a substitute for approved model-sheet artwork.
 */
object HumanPoseLandmarkGenerator {
    const val HEAD = "head"
    const val NECK = "neck"
    const val SHOULDER_L = "shoulder_l"
    const val SHOULDER_R = "shoulder_r"
    const val ELBOW_L = "elbow_l"
    const val ELBOW_R = "elbow_r"
    const val WRIST_L = "wrist_l"
    const val WRIST_R = "wrist_r"
    const val HIP_L = "hip_l"
    const val HIP_R = "hip_r"
    const val KNEE_L = "knee_l"
    const val KNEE_R = "knee_r"
    const val ANKLE_L = "ankle_l"
    const val ANKLE_R = "ankle_r"

    private data class Point(val x: Float, val y: Float)

    fun generate(archetype: ActionArchetype, progress: Float): Map<String, AnimationTransform2D> {
        val t = progress.coerceIn(0f, 1f)
        val wave = sin(t * 6.2831855f)
        val lift = sin(t * 3.1415927f).coerceAtLeast(0f)
        val ease = t * t * (3f - 2f * t)
        val p = linkedMapOf(
            HEAD to Point(0.50f, 0.12f),
            NECK to Point(0.50f, 0.245f),
            SHOULDER_L to Point(0.38f, 0.285f),
            SHOULDER_R to Point(0.62f, 0.285f),
            ELBOW_L to Point(0.31f, 0.425f),
            ELBOW_R to Point(0.69f, 0.425f),
            WRIST_L to Point(0.285f, 0.555f),
            WRIST_R to Point(0.715f, 0.555f),
            HIP_L to Point(0.43f, 0.555f),
            HIP_R to Point(0.57f, 0.555f),
            KNEE_L to Point(0.415f, 0.735f),
            KNEE_R to Point(0.585f, 0.735f),
            ANKLE_L to Point(0.395f, 0.94f),
            ANKLE_R to Point(0.605f, 0.94f),
        )
        fun move(key: String, dx: Float = 0f, dy: Float = 0f) {
            val old = p.getValue(key)
            p[key] = Point(old.x + dx, old.y + dy)
        }

        when (archetype) {
            ActionArchetype.WALK_CYCLE -> {
                val stride = wave * 0.075f
                move(KNEE_L, stride, -abs(wave) * 0.018f)
                move(ANKLE_L, stride * 1.7f, -abs(wave) * 0.025f)
                move(KNEE_R, -stride, -abs(wave) * 0.018f)
                move(ANKLE_R, -stride * 1.7f, -abs(wave) * 0.025f)
                move(ELBOW_L, -stride * 0.5f)
                move(WRIST_L, -stride, abs(wave) * 0.02f)
                move(ELBOW_R, stride * 0.5f)
                move(WRIST_R, stride, abs(wave) * 0.02f)
                move(HEAD, dy = abs(wave) * 0.012f)
            }
            ActionArchetype.RUN_CYCLE -> {
                val stride = wave * 0.13f
                move(HEAD, 0.025f, 0.012f)
                move(NECK, 0.018f, 0.008f)
                move(KNEE_L, stride, -abs(wave) * 0.045f)
                move(ANKLE_L, stride * 1.8f, -abs(wave) * 0.095f)
                move(KNEE_R, -stride, -abs(wave) * 0.045f)
                move(ANKLE_R, -stride * 1.8f, -abs(wave) * 0.095f)
                move(ELBOW_L, -stride * 0.7f, -0.025f)
                move(WRIST_L, -stride * 1.2f, -0.06f)
                move(ELBOW_R, stride * 0.7f, -0.025f)
                move(WRIST_R, stride * 1.2f, -0.06f)
            }
            ActionArchetype.KNEEL_DOWN -> {
                move(HIP_L, dy = ease * 0.07f)
                move(HIP_R, dy = ease * 0.07f)
                move(KNEE_L, -ease * 0.035f, ease * 0.10f)
                move(ANKLE_L, -ease * 0.04f, ease * 0.025f)
                move(KNEE_R, ease * 0.025f, ease * 0.035f)
                move(ANKLE_R, ease * 0.09f, -ease * 0.02f)
                move(HEAD, 0.012f * ease, 0.025f * ease)
                move(WRIST_L, 0.05f * ease, 0.04f * ease)
            }
            ActionArchetype.EXAMINE_AND_REACT -> {
                val recoil = sin(t * 3.1415927f)
                move(HEAD, 0.04f * recoil, -0.012f * recoil)
                move(ELBOW_L, -0.025f * recoil, -0.05f * recoil)
                move(WRIST_L, -0.03f * recoil, -0.09f * recoil)
                move(ELBOW_R, 0.025f * recoil, -0.05f * recoil)
                move(WRIST_R, 0.03f * recoil, -0.09f * recoil)
            }
            ActionArchetype.REACH_AND_TOUCH -> {
                move(ELBOW_R, ease * 0.12f, -ease * 0.03f)
                move(WRIST_R, ease * 0.25f, -ease * 0.13f)
                move(HEAD, ease * 0.02f, -ease * 0.01f)
                move(ELBOW_L, -ease * 0.02f, -ease * 0.02f)
            }
            ActionArchetype.TURN_AROUND -> {
                val turn = sin(t * 3.1415927f)
                move(HEAD, turn * 0.06f)
                move(SHOULDER_L, turn * 0.02f)
                move(SHOULDER_R, -turn * 0.02f)
                move(ELBOW_L, turn * 0.035f, 0.012f)
                move(ELBOW_R, -turn * 0.035f, 0.012f)
            }
            ActionArchetype.JUMP_AND_LAND -> {
                move(HEAD, dy = -lift * 0.05f)
                move(NECK, dy = -lift * 0.04f)
                move(HIP_L, dy = -lift * 0.09f)
                move(HIP_R, dy = -lift * 0.09f)
                move(KNEE_L, -lift * 0.05f, -lift * 0.11f)
                move(KNEE_R, lift * 0.05f, -lift * 0.11f)
                move(ANKLE_L, -lift * 0.09f, -lift * 0.26f)
                move(ANKLE_R, lift * 0.09f, -lift * 0.26f)
                move(ELBOW_L, -lift * 0.06f, -lift * 0.14f)
                move(WRIST_L, -lift * 0.09f, -lift * 0.28f)
                move(ELBOW_R, lift * 0.06f, -lift * 0.14f)
                move(WRIST_R, lift * 0.09f, -lift * 0.28f)
            }
            ActionArchetype.CUSTOM_ACTING -> {
                val gesture = sin(t * 3.1415927f)
                move(HEAD, gesture * 0.02f, -gesture * 0.01f)
                move(ELBOW_R, gesture * 0.03f, -gesture * 0.02f)
                move(WRIST_R, gesture * 0.08f, -gesture * 0.05f)
            }
        }

        return p.mapValues { (_, point) ->
            AnimationTransform2D(
                x = point.x.coerceIn(0.02f, 0.98f),
                y = point.y.coerceIn(0.02f, 0.98f),
            )
        }
    }
}

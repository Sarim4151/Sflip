package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.CameraEffect
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Converts semantic subject/action tracks into independent native drawing geometry.
 * The screenplay itself is never scanned here; scene membership and timing come from
 * the structured production plan.
 */
internal object SemanticSubjectRenderer {

    fun render(plan: AnimationProductionPlan): AnimationProject {
        AnimationProductionPlanValidator.requireValid(plan)
        require(plan.actions.all { it.method == AnimationMethod.FRAME_BY_FRAME }) {
            "SemanticSubjectRenderer currently accepts frame-by-frame actions only."
        }
        CharacterBible.clear()
        val frames = mutableListOf<AnimationFrame>()
        val orderedScenes = plan.scenes.sortedBy { it.startFrame }
        require(orderedScenes.firstOrNull()?.startFrame == 0) {
            "Scene timeline must begin at frame zero."
        }
        require(orderedScenes.zipWithNext().all { (left, right) ->
            left.endFrameExclusive == right.startFrame
        } && orderedScenes.last().endFrameExclusive == plan.totalFrames) {
            "Scene ranges must cover the complete timeline contiguously."
        }

        orderedScenes.forEachIndexed { sceneIndex, scene ->
            val sceneShots = plan.shots.filter { it.sceneId == scene.id }
            val sceneActions = plan.actions.filter { it.sceneId == scene.id }
            val visibleSubjects = plan.subjects.filter { subject ->
                scene.id in subject.sceneIds ||
                    sceneActions.any { it.subjectId == subject.id } ||
                    (subject.sceneIds.isEmpty() && plan.subjects.size == 1)
            }
            val backgroundDescription = buildString {
                append(scene.title)
                sceneShots.forEach { append(" ").append(it.description) }
            }
            val sceneFrameCount = scene.endFrameExclusive - scene.startFrame

            for (frameIndex in scene.startFrame until scene.endFrameExclusive) {
                val sceneProgress = if (sceneFrameCount <= 1) 0f
                    else (frameIndex - scene.startFrame).toFloat() / (sceneFrameCount - 1)
                val (backgroundStrokes, backgroundFills) =
                    ScriptSceneGenerator.drawSemanticBackground(backgroundDescription, sceneProgress)
                val foregroundStrokes = mutableListOf<NormalizedStroke>()
                val foregroundFills = mutableListOf<FillTarget>()

                visibleSubjects.forEachIndexed { subjectIndex, subject ->
                    val activeActions = sceneActions
                        .filter { it.subjectId == subject.id && frameIndex >= it.startFrame && frameIndex < it.endFrameExclusive }
                        .sortedBy { it.startFrame }
                    val action = activeActions.firstOrNull()
                    val actionProgress = action?.let { rangeProgress(frameIndex, it.startFrame, it.endFrameExclusive) }
                        ?: sceneProgress
                    val subjectDescription = buildSubjectDescription(subject, activeActions, frameIndex)
                    val slotX = subjectSlot(subjectIndex, visibleSubjects.size)

                    val drawing = when {
                        isHuman(subject) -> {
                            val source = ScriptSceneGenerator.drawSemanticHumanSubject(
                                subjectId = subject.id,
                                description = subjectDescription,
                                progress = actionProgress,
                                frameIndex = frameIndex,
                            )
                            transformDrawing(
                                source,
                                sourceCenterX = humanMotionCenter(activeActions, actionProgress),
                                targetCenterX = slotX,
                                scaleX = (1.18f / visibleSubjects.size.coerceAtLeast(1)).coerceIn(0.42f, 1f),
                                scaleY = 0.94f,
                            )
                        }
                        isAnimal(subject) -> drawAnimal(subject, activeActions, actionProgress, slotX, frameIndex)
                        else -> drawObject(subject, activeActions, actionProgress, slotX)
                    }
                    foregroundStrokes += drawing.first
                    foregroundFills += drawing.second
                }

                val activeShot = sceneShots.firstOrNull {
                    frameIndex >= it.startFrame && frameIndex < it.endFrameExclusive
                } ?: sceneShots.firstOrNull()
                val frame = AnimationFrame(
                    sceneIndex = sceneIndex,
                    sceneTitle = scene.title,
                    backgroundStrokes = backgroundStrokes,
                    backgroundFills = backgroundFills,
                    foregroundStrokes = foregroundStrokes,
                    foregroundFills = foregroundFills,
                )
                frames += ScriptSceneGenerator.applySemanticCamera(
                    frame,
                    cameraEffect(activeShot?.cameraIntent),
                    sceneProgress,
                )
            }
        }

        require(frames.size == plan.totalFrames) {
            "Rendered frame count does not match the production plan."
        }
        return AnimationProject(
            name = plan.name + " (" + frames.size + "f)",
            fps = plan.fps,
            frames = frames,
        )
    }

    private fun buildSubjectDescription(
        subject: AnimationSubjectPlan,
        actions: List<AnimationActionPlan>,
        frameIndex: Int,
    ): String = buildString {
        append(subject.name).append(" ").append(subject.kind).append(" ")
        append(subject.species.orEmpty()).append(" ").append(subject.visualIdentity).append(" ")
        append(subject.continuityLocks.joinToString(" "))
        actions.forEach { action ->
            append(" ").append(action.actionName).append(" ").append(action.motionIntent)
            action.keyPoses.minByOrNull { kotlin.math.abs(it.frameIndex - frameIndex) }?.let { pose ->
                append(" ").append(pose.description).append(" ").append(pose.expression.orEmpty())
            }
        }
    }

    private fun isHuman(subject: AnimationSubjectPlan): Boolean {
        val kind = subject.kind.lowercase()
        val species = subject.species.orEmpty().lowercase()
        return kind in setOf("human", "person", "character", "human_character") ||
            species.contains("human") || species.contains("person")
    }

    private fun isAnimal(subject: AnimationSubjectPlan): Boolean {
        val kind = subject.kind.lowercase()
        val species = subject.species.orEmpty().lowercase()
        return kind in setOf("animal", "bird", "fish", "creature", "pet") ||
            (species.isNotBlank() && kind !in setOf("object", "prop", "vehicle", "environment"))
    }

    private fun subjectSlot(index: Int, count: Int): Float =
        if (count <= 1) 0.5f else (0.16f + index * (0.68f / (count - 1))).coerceIn(0.12f, 0.88f)

    private fun rangeProgress(frame: Int, start: Int, endExclusive: Int): Float {
        val length = (endExclusive - start).coerceAtLeast(1)
        return if (length <= 1) 0f else ((frame - start).toFloat() / (length - 1)).coerceIn(0f, 1f)
    }

    private fun humanMotionCenter(actions: List<AnimationActionPlan>, progress: Float): Float {
        val text = actions.joinToString(" ") { it.actionName + " " + it.motionIntent }.lowercase()
        if (text.contains("leftward") || text.contains("right to left") || text.contains("moves left")) {
            return 0.76f - 0.52f * progress
        }
        val moves = listOf("walk", "run", "dash", "sprint", "move", "approach", "leave", "escape", "chase")
            .any { text.contains(it) }
        return if (moves) 0.24f + 0.52f * progress else 0.5f
    }

    private fun transformDrawing(
        drawing: Pair<List<NormalizedStroke>, List<FillTarget>>,
        sourceCenterX: Float,
        targetCenterX: Float,
        scaleX: Float,
        scaleY: Float,
    ): Pair<List<NormalizedStroke>, List<FillTarget>> {
        fun transform(point: PointF) = PointF(
            (targetCenterX + (point.x - sourceCenterX) * scaleX).coerceIn(0.02f, 0.98f),
            (0.52f + (point.y - 0.52f) * scaleY).coerceIn(0.02f, 0.98f),
        )
        return drawing.first.map { it.copy(points = it.points.map(::transform)) } to
            drawing.second.map { it.copy(point = transform(it.point)) }
    }

    private fun drawAnimal(
        subject: AnimationSubjectPlan,
        actions: List<AnimationActionPlan>,
        progress: Float,
        slotX: Float,
        frameIndex: Int,
    ): Pair<List<NormalizedStroke>, List<FillTarget>> {
        val text = (subject.kind + " " + subject.species.orEmpty()).lowercase()
        val actionText = actions.joinToString(" ") { it.actionName + " " + it.motionIntent }.lowercase()
        val moving = listOf("walk", "run", "fly", "swim", "move", "approach", "leave", "escape", "chase")
            .any { actionText.contains(it) }
        val direction = if (actionText.contains("leftward") || actionText.contains("right to left") ||
            actionText.contains("moves left") || actionText.contains("to the left")) -1f else 1f
        val travel = if (moving) (progress - 0.5f) * 0.28f * direction else 0f
        val bob = if (moving) 0.012f * sin(progress * 4f * PI.toFloat()) else 0.004f * sin(frameIndex * 0.16f)
        val cx = (slotX + travel).coerceIn(0.12f, 0.88f)
        val cy = 0.61f + bob
        val strokes = mutableListOf<NormalizedStroke>()
        val fills = mutableListOf<FillTarget>()
        val isBird = text.contains("bird") || text.contains("avian")
        val isFish = text.contains("fish") || text.contains("aquatic")
        val bodyRx = if (isBird) 0.105f else if (isFish) 0.13f else 0.115f
        val bodyRy = if (isBird) 0.065f else if (isFish) 0.075f else 0.09f
        strokes += outline(ellipse(cx, cy, bodyRx, bodyRy, 18))
        fills += FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.CHARACTER)

        val headX = cx + direction * bodyRx * 0.92f
        val headY = cy - bodyRy * 0.55f
        val headR = if (isBird) 0.052f else 0.058f
        strokes += outline(ellipse(headX, headY, headR, headR, 14))
        fills += FillTarget(PointF(headX, headY), StrokeLayer.FOREGROUND, ColorRole.CHARACTER)
        val eyeX = headX + direction * headR * 0.35f
        strokes += outline(ellipse(eyeX, headY - 0.005f, 0.008f, 0.008f, 8), 85L)

        if (isBird) {
            val flap = 0.045f * sin(progress * 4f * PI.toFloat())
            strokes += outline(listOf(
                PointF(cx - 0.02f, cy - 0.02f),
                PointF(cx - 0.055f, cy - 0.10f - flap),
                PointF(cx + 0.045f, cy - 0.045f),
            ), 140L)
            strokes += outline(listOf(
                PointF(headX + direction * headR * 0.75f, headY),
                PointF(headX + direction * headR * 1.55f, headY + 0.012f),
                PointF(headX + direction * headR * 0.75f, headY + 0.02f),
            ), 100L)
            strokes += outline(listOf(
                PointF(cx - direction * bodyRx, cy),
                PointF(cx - direction * bodyRx * 1.45f, cy - 0.025f),
                PointF(cx - direction * bodyRx, cy + 0.02f),
            ), 100L)
        } else if (isFish) {
            strokes += outline(listOf(
                PointF(cx - direction * bodyRx * 0.78f, cy),
                PointF(cx - direction * bodyRx * 1.55f, cy - 0.07f),
                PointF(cx - direction * bodyRx * 1.55f, cy + 0.07f),
                PointF(cx - direction * bodyRx * 0.78f, cy),
            ))
            strokes += outline(listOf(PointF(cx, cy), PointF(cx - 0.03f, cy - 0.09f), PointF(cx + 0.05f, cy - 0.02f)), 95L)
        } else {
            val legSwing = if (moving) 0.035f * sin(progress * 4f * PI.toFloat()) else 0f
            listOf(-1f, 1f).forEach { side ->
                val x = cx + side * bodyRx * 0.55f
                val phase = legSwing * side
                strokes += outline(listOf(PointF(x, cy + bodyRy * 0.55f), PointF(x + phase, cy + bodyRy + 0.075f)), 130L)
                strokes += outline(listOf(PointF(x + 0.035f, cy + bodyRy * 0.45f), PointF(x + 0.035f - phase, cy + bodyRy + 0.075f)), 130L)
            }
            strokes += outline(listOf(
                PointF(cx - direction * bodyRx, cy + 0.015f),
                PointF(cx - direction * bodyRx * 1.55f, cy - 0.015f),
                PointF(cx - direction * bodyRx * 1.72f, cy - 0.055f),
            ), 115L)
            if (text.contains("cat") || text.contains("fox")) {
                listOf(-1f, 1f).forEach { side ->
                    val ex = headX + side * 0.032f
                    strokes += outline(listOf(PointF(ex - 0.018f, headY - 0.03f), PointF(ex, headY - 0.085f), PointF(ex + 0.018f, headY - 0.03f)), 110L)
                }
            }
        }
        return strokes to fills
    }

    private fun drawObject(
        subject: AnimationSubjectPlan,
        actions: List<AnimationActionPlan>,
        progress: Float,
        slotX: Float,
    ): Pair<List<NormalizedStroke>, List<FillTarget>> {
        val kind = subject.kind.lowercase()
        val actionText = actions.joinToString(" ") { it.actionName + " " + it.motionIntent }.lowercase()
        val moving = listOf("move", "roll", "drive", "fly", "fall", "slide", "rise").any { actionText.contains(it) }
        val direction = if (actionText.contains("left")) -1f else 1f
        val cx = (slotX + if (moving) direction * (progress - 0.5f) * 0.22f else 0f).coerceIn(0.12f, 0.88f)
        val cy = 0.64f - if (actionText.contains("rise")) progress * 0.18f else if (actionText.contains("fall")) progress * 0.18f else 0f
        val strokes = mutableListOf<NormalizedStroke>()
        val fills = mutableListOf<FillTarget>()
        if (kind.contains("vehicle")) {
            val body = listOf(PointF(cx - 0.14f, cy - 0.045f), PointF(cx + 0.14f, cy - 0.045f), PointF(cx + 0.11f, cy + 0.045f), PointF(cx - 0.12f, cy + 0.045f), PointF(cx - 0.14f, cy - 0.045f))
            strokes += outline(body)
            fills += FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.ACCENT)
            listOf(-0.075f, 0.075f).forEach { dx ->
                strokes += outline(ellipse(cx + dx, cy + 0.055f, 0.028f, 0.028f, 10), 110L)
                fills += FillTarget(PointF(cx + dx, cy + 0.055f), StrokeLayer.FOREGROUND, ColorRole.OUTLINE)
            }
        } else {
            val width = if (kind.contains("long")) 0.16f else 0.12f
            val height = if (kind.contains("tall")) 0.16f else 0.10f
            val body = listOf(PointF(cx - width, cy - height), PointF(cx + width, cy - height), PointF(cx + width, cy + height), PointF(cx - width, cy + height), PointF(cx - width, cy - height))
            strokes += outline(body)
            fills += FillTarget(PointF(cx, cy), StrokeLayer.FOREGROUND, ColorRole.ACCENT)
        }
        return strokes to fills
    }

    private fun cameraEffect(intent: String?): CameraEffect {
        val value = intent.orEmpty().lowercase()
        return when {
            "zoom" in value || "push in" in value || "dolly in" in value -> CameraEffect.ZOOM_IN
            "pan right" in value -> CameraEffect.PAN_RIGHT
            "pan left" in value -> CameraEffect.PAN_LEFT
            else -> CameraEffect.STATIC
        }
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, steps: Int): List<PointF> =
        (0..steps).map { index ->
            val angle = 2.0 * PI * index / steps
            PointF(
                (cx + rx * cos(angle).toFloat()).coerceIn(0.02f, 0.98f),
                (cy + ry * sin(angle).toFloat()).coerceIn(0.02f, 0.98f),
            )
        }

    private fun outline(points: List<PointF>, durationMs: Long = 145L) =
        NormalizedStroke(points, durationMs, StrokeLayer.FOREGROUND, ColorRole.OUTLINE)
}

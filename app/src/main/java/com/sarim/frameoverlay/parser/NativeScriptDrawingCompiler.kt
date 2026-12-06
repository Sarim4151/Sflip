package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.SflipDiagnostics
import com.sarim.frameoverlay.model.AnimationDrawingJointPlan
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationTransform2D
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Compiles typed semantic blueprints into independent native drawing layers.
 * It never scans screenplay text or calls image-generation services.
 */
object NativeScriptDrawingCompiler {
    private const val MAX_SUBJECTS = 128
    private const val MAX_FRAMES = 10_000
    private const val MAX_STROKES_PER_FRAME = 512
    private const val MAX_FILLS_PER_FRAME = 512
    private const val MAX_TOTAL_POINTS = 1_000_000L
    private const val CURVE_STEPS = 4

    fun compile(plan: AnimationProductionPlan): AnimationProject {
        SflipDiagnostics.log("compiler", "started", mapOf("planId" to plan.id, "frames" to plan.totalFrames, "scenes" to plan.scenes.size, "subjects" to plan.subjects.size, "actions" to plan.actions.size))
        AnimationProductionPlanValidator.requireValid(plan)
        require(plan.subjects.isNotEmpty()) { "The semantic plan contains no drawable subjects." }
        require(plan.subjects.size <= MAX_SUBJECTS) {
            "The script contains more than $MAX_SUBJECTS independently editable subjects. Split the production into smaller projects."
        }
        require(plan.totalFrames in 1..MAX_FRAMES) {
            "The drawing compiler is limited to $MAX_FRAMES frames per project to protect phone memory. Split the script into smaller projects."
        }

        val orderedScenes = plan.scenes.sortedBy { it.startFrame }
        require(orderedScenes.first().startFrame == 0 && orderedScenes.last().endFrameExclusive == plan.totalFrames) {
            "Scenes must cover the complete timeline from frame 0 through the final frame."
        }
        orderedScenes.zipWithNext().forEach { (left, right) ->
            require(left.endFrameExclusive == right.startFrame) {
                "Scene '" + left.title + "' and scene '" + right.title + "' leave a gap or overlap in the timeline."
            }
        }

        val orderedSubjects = plan.subjects.sortedWith(
            compareBy<com.sarim.frameoverlay.model.AnimationSubjectPlan> { it.layerRole.ordinal }
                .thenBy { it.drawingOrder }
                .thenBy { it.id },
        )
        val layerBySubjectId = orderedSubjects.mapIndexed { index, subject -> subject.id to (index + 1) }.toMap()
        val layerNames = orderedSubjects.mapIndexed { index, subject ->
            (index + 1) to (subject.name + " • " + subject.layerRole.name.lowercase())
        }.toMap()
        val subjectsById = plan.subjects.associateBy { it.id }

        val frames = ArrayList<AnimationFrame>(plan.totalFrames)
        var totalDrawingPoints = 0L
        orderedScenes.forEachIndexed { sceneIndex, scene ->
            val sceneSubjectIds = if (scene.subjectIds.isNotEmpty()) {
                scene.subjectIds
            } else {
                plan.actions.filter { it.sceneId == scene.id }.map { it.subjectId }.distinct()
            }
            require(sceneSubjectIds.isNotEmpty()) { "Scene '" + scene.title + "' has no subjects to draw." }
            val sceneSubjects = sceneSubjectIds.map { id ->
                subjectsById[id] ?: error("Scene '" + scene.title + "' references missing subject '" + id + "'.")
            }.sortedBy { layerBySubjectId.getValue(it.id) }
            val sceneActions = plan.actions.filter { it.sceneId == scene.id }

            SflipDiagnostics.log("compiler", "scene_started", mapOf("sceneIndex" to sceneIndex, "sceneId" to scene.id, "title" to scene.title, "startFrame" to scene.startFrame, "endFrameExclusive" to scene.endFrameExclusive, "subjectCount" to sceneSubjects.size, "actionCount" to sceneActions.size))
            for (frameIndex in scene.startFrame until scene.endFrameExclusive) {
                val strokes = ArrayList<NormalizedStroke>()
                val fills = ArrayList<FillTarget>()
                sceneSubjects.forEach { subject ->
                    val blueprint = subject.drawingBlueprint
                        ?: error("Subject '" + subject.name + "' has no native drawing blueprint.")
                    // Hold the latest pose after an action's declared end instead of snapping to bind pose.
                    val activeActions = sceneActions.filter {
                        it.subjectId == subject.id && frameIndex >= it.startFrame
                    }
                    val pose = evaluatePose(activeActions, frameIndex)
                    val joints = blueprint.joints.associateBy { it.id }
                    val layerIndex = layerBySubjectId.getValue(subject.id)

                    blueprint.parts.sortedBy { it.depthOrder }.forEach { part ->
                        val stagePoints = part.points.map { point ->
                            toStagePoint(transformLocalPoint(point, part, joints, pose), blueprint)
                        }
                        val smoothed = smoothPath(stagePoints, part.closed)
                        if (smoothed.size >= 2) {
                            require(strokes.size < MAX_STROKES_PER_FRAME) {
                                "Frame " + frameIndex + " exceeds the $MAX_STROKES_PER_FRAME stroke limit. Simplify the drawing blueprint."
                            }
                            totalDrawingPoints += smoothed.size.toLong()
                            require(totalDrawingPoints <= MAX_TOTAL_POINTS) {
                                "The animation exceeds the $MAX_TOTAL_POINTS point budget. Reduce frame count or contour detail."
                            }
                            strokes += NormalizedStroke(
                                points = smoothed,
                                durationMs = 160L,
                                layer = StrokeLayer.FOREGROUND,
                                colorRole = part.strokeRole,
                                layerIndex = layerIndex,
                            )
                        }
                        if (part.fillRole != null && part.fillSeed != null) {
                            require(fills.size < MAX_FILLS_PER_FRAME) {
                                "Frame " + frameIndex + " exceeds the $MAX_FILLS_PER_FRAME fill limit. Simplify the drawing blueprint."
                            }
                            val localSeed = transformLocalPoint(part.fillSeed, part, joints, pose)
                            fills += FillTarget(
                                point = toStagePoint(localSeed, blueprint),
                                layer = StrokeLayer.FOREGROUND,
                                colorRole = part.fillRole,
                                layerIndex = layerIndex,
                            )
                        }
                    }
                }
                require(strokes.isNotEmpty()) { "Frame " + frameIndex + " has no drawing strokes; the animation was not imported." }
                require(strokes.size <= MAX_STROKES_PER_FRAME) {
                    "Frame " + frameIndex + " exceeds the " + MAX_STROKES_PER_FRAME + " stroke limit. Simplify the drawing blueprint."
                }
                frames += AnimationFrame(
                    sceneIndex = sceneIndex,
                    sceneTitle = scene.title,
                    foregroundStrokes = strokes,
                    foregroundFills = fills,
                )
                if ((frameIndex - scene.startFrame + 1) % 24 == 0 || frameIndex == scene.endFrameExclusive - 1) {
                    SflipDiagnostics.log("compiler", "frame_batch_compiled", mapOf("sceneIndex" to sceneIndex, "frameIndex" to frameIndex, "framesCompiled" to frames.size, "strokesInFrame" to strokes.size, "fillsInFrame" to fills.size, "totalPoints" to totalDrawingPoints))
                }
            }
        }

        val project = AnimationProject(
            name = plan.name,
            fps = plan.fps,
            frames = frames,
            layerNames = layerNames,
        )
        AnimationProjectQualityGate.requireValid(project)
        SflipDiagnostics.log("compiler", "succeeded", mapOf("frames" to project.frames.size, "layers" to project.layerNames.size, "strokes" to project.frames.sumOf { it.backgroundStrokes.size + it.foregroundStrokes.size }, "fills" to project.frames.sumOf { it.backgroundFills.size + it.foregroundFills.size }, "points" to totalDrawingPoints))
        return project
    }

    private fun evaluatePose(
        actions: List<com.sarim.frameoverlay.model.AnimationActionPlan>,
        frameIndex: Int,
    ): Map<String, AnimationTransform2D> {
        val result = linkedMapOf<String, AnimationTransform2D>()
        actions.sortedBy { it.startFrame }.forEach { action ->
            val keyPoses = action.keyPoses.sortedBy { it.frameIndex }
            if (keyPoses.isEmpty()) return@forEach
            val before = keyPoses.lastOrNull { it.frameIndex <= frameIndex } ?: keyPoses.first()
            val after = keyPoses.firstOrNull { it.frameIndex >= frameIndex } ?: keyPoses.last()
            val span = after.frameIndex - before.frameIndex
            val t = if (span <= 0) 0f else ((frameIndex - before.frameIndex).toFloat() / span).coerceIn(0f, 1f)
            (before.jointTransforms.keys + after.jointTransforms.keys).distinct().forEach { jointId ->
                val a = before.jointTransforms[jointId] ?: IDENTITY
                val b = after.jointTransforms[jointId] ?: IDENTITY
                result[jointId] = interpolate(a, b, t)
            }
        }
        return result
    }

    private fun interpolate(a: AnimationTransform2D, b: AnimationTransform2D, t: Float): AnimationTransform2D {
        val rotationDelta = ((b.rotationDegrees - a.rotationDegrees + 540f) % 360f) - 180f
        return AnimationTransform2D(
            x = lerp(a.x, b.x, t),
            y = lerp(a.y, b.y, t),
            rotationDegrees = a.rotationDegrees + rotationDelta * t,
            scaleX = lerp(a.scaleX, b.scaleX, t),
            scaleY = lerp(a.scaleY, b.scaleY, t),
        )
    }

    private fun transformLocalPoint(
        point: AnimationDrawingPoint,
        part: AnimationDrawingPartPlan,
        joints: Map<String, AnimationDrawingJointPlan>,
        pose: Map<String, AnimationTransform2D>,
    ): AnimationDrawingPoint {
        var x = point.x
        var y = point.y
        val chain = mutableListOf<AnimationDrawingJointPlan>()
        var jointId = part.jointId
        while (jointId != null) {
            val joint = joints[jointId] ?: break
            chain += joint
            jointId = joint.parentId
        }
        chain.asReversed().forEach { joint ->
            val transform = pose[joint.id] ?: IDENTITY
            val dx = (x - joint.bindX) * transform.scaleX
            val dy = (y - joint.bindY) * transform.scaleY
            val angle = transform.rotationDegrees * (PI.toFloat() / 180f)
            val rx = dx * cos(angle) - dy * sin(angle)
            val ry = dx * sin(angle) + dy * cos(angle)
            x = joint.bindX + rx + transform.x
            y = joint.bindY + ry + transform.y
        }
        return AnimationDrawingPoint(x, y)
    }

    private fun toStagePoint(point: AnimationDrawingPoint, blueprint: AnimationDrawingBlueprint): PointF =
        PointF(
            (blueprint.anchorX + (point.x - 0.5f) * blueprint.scaleX).coerceIn(0f, 1f),
            (blueprint.anchorY + (point.y - 0.5f) * blueprint.scaleY).coerceIn(0f, 1f),
        )

    /** Catmull-Rom sampling keeps model-authored contours organic instead of polygonal. */
    private fun smoothPath(input: List<PointF>, closed: Boolean): List<PointF> {
        if (input.size < 3) return if (closed) input + input.first() else input
        val points = if (closed && samePoint(input.first(), input.last())) input.dropLast(1) else input
        if (points.size < 3) return if (closed) points + points.first() else points
        // Primitive triangles and rectangles are intentional straight-edged constructions.
        // Smooth organic contours (for example circles) only when they have more than four vertices.
        if (closed && points.size <= 4) return points + points.first()
        val output = ArrayList<PointF>(points.size * CURVE_STEPS + 1)
        if (closed) {
            for (index in points.indices) {
                val p0 = points[(index - 1 + points.size) % points.size]
                val p1 = points[index]
                val p2 = points[(index + 1) % points.size]
                val p3 = points[(index + 2) % points.size]
                for (step in 0 until CURVE_STEPS) output += catmullRom(p0, p1, p2, p3, step / CURVE_STEPS.toFloat())
            }
            output += output.first()
        } else {
            output += points.first()
            for (index in 0 until points.lastIndex) {
                val p0 = points[(index - 1).coerceAtLeast(0)]
                val p1 = points[index]
                val p2 = points[index + 1]
                val p3 = points[(index + 2).coerceAtMost(points.lastIndex)]
                for (step in 1..CURVE_STEPS) output += catmullRom(p0, p1, p2, p3, step / CURVE_STEPS.toFloat())
            }
        }
        return output.map { PointF(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
    }

    private fun catmullRom(p0: PointF, p1: PointF, p2: PointF, p3: PointF, t: Float): PointF {
        val t2 = t * t
        val t3 = t2 * t
        fun coordinate(a: Float, b: Float, c: Float, d: Float): Float =
            0.5f * (2f * b + (-a + c) * t + (2f * a - 5f * b + 4f * c - d) * t2 + (-a + 3f * b - 3f * c + d) * t3)
        return PointF(
            coordinate(p0.x, p1.x, p2.x, p3.x),
            coordinate(p0.y, p1.y, p2.y, p3.y),
        )
    }

    private fun samePoint(a: PointF, b: PointF): Boolean =
        kotlin.math.abs(a.x - b.x) < 0.0001f && kotlin.math.abs(a.y - b.y) < 0.0001f

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private val IDENTITY = AnimationTransform2D(0f, 0f)
}

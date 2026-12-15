package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationCameraKeyframePlan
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
import kotlin.math.abs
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

    fun compile(
        plan: AnimationProductionPlan,
        animateOnTwos: Boolean = false,
        includeContactShadows: Boolean = false,
    ): AnimationProject {
        SflipDiagnostics.log(
            "compiler",
            "started",
            mapOf(
                "planId" to plan.id,
                "frames" to plan.totalFrames,
                "scenes" to plan.scenes.size,
                "subjects" to plan.subjects.size,
                "actions" to plan.actions.size,
                "animateOnTwos" to animateOnTwos,
                "includeContactShadows" to includeContactShadows,
            ),
        )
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
        val bgCount = orderedSubjects.count { it.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.BACKGROUND }
        val hasShadowLayer = includeContactShadows &&
            orderedSubjects.any { it.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.SUBJECT } &&
            orderedSubjects.size < MAX_SUBJECTS
        val shadowLayerIndex = if (hasShadowLayer) bgCount + 1 else null
        val layerBySubjectId = LinkedHashMap<String, Int>(orderedSubjects.size)
        val layerNames = LinkedHashMap<Int, String>(orderedSubjects.size + if (hasShadowLayer) 1 else 0)
        orderedSubjects.forEachIndexed { index, subject ->
            val layerIdx = if (hasShadowLayer && index >= bgCount) index + 2 else index + 1
            layerBySubjectId[subject.id] = layerIdx
            layerNames[layerIdx] = subject.name + " • " + subject.layerRole.name.lowercase()
        }
        if (shadowLayerIndex != null) {
            layerNames[shadowLayerIndex] = "Contact Shadows • ground"
        }
        val subjectsById = plan.subjects.associateBy { it.id }
        val sortedPartsBySubjectId = plan.subjects.associate { subject ->
            subject.id to (subject.drawingBlueprint?.parts?.sortedBy { it.depthOrder } ?: emptyList())
        }
        val jointsBySubjectId = plan.subjects.associate { subject ->
            subject.id to (subject.drawingBlueprint?.joints?.associateBy { it.id } ?: emptyMap())
        }
        val stageWidthPx = plan.stage.widthPx.toFloat()
        val stageHeightPx = plan.stage.heightPx.toFloat()

        val frames = ArrayList<AnimationFrame>(plan.totalFrames)
        val faceNotes = HashMap<Int, String>()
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
            val sceneShots = plan.shots.filter { it.sceneId == scene.id }
            val sceneSpan = (scene.endFrameExclusive - scene.startFrame - 1).coerceAtLeast(1)
            val sceneGroundY: Float? = sceneSubjects
                .firstOrNull { it.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.BACKGROUND }
                ?.drawingBlueprint?.parts?.firstOrNull { it.id == "ground" }
                ?.points?.minOfOrNull { it.y }

            SflipDiagnostics.log("compiler", "scene_started", mapOf("sceneIndex" to sceneIndex, "sceneId" to scene.id, "title" to scene.title, "startFrame" to scene.startFrame, "endFrameExclusive" to scene.endFrameExclusive, "subjectCount" to sceneSubjects.size, "actionCount" to sceneActions.size))
            for (frameIndex in scene.startFrame until scene.endFrameExclusive) {
                val activeShot = sceneShots.firstOrNull { frameIndex in it.startFrame until it.endFrameExclusive }
                val cameraKind = CameraIntentKind.parseOrNull(activeShot?.cameraIntent) ?: CameraIntentKind.FIXED
                val shotStart = activeShot?.startFrame ?: scene.startFrame
                val shotSpan = ((activeShot?.endFrameExclusive ?: scene.endFrameExclusive) - shotStart - 1).coerceAtLeast(1)
                val shotProgress = ((frameIndex - shotStart).toFloat() / shotSpan.toFloat()).coerceIn(0f, 1f)
                val sceneProgress = ((frameIndex - scene.startFrame).toFloat() / sceneSpan.toFloat()).coerceIn(0f, 1f)
                val strokes = ArrayList<NormalizedStroke>()
                val fills = ArrayList<FillTarget>()
                sceneSubjects.forEach { subject ->
                    val blueprint = subject.drawingBlueprint
                        ?: error("Subject '" + subject.name + "' has no native drawing blueprint.")
                    // Optional classic 2D "animate on 2s": hold odd frames on the preceding even drawing
                    // (always keeping the exact final frame of the scene accurate for resting holds).
                    val effectiveFrameIndex = if (animateOnTwos &&
                        subject.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.SUBJECT &&
                        frameIndex < scene.endFrameExclusive - 1 &&
                        (frameIndex - scene.startFrame) % 2 == 1
                    ) {
                        frameIndex - 1
                    } else {
                        frameIndex
                    }
                    // Hold the latest pose after an action's declared end instead of snapping to bind pose.
                    val activeActions = sceneActions.filter {
                        it.subjectId == subject.id && effectiveFrameIndex >= it.startFrame
                    }
                    val pose = evaluatePose(activeActions, effectiveFrameIndex)
                    faceNote(subject, pose)?.let { note -> faceNotes.merge(frameIndex, note) { a, b -> "$a; $b" } }
                    val joints = jointsBySubjectId.getValue(subject.id)
                    val sortedParts = sortedPartsBySubjectId.getValue(subject.id)
                    val layerIndex = layerBySubjectId.getValue(subject.id)
                    val pxPerLocalX = (blueprint.scaleX * stageWidthPx).coerceAtLeast(1f)
                    val pxPerLocalY = (blueprint.scaleY * stageHeightPx).coerceAtLeast(1f)

                    val morphTarget = subject.continuityLocks
                        .firstOrNull { it.startsWith("morph:") }
                        ?.removePrefix("morph:")
                        ?.let { runCatching { AnimationSceneCardShape.valueOf(it) }.getOrNull() }
                    val parallaxWeight = when (subject.layerRole) {
                        com.sarim.frameoverlay.model.AnimationDrawingLayerRole.BACKGROUND ->
                            // "in", not startsWith: multi-scene stories rename backdrops "s2_scene_bg_1"; they must not ride the camera either.
                            if ("scene_bg_" in subject.id) 0f else 0.35f
                        com.sarim.frameoverlay.model.AnimationDrawingLayerRole.SUBJECT -> 1.0f
                        com.sarim.frameoverlay.model.AnimationDrawingLayerRole.FOREGROUND -> 1.15f
                        com.sarim.frameoverlay.model.AnimationDrawingLayerRole.EFFECT -> 0.85f
                    }
                    sortedParts.forEach { part ->
                        val contourId = "${subject.id}:${part.id}"
                        val localSourcePoints = if (morphTarget != null && part.closed && part.depthOrder == 0) {
                            val targetContour = SubjectConstructorRegistry.canonicalMorphContour(morphTarget, samples = 24)
                            SubjectConstructorRegistry.morphContours(part.points, targetContour, sceneProgress, samples = 24)
                        } else {
                            part.points
                        }
                        val stagePoints = localSourcePoints.map { point ->
                            val rawStage = toStagePoint(transformLocalPoint(point, part, joints, pose, pxPerLocalX, pxPerLocalY), blueprint)
                            applyCameraFraming(rawStage, cameraKind, shotProgress, parallaxWeight, activeShot?.cameraKeyframes.orEmpty())
                        }
                        val effectiveSmooth = if (morphTarget != null && part.closed && part.depthOrder == 0) false else part.smooth
                        val smoothedClean = smoothPath(stagePoints, part.closed, effectiveSmooth)
                        val smoothed = if (subject.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.SUBJECT) handDrawn(smoothedClean, contourId) else smoothedClean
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
                                contourId = contourId,
                            )
                        }
                        if (part.fillRole != null && part.fillSeed != null) {
                            require(fills.size < MAX_FILLS_PER_FRAME) {
                                "Frame " + frameIndex + " exceeds the $MAX_FILLS_PER_FRAME fill limit. Simplify the drawing blueprint."
                            }
                            val localSeed = transformLocalPoint(part.fillSeed, part, joints, pose, pxPerLocalX, pxPerLocalY)
                            val rawSeed = toStagePoint(localSeed, blueprint)
                            fills += FillTarget(
                                point = applyCameraFraming(rawSeed, cameraKind, shotProgress, parallaxWeight, activeShot?.cameraKeyframes.orEmpty()),
                                layer = StrokeLayer.FOREGROUND,
                                colorRole = part.fillRole,
                                layerIndex = layerIndex,
                                targetContourId = contourId,
                            )
                        }
                    }

                    // Project a grounded contact shadow beneath each SUBJECT when enabled and a floor exists.
                    if (shadowLayerIndex != null &&
                        sceneGroundY != null &&
                        subject.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.SUBJECT
                    ) {
                        val subjectPts = strokes.filter { it.layerIndex == layerIndex }.flatMap { it.points }
                        if (subjectPts.isNotEmpty() && strokes.size < MAX_STROKES_PER_FRAME && fills.size < MAX_FILLS_PER_FRAME) {
                            val minX = subjectPts.minOf { it.x }
                            val maxX = subjectPts.maxOf { it.x }
                            val maxY = subjectPts.maxOf { it.y }
                            val cx = (minX + maxX) * 0.5f
                            val elevation = (sceneGroundY - maxY).coerceAtLeast(0f)
                            val heightScale = (1f - elevation * 1.45f).coerceIn(0.35f, 1.0f)
                            val rx = ((maxX - minX) * 0.44f * heightScale).coerceIn(0.015f, 0.22f)
                            val ry = (rx * 0.16f).coerceIn(0.005f, 0.022f)
                            val sy = (sceneGroundY + ry * 0.45f).coerceIn(0.02f, 0.98f)
                            val shadowPts = (0..12).map { step ->
                                val ang = 2f * PI.toFloat() * step / 12f
                                PointF(
                                    (cx + rx * cos(ang)).coerceIn(0f, 1f),
                                    (sy + ry * sin(ang)).coerceIn(0f, 1f),
                                )
                            }
                            val shadowId = "shadow:${subject.id}"
                            totalDrawingPoints += shadowPts.size.toLong()
                            strokes += NormalizedStroke(
                                points = shadowPts,
                                durationMs = 160L,
                                layer = StrokeLayer.FOREGROUND,
                                colorRole = com.sarim.frameoverlay.model.ColorRole.SHADOW,
                                layerIndex = shadowLayerIndex,
                                contourId = shadowId,
                            )
                            fills += FillTarget(
                                point = PointF(cx.coerceIn(0f, 1f), sy),
                                layer = StrokeLayer.FOREGROUND,
                                colorRole = com.sarim.frameoverlay.model.ColorRole.SHADOW,
                                layerIndex = shadowLayerIndex,
                                targetContourId = shadowId,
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
            fades = fadeFrames(orderedScenes),
            faceNotes = faceNotes,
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
        // Direct signed interpolation preserves multi-turn spins and rolling rotations (e.g. 0 -> 360/720 deg).
        return AnimationTransform2D(
            x = lerp(a.x, b.x, t),
            y = lerp(a.y, b.y, t),
            rotationDegrees = lerp(a.rotationDegrees, b.rotationDegrees, t),
            scaleX = lerp(a.scaleX, b.scaleX, t),
            scaleY = lerp(a.scaleY, b.scaleY, t),
        )
    }

    internal fun transformLocalPoint(
        point: AnimationDrawingPoint,
        part: AnimationDrawingPartPlan,
        joints: Map<String, AnimationDrawingJointPlan>,
        pose: Map<String, AnimationTransform2D>,
        pxPerLocalX: Float,
        pxPerLocalY: Float,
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
        // Forward kinematics: apply the deepest joint first, then each parent, then the root.
        // Every rotation pivots on its bind point in the *bind-space* frame, so a child limb rides
        // along with its parent and the root's translation moves the whole rig rigidly.
        // (Root-first ordering pivoted children around unmoved bind points, tearing limbs off
        // travelling bodies.)
        chain.forEach { joint ->
            val transform = pose[joint.id] ?: IDENTITY
            val dx = (x - joint.bindX) * transform.scaleX
            val dy = (y - joint.bindY) * transform.scaleY
            val rx: Float
            val ry: Float
            if (kotlin.math.abs(transform.rotationDegrees) < 0.0001f) {
                rx = dx
                ry = dy
            } else {
                // Rotate in pixel-isotropic coordinates so non-square shapes do not shear when spinning.
                val angle = transform.rotationDegrees * (PI.toFloat() / 180f)
                val cosA = cos(angle)
                val sinA = sin(angle)
                val px = dx * pxPerLocalX
                val py = dy * pxPerLocalY
                rx = (px * cosA - py * sinA) / pxPerLocalX
                ry = (px * sinA + py * cosA) / pxPerLocalY
            }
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

    /**
     * Applies subtle depth-weighted 2D camera framing (pan, zoom, wide shot, close-up).
     * Strictly a zero-op for [CameraIntentKind.FIXED] or unparallaxed base backdrops.
     */
    private fun applyCameraFraming(
        point: PointF,
        cameraKind: CameraIntentKind,
        progress: Float,
        parallaxWeight: Float,
        cameraKeyframes: List<AnimationCameraKeyframePlan>,
    ): PointF {
        if (parallaxWeight <= 0f || (cameraKind == CameraIntentKind.FIXED && cameraKeyframes.isEmpty())) return point
        val t = progress.coerceIn(0f, 1f)
        val (panX, panY, zoom) = if (cameraKeyframes.isNotEmpty()) {
            val rightIndex = cameraKeyframes.indexOfFirst { it.progress >= t }.let { if (it < 0) cameraKeyframes.lastIndex else it }
            val right = cameraKeyframes[rightIndex]
            val left = cameraKeyframes[(rightIndex - 1).coerceAtLeast(0)]
            val span = (right.progress - left.progress).coerceAtLeast(0.0001f)
            val localT = ((t - left.progress) / span).coerceIn(0f, 1f)
            Triple(lerp(left.panX, right.panX, localT), lerp(left.panY, right.panY, localT), lerp(left.zoom, right.zoom, localT))
        } else {
            when (cameraKind) {
                CameraIntentKind.FIXED -> Triple(0f, 0f, 1f)
                CameraIntentKind.PAN_RIGHT -> Triple(-0.12f * t, 0f, 1f)
                CameraIntentKind.PAN_LEFT -> Triple(0.12f * t, 0f, 1f)
                CameraIntentKind.ZOOM_IN -> Triple(0f, 0f, 1f + 0.24f * t)
                CameraIntentKind.ZOOM_OUT -> Triple(0f, 0f, 1.20f - 0.28f * t)
                CameraIntentKind.WIDE_SHOT -> Triple(0f, 0f, 0.84f)
                CameraIntentKind.CLOSE_UP -> Triple(0f, 0f, 1.22f)
                CameraIntentKind.FOLLOW -> Triple(-0.08f * t, 0f, 1f)
                // Quick small jitter: about 25 sideways and 18 up-down wobbles over the shot.
                CameraIntentKind.SHAKE -> Triple(0.012f * sin(t * 157f), 0.010f * cos(t * 113f), 1.03f)
                // Never below 1 (no edges past the picture); still after the first quarter, so later frames stay held.
                CameraIntentKind.OPENING -> Triple(0f, 0f, 1f + OPENING_ZOOM * (1f - MotionEasing.EASE_IN_OUT.evaluate((t / 0.25f).coerceAtMost(1f))))
            }
        }
        val effectiveZoom = 1f + (zoom - 1f) * parallaxWeight
        val nx = (0.5f + (point.x - 0.5f) * effectiveZoom + panX * parallaxWeight).coerceIn(0f, 1f)
        val ny = (0.5f + (point.y - 0.5f) * effectiveZoom + panY * parallaxWeight).coerceIn(0f, 1f)
        return PointF(nx, ny)
    }

    /**
     * Catmull-Rom sampling keeps organic contours smooth while preserving sharp corners on
     * straight-edged primitives and polygons ([smoothOverride] == false or legacy <=4-vertex closed parts).
     */
    private const val FADE_FRAMES = 8
    private const val OPENING_ZOOM = 0.10f

    /** What one being's face does in this pose, for the painter: mouth (talking or shut), eyes (open or blinking), feeling. */
    internal fun faceNote(subject: com.sarim.frameoverlay.model.AnimationSubjectPlan, pose: Map<String, AnimationTransform2D>): String? {
        val joints = subject.drawingBlueprint?.joints?.map { it.id }.orEmpty()
        if ("eyes" !in joints) return null
        val feeling = subject.continuityLocks.firstOrNull { it.startsWith("expression:") }?.removePrefix("expression:")
        val parts = buildList {
            if ("jaw" in joints) add(if (abs(pose["jaw"]?.rotationDegrees ?: 0f) > 8f) "talking, mouth open" else "mouth closed")
            add(if ((pose["eyes"]?.scaleY ?: 1f) < 0.5f) "eyes closed, blinking" else "eyes open")
            feeling?.let { add(FEELING_LOOK[it] ?: "$it face") }
        }
        return "${subject.name}: ${parts.joinToString(", ")}"
    }

    private val FEELING_LOOK = mapOf(
        "sad" to "sad face, brows raised in the middle, downturned mouth",
        "angry" to "angry face, brows pulled down, frowning",
        "scared" to "scared face, wide eyes, small open mouth",
        "happy" to "happy face, big smile",
        "surprised" to "surprised face, wide eyes, round open mouth",
    )

    /** Scenes marked "fade": the last frames go to black, the next scene's first frames come back. */
    internal fun fadeFrames(scenes: List<com.sarim.frameoverlay.model.AnimationScenePlan>): Map<Int, Float> {
        val out = HashMap<Int, Float>()
        scenes.forEachIndexed { i, s ->
            if (s.transitionOut != "fade" || i + 1 >= scenes.size) return@forEachIndexed
            val n = minOf(FADE_FRAMES, (s.endFrameExclusive - s.startFrame) / 2, (scenes[i + 1].endFrameExclusive - scenes[i + 1].startFrame) / 2)
            for (k in 0 until n) {
                out[s.endFrameExclusive - n + k] = (k + 1f) / n
                out[scenes[i + 1].startFrame + k] = 1f - (k + 1f) / (n + 1f)
            }
        }
        return out
    }

    /**
     * Hand-drawn feel: long outlines get a slow, small waver so no edge is a perfect curve or ruler line.
     * The waver depends only on the part's name (not the frame), so a held cel stays identical.
     */
    private fun handDrawn(points: List<PointF>, key: String): List<PointF> {
        if (points.size < 10) return points
        val minX = points.minOf { it.x }; val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }; val maxY = points.maxOf { it.y }
        val amp = minOf(0.0014f, 0.018f * maxOf(maxX - minX, maxY - minY))
        val h = key.hashCode()
        val p1 = (h and 0xff) / 40f
        val p2 = ((h shr 8) and 0xff) / 40f
        val closed = samePoint(points.first(), points.last())
        val n = if (closed) points.size - 1 else points.size
        val out = points.mapIndexed { i, pt ->
            val k = if (closed) i % n else i
            val w1 = sin(k * 0.22f + p1) + 0.4f * sin(k * 0.6f + p2)
            val w2 = cos(k * 0.19f + p2) + 0.4f * cos(k * 0.5f + p1)
            PointF((pt.x + amp * w1).coerceIn(0f, 1f), (pt.y + amp * w2).coerceIn(0f, 1f))
        }.toMutableList()
        if (closed) out[out.lastIndex] = out.first()
        return out
    }

    private fun smoothPath(input: List<PointF>, closed: Boolean, smoothOverride: Boolean? = null): List<PointF> {
        if (input.size < 3) return if (closed && input.isNotEmpty()) input + input.first() else input
        val points = if (closed && samePoint(input.first(), input.last())) input.dropLast(1) else input
        if (points.size < 3) return if (closed && points.isNotEmpty()) points + points.first() else points
        if (smoothOverride == false) return if (closed) points + points.first() else points
        // Legacy heuristic when smoothOverride is null: keep triangles and rectangles sharp-cornered.
        if (smoothOverride == null && closed && points.size <= 4) return points + points.first()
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

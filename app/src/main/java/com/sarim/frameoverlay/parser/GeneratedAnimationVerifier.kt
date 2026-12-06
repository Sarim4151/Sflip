package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Single named check entry emitted by [GeneratedAnimationVerifier]. */
data class VerificationCheckResult(
    val name: String,
    val passed: Boolean,
    val details: String,
    val severity: String = if (passed) "OK" else "ERROR",
)

/** Summary metrics calculated from the compiled [AnimationProject] before studio import. */
data class CompiledAnimationMetrics(
    val totalFrames: Int,
    val fps: Int,
    val layerCount: Int,
    val totalStrokes: Int,
    val totalFills: Int,
    val totalPoints: Int,
    val subjectDisplacements: Map<String, Float>,
    val distinctFrameCountsByLayer: Map<Int, Int>,
)

/** Complete pre-import quality control report returned by [GeneratedAnimationVerifier.verify]. */
data class AnimationVerificationReport(
    val passed: Boolean,
    val checks: List<VerificationCheckResult>,
    val warnings: List<String>,
    val failures: List<String>,
    val metrics: CompiledAnimationMetrics,
)

/**
 * Automatic quality control stage executed between [NativeScriptDrawingCompiler.compile]
 * and [KinetiFrameProjectImporter.importProject].
 *
 * Inspects actual compiled frame geometry, fill colors, layer ordering, displacement,
 * distinct intermediate frames, trailing holds and clipping instead of trusting metadata alone.
 */
object GeneratedAnimationVerifier {
    fun verify(
        plan: AnimationProductionPlan,
        project: AnimationProject,
    ): AnimationVerificationReport {
        val checks = mutableListOf<VerificationCheckResult>()
        val warnings = mutableListOf<String>()
        val failures = mutableListOf<String>()

        fun record(name: String, ok: Boolean, details: String, warnOnly: Boolean = false) {
            val sev = when {
                ok -> "OK"
                warnOnly -> "WARNING"
                else -> "ERROR"
            }
            checks += VerificationCheckResult(name, ok, details, sev)
            if (!ok) {
                if (warnOnly) warnings += "$name: $details" else failures += "$name: $details"
            }
        }

        // 1. Frame count & FPS match plan contract.
        record(
            "frame_count_and_fps",
            project.frames.size == plan.totalFrames && project.fps == plan.fps && project.frames.isNotEmpty(),
            "Compiled ${project.frames.size} frames at ${project.fps} FPS (planned ${plan.totalFrames} @ ${plan.fps} FPS).",
        )

        // 2. Non-blank frames across entire timeline.
        val blankFrames = project.frames.indices.filter { idx ->
            val f = project.frames[idx]
            f.backgroundStrokes.isEmpty() && f.foregroundStrokes.isEmpty()
        }
        record(
            "no_blank_frames",
            blankFrames.isEmpty(),
            if (blankFrames.isEmpty()) "All ${project.frames.size} frames contain drawable strokes."
            else "Blank frames detected at indices: ${blankFrames.take(8)}.",
        )

        // 3. Separate editable layer per subject in plan.
        val orderedSubjects = plan.subjects.sortedWith(
            compareBy<com.sarim.frameoverlay.model.AnimationSubjectPlan> { it.layerRole.ordinal }
                .thenBy { it.drawingOrder }
                .thenBy { it.id },
        )
        val layerBySubjectId = orderedSubjects.mapIndexed { idx, s -> s.id to (idx + 1) }.toMap()
        val missingSubjectLayers = plan.subjects.filter { s ->
            val layer = layerBySubjectId[s.id]
            layer == null || layer !in project.layerNames
        }
        record(
            "all_subjects_layered",
            missingSubjectLayers.isEmpty(),
            if (missingSubjectLayers.isEmpty()) "All ${plan.subjects.size} subject(s) mapped to named editable layers."
            else "Missing layers for: ${missingSubjectLayers.joinToString { it.id }}.",
        )

        // 4. Background sky / ground visual separation (no accidental same-color full-canvas fill).
        val bgSubjects = plan.subjects.filter { it.layerRole == AnimationDrawingLayerRole.BACKGROUND }
        var bgSameColorIssue: String? = null
        bgSubjects.forEach { bg ->
            val parts = bg.drawingBlueprint?.parts.orEmpty()
            val sky = parts.firstOrNull { it.id == "sky" }
            val ground = parts.firstOrNull { it.id == "ground" }
            if (sky?.fillRole != null && ground?.fillRole != null && sky.fillRole == ground.fillRole) {
                bgSameColorIssue = "Background '${bg.id}' has identical sky and ground fill (${sky.fillRole})."
            }
        }
        record(
            "background_floor_separation",
            bgSameColorIssue == null,
            bgSameColorIssue ?: "Sky and ground fills are distinct wherever both are present.",
        )

        // 5. Coordinate bounds & clipping check.
        var outOfBoundsCount = 0
        var totalStrokes = 0
        var totalFills = 0
        var totalPoints = 0
        project.frames.forEach { f ->
            val allStrokes = f.backgroundStrokes + f.foregroundStrokes
            val allFills = f.backgroundFills + f.foregroundFills
            totalStrokes += allStrokes.size
            totalFills += allFills.size
            allStrokes.forEach { s ->
                totalPoints += s.points.size
                s.points.forEach { pt ->
                    if (!pt.x.isFinite() || !pt.y.isFinite() || pt.x !in 0f..1f || pt.y !in 0f..1f) {
                        outOfBoundsCount++
                    }
                }
            }
        }
        record(
            "normalized_bounds",
            outOfBoundsCount == 0,
            if (outOfBoundsCount == 0) "All $totalPoints compiled points are finite within [0, 1]."
            else "$outOfBoundsCount points fell outside [0, 1] or were non-finite.",
        )

        // 6. Distinct frames per layer + actual motion vs static intent verification.
        val distinctByLayer = LinkedHashMap<Int, Int>()
        val displacements = LinkedHashMap<String, Float>()
        orderedSubjects.forEach { subject ->
            val layerIdx = layerBySubjectId.getValue(subject.id)
            val signatures = HashSet<String>()
            var firstCx: Float? = null
            var lastCx: Float? = null
            var firstCy: Float? = null
            var lastCy: Float? = null
            var maxTravel = 0f
            val centersByFrame = arrayOfNulls<Pair<Float, Float>>(project.frames.size)

            project.frames.forEachIndexed { frameIndex, frame ->
                val layerStrokes = (frame.backgroundStrokes + frame.foregroundStrokes)
                    .filter { it.layerIndex == layerIdx }
                if (layerStrokes.isEmpty()) return@forEachIndexed
                val sig = layerStrokes.joinToString("|") { s ->
                    s.points.joinToString(",") { "${(it.x * 10_000f).toInt()}:${(it.y * 10_000f).toInt()}" }
                }
                signatures += sig
                val pts = layerStrokes.flatMap { it.points }
                if (pts.isNotEmpty()) {
                    val cx = (pts.minOf { it.x } + pts.maxOf { it.x }) * 0.5f
                    val cy = (pts.minOf { it.y } + pts.maxOf { it.y }) * 0.5f
                    centersByFrame[frameIndex] = cx to cy
                    val startX = firstCx
                    val startY = firstCy
                    if (startX == null || startY == null) {
                        firstCx = cx
                        firstCy = cy
                    } else {
                        val d = kotlin.math.hypot((cx - startX).toDouble(), (cy - startY).toDouble()).toFloat()
                        if (d > maxTravel) maxTravel = d
                    }
                    lastCx = cx
                    lastCy = cy
                }
            }
            distinctByLayer[layerIdx] = signatures.size
            displacements[subject.id] = maxTravel

            if (subject.layerRole == AnimationDrawingLayerRole.SUBJECT) {
                val subjectActions = plan.actions.filter { it.subjectId == subject.id }
                val bounceActions = subjectActions.filter { act ->
                    Regex("""\b(bounce|rebound)\b""", RegexOption.IGNORE_CASE)
                        .containsMatchIn("${act.actionName} ${act.motionIntent}")
                }
                if (bounceActions.isNotEmpty() && centersByFrame.count { it != null } >= 6) {
                    val centers = centersByFrame.mapIndexedNotNull { index, center ->
                        center?.let { index to it }
                    }
                    val xValues = centers.map { it.second.first }
                    val yValues = centers.map { it.second.second }
                    val horizontalSpan = (xValues.maxOrNull() ?: 0f) - (xValues.minOrNull() ?: 0f)
                    val stableHorizontalAxis = horizontalSpan <= 0.02f
                    fun localMinimum(index: Int): Boolean =
                        yValues[index] <= yValues[index - 1] + 0.002f &&
                            yValues[index] <= yValues[index + 1] + 0.002f
                    fun localMaximum(index: Int): Boolean =
                        yValues[index] >= yValues[index - 1] - 0.002f &&
                            yValues[index] >= yValues[index + 1] - 0.002f
                    val hasDropThenRebound = (1 until yValues.lastIndex - 1).any { impact ->
                        localMaximum(impact) && (impact + 1 until yValues.lastIndex).any { apex ->
                            localMinimum(apex) && (apex + 1 until yValues.size).any { landing ->
                                yValues[landing] >= yValues[apex] + 0.03f
                            }
                        }
                    }
                    val hasGroundedRebound = (1 until yValues.lastIndex).any { apex ->
                        localMinimum(apex) && (apex + 1 until yValues.size).any { landing ->
                            yValues[landing] >= yValues[apex] + 0.03f
                        }
                    }
                    val finalHold = project.frames.size >= 2 &&
                        isLayerHeld(project, layerIdx, project.frames.lastIndex - 1, project.frames.lastIndex)
                    record(
                        "bounce_horizontal_stability_${subject.id}",
                        stableHorizontalAxis,
                        "Bounce subject '${subject.id}' horizontal center span=${"%.3f".format(horizontalSpan)}; expected <= 0.020 unless the script explicitly requests horizontal travel.",
                    )
                    record(
                        "bounce_vertical_arc_${subject.id}",
                        (hasDropThenRebound || hasGroundedRebound) && finalHold,
                        "Bounce subject '${subject.id}' must rise/fall vertically and finish on a held resting pose (dropArc=$hasDropThenRebound, groundedArc=$hasGroundedRebound, finalHold=$finalHold).",
                    )
                }
                val expectsTravel = subjectActions.any { act ->
                    val label = "${act.actionName} ${act.motionIntent}".lowercase()
                    val isTravel = Regex("""\b(slide|move|walk|run|drive|roll|fly|swim|fall|bounce|jump)\b""").containsMatchIn(label)
                    val isHold = Regex("""^\s*(hold|stop|stop_and_hold|rest|idle|watch|still)\s*$""").matches(act.actionName.lowercase())
                    val keysMove = if (act.keyPoses.size >= 2) {
                        val xs = act.keyPoses.mapNotNull { it.jointTransforms["root"]?.x }
                        val ys = act.keyPoses.mapNotNull { it.jointTransforms["root"]?.y }
                        ((xs.maxOrNull() ?: 0f) - (xs.minOrNull() ?: 0f)) > 0.02f ||
                            ((ys.maxOrNull() ?: 0f) - (ys.minOrNull() ?: 0f)) > 0.02f
                    } else {
                        false
                    }
                    (isTravel && !isHold) || keysMove
                }
                if (expectsTravel && project.frames.size >= 4) {
                    val moved = maxTravel > 0.02f || signatures.size > 2
                    record(
                        "motion_active_${subject.id}",
                        moved,
                        "Subject '${subject.id}' max displacement=${"%.3f".format(maxTravel)}, distinct cels=${signatures.size}.",
                    )
                }

                // Check rectangular aspect ratio when explicitly tagged rectangular and not square.
                val identityText = "${subject.name} ${subject.visualIdentity}".lowercase()
                if (subject.kind == "rectangle" &&
                    Regex("""\brectangular\b""").containsMatchIn(identityText) &&
                    !Regex("""\b(square|cube)\b""").containsMatchIn(identityText)
                ) {
                    val bp = subject.drawingBlueprint
                    if (bp != null) {
                        val wPx = bp.scaleX * plan.stage.widthPx
                        val hPx = bp.scaleY * plan.stage.heightPx
                        val ratio = max(wPx, hPx) / min(wPx, hPx).coerceAtLeast(1f)
                        record(
                            "rectangle_proportion_${subject.id}",
                            ratio >= 1.15f,
                            "Subject '${subject.id}' rendered pixel aspect ratio=${"%.2f".format(ratio)}:1 (${wPx.toInt()}x${hPx.toInt()}px).",
                            warnOnly = false,
                        )
                    }
                }

                // Check color sanity (non-empty fill for closed subjects).
                val hasClosedFill = subject.drawingBlueprint?.parts?.any { it.closed && it.fillRole != null } == true
                if (hasClosedFill) {
                    val fillsPresent = project.frames.any { f ->
                        (f.backgroundFills + f.foregroundFills).any { it.layerIndex == layerIdx }
                    }
                    record(
                        "subject_fill_present_${subject.id}",
                        fillsPresent,
                        if (fillsPresent) "Subject '${subject.id}' emitted native fill targets."
                        else "Subject '${subject.id}' lost all fill targets during compilation.",
                    )
                }
            }
        }

        // 7. Check for non-default palette coverage on subjects.
        val subjectFillRoles = project.frames.firstOrNull()?.foregroundFills
            ?.filter { it.layerIndex != null }
            ?.map { it.colorRole }
            ?.distinct()
            .orEmpty()
        record(
            "palette_roles_present",
            subjectFillRoles.isNotEmpty() || totalStrokes > 0,
            "Frame 0 fill roles: ${subjectFillRoles.joinToString { it.name }.ifBlank { "outline-only" }}.",
            warnOnly = true,
        )

        val metrics = CompiledAnimationMetrics(
            totalFrames = project.frames.size,
            fps = project.fps,
            layerCount = project.layerNames.size,
            totalStrokes = totalStrokes,
            totalFills = totalFills,
            totalPoints = totalPoints,
            subjectDisplacements = displacements,
            distinctFrameCountsByLayer = distinctByLayer,
        )
        return AnimationVerificationReport(
            passed = failures.isEmpty(),
            checks = checks,
            warnings = warnings,
            failures = failures,
            metrics = metrics,
        )
    }

    /** Convenience helper returning the normalized [minX, minY, maxX, maxY] box of a layer on one frame. */
    fun layerBoundingBox(project: AnimationProject, frameIndex: Int, layerIndex: Int): FloatArray? {
        if (frameIndex !in project.frames.indices) return null
        val frame = project.frames[frameIndex]
        val pts = (frame.backgroundStrokes + frame.foregroundStrokes)
            .filter { it.layerIndex == layerIndex }
            .flatMap { it.points }
        if (pts.isEmpty()) return null
        return floatArrayOf(
            pts.minOf { it.x },
            pts.minOf { it.y },
            pts.maxOf { it.x },
            pts.maxOf { it.y },
        )
    }

    /** Returns true when consecutive frames `[startFrame..endFrameInclusive]` hold identical geometry on [layerIndex]. */
    fun isLayerHeld(project: AnimationProject, layerIndex: Int, startFrame: Int, endFrameInclusive: Int, tolerance: Float = 0.0005f): Boolean {
        if (startFrame < 0 || endFrameInclusive >= project.frames.size || endFrameInclusive <= startFrame) return false
        val ref = (project.frames[startFrame].backgroundStrokes + project.frames[startFrame].foregroundStrokes)
            .filter { it.layerIndex == layerIndex }
            .flatMap { it.points }
        if (ref.isEmpty()) return false
        for (f in (startFrame + 1)..endFrameInclusive) {
            val cur = (project.frames[f].backgroundStrokes + project.frames[f].foregroundStrokes)
                .filter { it.layerIndex == layerIndex }
                .flatMap { it.points }
            if (cur.size != ref.size) return false
            for (i in ref.indices) {
                if (abs(cur[i].x - ref[i].x) > tolerance || abs(cur[i].y - ref[i].y) > tolerance) return false
            }
        }
        return true
    }
}

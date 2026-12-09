package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.ColorRole
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Severity tier emitted by [GeneratedAnimationVerifier] to distinguish import-blocking issues from advisories. */
enum class VerificationSeverity {
    OK,
    WARNING,
    CRITICAL,
}

/** Independent stage evidence statuses required by docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md Section 9. */
enum class EvidenceStatus {
    PASSED,
    FAILED,
    WARNING,
    NOT_RUN,
}

/** Explicit stage-by-stage verification evidence separating plan validity, compilation, rendering, pixel mutation, and import. */
data class PipelineEvidenceSummary(
    val planSemanticValidation: EvidenceStatus,
    val compilerExecution: EvidenceStatus,
    val rasterRenderExecution: EvidenceStatus,
    val pixelFrameMutation: EvidenceStatus,
    val visualQa: EvidenceStatus,
    val editableProjectImport: EvidenceStatus = EvidenceStatus.NOT_RUN,
)

/** Pixel-level raster verification report produced by [GeneratedAnimationVerifier.verifyRenderedOutput]. */
data class RasterSpotCheckReport(
    val passed: Boolean,
    val sampledFrameIndices: List<Int>,
    val visibleOpaquePixelsByLayer: Map<Int, Int>,
    val mutatedAnimatedLayers: Set<Int>,
    val failures: List<String>,
    val warnings: List<String>,
    val evidence: PipelineEvidenceSummary,
)

/** Single named check entry emitted by [GeneratedAnimationVerifier]. */
data class VerificationCheckResult(
    val name: String,
    val passed: Boolean,
    val details: String,
    val severity: String = if (passed) VerificationSeverity.OK.name else VerificationSeverity.CRITICAL.name,
    val severityLevel: VerificationSeverity = if (passed) VerificationSeverity.OK else VerificationSeverity.CRITICAL,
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
    val criticalFailures: List<String> = failures,
)

/**
 * Automatic quality control stage executed between [NativeScriptDrawingCompiler.compile]
 * and [KinetiFrameProjectImporter.importProject].
 *
 * Inspects actual compiled frame geometry, fill colors, layer ordering, displacement,
 * axis fidelity, articulation, scale changes, distinct intermediate frames, trailing holds
 * and clipping instead of trusting metadata alone.
 *
 * `CRITICAL` failures set [AnimationVerificationReport.passed] = `false` and block studio import.
 * `WARNING` checks are logged for diagnostics without blocking import.
 */
object GeneratedAnimationVerifier {
    fun verify(
        plan: AnimationProductionPlan,
        project: AnimationProject,
        sourceScript: String? = null,
    ): AnimationVerificationReport {
        val checks = mutableListOf<VerificationCheckResult>()
        val warnings = mutableListOf<String>()
        val failures = mutableListOf<String>()
        // Subject-local script context is resolved after the subject list is ordered below.

        fun record(
            name: String,
            ok: Boolean,
            details: String,
            warnOnly: Boolean = false,
        ) {
            val level = when {
                ok -> VerificationSeverity.OK
                warnOnly -> VerificationSeverity.WARNING
                else -> VerificationSeverity.CRITICAL
            }
            checks += VerificationCheckResult(name, ok, details, level.name, level)
            if (!ok) {
                if (level == VerificationSeverity.WARNING) warnings += "$name: $details"
                else failures += "$name: $details"
            }
        }

        // 1. Frame count & FPS match plan contract (CRITICAL).
        record(
            "frame_count_and_fps",
            project.frames.size == plan.totalFrames && project.fps == plan.fps && project.frames.isNotEmpty(),
            "Compiled ${project.frames.size} frames at ${project.fps} FPS (planned ${plan.totalFrames} @ ${plan.fps} FPS).",
        )

        // 2. Non-blank frames across entire timeline (CRITICAL).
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

        // 3. Separate editable layer per subject in plan (CRITICAL).
        val orderedSubjects = plan.subjects.sortedWith(
            compareBy<com.sarim.frameoverlay.model.AnimationSubjectPlan> { it.layerRole.ordinal }
                .thenBy { it.drawingOrder }
                .thenBy { it.id },
        )
        val scriptCardSubjects = orderedSubjects
            .filter { it.layerRole == AnimationDrawingLayerRole.SUBJECT }
            .map { toSceneCardSubject(it, plan) }
        val layerBySubjectId = mapSubjectLayers(orderedSubjects, project)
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

        // 4. Background sky / ground visual separation (CRITICAL).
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

        // 5. Coordinate bounds & clipping check (CRITICAL).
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

        // 6. Distinct frames per layer + ActionSemanticsRegistry-driven motion verification.
        val distinctByLayer = LinkedHashMap<Int, Int>()
        val displacements = LinkedHashMap<String, Float>()
        orderedSubjects.forEach { subject ->
            val layerIdx = layerBySubjectId.getValue(subject.id)
            val signatures = HashSet<String>()
            var firstCx: Float? = null
            var firstCy: Float? = null
            var maxTravel = 0f
            var minBoxW = Float.POSITIVE_INFINITY
            var maxBoxW = 0f
            var minBoxH = Float.POSITIVE_INFINITY
            var maxBoxH = 0f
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
                    val minX = pts.minOf { it.x }
                    val maxX = pts.maxOf { it.x }
                    val minY = pts.minOf { it.y }
                    val maxY = pts.maxOf { it.y }
                    val bw = maxX - minX
                    val bh = maxY - minY
                    if (bw < minBoxW) minBoxW = bw
                    if (bw > maxBoxW) maxBoxW = bw
                    if (bh < minBoxH) minBoxH = bh
                    if (bh > maxBoxH) maxBoxH = bh
                    val cx = (minX + maxX) * 0.5f
                    val cy = (minY + maxY) * 0.5f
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
                }
            }
            distinctByLayer[layerIdx] = signatures.size
            displacements[subject.id] = maxTravel

            if (subject.layerRole == AnimationDrawingLayerRole.SUBJECT) {
                val subjectActions = plan.actions.filter { it.subjectId == subject.id }
                val hasCameraMove = plan.shots.any { shot ->
                    CameraIntentKind.parseOrNull(shot.cameraIntent) in setOf(
                        CameraIntentKind.PAN_LEFT,
                        CameraIntentKind.PAN_RIGHT,
                        CameraIntentKind.ZOOM_IN,
                        CameraIntentKind.ZOOM_OUT,
                        CameraIntentKind.FOLLOW,
                        CameraIntentKind.SHAKE,
                        CameraIntentKind.OPENING,
                    )
                }
                val centers = centersByFrame.mapIndexedNotNull { index, center ->
                    center?.let { index to it }
                }
                val cardSubject = scriptCardSubjects.firstOrNull { it.id == subject.id }
                val scopedScript = if (sourceScript.isNullOrBlank() || cardSubject == null) "" else {
                    AnimationSceneCardScriptNormalizer.subjectScriptScope(cardSubject, scriptCardSubjects, sourceScript).motionText
                }
                val cleanedScopedScript = ActionSemanticsRegistry.stripNegatedMotionClauses(scopedScript)
                val scriptConstraints = cleanedScopedScript.takeIf { it.isNotBlank() }
                    ?.let { ActionSemanticsRegistry.extractScriptMotionConstraints(it) }
                val activeScriptActionCount = AnimationSceneCardScriptNormalizer.scopedActionPattern
                    .findAll(cleanedScopedScript)
                    .count { it.value.lowercase() !in setOf("stop", "stops", "stopped", "halt", "halts", "settle", "settles") }
                val xValues = centers.map { it.second.first }
                val yValues = centers.map { it.second.second }
                val horizontalSpan = if (xValues.isEmpty()) 0f else (xValues.maxOrNull() ?: 0f) - (xValues.minOrNull() ?: 0f)

                // Bounce axis & vertical arc check (respects explicit horizontal travel cues such as "from a table").
                val bounceActions = subjectActions.filter { act ->
                    Regex("""\b(bounce|rebound)\b""", RegexOption.IGNORE_CASE)
                        .containsMatchIn("${act.actionName} ${act.motionIntent}") ||
                        act.actionName.contains("bounce", ignoreCase = true)
                }
                if (bounceActions.isNotEmpty() && centers.size >= 6) {
                    val bounceContext = buildString {
                        bounceActions.forEach { append(it.actionName).append(' ').append(it.motionIntent).append(' ') }
                        if (cleanedScopedScript.isNotBlank()) append(cleanedScopedScript)
                    }
                    val horizontalTravelAllowed = !hasCameraMove &&
                        ActionSemanticsRegistry.allowsHorizontalTravelForBounce(bounceContext)
                    val stableHorizontalAxis = horizontalSpan <= 0.02f || horizontalTravelAllowed || hasCameraMove

                    fun localMinimum(index: Int): Boolean =
                        yValues[index] <= yValues[index - 1] + 0.002f &&
                            yValues[index] <= yValues[index + 1] + 0.002f
                    fun localMaximum(index: Int): Boolean =
                        yValues[index] >= yValues[index - 1] - 0.002f &&
                            yValues[index] >= yValues[index + 1] - 0.002f

                    val hasDropThenRebound = (1 until yValues.lastIndex - 1).any { impact ->
                        localMaximum(impact) && (impact + 1 until yValues.lastIndex).any { apex ->
                            localMinimum(apex) && (apex + 1 until yValues.size).any { landing ->
                                yValues[landing] >= yValues[apex] + 0.025f
                            }
                        }
                    }
                    val hasGroundedRebound = (1 until yValues.lastIndex).any { apex ->
                        localMinimum(apex) && (apex + 1 until yValues.size).any { landing ->
                            yValues[landing] >= yValues[apex] + 0.025f
                        }
                    }
                    val finalHold = project.frames.size >= 2 &&
                        (hasCameraMove || isLayerHeld(project, layerIdx, project.frames.lastIndex - 1, project.frames.lastIndex))

                    record(
                        "bounce_horizontal_stability_${subject.id}",
                        stableHorizontalAxis,
                        if (horizontalTravelAllowed) {
                            "Bounce subject '${subject.id}' horizontal span=${"%.3f".format(horizontalSpan)} allowed by explicit horizontal travel cue."
                        } else {
                            "Bounce subject '${subject.id}' horizontal center span=${"%.3f".format(horizontalSpan)}; expected <= 0.020 unless the script explicitly requests horizontal travel."
                        },
                    )
                    record(
                        "bounce_vertical_arc_${subject.id}",
                        (hasDropThenRebound || hasGroundedRebound) && finalHold,
                        "Bounce subject '${subject.id}' must rise/fall vertically and finish on a held resting pose (dropArc=$hasDropThenRebound, groundedArc=$hasGroundedRebound, finalHold=$finalHold).",
                    )
                }

                // Script-level explicit horizontal movement prohibition (e.g. "do not move left to right").
                if (scriptConstraints?.forbidHorizontalMovement == true &&
                    !hasCameraMove && bounceActions.isEmpty() && centers.size >= 4
                ) {
                    record(
                        "forbid_horizontal_drift_${subject.id}",
                        horizontalSpan <= 0.025f,
                        "Script forbids horizontal movement for '${subject.id}', measured x span=${"%.3f".format(horizontalSpan)} (expected <= 0.025).",
                    )
                }

                // Directional agreement is checked independently for each subject.
                if (scriptConstraints != null &&
                    scriptConstraints.explicitHorizontalDirection != 0 &&
                    !hasCameraMove && centers.size >= 4
                ) {
                    val primaryKind = subjectActions.firstOrNull()?.let {
                        MotionKind.infer("${it.actionName} ${it.motionIntent}")
                    }
                    if (primaryKind != null && ActionSemanticsRegistry.contractFor(primaryKind).allowsImplicitHorizontalTravel) {
                        val deltaX = xValues.last() - xValues.first()
                        val agrees = deltaX * scriptConstraints.explicitHorizontalDirection > 0.02f
                        record(
                            "direction_agreement_${subject.id}",
                            agrees,
                            "Subject '${subject.id}' net horizontal delta=${"%.3f".format(deltaX)} vs requested direction=${if (scriptConstraints.explicitHorizontalDirection > 0) "LEFT_TO_RIGHT" else "RIGHT_TO_LEFT"}.",
                        )
                    }
                }

                // If the script assigns one unambiguous primary action to this subject, verify its kind.
                // Multi-beat sequences are left to sequence-specific checks.
                if (activeScriptActionCount == 1 && subjectActions.isNotEmpty()) {
                    val expectedKind = MotionKind.infer(cleanedScopedScript)
                    val actualKind = MotionKind.infer(
                        "${subjectActions.first().actionName} ${subjectActions.first().motionIntent}",
                    )
                    record(
                        "script_motion_kind_${subject.id}",
                        expectedKind == actualKind,
                        "Subject '${subject.id}' script action=$expectedKind but generated action=$actualKind.",
                    )
                }

                // General active motion check driven by ActionSemanticsRegistry contracts.
                val inferredKinds = subjectActions.map { act ->
                    val isHold = Regex("""^\s*(hold|stop|stop_and_hold|rest|idle|watch|still)\s*$""")
                        .matches(act.actionName.lowercase())
                    if (isHold) MotionKind.STOP_AND_HOLD else MotionKind.infer("${act.actionName} ${act.motionIntent}")
                }
                val expectsMotion = subjectActions.any { act ->
                    val isHold = Regex("""^\s*(hold|stop|stop_and_hold|rest|idle|watch|still)\s*$""")
                        .matches(act.actionName.lowercase())
                    val kind = MotionKind.infer("${act.actionName} ${act.motionIntent}")
                    val keysMove = if (act.keyPoses.size >= 2) {
                        val xs = act.keyPoses.mapNotNull { it.jointTransforms["root"]?.x }
                        val ys = act.keyPoses.mapNotNull { it.jointTransforms["root"]?.y }
                        ((xs.maxOrNull() ?: 0f) - (xs.minOrNull() ?: 0f)) > 0.02f ||
                            ((ys.maxOrNull() ?: 0f) - (ys.minOrNull() ?: 0f)) > 0.02f
                    } else {
                        false
                    }
                    (!isHold && kind != MotionKind.STOP_AND_HOLD) || keysMove
                }
                if (expectsMotion && project.frames.size >= 4) {
                    val moved = maxTravel > 0.02f || signatures.size > 2
                    record(
                        "motion_active_${subject.id}",
                        moved,
                        "Subject '${subject.id}' max displacement=${"%.3f".format(maxTravel)}, distinct cels=${signatures.size}.",
                    )
                }

                // Advisory checks for contract-specific secondary properties (WARNING severity so legitimate stylized variants are not hard-blocked).
                if (project.frames.size >= 6) {
                    val hasScaleKind = inferredKinds.any { ActionSemanticsRegistry.contractFor(it).requiresScaleChange }
                    if (hasScaleKind && minBoxW.isFinite() && minBoxH.isFinite()) {
                        val scaleChanged = (maxBoxW - minBoxW) > 0.008f || (maxBoxH - minBoxH) > 0.008f || signatures.size > 2
                        record(
                            "scale_variation_${subject.id}",
                            scaleChanged,
                            "Subject '${subject.id}' bbox deltaW=${"%.3f".format(maxBoxW - minBoxW)}, deltaH=${"%.3f".format(maxBoxH - minBoxH)}.",
                            warnOnly = true,
                        )
                    }
                    val allHold = subjectActions.isNotEmpty() && inferredKinds.all { it == MotionKind.STOP_AND_HOLD }
                    if (allHold && !hasCameraMove && plan.scenes.size == 1) {
                        record(
                            "stationary_stability_${subject.id}",
                            maxTravel <= 0.015f,
                            "Stationary subject '${subject.id}' drifted by ${"%.3f".format(maxTravel)} (expected <= 0.015).",
                            warnOnly = true,
                        )
                    }
                }

                // Check rectangular aspect ratio when explicitly tagged rectangular and not square (CRITICAL).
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

                // Check color sanity (non-empty fill for closed subjects) (CRITICAL).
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

        // 7. Multi-scene continuity check (WARNING).
        if (plan.scenes.size > 1) {
            val recurringIds = plan.scenes
                .flatMap { it.subjectIds.distinct() }
                .groupingBy { it }
                .eachCount()
                .filter { (id, count) -> count > 1 && !id.startsWith("scene_bg_") }
                .keys
            val missingRecurring = recurringIds.filter { id -> id !in layerBySubjectId }
            record(
                "multi_scene_continuity",
                missingRecurring.isEmpty(),
                if (missingRecurring.isEmpty()) "${recurringIds.size} recurring subject(s) kept stable layers across ${plan.scenes.size} scenes."
                else "Recurring subjects lost layer mapping: ${missingRecurring.joinToString()}.",
                warnOnly = true,
            )
        }

        // 8. Check for non-default palette coverage on subjects (WARNING).
        val subjectFillRoles = project.frames.firstOrNull()?.foregroundFills
            ?.filter { it.layerIndex != null }
            ?.map { it.colorRole }
            ?.distinct()
            .orEmpty()
        // Continuity: a part's colour never changes (identity drift / colour flicker).
        val rolesByContour = HashMap<String, MutableSet<com.sarim.frameoverlay.model.ColorRole>>()
        project.frames.forEach { f ->
            (f.backgroundFills + f.foregroundFills).forEach { fill ->
                fill.targetContourId?.let { rolesByContour.getOrPut(it) { mutableSetOf() } += fill.colorRole }
            }
        }
        val drifting = rolesByContour.filterValues { it.size > 1 }.keys
        record(
            "continuity_colours_steady",
            drifting.isEmpty(),
            if (drifting.isEmpty()) "Every one of ${rolesByContour.size} painted parts keeps one colour in all frames."
            else "Parts changed colour between frames: ${drifting.take(6)}.",
        )

        // Continuity: a character never loses a body part mid-shot (unexplained disappearance).
        val partsBySubjectFrame = project.frames.map { f ->
            (f.backgroundStrokes + f.foregroundStrokes).mapNotNull { it.contourId }
                .filter { ':' in it }.groupBy({ it.substringBefore(':') }, { it.substringAfter(':') }).mapValues { it.value.toSet() }
        }
        val vanished = plan.subjects.filter { it.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.SUBJECT }.mapNotNull { s ->
            val seen = partsBySubjectFrame.mapNotNull { it[s.id] }
            if (seen.isEmpty()) return@mapNotNull null
            val all = seen.reduce { a, b -> a + b }
            val missing = seen.withIndex().firstOrNull { (_, parts) -> parts != all }
            missing?.let { (i, parts) -> "${s.name} frame $i lacks ${(all - parts).take(3)}" }
        }
        record(
            "continuity_parts_kept",
            vanished.isEmpty(),
            if (vanished.isEmpty()) "No character loses a body part between frames." else vanished.take(4).joinToString("; "),
            warnOnly = true,
        )

        // No background flicker: each scene's painted background is the same drawing for the whole scene.
        val flickering = plan.scenes.mapNotNull { sc ->
            // Only the scene's own backdrop; drifting clouds and swaying props live on other background layers.
            val bgLayers = sc.subjectIds.filter { id -> plan.subjects.any { it.id == id && "scene_bg_" in it.id } }.mapNotNull { layerBySubjectId[it] }
            val range = sc.startFrame until minOf(sc.endFrameExclusive, project.frames.size)
            if (range.isEmpty()) return@mapNotNull null
            bgLayers.firstOrNull { layer ->
                val first = com.sarim.frameoverlay.model.AnimationLayerRouting.contentForLayer(project.frames[range.first], layer)
                (first.strokes.isNotEmpty() || first.fills.isNotEmpty()) &&
                    range.any { com.sarim.frameoverlay.model.AnimationLayerRouting.contentForLayer(project.frames[it], layer) != first } &&
                    range.any { com.sarim.frameoverlay.model.AnimationLayerRouting.contentForLayer(project.frames[it], layer).let { c -> c.strokes.isNotEmpty() || c.fills.isNotEmpty() } }
            }?.let { "${sc.title} (layer $it)" }
        }
        record(
            "background_steady",
            flickering.isEmpty(),
            if (flickering.isEmpty()) "Every scene keeps one background drawing (no flicker)." else "Background changes inside: ${flickering.take(4)}.",
        )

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
            criticalFailures = failures,
        )
    }

    private fun toSceneCardSubject(subject: AnimationSubjectPlan, plan: AnimationProductionPlan): AnimationSceneCardSubject {
        val descriptor = "${subject.kind} ${subject.species.orEmpty()} ${subject.name}".lowercase()
        val shape = when {
            Regex("""\b(ball|sphere|orb)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.BALL
            Regex("""\b(box|crate|cube|package|parcel|block)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.BOX
            Regex("""\b(rectangle|rectangular|rect)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.RECTANGLE
            Regex("""\b(rounded|capsule)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.ROUNDED_RECTANGLE
            Regex("""\b(human|person|boy|girl|man|woman|character)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.HUMAN
            Regex("""\b(animal|cat|dog|bird|fish|rabbit|horse|fox|butterfly|moth)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.ANIMAL
            Regex("""\b(tree|pine)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.TREE
            Regex("""\b(vehicle|car|truck|bus|rocket)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.VEHICLE
            Regex("""\b(furniture|table|chair|sofa)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.FURNITURE
            Regex("""\b(environment|cloud|sun|moon|house|building|door|window|road|hill|mountain|rock|flower|leaf)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.ENVIRONMENT_OBJECT
            Regex("""\b(circle|disk|disc|dot|ring)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.CIRCLE
            Regex("""\b(ellipse|oval)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.ELLIPSE
            Regex("""\btriangle\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.TRIANGLE
            Regex("""\b(line|segment)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.LINE
            Regex("""\bcurve\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.CURVE
            Regex("""\barc\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.ARC
            Regex("""\bpath\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.PATH
            Regex("""\b(polygon|pentagon|hexagon|octagon|diamond|star)\b""").containsMatchIn(descriptor) -> AnimationSceneCardShape.POLYGON
            else -> AnimationSceneCardShape.COMPOSITE
        }
        val blueprint = subject.drawingBlueprint
        val firstAction = plan.actions.firstOrNull { it.subjectId == subject.id }
        return AnimationSceneCardSubject(
            id = subject.id,
            name = subject.name,
            description = subject.visualIdentity,
            shape = shape,
            color = blueprint?.parts?.firstOrNull { it.fillRole != null }?.fillRole ?: ColorRole.SHADOW,
            x = blueprint?.anchorX ?: 0.5f,
            y = blueprint?.anchorY ?: 0.5f,
            width = blueprint?.scaleX ?: 0.1f,
            height = blueprint?.scaleY ?: 0.1f,
            motionName = firstAction?.actionName ?: "stop_and_hold",
            motionIntent = firstAction?.motionIntent.orEmpty(),
            keyframes = emptyList(),
            styleHint = subject.species,
        )
    }

    /**
     * Performs lightweight pixel-level verification on sampled frames before studio import
     * (`start`, `mid`, `end`, plus intermediate samples on longer clips).
     *
     * Confirms that every populated layer renders actual visible opaque pixels and that animated
     * subject layers genuinely mutate raster pixels over time rather than producing blank or frozen cels.
     */
    fun verifyRenderedOutput(
        plan: AnimationProductionPlan,
        project: AnimationProject,
        vectorReport: AnimationVerificationReport? = null,
        sampleWidth: Int = 160,
        sampleHeight: Int = 90,
    ): RasterSpotCheckReport {
        val failures = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val visibleOpaqueByLayer = LinkedHashMap<Int, Int>()
        val mutatedAnimatedLayers = LinkedHashSet<Int>()

        val frameCount = project.frames.size
        if (frameCount == 0) {
            failures += "raster_empty_project: Project contains 0 compiled frames."
            return RasterSpotCheckReport(
                passed = false,
                sampledFrameIndices = emptyList(),
                visibleOpaquePixelsByLayer = emptyMap(),
                mutatedAnimatedLayers = emptySet(),
                failures = failures,
                warnings = warnings,
                evidence = PipelineEvidenceSummary(
                    planSemanticValidation = EvidenceStatus.FAILED,
                    compilerExecution = EvidenceStatus.FAILED,
                    rasterRenderExecution = EvidenceStatus.FAILED,
                    pixelFrameMutation = EvidenceStatus.FAILED,
                    visualQa = EvidenceStatus.FAILED,
                ),
            )
        }

        val sampledIndices = buildList {
            add(0)
            if (frameCount >= 12) add(frameCount / 3)
            if (frameCount >= 3) add(frameCount / 2)
            if (frameCount >= 12) add((frameCount * 2) / 3)
            if (frameCount >= 2) add(frameCount - 1)
        }.distinct().sorted()

        val orderedSubjects = plan.subjects.sortedWith(
            compareBy<AnimationSubjectPlan> { it.layerRole.ordinal }
                .thenBy { it.drawingOrder }
                .thenBy { it.id },
        )
        val layerBySubjectId = mapSubjectLayers(orderedSubjects, project)
        val distinctByLayer = vectorReport?.metrics?.distinctFrameCountsByLayer

        orderedSubjects.forEach { subject ->
            val layerIdx = layerBySubjectId.getValue(subject.id)
            var maxOpaque = 0
            var firstPixels: IntArray? = null
            var layerMutated = false
            var renderedAnyPopulatedSample = false

            sampledIndices.forEach { frameIndex ->
                val frame = project.frames[frameIndex]
                val hasGeometryOnFrame = (frame.backgroundStrokes + frame.foregroundStrokes).any { it.layerIndex == layerIdx } ||
                    (frame.backgroundFills + frame.foregroundFills).any { it.layerIndex == layerIdx }
                if (!hasGeometryOnFrame) return@forEach
                renderedAnyPopulatedSample = true
                val bitmap = KinetiFrameProjectImporter.renderLayer(frame, layerIdx, sampleWidth, sampleHeight)
                try {
                    val pixels = IntArray(sampleWidth * sampleHeight)
                    bitmap.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight)
                    var opaque = 0
                    for (px in pixels) {
                        if ((px ushr 24) > 0) opaque++
                    }
                    if (opaque > maxOpaque) maxOpaque = opaque
                    val baseline = firstPixels
                    if (baseline == null) {
                        firstPixels = pixels
                    } else if (!layerMutated) {
                        for (i in pixels.indices) {
                            if (pixels[i] != baseline[i]) {
                                layerMutated = true
                                break
                            }
                        }
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            visibleOpaqueByLayer[layerIdx] = maxOpaque
            if (layerMutated) mutatedAnimatedLayers += layerIdx

            if (renderedAnyPopulatedSample && maxOpaque == 0) {
                failures += "raster_invisible_layer_${subject.id}: Layer $layerIdx ('${subject.id}') produced 0 visible opaque pixels across sampled frames $sampledIndices."
            }

            if (subject.layerRole == AnimationDrawingLayerRole.SUBJECT && frameCount >= 4) {
                val subjectActions = plan.actions.filter { it.subjectId == subject.id }
                val expectsMotion = subjectActions.any { act ->
                    val isHold = Regex("""^\s*(hold|stop|stop_and_hold|rest|idle|watch|still)\s*$""")
                        .matches(act.actionName.lowercase())
                    val kind = MotionKind.infer("${act.actionName} ${act.motionIntent}")
                    !isHold && kind != MotionKind.STOP_AND_HOLD
                } || ((distinctByLayer?.get(layerIdx) ?: 0) >= 4)
                if (expectsMotion && renderedAnyPopulatedSample && !layerMutated) {
                    failures += "raster_no_pixel_mutation_${subject.id}: Animated subject '${subject.id}' rendered identical pixels across sampled frames $sampledIndices."
                }
            }
        }

        val passed = failures.isEmpty()
        val vectorPassed = vectorReport?.passed ?: true
        val evidence = PipelineEvidenceSummary(
            planSemanticValidation = if (vectorPassed) EvidenceStatus.PASSED else EvidenceStatus.FAILED,
            compilerExecution = EvidenceStatus.PASSED,
            rasterRenderExecution = if (failures.none { it.startsWith("raster_invisible_layer_") || it.startsWith("raster_empty_") }) EvidenceStatus.PASSED else EvidenceStatus.FAILED,
            pixelFrameMutation = if (failures.none { it.startsWith("raster_no_pixel_mutation_") }) EvidenceStatus.PASSED else EvidenceStatus.FAILED,
            visualQa = if (passed && vectorPassed) EvidenceStatus.PASSED else EvidenceStatus.FAILED,
            editableProjectImport = EvidenceStatus.NOT_RUN,
        )
        return RasterSpotCheckReport(
            passed = passed,
            sampledFrameIndices = sampledIndices,
            visibleOpaquePixelsByLayer = visibleOpaqueByLayer,
            mutatedAnimatedLayers = mutatedAnimatedLayers,
            failures = failures,
            warnings = warnings,
            evidence = evidence,
        )
    }

    /**
     * Auto-repair for the two continuity failures it can fix without guessing:
     * a part that changes colour takes its most-used colour in every frame, and a scene
     * backdrop that flickers is held to its first drawing for the whole scene.
     * Returns the repaired project and one note per repair (empty = nothing changed).
     */
    fun repair(plan: AnimationProductionPlan, project: AnimationProject): Pair<AnimationProject, List<String>> {
        val notes = mutableListOf<String>()
        val counts = HashMap<String, MutableMap<com.sarim.frameoverlay.model.ColorRole, Int>>()
        project.frames.forEach { fr ->
            (fr.backgroundFills + fr.foregroundFills).forEach { fill ->
                fill.targetContourId?.let { counts.getOrPut(it) { mutableMapOf() }.merge(fill.colorRole, 1, Int::plus) }
            }
        }
        val fix = counts.filterValues { it.size > 1 }.mapValues { e -> e.value.maxByOrNull { it.value }!!.key }
        var frames = project.frames
        if (fix.isNotEmpty()) {
            notes += "colour drift fixed on ${fix.size} part(s): ${fix.keys.take(4)}"
            frames = frames.map { fr ->
                fr.copy(
                    backgroundFills = fr.backgroundFills.map { x -> fix[x.targetContourId]?.let { x.copy(colorRole = it) } ?: x },
                    foregroundFills = fr.foregroundFills.map { x -> fix[x.targetContourId]?.let { x.copy(colorRole = it) } ?: x },
                )
            }
        }
        val orderedSubjects = plan.subjects.sortedWith(
            compareBy<AnimationSubjectPlan> { it.layerRole.ordinal }.thenBy { it.drawingOrder }.thenBy { it.id },
        )
        val layerBySubjectId = mapSubjectLayers(orderedSubjects, project)
        val out = frames.toMutableList()
        plan.scenes.forEach { sc ->
            val range = sc.startFrame until minOf(sc.endFrameExclusive, out.size)
            if (range.isEmpty()) return@forEach
            sc.subjectIds.filter { "scene_bg_" in it }.mapNotNull { layerBySubjectId[it] }.forEach { layer ->
                val first = out[range.first]
                val firstContent = com.sarim.frameoverlay.model.AnimationLayerRouting.contentForLayer(first, layer)
                if (firstContent.strokes.isEmpty() && firstContent.fills.isEmpty()) return@forEach
                var changed = 0
                for (i in range) {
                    val fr = out[i]
                    if (com.sarim.frameoverlay.model.AnimationLayerRouting.contentForLayer(fr, layer) == firstContent) continue
                    changed++
                    out[i] = fr.copy(
                        backgroundStrokes = fr.backgroundStrokes.filter { (it.layerIndex ?: 1) != layer } + first.backgroundStrokes.filter { (it.layerIndex ?: 1) == layer },
                        foregroundStrokes = fr.foregroundStrokes.filter { (it.layerIndex ?: 2) != layer } + first.foregroundStrokes.filter { (it.layerIndex ?: 2) == layer },
                        backgroundFills = fr.backgroundFills.filter { (it.layerIndex ?: 1) != layer } + first.backgroundFills.filter { (it.layerIndex ?: 1) == layer },
                        foregroundFills = fr.foregroundFills.filter { (it.layerIndex ?: 2) != layer } + first.foregroundFills.filter { (it.layerIndex ?: 2) == layer },
                    )
                }
                if (changed > 0) notes += "background held steady in ${sc.title} ($changed frame(s), layer $layer)"
            }
        }
        return project.copy(frames = out) to notes
    }

    private fun mapSubjectLayers(
        orderedSubjects: List<AnimationSubjectPlan>,
        project: AnimationProject,
    ): Map<String, Int> {
        val hasShadowLayer = project.layerNames.values.any { it == "Contact Shadows • ground" }
        val bgCount = orderedSubjects.count { it.layerRole == AnimationDrawingLayerRole.BACKGROUND }
        return orderedSubjects.mapIndexed { idx, s ->
            val mappedIdx = if (hasShadowLayer && idx >= bgCount) idx + 2 else idx + 1
            s.id to mappedIdx
        }.toMap()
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

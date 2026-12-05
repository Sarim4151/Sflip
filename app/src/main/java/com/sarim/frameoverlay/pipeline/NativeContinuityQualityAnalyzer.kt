package com.sarim.frameoverlay.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.AppContainer
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.export.data.ExportTimeline
import com.donnclab.kinetiframe.studio.render.CompositorOptions
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.donnclab.kinetiframe.studio.render.ProjectFrameCompositor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

enum class ContinuityIssueSeverity { ERROR, WARNING }
enum class ContinuityIssueCategory { TECHNICAL, VISUAL }

data class ContinuityIssue(
    val severity: ContinuityIssueSeverity,
    val category: ContinuityIssueCategory,
    val code: String,
    val frameIndex: Int? = null,
    val message: String,
)

/**
 * Objective pixel/geometry metrics for one composited frame.
 * These are deterministic technical/visual measurements and do NOT claim semantic character identity.
 */
data class FrameVisualMetrics(
    val frameIndex: Int,
    val nonTransparentRatio: Float,
    val meanRed: Float,
    val meanGreen: Float,
    val meanBlue: Float,
    val centroidXNorm: Float,
    val centroidYNorm: Float,
)

/**
 * Strictly separated QA outcome report:
 * - [automatedTechnicalChecksPassed]: persistence, assets, exposures, placements, and export timeline math.
 * - [automatedVisualChecksPassed]: objective pixel continuity over rendered [ProjectFrameCompositor] frames.
 * - [manualVisualReviewCompleted]: always `false` from automated checks; requires human visual sign-off.
 * - [physicalDeviceValidationCompleted]: always `false` from automated checks; requires CMF Phone 1 test.
 */
data class ContinuityQualityReport(
    val projectId: String,
    val analyzedFrames: Int,
    val fps: Int,
    val expectedDurationMicros: Long,
    val automatedTechnicalChecksPassed: Boolean,
    val automatedVisualChecksPassed: Boolean,
    val manualVisualReviewCompleted: Boolean = false,
    val physicalDeviceValidationCompleted: Boolean = false,
    val frameMetrics: List<FrameVisualMetrics>,
    val issues: List<ContinuityIssue>,
)

/**
 * Deterministic native continuity and technical quality analyzer operating directly on saved
 * KinetiFrame projects and composited [ProjectFrameCompositor] frames.
 */
object NativeContinuityQualityAnalyzer {
    private const val MAX_PALETTE_CHANNEL_DELTA = 75f
    private const val MAX_CENTROID_JUMP_NORM = 0.35f

    suspend fun analyze(
        container: AppContainer,
        projectId: String,
        scope: CoroutineScope,
        sceneCutFrames: Set<Int> = emptySet(),
    ): ContinuityQualityReport = withContext(Dispatchers.IO) {
        val issues = mutableListOf<ContinuityIssue>()
        fun addIssue(
            severity: ContinuityIssueSeverity,
            category: ContinuityIssueCategory,
            code: String,
            frameIndex: Int? = null,
            message: String,
        ) {
            issues += ContinuityIssue(severity, category, code, frameIndex, message)
        }

        val reopened = when (val result = container.projectOpener.open(projectId, null)) {
            is StoreResult.Value -> result.value
            is StoreResult.Failure -> {
                addIssue(
                    ContinuityIssueSeverity.ERROR,
                    ContinuityIssueCategory.TECHNICAL,
                    "PROJECT_OPEN_FAILED",
                    message = "Could not reopen native project '$projectId': ${result.message}",
                )
                return@withContext ContinuityQualityReport(
                    projectId = projectId,
                    analyzedFrames = 0,
                    fps = 0,
                    expectedDurationMicros = 0L,
                    automatedTechnicalChecksPassed = false,
                    automatedVisualChecksPassed = false,
                    frameMetrics = emptyList(),
                    issues = issues,
                )
            }
        }

        val project = reopened.project
        val totalFrames = reopened.totalFrames
        val expectedDurationMicros = ExportTimeline.timeUs(totalFrames.toLong(), project.fps)

        // 1. Technical asset integrity checks
        project.assets.values.forEach { asset ->
            val path = asset.sourcePath
            if (path.isNullOrBlank() || !File(path).isFile || File(path).length() <= 0L) {
                addIssue(
                    ContinuityIssueSeverity.ERROR,
                    ContinuityIssueCategory.TECHNICAL,
                    "MISSING_OR_CORRUPT_ASSET",
                    message = "Project asset '${asset.id}' is missing or empty on disk.",
                )
            }
        }

        // 2. Technical audio placement checks
        project.audioClips.values.forEach { clip ->
            if (clip.assetId !in project.assets) {
                addIssue(
                    ContinuityIssueSeverity.ERROR,
                    ContinuityIssueCategory.TECHNICAL,
                    "MISSING_AUDIO_ASSET",
                    frameIndex = clip.startFrame,
                    message = "Audio clip '${clip.clipId}' references unknown asset '${clip.assetId}'.",
                )
            }
            if (clip.startFrame + clip.durationFrames > totalFrames) {
                addIssue(
                    ContinuityIssueSeverity.WARNING,
                    ContinuityIssueCategory.TECHNICAL,
                    "TIMING_DISCONTINUITY",
                    frameIndex = clip.startFrame,
                    message = "Audio clip '${clip.clipId}' extends past project frame count ($totalFrames).",
                )
            }
        }

        // 3. Technical actor placement & performance integrity checks
        val actorRenderer = if (project.actorPlacements.isEmpty()) null else container.actorRendering.newRenderer()
        project.actorPlacements.values.forEach { placement ->
            if (placement.startFrame >= totalFrames) {
                addIssue(
                    ContinuityIssueSeverity.ERROR,
                    ContinuityIssueCategory.TECHNICAL,
                    "TIMING_DISCONTINUITY",
                    frameIndex = placement.startFrame,
                    message = "Actor placement '${placement.placementId}' starts outside project frame range.",
                )
            }
            val actorLoaded = container.actors.loadRevision(placement.actorId, placement.actorRevisionId)
            if (actorLoaded is StoreResult.Failure) {
                addIssue(
                    ContinuityIssueSeverity.ERROR,
                    ContinuityIssueCategory.TECHNICAL,
                    "BROKEN_ACTOR_PLACEMENT",
                    frameIndex = placement.startFrame,
                    message = "Actor revision '${placement.actorRevisionId}' failed to load: ${actorLoaded.message}",
                )
            }
            when (val perfLoaded = container.performances.load(project.id, placement.performanceId)) {
                is StoreResult.Failure -> addIssue(
                    ContinuityIssueSeverity.ERROR,
                    ContinuityIssueCategory.TECHNICAL,
                    "BROKEN_ACTOR_PLACEMENT",
                    frameIndex = placement.startFrame,
                    message = "Performance '${placement.performanceId}' failed to load: ${perfLoaded.message}",
                )
                is StoreResult.Value -> {
                    val perf = perfLoaded.value
                    if (perf.poseKeys.isEmpty() && perf.rotationCurves.isEmpty() && perf.artworkKeys.isEmpty() && perf.rootMotionCurves.isEmpty()) {
                        addIssue(
                            ContinuityIssueSeverity.WARNING,
                            ContinuityIssueCategory.TECHNICAL,
                            "MISSING_PERFORMANCE_KEYS",
                            frameIndex = placement.startFrame,
                            message = "Performance '${perf.performanceId}' has no pose, rotation, artwork, or root-motion keys.",
                        )
                    }
                }
            }
            if (actorRenderer != null) {
                val res = actorRenderer.resolveAll(listOf(placement), project.id, placement.startFrame, project.fps).single()
                if (res.diagnostic != null || res.render == null) {
                    addIssue(
                        ContinuityIssueSeverity.ERROR,
                        ContinuityIssueCategory.TECHNICAL,
                        "BROKEN_ACTOR_PLACEMENT",
                        frameIndex = placement.startFrame,
                        message = res.diagnostic?.message ?: "Actor placement '${placement.placementId}' produced no render output.",
                    )
                }
            }
        }

        // 4. Technical raster cel & linked exposure hold integrity
        val projectDir = container.projectOpener.projectDirectory(projectId)
        val cache = FrameCacheManager(
            cacheDir = File(projectDir, "frames"),
            scope = scope,
            maxRamBytes = 8 * 1024 * 1024,
        )
        cache.restoreExposures(reopened.linkedCels, totalFrames)

        reopened.linkedCels.forEach { (layerId, frameMap) ->
            frameMap.keys.sorted().forEach { frameIdx ->
                val bmp = cache.getFrame(layerId, frameIdx)
                if (bmp == null || bmp.isRecycled) {
                    addIssue(
                        ContinuityIssueSeverity.ERROR,
                        ContinuityIssueCategory.TECHNICAL,
                        "BROKEN_EXPOSURE_HOLD",
                        frameIndex = frameIdx,
                        message = "Held exposure on layer '$layerId' at frame $frameIdx has no decodable raster cel on disk.",
                    )
                }
            }
        }

        // 5. Objective visual continuity analysis over native ProjectFrameCompositor renders
        val metrics = mutableListOf<FrameVisualMetrics>()
        val compositor = ProjectFrameCompositor(
            project = project,
            frameLayers = reopened.frameLayers,
            cacheManager = cache,
            actorRenderer = actorRenderer,
            backgroundBitmap = null,
            options = CompositorOptions(paper = false),
        )
        try {
            for (frame in 0 until totalFrames) {
                val rendered = compositor.composite(frame)
                val frameMetric = measureFrame(frame, rendered)
                metrics += frameMetric

                val expectedContent = project.layers.any { frame in it.populatedFrames } ||
                    project.actorPlacements.values.any { frame in it.startFrame until (it.startFrame + it.durationFrames) }
                if (expectedContent && frameMetric.nonTransparentRatio <= 0.0001f) {
                    addIssue(
                        ContinuityIssueSeverity.ERROR,
                        ContinuityIssueCategory.VISUAL,
                        "BLANK_EXPECTED_FRAME",
                        frameIndex = frame,
                        message = "Frame $frame rendered completely transparent despite active layers/placements.",
                    )
                }
            }
        } finally {
            compositor.release()
        }

        // Cross-frame deterministic continuity checks (palette drift & abrupt centroid jump)
        metrics.zipWithNext().forEach { (prev, curr) ->
            if (curr.frameIndex in sceneCutFrames) return@forEach
            if (prev.nonTransparentRatio > 0.001f && curr.nonTransparentRatio > 0.001f) {
                val maxChannelDelta = maxOf(
                    abs(curr.meanRed - prev.meanRed),
                    abs(curr.meanGreen - prev.meanGreen),
                    abs(curr.meanBlue - prev.meanBlue),
                )
                if (maxChannelDelta > MAX_PALETTE_CHANNEL_DELTA) {
                    addIssue(
                        ContinuityIssueSeverity.ERROR,
                        ContinuityIssueCategory.VISUAL,
                        "SUDDEN_PALETTE_SHIFT",
                        frameIndex = curr.frameIndex,
                        message = "Abrupt mean RGB channel shift (${maxChannelDelta.toInt()}) between frames ${prev.frameIndex} and ${curr.frameIndex}.",
                    )
                }
                val centroidJump = hypot(
                    curr.centroidXNorm - prev.centroidXNorm,
                    curr.centroidYNorm - prev.centroidYNorm,
                )
                if (centroidJump > MAX_CENTROID_JUMP_NORM) {
                    addIssue(
                        ContinuityIssueSeverity.WARNING,
                        ContinuityIssueCategory.VISUAL,
                        "SUDDEN_DISPLACEMENT_OR_FLICKER",
                        frameIndex = curr.frameIndex,
                        message = "Abrupt foreground centroid jump (${"%.2f".format(centroidJump)}) between frames ${prev.frameIndex} and ${curr.frameIndex}.",
                    )
                }
            }
        }

        val techPassed = issues.none { it.category == ContinuityIssueCategory.TECHNICAL && it.severity == ContinuityIssueSeverity.ERROR }
        val visualPassed = issues.none { it.category == ContinuityIssueCategory.VISUAL && it.severity == ContinuityIssueSeverity.ERROR }
        ContinuityQualityReport(
            projectId = projectId,
            analyzedFrames = metrics.size,
            fps = project.fps,
            expectedDurationMicros = expectedDurationMicros,
            automatedTechnicalChecksPassed = techPassed,
            automatedVisualChecksPassed = visualPassed,
            manualVisualReviewCompleted = false,
            physicalDeviceValidationCompleted = false,
            frameMetrics = metrics,
            issues = issues,
        )
    }

    private fun measureFrame(frameIndex: Int, bitmap: Bitmap): FrameVisualMetrics {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var visibleCount = 0L
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumX = 0.0
        var sumY = 0.0

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val px = pixels[row + x]
                val a = Color.alpha(px)
                if (a > 8) {
                    visibleCount++
                    sumR += Color.red(px)
                    sumG += Color.green(px)
                    sumB += Color.blue(px)
                    sumX += x
                    sumY += y
                }
            }
        }
        val total = (w.toLong() * h.toLong()).coerceAtLeast(1L)
        return if (visibleCount == 0L) {
            FrameVisualMetrics(frameIndex, 0f, 0f, 0f, 0f, 0.5f, 0.5f)
        } else {
            FrameVisualMetrics(
                frameIndex = frameIndex,
                nonTransparentRatio = visibleCount.toFloat() / total.toFloat(),
                meanRed = (sumR / visibleCount).toFloat(),
                meanGreen = (sumG / visibleCount).toFloat(),
                meanBlue = (sumB / visibleCount).toFloat(),
                centroidXNorm = ((sumX / visibleCount) / w.toDouble()).toFloat(),
                centroidYNorm = ((sumY / visibleCount) / h.toDouble()).toFloat(),
            )
        }
    }
}

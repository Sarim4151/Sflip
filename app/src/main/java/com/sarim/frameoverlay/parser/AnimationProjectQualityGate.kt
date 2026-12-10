package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.FillTarget

/**
 * Structural safety and drawing-quality gate for model-produced projects.
 * It rejects malformed geometry before it reaches Sflip's native in-app studio import pipeline.
 */
object AnimationProjectQualityGate {
    private const val MAX_FRAMES = 12_000
    private const val MAX_STROKES_PER_FRAME = 512
    private const val MAX_FILLS_PER_FRAME = 512
    private const val MAX_POINTS_PER_STROKE = 512
    private const val MAX_TOTAL_POINTS = 1_000_000
    private const val MAX_DURATION_MS = 10_000L
    private const val MAX_LAYER_INDEX = 128

    fun validate(project: AnimationProject): List<String> {
        val issues = mutableListOf<String>()
        if (project.name.isBlank()) issues += "Project name is blank"
        if (project.name.length > 120) issues += "Project name exceeds 120 characters"
        if (project.fps !in 1..60) issues += "FPS must be between 1 and 60"
        if (project.frames.isEmpty()) issues += "Project has no frames"
        if (project.frames.isNotEmpty() && project.frames.sumOf { it.backgroundStrokes.size + it.foregroundStrokes.size } == 0) {
            issues += "Project contains no drawable brush strokes"
        }
        if (project.frames.size > MAX_FRAMES) issues += "Project exceeds $MAX_FRAMES frames"

        var totalPoints = 0L
        project.frames.forEachIndexed { frameIndex, frame ->
            if (frame.sceneIndex < 0) issues += "Frame $frameIndex has a negative scene index"
            if (frame.sceneTitle.length > 160) issues += "Frame $frameIndex scene title exceeds 160 characters"

            val strokes = frame.backgroundStrokes + frame.foregroundStrokes
            val fills = frame.backgroundFills + frame.foregroundFills
            if (strokes.size > MAX_STROKES_PER_FRAME) {
                issues += "Frame $frameIndex exceeds $MAX_STROKES_PER_FRAME strokes"
            }
            if (fills.size > MAX_FILLS_PER_FRAME) {
                issues += "Frame $frameIndex exceeds $MAX_FILLS_PER_FRAME fills"
            }

            strokes.forEachIndexed { strokeIndex, stroke ->
                totalPoints += stroke.points.size
                validateStroke(frameIndex, strokeIndex, stroke, issues)
                if (stroke.layerIndex != null && stroke.layerIndex !in 1..MAX_LAYER_INDEX) {
                    issues += "Frame $frameIndex stroke $strokeIndex has a layerIndex outside 1..$MAX_LAYER_INDEX"
                }
            }
            fills.forEachIndexed { fillIndex, fill ->
                if (fill.layerIndex != null && fill.layerIndex !in 1..MAX_LAYER_INDEX) {
                    issues += "Frame $frameIndex fill $fillIndex has a layerIndex outside 1..$MAX_LAYER_INDEX"
                }
                if (!isValidNormalizedPoint(fill.point.x, fill.point.y)) {
                    issues += "Frame $frameIndex fill $fillIndex has coordinates outside 0..1 or non-finite values"
                }
            }
            if (totalPoints > MAX_TOTAL_POINTS) {
                issues += "Project exceeds $MAX_TOTAL_POINTS total stroke points"
                return@forEachIndexed
            }
        }
        return issues.distinct().take(30)
    }

    fun requireValid(project: AnimationProject) {
        val issues = validate(project)
        require(issues.isEmpty()) {
            "Model output failed animation quality validation: ${issues.joinToString("; ")}"
        }
    }

    private fun validateStroke(
        frameIndex: Int,
        strokeIndex: Int,
        stroke: NormalizedStroke,
        issues: MutableList<String>
    ) {
        if (stroke.points.size !in 2..MAX_POINTS_PER_STROKE) {
            issues += "Frame $frameIndex stroke $strokeIndex must contain 2..$MAX_POINTS_PER_STROKE points"
        }
        if (stroke.durationMs !in 1L..MAX_DURATION_MS) {
            issues += "Frame $frameIndex stroke $strokeIndex has invalid duration"
        }
        stroke.points.forEachIndexed { pointIndex, point ->
            if (!isValidNormalizedPoint(point.x, point.y)) {
                issues += "Frame $frameIndex stroke $strokeIndex point $pointIndex has coordinates outside 0..1 or non-finite values"
            }
        }
    }

    internal fun isValidNormalizedPoint(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f
}

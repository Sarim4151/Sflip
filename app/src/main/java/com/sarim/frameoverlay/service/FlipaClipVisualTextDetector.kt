package com.sarim.frameoverlay.service

/**
 * OCR output is evidence for inspection only. Scores are heuristic text-quality
 * indicators, not calibrated probabilities and never authorize an action.
 */
data class FlipaClipVisualTextDetection(
    val text: String,
    val bounds: IntRect,
    val category: String,
    val qualityScore: Float
)

object FlipaClipVisualTextHeuristics {
    fun qualityScore(text: String, bounds: IntRect): Float {
        val clean = text.trim()
        if (clean.isEmpty() || bounds.width <= 0 || bounds.height <= 0) return 0f
        val lengthScore = clean.length.coerceAtMost(24) / 24f
        val areaScore = (bounds.width.toLong() * bounds.height).coerceAtMost(20_000L) / 20_000f
        return (0.48f + lengthScore * 0.28f + areaScore * 0.09f).coerceIn(0f, 0.85f)
    }

    fun category(text: String): String {
        val value = text.lowercase()
        return when {
            listOf("undo", "redo", "copy", "paste", "delete", "duplicate").any(value::contains) -> "EDIT_ACTION"
            listOf("frame", "play", "pause", "timeline", "fps").any(value::contains) -> "TIMELINE"
            listOf("layer", "opacity").any(value::contains) -> "LAYER"
            listOf("brush", "pencil", "eraser", "bucket", "fill", "smudge", "blur").any(value::contains) -> "TOOL"
            listOf("color", "colour", "palette", "size").any(value::contains) -> "PROPERTY"
            else -> "TEXT"
        }
    }
}

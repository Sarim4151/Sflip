package com.sarim.frameoverlay.service

/**
 * Detects the active FlipaClip editor mode from the mode selector at the top centre.
 * A matching word elsewhere (for example in a layer name or project title) is not
 * sufficient evidence. This is read-only and never changes the selected mode.
 */
object FlipaClipEditorModeDetector {
    private const val MIN_CENTER_X = 0.34f
    private const val MAX_CENTER_X = 0.66f
    private const val MAX_TOP_FRACTION = 0.20f

    fun detect(
        snapshot: FlipaClipUiSnapshot?,
        textDetections: List<FlipaClipVisualTextDetection>,
        screenWidth: Int,
        screenHeight: Int
    ): String {
        if (screenWidth <= 0 || screenHeight <= 0) return "Unknown"

        val accessibilityModes = snapshot?.controls.orEmpty().mapNotNull { control ->
            val mode = normalizeMode(control.label) ?: return@mapNotNull null
            if (!control.enabled || !(control.clickable || control.actionIds.isNotEmpty())) return@mapNotNull null
            if (!isTopCenter(control.bounds, screenWidth, screenHeight)) return@mapNotNull null
            mode
        }.distinct()

        val visualModes = textDetections.mapNotNull { detection ->
            val mode = normalizeMode(detection.text) ?: return@mapNotNull null
            if (detection.qualityScore < 0.45f) return@mapNotNull null
            if (!isTopCenter(detection.bounds, screenWidth, screenHeight)) return@mapNotNull null
            mode
        }.distinct()

        // Prefer a unique live accessibility control. OCR is the fallback for
        // FlipaClip's custom-drawn selector, not a source of tap coordinates.
        return accessibilityModes.singleOrNull()
            ?: visualModes.singleOrNull()
            ?: "Unknown"
    }

    private fun normalizeMode(value: String): String? = when (
        value.trim().lowercase().filter(Char::isLetterOrDigit)
    ) {
        "studio" -> "Studio"
        "classic" -> "Classic"
        else -> null
    }

    private fun isTopCenter(bounds: IntRect, width: Int, height: Int): Boolean {
        if (bounds.width <= 0 || bounds.height <= 0) return false
        val centerFraction = bounds.centerX / width.toFloat()
        val topFraction = bounds.top / height.toFloat()
        return centerFraction in MIN_CENTER_X..MAX_CENTER_X &&
            topFraction in 0f..MAX_TOP_FRACTION
    }
}

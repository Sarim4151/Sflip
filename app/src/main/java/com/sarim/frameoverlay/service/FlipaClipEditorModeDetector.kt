package com.sarim.frameoverlay.service

/**
 * Detects the active layout from FlipaClip's top-centre layout switcher. The button
 * names the destination layout: "Studio" is displayed in Classic, and "Classic"
 * is displayed in Studio. A matching word elsewhere is not sufficient evidence.
 */
object FlipaClipEditorModeDetector {
    private const val MIN_CENTER_X = 0.34f
    private const val MAX_CENTER_X = 0.66f
    private const val MAX_TOP_FRACTION = 0.20f

    fun detect(
        snapshot: FlipaClipUiSnapshot?,
        textDetections: List<FlipaClipVisualTextDetection>,
        accessibilityScreenWidth: Int,
        accessibilityScreenHeight: Int,
        visualScreenWidth: Int = accessibilityScreenWidth,
        visualScreenHeight: Int = accessibilityScreenHeight
    ): String {
        if (accessibilityScreenWidth <= 0 || accessibilityScreenHeight <= 0) return "Unknown"

        val accessibilityModes = snapshot?.controls.orEmpty().mapNotNull { control ->
            val mode = normalizeMode(control.label) ?: return@mapNotNull null
            if (!control.enabled || !(control.clickable || control.actionIds.isNotEmpty())) return@mapNotNull null
            if (!isTopCenter(control.bounds, accessibilityScreenWidth, accessibilityScreenHeight)) return@mapNotNull null
            oppositeMode(mode)
        }.distinct()

        // OCR boxes belong to the downscaled screenshot bitmap, while accessibility
        // bounds are absolute display pixels. Never compare either against the other's
        // coordinate space.
        val visualModes = if (visualScreenWidth > 0 && visualScreenHeight > 0) {
            textDetections.mapNotNull { detection ->
                val mode = normalizeMode(detection.text) ?: return@mapNotNull null
                if (detection.qualityScore < 0.45f) return@mapNotNull null
                if (!isTopCenter(detection.bounds, visualScreenWidth, visualScreenHeight)) return@mapNotNull null
                oppositeMode(mode)
            }.distinct()
        } else emptyList()

        // Conflicting live candidates are ambiguous; never hide that ambiguity by
        // silently falling back to OCR. OCR may corroborate a live control or serve
        // as the sole read-only signal when FlipaClip draws the selector itself.
        if (accessibilityModes.size > 1 || visualModes.size > 1) return "Unknown"

        val accessibilityMode = accessibilityModes.singleOrNull()
        val visualMode = visualModes.singleOrNull()
        if (accessibilityMode != null && visualMode != null && accessibilityMode != visualMode) {
            return "Unknown"
        }
        return accessibilityMode ?: visualMode ?: "Unknown"
    }

    private fun oppositeMode(destinationMode: String): String =
        if (destinationMode == "Studio") "Classic" else "Studio"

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

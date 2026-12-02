package com.sarim.frameoverlay.service

/**
 * Read-only discovery and validation for numeric brush-property sliders.
 *
 * This matcher never performs a gesture. A caller must already have opened the
 * expected Brush options panel and must still verify the requested value after
 * ACTION_SET_PROGRESS. Labels and numeric ranges are both required.
 */
object FlipaClipBrushPropertyMatcher {
    enum class Property(val aliases: Set<String>) {
        STABILIZER(setOf("stabilizer", "brushstabilizer")),
        THICKNESS(setOf("thickness", "brushthickness", "size", "brushsize")),
        OPACITY(setOf("opacity", "brushopacity"))
    }

    fun findSlider(
        snapshot: FlipaClipUiSnapshot,
        property: Property,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        // Public Android action ID; use the numeric constant to keep local JVM tests independent
        // of framework singleton initialization in the android.jar stub.
        val setProgress = 0x01020001
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    control.enabled &&
                    control.kind == FlipaClipControlKind.BRUSH_PROPERTY &&
                    normalize(control.label) in property.aliases &&
                    setProgress in control.actionIds &&
                    validRange(control.rangeInfo)
            }
            .singleOrNull()
    }

    /** Returns the requested value only when it is finite and inside the live range. */
    fun validatedValue(
        control: FlipaClipControlDescriptor,
        requestedValue: Float
    ): Float? {
        val range = control.rangeInfo ?: return null
        if (!validRange(range) || !requestedValue.isFinite()) return null
        if (requestedValue < range.min || requestedValue > range.max) return null
        return requestedValue
    }

    private fun validRange(range: FlipaClipRangeInfo?): Boolean {
        if (range == null) return false
        return range.type in 0..2 &&
            range.min.isFinite() && range.max.isFinite() && range.current.isFinite() &&
            range.min < range.max &&
            range.current in range.min..range.max
    }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

package com.sarim.frameoverlay.service

/**
 * Read-only discovery and validation for numeric brush-property sliders.
 *
 * This matcher never performs a gesture. A caller must already have opened the
 * expected Brush options panel and must still verify the requested value after
 * ACTION_SET_PROGRESS. Labels and numeric ranges are both required.
 */
object FlipaClipBrushPropertyMatcher {
    enum class Property(val aliases: Set<String>, val configKey: String) {
        STABILIZER(setOf("stabilizer", "brushstabilizer"), "stabilizer"),
        THICKNESS(setOf("thickness", "brushthickness", "size", "brushsize"), "thickness"),
        OPACITY(setOf("opacity", "brushopacity"), "opacity");

        companion object {
            fun fromConfigKey(key: String): Property? = values().singleOrNull {
                it.configKey == key.trim().lowercase()
            }
        }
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

    /** Confirms a requested value was applied to the same stable live slider. */
    fun hasAppliedValue(
        before: FlipaClipUiSnapshot, after: FlipaClipUiSnapshot, property: Property,
        requestedValue: Float, nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before, nowEpochMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after, nowEpochMs)) return false
        val old = findSlider(before, property, nowEpochMs) ?: return false
        val current = findSlider(after, property, nowEpochMs) ?: return false
        val oldRange = old.rangeInfo ?: return false
        val newRange = current.rangeInfo ?: return false
        if (old.key != current.key || old.hierarchyPath != current.hierarchyPath ||
            old.bounds != current.bounds || old.actionIds != current.actionIds ||
            oldRange.type != newRange.type || oldRange.min != newRange.min || oldRange.max != newRange.max) return false
        if (validatedValue(old, requestedValue) == null) return false
        val tolerance = maxOf((newRange.max - newRange.min) * 0.005f, 0.01f)
        return kotlin.math.abs(newRange.current - requestedValue) <= tolerance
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

package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Exact resolver for brush-library presets observed in FlipaClip 5.0.3.
 * The generic option matcher intentionally supports fuzzy substring lookup for
 * settings; brush preset selection must never confuse "Pen" with "Soft Pen".
 */
object FlipaClipBrushPresetMatcher {
    private val presets = setOf(
        "pen",
        "softpen",
        "choppypen",
        "sketch",
        "airbrush",
        "crayon",
        "pencil"
    )

    fun findPreset(
        snapshot: FlipaClipUiSnapshot,
        requestedLabel: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val requested = normalize(requestedLabel)
        if (requested !in presets) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    control.enabled && click in control.actionIds &&
                    normalize(control.label) == requested
            }
            .singleOrNull()
    }

    fun isSelected(
        snapshot: FlipaClipUiSnapshot,
        requestedLabel: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean = findPreset(snapshot, requestedLabel, nowEpochMs, maxSnapshotAgeMs)
        ?.let { it.selected || it.checked } == true

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/** Resolves numbered layer rows only from a fresh, unique, actionable FlipaClip inventory. */
object FlipaClipLayerRowMatcher {
    fun findLayer(
        snapshot: FlipaClipUiSnapshot,
        index: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (index < 1 || !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) {
            return null
        }
        val expected = "layer$index"
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    control.enabled && click in control.actionIds &&
                    normalize(control.label) == expected
            }
            // Duplicate matching nodes are ambiguous even if they report the same bounds.
            .singleOrNull()
    }

    /** True only when every numbered layer from 1 through count is uniquely visible. */
    fun hasContiguousLayers(
        snapshot: FlipaClipUiSnapshot,
        count: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean {
        if (count < 0 || !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) {
            return false
        }
        return (1..count).all { findLayer(snapshot, it, nowEpochMs, maxSnapshotAgeMs) != null }
    }

    fun isSelected(control: FlipaClipControlDescriptor): Boolean =
        control.selected || control.checked

    /**
     * Confirms that exactly the requested numbered layer is selected.
     * Multiple selected rows, duplicate row descriptors, or a missing target
     * are ambiguous and must never authorize drawing.
     */
    fun hasOnlySelectedLayer(
        snapshot: FlipaClipUiSnapshot,
        index: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean {
        if (index < 1 || !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) {
            return false
        }
        val numberedRows = snapshot.controls.mapNotNull { control ->
            if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE) return@mapNotNull null
            val normalized = normalize(control.label)
            val suffix = normalized.removePrefix("layer")
            if (!normalized.startsWith("layer") || suffix.isEmpty() || suffix.any { !it.isDigit() }) {
                return@mapNotNull null
            }
            suffix.toIntOrNull()?.takeIf { it >= 1 }?.let { it to control }
        }
        if (numberedRows.isEmpty() || numberedRows.groupBy { it.first }.values.any { it.size != 1 }) {
            return false
        }
        val target = numberedRows.singleOrNull { it.first == index }?.second ?: return false
        val selectedIndices = numberedRows.filter { isSelected(it.second) }.map { it.first }
        return isSelected(target) && selectedIndices == listOf(index)
    }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

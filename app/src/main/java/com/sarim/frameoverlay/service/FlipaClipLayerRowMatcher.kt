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

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

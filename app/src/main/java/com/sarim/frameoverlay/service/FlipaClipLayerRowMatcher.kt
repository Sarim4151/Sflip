package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Resolves numbered FlipaClip layer rows only from a fresh, actionable accessibility inventory.
 *
 * Accessibility snapshots are observations, not durable handles. A row must be resolved again
 * from a recent snapshot immediately before every action; stale or ambiguous inventories fail
 * closed rather than risking a tap on a different layer after the UI has changed.
 */
object FlipaClipLayerRowMatcher {
    private const val MAX_SNAPSHOT_AGE_MS = 2_000L

    fun findLayer(
        snapshot: FlipaClipUiSnapshot,
        index: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = MAX_SNAPSHOT_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (index < 1 || nowEpochMs <= 0L || maxSnapshotAgeMs < 0L) return null
        if (snapshot.packageName != "com.vblast.flipaclip" || snapshot.truncated) return null

        val capturedAt = snapshot.capturedAtEpochMs
        if (capturedAt <= 0L || capturedAt > nowEpochMs) return null
        if (nowEpochMs - capturedAt > maxSnapshotAgeMs) return null

        val expected = "layer$index"
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == "com.vblast.flipaclip" &&
                    control.enabled &&
                    click in control.actionIds &&
                    normalize(control.label) == expected
            }
            // Do not collapse duplicate descriptors by bounds: two matching nodes are
            // ambiguous even when the platform reports the same rectangle for both.
            .singleOrNull()
    }

    fun isSelected(control: FlipaClipControlDescriptor): Boolean =
        control.selected || control.checked

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

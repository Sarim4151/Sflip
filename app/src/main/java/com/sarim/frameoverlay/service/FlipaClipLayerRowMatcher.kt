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

    /**
     * Verifies a single sequential layer creation from before/after inventories.
     * The prior stack must be exactly 1..expectedIndex-1 and the resulting stack
     * exactly 1..expectedIndex; duplicate rows, gaps, extra creations and stale
     * observations are rejected.
     */
    fun layerAdded(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        expectedIndex: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean {
        if (expectedIndex < 1 ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before, nowEpochMs, maxSnapshotAgeMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after, nowEpochMs, maxSnapshotAgeMs)
        ) return false
        fun inventory(snapshot: FlipaClipUiSnapshot): List<Pair<Int, FlipaClipControlDescriptor>> =
            snapshot.controls.mapNotNull { control ->
                if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE) return@mapNotNull null
                val normalized = normalize(control.label)
                if (!normalized.startsWith("layer")) return@mapNotNull null
                val suffix = normalized.removePrefix("layer")
                if (suffix.isEmpty() || suffix.any { !it.isDigit() }) return@mapNotNull null
                suffix.toIntOrNull()?.takeIf { it > 0 }?.let { it to control }
            }
        val beforeRows = inventory(before)
        val afterRows = inventory(after)
        if (beforeRows.groupBy { it.first }.values.any { it.size != 1 } ||
            afterRows.groupBy { it.first }.values.any { it.size != 1 }
        ) return false
        val expectedBefore = (1 until expectedIndex).toSet()
        val beforeIndices = beforeRows.map { it.first }.toSet()
        val afterIndices = afterRows.map { it.first }.toSet()
        if (beforeIndices != expectedBefore || afterIndices != expectedBefore + expectedIndex) return false
        return findLayer(after, expectedIndex, nowEpochMs, maxSnapshotAgeMs) != null
    }

    fun selectedLayerIndex(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Int? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val rows = snapshot.controls.mapNotNull { control ->
            if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE) return@mapNotNull null
            val normalized = normalize(control.label)
            if (!normalized.startsWith("layer")) return@mapNotNull null
            val suffix = normalized.removePrefix("layer")
            if (suffix.isEmpty() || suffix.any { !it.isDigit() }) return@mapNotNull null
            suffix.toIntOrNull()?.takeIf { it > 0 }?.let { it to control }
        }
        if (rows.isEmpty() || rows.groupBy { it.first }.values.any { it.size != 1 }) return null
        return rows.filter { isSelected(it.second) }.singleOrNull()?.first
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

/** Three-valued observation of a layer property toggle; UNKNOWN never authorizes a mutation. */
enum class FlipaClipLayerToggleState { ON, OFF, UNKNOWN }

object FlipaClipLayerPropertyStateMatcher {
    private val labels = mapOf(
        FlipaClipControlRole.LAYER_LOCK to setOf("lock"),
        FlipaClipControlRole.GUIDE_LAYER to setOf("guidelayer"),
        FlipaClipControlRole.ALPHA_LOCK to setOf("alphalock"),
        FlipaClipControlRole.CLIPPING_MASK to setOf("clippingmask")
    )

    fun state(
        snapshot: FlipaClipUiSnapshot,
        role: FlipaClipControlRole,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipLayerToggleState {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) {
            return FlipaClipLayerToggleState.UNKNOWN
        }
        val aliases = labels[role] ?: return FlipaClipLayerToggleState.UNKNOWN
        val matches = snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                normalize(control.label) in aliases
        }
        val control = matches.singleOrNull() ?: return FlipaClipLayerToggleState.UNKNOWN
        if (!control.checkable) return FlipaClipLayerToggleState.UNKNOWN
        return if (control.checked) FlipaClipLayerToggleState.ON else FlipaClipLayerToggleState.OFF
    }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}


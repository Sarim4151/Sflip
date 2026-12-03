package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/** Exact, stateful layer-property resolvers. */
object FlipaClipLayerPropertyActionMatcher {
    const val ACTION_SET_PROGRESS = 0x01020001

    private val toggleLabels = mapOf(
        FlipaClipControlRole.LAYER_VISIBILITY to setOf("visibility", "showlayer", "hidelayer"),
        FlipaClipControlRole.LAYER_LOCK to setOf("lock"),
        FlipaClipControlRole.GUIDE_LAYER to setOf("guidelayer"),
        FlipaClipControlRole.ALPHA_LOCK to setOf("alphalock"),
        FlipaClipControlRole.CLIPPING_MASK to setOf("clippingmask")
    )

    fun toggleControl(
        snapshot: FlipaClipUiSnapshot,
        role: FlipaClipControlRole,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? {
        val labels = toggleLabels[role] ?: return null
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && control.checkable && click in control.actionIds &&
                normalize(control.label) in labels
        }.singleOrNull()
    }

    fun toggleState(
        snapshot: FlipaClipUiSnapshot,
        role: FlipaClipControlRole,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipLayerToggleState {
        val control = toggleControl(snapshot, role, nowEpochMs) ?: return FlipaClipLayerToggleState.UNKNOWN
        return if (control.checked) FlipaClipLayerToggleState.ON else FlipaClipLayerToggleState.OFF
    }

    fun opacityControl(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)) return null
        val progress = 0x01020001
        return snapshot.controls.filter { control ->
            val range = control.rangeInfo
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && control.kind == FlipaClipControlKind.SLIDER &&
                normalize(control.label) == "opacity" && range != null &&
                range.min.isFinite() && range.max.isFinite() && range.current.isFinite() &&
                range.max > range.min && range.current in range.min..range.max &&
                progress in control.actionIds
        }.singleOrNull()
    }

    fun opacityProgressValue(
        snapshot: FlipaClipUiSnapshot,
        percent: Float,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Float? {
        if (!percent.isFinite() || percent !in 0f..100f) return null
        val range = opacityControl(snapshot, nowEpochMs)?.rangeInfo ?: return null
        return range.min + (range.max - range.min) * (percent / 100f)
    }

    fun opacityMatches(
        snapshot: FlipaClipUiSnapshot,
        percent: Float,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!percent.isFinite() || percent !in 0f..100f) return false
        val range = opacityControl(snapshot, nowEpochMs)?.rangeInfo ?: return false
        val expected = range.min + (range.max - range.min) * (percent / 100f)
        val tolerance = maxOf(0.0001f, (range.max - range.min) * 0.01f)
        return kotlin.math.abs(range.current - expected) <= tolerance
    }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

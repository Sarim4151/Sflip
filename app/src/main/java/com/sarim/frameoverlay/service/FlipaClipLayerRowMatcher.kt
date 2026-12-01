package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/** Resolves numbered FlipaClip layer rows only from a fresh, actionable accessibility inventory. */
object FlipaClipLayerRowMatcher {
    fun findLayer(snapshot: FlipaClipUiSnapshot, index: Int): FlipaClipControlDescriptor? {
        if (index < 1 || snapshot.packageName != "com.vblast.flipaclip" || snapshot.truncated) return null
        val expected = "layer$index"
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == "com.vblast.flipaclip" &&
                    control.enabled && click in control.actionIds &&
                    normalize(control.label) == expected
            }
            .distinctBy { it.bounds }
            .singleOrNull()
    }

    fun isSelected(control: FlipaClipControlDescriptor): Boolean =
        control.selected || control.checked

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

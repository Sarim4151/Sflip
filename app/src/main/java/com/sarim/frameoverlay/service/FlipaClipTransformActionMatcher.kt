package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import com.sarim.frameoverlay.model.FlipaClipTransformAction

/** Resolves transform commands only from exact, live controls while Transform is selected. */
object FlipaClipTransformActionMatcher {
    private val aliases = mapOf(
        FlipaClipTransformAction.FLIP_HORIZONTAL to setOf("fliphorizontal", "horizontalflip", "flipx"),
        FlipaClipTransformAction.FLIP_VERTICAL to setOf("flipvertical", "verticalflip", "flipy"),
        FlipaClipTransformAction.DELETE_SELECTION to setOf("deleteselection", "delete", "remove")
    )

    fun findAction(
        snapshot: FlipaClipUiSnapshot,
        action: FlipaClipTransformAction,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs) ||
            !FlipaClipToolSelectionMatcher.isSelected(
                snapshot, FlipaClipControlRole.TRANSFORM, "Studio", nowEpochMs
            )
        ) return null
        val accepted = aliases[action].orEmpty()
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence().filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && click in control.actionIds &&
                normalize(control.label) in accepted
        }.singleOrNull()
    }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

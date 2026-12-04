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



/**
 * Gesture readiness is established by the live Transform tool plus the screenshot-
 * recognized pink selection overlay. Do not require the separate Flip/Delete menu
 * actions to be exposed as accessibility nodes: FlipaClip may draw those controls
 * without publishing them, which must not block Move/Resize/Rotate gestures.
 */
object FlipaClipTransformGestureGuard {
    fun isReady(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean =
        FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs) &&
            FlipaClipToolSelectionMatcher.isSelected(
                snapshot, FlipaClipControlRole.TRANSFORM, "Studio", nowEpochMs
            )
}

/** A selection is proven only when Transform exposes every exact selection action. */
object FlipaClipLassoSelectionMatcher {
    fun hasActiveSelection(snapshot: FlipaClipUiSnapshot, nowEpochMs: Long = System.currentTimeMillis(), maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return false
        return listOf(FlipaClipTransformAction.FLIP_HORIZONTAL, FlipaClipTransformAction.FLIP_VERTICAL, FlipaClipTransformAction.DELETE_SELECTION)
            .all { FlipaClipTransformActionMatcher.findAction(snapshot, it, nowEpochMs, maxSnapshotAgeMs) != null }
    }
}

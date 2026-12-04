package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Exact, state-aware matchers for the FlipaClip selected-layer Rename dialog.
 * A label match alone never authorizes a mutation.
 */
object FlipaClipLayerRenameMatcher {
    private fun normalize(value: String): String =
        value.trim().lowercase().filter(Char::isLetterOrDigit)

    fun nameInput(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)) return null
        val setText = AccessibilityNodeInfo.ACTION_SET_TEXT
        return snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && control.editable && !control.password && !control.multiline &&
                setText in control.actionIds
        }.singleOrNull()
    }

    fun inputContainsName(
        snapshot: FlipaClipUiSnapshot,
        expectedName: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (expectedName.isBlank()) return false
        val input = nameInput(snapshot, nowEpochMs) ?: return false
        return normalize(input.label).contains(normalize(expectedName))
    }

    fun confirmButton(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs)) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && click in control.actionIds && normalize(control.label) == "ok"
        }.singleOrNull()
    }

    /**
     * The renamed row must occupy the same live hierarchy slot and bounds, remain selected,
     * and expose the exact requested name. Other numbered layer rows must remain unchanged.
     */
    fun renamedSelectedLayerTransition(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        selectedRowBefore: FlipaClipControlDescriptor,
        expectedName: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (expectedName.isBlank() ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before, nowEpochMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after, nowEpochMs) ||
            selectedRowBefore.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
            !selectedRowBefore.selected && !selectedRowBefore.checked
        ) return false

        val expected = normalize(expectedName)
        val renamed = after.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.hierarchyPath == selectedRowBefore.hierarchyPath &&
                control.bounds == selectedRowBefore.bounds &&
                (control.selected || control.checked) &&
                normalize(control.label) == expected
        }.singleOrNull() ?: return false

        if (renamed.hierarchyPath != selectedRowBefore.hierarchyPath ||
            renamed.bounds != selectedRowBefore.bounds
        ) return false

        fun otherNumberedRows(snapshot: FlipaClipUiSnapshot): List<String> =
            snapshot.controls.asSequence()
                .filter { control ->
                    control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                        control.hierarchyPath != selectedRowBefore.hierarchyPath &&
                        Regex("^layer\\d+$").matches(normalize(control.label))
                }
                .map { control ->
                    listOf(
                        control.label, control.hierarchyPath,
                        control.bounds.left.toString(), control.bounds.top.toString(),
                        control.bounds.right.toString(), control.bounds.bottom.toString(),
                        control.selected.toString(), control.checked.toString()
                    ).joinToString("|")
                }
                .sorted()
                .toList()

        return otherNumberedRows(before) == otherNumberedRows(after)
    }
}

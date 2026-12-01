package com.sarim.frameoverlay.service

/**
 * Timeline mutation evidence derived only from a fresh FlipaClip accessibility snapshot.
 * Empty or unchanged signatures are not treated as proof that a frame/cel operation worked.
 */
object FlipaClipTimelineStateMatcher {
    fun signature(snapshot: FlipaClipUiSnapshot): List<String> {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return emptyList()
        return snapshot.controls.asSequence()
            .filter { control ->
                control.kind == FlipaClipControlKind.TIMELINE ||
                    control.kind == FlipaClipControlKind.FRAME_NAVIGATION ||
                    control.label.contains("frame", ignoreCase = true) ||
                    control.label.contains("cel", ignoreCase = true) ||
                    control.label.contains("playhead", ignoreCase = true)
            }
            .map { control ->
                listOf(
                    control.resourceId.orEmpty(),
                    control.className.orEmpty(),
                    control.label,
                    control.hierarchyPath,
                    control.selected.toString(),
                    control.checked.toString(),
                    control.focused.toString()
                ).joinToString("|")
            }
            .sorted()
            .toList()
    }

    fun changed(before: List<String>, after: FlipaClipUiSnapshot): Boolean {
        if (before.isEmpty()) return false
        val afterSignature = signature(after)
        return afterSignature.isNotEmpty() && before != afterSignature
    }
}

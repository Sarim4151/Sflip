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
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    (control.kind == FlipaClipControlKind.TIMELINE ||
                    control.kind == FlipaClipControlKind.FRAME_NAVIGATION ||
                    control.label.contains("frame", ignoreCase = true) ||
                    control.label.contains("cel", ignoreCase = true) ||
                    control.label.contains("playhead", ignoreCase = true))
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

    private val frameLabelPattern = Regex("^(?:frame|cel)(\\d+)$")

    /**
     * Resolves one exact, clickable frame/cel item for explicit navigation.
     * Duplicate labels, disabled nodes, stale snapshots and hidden/ambiguous targets fail closed.
     */
    fun frameControl(
        snapshot: FlipaClipUiSnapshot,
        frameNumber: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (frameNumber <= 0 ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)
        ) return null
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        val matches = snapshot.controls.filter { control ->
            if (control.kind != FlipaClipControlKind.FRAME_NAVIGATION ||
                control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
                !control.enabled || click !in control.actionIds
            ) return@filter false
            val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
            frameLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull() == frameNumber
        }
        return matches.singleOrNull()
    }

    /** Returns the exact numbered frame/cel indices exposed by the accessibility tree. */
    fun numberedFrameIndices(snapshot: FlipaClipUiSnapshot): Set<Int> {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return emptySet()
        return snapshot.controls.asSequence()
            .filter {
                it.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    it.kind == FlipaClipControlKind.FRAME_NAVIGATION
            }
            .mapNotNull { control ->
                val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
                frameLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
            }
            .filter { it > 0 }
            .toSet()
    }

    /**
     * Selected frame evidence excludes focus-only nodes: keyboard/accessibility focus
     * is not proof that the timeline selection changed.
     */
    fun selectedFrameIndex(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Int? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val selected = snapshot.controls.mapNotNull { control ->
            if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
                control.kind != FlipaClipControlKind.FRAME_NAVIGATION ||
                !(control.selected || control.checked)) return@mapNotNull null
            val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
            frameLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
        }.distinct()
        // Multiple nodes agreeing on one frame still identify a single selected frame.
        return selected.singleOrNull()
    }

    /** Add Frame must expose exactly one new sequential frame and select that new frame. */
    fun frameAdded(before: FlipaClipUiSnapshot, after: FlipaClipUiSnapshot): Boolean {
        val beforeFrames = numberedFrameIndices(before)
        val afterFrames = numberedFrameIndices(after)
        if (beforeFrames.isEmpty() || afterFrames.size != beforeFrames.size + 1) return false
        if (!afterFrames.containsAll(beforeFrames)) return false
        val added = (afterFrames - beforeFrames).singleOrNull() ?: return false
        val previouslySelected = selectedFrameIndex(before) ?: return false
        return added == previouslySelected + 1 && selectedFrameIndex(after) == added
    }

    /** Next Frame is navigation only: selection changes while frame inventory stays fixed. */
    fun selectedFrameChanged(before: FlipaClipUiSnapshot, after: FlipaClipUiSnapshot): Boolean {
        val beforeFrames = numberedFrameIndices(before)
        val afterFrames = numberedFrameIndices(after)
        if (beforeFrames.isEmpty() || beforeFrames != afterFrames) return false
        val oldSelection = selectedFrameIndex(before) ?: return false
        val newSelection = selectedFrameIndex(after) ?: return false
        return oldSelection != newSelection
    }

}

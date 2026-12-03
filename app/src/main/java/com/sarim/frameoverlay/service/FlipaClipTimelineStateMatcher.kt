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
                    Regex("(^|[^a-z0-9])cel([^a-z0-9]|$)", RegexOption.IGNORE_CASE)
                        .containsMatchIn(control.label) ||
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

    /**
     * Structural identity excludes transient focus, selection, and checked state.
     * Those can change when a context menu closes without mutating selected frames.
     */
    fun structuralSignature(snapshot: FlipaClipUiSnapshot): List<String> {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return emptyList()
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    (control.kind == FlipaClipControlKind.TIMELINE ||
                    control.kind == FlipaClipControlKind.FRAME_NAVIGATION ||
                    control.label.contains("frame", ignoreCase = true) ||
                    Regex("(^|[^a-z0-9])cel([^a-z0-9]|$)", RegexOption.IGNORE_CASE)
                        .containsMatchIn(control.label) ||
                    control.label.contains("playhead", ignoreCase = true))
            }
            .map { control ->
                listOf(
                    control.resourceId.orEmpty(),
                    control.className.orEmpty(),
                    control.label,
                    control.hierarchyPath
                ).joinToString("|")
            }
            .sorted()
            .toList()
    }

    /**
     * Verifies a Group/Ungroup/Split mutation for the exact selected contiguous range.
     * The range and frame inventory must remain stable and structural identity must
     * change; focus or context-menu dismissal alone is not accepted as success.
     */
    fun selectedRangeMutationTransition(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        expectedRange: IntRange
    ): Boolean {
        if (expectedRange.first <= 0 || expectedRange.isEmpty() || expectedRange.first == expectedRange.last ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after) ||
            !hasUniqueFrameInventory(before) || !hasUniqueFrameInventory(after)
        ) return false
        if (selectedFrameRange(before) != expectedRange ||
            selectedFrameRange(after) != expectedRange
        ) return false
        val beforeInventory = numberedFrameIndices(before)
        val afterInventory = numberedFrameIndices(after)
        if (beforeInventory.isEmpty() || beforeInventory != afterInventory) return false
        val beforeStructure = structuralSignature(before)
        val afterStructure = structuralSignature(after)
        return beforeStructure.isNotEmpty() && afterStructure.isNotEmpty() &&
            beforeStructure != afterStructure
    }

    /** Selected frame indices are derived from selected/checked state, never focus alone. */
    fun selectedFrameIndices(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Set<Int> {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return emptySet()
        return snapshot.controls.asSequence()
            .filter {
                it.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    it.kind == FlipaClipControlKind.FRAME_NAVIGATION &&
                    (it.selected || it.checked)
            }
            .mapNotNull { control ->
                val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
                frameLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
            }
            .filter { it > 0 }
            .toSet()
    }

    /** Reject duplicate frame labels before treating a range as a unique timeline selection. */
    private fun hasUniqueFrameInventory(snapshot: FlipaClipUiSnapshot): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return false
        val indices = snapshot.controls.mapNotNull { control ->
            if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
                control.kind != FlipaClipControlKind.FRAME_NAVIGATION
            ) return@mapNotNull null
            val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
            frameLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
        }
        return indices.isNotEmpty() && indices.groupingBy { it }.eachCount().values.all { it == 1 }
    }

    /** Returns a range only when selected frames form one contiguous interval. */
    fun selectedFrameRange(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): IntRange? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs) ||
            !hasUniqueFrameInventory(snapshot)
        ) return null
        val selected = selectedFrameIndices(snapshot, nowEpochMs, maxSnapshotAgeMs)
        if (selected.isEmpty()) return null
        val first = selected.minOrNull() ?: return null
        val last = selected.maxOrNull() ?: return null
        return if (selected.size == last - first + 1) first..last else null
    }

    /** Verifies a newly selected contiguous range while the numbered frame inventory stays fixed. */
    fun rangeSelectionTransition(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        expectedStartFrame: Int,
        expectedEndFrame: Int
    ): Boolean {
        if (expectedStartFrame <= 0 || expectedEndFrame < expectedStartFrame ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after)
        ) return false
        if (!hasUniqueFrameInventory(before) || !hasUniqueFrameInventory(after)) return false
        val beforeInventory = numberedFrameIndices(before)
        val afterInventory = numberedFrameIndices(after)
        if (beforeInventory.isEmpty() || beforeInventory != afterInventory) return false
        val beforeSelected = selectedFrameIndices(before)
        val afterSelected = selectedFrameIndices(after)
        return beforeSelected.size == 1 &&
            afterSelected == (expectedStartFrame..expectedEndFrame).toSet() &&
            beforeSelected != afterSelected
    }



    private val frameLabelPattern = Regex("^frame(\\d+)$")
    private val celLabelPattern = Regex("^cel(\\d+)$")

    /**
     * Resolves one exact, clickable frame item for frame navigation.
     * Cel labels are intentionally excluded; frame and cel selection are distinct operations.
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


    /** Resolves one exact, clickable cel item without treating it as a frame. */
    fun celControl(
        snapshot: FlipaClipUiSnapshot,
        celNumber: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (celNumber <= 0 ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)
        ) return null
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        val matches = snapshot.controls.filter { control ->
            if (control.kind != FlipaClipControlKind.FRAME_NAVIGATION ||
                control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
                !control.enabled || click !in control.actionIds
            ) return@filter false
            val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
            celLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull() == celNumber
        }
        return matches.singleOrNull()
    }

    /** Returns only frame indices; cel labels belong to the separate cel inventory. */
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


    /** Returns only cel indices exposed by the accessibility tree. */
    fun numberedCelIndices(snapshot: FlipaClipUiSnapshot): Set<Int> {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return emptySet()
        return snapshot.controls.asSequence()
            .filter {
                it.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    it.kind == FlipaClipControlKind.FRAME_NAVIGATION
            }
            .mapNotNull { control ->
                val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
                celLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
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


    /** Selected cel evidence is independent of selected frame evidence. */
    fun selectedCelIndex(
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
            celLabelPattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
        }.distinct()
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

    /**
     * Verifies a cel-navigation transition as one atomic invariant:
     * the requested cel becomes selected, the cel inventory is stable, and
     * the previously selected frame remains selected throughout the operation.
     */
    fun celSelectionTransitionFailureReason(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        expectedCelNumber: Int,
        expectedFrameNumber: Int
    ): String? {
        if (expectedCelNumber <= 0 || expectedFrameNumber <= 0) {
            return "The expected frame and cel numbers must be positive."
        }
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after)
        ) {
            return "A fresh FlipaClip snapshot is required before and after cel navigation."
        }
        if (selectedFrameIndex(before) != expectedFrameNumber ||
            selectedFrameIndex(after) != expectedFrameNumber
        ) {
            return "Cel navigation changed or obscured the selected frame."
        }
        val beforeCels = numberedCelIndices(before)
        if (beforeCels.isEmpty() || numberedCelIndices(after) != beforeCels) {
            return "The cel inventory changed during cel navigation."
        }
        if (selectedCelIndex(before) == null ||
            selectedCelIndex(after) != expectedCelNumber ||
            !selectedCelChanged(before, after)
        ) {
            return "The requested cel selection was not independently verified."
        }
        return null
    }

    /** Cel navigation changes cel selection while leaving the cel inventory unchanged. */
    fun selectedCelChanged(before: FlipaClipUiSnapshot, after: FlipaClipUiSnapshot): Boolean {
        val beforeCels = numberedCelIndices(before)
        val afterCels = numberedCelIndices(after)
        if (beforeCels.isEmpty() || beforeCels != afterCels) return false
        val oldSelection = selectedCelIndex(before) ?: return false
        val newSelection = selectedCelIndex(after) ?: return false
        return oldSelection != newSelection
    }


}

/** Geometry for one evidence-backed long-press-then-swipe frame-range selection. */
data class FlipaClipFrameRangeGesturePlan(
    val anchorFrame: Int,
    val targetFrame: Int,
    val anchorX: Int,
    val anchorY: Int,
    val targetX: Int,
    val targetY: Int
)

/**
 * Plans a range gesture only from a unique, complete, fresh numbered frame row.
 * The already-selected frame must be one of the requested range boundaries.
 */
object FlipaClipFrameRangeGesturePlanner {
    fun create(
        snapshot: FlipaClipUiSnapshot,
        startFrame: Int,
        endFrame: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipFrameRangeGesturePlan? {
        if (startFrame <= 0 || endFrame <= startFrame ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)
        ) return null

        val framePattern = Regex("^frame(\\d+)$")
        val numbered = snapshot.controls.mapNotNull { control ->
            if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
                control.kind != FlipaClipControlKind.FRAME_NAVIGATION
            ) return@mapNotNull null
            val normalized = control.label.lowercase().filter(Char::isLetterOrDigit)
            framePattern.matchEntire(normalized)?.groupValues?.get(1)?.toIntOrNull()
        }
        if (numbered.isEmpty() || numbered.size != numbered.toSet().size) return null
        val requiredFrames = (startFrame..endFrame).toSet()
        if (!numbered.toSet().containsAll(requiredFrames)) return null

        val selected = FlipaClipTimelineStateMatcher.selectedFrameIndices(snapshot, nowEpochMs, maxSnapshotAgeMs)
        val anchor = selected.singleOrNull()?.takeIf { it == startFrame || it == endFrame } ?: return null
        val target = if (anchor == startFrame) endFrame else startFrame
        val controls = requiredFrames.sorted().map {
            FlipaClipTimelineStateMatcher.frameControl(snapshot, it, nowEpochMs, maxSnapshotAgeMs) ?: return null
        }
        val centers = controls.map { control ->
            val b = control.bounds
            if (b.right <= b.left || b.bottom <= b.top) return null
            Triple((b.left + b.right) / 2, (b.top + b.bottom) / 2, b)
        }
        val xDeltas = centers.zipWithNext { a, b -> b.first - a.first }
        if (xDeltas.any { it == 0 } ||
            !(xDeltas.all { it > 0 } || xDeltas.all { it < 0 })
        ) return null
        val minHeight = centers.minOf { it.third.bottom - it.third.top }
        if (minHeight <= 0 || centers.maxOf { it.second } - centers.minOf { it.second } > minHeight / 2) return null

        val anchorIndex = anchor - startFrame
        val targetIndex = target - startFrame
        val from = centers[anchorIndex]
        val to = centers[targetIndex]
        return FlipaClipFrameRangeGesturePlan(anchor, target, from.first, from.second, to.first, to.second)
    }

}

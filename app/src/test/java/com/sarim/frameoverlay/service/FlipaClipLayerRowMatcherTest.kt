package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.*
import org.junit.Test

class FlipaClipLayerRowMatcherTest {
    private fun row(
        label: String,
        index: Int,
        selected: Boolean = false,
        packageName: String = "com.vblast.flipaclip",
        enabled: Boolean = true,
        actions: List<Int> = listOf(AccessibilityNodeInfo.ACTION_CLICK),
        bounds: IntRect = IntRect(0, index * 50, 200, index * 50 + 40)
    ) = FlipaClipControlDescriptor(
        key = "row-$index-$label", label = label, resourceId = null, className = "android.view.View",
        packageName = packageName, hierarchyPath = "window[0]/$index", kind = FlipaClipControlKind.LAYER,
        bounds = bounds, clickable = true, longClickable = false, checkable = false, checked = false,
        scrollable = false, enabled = enabled, focusable = false, focused = false, selected = selected,
        editable = false, contextClickable = false, dismissable = false, password = false, multiline = false,
        actionIds = actions, actionLabels = listOf("click")
    )

    private fun snapshot(vararg controls: FlipaClipControlDescriptor, truncated: Boolean = false) =
        FlipaClipUiSnapshot(1L, "com.vblast.flipaclip", controls.toList(), controls.size, truncated)

    @Test fun resolvesOnlyExactNumberedLayerLabel() {
        val first = row("Layer 1", 1)
        val second = row("Layer 2", 2)
        assertSame(second, FlipaClipLayerRowMatcher.findLayer(snapshot(first, second), 2))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(first, second), 3))
    }

    @Test fun rejectsWrongPackageDisabledAndNonActionableRows() {
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2, packageName = "other")), 2))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2, enabled = false)), 2))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2, actions = emptyList())), 2))
    }

    @Test fun rejectsAmbiguousDuplicateLayerRows() {
        val a = row("Layer 2", 2, bounds = IntRect(0, 50, 200, 90))
        val b = row("Layer 2", 3, bounds = IntRect(0, 100, 200, 140))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(a, b), 2))
    }

    @Test fun rejectsTruncatedAndInvalidSnapshots() {
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2), truncated = true), 2))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2)), 0))
    }

    @Test fun selectedIncludesAccessibilitySelectedOrCheckedState() {
        assertTrue(FlipaClipLayerRowMatcher.isSelected(row("Layer 2", 2, selected = true)))
        assertFalse(FlipaClipLayerRowMatcher.isSelected(row("Layer 2", 2)))
    }
}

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

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        truncated: Boolean = false,
        capturedAtEpochMs: Long = System.currentTimeMillis()
    ) = FlipaClipUiSnapshot(
        capturedAtEpochMs, "com.vblast.flipaclip", controls.toList(), controls.size, truncated
    )

    @Test fun resolvesOnlyExactNumberedLayerLabelFromFreshSnapshot() {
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
        val bounds = IntRect(0, 50, 200, 90)
        val a = row("Layer 2", 2, bounds = bounds)
        val b = row("Layer 2", 3, bounds = IntRect(0, 100, 200, 140))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(a, b), 2))
    }

    @Test fun rejectsDuplicateMatchingNodesEvenWhenBoundsAreIdentical() {
        val bounds = IntRect(0, 50, 200, 90)
        val a = row("Layer 2", 2, bounds = bounds)
        val b = row("Layer 2", 3, bounds = bounds).copy(key = "duplicate-layer-two")
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(a, b), 2))
    }

    @Test fun rejectsStaleFutureDatedAndUninitializedSnapshots() {
        val now = 10_000L
        val control = row("Layer 2", 2)
        assertNull(FlipaClipLayerRowMatcher.findLayer(
            snapshot(control, capturedAtEpochMs = now - 2_001L), 2, nowEpochMs = now
        ))
        assertNull(FlipaClipLayerRowMatcher.findLayer(
            snapshot(control, capturedAtEpochMs = now + 1L), 2, nowEpochMs = now
        ))
        assertNull(FlipaClipLayerRowMatcher.findLayer(
            snapshot(control, capturedAtEpochMs = 0L), 2, nowEpochMs = now
        ))
    }

    @Test fun acceptsSnapshotAtExactFreshnessBoundaryAndRejectsInvalidClockArguments() {
        val now = 10_000L
        val control = row("Layer 2", 2)
        val boundary = snapshot(control, capturedAtEpochMs = now - 2_000L)
        assertSame(control, FlipaClipLayerRowMatcher.findLayer(boundary, 2, nowEpochMs = now))
        assertNull(FlipaClipLayerRowMatcher.findLayer(boundary, 2, nowEpochMs = now, maxSnapshotAgeMs = -1L))
        assertNull(FlipaClipLayerRowMatcher.findLayer(boundary, 2, nowEpochMs = 0L))
    }

    @Test fun rejectsTruncatedAndInvalidSnapshots() {
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2), truncated = true), 2))
        assertNull(FlipaClipLayerRowMatcher.findLayer(snapshot(row("Layer 2", 2)), 0))
    }

    @Test fun verifiesArbitraryContiguousLayerInventories() {
        val layers = (1..8).map { row("Layer $it", it) }
        assertTrue(FlipaClipLayerRowMatcher.hasContiguousLayers(snapshot(*layers.toTypedArray()), 8))
        assertTrue(FlipaClipLayerRowMatcher.hasContiguousLayers(snapshot(*layers.toTypedArray()), 1))
        assertFalse(FlipaClipLayerRowMatcher.hasContiguousLayers(snapshot(*layers.take(2).toTypedArray()), 3))
        assertFalse(FlipaClipLayerRowMatcher.hasContiguousLayers(
            snapshot(row("Layer 1", 1), row("Layer 3", 3)), 3
        ))
    }

    @Test fun rejectsAmbiguousLayerInventoryEvenWhenOtherRowsAreValid() {
        val inventory = snapshot(
            row("Layer 1", 1),
            row("Layer 2", 2),
            row("Layer 2", 3).copy(key = "duplicate-layer-two"),
            row("Layer 3", 4)
        )
        assertFalse(FlipaClipLayerRowMatcher.hasContiguousLayers(inventory, 3))
    }

    @Test fun layerAddedRequiresExactlyOneSequentialLayerCreation() {
        val before = snapshot(row("Layer 1", 1))
        val after = snapshot(row("Layer 1", 1), row("Layer 2", 2))
        assertTrue(FlipaClipLayerRowMatcher.layerAdded(before, after, 2))
        assertTrue(FlipaClipLayerRowMatcher.layerAdded(snapshot(), snapshot(row("Layer 1", 1)), 1))
    }

    @Test fun layerAddedRejectsNoChangeMultipleAddsGapsDuplicatesAndUnexpectedIndices() {
        val before = snapshot(row("Layer 1", 1))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(before, before, 2))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before, snapshot(row("Layer 1", 1), row("Layer 2", 2), row("Layer 3", 3)), 2
        ))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before, snapshot(row("Layer 1", 1), row("Layer 3", 3)), 2
        ))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before, snapshot(row("Layer 1", 1), row("Layer 2", 2), row("Layer 2", 3)), 2
        ))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before, snapshot(row("Layer 1", 1), row("Layer 3", 3)), 3
        ))
    }

    @Test fun layerAddedRejectsStaleTruncatedAndForeignSnapshots() {
        val now = 50_000L
        val before = snapshot(row("Layer 1", 1), capturedAtEpochMs = now)
        val after = snapshot(row("Layer 1", 1), row("Layer 2", 2), capturedAtEpochMs = now)
        assertTrue(FlipaClipLayerRowMatcher.layerAdded(before, after, 2, nowEpochMs = now))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before.copy(capturedAtEpochMs = now - 2_001L), after, 2, nowEpochMs = now
        ))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before, after.copy(truncated = true), 2, nowEpochMs = now
        ))
        assertFalse(FlipaClipLayerRowMatcher.layerAdded(
            before, after.copy(packageName = "other.package"), 2, nowEpochMs = now
        ))
    }

    @Test fun selectedLayerIndexRequiresExactlyOneUniqueSelectedNumberedRow() {
        val first = row("Layer 1", 1)
        val secondSelected = row("Layer 2", 2, selected = true)
        assertEquals(2, FlipaClipLayerRowMatcher.selectedLayerIndex(snapshot(first, secondSelected)))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snapshot(first, row("Layer 2", 2))))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snapshot(
            row("Layer 1", 1, selected = true), secondSelected
        )))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snapshot(
            first, secondSelected, row("Layer 2", 3).copy(key = "duplicate-layer-two")
        )))
    }

    @Test fun selectedLayerIndexRejectsForeignStaleFutureAndTruncatedSnapshots() {
        val now = 80_000L
        val selected = row("Layer 3", 3, selected = true)
        fun snap(at: Long = now, pkg: String = "com.vblast.flipaclip", truncated: Boolean = false) =
            FlipaClipUiSnapshot(at, pkg, listOf(selected), 1, truncated)
        assertEquals(3, FlipaClipLayerRowMatcher.selectedLayerIndex(snap(), now))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snap(at = now - 2_001L), now))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snap(at = now + 1L), now))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snap(pkg = "other.package"), now))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snap(truncated = true), now))
        assertNull(FlipaClipLayerRowMatcher.selectedLayerIndex(snapshot()))
    }

    @Test fun selectedIncludesAccessibilitySelectedOrCheckedState() {
        assertTrue(FlipaClipLayerRowMatcher.isSelected(row("Layer 2", 2, selected = true)))
        assertFalse(FlipaClipLayerRowMatcher.isSelected(row("Layer 2", 2)))
        assertTrue(FlipaClipLayerRowMatcher.isSelected(row("Layer 2", 2).copy(checked = true)))
    }

    @Test fun confirmsOnlyTheRequestedLayerIsSelected() {
        val first = row("Layer 1", 1)
        val second = row("Layer 2", 2, selected = true)
        assertTrue(FlipaClipLayerRowMatcher.hasOnlySelectedLayer(snapshot(first, second), 2))
        assertFalse(FlipaClipLayerRowMatcher.hasOnlySelectedLayer(snapshot(first, second), 1))
    }

    @Test fun rejectsMultipleSelectedRowsMissingTargetAndDuplicateRows() {
        val firstSelected = row("Layer 1", 1, selected = true)
        val secondSelected = row("Layer 2", 2, selected = true)
        assertFalse(FlipaClipLayerRowMatcher.hasOnlySelectedLayer(snapshot(firstSelected, secondSelected), 2))
        assertFalse(FlipaClipLayerRowMatcher.hasOnlySelectedLayer(snapshot(row("Layer 1", 1)), 2))
        val duplicate = row("Layer 2", 3).copy(key = "duplicate-layer-two")
        assertFalse(FlipaClipLayerRowMatcher.hasOnlySelectedLayer(
            snapshot(row("Layer 1", 1), row("Layer 2", 2, selected = true), duplicate), 2
        ))
    }

    @Test fun layerPropertyMatcherDistinguishesCheckedUncheckedAndUnknown() {
        val now = System.currentTimeMillis()
        fun toggle(label: String, checked: Boolean, checkable: Boolean = true) =
            row(label, 1).copy(checkable = checkable, checked = checked)
        fun snap(vararg controls: FlipaClipControlDescriptor, at: Long = now, truncated: Boolean = false) =
            FlipaClipUiSnapshot(at, "com.vblast.flipaclip", controls.toList(), controls.size, truncated)

        assertEquals(FlipaClipLayerToggleState.ON,
            FlipaClipLayerPropertyStateMatcher.state(snap(toggle("Lock", true)), FlipaClipControlRole.LAYER_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.OFF,
            FlipaClipLayerPropertyStateMatcher.state(snap(toggle("Guide Layer", false)), FlipaClipControlRole.GUIDE_LAYER, now))
        assertEquals(FlipaClipLayerToggleState.ON,
            FlipaClipLayerPropertyStateMatcher.state(snap(toggle("Alpha Lock", true)), FlipaClipControlRole.ALPHA_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.OFF,
            FlipaClipLayerPropertyStateMatcher.state(snap(toggle("Clipping Mask", false)), FlipaClipControlRole.CLIPPING_MASK, now))
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(toggle("Lock", true, checkable = false)), FlipaClipControlRole.LAYER_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(row("Lock", 1)), FlipaClipControlRole.LAYER_LOCK, now))
    }

    @Test fun layerPropertyMatcherRejectsDuplicatesForeignStaleTruncatedAndUnsupportedRoles() {
        val now = 40_000L
        val lock = row("Lock", 1).copy(checkable = true, checked = true)
        fun snap(vararg controls: FlipaClipControlDescriptor, at: Long = now, packageName: String = "com.vblast.flipaclip", truncated: Boolean = false) =
            FlipaClipUiSnapshot(at, packageName, controls.toList(), controls.size, truncated)
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(lock, lock.copy(key = "duplicate")), FlipaClipControlRole.LAYER_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(lock, packageName = "other.package"), FlipaClipControlRole.LAYER_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(lock, at = now - 2_001L), FlipaClipControlRole.LAYER_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(lock, truncated = true), FlipaClipControlRole.LAYER_LOCK, now))
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyStateMatcher.state(snap(lock), FlipaClipControlRole.LAYER_VISIBILITY, now))
        assertEquals(FlipaClipLayerToggleState.OFF,
            FlipaClipLayerPropertyStateMatcher.state(snap(lock.copy(selected = true, checked = false)), FlipaClipControlRole.LAYER_LOCK, now))
    }

}

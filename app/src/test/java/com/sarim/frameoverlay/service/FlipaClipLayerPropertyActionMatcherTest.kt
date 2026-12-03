package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipLayerPropertyActionMatcherTest {
    private fun control(
        label: String,
        kind: FlipaClipControlKind = FlipaClipControlKind.TOGGLE,
        checked: Boolean = false,
        checkable: Boolean = true,
        enabled: Boolean = true,
        actions: List<Int> = listOf(AccessibilityNodeInfo.ACTION_CLICK),
        range: FlipaClipRangeInfo? = null,
        key: String = label
    ) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null, className = "android.widget.ToggleButton",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[0]/$key", kind = kind,
        bounds = IntRect(10, 10, 80, 50), clickable = true, longClickable = false,
        checkable = checkable, checked = checked, scrollable = false, enabled = enabled,
        focusable = true, focused = false, selected = false, editable = false,
        contextClickable = false, dismissable = false, password = false, multiline = false,
        actionIds = actions, actionLabels = listOf("click"), rangeInfo = range
    )

    private fun snapshot(vararg controls: FlipaClipControlDescriptor) = FlipaClipUiSnapshot(
        System.currentTimeMillis(), FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        controls.toList(), controls.size, false
    )

    @Test fun resolvesOnlyExactUniqueEnabledCheckableLayerToggle() {
        val lock = control("Lock", checked = true)
        assertEquals(lock, FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(lock), FlipaClipControlRole.LAYER_LOCK
        ))
        assertEquals(FlipaClipLayerToggleState.ON,
            FlipaClipLayerPropertyActionMatcher.toggleState(snapshot(lock), FlipaClipControlRole.LAYER_LOCK))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(control("Lock settings")), FlipaClipControlRole.LAYER_LOCK
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(lock, lock.copy(key = "duplicate")), FlipaClipControlRole.LAYER_LOCK
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(control("Lock", enabled = false)), FlipaClipControlRole.LAYER_LOCK
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(control("Lock", checkable = false)), FlipaClipControlRole.LAYER_LOCK
        ))
    }

    @Test fun resolvesVisibilityOnlyFromExactUniqueCheckableControls() {
        val visible = control("Visibility", checked = true)
        assertEquals(visible, FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(visible), FlipaClipControlRole.LAYER_VISIBILITY
        ))
        assertEquals(FlipaClipLayerToggleState.ON,
            FlipaClipLayerPropertyActionMatcher.toggleState(snapshot(visible), FlipaClipControlRole.LAYER_VISIBILITY))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(control("Layer visibility")), FlipaClipControlRole.LAYER_VISIBILITY
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(visible, visible.copy(key = "duplicate")), FlipaClipControlRole.LAYER_VISIBILITY
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(control("Visibility", checkable = false)), FlipaClipControlRole.LAYER_VISIBILITY
        ))
    }

    @Test fun rejectsUnsupportedRolesForeignAndStaleSnapshots() {
        val lock = control("Lock")
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(
            snapshot(lock), FlipaClipControlRole.BLEND_MODE
        ))
        val foreign = snapshot(lock).copy(packageName = "com.example.other")
        assertNull(FlipaClipLayerPropertyActionMatcher.toggleControl(foreign, FlipaClipControlRole.LAYER_LOCK))
        val stale = snapshot(lock).copy(capturedAtEpochMs = 1L)
        assertEquals(FlipaClipLayerToggleState.UNKNOWN,
            FlipaClipLayerPropertyActionMatcher.toggleState(stale, FlipaClipControlRole.LAYER_LOCK))
    }

    @Test fun opacityRequiresExactLiveNumericSliderAndMapsPercentToRange() {
        val slider = control(
            "Opacity", kind = FlipaClipControlKind.SLIDER, checkable = false,
            actions = listOf(0x01020001),
            range = FlipaClipRangeInfo(1, 0f, 1f, 0.5f)
        )
        val state = snapshot(slider)
        assertEquals(slider, FlipaClipLayerPropertyActionMatcher.opacityControl(state))
        assertEquals(0.25f, FlipaClipLayerPropertyActionMatcher.opacityProgressValue(state, 25f)!!, 0.001f)
        assertTrue(FlipaClipLayerPropertyActionMatcher.opacityMatches(state, 50f))
        assertFalse(FlipaClipLayerPropertyActionMatcher.opacityMatches(state, 75f))
        assertTrue(FlipaClipLayerPropertyActionMatcher.opacityMatches(state, 51f))
        assertFalse(FlipaClipLayerPropertyActionMatcher.opacityMatches(state, 52f))
        assertNull(FlipaClipLayerPropertyActionMatcher.opacityProgressValue(state, 101f))
        assertNull(FlipaClipLayerPropertyActionMatcher.opacityControl(
            snapshot(slider.copy(label = "Brush opacity"))
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.opacityControl(
            snapshot(slider.copy(rangeInfo = null))
        ))
        assertNull(FlipaClipLayerPropertyActionMatcher.opacityControl(
            snapshot(slider, slider.copy(key = "duplicate"))
        ))
    }

    @Test fun opacitySupportsNonZeroAndNonUnitPlatformRanges() {
        val slider = control(
            "Opacity", kind = FlipaClipControlKind.SLIDER, checkable = false,
            actions = listOf(0x01020001),
            range = FlipaClipRangeInfo(1, 10f, 210f, 110f)
        )
        assertEquals(160f, FlipaClipLayerPropertyActionMatcher.opacityProgressValue(snapshot(slider), 75f)!!, 0.001f)
    }
}

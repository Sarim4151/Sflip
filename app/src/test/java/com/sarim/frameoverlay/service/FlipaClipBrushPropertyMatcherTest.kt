package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipBrushPropertyMatcherTest {
    private fun slider(
        label: String = "Stabilizer",
        current: Float = 25f,
        min: Float = 0f,
        max: Float = 100f,
        actions: List<Int> = listOf(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id),
        packageName: String = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        range: FlipaClipRangeInfo? = FlipaClipRangeInfo(1, min, max, current)
    ) = FlipaClipControlDescriptor(
        key = "slider-$label",
        label = label,
        resourceId = "brush_property",
        className = "android.widget.SeekBar",
        packageName = packageName,
        hierarchyPath = "window[0]/brush/options/slider",
        kind = FlipaClipControlKind.BRUSH_PROPERTY,
        bounds = IntRect(10, 10, 100, 30),
        clickable = true,
        longClickable = false,
        checkable = false,
        checked = false,
        scrollable = false,
        enabled = true,
        focusable = true,
        focused = false,
        selected = false,
        editable = false,
        contextClickable = false,
        dismissable = false,
        password = false,
        multiline = false,
        actionIds = actions,
        actionLabels = listOf("set progress"),
        rangeInfo = range
    )

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        capturedAt: Long = System.currentTimeMillis(),
        packageName: String? = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE
    ) = FlipaClipUiSnapshot(capturedAt, packageName, controls.toList(), controls.size, false)

    @Test fun resolvesOnlyUniqueFreshActionableBrushPropertySlider() {
        val expected = slider()
        assertSame(expected, FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(expected), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(slider(), slider().copy(key = "duplicate")),
            FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
    }

    @Test fun rejectsStaleForeignDisabledAndNonBrushControls() {
        val valid = slider()
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(valid, capturedAt = 1L), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(valid, packageName = "com.other.app"), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(valid.copy(enabled = false)), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(valid.copy(kind = FlipaClipControlKind.SLIDER)), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(slider(actions = emptyList())), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
    }

    @Test fun rejectsMissingInvalidOrOutOfRangeNumericMetadata() {
        val valid = slider()
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(valid.copy(rangeInfo = null)), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(slider(min = 10f, max = 10f)), FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(slider(range = FlipaClipRangeInfo(1, 0f, 100f, Float.NaN))),
            FlipaClipBrushPropertyMatcher.Property.STABILIZER
        ))
    }

    @Test fun propertyAliasesAreExactAndValueMustStayWithinLiveRange() {
        val thickness = slider(label = "Brush Size", current = 8f, min = 1f, max = 40f)
        assertSame(thickness, FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(thickness), FlipaClipBrushPropertyMatcher.Property.THICKNESS
        ))
        assertNull(FlipaClipBrushPropertyMatcher.findSlider(
            snapshot(slider(label = "Layer Opacity")),
            FlipaClipBrushPropertyMatcher.Property.OPACITY
        ))
        assertEquals(40f, FlipaClipBrushPropertyMatcher.validatedValue(thickness, 40f)!!)
        assertNull(FlipaClipBrushPropertyMatcher.validatedValue(thickness, 40.1f))
        assertNull(FlipaClipBrushPropertyMatcher.validatedValue(thickness, Float.NaN))
        assertTrue(FlipaClipBrushPropertyMatcher.validatedValue(thickness, 1f) == 1f)
        assertFalse(FlipaClipBrushPropertyMatcher.validatedValue(thickness, -1f) != null)
    }
}

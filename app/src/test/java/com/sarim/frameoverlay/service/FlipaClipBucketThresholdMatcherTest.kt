package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlipaClipBucketThresholdMatcherTest {
    private fun control(
        key: String,
        label: String,
        kind: FlipaClipControlKind,
        selected: Boolean = false,
        checked: Boolean = false,
        enabled: Boolean = true,
        longClickable: Boolean = false,
        actions: List<Int> = emptyList(),
        range: FlipaClipRangeInfo? = null
    ) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null,
        className = if (range != null) "android.widget.SeekBar" else "android.widget.Button",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[0]/$key", kind = kind,
        bounds = IntRect(10, 20, 90, 60),
        clickable = false, longClickable = longClickable,
        checkable = false, checked = checked, scrollable = false,
        enabled = enabled, focusable = false, focused = false,
        selected = selected, editable = false, contextClickable = false,
        dismissable = false, password = false, multiline = false,
        actionIds = actions, actionLabels = emptyList(), rangeInfo = range
    )

    private fun bucket() = control(
        "bucket", "Paint Bucket", FlipaClipControlKind.TOOL,
        selected = true, actions = listOf(16)
    )

    private fun threshold() = control(
        "threshold", "Fill Threshold", FlipaClipControlKind.BUCKET_PROPERTY,
        longClickable = true, actions = listOf(32)
    )

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        capturedAt: Long = System.currentTimeMillis(),
        packageName: String? = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        truncated: Boolean = false
    ) = FlipaClipUiSnapshot(capturedAt, packageName, controls.toList(), controls.size, truncated)

    @Test fun findsUniqueLongPressThresholdOnlyWhenBucketIsSelected() {
        val bucket = bucket()
        val threshold = threshold()
        assertEquals(threshold, FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket, threshold)))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket.copy(selected = false), threshold)))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(threshold)))
    }

    @Test fun acceptsExplicitNumericThresholdSliderWithValidRangeAndProgressAction() {
        val threshold = control(
            "threshold-slider", "Threshold", FlipaClipControlKind.BUCKET_PROPERTY,
            actions = listOf(0x01020001), range = FlipaClipRangeInfo(1, 0f, 100f, 45f)
        )
        assertEquals(threshold, FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket(), threshold)))
        val invalidRange = threshold.copy(rangeInfo = FlipaClipRangeInfo(1, 0f, 100f, Float.NaN))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket(), invalidRange)))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(
            bucket(), threshold.copy(actionIds = emptyList())
        )))
    }

    @Test fun rejectsAmbiguousDuplicateOrDisabledThresholdControls() {
        val threshold = threshold()
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket(), threshold, threshold.copy(key = "duplicate"))))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket(), threshold.copy(enabled = false))))
    }

    @Test fun rejectsLayerOpacityAndUnrelatedSliders() {
        val layerOpacity = control(
            "layer-opacity", "Layer Opacity", FlipaClipControlKind.LAYER,
            longClickable = true, actions = listOf(32)
        )
        val brushOpacity = control(
            "brush-opacity", "Brush Opacity", FlipaClipControlKind.BRUSH_PROPERTY,
            longClickable = true, actions = listOf(32)
        )
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket(), layerOpacity)))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket(), brushOpacity)))
    }

    @Test fun rejectsStaleTruncatedForeignAndAmbiguousBucketSnapshots() {
        val now = 50_000L
        val bucket = bucket()
        val threshold = threshold()
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket, threshold, capturedAt = now - 2_001L), now))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket, threshold, capturedAt = now, truncated = true), now))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket, threshold, capturedAt = now, packageName = "other.app"), now))
        assertNull(FlipaClipBucketThresholdMatcher.findControl(snapshot(bucket, bucket.copy(key = "bucket2"), threshold, capturedAt = now), now))
    }
    @Test fun numericSliderPathRejectsUncalibratedLongPressAndUnknownRanges() {
        val longPress = threshold()
        assertNull(FlipaClipBucketThresholdMatcher.findNumericSlider(snapshot(bucket(), longPress)))
        val decimalRange = control(
            "decimal", "Threshold", FlipaClipControlKind.BUCKET_PROPERTY,
            actions = listOf(0x01020001), range = FlipaClipRangeInfo(1, 0f, 1f, 0.5f)
        )
        assertNull(FlipaClipBucketThresholdMatcher.validatedPercent(decimalRange, 50f))
    }

    @Test fun validatesPercentOnlyInsideExplicitZeroToHundredRange() {
        val slider = control(
            "threshold-slider", "Threshold", FlipaClipControlKind.BUCKET_PROPERTY,
            actions = listOf(0x01020001), range = FlipaClipRangeInfo(1, 0f, 100f, 45f)
        )
        assertEquals(0f, FlipaClipBucketThresholdMatcher.validatedPercent(slider, 0f)!!)
        assertEquals(100f, FlipaClipBucketThresholdMatcher.validatedPercent(slider, 100f)!!)
        assertNull(FlipaClipBucketThresholdMatcher.validatedPercent(slider, 100.1f))
        assertNull(FlipaClipBucketThresholdMatcher.validatedPercent(slider, Float.NaN))
    }

    @Test fun appliedPercentRequiresSameStableSliderAndRequestedValue() {
        val before = control(
            "threshold-slider", "Threshold", FlipaClipControlKind.BUCKET_PROPERTY,
            actions = listOf(0x01020001), range = FlipaClipRangeInfo(1, 0f, 100f, 45f)
        )
        val after = before.copy(rangeInfo = FlipaClipRangeInfo(1, 0f, 100f, 70f))
        assertEquals(true, FlipaClipBucketThresholdMatcher.hasAppliedPercent(
            snapshot(bucket(), before), snapshot(bucket(), after), 70f
        ))
        assertEquals(false, FlipaClipBucketThresholdMatcher.hasAppliedPercent(
            snapshot(bucket(), before), snapshot(bucket(), after.copy(key = "replacement")), 70f
        ))
        assertEquals(false, FlipaClipBucketThresholdMatcher.hasAppliedPercent(
            snapshot(bucket(), before), snapshot(bucket(), after), 65f
        ))
    }
}

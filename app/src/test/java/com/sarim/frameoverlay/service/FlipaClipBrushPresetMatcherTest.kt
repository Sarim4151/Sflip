package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlipaClipBrushPresetMatcherTest {
    private fun control(label: String, key: String = label) = FlipaClipControlDescriptor(
        key = key,
        label = label,
        resourceId = null,
        className = "Button",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[0]/brush-library/$key",
        kind = FlipaClipControlKind.TOOL,
        bounds = IntRect(0, 0, 100, 40),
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
        actionIds = listOf(AccessibilityNodeInfo.ACTION_CLICK),
        actionLabels = listOf("click")
    )

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        capturedAt: Long = System.currentTimeMillis(),
        packageName: String = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        truncated: Boolean = false
    ) = FlipaClipUiSnapshot(capturedAt, packageName, controls.toList(), controls.size, truncated)

    @Test fun resolvesObservedPresetsByExactNormalizedName() {
        val names = listOf("Pen", "Soft Pen", "Choppy Pen", "Sketch", "Airbrush", "Crayon", "Pencil")
        names.forEach { name ->
            val item = control(name)
            assertEquals(item, FlipaClipBrushPresetMatcher.findPreset(snapshot(item), name.lowercase()))
        }
    }

    @Test fun penDoesNotAccidentallyMatchSoftOrChoppyPen() {
        val soft = control("Soft Pen")
        val choppy = control("Choppy Pen")
        assertNull(FlipaClipBrushPresetMatcher.findPreset(snapshot(soft, choppy), "Pen"))
        val plain = control("Pen")
        assertEquals(plain, FlipaClipBrushPresetMatcher.findPreset(snapshot(plain, soft, choppy), "Pen"))
    }

    @Test fun rejectsPartialSettingsAndUnknownPresetNames() {
        val setting = control("Soft Pen Settings")
        assertNull(FlipaClipBrushPresetMatcher.findPreset(snapshot(setting), "Soft Pen"))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(snapshot(control("Marker")), "Marker"))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(snapshot(control("Pen")), "pen settings"))
    }

    @Test fun rejectsAmbiguousDisabledNonClickableAndForeignControls() {
        val pen = control("Pen")
        assertNull(FlipaClipBrushPresetMatcher.findPreset(snapshot(pen, pen.copy(key = "duplicate")), "Pen"))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(snapshot(pen.copy(enabled = false)), "Pen"))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(
            snapshot(pen.copy(clickable = false, actionIds = emptyList())), "Pen"
        ))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(
            snapshot(pen.copy(packageName = "other.package")), "Pen"
        ))
    }

    @Test fun selectionVerificationRequiresSelectedOrCheckedStateNotFocus() {
        val pen = control("Pen")
        assertEquals(false, FlipaClipBrushPresetMatcher.isSelected(snapshot(pen), "Pen"))
        assertEquals(false, FlipaClipBrushPresetMatcher.isSelected(
            snapshot(pen.copy(focused = true)), "Pen"
        ))
        assertEquals(true, FlipaClipBrushPresetMatcher.isSelected(
            snapshot(pen.copy(selected = true)), "Pen"
        ))
        assertEquals(true, FlipaClipBrushPresetMatcher.isSelected(
            snapshot(pen.copy(checked = true)), "Pen"
        ))
    }

    @Test fun selectionVerificationRejectsAmbiguousAndStaleEvidence() {
        val now = 30_000L
        val pen = control("Pen")
        assertEquals(false, FlipaClipBrushPresetMatcher.isSelected(
            snapshot(pen, pen.copy(key = "duplicate")), "Pen"
        ))
        assertEquals(false, FlipaClipBrushPresetMatcher.isSelected(
            snapshot(pen, capturedAt = now - 2_001L), "Pen", nowEpochMs = now
        ))
    }

    @Test fun rejectsStaleTruncatedAndForeignSnapshots() {
        val now = 20_000L
        val pen = control("Pen")
        assertNull(FlipaClipBrushPresetMatcher.findPreset(
            snapshot(pen, capturedAt = now - 2_001L), "Pen", nowEpochMs = now
        ))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(
            snapshot(pen, capturedAt = now, truncated = true), "Pen", nowEpochMs = now
        ))
        assertNull(FlipaClipBrushPresetMatcher.findPreset(
            snapshot(pen, capturedAt = now, packageName = "other.package"), "Pen", nowEpochMs = now
        ))
    }
}

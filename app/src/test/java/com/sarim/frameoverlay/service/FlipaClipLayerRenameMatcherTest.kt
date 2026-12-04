package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipLayerRenameMatcherTest {
    private fun control(
        label: String,
        path: String = "window[0]/layer",
        bounds: IntRect = IntRect(10, 20, 180, 70),
        kind: FlipaClipControlKind = FlipaClipControlKind.LAYER,
        selected: Boolean = false,
        checked: Boolean = false,
        editable: Boolean = false,
        enabled: Boolean = true,
        actions: List<Int> = listOf(AccessibilityNodeInfo.ACTION_CLICK),
        key: String = label
    ) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null, className = "android.view.View",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = path, kind = kind, bounds = bounds,
        clickable = true, longClickable = false, checkable = selected || checked,
        checked = checked, scrollable = false, enabled = enabled, focusable = true,
        focused = false, selected = selected, editable = editable, contextClickable = false,
        dismissable = false, password = false, multiline = false,
        actionIds = actions, actionLabels = emptyList()
    )

    private fun snapshot(vararg controls: FlipaClipControlDescriptor) = FlipaClipUiSnapshot(
        System.currentTimeMillis(), FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        controls.toList(), controls.size, false
    )

    @Test fun resolvesOnlyOneEditableSetTextField() {
        val input = control(
            "Layer name", path = "window[0]/dialog/input",
            kind = FlipaClipControlKind.TEXT_INPUT, editable = true,
            actions = listOf(AccessibilityNodeInfo.ACTION_SET_TEXT)
        )
        assertNotNull(FlipaClipLayerRenameMatcher.nameInput(snapshot(input)))
        assertNull(FlipaClipLayerRenameMatcher.nameInput(snapshot(input, input.copy(key = "duplicate"))))
        assertNull(FlipaClipLayerRenameMatcher.nameInput(snapshot(input.copy(enabled = false))))
        assertNull(FlipaClipLayerRenameMatcher.nameInput(snapshot(input.copy(password = true))))
        assertNull(FlipaClipLayerRenameMatcher.nameInput(
            snapshot(input).copy(packageName = "com.example.other")
        ))
    }

    @Test fun verifiesEnteredNameAndRequiresExactUniqueOkButton() {
        val input = control(
            "Layer name · Sketches", path = "window[0]/dialog/input",
            kind = FlipaClipControlKind.TEXT_INPUT, editable = true,
            actions = listOf(AccessibilityNodeInfo.ACTION_SET_TEXT)
        )
        val ok = control("OK", path = "window[0]/dialog/ok")
        assertTrue(FlipaClipLayerRenameMatcher.inputContainsName(snapshot(input), "Sketches"))
        assertFalse(FlipaClipLayerRenameMatcher.inputContainsName(snapshot(input), "Clean Lines"))
        assertNotNull(FlipaClipLayerRenameMatcher.confirmButton(snapshot(ok)))
        assertNull(FlipaClipLayerRenameMatcher.confirmButton(snapshot(ok, ok.copy(key = "duplicate"))))
        assertNull(FlipaClipLayerRenameMatcher.confirmButton(snapshot(control("Done"))))
    }

    @Test fun renameTransitionRequiresSameSelectedRowAndUnchangedOtherLayers() {
        val selected = control("Layer 1", selected = true)
        val other = control(
            "Layer 2", path = "window[0]/layer2",
            bounds = IntRect(10, 80, 180, 130)
        )
        val before = snapshot(selected, other)
        val renamed = selected.copy(label = "Clean Lines")
        val after = snapshot(renamed, other)
        assertTrue(FlipaClipLayerRenameMatcher.renamedSelectedLayerTransition(
            before, after, selected, "Clean Lines"
        ))
        assertFalse(FlipaClipLayerRenameMatcher.renamedSelectedLayerTransition(
            before, snapshot(renamed.copy(selected = false), other), selected, "Clean Lines"
        ))
        assertFalse(FlipaClipLayerRenameMatcher.renamedSelectedLayerTransition(
            before, snapshot(renamed.copy(bounds = IntRect(11, 20, 180, 70)), other), selected, "Clean Lines"
        ))
        assertFalse(FlipaClipLayerRenameMatcher.renamedSelectedLayerTransition(
            before, snapshot(renamed, other.copy(label = "Layer 3")), selected, "Clean Lines"
        ))
        assertFalse(FlipaClipLayerRenameMatcher.renamedSelectedLayerTransition(
            before, snapshot(renamed, other), selected, "Other Name"
        ))
    }
}

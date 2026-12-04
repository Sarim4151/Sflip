package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipFrameDuplicateMatcherTest {
    private fun frame(
        number: Int,
        selected: Boolean = false,
        actions: List<Int> = listOf(
            AccessibilityNodeInfo.ACTION_CLICK,
            AccessibilityNodeInfo.ACTION_LONG_CLICK
        ),
        key: String = "frame-$number",
        path: String = "window[0]/timeline/frame[$number]"
    ) = FlipaClipControlDescriptor(
        key = key, label = "Frame $number", resourceId = "frame_$number",
        className = "android.widget.Button",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = path, kind = FlipaClipControlKind.FRAME_NAVIGATION,
        bounds = IntRect(number * 40, 100, number * 40 + 36, 136),
        clickable = AccessibilityNodeInfo.ACTION_CLICK in actions,
        longClickable = AccessibilityNodeInfo.ACTION_LONG_CLICK in actions,
        checkable = true, checked = selected, scrollable = false, enabled = true,
        focusable = true, focused = false, selected = selected, editable = false,
        contextClickable = false, dismissable = false, password = false, multiline = false,
        actionIds = actions, actionLabels = actions.map { if (it == AccessibilityNodeInfo.ACTION_LONG_CLICK) "long-click" else "click" }
    )

    private fun layer(number: Int, selected: Boolean = false) = FlipaClipControlDescriptor(
        key = "layer-$number", label = "Layer $number", resourceId = "layer_$number",
        className = "android.view.View", packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[0]/layers/$number", kind = FlipaClipControlKind.LAYER,
        bounds = IntRect(0, number * 40, 180, number * 40 + 36),
        clickable = true, longClickable = false, checkable = true, checked = selected,
        scrollable = false, enabled = true, focusable = false, focused = false,
        selected = selected, editable = false, contextClickable = false, dismissable = false,
        password = false, multiline = false,
        actionIds = listOf(AccessibilityNodeInfo.ACTION_CLICK), actionLabels = listOf("click")
    )

    private fun snapshot(vararg controls: FlipaClipControlDescriptor) = FlipaClipUiSnapshot(
        System.currentTimeMillis(), FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        controls.toList(), controls.size, false
    )

    private fun menu(label: String, key: String = label) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null, className = "android.widget.Button",
        packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
        hierarchyPath = "window[1]/popup/$key", kind = FlipaClipControlKind.MENU,
        bounds = IntRect(10, 10, 100, 50), clickable = true, longClickable = false,
        checkable = false, checked = false, scrollable = false, enabled = true,
        focusable = true, focused = false, selected = false, editable = false,
        contextClickable = false, dismissable = false, password = false, multiline = false,
        actionIds = listOf(AccessibilityNodeInfo.ACTION_CLICK), actionLabels = listOf("click")
    )

    @Test fun onlyUniqueSelectedFinalFrameCanBeLongPressed() {
        val first = frame(1)
        val last = frame(2, selected = true)
        assertNotNull(FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
            snapshot(first, last, layer(1, true)), 2
        ))
        assertNull(FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
            snapshot(first.copy(selected = true), last.copy(selected = false), layer(1, true)), 2
        ))
        assertNull(FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
            snapshot(first, last, frame(3)), 2
        ))
        assertNull(FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
            snapshot(first, last.copy(actionIds = listOf(AccessibilityNodeInfo.ACTION_CLICK)), layer(1, true)), 2
        ))
        assertNull(FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
            snapshot(first, last, last.copy(key = "duplicate")), 2
        ))
    }

    @Test fun menuActionsMustBeExactUniqueFreshAndActionable() {
        val copy = menu("Copy")
        assertNotNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(snapshot(copy), "Copy"))
        assertNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(snapshot(copy), "Paste"))
        assertNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(snapshot(copy, menu("Copy", "copy2")), "Copy"))
        assertNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(
            snapshot(copy.copy(enabled = false)), "Copy"
        ))
        assertNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(
            snapshot(copy).copy(capturedAtEpochMs = 1L), "Copy"
        ))
        assertNotNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(snapshot(menu("Paste After")), "Paste After"))
        assertNull(FlipaClipFrameDuplicateMatcher.exactMenuAction(snapshot(menu("Paste Before")), "Paste After"))
    }

    @Test fun appendedFrameTransitionRequiresOneNewSelectedFrameAndStableLayer() {
        val before = snapshot(frame(1), frame(2, true), layer(1, true))
        val after = snapshot(frame(1), frame(2), frame(3, true), layer(1, true))
        assertTrue(FlipaClipFrameDuplicateMatcher.appendedFrameTransition(before, after, 2, 1))
        assertFalse(FlipaClipFrameDuplicateMatcher.appendedFrameTransition(before, after, 1, 1))
        assertFalse(FlipaClipFrameDuplicateMatcher.appendedFrameTransition(before, after, 2, 2))
        assertFalse(FlipaClipFrameDuplicateMatcher.appendedFrameTransition(
            before, snapshot(frame(1), frame(2), frame(3), layer(1, true)), 2, 1
        ))
        assertFalse(FlipaClipFrameDuplicateMatcher.appendedFrameTransition(
            before, snapshot(frame(1), frame(2), frame(3, true), layer(1)), 2, 1
        ))
    }
}
